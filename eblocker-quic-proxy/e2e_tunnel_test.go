package main

import (
	"bufio"
	"bytes"
	"context"
	"crypto/tls"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
)

type wsUpstreamCapture struct {
	path   string
	query  string
	header http.Header
	key    string
}

type wsUpstream struct {
	addr   string
	ln     net.Listener
	hits   atomic.Int32
	mu     sync.Mutex
	caps   []wsUpstreamCapture
	conns  map[net.Conn]struct{}
	wg     sync.WaitGroup
	closed chan struct{}
}

func startWebSocketUpstream(t *testing.T, ca *testCA, handler func(req *http.Request, conn net.Conn, br *bufio.Reader)) *wsUpstream {
	t.Helper()
	leaf := testLeafPEM(t, ca, "www.example.test")
	ln, err := tls.Listen("tcp", "127.0.0.1:0", &tls.Config{
		MinVersion:   tls.VersionTLS12,
		Certificates: []tls.Certificate{leaf},
		NextProtos:   []string{"http/1.1"},
	})
	if err != nil {
		t.Fatalf("listen websocket upstream: %v", err)
	}
	u := &wsUpstream{
		addr:   ln.Addr().String(),
		ln:     ln,
		conns:  make(map[net.Conn]struct{}),
		closed: make(chan struct{}),
	}
	var once sync.Once
	closeAll := func() {
		once.Do(func() {
			close(u.closed)
			_ = ln.Close()
			u.mu.Lock()
			for conn := range u.conns {
				_ = conn.Close()
			}
			u.mu.Unlock()
			u.wg.Wait()
		})
	}
	t.Cleanup(closeAll)
	u.wg.Add(1)
	go func() {
		defer u.wg.Done()
		for {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			u.mu.Lock()
			u.conns[conn] = struct{}{}
			u.mu.Unlock()
			u.wg.Add(1)
			go func(conn net.Conn) {
				defer u.wg.Done()
				defer func() {
					u.mu.Lock()
					delete(u.conns, conn)
					u.mu.Unlock()
					_ = conn.Close()
				}()
				_ = conn.SetDeadline(time.Now().Add(5 * time.Second))
				br := bufio.NewReader(conn)
				req, err := http.ReadRequest(br)
				if err != nil {
					return
				}
				if req.Method != http.MethodGet || !strings.EqualFold(req.Header.Get("Upgrade"), "websocket") {
					_, _ = io.WriteString(conn, "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n")
					return
				}
				key := req.Header.Get("Sec-WebSocket-Key")
				u.hits.Add(1)
				u.mu.Lock()
				u.caps = append(u.caps, wsUpstreamCapture{
					path: req.URL.Path, query: req.URL.RawQuery, header: req.Header.Clone(), key: key,
				})
				u.mu.Unlock()
				var resp bytes.Buffer
				resp.WriteString("HTTP/1.1 101 Switching Protocols\r\n")
				resp.WriteString("Upgrade: websocket\r\n")
				resp.WriteString("Connection: Upgrade\r\n")
				fmt.Fprintf(&resp, "Sec-WebSocket-Accept: %s\r\n", websocketAccept(key))
				if strings.Contains(req.Header.Get("Sec-WebSocket-Protocol"), "chat") {
					resp.WriteString("Sec-WebSocket-Protocol: chat\r\n")
				}
				resp.WriteString("X-Upstream-Handshake: accepted\r\n\r\n")
				if _, err := conn.Write(resp.Bytes()); err != nil {
					return
				}
				_ = conn.SetDeadline(time.Time{})
				if handler != nil {
					handler(req, conn, br)
					return
				}
				_, _ = io.Copy(conn, br)
			}(conn)
		}
	}()
	return u
}

func (u *wsUpstream) snapshot() []wsUpstreamCapture {
	u.mu.Lock()
	defer u.mu.Unlock()
	return append([]wsUpstreamCapture(nil), u.caps...)
}

func openH3TunnelRequest(t *testing.T, ca *testCA, proxyAddr string, req *http.Request) (*http3.RequestStream, *http.Response, func()) {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	tlsCfg := &tls.Config{
		RootCAs:    ca.pool(t),
		MinVersion: tls.VersionTLS13,
		ServerName: "www.example.test",
		NextProtos: []string{http3.NextProtoH3},
	}
	qconn, err := quic.DialAddr(ctx, proxyAddr, tlsCfg, nil)
	if err != nil {
		t.Fatalf("QUIC dial proxy: %v", err)
	}
	tr := &http3.Transport{DisableCompression: true}
	cc := tr.NewClientConn(qconn)
	select {
	case <-cc.ReceivedSettings():
	case <-ctx.Done():
		_ = qconn.CloseWithError(0, "")
		t.Fatal("timed out waiting for HTTP/3 settings")
	}
	stream, err := cc.OpenRequestStream(ctx)
	if err != nil {
		_ = qconn.CloseWithError(0, "")
		t.Fatalf("open request stream: %v", err)
	}
	if err := stream.SendRequestHeader(req); err != nil {
		_ = qconn.CloseWithError(0, "")
		t.Fatalf("send request header: %v", err)
	}
	resp, err := stream.ReadResponse()
	if err != nil {
		_ = qconn.CloseWithError(0, "")
		t.Fatalf("read response: %v", err)
	}
	cleanup := func() {
		_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
		_ = tr.Close()
	}
	return stream, resp, cleanup
}

func webSocketConnectRequest(path, query string) *http.Request {
	u := &url.URL{Scheme: "https", Host: "www.example.test", Path: path, RawQuery: query}
	return &http.Request{
		Method: http.MethodConnect,
		Proto:  connectProtocolWebSocket,
		URL:    u,
		Host:   "www.example.test",
		Header: http.Header{
			"Origin":                 {"https://www.example.test"},
			"Sec-WebSocket-Version":  {"13"},
			"Sec-WebSocket-Protocol": {"chat"},
			"Cookie":                 {"sid=ws-secret"},
		},
	}
}

func TestE2E_WebSocketTunnelFiltersAndEchoes(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WebSocket CA")
	upstream := startWebSocketUpstream(t, ca, nil)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	var logBuf bytes.Buffer
	logger := log.New(&logBuf, "", 0)
	_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, func(cfg *Config) {
		cfg.Logger = logger
	})

	stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws", "token=top-secret"))
	defer cleanup()
	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(stream)
		t.Fatalf("status = %d body=%q, want 200", resp.StatusCode, body)
	}
	if resp.Header.Get("Sec-WebSocket-Protocol") != "chat" || resp.Header.Get("X-Upstream-Handshake") != "accepted" {
		t.Fatalf("tunnel handshake headers = %v", resp.Header)
	}
	for _, dropped := range []string{"Upgrade", "Connection", "Sec-WebSocket-Accept", "Content-Length"} {
		if resp.Header.Get(dropped) != "" {
			t.Fatalf("hop-by-hop/handshake-only header %q leaked: %v", dropped, resp.Header)
		}
	}

	if _, err := stream.Write([]byte("ping")); err != nil {
		t.Fatalf("write ping: %v", err)
	}
	buf := make([]byte, 4)
	if _, err := io.ReadFull(stream, buf); err != nil {
		t.Fatalf("read ping echo: %v", err)
	}
	if string(buf) != "ping" {
		t.Fatalf("ping echo = %q", buf)
	}
	if _, err := stream.Write([]byte("pong")); err != nil {
		t.Fatalf("write pong: %v", err)
	}
	if _, err := io.ReadFull(stream, buf); err != nil {
		t.Fatalf("read pong echo: %v", err)
	}
	if string(buf) != "pong" {
		t.Fatalf("pong echo = %q", buf)
	}
	if err := stream.Close(); err != nil {
		t.Fatalf("close client send side: %v", err)
	}
	if rest, err := io.ReadAll(stream); err != nil || len(rest) != 0 {
		t.Fatalf("rest after half-close = %q err=%v", rest, err)
	}

	if upstream.hits.Load() != 1 {
		t.Fatalf("upstream hits = %d", upstream.hits.Load())
	}
	ucaps := upstream.snapshot()
	if len(ucaps) != 1 || ucaps[0].path != "/ws" || ucaps[0].query != "token=top-secret" {
		t.Fatalf("upstream request = %+v", ucaps)
	}
	if ucaps[0].header.Get("Sec-WebSocket-Protocol") != "chat" || ucaps[0].header.Get("Origin") != "https://www.example.test" || ucaps[0].header.Get("Cookie") != "sid=ws-secret" {
		t.Fatalf("upstream headers = %v", ucaps[0].header)
	}
	if ucaps[0].key == "" || ucaps[0].header.Get("Sec-WebSocket-Version") != "13" || !strings.EqualFold(ucaps[0].header.Get("Upgrade"), "websocket") {
		t.Fatalf("upstream websocket handshake headers = %v key=%q", ucaps[0].header, ucaps[0].key)
	}

	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	if len(caps) != 2 || caps[0].Method != "REQMOD" || caps[1].Method != "RESPMOD" {
		t.Fatalf("ICAP exchanges = %+v", caps)
	}
	if caps[0].RequestLine != "CONNECT https://www.example.test/ws?token=top-secret HTTP/1.1" {
		t.Fatalf("ICAP REQMOD line = %q", caps[0].RequestLine)
	}
	if caps[0].RequestHeader.Get("Host") != "www.example.test" || caps[0].RequestHeader.Get("Cookie") != "sid=ws-secret" || len(caps[0].RequestBody) != 0 {
		t.Fatalf("ICAP REQMOD captured = %+v", caps[0])
	}
	if caps[1].RequestTarget != "https://www.example.test/ws?token=top-secret" || caps[1].ResponseStatus != http.StatusOK {
		t.Fatalf("ICAP RESPMOD target/status = %q/%d", caps[1].RequestTarget, caps[1].ResponseStatus)
	}
	if caps[1].ResponseHeader.Get("Sec-WebSocket-Protocol") != "chat" || caps[1].ResponseHeader.Get("Upgrade") != "" || caps[1].ResponseHeader.Get("Connection") != "" || caps[1].ResponseHeader.Get("Sec-WebSocket-Accept") != "" {
		t.Fatalf("ICAP RESPMOD headers = %v", caps[1].ResponseHeader)
	}
	if len(caps[1].ResponseBody) != 0 {
		t.Fatalf("ICAP RESPMOD body = %q", caps[1].ResponseBody)
	}
	logs := logBuf.String()
	for _, secret := range []string{"top-secret", "ws-secret", "/ws"} {
		if strings.Contains(logs, secret) {
			t.Fatalf("sensitive request data %q leaked into logs: %q", secret, logs)
		}
	}
}

func TestE2E_WebSocketUnchangedICAP200HandshakeStillTunnels(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS ICAP200 CA")
	upstream := startWebSocketUpstream(t, ca, nil)
	// Reproduce the real eBlocker 4.6.5 ICAP RESPMOD behavior for an unchanged
	// empty upgrade handshake: ICAP/1.0 200 OK with the identical HTTP response
	// headers plus Content-Length: 0 and null-body (instead of 204 No Content).
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "REQMOD" {
			return icap204Response()
		}
		return makeICAPResResponseHeaders(c.ResponseStatus, c.ResponseHeader.Clone(), nil)
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)

	stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws-icap200", "token=icap200"))
	defer cleanup()
	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(stream)
		t.Fatalf("status = %d body=%q, want 200", resp.StatusCode, body)
	}
	if resp.Header.Get("Sec-WebSocket-Protocol") != "chat" || resp.Header.Get("X-Upstream-Handshake") != "accepted" {
		t.Fatalf("handshake headers = %v", resp.Header)
	}
	if resp.Header.Get("Content-Length") != "" {
		t.Fatalf("normalized ICAP Content-Length leaked into tunnel response: %v", resp.Header)
	}
	if _, err := stream.Write([]byte("echo-me")); err != nil {
		t.Fatalf("write tunnel payload: %v", err)
	}
	if err := stream.Close(); err != nil {
		t.Fatalf("close client send side: %v", err)
	}
	reply, err := io.ReadAll(stream)
	if err != nil || string(reply) != "echo-me" {
		t.Fatalf("tunnel echo = %q err=%v", reply, err)
	}
	if icap.hits() != 2 {
		t.Fatalf("ICAP hits = %d, want REQMOD+RESPMOD", icap.hits())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 || len(caps) != 2 || caps[1].Method != "RESPMOD" || caps[1].ResponseStatus != http.StatusOK {
		t.Fatalf("ICAP capture = %+v errors=%v", caps, errs)
	}
}

func TestE2E_WebSocketICAPBlockModifiedRequestAndHostGuard(t *testing.T) {
	t.Run("blocked by REQMOD", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS Block CA")
		upstream := startWebSocketUpstream(t, ca, nil)
		blockedHead := "HTTP/1.1 307 Temporary Redirect\r\nLocation: about:blank\r\nCache-Control: no-store\r\nContent-Length: 0\r\n\r\n"
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return makeICAPResResponse(blockedHead, nil)
			}
			return icap204Response()
		})
		_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/blocked", ""))
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusTemporaryRedirect || len(body) != 0 || resp.Header.Get("Location") != "about:blank" {
			t.Fatalf("blocked response: status=%d body=%q headers=%v", resp.StatusCode, body, resp.Header)
		}
		if icap.hits() != 1 || upstream.hits.Load() != 0 {
			t.Fatalf("blocked CONNECT reached upstream/extra ICAP: icap=%d upstream=%d", icap.hits(), upstream.hits.Load())
		}
	})

	t.Run("modified request reaches upstream", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS Modify CA")
		upstream := startWebSocketUpstream(t, ca, nil)
		modifiedHead := "CONNECT https://www.example.test/ws-mod HTTP/1.1\r\n" +
			"Host: www.example.test\r\n" +
			"X-Policy: rewritten\r\n" +
			"Sec-WebSocket-Protocol: chat\r\n" +
			"Sec-WebSocket-Version: 13\r\n" +
			"\r\n"
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return makeICAPReqResponse(modifiedHead, nil)
			}
			return icap204Response()
		})
		_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws-original", ""))
		defer cleanup()
		if resp.StatusCode != http.StatusOK {
			body, _ := io.ReadAll(stream)
			t.Fatalf("modified CONNECT status=%d body=%q", resp.StatusCode, body)
		}
		if _, err := stream.Write([]byte("ok")); err != nil {
			t.Fatalf("write: %v", err)
		}
		buf := make([]byte, 2)
		if _, err := io.ReadFull(stream, buf); err != nil || string(buf) != "ok" {
			t.Fatalf("echo = %q err=%v", buf, err)
		}
		_ = stream.Close()
		ucaps := upstream.snapshot()
		if len(ucaps) != 1 || ucaps[0].path != "/ws-mod" || ucaps[0].header.Get("X-Policy") != "rewritten" {
			t.Fatalf("modified request not forwarded: %+v", ucaps)
		}
		caps, _ := icap.snapshot()
		if len(caps) < 1 || caps[0].RequestTarget != "https://www.example.test/ws-original" {
			t.Fatalf("ICAP original request not captured: %+v", caps)
		}
	})

	t.Run("modified request cannot change host", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS Guard CA")
		upstream := startWebSocketUpstream(t, ca, nil)
		evilHead := "CONNECT https://evil.example.test/ws HTTP/1.1\r\nHost: evil.example.test\r\n\r\n"
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return makeICAPReqResponse(evilHead, nil)
			}
			return icap204Response()
		})
		_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws", ""))
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusBadGateway || len(body) == 0 {
			t.Fatalf("host-changing modified request: status=%d body=%q", resp.StatusCode, body)
		}
		if upstream.hits.Load() != 0 {
			t.Fatalf("host-changing modified request reached upstream: %d", upstream.hits.Load())
		}
	})
}

func TestE2E_WebSocketHandshakeRESPMODPolicyAndFailure(t *testing.T) {
	t.Run("RESPMOD replaces handshake response", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS RESPMOD CA")
		upstream := startWebSocketUpstream(t, ca, nil)
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return icap204Response()
			}
			return makeICAPResResponseHeaders(http.StatusForbidden, http.Header{
				"Content-Type":   {"text/plain"},
				"Content-Length": {"7"},
			}, []byte("blocked"))
		})
		_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws-policy", ""))
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusForbidden || string(body) != "blocked" {
			t.Fatalf("RESPMOD replacement: status=%d body=%q", resp.StatusCode, body)
		}
		if upstream.hits.Load() != 1 || icap.hits() != 2 {
			t.Fatalf("hits upstream=%d icap=%d", upstream.hits.Load(), icap.hits())
		}
	})

	t.Run("RESPMOD failure fails closed", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS RESPMOD Fail CA")
		upstream := startWebSocketUpstream(t, ca, nil)
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return icap204Response()
			}
			return icap500Response()
		})
		_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws-fail", ""))
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusBadGateway || len(body) == 0 {
			t.Fatalf("RESPMOD failure response: status=%d body=%q", resp.StatusCode, body)
		}
		if upstream.hits.Load() != 1 {
			t.Fatalf("upstream hits = %d", upstream.hits.Load())
		}
	})
}

func TestE2E_WebSocketIdleTimeout(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS Idle CA")
	upstream := startWebSocketUpstream(t, ca, nil)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, func(cfg *Config) {
		cfg.TunnelIdleTimeout = 150 * time.Millisecond
	})
	stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/ws-idle", ""))
	defer cleanup()
	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(stream)
		t.Fatalf("status=%d body=%q", resp.StatusCode, body)
	}
	time.Sleep(400 * time.Millisecond)
	_ = stream.SetReadDeadline(time.Now().Add(2 * time.Second))
	buf := make([]byte, 1)
	if _, err := stream.Read(buf); err == nil {
		t.Fatal("idle WebSocket tunnel did not close")
	}
}

func TestE2E_WebSocketUpstreamHandshakeFailures(t *testing.T) {
	t.Run("non-101 response passes RESPMOD", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS Non101 CA")
		var upstreamHits atomic.Int32
		_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			upstreamHits.Add(1)
			w.Header().Set("Content-Type", "text/plain")
			w.WriteHeader(http.StatusNotFound)
			_, _ = io.WriteString(w, "not found")
		}))
		icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
		_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/no-ws", ""))
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusNotFound || string(body) != "not found" {
			t.Fatalf("non-101 response: status=%d body=%q", resp.StatusCode, body)
		}
		if upstreamHits.Load() != 1 {
			t.Fatalf("upstream hits = %d", upstreamHits.Load())
		}
		caps, errs := icap.snapshot()
		if len(errs) != 0 || len(caps) != 2 || caps[1].Method != "RESPMOD" {
			t.Fatalf("ICAP exchanges = %+v errors=%v", caps, errs)
		}
		if caps[1].ResponseStatus != http.StatusNotFound || string(caps[1].ResponseBody) != "not found" {
			t.Fatalf("ICAP RESPMOD captured status=%d body=%q", caps[1].ResponseStatus, caps[1].ResponseBody)
		}
	})

	t.Run("invalid 101 fails closed", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WS Bad101 CA")
		var upstreamHits atomic.Int32
		_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			upstreamHits.Add(1)
			hj, ok := w.(http.Hijacker)
			if !ok {
				t.Error("upstream test server does not support hijacking")
				return
			}
			conn, rw, err := hj.Hijack()
			if err != nil {
				return
			}
			defer conn.Close()
			_, _ = rw.WriteString("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: wrong-accept\r\n\r\n")
			_ = rw.Flush()
		}))
		icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
		_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, webSocketConnectRequest("/bad-101", ""))
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusBadGateway || len(body) == 0 {
			t.Fatalf("invalid 101 response: status=%d body=%q", resp.StatusCode, body)
		}
		if upstreamHits.Load() != 1 || icap.hits() != 1 {
			t.Fatalf("invalid 101 hits upstream=%d icap=%d", upstreamHits.Load(), icap.hits())
		}
	})
}

func TestE2E_GenericConnectAndUnknownProtocolRejected(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "CONNECT Reject CA")
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)

	t.Run("plain CONNECT", func(t *testing.T) {
		req, err := http.NewRequest(http.MethodConnect, "https://www.example.test", nil)
		if err != nil {
			t.Fatal(err)
		}
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, req)
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusMethodNotAllowed || len(body) == 0 {
			t.Fatalf("plain CONNECT status=%d body=%q", resp.StatusCode, body)
		}
	})
	t.Run("unknown extended protocol", func(t *testing.T) {
		req := &http.Request{
			Method: http.MethodConnect,
			Proto:  "connect-udp",
			URL:    &url.URL{Scheme: "https", Host: "www.example.test", Path: "/masque"},
			Host:   "www.example.test",
		}
		stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, req)
		defer cleanup()
		body, _ := io.ReadAll(stream)
		if resp.StatusCode != http.StatusMethodNotAllowed || len(body) == 0 {
			t.Fatalf("connect-udp status=%d body=%q", resp.StatusCode, body)
		}
	})
	if icap.hits() != 0 || upstreamHits.Load() != 0 {
		t.Fatalf("rejected CONNECT reached icap=%d upstream=%d", icap.hits(), upstreamHits.Load())
	}
}

func TestE2E_ExtendedConnectHostMismatchRejectedBeforeICAP(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "CONNECT Mismatch CA")
	upstream := startWebSocketUpstream(t, ca, nil)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstream.addr, nil)
	req := webSocketConnectRequest("/ws", "")
	req.Host = "other.example.test"
	stream, resp, cleanup := openH3TunnelRequest(t, ca, proxyAddr, req)
	defer cleanup()
	body, _ := io.ReadAll(stream)
	if resp.StatusCode != http.StatusMisdirectedRequest {
		t.Fatalf("mismatched extended CONNECT status=%d body=%q", resp.StatusCode, body)
	}
	if icap.hits() != 0 || upstream.hits.Load() != 0 {
		t.Fatalf("mismatch reached icap=%d upstream=%d", icap.hits(), upstream.hits.Load())
	}
}
