package main

import (
	"bytes"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/url"
	"strconv"
	"strings"
)

func (p *Proxy) logf(format string, args ...any) {
	if p.logger != nil {
		p.logger.Printf(format, args...)
	}
}

func writeHTTPError(w http.ResponseWriter, status int, message string) {
	w.Header().Set("Cache-Control", "no-store")
	http.Error(w, message, status)
}

func readBoundedBody(r io.Reader, max int64) ([]byte, bool, error) {
	if max < 0 {
		return nil, false, fmt.Errorf("negative body limit")
	}
	if max == math.MaxInt64 {
		data, err := io.ReadAll(r)
		return data, false, err
	}
	data, err := io.ReadAll(io.LimitReader(r, max+1))
	if err != nil {
		return nil, false, err
	}
	if int64(len(data)) > max {
		return nil, true, nil
	}
	return data, false, nil
}

func (p *Proxy) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if r.TLS == nil {
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	sni, err := normalizeDNSName(r.TLS.ServerName)
	if err != nil {
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	if r.Method == http.MethodConnect {
		w.Header().Set("Allow", "GET, HEAD, POST, PUT, DELETE, PATCH, OPTIONS")
		writeHTTPError(w, http.StatusMethodNotAllowed, "Method Not Allowed")
		return
	}
	if !isValidHTTPToken(r.Method) {
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	if r.Header.Get("Upgrade") != "" {
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	authorityHost, err := hostFromAuthority(r.Host)
	if err != nil {
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	if authorityHost != sni {
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	if r.URL == nil || !strings.EqualFold(r.URL.Scheme, "https") || r.URL.User != nil || r.URL.Opaque != "" || r.URL.Fragment != "" || !strings.HasPrefix(r.URL.Path, "/") {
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

	clientIP, err := clientIPFromRemoteAddr(r.RemoteAddr)
	if err != nil {
		p.logf("cannot determine client IP for %s %s", r.Method, authorityHost)
		writeHTTPError(w, http.StatusInternalServerError, "Internal Server Error")
		return
	}

	if r.Body != nil {
		defer r.Body.Close()
	}
	if r.ContentLength > p.cfg.MaxICAPBody {
		writeHTTPError(w, http.StatusRequestEntityTooLarge, "Payload Too Large")
		return
	}
	var body []byte
	if r.Body != nil {
		var tooLarge bool
		body, tooLarge, err = readBoundedBody(r.Body, p.cfg.MaxICAPBody)
		if err != nil {
			writeHTTPError(w, http.StatusBadRequest, "Bad Request")
			return
		}
		if tooLarge {
			writeHTTPError(w, http.StatusRequestEntityTooLarge, "Payload Too Large")
			return
		}
	}

	reqHeader := sanitizeHeader(r.Header, "host", "content-length", "x-client-ip")
	reqMsg := &HTTPRequestMessage{
		Method: r.Method,
		URL:    targetURL,
		Host:   authorityHost,
		Header: reqHeader,
		Body:   body,
	}

	decision, err := p.icap.REQMOD(r.Context(), reqMsg, clientIP)
	if err != nil {
		p.logf("ICAP REQMOD failed for %s %s: %v", r.Method, authorityHost, err)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	switch decision.Kind {
	case ICAPNoModification:
		p.forwardUpstream(w, r, reqMsg, clientIP)
	case ICAPModifiedRequest:
		if decision.Request == nil || decision.Request.Method == http.MethodConnect || !isValidHTTPToken(decision.Request.Method) {
			p.logf("ICAP REQMOD returned invalid modified request for %s %s", r.Method, authorityHost)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		if decision.Request.URL == nil || decision.Request.URL.Host == "" || decision.Request.Host == "" {
			p.logf("ICAP REQMOD returned incomplete modified request for %s %s", r.Method, authorityHost)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		p.forwardUpstream(w, r, decision.Request, clientIP)
	case ICAPModifiedResponse:
		if decision.Response == nil {
			p.logf("ICAP REQMOD returned empty modified response for %s %s", r.Method, authorityHost)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		prepared, err := prepareHTTPResponse(r.Method, decision.Response)
		if err != nil {
			p.logf("ICAP REQMOD returned invalid response for %s %s: %v", r.Method, authorityHost, err)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		if err := writePreparedHTTPResponse(w, prepared); err != nil {
			// Headers may already be on the wire; aborting the stream is the
			// only safe signal left. The error itself is not logged because it
			// can contain request-dependent details.
			p.logf("writing HTTP/3 response failed for %s %s", r.Method, authorityHost)
			panic(http.ErrAbortHandler)
		}
	default:
		p.logf("ICAP REQMOD returned unknown decision for %s %s", r.Method, authorityHost)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
	}
}

func (p *Proxy) forwardUpstream(w http.ResponseWriter, r *http.Request, reqMsg *HTTPRequestMessage, clientIP string) {
	outReq, err := newUpstreamRequest(r.Context(), reqMsg.Method, reqMsg.URL, reqMsg.Host, reqMsg.Header, reqMsg.Body)
	if err != nil {
		p.logf("cannot build upstream request for %s %s", reqMsg.Method, reqMsg.Host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	resp, err := p.upstream.RoundTrip(outReq)
	if err != nil {
		// Do not log err: net/http errors include the full URL including query
		// strings, which may contain sensitive tokens.
		p.logf("upstream request failed for %s %s", reqMsg.Method, reqMsg.Host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	defer resp.Body.Close()

	if p.cfg.EnableRESPMOD && (reqMsg.Method == http.MethodGet || reqMsg.Method == http.MethodPost) &&
		resp.StatusCode == http.StatusOK && isHTMLContentType(resp.Header.Get("Content-Type")) &&
		(resp.ContentLength < 0 || resp.ContentLength <= p.cfg.MaxICAPBody) {
		p.tryRESPMOD(w, r, reqMsg, resp, clientIP)
		return
	}
	p.streamUpstreamResponse(w, reqMsg.Method, resp, resp.Body)
}

func isHTMLContentType(contentType string) bool {
	base := contentType
	if idx := strings.IndexByte(base, ';'); idx >= 0 {
		base = base[:idx]
	}
	base = strings.ToLower(strings.TrimSpace(base))
	return base == "text/html" || base == "text/xhtml"
}

func responseReason(resp *http.Response) string {
	status := strconv.Itoa(resp.StatusCode)
	reason := strings.TrimSpace(resp.Status)
	if strings.HasPrefix(reason, status) {
		reason = strings.TrimSpace(strings.TrimPrefix(reason, status))
	}
	return reason
}

func upstreamResponseHeaders(resp *http.Response) http.Header {
	headers := sanitizeHeader(resp.Header)
	if resp.ContentLength >= 0 && headers.Get("Content-Length") == "" && resp.StatusCode != http.StatusNoContent && resp.StatusCode != http.StatusNotModified {
		headers.Set("Content-Length", strconv.FormatInt(resp.ContentLength, 10))
	}
	return headers
}

func (p *Proxy) tryRESPMOD(w http.ResponseWriter, r *http.Request, reqMsg *HTTPRequestMessage, resp *http.Response, clientIP string) {
	body, exceeded, err := readBoundedBody(resp.Body, p.cfg.MaxICAPBody)
	if err != nil {
		p.logf("reading HTML response for RESPMOD failed for %s %s", reqMsg.Method, reqMsg.Host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if exceeded {
		restored := io.MultiReader(bytes.NewReader(body), resp.Body)
		p.streamUpstreamResponse(w, reqMsg.Method, resp, restored)
		return
	}
	if len(body) == 0 {
		p.serveBufferedUpstream(w, reqMsg.Method, resp, body)
		return
	}

	resmodReq := &HTTPRequestMessage{
		Method: reqMsg.Method,
		URL:    reqMsg.URL,
		Host:   reqMsg.Host,
		Header: reqMsg.Header,
	}
	resmodResp := &HTTPResponseMessage{
		StatusCode: resp.StatusCode,
		Reason:     responseReason(resp),
		Header:     upstreamResponseHeaders(resp),
		Body:       body,
	}
	decision, err := p.icap.RESPMOD(r.Context(), resmodReq, resmodResp, clientIP)
	if err != nil {
		p.logf("ICAP RESPMOD failed for %s %s: %v", reqMsg.Method, reqMsg.Host, err)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	switch decision.Kind {
	case ICAPNoModification:
		p.serveBufferedUpstream(w, reqMsg.Method, resp, body)
	case ICAPModifiedResponse:
		if decision.Response == nil {
			p.logf("ICAP RESPMOD returned empty response for %s %s", reqMsg.Method, reqMsg.Host)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		prepared, err := prepareHTTPResponse(reqMsg.Method, decision.Response)
		if err != nil {
			p.logf("ICAP RESPMOD returned invalid response for %s %s: %v", reqMsg.Method, reqMsg.Host, err)
			writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
			return
		}
		if err := writePreparedHTTPResponse(w, prepared); err != nil {
			p.logf("writing HTTP/3 RESPMOD response failed for %s %s", reqMsg.Method, reqMsg.Host)
			panic(http.ErrAbortHandler)
		}
	default:
		p.logf("ICAP RESPMOD returned invalid decision for %s %s", reqMsg.Method, reqMsg.Host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
	}
}

func (p *Proxy) serveBufferedUpstream(w http.ResponseWriter, method string, resp *http.Response, body []byte) {
	msg := &HTTPResponseMessage{
		StatusCode: resp.StatusCode,
		Reason:     responseReason(resp),
		Header:     upstreamResponseHeaders(resp),
		Body:       body,
	}
	prepared, err := prepareHTTPResponse(method, msg)
	if err != nil {
		p.logf("upstream response invalid for %s: %v", method, err)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if err := writePreparedHTTPResponse(w, prepared); err != nil {
		p.logf("writing HTTP/3 upstream response failed for %s", method)
		panic(http.ErrAbortHandler)
	}
}

func validateResponseHeaders(headers http.Header) error {
	for name, values := range headers {
		if !validHeaderName(name) {
			return fmt.Errorf("invalid response header name")
		}
		for _, value := range values {
			for i := 0; i < len(value); i++ {
				c := value[i]
				if c == '\r' || c == '\n' || c == 0 || c == 0x7f || (c < 0x20 && c != '\t') {
					return fmt.Errorf("invalid response header value")
				}
			}
		}
	}
	return nil
}

type preparedHTTPResponse struct {
	status      int
	headers     http.Header
	body        []byte
	bodyAllowed bool
}

func prepareHTTPResponse(method string, msg *HTTPResponseMessage) (*preparedHTTPResponse, error) {
	if msg == nil {
		return nil, fmt.Errorf("nil response")
	}
	if msg.StatusCode < 200 || msg.StatusCode > 599 {
		return nil, fmt.Errorf("invalid response status %d", msg.StatusCode)
	}
	headers := sanitizeHeader(msg.Header)
	if err := validateResponseHeaders(headers); err != nil {
		return nil, err
	}
	bodyAllowed := method != http.MethodHead && msg.StatusCode != http.StatusNoContent && msg.StatusCode != http.StatusNotModified
	if !bodyAllowed && len(msg.Body) > 0 {
		return nil, fmt.Errorf("response must not contain a body")
	}
	if contentLengths := headers.Values("Content-Length"); len(contentLengths) > 0 {
		first := strings.TrimSpace(contentLengths[0])
		cl, err := strconv.ParseInt(first, 10, 64)
		if err != nil || cl < 0 {
			return nil, fmt.Errorf("invalid Content-Length")
		}
		for _, other := range contentLengths[1:] {
			if strings.TrimSpace(other) != first {
				return nil, fmt.Errorf("conflicting Content-Length headers")
			}
		}
		if bodyAllowed && cl != int64(len(msg.Body)) {
			return nil, fmt.Errorf("Content-Length does not match body length")
		}
	}
	return &preparedHTTPResponse{
		status:      msg.StatusCode,
		headers:     headers,
		body:        msg.Body,
		bodyAllowed: bodyAllowed,
	}, nil
}

func applyResponseHeaders(w http.ResponseWriter, headers http.Header) {
	dst := w.Header()
	for k := range dst {
		delete(dst, k)
	}
	for name, values := range headers {
		dst[name] = append([]string(nil), values...)
	}
	if _, ok := dst["Date"]; !ok {
		// A nil value keeps the key present so quic-go does not inject Date,
		// while emitting no header field on the wire.
		dst["Date"] = nil
	}
	if _, ok := dst["Content-Type"]; !ok {
		dst["Content-Type"] = nil
	}
}

func writePreparedHTTPResponse(w http.ResponseWriter, prepared *preparedHTTPResponse) error {
	applyResponseHeaders(w, prepared.headers)
	w.WriteHeader(prepared.status)
	if prepared.bodyAllowed && len(prepared.body) > 0 {
		if _, err := w.Write(prepared.body); err != nil {
			return err
		}
	}
	return nil
}

type flushWriter struct {
	w http.ResponseWriter
	f http.Flusher
}

func (fw flushWriter) Write(p []byte) (int, error) {
	n, err := fw.w.Write(p)
	if err == nil && fw.f != nil {
		fw.f.Flush()
	}
	return n, err
}

func (p *Proxy) streamUpstreamResponse(w http.ResponseWriter, method string, resp *http.Response, body io.Reader) {
	if resp.StatusCode < 200 || resp.StatusCode > 599 {
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	headers := upstreamResponseHeaders(resp)
	if err := validateResponseHeaders(headers); err != nil {
		p.logf("upstream response has invalid headers for %s", method)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	applyResponseHeaders(w, headers)
	w.WriteHeader(resp.StatusCode)
	bodyAllowed := method != http.MethodHead && resp.StatusCode != http.StatusNoContent && resp.StatusCode != http.StatusNotModified
	if !bodyAllowed {
		return
	}
	flusher, _ := w.(http.Flusher)
	buf := make([]byte, 32*1024)
	if _, err := io.CopyBuffer(flushWriter{w: w, f: flusher}, body, buf); err != nil {
		// Headers and possibly partial body are already on the wire. Reset the
		// HTTP/3 stream so the peer detects the truncated response instead of
		// treating it as a clean end of stream.
		p.logf("streaming upstream body failed for %s", method)
		panic(http.ErrAbortHandler)
	}
	if len(resp.Trailer) > 0 {
		for name, values := range resp.Trailer {
			if !validHeaderName(name) {
				continue
			}
			for _, v := range values {
				if strings.ContainsAny(v, "\r\n") {
					continue
				}
				w.Header()[http.TrailerPrefix+http.CanonicalHeaderKey(name)] = append(w.Header()[http.TrailerPrefix+http.CanonicalHeaderKey(name)], v)
			}
		}
	}
}
