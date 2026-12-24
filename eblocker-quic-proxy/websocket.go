package main

import (
	"bufio"
	"bytes"
	"context"
	"crypto/rand"
	"crypto/sha1"
	"crypto/tls"
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"strings"
	"time"

	"github.com/quic-go/quic-go"
)

const websocketAcceptGUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

func websocketAccept(key string) string {
	sum := sha1.Sum([]byte(key + websocketAcceptGUID))
	return base64.StdEncoding.EncodeToString(sum[:])
}

func websocketConnectionUpgrade(header http.Header) bool {
	for _, value := range header.Values("Connection") {
		for _, token := range strings.Split(value, ",") {
			if strings.EqualFold(strings.TrimSpace(token), "upgrade") {
				return true
			}
		}
	}
	return false
}

func validWebSocketUpgrade(resp *http.Response, expectedAccept string) bool {
	if resp == nil || resp.StatusCode != http.StatusSwitchingProtocols {
		return false
	}
	if !strings.EqualFold(strings.TrimSpace(resp.Header.Get("Upgrade")), "websocket") {
		return false
	}
	if !websocketConnectionUpgrade(resp.Header) {
		return false
	}
	return strings.TrimSpace(resp.Header.Get("Sec-WebSocket-Accept")) == expectedAccept
}

func (p *Proxy) serveWebSocketTunnel(w http.ResponseWriter, r *http.Request, reqMsg *HTTPRequestMessage, clientIP string) {
	host := reqMsg.Host
	rawConn, err := p.dialUpstreamTCP(r.Context(), host)
	if err != nil {
		p.logf("websocket upstream dial failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	timeout := p.cfg.UpstreamHeaderTimeout
	if timeout <= 0 {
		timeout = 30 * time.Second
	}
	_ = rawConn.SetDeadline(time.Now().Add(timeout))
	tlsCfg := p.upstream.TLSClientConfig.Clone()
	tlsCfg.ServerName = host
	tlsCfg.NextProtos = []string{"http/1.1"}
	upstream := tls.Client(rawConn, tlsCfg)
	handshakeCtx, cancel := context.WithTimeout(r.Context(), timeout)
	err = upstream.HandshakeContext(handshakeCtx)
	cancel()
	if err != nil {
		_ = upstream.Close()
		p.logf("websocket upstream TLS handshake failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}

	var keyBytes [16]byte
	if _, err := rand.Read(keyBytes[:]); err != nil {
		_ = upstream.Close()
		p.logf("websocket key generation failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	key := base64.StdEncoding.EncodeToString(keyBytes[:])
	expectedAccept := websocketAccept(key)

	var request bytes.Buffer
	fmt.Fprintf(&request, "GET %s HTTP/1.1\r\n", reqMsg.URL.RequestURI())
	fmt.Fprintf(&request, "Host: %s\r\n", host)
	request.WriteString("Upgrade: websocket\r\n")
	request.WriteString("Connection: Upgrade\r\n")
	fmt.Fprintf(&request, "Sec-WebSocket-Key: %s\r\n", key)
	request.WriteString("Sec-WebSocket-Version: 13\r\n")
	headers := sanitizeHeader(reqMsg.Header, "host", "content-length", "x-client-ip", "upgrade", "connection", "sec-websocket-key", "sec-websocket-version", "sec-websocket-accept")
	writeHeaderBlock(&request, headers)
	request.WriteString("\r\n")
	if err := writeAll(upstream, request.Bytes()); err != nil {
		_ = upstream.Close()
		p.logf("websocket upstream request write failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}

	br := bufio.NewReaderSize(upstream, 32*1024)
	resp, err := http.ReadResponse(br, &http.Request{Method: http.MethodGet})
	if err != nil {
		_ = upstream.Close()
		p.logf("websocket upstream response read failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	_ = upstream.SetDeadline(time.Time{})

	if resp.StatusCode != http.StatusSwitchingProtocols {
		body, tooLarge, readErr := readBoundedBody(resp.Body, p.cfg.MaxICAPBody)
		_ = resp.Body.Close()
		if readErr != nil || tooLarge {
			_ = upstream.Close()
			p.logf("websocket upstream rejection response invalid for CONNECT %s", host)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		responseHeaders := sanitizeHeader(resp.Header)
		prepared, proceed, filterErr := p.filterTunnelHandshakeResponse(r.Context(), reqMsg, resp.StatusCode, responseReason(resp), responseHeaders, body, clientIP)
		if filterErr != nil {
			_ = upstream.Close()
			p.logf("ICAP RESPMOD failed for websocket upstream rejection %s", host)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		_ = upstream.Close()
		if !proceed {
			if prepared != nil {
				p.writePreparedOrAbort(w, http.MethodConnect, host, prepared)
			}
			return
		}
		preparedResp, err := prepareHTTPResponse(http.MethodConnect, &HTTPResponseMessage{
			StatusCode: resp.StatusCode,
			Reason:     responseReason(resp),
			Header:     responseHeaders,
			Body:       body,
		})
		if err != nil {
			p.logf("websocket upstream rejection not forwardable for CONNECT %s", host)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		p.writePreparedOrAbort(w, http.MethodConnect, host, preparedResp)
		return
	}

	if !validWebSocketUpgrade(resp, expectedAccept) {
		_ = upstream.Close()
		p.logf("websocket upstream returned invalid 101 handshake for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}

	responseHeaders := tunnelHeaderCopy(resp.Header)
	if err := validateResponseHeaders(responseHeaders); err != nil {
		_ = upstream.Close()
		p.logf("websocket upstream returned invalid handshake headers for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	prepared, proceed, err := p.filterTunnelHandshakeResponse(r.Context(), reqMsg, http.StatusOK, http.StatusText(http.StatusOK), responseHeaders, nil, clientIP)
	if err != nil {
		_ = upstream.Close()
		p.logf("ICAP RESPMOD failed for websocket handshake %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if !proceed {
		_ = upstream.Close()
		if prepared != nil {
			p.writePreparedOrAbort(w, http.MethodConnect, host, prepared)
		}
		return
	}

	applyTunnelHeaders(w, responseHeaders)
	w.WriteHeader(http.StatusOK)
	if flusher, ok := w.(http.Flusher); ok {
		flusher.Flush()
	}
	p.bridgeWebSocket(w, r, upstream, br, host)
}

func (p *Proxy) dialUpstreamTCP(ctx context.Context, host string) (net.Conn, error) {
	addr := net.JoinHostPort(host, "443")
	dial := p.upstream.DialContext
	if dial == nil {
		dialer := &net.Dialer{Timeout: 10 * time.Second, KeepAlive: 30 * time.Second}
		dial = dialer.DialContext
	}
	return dial(ctx, "tcp", addr)
}

func (p *Proxy) bridgeWebSocket(w http.ResponseWriter, r *http.Request, upstream *tls.Conn, upstreamReader io.Reader, host string) {
	rc := http.NewResponseController(w)
	idle := p.cfg.TunnelIdleTimeout
	type relayDone struct {
		fromClient bool
		err        error
	}
	done := make(chan relayDone, 2)

	go func() {
		buf := make([]byte, 32*1024)
		for {
			if idle > 0 {
				_ = rc.SetReadDeadline(time.Now().Add(idle))
			}
			n, err := r.Body.Read(buf)
			if n > 0 {
				if idle > 0 {
					_ = upstream.SetWriteDeadline(time.Now().Add(idle))
				}
				if werr := writeAll(upstream, buf[:n]); werr != nil {
					done <- relayDone{fromClient: true, err: werr}
					return
				}
			}
			if err != nil {
				done <- relayDone{fromClient: true, err: err}
				return
			}
		}
	}()
	go func() {
		buf := make([]byte, 32*1024)
		flusher, _ := w.(http.Flusher)
		for {
			if idle > 0 {
				_ = upstream.SetReadDeadline(time.Now().Add(idle))
			}
			n, err := upstreamReader.Read(buf)
			if n > 0 {
				if idle > 0 {
					_ = rc.SetWriteDeadline(time.Now().Add(idle))
				}
				if _, werr := w.Write(buf[:n]); werr != nil {
					done <- relayDone{fromClient: false, err: werr}
					return
				}
				if flusher != nil {
					flusher.Flush()
				}
			}
			if err != nil {
				done <- relayDone{fromClient: false, err: err}
				return
			}
		}
	}()

	first := <-done
	if first.fromClient && errors.Is(first.err, io.EOF) {
		// Propagate a clean client half-close to the upstream and give the
		// upstream a short grace period to flush remaining frames.
		_ = upstream.CloseWrite()
		grace := 5 * time.Second
		if idle > 0 && idle < grace {
			grace = idle
		}
		select {
		case second := <-done:
			p.logWebSocketRelayError("upstream", host, second.err)
		case <-time.After(grace):
			_ = upstream.Close()
			<-done
		}
	} else {
		_ = upstream.Close()
		_ = rc.SetReadDeadline(time.Now())
		second := <-done
		p.logWebSocketRelayError("client", host, first.err)
		p.logWebSocketRelayError("upstream", host, second.err)
	}
	_ = rc.SetReadDeadline(time.Now())
	_ = rc.SetWriteDeadline(time.Now())
	_ = upstream.Close()
}

func (p *Proxy) logWebSocketRelayError(direction, host string, err error) {
	if isBenignTunnelClose(err) {
		return
	}
	var netErr net.Error
	if errors.As(err, &netErr) && netErr.Timeout() {
		p.logf("websocket tunnel %s direction timed out for CONNECT %s", direction, host)
		return
	}
	p.logf("websocket tunnel %s direction failed for CONNECT %s", direction, host)
}

func isBenignTunnelClose(err error) bool {
	if err == nil {
		return true
	}
	if errors.Is(err, io.EOF) || errors.Is(err, net.ErrClosed) || errors.Is(err, io.ErrClosedPipe) ||
		errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
		return true
	}
	var streamErr *quic.StreamError
	var appErr *quic.ApplicationError
	return errors.As(err, &streamErr) || errors.As(err, &appErr)
}
