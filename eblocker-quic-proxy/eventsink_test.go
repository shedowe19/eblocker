package main

import (
	"context"
	"crypto/tls"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
)

type qReceivedEnvelope struct {
	env sinkEnvelope
	raw string
}

type qFakeEventSink struct {
	path   string
	ln     net.Listener
	ch     chan qReceivedEnvelope
	closed chan struct{}
	mu     sync.Mutex
	conns  map[net.Conn]struct{}
	wg     sync.WaitGroup
}

func startQFakeEventSink(t *testing.T) *qFakeEventSink {
	t.Helper()
	path := filepath.Join(t.TempDir(), "events.sock")
	ln, err := net.Listen("unix", path)
	if err != nil {
		t.Fatalf("listen unix: %v", err)
	}
	f := &qFakeEventSink{path: path, ln: ln, ch: make(chan qReceivedEnvelope, 128),
		closed: make(chan struct{}), conns: make(map[net.Conn]struct{})}
	f.wg.Add(1)
	go func() {
		defer f.wg.Done()
		for {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			f.mu.Lock()
			f.conns[conn] = struct{}{}
			f.mu.Unlock()
			f.wg.Add(1)
			go func() {
				defer f.wg.Done()
				defer func() {
					f.mu.Lock()
					delete(f.conns, conn)
					f.mu.Unlock()
					_ = conn.Close()
				}()
				data, err := io.ReadAll(io.LimitReader(conn, 1<<20))
				if err != nil || len(data) == 0 {
					return
				}
				var env sinkEnvelope
				if err := json.Unmarshal(data, &env); err != nil {
					t.Errorf("invalid envelope JSON: %v (%q)", err, string(data))
					return
				}
				select {
				case f.ch <- qReceivedEnvelope{env: env, raw: string(data)}:
				case <-f.closed:
				}
			}()
		}
	}()
	t.Cleanup(func() {
		close(f.closed)
		_ = ln.Close()
		f.mu.Lock()
		for c := range f.conns {
			_ = c.Close()
		}
		f.mu.Unlock()
		f.wg.Wait()
	})
	return f
}

func writeQGateFile(t *testing.T, path string, devices []string, updatedAt time.Time) {
	t.Helper()
	data, err := json.Marshal(sinkGateFile{V: 1, UpdatedAt: updatedAt, Devices: devices})
	if err != nil {
		t.Fatalf("marshal gate: %v", err)
	}
	if err := os.WriteFile(path, data, 0o600); err != nil {
		t.Fatalf("write gate: %v", err)
	}
}

func collectQEvents(t *testing.T, f *qFakeEventSink, timeout time.Duration, done func([]qReceivedEnvelope) bool) []qReceivedEnvelope {
	t.Helper()
	var events []qReceivedEnvelope
	deadline := time.After(timeout)
	for {
		if done(events) {
			return events
		}
		select {
		case got := <-f.ch:
			if got.env.Type == "heartbeat" {
				continue
			}
			events = append(events, got)
		case <-deadline:
			t.Fatalf("timed out waiting for events, got %d envelopes", len(events))
		}
	}
}

func drainQEventsFor(t *testing.T, f *qFakeEventSink, duration time.Duration) []qReceivedEnvelope {
	t.Helper()
	var events []qReceivedEnvelope
	deadline := time.After(duration)
	for {
		select {
		case got := <-f.ch:
			if got.env.Type == "heartbeat" {
				continue
			}
			events = append(events, got)
		case <-deadline:
			return events
		}
	}
}

func allEventPayloads(envelopes []qReceivedEnvelope) []sinkEventPayload {
	var events []sinkEventPayload
	for _, env := range envelopes {
		events = append(events, env.env.Events...)
	}
	return events
}

func TestQuicProxyEventSinkE2EAllowsAndEmitsQuicAndTlsMetadataOnly(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E Sink CA")
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)

	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Upstream", "ok")
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("upstream-body-secret"))
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.deviceEvents = sink
	})
	client := newH3Client(t, ca, proxyAddr)

	req, err := http.NewRequest(http.MethodGet,
		"https://www.example.test/private/path?token=query-secret", nil)
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Cookie", "sid=super-secret-cookie")
	req.Header.Set("Authorization", "Bearer super-secret-token")
	req.Header.Set("X-Custom", "custom-header-value")
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK || string(body) != "upstream-body-secret" {
		t.Fatalf("status=%d body=%q", resp.StatusCode, string(body))
	}

	envelopes := collectQEvents(t, sinkSrv, 5*time.Second, func(envs []qReceivedEnvelope) bool {
		seenQuic, seenTLS := false, false
		for _, ev := range allEventPayloads(envs) {
			if ev.Stage == "QUIC" && ev.Decision == "allowed" {
				seenQuic = true
			}
			if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "ok" {
				seenTLS = true
			}
		}
		return seenQuic && seenTLS
	})
	envelopes = append(envelopes, drainQEventsFor(t, sinkSrv, 250*time.Millisecond)...)
	events := allEventPayloads(envelopes)
	quicAllowedCount, tlsOkCount := 0, 0
	for _, ev := range events {
		if ev.Stage == "QUIC" && ev.Decision == "allowed" {
			quicAllowedCount++
		}
		if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "ok" {
			tlsOkCount++
		}
	}
	if quicAllowedCount != 1 || tlsOkCount != 1 {
		t.Fatalf("expected exactly one QUIC allowed and one TLS ok event, got quic=%d tls=%d (%+v)",
			quicAllowedCount, tlsOkCount, events)
	}
	var quicEv, tlsEv *sinkEventPayload
	for i := range events {
		ev := events[i]
		if ev.Stage == "QUIC" && ev.Decision == "allowed" {
			quicEv = &events[i]
		}
		if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "ok" {
			tlsEv = &events[i]
		}
	}
	if quicEv == nil || tlsEv == nil {
		t.Fatalf("missing events: %+v", events)
	}
	if quicEv.Domain != "www.example.test" || quicEv.Port != 443 || quicEv.Transport != "quic" {
		t.Fatalf("unexpected QUIC event: %+v", *quicEv)
	}
	if quicEv.LatencyMs == nil || *quicEv.LatencyMs < 0 {
		t.Fatalf("QUIC latency missing: %+v", *quicEv)
	}
	if tlsEv.Domain != "www.example.test" || tlsEv.Port != 443 || tlsEv.Transport != "quic" {
		t.Fatalf("unexpected TLS event: %+v", *tlsEv)
	}
	for _, env := range envelopes {
		if env.env.Source != "quic-proxy" {
			t.Fatalf("source = %q", env.env.Source)
		}
		if env.env.ClientIP != "127.0.0.1" {
			t.Fatalf("clientIp = %q", env.env.ClientIP)
		}
		for _, forbidden := range []string{"private", "path", "token", "query-secret", "Cookie",
			"super-secret", "Authorization", "Bearer", "custom-header-value",
			"upstream-body-secret", "sid="} {
			if strings.Contains(env.raw, forbidden) {
				t.Fatalf("event envelope leaked %q: %s", forbidden, env.raw)
			}
		}
	}
}

func TestQuicProxyEventSinkE2EPreparedAllowBlockAndStreamDecisions(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E sink decisions CA")
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)

	var upstreamHits atomic.Int32
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ORIGIN OK"))
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)

	blockBody := []byte(`<svg id="qa" xmlns="http://www.w3.org/2000/svg" width="1px" height="1px" onload="redirect();" visibility="hidden"><script>function redirect() { document.location = 'http://eblocker/redirect/prepare?url=https%3A%2F%2Fwww.example.test%2F'; }</script></svg>`)
	allowHead := "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 9\r\n\r\n"
	allowReply := makeICAPResResponse(allowHead, []byte("ORIGIN OK"))
	blockHead := fmt.Sprintf("HTTP/1.1 200 OK\r\nContent-Type: image/svg+xml\r\nContent-Length: %d\r\n\r\n", len(blockBody))
	blockReply := makeICAPResResponse(blockHead, blockBody)
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		switch {
		case strings.Contains(c.RequestTarget, "/qa-path-allow"):
			return allowReply
		case strings.Contains(c.RequestTarget, "/qa-path-block"):
			return blockReply
		default:
			return icap204Response()
		}
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.deviceEvents = sink
	})
	client := newH3Client(t, ca, proxyAddr)

	get := func(path string, headers map[string]string) (*http.Response, []byte) {
		t.Helper()
		req, err := http.NewRequest(http.MethodGet, "https://www.example.test"+path, nil)
		if err != nil {
			t.Fatal(err)
		}
		for k, v := range headers {
			req.Header.Set(k, v)
		}
		resp, err := client.Do(req)
		if err != nil {
			t.Fatalf("GET %s: %v", path, err)
		}
		return resp, readAllResponse(t, resp)
	}

	// 1. Normal allowed GET fulfilled as ICAP prepared 200 origin response.
	resp, body := get("/qa-path-allow?token=allow-secret", map[string]string{
		"Cookie":        "sid=allow-cookie-secret",
		"Authorization": "Bearer allow-bearer-secret",
	})
	if resp.StatusCode != http.StatusOK || string(body) != "ORIGIN OK" {
		t.Fatalf("prepared allow response: status=%d body=%q", resp.StatusCode, string(body))
	}
	if upstreamHits.Load() != 0 {
		t.Fatalf("prepared allow response must not contact upstream, hits=%d", upstreamHits.Load())
	}

	// 2. Filter block returned as ICAP prepared 200 eBlocker block SVG.
	resp, body = get("/qa-path-block?token=block-secret", map[string]string{
		"Cookie": "sid=block-cookie-secret",
	})
	if resp.StatusCode != http.StatusOK || string(body) != string(blockBody) {
		t.Fatalf("prepared block response: status=%d body=%q", resp.StatusCode, string(body))
	}
	if upstreamHits.Load() != 0 {
		t.Fatalf("prepared block response must not contact upstream, hits=%d", upstreamHits.Load())
	}

	// 3. Streaming fallback (ICAP 204) forwarded upstream.
	resp, body = get("/qa-path-stream", nil)
	if resp.StatusCode != http.StatusOK || string(body) != "ORIGIN OK" {
		t.Fatalf("stream fallback response: status=%d body=%q", resp.StatusCode, string(body))
	}
	if upstreamHits.Load() != 1 {
		t.Fatalf("stream fallback upstream hits=%d, want 1", upstreamHits.Load())
	}

	envelopes := collectQEvents(t, sinkSrv, 5*time.Second, func(envs []qReceivedEnvelope) bool {
		quicCount := 0
		for _, ev := range allEventPayloads(envs) {
			if ev.Stage == "QUIC" {
				quicCount++
			}
		}
		return quicCount >= 3
	})
	envelopes = append(envelopes, drainQEventsFor(t, sinkSrv, 250*time.Millisecond)...)
	var decisions []string
	quicCount := 0
	for _, env := range envelopes {
		if env.env.Source != "quic-proxy" || env.env.ClientIP != "127.0.0.1" {
			t.Fatalf("unexpected envelope source/clientIp: %s", env.raw)
		}
		for _, ev := range env.env.Events {
			if ev.Stage == "QUIC" {
				quicCount++
				decisions = append(decisions, ev.Decision)
				if ev.Domain != "www.example.test" || ev.Port != 443 || ev.Transport != "quic" || ev.LatencyMs == nil {
					t.Fatalf("unexpected QUIC event: %+v", ev)
				}
			}
		}
		for _, forbidden := range []string{"qa-path", "secret", "token", "Cookie", "Authorization", "ORIGIN OK", "redirect/prepare", "<svg"} {
			if strings.Contains(env.raw, forbidden) {
				t.Fatalf("event envelope leaked %q: %s", forbidden, env.raw)
			}
		}
	}
	if quicCount != 3 {
		t.Fatalf("expected exactly 3 QUIC events (one per request), got %d (%v)", quicCount, decisions)
	}
	want := []string{"allowed", "blocked", "allowed"}
	for i := range want {
		if decisions[i] != want[i] {
			t.Fatalf("QUIC decisions = %v, want %v", decisions, want)
		}
	}
}

func TestQuicProxyEventSinkE2EBlockedDecision(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E Sink Block CA")
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	var upstreamHits atomic.Int32
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)
	blockedHead := "HTTP/1.1 307 Temporary Redirect\r\nLocation: about:blank\r\nContent-Length: 0\r\n\r\n"
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return makeICAPResResponse(blockedHead, nil) })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.deviceEvents = sink
	})
	client := newH3Client(t, ca, proxyAddr)
	req, _ := http.NewRequest(http.MethodGet, "https://www.example.test/blocked-secret?x=1", nil)
	req.Header.Set("Cookie", "sid=blocked-cookie")
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do: %v", err)
	}
	_ = readAllResponse(t, resp)
	if resp.StatusCode != http.StatusTemporaryRedirect || upstreamHits.Load() != 0 {
		t.Fatalf("status=%d upstreamHits=%d", resp.StatusCode, upstreamHits.Load())
	}
	envelopes := collectQEvents(t, sinkSrv, 5*time.Second, func(envs []qReceivedEnvelope) bool {
		for _, ev := range allEventPayloads(envs) {
			if ev.Stage == "QUIC" && ev.Decision == "blocked" {
				return true
			}
		}
		return false
	})
	found := false
	for _, env := range envelopes {
		for _, ev := range env.env.Events {
			if ev.Stage == "QUIC" && ev.Decision == "blocked" {
				found = true
				if ev.Domain != "www.example.test" || ev.Port != 443 || ev.Transport != "quic" {
					t.Fatalf("unexpected blocked event: %+v", ev)
				}
			}
		}
		if strings.Contains(env.raw, "blocked-secret") || strings.Contains(env.raw, "blocked-cookie") ||
			strings.Contains(env.raw, "/blocked") {
			t.Fatalf("blocked envelope leaked content: %s", env.raw)
		}
	}
	if !found {
		t.Fatalf("blocked QUIC event missing: %+v", envelopes)
	}
}

func TestQuicProxyEventSinkInertWithoutActiveCaptureAndAbsentSocketFailOpen(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E Sink Inert CA")
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "inactive.json")
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.deviceEvents = sink
	})
	client := newH3Client(t, ca, proxyAddr)
	req, _ := http.NewRequest(http.MethodGet, "https://www.example.test/inert", nil)
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do: %v", err)
	}
	_ = readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	select {
	case got := <-sinkSrv.ch:
		t.Fatalf("inert sink emitted envelope: %s", got.raw)
	case <-time.After(300 * time.Millisecond):
	}
	if sink.Stats().InactiveDropped == 0 {
		t.Fatalf("expected inactive drops in stats: %+v", sink.Stats())
	}

	// Absent socket with active capture must never block traffic or panic.
	activePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, activePath, []string{"device-1"}, time.Now())
	absent := newDeviceEventSink("quic-proxy", filepath.Join(t.TempDir(), "missing.sock"), activePath)
	t.Cleanup(absent.Close)
	started := time.Now()
	latency := int64(3)
	for i := 0; i < 300; i++ {
		absent.RecordQuic("203.0.113.9", "example.com", 443, "quic", &latency, "allowed")
	}
	if elapsed := time.Since(started); elapsed > time.Second {
		t.Fatalf("hot path blocked with absent socket: %v", elapsed)
	}
	deadline := time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) && absent.Stats().Failed == 0 {
		time.Sleep(10 * time.Millisecond)
	}
	if absent.Stats().Failed == 0 {
		t.Fatalf("expected failed sends counted: %+v", absent.Stats())
	}
	done := make(chan struct{})
	go func() { absent.Close(); close(done) }()
	select {
	case <-done:
	case <-time.After(3 * time.Second):
		t.Fatal("sink Close blocked")
	}
}

func TestQuicProxyEventSinkRecordingEnabledGateWorksWithoutActiveRun(t *testing.T) {
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "device-analysis-active.json")
	// Java publishes the union of active-run and recording-enabled device ids
	// in the same version-1 device list (device ids only).
	writeQGateFile(t, statePath, []string{"recording-device"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)

	deadline := time.After(3 * time.Second)
	for {
		select {
		case got := <-sinkSrv.ch:
			if got.env.Type == "heartbeat" {
				if got.env.Source != "quic-proxy" {
					t.Fatalf("heartbeat source = %q", got.env.Source)
				}
				if strings.Contains(got.raw, "recording-device") || strings.Contains(got.raw, "203.0.113") {
					t.Fatalf("heartbeat must not carry device ids or clients: %s", got.raw)
				}
				goto heartbeatSeen
			}
		case <-deadline:
			t.Fatal("timed out waiting for heartbeat from recording-enabled gate")
		}
	}
heartbeatSeen:
	latency := int64(2)
	sink.RecordQuic("203.0.113.9", "video.example", 443, "quic", &latency, "allowed")
	envelopes := collectQEvents(t, sinkSrv, 3*time.Second, func(envs []qReceivedEnvelope) bool {
		return len(allEventPayloads(envs)) >= 1
	})
	events := allEventPayloads(envelopes)
	if len(events) != 1 || events[0].Stage != "QUIC" || events[0].Domain != "video.example" ||
		events[0].Decision != "allowed" {
		t.Fatalf("unexpected QUIC event for recording device: %+v", events)
	}
	if envelopes[0].env.Source != "quic-proxy" || envelopes[0].env.ClientIP != "203.0.113.9" {
		t.Fatalf("unexpected envelope attribution: %+v", envelopes[0].env)
	}
	if strings.Contains(envelopes[0].raw, "cookie") || strings.Contains(envelopes[0].raw, "path") {
		t.Fatalf("recording-device envelope leaked content: %s", envelopes[0].raw)
	}

	// Recording disabled for all devices removes the gate file: sink becomes inert.
	if err := os.Remove(statePath); err != nil {
		t.Fatalf("remove gate: %v", err)
	}
	wait := time.Now().Add(2 * time.Second)
	for sink.isActive("203.0.113.9") && time.Now().Before(wait) {
		time.Sleep(10 * time.Millisecond)
	}
	if sink.isActive("203.0.113.9") {
		t.Fatal("sink stayed active after gate removal")
	}
	before := sink.Stats().InactiveDropped
	sink.RecordQuic("203.0.113.9", "blocked.example", 443, "quic", &latency, "allowed")
	if sink.Stats().InactiveDropped != before+1 {
		t.Fatalf("recording-off gate was not inert: %+v", sink.Stats())
	}
}

func TestQuicProxyEventSinkRejectsInvalidSNIWithoutLeakingHost(t *testing.T) {
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	proxy := &Proxy{cfg: DefaultConfig(), events: sink,
		rejectLog: newRateLimitedLog(time.Second, func(string, ...any) {})}
	conn := &fakeRemoteConn{addr: &net.UDPAddr{IP: net.ParseIP("127.0.0.1"), Port: 4242}}
	if _, err := proxy.getConfigForClient(&tls.ClientHelloInfo{
		ServerName: "bad_host/secret-path?token=1",
		Conn:       conn,
	}); err == nil {
		t.Fatal("expected invalid SNI rejection")
	}
	envelopes := collectQEvents(t, sinkSrv, 3*time.Second, func(envs []qReceivedEnvelope) bool {
		for _, ev := range allEventPayloads(envs) {
			if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "blocked" {
				return true
			}
		}
		return false
	})
	for _, env := range envelopes {
		if env.env.ClientIP != "127.0.0.1" {
			t.Fatalf("clientIp = %q", env.env.ClientIP)
		}
		if strings.Contains(env.raw, "secret") || strings.Contains(env.raw, "bad_host") {
			t.Fatalf("invalid SNI leaked: %s", env.raw)
		}
		for _, ev := range env.env.Events {
			if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "blocked" && ev.Domain != "" {
				t.Fatalf("invalid host should not be emitted as domain: %+v", ev)
			}
		}
	}
}

func TestQuicProxyEventSinkOverflowCountsDropsWithoutBlocking(t *testing.T) {
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	release := make(chan struct{})
	var once sync.Once
	unblock := func() { once.Do(func() { close(release) }) }
	t.Cleanup(unblock)
	dial := func(ctx context.Context, network, addr string) (net.Conn, error) {
		select {
		case <-release:
			return nil, errors.New("blocked")
		case <-ctx.Done():
			return nil, ctx.Err()
		}
	}
	sink := newDeviceEventSinkWithDial("quic-proxy", filepath.Join(t.TempDir(), "missing.sock"),
		statePath, dial)
	latency := int64(1)
	started := time.Now()
	for i := 0; i < 1000; i++ {
		sink.RecordQuic("203.0.113.9", "example.com", 443, "quic", &latency, "allowed")
	}
	if elapsed := time.Since(started); elapsed > time.Second {
		t.Fatalf("hot path blocked: %v", elapsed)
	}
	if sink.Stats().Dropped == 0 {
		t.Fatalf("expected overflow drops: %+v", sink.Stats())
	}
	unblock()
	done := make(chan struct{})
	go func() { sink.Close(); close(done) }()
	select {
	case <-done:
	case <-time.After(3 * time.Second):
		t.Fatal("Close blocked")
	}
}

func TestQuicProxyEventSinkRejectedHandshakeEmitsExactlyOneTLSHandshake(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E Sink Reject CA")
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, "127.0.0.1:1", func(cfg *Config) {
		cfg.deviceEvents = sink
	})
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	tlsCfg := &tls.Config{
		InsecureSkipVerify: true,
		NextProtos:         []string{"h3"},
		ServerName:         "127.0.0.1",
	}
	if conn, err := quic.DialAddr(ctx, proxyAddr, tlsCfg, &quic.Config{HandshakeIdleTimeout: 500 * time.Millisecond}); err == nil {
		_ = conn.CloseWithError(0, "")
		t.Fatal("QUIC handshake with IP-literal SNI unexpectedly succeeded")
	}
	envelopes := drainQEventsFor(t, sinkSrv, 700*time.Millisecond)
	events := allEventPayloads(envelopes)
	tlsBlocked := 0
	for _, ev := range events {
		if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "blocked" {
			tlsBlocked++
		}
		if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "failed" {
			t.Fatalf("duplicate/extra failed TLS_HANDSHAKE for rejected handshake: %+v", events)
		}
		if ev.Stage == "QUIC" {
			t.Fatalf("rejected handshake must not emit QUIC request event: %+v", events)
		}
	}
	if tlsBlocked != 1 {
		t.Fatalf("expected exactly one blocked TLS_HANDSHAKE event, got %d (%+v)", tlsBlocked, events)
	}
	if icap.hits() != 0 {
		t.Fatalf("rejected handshake reached ICAP: %d", icap.hits())
	}
}

func TestQuicProxyEventSinkFailedHandshakeEmitsExactlyOneTLSHandshake(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E Sink Fail CA")
	otherCA := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E Sink Other CA")
	sinkSrv := startQFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeQGateFile(t, statePath, []string{"device-1"}, time.Now())
	sink := newDeviceEventSink("quic-proxy", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, "127.0.0.1:1", func(cfg *Config) {
		cfg.deviceEvents = sink
	})
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	// Valid SNI succeeds in getConfigForClient, but the client rejects the
	// dynamically issued cert (wrong trusted CA) and aborts before Finished.
	tlsCfg := &tls.Config{
		RootCAs:    otherCA.pool(t),
		ServerName: "www.example.test",
		NextProtos: []string{"h3"},
		MinVersion: tls.VersionTLS13,
	}
	if conn, err := quic.DialAddr(ctx, proxyAddr, tlsCfg, &quic.Config{HandshakeIdleTimeout: 500 * time.Millisecond}); err == nil {
		_ = conn.CloseWithError(0, "")
		t.Fatal("QUIC handshake with untrusted cert unexpectedly succeeded")
	}
	envelopes := drainQEventsFor(t, sinkSrv, 900*time.Millisecond)
	events := allEventPayloads(envelopes)
	tlsFailed := 0
	for _, ev := range events {
		if ev.Stage == "TLS_HANDSHAKE" && ev.Decision == "failed" {
			tlsFailed++
		}
	}
	if tlsFailed != 1 {
		t.Fatalf("expected exactly one failed TLS_HANDSHAKE event, got %d (%+v)", tlsFailed, events)
	}
	if icap.hits() != 0 {
		t.Fatalf("failed handshake reached ICAP: %d", icap.hits())
	}
}

type fakeRemoteConn struct {
	addr net.Addr
}

func (c *fakeRemoteConn) Read(p []byte) (int, error)  { return 0, io.EOF }
func (c *fakeRemoteConn) Write(p []byte) (int, error) { return len(p), nil }
func (c *fakeRemoteConn) Close() error                { return nil }
func (c *fakeRemoteConn) LocalAddr() net.Addr {
	return &net.UDPAddr{IP: net.ParseIP("127.0.0.1"), Port: 443}
}
func (c *fakeRemoteConn) RemoteAddr() net.Addr               { return c.addr }
func (c *fakeRemoteConn) SetDeadline(t time.Time) error      { return nil }
func (c *fakeRemoteConn) SetReadDeadline(t time.Time) error  { return nil }
func (c *fakeRemoteConn) SetWriteDeadline(t time.Time) error { return nil }
