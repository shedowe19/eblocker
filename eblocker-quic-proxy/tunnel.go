package main

import (
	"bytes"
	"context"
	"fmt"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

const (
	connectProtocolWebSocket      = "websocket"
	connectProtocolWebTransport   = "webtransport"
	connectProtocolWebTransportH3 = "webtransport-h3"
)

func (p *Proxy) serveConnect(w http.ResponseWriter, r *http.Request, sni string) {
	started := time.Now()
	clientIP, _ := clientIPFromRemoteAddr(r.RemoteAddr)
	protocol := strings.ToLower(r.Proto)
	isWebTransport := protocol == connectProtocolWebTransport || protocol == connectProtocolWebTransportH3
	if protocol != connectProtocolWebSocket && !isWebTransport {
		// Plain CONNECT (RFC 9114 section 4.4) and MASQUE/unknown extended
		// CONNECT protocols would tunnel arbitrary TCP/UDP payload without
		// content inspection. They stay rejected before ICAP/upstream.
		p.emitQuic(clientIP, sni, "unsupported", latencySince(started))
		w.Header().Set("Allow", "GET, HEAD, POST, PUT, DELETE, PATCH, OPTIONS")
		writeHTTPError(w, http.StatusMethodNotAllowed, "Method Not Allowed")
		return
	}
	authorityHost, err := hostFromAuthority(r.Host)
	if err != nil {
		p.emitQuic(clientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	if authorityHost != sni {
		p.emitQuic(clientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	if r.URL == nil || !strings.EqualFold(r.URL.Scheme, "https") || r.URL.User != nil || r.URL.Opaque != "" || r.URL.Fragment != "" || !strings.HasPrefix(r.URL.Path, "/") {
		p.emitQuic(clientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	if r.ContentLength > 0 || !validZeroContentLengthHeader(r.Header) {
		p.emitQuic(clientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	targetURL := &url.URL{
		Scheme:     "https",
		Host:       authorityHost,
		Path:       r.URL.Path,
		RawPath:    r.URL.RawPath,
		RawQuery:   r.URL.RawQuery,
		ForceQuery: r.URL.ForceQuery,
	}
	clientIP, err = clientIPFromRemoteAddr(r.RemoteAddr)
	if err != nil {
		p.logf("cannot determine client IP for CONNECT %s", authorityHost)
		writeHTTPError(w, http.StatusInternalServerError, "Internal Server Error")
		return
	}
	reqHeader := sanitizeHeader(r.Header, "host", "content-length", "x-client-ip")
	reqMsg := &HTTPRequestMessage{
		Method: http.MethodConnect,
		URL:    targetURL,
		Host:   authorityHost,
		Header: reqHeader,
	}
	decision, err := p.icap.REQMOD(r.Context(), reqMsg, clientIP)
	if err != nil {
		p.emitQuic(clientIP, sni, "error", latencySince(started))
		p.logf("ICAP REQMOD failed for CONNECT %s (%s)", authorityHost, protocol)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	finalReq, prepared, err := p.applyREQMODDecision(reqMsg, decision, sni, authorityHost, true)
	if err != nil {
		p.emitQuic(clientIP, sni, "error", latencySince(started))
		p.logf("ICAP REQMOD returned invalid CONNECT decision for %s (%s)", authorityHost, protocol)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if prepared != nil {
		p.emitQuic(clientIP, sni, classifyPreparedResponseDecision(prepared), latencySince(started))
		p.writePreparedOrAbort(w, http.MethodConnect, authorityHost, prepared)
		return
	}
	p.emitQuic(clientIP, sni, "allowed", latencySince(started))
	switch {
	case protocol == connectProtocolWebSocket:
		p.serveWebSocketTunnel(w, r, finalReq, clientIP)
	case isWebTransport:
		p.serveWebTransportTunnel(w, r, finalReq, clientIP)
	}
}

func validZeroContentLengthHeader(h http.Header) bool {
	values := h.Values("Content-Length")
	for _, value := range values {
		for _, part := range strings.Split(value, ",") {
			part = strings.TrimSpace(part)
			if part == "" {
				continue
			}
			if part != "0" {
				return false
			}
		}
	}
	return true
}

// filterTunnelHandshakeResponse runs the upstream tunnel handshake response
// through ICAP RESPMOD when enabled. It returns either a prepared replacement
// response (policy blocked/redirected/modified the handshake) or proceed=true.
func (p *Proxy) filterTunnelHandshakeResponse(ctx context.Context, req *HTTPRequestMessage, status int, reason string, header http.Header, body []byte, clientIP string) (*preparedHTTPResponse, bool, error) {
	if !p.cfg.EnableRESPMOD {
		return nil, true, nil
	}
	headers := sanitizeHeader(header, "content-length")
	resmodReq := &HTTPRequestMessage{
		Method: req.Method,
		URL:    req.URL,
		Host:   req.Host,
		Header: req.Header,
	}
	resmodResp := &HTTPResponseMessage{
		StatusCode: status,
		Reason:     reason,
		Header:     headers,
		Body:       body,
	}
	decision, err := p.icap.RESPMOD(ctx, resmodReq, resmodResp, clientIP)
	if err != nil {
		return nil, false, err
	}
	if decision == nil {
		return nil, false, fmt.Errorf("nil ICAP RESPMOD decision")
	}
	switch decision.Kind {
	case ICAPNoModification:
		return nil, true, nil
	case ICAPModifiedResponse:
		if decision.Response == nil {
			return nil, false, fmt.Errorf("empty modified handshake response")
		}
		prepared, err := prepareHTTPResponse(req.Method, decision.Response)
		if err != nil {
			return nil, false, fmt.Errorf("invalid modified handshake response: %w", err)
		}
		// Some ICAP servers (including eBlocker 4.6.5) rewrite an unchanged
		// empty handshake response while normalizing Content-Length and return
		// ICAP 200 instead of 204. An identical representation is semantically
		// "not modified"; proceed with the original handshake headers (not the
		// ICAP Content-Length) so the tunnel can start. Any policy change
		// (status, body, added/removed/changed header) remains a replacement.
		if equivalentTunnelResponse(status, headers, body, decision.Response) {
			return nil, true, nil
		}
		return prepared, false, nil
	default:
		return nil, false, fmt.Errorf("unexpected ICAP RESPMOD decision")
	}
}

func equivalentTunnelResponse(status int, headers http.Header, body []byte, resp *HTTPResponseMessage) bool {
	if resp == nil || resp.StatusCode != status {
		return false
	}
	if !bytes.Equal(body, resp.Body) {
		return false
	}
	return equalTunnelHeaders(headers, sanitizeHeader(resp.Header, "content-length"))
}

func equalTunnelHeaders(a, b http.Header) bool {
	if len(a) != len(b) {
		return false
	}
	for name, av := range a {
		bv, ok := b[name]
		if !ok || len(av) != len(bv) {
			return false
		}
		for i := range av {
			if av[i] != bv[i] {
				return false
			}
		}
	}
	return true
}

func tunnelHeaderCopy(src http.Header, extraDrop ...string) http.Header {
	drop := append([]string{"content-length", "sec-websocket-accept"}, extraDrop...)
	return sanitizeHeader(src, drop...)
}

func applyTunnelHeaders(w http.ResponseWriter, headers http.Header) {
	dst := w.Header()
	for k := range dst {
		delete(dst, k)
	}
	for name, values := range headers {
		dst[name] = append([]string(nil), values...)
	}
	if _, ok := dst["Date"]; !ok {
		dst["Date"] = nil
	}
	if _, ok := dst["Content-Type"]; !ok {
		dst["Content-Type"] = nil
	}
}

type streamLimiter struct {
	max    int64
	active atomic.Int64
}

func (l *streamLimiter) acquire() bool {
	if l == nil || l.max <= 0 {
		return true
	}
	for {
		current := l.active.Load()
		if current >= l.max {
			return false
		}
		if l.active.CompareAndSwap(current, current+1) {
			return true
		}
	}
}

func (l *streamLimiter) release() {
	if l == nil || l.max <= 0 {
		return
	}
	l.active.Add(-1)
}

type idleTracker struct {
	mu      sync.Mutex
	timeout time.Duration
	timer   *time.Timer
	stopped bool
}

func newIdleTracker(timeout time.Duration, onIdle func()) *idleTracker {
	t := &idleTracker{timeout: timeout}
	if timeout > 0 {
		t.timer = time.AfterFunc(timeout, onIdle)
	}
	return t
}

func (t *idleTracker) touch() {
	if t == nil || t.timer == nil {
		return
	}
	t.mu.Lock()
	if !t.stopped {
		t.timer.Reset(t.timeout)
	}
	t.mu.Unlock()
}

func (t *idleTracker) stop() {
	if t == nil || t.timer == nil {
		return
	}
	t.mu.Lock()
	t.stopped = true
	t.timer.Stop()
	t.mu.Unlock()
}

type activityReader struct {
	r     interface{ Read([]byte) (int, error) }
	touch func()
}

func (a activityReader) Read(p []byte) (int, error) {
	if a.touch != nil {
		a.touch()
	}
	return a.r.Read(p)
}

type activityWriter struct {
	w     interface{ Write([]byte) (int, error) }
	touch func()
}

func (a activityWriter) Write(p []byte) (int, error) {
	if a.touch != nil {
		a.touch()
	}
	return a.w.Write(p)
}

func resetIdleOnActivity(idle *idleTracker) func() {
	if idle == nil {
		return nil
	}
	return idle.touch
}
