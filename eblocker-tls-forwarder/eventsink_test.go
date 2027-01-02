package main

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"
)

type receivedEnvelope struct {
	env sinkEnvelope
	raw string
}

type fakeEventSink struct {
	path   string
	ln     net.Listener
	ch     chan receivedEnvelope
	wg     sync.WaitGroup
	mu     sync.Mutex
	conns  map[net.Conn]struct{}
	closed chan struct{}
}

func startFakeEventSink(t *testing.T) *fakeEventSink {
	t.Helper()
	path := filepath.Join(t.TempDir(), "events.sock")
	ln, err := net.Listen("unix", path)
	if err != nil {
		t.Fatalf("listen unix: %v", err)
	}
	f := &fakeEventSink{path: path, ln: ln, ch: make(chan receivedEnvelope, 128),
		conns: make(map[net.Conn]struct{}), closed: make(chan struct{})}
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
				case f.ch <- receivedEnvelope{env: env, raw: string(data)}:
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

func writeGateFile(t *testing.T, path string, devices []string, updatedAt time.Time) {
	t.Helper()
	data, err := json.Marshal(sinkGateFile{V: 1, UpdatedAt: updatedAt, Devices: devices})
	if err != nil {
		t.Fatalf("marshal gate: %v", err)
	}
	if err := os.WriteFile(path, data, 0o600); err != nil {
		t.Fatalf("write gate: %v", err)
	}
}

func waitEnvelope(t *testing.T, f *fakeEventSink, match func(receivedEnvelope) bool, timeout time.Duration) receivedEnvelope {
	t.Helper()
	deadline := time.After(timeout)
	for {
		select {
		case got := <-f.ch:
			if match(got) {
				return got
			}
		case <-deadline:
			t.Fatal("timed out waiting for envelope")
		}
	}
}

func TestTLSForwarderEventSinkEmitsMetadataOnlyAndScrubsDeviceHeader(t *testing.T) {
	sinkSrv := startFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeGateFile(t, statePath, []string{"dev-1"}, time.Now())
	sink := newDeviceEventSink("tls-forwarder", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)

	var seenDeviceHeader string
	origin := httptest.NewUnstartedServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		seenDeviceHeader = r.Header.Get("X-eBlocker-Device-Id")
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ok"))
	}))
	origin.EnableHTTP2 = true
	origin.TLS = nil
	origin.StartTLS()
	defer origin.Close()

	ft, err := NewFingerprintTransport(Config{
		Fingerprint:   "chrome",
		DialTimeout:   5 * time.Second,
		HeaderTimeout: 5 * time.Second,
		IdleTimeout:   30 * time.Second,
		RootCAs:       buildTestPool(t, origin.Certificate()),
		DeviceEvents:  sink,
	})
	if err != nil {
		t.Fatalf("NewFingerprintTransport: %v", err)
	}
	t.Cleanup(ft.CloseIdleConnections)
	fwd := httptest.NewServer(NewForwarderHandler(ft, 5*time.Second, false))
	t.Cleanup(fwd.Close)
	fwdURL, _ := url.Parse(fwd.URL)
	originURL, _ := url.Parse(origin.URL)

	hdrs := http.Header{}
	hdrs.Set("X-eBlocker-Device-Id", "dev-1")
	hdrs.Set("Cookie", "session=super-secret-cookie")
	hdrs.Set("Authorization", "Bearer super-secret-token")
	resp, body := squidCachePeerDo(t, fwdURL.Host, http.MethodGet,
		originURL.String()+"/private/path?token=query-secret", hdrs, nil)
	if resp.StatusCode != http.StatusOK || string(body) != "ok" {
		t.Fatalf("unexpected response %d %q", resp.StatusCode, string(body))
	}
	if seenDeviceHeader != "" {
		t.Fatalf("device header leaked upstream: %q", seenDeviceHeader)
	}

	got := waitEnvelope(t, sinkSrv, func(e receivedEnvelope) bool { return e.env.Type == "" }, 5*time.Second)
	if got.env.Source != "tls-forwarder" {
		t.Fatalf("source = %q", got.env.Source)
	}
	if got.env.DeviceID != "dev-1" {
		t.Fatalf("deviceId = %q", got.env.DeviceID)
	}
	if len(got.env.Events) != 1 {
		t.Fatalf("events = %d (%s)", len(got.env.Events), got.raw)
	}
	ev := got.env.Events[0]
	wantPort, _ := strconv.Atoi(originURL.Port())
	if ev.Stage != "TLS_HANDSHAKE" || ev.Domain != "127.0.0.1" || ev.Port != wantPort ||
		ev.Transport != "tcp" || ev.Decision != "ok" || ev.LatencyMs == nil {
		t.Fatalf("unexpected event: %+v raw=%s", ev, got.raw)
	}
	if _, err := time.Parse(time.RFC3339Nano, ev.TS); err != nil {
		t.Fatalf("invalid ts %q: %v", ev.TS, err)
	}
	for _, forbidden := range []string{"private", "path", "token", "query-secret", "Cookie",
		"super-secret", "Authorization", "Bearer", "BEGIN CERTIFICATE"} {
		if strings.Contains(got.raw, forbidden) {
			t.Fatalf("event envelope leaked %q: %s", forbidden, got.raw)
		}
	}
}

func TestTLSForwarderEventSinkRecordsFailureAndTimeoutOutcomes(t *testing.T) {
	sinkSrv := startFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeGateFile(t, statePath, []string{"dev-1"}, time.Now())
	sink := newDeviceEventSink("tls-forwarder", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)

	// Blackhole TCP listener accepts but never completes a TLS handshake.
	blackhole, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen blackhole: %v", err)
	}
	defer blackhole.Close()
	go func() {
		for {
			conn, err := blackhole.Accept()
			if err != nil {
				return
			}
			go func() {
				defer conn.Close()
				time.Sleep(2 * time.Second)
			}()
		}
	}()

	ft, err := NewFingerprintTransport(Config{
		Fingerprint:   "chrome",
		DialTimeout:   100 * time.Millisecond,
		HeaderTimeout: 500 * time.Millisecond,
		IdleTimeout:   5 * time.Second,
		DeviceEvents:  sink,
	})
	if err != nil {
		t.Fatalf("NewFingerprintTransport: %v", err)
	}
	t.Cleanup(ft.CloseIdleConnections)

	req, _ := http.NewRequest(http.MethodGet, "https://"+blackhole.Addr().String()+"/secret?x=1", nil)
	timeoutCtx, cancel := context.WithTimeout(context.Background(), 100*time.Millisecond)
	defer cancel()
	req = req.WithContext(withEventDeviceID(timeoutCtx, "dev-1"))
	req.Header.Set("X-e-Blocker-Ignored", "value")
	if _, err := ft.RoundTrip(req); err == nil {
		t.Fatal("expected handshake failure")
	}
	got := waitEnvelope(t, sinkSrv, func(e receivedEnvelope) bool {
		return e.env.Type == "" && len(e.env.Events) == 1
	}, 5*time.Second)
	ev := got.env.Events[0]
	if ev.Decision != "timeout" {
		t.Fatalf("decision = %q, want timeout (raw=%s)", ev.Decision, got.raw)
	}
	if ev.Domain != "127.0.0.1" {
		t.Fatalf("domain = %q", ev.Domain)
	}
	if strings.Contains(got.raw, "secret") || strings.Contains(got.raw, "x=1") {
		t.Fatalf("leaked request content: %s", got.raw)
	}

	// Immediate connection refusal yields failed.
	closedLn, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	closedAddr := closedLn.Addr().String()
	_ = closedLn.Close()
	req2, _ := http.NewRequest(http.MethodGet, "https://"+closedAddr+"/", nil)
	req2 = req2.WithContext(withEventDeviceID(req2.Context(), "dev-1"))
	if _, err := ft.RoundTrip(req2); err == nil {
		t.Fatal("expected connection failure")
	}
	failEnv := waitEnvelope(t, sinkSrv, func(e receivedEnvelope) bool {
		return e.env.Type == "" && len(e.env.Events) == 1 && e.env.Events[0].Decision == "failed"
	}, 5*time.Second)
	if failEnv.env.DeviceID != "dev-1" {
		t.Fatalf("device = %q", failEnv.env.DeviceID)
	}
}

func TestTLSForwarderEventSinkIsInertWithoutRegistrationAndDropsWithoutDevice(t *testing.T) {
	sinkSrv := startFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	// Stale registration must be ignored.
	writeGateFile(t, statePath, []string{"dev-1"}, time.Now().Add(-time.Minute))
	sink := newDeviceEventSink("tls-forwarder", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	latency := int64(5)
	sink.RecordTLSHandshake("dev-1", "example.com", 443, "tcp", &latency, "ok")
	if stats := sink.Stats(); stats.InactiveDropped != 1 || stats.Sent != 0 {
		t.Fatalf("stale gate must be inert: %+v", stats)
	}
	select {
	case got := <-sinkSrv.ch:
		t.Fatalf("unexpected envelope for stale gate: %+v", got.env)
	case <-time.After(250 * time.Millisecond):
	}

	// Active gate but no device attribution on request -> no event emitted.
	writeGateFile(t, statePath, []string{"dev-1"}, time.Now())
	// Wait for the gate poll to observe the active file.
	deadline := time.Now().Add(2 * time.Second)
	for !sink.isActive("dev-1") && time.Now().Before(deadline) {
		time.Sleep(10 * time.Millisecond)
	}
	if !sink.isActive("dev-1") {
		t.Fatal("sink did not observe active gate")
	}
	origin := httptest.NewUnstartedServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
	}))
	origin.StartTLS()
	defer origin.Close()
	pool := buildTestPool(t, origin.Certificate())
	ft, err := NewFingerprintTransport(Config{
		Fingerprint:   "chrome",
		DialTimeout:   5 * time.Second,
		HeaderTimeout: 5 * time.Second,
		IdleTimeout:   30 * time.Second,
		RootCAs:       pool,
		DeviceEvents:  sink,
	})
	if err != nil {
		t.Fatalf("NewFingerprintTransport: %v", err)
	}
	t.Cleanup(ft.CloseIdleConnections)
	fwd := httptest.NewServer(NewForwarderHandler(ft, 5*time.Second, false))
	t.Cleanup(fwd.Close)
	fwdURL, _ := url.Parse(fwd.URL)
	resp, _ := squidCachePeerDo(t, fwdURL.Host, http.MethodGet, origin.URL+"/no-device", http.Header{}, nil)
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	// Drain heartbeats; no event envelope may appear without device attribution.
	for {
		select {
		case got := <-sinkSrv.ch:
			if got.env.Type == "" {
				t.Fatalf("event emitted without device attribution: %s", got.raw)
			}
		case <-time.After(300 * time.Millisecond):
			return
		}
	}
}

func TestTLSForwarderEventSinkOverflowIsNonBlockingAndVisibleInStats(t *testing.T) {
	statePath := filepath.Join(t.TempDir(), "active.json")
	writeGateFile(t, statePath, []string{"dev-1"}, time.Now())
	release := make(chan struct{})
	var releaseOnce sync.Once
	unblock := func() { releaseOnce.Do(func() { close(release) }) }
	t.Cleanup(unblock)
	dial := func(ctx context.Context, network, addr string) (net.Conn, error) {
		select {
		case <-release:
			return nil, errors.New("fake sink unavailable")
		case <-ctx.Done():
			return nil, ctx.Err()
		}
	}
	sink := newDeviceEventSinkWithDial("tls-forwarder", filepath.Join(t.TempDir(), "absent.sock"),
		statePath, dial)
	latency := int64(1)
	started := time.Now()
	for i := 0; i < 1000; i++ {
		sink.RecordTLSHandshake("dev-1", "example.com", 443, "tcp", &latency, "ok")
	}
	if elapsed := time.Since(started); elapsed > time.Second {
		t.Fatalf("hot path blocked on sink: %v", elapsed)
	}
	stats := sink.Stats()
	if stats.Dropped == 0 {
		t.Fatalf("expected queue overflow drops, stats=%+v", stats)
	}
	if stats.InactiveDropped != 0 {
		t.Fatalf("unexpected inactive drops: %+v", stats)
	}
	unblock()
	done := make(chan struct{})
	go func() {
		sink.Close()
		close(done)
	}()
	select {
	case <-done:
	case <-time.After(3 * time.Second):
		t.Fatal("sink Close blocked")
	}
	stats = sink.Stats()
	if stats.Failed == 0 {
		t.Fatalf("expected failed sends to be counted, stats=%+v", stats)
	}
	// Record after Close is a safe no-op.
	sink.RecordTLSHandshake("dev-1", "example.com", 443, "tcp", &latency, "ok")
}

func TestTLSForwarderEventSinkRecordingEnabledGateWorksWithoutActiveRun(t *testing.T) {
	sinkSrv := startFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "device-analysis-active.json")
	// Java publishes the union of active-run and recording-enabled device ids
	// in the same version-1 device list (device ids only).
	writeGateFile(t, statePath, []string{"recording-device"}, time.Now())
	sink := newDeviceEventSink("tls-forwarder", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)

	hb := waitEnvelope(t, sinkSrv, func(e receivedEnvelope) bool {
		return e.env.Type == "heartbeat"
	}, 3*time.Second)
	if hb.env.Source != "tls-forwarder" {
		t.Fatalf("heartbeat source = %q", hb.env.Source)
	}
	if strings.Contains(hb.raw, "recording-device") || strings.Contains(hb.raw, "203.0.113") {
		t.Fatalf("heartbeat must not carry device ids or clients: %s", hb.raw)
	}
	latency := int64(4)
	sink.RecordTLSHandshake("recording-device", "music.example", 443, "tcp", &latency, "ok")
	got := waitEnvelope(t, sinkSrv, func(e receivedEnvelope) bool {
		return e.env.Type == "" && len(e.env.Events) == 1
	}, 3*time.Second)
	if got.env.DeviceID != "recording-device" {
		t.Fatalf("deviceId = %q", got.env.DeviceID)
	}
	ev := got.env.Events[0]
	if ev.Stage != "TLS_HANDSHAKE" || ev.Domain != "music.example" || ev.Decision != "ok" {
		t.Fatalf("unexpected TLS event for recording device: %+v", ev)
	}
	if strings.Contains(got.raw, "path") || strings.Contains(got.raw, "203.0.113") ||
		strings.Contains(got.raw, "http") {
		t.Fatalf("recording-device envelope leaked content: %s", got.raw)
	}

	// Recording disabled for all devices removes the gate file: sink becomes inert.
	if err := os.Remove(statePath); err != nil {
		t.Fatalf("remove gate: %v", err)
	}
	deadline := time.Now().Add(2 * time.Second)
	for sink.isActive("recording-device") && time.Now().Before(deadline) {
		time.Sleep(10 * time.Millisecond)
	}
	if sink.isActive("recording-device") {
		t.Fatal("sink stayed active after gate removal")
	}
	before := sink.Stats().InactiveDropped
	sink.RecordTLSHandshake("recording-device", "blocked.example", 443, "tcp", &latency, "ok")
	if sink.Stats().InactiveDropped != before+1 {
		t.Fatalf("recording-off gate was not inert: %+v", sink.Stats())
	}
}

func TestTLSForwarderEventSinkHeartbeatsOnlyWhileCaptureActive(t *testing.T) {
	sinkSrv := startFakeEventSink(t)
	statePath := filepath.Join(t.TempDir(), "active.json")
	sink := newDeviceEventSink("tls-forwarder", sinkSrv.path, statePath)
	t.Cleanup(sink.Close)
	select {
	case got := <-sinkSrv.ch:
		t.Fatalf("heartbeat sent without active capture: %+v", got.env)
	case <-time.After(200 * time.Millisecond):
	}
	writeGateFile(t, statePath, []string{"dev-1"}, time.Now())
	hb := waitEnvelope(t, sinkSrv, func(e receivedEnvelope) bool { return e.env.Type == "heartbeat" }, 3*time.Second)
	if hb.env.Source != "tls-forwarder" {
		t.Fatalf("heartbeat source = %q", hb.env.Source)
	}
	if strings.Contains(hb.raw, "dev-1") || strings.Contains(hb.raw, "events") {
		t.Fatalf("heartbeat must not carry devices or events: %s", hb.raw)
	}
	// Device not listed in the active registration is inert.
	before := sink.Stats().InactiveDropped
	latency := int64(2)
	sink.RecordTLSHandshake("dev-2", "example.com", 443, "tcp", &latency, "ok")
	if sink.Stats().InactiveDropped != before+1 {
		t.Fatalf("device not registered was not inert: %+v", sink.Stats())
	}
}
