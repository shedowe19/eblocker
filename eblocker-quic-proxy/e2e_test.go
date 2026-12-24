package main

import (
	"bufio"
	"bytes"
	"context"
	"crypto/sha256"
	"crypto/tls"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
)

type capturedICAP struct {
	Method         string
	URI            string
	TopHeader      http.Header
	RequestLine    string
	RequestMethod  string
	RequestTarget  string
	RequestHeader  http.Header
	RequestBody    []byte
	ResponseLine   string
	ResponseStatus int
	ResponseHeader http.Header
	ResponseBody   []byte
}

func (c capturedICAP) clientIP() string {
	return c.TopHeader.Get("X-Client-IP")
}

type fakeICAP struct {
	addr string
	ln   net.Listener

	mu       sync.Mutex
	handler  func(capturedICAP) []byte
	requests []capturedICAP
	errors   []error
	conns    map[net.Conn]struct{}
	closed   chan struct{}
	wg       sync.WaitGroup
}

func newFakeICAP(t *testing.T, handler func(capturedICAP) []byte) *fakeICAP {
	t.Helper()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen fake ICAP: %v", err)
	}
	f := &fakeICAP{
		addr:    ln.Addr().String(),
		ln:      ln,
		handler: handler,
		conns:   make(map[net.Conn]struct{}),
		closed:  make(chan struct{}),
	}
	t.Cleanup(func() { f.Close() })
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
					conn.Close()
				}()
				if err := f.serveConn(conn); err != nil {
					f.mu.Lock()
					f.errors = append(f.errors, err)
					f.mu.Unlock()
				}
			}()
		}
	}()
	return f
}

func (f *fakeICAP) Close() {
	f.mu.Lock()
	select {
	case <-f.closed:
		f.mu.Unlock()
		return
	default:
		close(f.closed)
	}
	_ = f.ln.Close()
	for conn := range f.conns {
		_ = conn.Close()
	}
	f.mu.Unlock()
	f.wg.Wait()
}

func (f *fakeICAP) setHandler(handler func(capturedICAP) []byte) {
	f.mu.Lock()
	f.handler = handler
	f.mu.Unlock()
}

func (f *fakeICAP) serveConn(conn net.Conn) error {
	_ = conn.SetReadDeadline(time.Now().Add(5 * time.Second))
	br := bufio.NewReader(conn)
	line, err := readLineLimited(br, maxICAPLineBytes)
	if err != nil {
		return fmt.Errorf("read ICAP request line: %w", err)
	}
	parts := strings.SplitN(line, " ", 3)
	if len(parts) != 3 || (parts[0] != "REQMOD" && parts[0] != "RESPMOD") {
		return fmt.Errorf("invalid fake ICAP request line %q", line)
	}
	top, _, err := readHeadersLimited(br, maxICAPHeaderBytes)
	if err != nil {
		return fmt.Errorf("read ICAP headers: %w", err)
	}
	capt := capturedICAP{
		Method:    parts[0],
		URI:       parts[1],
		TopHeader: top,
	}
	entries, err := parseEncapsulatedHeader(top.Get("Encapsulated"))
	if err != nil {
		return fmt.Errorf("parse ICAP Encapsulated: %w", err)
	}
	for _, entry := range entries {
		switch entry.name {
		case "req-hdr":
			first, headers, _, err := readHTTPHeadBlock(br, maxICAPHeaderBytes)
			if err != nil {
				return fmt.Errorf("read req-hdr: %w", err)
			}
			capt.RequestLine = first
			capt.RequestHeader = headers
			fields := strings.SplitN(first, " ", 3)
			if len(fields) == 3 {
				capt.RequestMethod = fields[0]
				capt.RequestTarget = fields[1]
			}
		case "res-hdr":
			first, headers, _, err := readHTTPHeadBlock(br, maxICAPHeaderBytes)
			if err != nil {
				return fmt.Errorf("read res-hdr: %w", err)
			}
			capt.ResponseLine = first
			capt.ResponseHeader = headers
			fields := strings.SplitN(first, " ", 3)
			if len(fields) >= 2 {
				capt.ResponseStatus, _ = strconv.Atoi(fields[1])
			}
		case "req-body":
			body, _, err := readIEBody(br, 32<<20)
			if err != nil {
				return fmt.Errorf("read req-body: %w", err)
			}
			capt.RequestBody = body
		case "res-body":
			body, _, err := readIEBody(br, 32<<20)
			if err != nil {
				return fmt.Errorf("read res-body: %w", err)
			}
			capt.ResponseBody = body
		case "null-body":
		}
	}
	f.mu.Lock()
	f.requests = append(f.requests, capt)
	handler := f.handler
	f.mu.Unlock()
	if handler == nil {
		_, err = conn.Write(icap204Response())
		return err
	}
	reply := handler(capt)
	if reply == nil {
		reply = icap204Response()
	}
	_, err = conn.Write(reply)
	return err
}

func (f *fakeICAP) snapshot() ([]capturedICAP, []error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]capturedICAP(nil), f.requests...), append([]error(nil), f.errors...)
}

func (f *fakeICAP) hits() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return len(f.requests)
}

func icap204Response() []byte {
	return []byte("ICAP/1.0 204 No Content\r\nService-ID: eblocker-test\r\nEncapsulated: null-body=0\r\n\r\n")
}

func icap500Response() []byte {
	return []byte("ICAP/1.0 500 Server Error\r\nEncapsulated: null-body=0\r\n\r\n")
}

func makeICAPResResponse(httpHead string, body []byte) []byte {
	var buf bytes.Buffer
	buf.WriteString("ICAP/1.0 200 OK\r\nService-ID: eblocker-test\r\n")
	if len(body) > 0 {
		fmt.Fprintf(&buf, "Encapsulated: res-hdr=0, res-body=%d\r\n\r\n", len(httpHead))
		buf.WriteString(httpHead)
		writeIEBody(&buf, body)
	} else {
		fmt.Fprintf(&buf, "Encapsulated: res-hdr=0, null-body=%d\r\n\r\n", len(httpHead))
		buf.WriteString(httpHead)
	}
	return buf.Bytes()
}

func makeICAPResResponseHeaders(status int, headers http.Header, body []byte) []byte {
	head, err := encodeHTTPResponseHead(&HTTPResponseMessage{StatusCode: status, Header: headers, Body: body})
	if err != nil {
		panic(err)
	}
	return makeICAPResResponse(string(head), body)
}

func makeICAPReqResponse(httpHead string, body []byte) []byte {
	var buf bytes.Buffer
	buf.WriteString("ICAP/1.0 200 OK\r\nService-ID: eblocker-test\r\n")
	if len(body) > 0 {
		fmt.Fprintf(&buf, "Encapsulated: req-hdr=0, req-body=%d\r\n\r\n", len(httpHead))
		buf.WriteString(httpHead)
		writeIEBody(&buf, body)
	} else {
		fmt.Fprintf(&buf, "Encapsulated: req-hdr=0, null-body=%d\r\n\r\n", len(httpHead))
		buf.WriteString(httpHead)
	}
	return buf.Bytes()
}

func startUpstreamHTTP2(t *testing.T, ca *testCA, handler http.Handler) (*httptest.Server, string) {
	t.Helper()
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 8)
	if err != nil {
		t.Fatalf("NewCertAuthority for upstream: %v", err)
	}
	leaf, err := authority.LeafForSNI("www.example.test")
	if err != nil {
		t.Fatalf("upstream leaf: %v", err)
	}
	srv := httptest.NewUnstartedServer(handler)
	srv.EnableHTTP2 = true
	srv.TLS = &tls.Config{
		MinVersion:   tls.VersionTLS12,
		Certificates: []tls.Certificate{leaf},
	}
	srv.StartTLS()
	t.Cleanup(srv.Close)
	return srv, srv.Listener.Addr().String()
}

func startProxy(t *testing.T, ca *testCA, icapAddr, upstreamAddr string, modify func(*Config)) (*Proxy, string) {
	t.Helper()
	cfg := DefaultConfig()
	cfg.ListenAddr = "127.0.0.1:0"
	cfg.ICAPAddr = icapAddr
	cfg.CACertPath = ca.certFile
	cfg.CAKeyPath = ca.keyFile
	cfg.UpstreamRootCAs = ca.pool(t)
	cfg.MaxICAPBody = 2 << 20
	cfg.ReadTimeout = 2 * time.Second
	cfg.UpstreamHeaderTimeout = 2 * time.Second
	cfg.Logger = log.New(io.Discard, "", 0)
	cfg.UpstreamDialContext = func(ctx context.Context, network, addr string) (net.Conn, error) {
		dialer := &net.Dialer{Timeout: 2 * time.Second}
		return dialer.DialContext(ctx, "tcp", upstreamAddr)
	}
	if modify != nil {
		modify(&cfg)
	}
	proxy, err := NewProxy(cfg)
	if err != nil {
		t.Fatalf("NewProxy: %v", err)
	}
	addr, err := proxy.Listen()
	if err != nil {
		t.Fatalf("proxy Listen: %v", err)
	}
	serveDone := make(chan error, 1)
	go func() { serveDone <- proxy.Serve() }()
	t.Cleanup(func() {
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		defer cancel()
		_ = proxy.Shutdown(ctx)
		select {
		case err := <-serveDone:
			if err != nil {
				t.Errorf("proxy Serve returned error: %v", err)
			}
		case <-time.After(3 * time.Second):
			t.Error("proxy Serve did not stop")
		}
	})
	return proxy, addr.String()
}

func newH3Client(t *testing.T, ca *testCA, proxyAddr string) *http.Client {
	t.Helper()
	pool := ca.pool(t)
	// HTTP/3 client setup follows quic-go v0.61.0 docs:
	// https://github.com/quic-go/docs/blob/master/content/docs/http3/client.md
	transport := &http3.Transport{
		TLSClientConfig: &tls.Config{
			RootCAs:    pool,
			MinVersion: tls.VersionTLS13,
		},
		DisableCompression: true,
		Dial: func(ctx context.Context, _ string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error) {
			return quic.DialAddr(ctx, proxyAddr, tlsCfg, quicCfg)
		},
	}
	client := &http.Client{
		Transport: transport,
		CheckRedirect: func(req *http.Request, via []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	t.Cleanup(func() { _ = transport.Close() })
	return client
}

func readAllResponse(t *testing.T, resp *http.Response) []byte {
	t.Helper()
	defer resp.Body.Close()
	data, err := io.ReadAll(resp.Body)
	if err != nil {
		t.Fatalf("read response body: %v", err)
	}
	return data
}

func TestE2E_ICAP200BlockedResponseAndRequestShape(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	var upstreamHits atomic.Int32
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)

	blockedHTTPHead := "HTTP/1.1 307 Temporary Redirect\r\n" +
		"Location: about:blank\r\n" +
		"Cache-Control: no-store\r\n" +
		"Content-Length: 0\r\n" +
		"\r\n"
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "REQMOD" {
			return makeICAPResResponse(blockedHTTPHead, nil)
		}
		return icap204Response()
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	req, err := http.NewRequest(http.MethodGet, "https://www.example.test/ads/banner.js?slot=1&secret=do-not-log", nil)
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("User-Agent", "eBlocker-QUIC-Test/1.0")
	req.Header.Set("Accept", "application/javascript")
	req.Header.Set("Cookie", "sid=super-secret-cookie")
	req.Header.Set("X-Custom", "custom-value")
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusTemporaryRedirect {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	if resp.Header.Get("Location") != "about:blank" || resp.Header.Get("Cache-Control") != "no-store" {
		t.Fatalf("headers = %v", resp.Header)
	}
	if len(body) != 0 {
		t.Fatalf("body = %q", body)
	}
	if upstreamHits.Load() != 0 {
		t.Fatalf("upstream was contacted %d times for a blocked request", upstreamHits.Load())
	}
	if icap.hits() != 1 {
		t.Fatalf("ICAP hits = %d", icap.hits())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("fake ICAP errors: %v", errs)
	}
	c := caps[0]
	if c.Method != "REQMOD" {
		t.Fatalf("ICAP method = %q", c.Method)
	}
	if c.URI != "icap://"+icap.addr+"/request" {
		t.Fatalf("ICAP URI = %q", c.URI)
	}
	if c.TopHeader.Get("Host") != icap.addr || c.TopHeader.Get("Allow") != "204" {
		t.Fatalf("ICAP headers = %v", c.TopHeader)
	}
	if c.clientIP() != "127.0.0.1" {
		t.Fatalf("X-Client-IP = %q", c.clientIP())
	}
	if c.RequestLine != "GET https://www.example.test/ads/banner.js?slot=1&secret=do-not-log HTTP/1.1" {
		t.Fatalf("encapsulated request line = %q", c.RequestLine)
	}
	if c.RequestHeader.Get("Host") != "www.example.test" {
		t.Fatalf("encapsulated Host = %q", c.RequestHeader.Get("Host"))
	}
	if c.RequestHeader.Get("User-Agent") != "eBlocker-QUIC-Test/1.0" || c.RequestHeader.Get("Accept") != "application/javascript" || c.RequestHeader.Get("Cookie") != "sid=super-secret-cookie" || c.RequestHeader.Get("X-Custom") != "custom-value" {
		t.Fatalf("encapsulated request headers = %v", c.RequestHeader)
	}
	if len(c.RequestBody) != 0 {
		t.Fatalf("unexpected request body: %q", c.RequestBody)
	}
}

func TestE2E_ICAP200ResponsePreservesStatusHeadersAndBody(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		t.Error("upstream must not be called when ICAP returns a response")
		w.WriteHeader(http.StatusInternalServerError)
	}))
	rawBody := []byte{0x1f, 0x8b, 0x08, 0x00, 0xde, 0xad, 0xbe, 0xef}
	headers := http.Header{
		"Content-Type":     {"text/html; charset=utf-8"},
		"Content-Encoding": {"gzip"},
		"Set-Cookie":       {"one=1; Path=/", "two=2; HttpOnly"},
		"X-Block-Page":     {"yes"},
	}
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method != "REQMOD" {
			return icap204Response()
		}
		return makeICAPResResponseHeaders(http.StatusOK, headers, rawBody)
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	resp, err := client.Get("https://www.example.test/page")
	if err != nil {
		t.Fatalf("client.Get: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	if resp.Header.Get("Content-Encoding") != "gzip" || resp.Header.Get("X-Block-Page") != "yes" {
		t.Fatalf("headers = %v", resp.Header)
	}
	if cookies := resp.Header.Values("Set-Cookie"); len(cookies) != 2 || cookies[0] != "one=1; Path=/" || cookies[1] != "two=2; HttpOnly" {
		t.Fatalf("Set-Cookie = %v", cookies)
	}
	if !bytes.Equal(body, rawBody) {
		t.Fatalf("body = %x, want %x", body, rawBody)
	}
}

func TestE2E_ICAP200ModifiedRequestStrippedAndSentUpstreamOverHTTP2(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	type upstreamCapture struct {
		proto  int
		method string
		uri    string
		host   string
		header http.Header
		body   string
	}
	gotCh := make(chan upstreamCapture, 1)
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		b, _ := io.ReadAll(r.Body)
		gotCh <- upstreamCapture{
			proto: r.ProtoMajor, method: r.Method, uri: r.RequestURI, host: r.Host, header: r.Header.Clone(), body: string(b),
		}
		w.Header().Set("X-Upstream", "yes")
		w.Header().Set("Content-Type", "text/plain")
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte("upstream-ok"))
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)

	modifiedHead := "POST https://www.example.test/modified?y=2 HTTP/1.1\r\n" +
		"Host: www.example.test\r\n" +
		"Content-Type: text/plain\r\n" +
		"Content-Length: 13\r\n" +
		"Connection: close, X-Hop\r\n" +
		"X-Hop: drop-me\r\n" +
		"X-Modified: yes\r\n" +
		"\r\n"
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method != "REQMOD" {
			return icap204Response()
		}
		return makeICAPReqResponse(modifiedHead, []byte("modified-body"))
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	resp, err := client.Post("https://www.example.test/original?x=1", "text/plain", strings.NewReader("original-body"))
	if err != nil {
		t.Fatalf("client.Post: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusCreated || string(body) != "upstream-ok" || resp.Header.Get("X-Upstream") != "yes" {
		t.Fatalf("unexpected upstream response: status=%d body=%q headers=%v", resp.StatusCode, body, resp.Header)
	}
	got := <-gotCh
	if got.proto != 2 {
		t.Fatalf("upstream proto major = %d, want HTTP/2", got.proto)
	}
	if got.method != "POST" || got.uri != "/modified?y=2" || got.host != "www.example.test" {
		t.Fatalf("upstream request = %s %s host=%s", got.method, got.uri, got.host)
	}
	if got.header.Get("X-Modified") != "yes" || got.header.Get("X-Hop") != "" || got.header.Get("Connection") != "" {
		t.Fatalf("upstream headers = %v", got.header)
	}
	if got.body != "modified-body" {
		t.Fatalf("upstream body = %q", got.body)
	}
	if got.header.Get("Content-Type") != "text/plain" {
		t.Fatalf("Content-Type = %q", got.header.Get("Content-Type"))
	}

	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	if len(caps) != 1 || caps[0].Method != "REQMOD" {
		t.Fatalf("captured ICAP = %+v", caps)
	}
	if caps[0].RequestMethod != "POST" || caps[0].RequestTarget != "https://www.example.test/original?x=1" || string(caps[0].RequestBody) != "original-body" {
		t.Fatalf("ICAP captured original request: line=%q body=%q", caps[0].RequestLine, caps[0].RequestBody)
	}
}

func TestE2E_ICAP204FallbackUpstreamHTTP2PreservesHeadersAndBody(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	type upstreamCapture struct {
		proto  int
		method string
		uri    string
		host   string
		header http.Header
		body   string
	}
	gotCh := make(chan upstreamCapture, 1)
	rawBody := []byte{0x1f, 0x8b, 0x08, 0x00, 0x01, 0x02, 0x03}
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		b, _ := io.ReadAll(r.Body)
		gotCh <- upstreamCapture{proto: r.ProtoMajor, method: r.Method, uri: r.RequestURI, host: r.Host, header: r.Header.Clone(), body: string(b)}
		w.Header().Set("Content-Type", "application/octet-stream")
		w.Header().Set("Content-Encoding", "gzip")
		w.Header().Set("Set-Cookie", "a=1; Path=/")
		w.Header().Add("Set-Cookie", "b=2; HttpOnly")
		w.Header().Set("X-Upstream", "fallback")
		w.Header().Set("Content-Length", strconv.Itoa(len(rawBody)))
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write(rawBody)
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	req, err := http.NewRequest(http.MethodPost, "https://www.example.test/upload?x=1", strings.NewReader("request-body-123"))
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Content-Type", "text/plain")
	req.Header.Set("Accept-Encoding", "gzip, identity")
	req.Header.Set("Cookie", "c=3")
	req.Header.Set("X-Test", "one")
	req.Header.Add("X-Test", "two")
	// An explicit nil value makes the quic-go HTTP/3 client omit User-Agent
	// entirely, allowing us to verify the proxy does not inject Go's default.
	req.Header["User-Agent"] = nil
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	if resp.Header.Get("Content-Encoding") != "gzip" || resp.Header.Get("X-Upstream") != "fallback" {
		t.Fatalf("headers = %v", resp.Header)
	}
	if cookies := resp.Header.Values("Set-Cookie"); len(cookies) != 2 || cookies[0] != "a=1; Path=/" || cookies[1] != "b=2; HttpOnly" {
		t.Fatalf("Set-Cookie = %v", cookies)
	}
	if !bytes.Equal(body, rawBody) {
		t.Fatalf("body = %x, want %x", body, rawBody)
	}
	got := <-gotCh
	if got.proto != 2 {
		t.Fatalf("upstream proto major = %d, want HTTP/2", got.proto)
	}
	if got.method != "POST" || got.uri != "/upload?x=1" || got.host != "www.example.test" {
		t.Fatalf("upstream request = %s %s host=%s", got.method, got.uri, got.host)
	}
	if got.header.Get("Accept-Encoding") != "gzip, identity" || got.header.Get("Cookie") != "c=3" {
		t.Fatalf("upstream headers = %v", got.header)
	}
	if vals := got.header.Values("X-Test"); len(vals) != 2 || vals[0] != "one" || vals[1] != "two" {
		t.Fatalf("X-Test = %v", vals)
	}
	if got.body != "request-body-123" {
		t.Fatalf("upstream body = %q", got.body)
	}
	if got.header.Get("User-Agent") != "" {
		t.Fatalf("default User-Agent leaked upstream: %q", got.header.Get("User-Agent"))
	}
	if icap.hits() != 2 {
		t.Fatalf("ICAP hits = %d", icap.hits())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	if len(caps) != 2 || caps[0].Method != "REQMOD" || caps[1].Method != "RESPMOD" {
		t.Fatalf("ICAP methods = %+v", caps)
	}
	if caps[0].RequestMethod != "POST" || caps[0].RequestTarget != "https://www.example.test/upload?x=1" || string(caps[0].RequestBody) != "request-body-123" {
		t.Fatalf("ICAP request = %+v", caps[0])
	}
	if caps[0].clientIP() != "127.0.0.1" {
		t.Fatalf("X-Client-IP = %q", caps[0].clientIP())
	}
	if string(caps[1].ResponseBody) != string(rawBody) {
		t.Fatalf("RESPMOD original body = %x, want %x", caps[1].ResponseBody, rawBody)
	}
}

func TestE2E_ICAP204FallbackStreamingLargeRangeAndHEAD(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	large := make([]byte, 4<<20)
	for i := range large {
		large[i] = byte((i*31 + 7) % 251)
	}
	largeHash := sha256.Sum256(large)
	largeLen := strconv.Itoa(len(large))

	firstChunk := []byte("first-chunk-")
	restChunk := bytes.Repeat([]byte("0123456789abcdef"), 256)
	restHash := sha256.Sum256(restChunk)
	releaseRest := make(chan struct{})

	var upstreamHits atomic.Int32
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		switch r.URL.Path {
		case "/stream":
			w.Header().Set("Content-Type", "video/mp4")
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(firstChunk)
			w.(http.Flusher).Flush()
			select {
			case <-releaseRest:
			case <-r.Context().Done():
				return
			}
			w.(http.Flusher).Flush()
			_, _ = w.Write(restChunk)
		case "/large":
			w.Header().Set("Content-Type", "video/mp4")
			w.Header().Set("Content-Length", largeLen)
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(large)
		case "/range":
			if r.Header.Get("Range") != "bytes=10-19" {
				t.Errorf("Range header = %q", r.Header.Get("Range"))
			}
			w.Header().Set("Content-Type", "video/mp4")
			w.Header().Set("Content-Range", "bytes 10-19/100")
			w.WriteHeader(http.StatusPartialContent)
			_, _ = w.Write([]byte("0123456789"))
		case "/head":
			w.Header().Set("Content-Type", "video/mp4")
			w.Header().Set("Content-Length", "12345")
			w.WriteHeader(http.StatusOK)
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.MaxICAPBody = 8 << 20
	})
	client := newH3Client(t, ca, proxyAddr)

	t.Run("streaming", func(t *testing.T) {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		req, _ := http.NewRequestWithContext(ctx, http.MethodGet, "https://www.example.test/stream", nil)
		resp, err := client.Do(req)
		if err != nil {
			t.Fatalf("client.Do: %v", err)
		}
		defer resp.Body.Close()
		buf := make([]byte, len(firstChunk))
		if _, err := io.ReadFull(resp.Body, buf); err != nil {
			close(releaseRest)
			t.Fatalf("read first chunk: %v", err)
		}
		if !bytes.Equal(buf, firstChunk) {
			close(releaseRest)
			t.Fatalf("first chunk = %q", buf)
		}
		// The upstream is still blocked here; receiving the first chunk proves
		// that the proxy streams instead of buffering the whole response.
		close(releaseRest)
		rest, err := io.ReadAll(resp.Body)
		if err != nil {
			t.Fatalf("read rest: %v", err)
		}
		if sha256.Sum256(rest) != restHash {
			t.Fatalf("rest chunk corrupted (len=%d)", len(rest))
		}
	})

	t.Run("large", func(t *testing.T) {
		resp, err := client.Get("https://www.example.test/large")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusOK || len(body) != len(large) || sha256.Sum256(body) != largeHash {
			t.Fatalf("large response mismatch: status=%d len=%d", resp.StatusCode, len(body))
		}
		if resp.ContentLength != int64(len(large)) {
			t.Fatalf("ContentLength = %d, want %d", resp.ContentLength, len(large))
		}
	})

	t.Run("range", func(t *testing.T) {
		req, _ := http.NewRequest(http.MethodGet, "https://www.example.test/range", nil)
		req.Header.Set("Range", "bytes=10-19")
		resp, err := client.Do(req)
		if err != nil {
			t.Fatalf("client.Do: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusPartialContent || string(body) != "0123456789" || resp.Header.Get("Content-Range") != "bytes 10-19/100" {
			t.Fatalf("range response: status=%d body=%q headers=%v", resp.StatusCode, body, resp.Header)
		}
	})

	t.Run("head", func(t *testing.T) {
		resp, err := client.Head("https://www.example.test/head")
		if err != nil {
			t.Fatalf("client.Head: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusOK || len(body) != 0 || resp.ContentLength != 12345 || resp.Header.Get("Content-Length") != "12345" {
			t.Fatalf("HEAD response: status=%d len=%d cl=%d headers=%v", resp.StatusCode, len(body), resp.ContentLength, resp.Header)
		}
	})
	if upstreamHits.Load() < 4 {
		t.Fatalf("expected at least 4 upstream hits, got %d", upstreamHits.Load())
	}
}

func TestE2E_ICAPFailureFailsClosed(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	var upstreamHits atomic.Int32
	upstreamHandler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
	})
	_, upstreamAddr := startUpstreamHTTP2(t, ca, upstreamHandler)

	t.Run("status 500", func(t *testing.T) {
		upstreamHits.Store(0)
		icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap500Response() })
		_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
		client := newH3Client(t, ca, proxyAddr)
		resp, err := client.Get("https://www.example.test/fail")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusBadGateway || len(body) == 0 {
			t.Fatalf("status=%d body=%q", resp.StatusCode, body)
		}
		if upstreamHits.Load() != 0 {
			t.Fatalf("upstream was contacted %d times after ICAP 500", upstreamHits.Load())
		}
	})

	t.Run("malformed response", func(t *testing.T) {
		upstreamHits.Store(0)
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			return []byte("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=5, res-body=10\r\n\r\nHTTP/1.1 200 OK\r\n\r\n")
		})
		_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
		client := newH3Client(t, ca, proxyAddr)
		resp, err := client.Get("https://www.example.test/malformed")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		readAllResponse(t, resp)
		if resp.StatusCode != http.StatusBadGateway || upstreamHits.Load() != 0 {
			t.Fatalf("status=%d upstreamHits=%d", resp.StatusCode, upstreamHits.Load())
		}
	})

	t.Run("connection refused", func(t *testing.T) {
		upstreamHits.Store(0)
		ln, err := net.Listen("tcp", "127.0.0.1:0")
		if err != nil {
			t.Fatal(err)
		}
		closedAddr := ln.Addr().String()
		ln.Close()
		_, proxyAddr := startProxy(t, ca, closedAddr, upstreamAddr, nil)
		client := newH3Client(t, ca, proxyAddr)
		resp, err := client.Get("https://www.example.test/refused")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		readAllResponse(t, resp)
		if resp.StatusCode != http.StatusBadGateway || upstreamHits.Load() != 0 {
			t.Fatalf("status=%d upstreamHits=%d", resp.StatusCode, upstreamHits.Load())
		}
	})

	t.Run("timeout", func(t *testing.T) {
		upstreamHits.Store(0)
		ln, err := net.Listen("tcp", "127.0.0.1:0")
		if err != nil {
			t.Fatal(err)
		}
		release := make(chan struct{})
		defer close(release)
		go func() {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			defer conn.Close()
			<-release
		}()
		t.Cleanup(func() { _ = ln.Close() })
		_, proxyAddr := startProxy(t, ca, ln.Addr().String(), upstreamAddr, func(cfg *Config) {
			cfg.ReadTimeout = 150 * time.Millisecond
		})
		client := newH3Client(t, ca, proxyAddr)
		start := time.Now()
		resp, err := client.Get("https://www.example.test/timeout")
		elapsed := time.Since(start)
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		readAllResponse(t, resp)
		if resp.StatusCode != http.StatusBadGateway || upstreamHits.Load() != 0 {
			t.Fatalf("status=%d upstreamHits=%d", resp.StatusCode, upstreamHits.Load())
		}
		if elapsed > 3*time.Second {
			t.Fatalf("ICAP timeout took too long: %v", elapsed)
		}
	})
}

func TestE2E_HostSNIMismatchAndInvalidAuthority(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	req, err := http.NewRequest(http.MethodGet, "https://www.example.test/mismatch", nil)
	if err != nil {
		t.Fatal(err)
	}
	req.Host = "other.example.test"
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do: %v", err)
	}
	readAllResponse(t, resp)
	if resp.StatusCode != http.StatusMisdirectedRequest {
		t.Fatalf("status = %d, want 421", resp.StatusCode)
	}
	req2, err := http.NewRequest(http.MethodGet, "https://www.example.test/port", nil)
	if err != nil {
		t.Fatal(err)
	}
	req2.Host = "www.example.test:8443"
	resp2, err := client.Do(req2)
	if err != nil {
		t.Fatalf("client.Do req2: %v", err)
	}
	readAllResponse(t, resp2)
	if resp2.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", resp2.StatusCode)
	}
	if upstreamHits.Load() != 0 || icap.hits() != 0 {
		t.Fatalf("mismatch request reached upstream=%d icap=%d", upstreamHits.Load(), icap.hits())
	}
}

func TestE2E_TLSSNICertificateAndInvalidSNI(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	blockedHTTPHead := "HTTP/1.1 307 Temporary Redirect\r\nLocation: about:blank\r\nContent-Length: 0\r\n\r\n"
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		return makeICAPResResponse(blockedHTTPHead, nil)
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, "127.0.0.1:1", nil)
	client := newH3Client(t, ca, proxyAddr)

	// Valid SNI different from www.example.test gets its own dynamically signed leaf.
	resp, err := client.Get("https://other.example.test/dynamic")
	if err != nil {
		t.Fatalf("client.Get other.example.test: %v", err)
	}
	readAllResponse(t, resp)
	if resp.StatusCode != http.StatusTemporaryRedirect {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	if len(resp.TLS.PeerCertificates) == 0 {
		t.Fatal("client response has no peer certificate")
	}
	leaf := resp.TLS.PeerCertificates[0]
	if leaf.Subject.CommonName != "other.example.test" || len(leaf.DNSNames) != 1 || leaf.DNSNames[0] != "other.example.test" {
		t.Fatalf("unexpected dynamic cert: CN=%q SAN=%v", leaf.Subject.CommonName, leaf.DNSNames)
	}
	if err := leaf.CheckSignatureFrom(ca.cert); err != nil {
		t.Fatalf("dynamic leaf not signed by test CA: %v", err)
	}

	// IP literal SNI must be rejected at the TLS layer; no ICAP request is made.
	before := icap.hits()
	resp, err = client.Get("https://127.0.0.1/ip-sni")
	if err == nil {
		readAllResponse(t, resp)
		t.Fatal("expected QUIC handshake failure for IP-literal SNI")
	}
	if icap.hits() != before {
		t.Fatal("rejected SNI reached ICAP")
	}
}

func TestE2E_RequestUploadLimitAndMethodRejections(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.WriteHeader(http.StatusOK)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.MaxICAPBody = 1024
	})
	client := newH3Client(t, ca, proxyAddr)

	// Known Content-Length above the upload limit is rejected immediately.
	req, _ := http.NewRequest(http.MethodPost, "https://www.example.test/upload", bytes.NewReader(bytes.Repeat([]byte("a"), 2000)))
	resp, err := client.Do(req)
	if err != nil {
		t.Fatalf("client.Do large POST: %v", err)
	}
	readAllResponse(t, resp)
	if resp.StatusCode != http.StatusRequestEntityTooLarge {
		t.Fatalf("status = %d, want 413", resp.StatusCode)
	}

	// Unknown/chunked length over the limit is also rejected.
	unknownBody := struct{ io.Reader }{bytes.NewReader(bytes.Repeat([]byte("b"), 2000))}
	req2, _ := http.NewRequest(http.MethodPost, "https://www.example.test/upload-chunked", unknownBody)
	req2.ContentLength = -1
	resp2, err := client.Do(req2)
	if err != nil {
		t.Fatalf("client.Do chunked POST: %v", err)
	}
	readAllResponse(t, resp2)
	if resp2.StatusCode != http.StatusRequestEntityTooLarge {
		t.Fatalf("chunked status = %d, want 413", resp2.StatusCode)
	}
	if upstreamHits.Load() != 0 || icap.hits() != 0 {
		t.Fatalf("oversized upload reached upstream=%d icap=%d", upstreamHits.Load(), icap.hits())
	}

	// CONNECT / extended CONNECT / WebTransport and Upgrade are rejected before
	// ICAP or upstream are contacted.
	proxy, err := NewProxy(Config{
		ListenAddr: "127.0.0.1:0",
		ICAPAddr:   icap.addr,
		CACertPath: ca.certFile,
		CAKeyPath:  ca.keyFile,
		Logger:     log.New(io.Discard, "", 0),
	})
	if err != nil {
		t.Fatal(err)
	}
	req3 := httptest.NewRequest(http.MethodConnect, "https://www.example.test/", nil)
	req3.TLS = &tls.ConnectionState{ServerName: "www.example.test"}
	rec := httptest.NewRecorder()
	proxy.ServeHTTP(rec, req3)
	if rec.Code != http.StatusMethodNotAllowed {
		t.Fatalf("CONNECT status = %d, want 405", rec.Code)
	}
	req4 := httptest.NewRequest(http.MethodGet, "https://www.example.test/", nil)
	req4.TLS = &tls.ConnectionState{ServerName: "www.example.test"}
	req4.Header.Set("Upgrade", "websocket")
	rec2 := httptest.NewRecorder()
	proxy.ServeHTTP(rec2, req4)
	if rec2.Code != http.StatusBadRequest {
		t.Fatalf("Upgrade status = %d, want 400", rec2.Code)
	}
	if upstreamHits.Load() != 0 || icap.hits() != 0 {
		t.Fatalf("rejected methods reached upstream=%d icap=%d", upstreamHits.Load(), icap.hits())
	}
}

func TestE2E_RESPMODBuffersAndFiltersHTML(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	originalHTML := "<html><body>original</body></html>"
	modifiedHTML := "<html><body>filtered</body></html>"
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("X-Upstream", "yes")
		_, _ = io.WriteString(w, originalHTML)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "REQMOD" {
			return icap204Response()
		}
		if c.Method != "RESPMOD" {
			t.Errorf("unexpected ICAP method %q", c.Method)
			return icap500Response()
		}
		return makeICAPResResponseHeaders(http.StatusOK, http.Header{
			"Content-Type": {"text/html; charset=utf-8"},
			"X-Filtered":   {"yes"},
		}, []byte(modifiedHTML))
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	resp, err := client.Get("https://www.example.test/index.html")
	if err != nil {
		t.Fatalf("client.Get: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK || string(body) != modifiedHTML || resp.Header.Get("X-Filtered") != "yes" {
		t.Fatalf("unexpected filtered response: status=%d body=%q headers=%v", resp.StatusCode, body, resp.Header)
	}
	if upstreamHits.Load() != 1 {
		t.Fatalf("upstream hits = %d", upstreamHits.Load())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	if len(caps) != 2 || caps[0].Method != "REQMOD" || caps[1].Method != "RESPMOD" {
		t.Fatalf("captured ICAP = %+v", caps)
	}
	respm := caps[1]
	if respm.URI != "icap://"+icap.addr+"/response" {
		t.Fatalf("RESPMOD URI = %q", respm.URI)
	}
	if respm.clientIP() != "127.0.0.1" {
		t.Fatalf("RESPMOD X-Client-IP = %q", respm.clientIP())
	}
	if respm.RequestTarget != "https://www.example.test/index.html" {
		t.Fatalf("RESPMOD request target = %q", respm.RequestTarget)
	}
	if respm.ResponseStatus != 200 || respm.ResponseHeader.Get("Content-Type") != "text/html; charset=utf-8" || string(respm.ResponseBody) != originalHTML {
		t.Fatalf("RESPMOD captured original response: status=%d headers=%v body=%q", respm.ResponseStatus, respm.ResponseHeader, respm.ResponseBody)
	}
}

func TestE2E_RESPMOD204ServesOriginalHTML(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	originalHTML := "<html><body>unchanged</body></html>"
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("X-Upstream", "yes")
		_, _ = io.WriteString(w, originalHTML)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	resp, err := client.Get("https://www.example.test/unchanged.html")
	if err != nil {
		t.Fatalf("client.Get: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK || string(body) != originalHTML || resp.Header.Get("X-Upstream") != "yes" {
		t.Fatalf("unexpected response: status=%d body=%q headers=%v", resp.StatusCode, body, resp.Header)
	}
	if icap.hits() != 2 {
		t.Fatalf("expected REQMOD+RESPMOD, ICAP hits=%d", icap.hits())
	}
}

func TestE2E_RESPMODBlocksEicarDownloadsAcrossContentTypes(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	eicar := []byte("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*")
	blockPage := []byte("<svg xmlns=\"http://www.w3.org/2000/svg\"><text>blocked</text></svg>")

	writeBody := func(w http.ResponseWriter, body []byte) {
		w.Header().Set("Content-Length", strconv.Itoa(len(body)))
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write(body)
	}
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/no-ct/eicar.com":
			w.Header()["Content-Type"] = nil
			writeBody(w, eicar)
		case "/plain/eicar.txt":
			w.Header().Set("Content-Type", "text/plain; charset=utf-8")
			writeBody(w, eicar)
		case "/octet/eicar.bin":
			w.Header().Set("Content-Type", "application/octet-stream")
			writeBody(w, eicar)
		case "/attachment/eicar":
			w.Header().Set("Content-Type", "application/x-unknown")
			w.Header().Set("Content-Disposition", "attachment; filename=\"eicar\"")
			writeBody(w, eicar)
		case "/ext/eicar.com":
			w.Header().Set("Content-Type", "application/x-unknown")
			writeBody(w, eicar)
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "REQMOD" {
			return icap204Response()
		}
		if !bytes.Contains(c.ResponseBody, []byte("EICAR-STANDARD-ANTIVIRUS-TEST-FILE")) {
			t.Errorf("RESPMOD did not receive the original EICAR body for %s: %q", c.RequestTarget, c.ResponseBody)
			return icap204Response()
		}
		return makeICAPResResponseHeaders(http.StatusOK, http.Header{
			"Content-Type":  {"image/svg+xml"},
			"Cache-Control": {"no-store"},
			"X-Block-Page":  {"yes"},
		}, blockPage)
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	paths := []string{"/no-ct/eicar.com", "/plain/eicar.txt", "/octet/eicar.bin", "/attachment/eicar", "/ext/eicar.com"}
	for _, path := range paths {
		resp, err := client.Get("https://www.example.test" + path)
		if err != nil {
			t.Fatalf("GET %s: %v", path, err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusOK || resp.Header.Get("Content-Type") != "image/svg+xml" ||
			resp.Header.Get("Cache-Control") != "no-store" || resp.Header.Get("X-Block-Page") != "yes" {
			t.Fatalf("%s block response: status=%d headers=%v body=%q", path, resp.StatusCode, resp.Header, body)
		}
		if !bytes.Equal(body, blockPage) || bytes.Contains(bytes.ToUpper(body), []byte("EICAR")) {
			t.Fatalf("%s delivered unexpected body %q", path, body)
		}
	}

	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	respm := make(map[string]capturedICAP)
	reqmod := 0
	for _, c := range caps {
		switch c.Method {
		case "REQMOD":
			reqmod++
		case "RESPMOD":
			respm[c.RequestTarget] = c
		default:
			t.Fatalf("unexpected ICAP method %q", c.Method)
		}
	}
	if reqmod != len(paths) || len(respm) != len(paths) {
		t.Fatalf("ICAP hits: REQMOD=%d RESPMOD=%d, want %d each", reqmod, len(respm), len(paths))
	}
	noCT, ok := respm["https://www.example.test/no-ct/eicar.com"]
	if !ok {
		t.Fatalf("no-Content-Type response was not sent to RESPMOD: %v", respm)
	}
	if noCT.ResponseStatus != http.StatusOK || noCT.ResponseHeader.Get("Content-Type") != "" ||
		string(noCT.ResponseBody) != string(eicar) {
		t.Fatalf("no-Content-Type RESPMOD capture: status=%d headers=%v body=%q",
			noCT.ResponseStatus, noCT.ResponseHeader, noCT.ResponseBody)
	}
	att, ok := respm["https://www.example.test/attachment/eicar"]
	if !ok || !strings.Contains(strings.ToLower(att.ResponseHeader.Get("Content-Disposition")), "attachment") {
		t.Fatalf("attachment RESPMOD capture missing disposition: %+v", att)
	}
	if _, ok := respm["https://www.example.test/ext/eicar.com"]; !ok {
		t.Fatal("dangerous URL suffix response was not sent to RESPMOD")
	}
}

func TestE2E_RESPMODAllowsHarmlessDownloadCandidate(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	payload := []byte("harmless download candidate\n")
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/x-unknown")
		w.Header().Set("Content-Disposition", "attachment; filename=\"readme.txt\"")
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write(payload)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	resp, err := client.Get("https://www.example.test/download/readme")
	if err != nil {
		t.Fatalf("client.Get: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK || !bytes.Equal(body, payload) {
		t.Fatalf("harmless response: status=%d body=%q", resp.StatusCode, body)
	}
	if resp.Header.Get("Content-Disposition") != "attachment; filename=\"readme.txt\"" {
		t.Fatalf("Content-Disposition = %q", resp.Header.Get("Content-Disposition"))
	}
	caps, _ := icap.snapshot()
	respmCount := 0
	for _, c := range caps {
		if c.Method == "RESPMOD" {
			respmCount++
			if string(c.ResponseBody) != string(payload) {
				t.Fatalf("RESPMOD body = %q", c.ResponseBody)
			}
		}
	}
	if respmCount != 1 {
		t.Fatalf("RESPMOD count = %d, want 1 (caps=%+v)", respmCount, caps)
	}
}

func TestE2E_RESPMODStreamsLargeDownloadCandidatesAndMedia(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	large := make([]byte, 4096)
	for i := range large {
		large[i] = byte((i*17 + 3) % 251)
	}
	largeHash := sha256.Sum256(large)
	largeLen := strconv.Itoa(len(large))

	firstChunk := []byte("first-media-chunk")
	restChunk := bytes.Repeat([]byte("video-data-"), 128)
	restHash := sha256.Sum256(restChunk)
	releaseRest := make(chan struct{})

	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/stream-video":
			w.Header().Set("Content-Type", "video/mp4")
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(firstChunk)
			w.(http.Flusher).Flush()
			select {
			case <-releaseRest:
			case <-r.Context().Done():
				return
			}
			_, _ = w.Write(restChunk)
		case "/large-known.bin":
			w.Header().Set("Content-Type", "application/octet-stream")
			w.Header().Set("Content-Length", largeLen)
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(large)
		case "/large-chunked.bin":
			w.Header().Set("Content-Type", "application/octet-stream")
			w.WriteHeader(http.StatusOK)
			w.(http.Flusher).Flush()
			_, _ = w.Write(large)
		case "/large-attachment.bin":
			w.Header().Set("Content-Type", "application/x-unknown")
			w.Header().Set("Content-Disposition", "attachment; filename=\"large.bin\"")
			w.Header().Set("Content-Length", largeLen)
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(large)
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "RESPMOD" {
			t.Errorf("unexpected RESPMOD for oversized/non-download response %s (%d bytes)",
				c.RequestTarget, len(c.ResponseBody))
		}
		return icap204Response()
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.MaxICAPBody = 1024
	})
	client := newH3Client(t, ca, proxyAddr)

	t.Run("known length above limit", func(t *testing.T) {
		resp, err := client.Get("https://www.example.test/large-known.bin")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusOK || !bytes.Equal(body, large) || sha256.Sum256(body) != largeHash {
			t.Fatalf("large known response mismatch: status=%d len=%d", resp.StatusCode, len(body))
		}
		if resp.ContentLength != int64(len(large)) {
			t.Fatalf("ContentLength = %d, want %d", resp.ContentLength, len(large))
		}
	})

	t.Run("unknown length above limit", func(t *testing.T) {
		resp, err := client.Get("https://www.example.test/large-chunked.bin")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusOK || !bytes.Equal(body, large) || sha256.Sum256(body) != largeHash {
			t.Fatalf("large chunked response mismatch: status=%d len=%d", resp.StatusCode, len(body))
		}
	})

	t.Run("attachment above limit", func(t *testing.T) {
		resp, err := client.Get("https://www.example.test/large-attachment.bin")
		if err != nil {
			t.Fatalf("client.Get: %v", err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusOK || !bytes.Equal(body, large) || sha256.Sum256(body) != largeHash {
			t.Fatalf("large attachment response mismatch: status=%d len=%d", resp.StatusCode, len(body))
		}
	})

	t.Run("media keeps streaming", func(t *testing.T) {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		req, _ := http.NewRequestWithContext(ctx, http.MethodGet, "https://www.example.test/stream-video", nil)
		resp, err := client.Do(req)
		if err != nil {
			t.Fatalf("client.Do: %v", err)
		}
		buf := make([]byte, len(firstChunk))
		if _, err := io.ReadFull(resp.Body, buf); err != nil {
			close(releaseRest)
			t.Fatalf("read first media chunk: %v", err)
		}
		if !bytes.Equal(buf, firstChunk) {
			close(releaseRest)
			t.Fatalf("first media chunk = %q", buf)
		}
		close(releaseRest)
		rest, err := io.ReadAll(resp.Body)
		resp.Body.Close()
		if err != nil {
			t.Fatalf("read rest media chunk: %v", err)
		}
		if sha256.Sum256(rest) != restHash {
			t.Fatalf("rest media chunk corrupted (len=%d)", len(rest))
		}
	})

	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	for _, c := range caps {
		if c.Method != "REQMOD" {
			t.Fatalf("unexpected ICAP method %q for %s", c.Method, c.RequestTarget)
		}
	}
	if len(caps) != 4 {
		t.Fatalf("ICAP hits = %d, want 4 REQMOD only", len(caps))
	}
}

func TestE2E_RESPMODDownloadFailureFailsClosed(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	eicar := []byte("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*")
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.Header().Set("Content-Type", "text/plain")
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write(eicar)
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "REQMOD" {
			return icap204Response()
		}
		if strings.Contains(c.RequestTarget, "malformed") {
			return []byte("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=5, res-body=10\r\n\r\nHTTP/1.1 200 OK\r\n\r\n")
		}
		return icap500Response()
	})
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	client := newH3Client(t, ca, proxyAddr)

	for _, path := range []string{"/download/eicar.txt", "/download/malformed.txt"} {
		resp, err := client.Get("https://www.example.test" + path)
		if err != nil {
			t.Fatalf("GET %s: %v", path, err)
		}
		body := readAllResponse(t, resp)
		if resp.StatusCode != http.StatusBadGateway {
			t.Fatalf("%s status = %d, want 502", path, resp.StatusCode)
		}
		if bytes.Contains(body, []byte("EICAR")) || bytes.Contains(body, eicar) {
			t.Fatalf("%s leaked EICAR body after ICAP RESPMOD failure: %q", path, body)
		}
	}
	if upstreamHits.Load() != 2 {
		t.Fatalf("upstream hits = %d, want 2", upstreamHits.Load())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	respm := 0
	for _, c := range caps {
		if c.Method == "RESPMOD" {
			respm++
		}
	}
	if respm != 2 {
		t.Fatalf("RESPMOD count = %d, want 2 (caps=%+v)", respm, caps)
	}
}

func TestE2E_InvalidSNIMissingCaseAndCONNECTNotReachingICAP(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "E2E CA")
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	proxy, proxyAddr := startProxy(t, ca, icap.addr, "127.0.0.1:1", nil)
	_ = proxy

	// Direct QUIC handshake with an IP address as SNI fails at the TLS callback.
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	tlsCfg := &tls.Config{
		InsecureSkipVerify: true,
		NextProtos:         []string{"h3"},
		ServerName:         "127.0.0.1",
	}
	if conn, err := quic.DialAddr(ctx, proxyAddr, tlsCfg, nil); err == nil {
		_ = conn.CloseWithError(0, "")
		t.Fatal("QUIC handshake with IP SNI unexpectedly succeeded")
	}
	// Missing SNI is rejected at the TLS callback as well (no SNI-based
	// virtual hosting is possible, and no ICAP/upstream is contacted).
	tlsCfgNoSNI := &tls.Config{
		InsecureSkipVerify: true,
		NextProtos:         []string{"h3"},
	}
	if conn, err := quic.DialAddr(ctx, proxyAddr, tlsCfgNoSNI, nil); err == nil {
		_ = conn.CloseWithError(0, "")
		t.Fatal("QUIC handshake without SNI unexpectedly succeeded")
	}
	if icap.hits() != 0 {
		t.Fatalf("rejected handshake reached ICAP: %d", icap.hits())
	}
}
