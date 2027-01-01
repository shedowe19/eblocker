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
	"time"
)

func (p *Proxy) logf(format string, args ...any) {
	if p.logger != nil {
		p.logger.Printf(format, args...)
	}
}

func (p *Proxy) verbosef(format string, args ...any) {
	if p.cfg.Verbose {
		p.logf(format, args...)
	}
}

func requestPathForLog(r *http.Request) string {
	if r == nil || r.URL == nil {
		return ""
	}
	path := r.URL.Path
	if !strings.HasPrefix(path, "/") {
		return ""
	}
	return path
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
		// Keep the bytes already read so callers can restore them in front of
		// the remaining stream instead of silently dropping up to max+1 bytes.
		return data, true, nil
	}
	return data, false, nil
}

func (p *Proxy) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	started := time.Now()
	if r.TLS == nil {
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	sni, err := normalizeDNSName(r.TLS.ServerName)
	if err != nil {
		clientIP, _ := clientIPFromRemoteAddr(r.RemoteAddr)
		p.emitQuic(clientIP, sanitizeSinkHost(r.TLS.ServerName), "blocked", latencySince(started))
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	eventClientIP, _ := clientIPFromRemoteAddr(r.RemoteAddr)
	// Minimal verbose logging: method, validated SNI and path without query
	// string, headers or payload.
	p.verbosef("request method=%q host=%s path=%q", r.Method, sni, requestPathForLog(r))
	// 0-RTT requests arrive before the TLS handshake is complete and are
	// replayable. Reject them before any ICAP, upstream or tunnel side effect;
	// the resumed connection stays usable once the handshake completes.
	if r.ProtoMajor == 3 && !r.TLS.HandshakeComplete {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusTooEarly, "Too Early")
		return
	}
	if r.Method == http.MethodConnect {
		p.serveConnect(w, r, sni)
		return
	}
	if !isValidHTTPToken(r.Method) {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	if r.Header.Get("Upgrade") != "" {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	authorityHost, err := hostFromAuthority(r.Host)
	if err != nil {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusBadRequest, "Bad Request")
		return
	}
	if authorityHost != sni {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusMisdirectedRequest, "Misdirected Request")
		return
	}
	if r.URL == nil || !strings.EqualFold(r.URL.Scheme, "https") || r.URL.User != nil || r.URL.Opaque != "" || r.URL.Fragment != "" || !strings.HasPrefix(r.URL.Path, "/") {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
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
	eventClientIP = clientIP

	if r.Body != nil {
		defer r.Body.Close()
	}
	if r.ContentLength > p.cfg.MaxICAPBody {
		p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
		writeHTTPError(w, http.StatusRequestEntityTooLarge, "Payload Too Large")
		return
	}
	var body []byte
	if r.Body != nil {
		var tooLarge bool
		body, tooLarge, err = readBoundedBody(r.Body, p.cfg.MaxICAPBody)
		if err != nil {
			p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
			writeHTTPError(w, http.StatusBadRequest, "Bad Request")
			return
		}
		if tooLarge {
			p.emitQuic(eventClientIP, sni, "blocked", latencySince(started))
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
		p.emitQuic(eventClientIP, sni, "error", latencySince(started))
		p.logf("ICAP REQMOD failed for %s %s", r.Method, authorityHost)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	finalReq, prepared, err := p.applyREQMODDecision(reqMsg, decision, sni, authorityHost, false)
	if err != nil {
		p.emitQuic(eventClientIP, sni, "error", latencySince(started))
		p.logf("ICAP REQMOD returned invalid decision for %s %s", r.Method, authorityHost)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if prepared != nil {
		p.emitQuic(eventClientIP, sni, classifyPreparedResponseDecision(prepared), latencySince(started))
		p.writePreparedOrAbort(w, r.Method, authorityHost, prepared)
		return
	}
	p.emitQuic(eventClientIP, sni, "allowed", latencySince(started))
	p.forwardUpstream(w, r, finalReq, clientIP)
}

// applyREQMODDecision validates ICAP REQMOD outcomes. Every modified request
// must stay on the originally validated SNI/host and port 443, so a policy
// rewrite can never redirect traffic to another virtual host or port.
func (p *Proxy) applyREQMODDecision(original *HTTPRequestMessage, decision *ICAPDecision, sni, authorityHost string, tunnel bool) (*HTTPRequestMessage, *preparedHTTPResponse, error) {
	if decision == nil {
		return nil, nil, fmt.Errorf("nil ICAP decision")
	}
	switch decision.Kind {
	case ICAPNoModification:
		return original, nil, nil
	case ICAPModifiedRequest:
		req := decision.Request
		if req == nil {
			return nil, nil, fmt.Errorf("empty modified request")
		}
		if !isValidHTTPToken(req.Method) {
			return nil, nil, fmt.Errorf("invalid modified method")
		}
		if tunnel {
			if req.Method != http.MethodConnect {
				return nil, nil, fmt.Errorf("modified tunnel request must remain CONNECT")
			}
			if len(req.Body) != 0 {
				return nil, nil, fmt.Errorf("modified tunnel request must not contain a body")
			}
		} else if req.Method == http.MethodConnect {
			return nil, nil, fmt.Errorf("modified request must not change method to CONNECT")
		}
		if req.URL == nil || !strings.EqualFold(req.URL.Scheme, "https") || req.URL.User != nil || req.URL.Opaque != "" || req.URL.Fragment != "" {
			return nil, nil, fmt.Errorf("modified request URL is not a valid absolute https URL")
		}
		if req.URL.Path == "" && req.URL.RawPath == "" {
			req.URL.Path = "/"
		}
		urlHost, err := hostFromAuthority(req.URL.Host)
		if err != nil {
			return nil, nil, fmt.Errorf("invalid modified URL host: %w", err)
		}
		host, err := hostFromAuthority(req.Host)
		if err != nil {
			return nil, nil, fmt.Errorf("invalid modified Host: %w", err)
		}
		if urlHost != sni || host != sni || host != authorityHost {
			return nil, nil, fmt.Errorf("modified request host does not match SNI")
		}
		req.URL.Scheme = "https"
		req.URL.Host = urlHost
		req.Host = host
		req.Header = sanitizeHeader(req.Header, "host", "content-length", "x-client-ip")
		if tunnel {
			req.Body = nil
		} else if p.cfg.MaxICAPBody > 0 && int64(len(req.Body)) > p.cfg.MaxICAPBody {
			return nil, nil, fmt.Errorf("modified request body exceeds limit")
		}
		return req, nil, nil
	case ICAPModifiedResponse:
		if decision.Response == nil {
			return nil, nil, fmt.Errorf("empty modified response")
		}
		prepared, err := prepareHTTPResponse(original.Method, decision.Response)
		if err != nil {
			return nil, nil, fmt.Errorf("invalid modified response: %w", err)
		}
		return nil, prepared, nil
	default:
		return nil, nil, fmt.Errorf("unknown decision")
	}
}

// classifyPreparedResponseDecision derives the QUIC event decision from an
// ICAP REQMOD prepared/modified response. It is instrumentation-only: the
// response written to the client is never changed.
//
// A normal allowed GET fulfilled by UpstreamTlsForwarderProcessor arrives as
// an ICAP prepared origin response (e.g. HTTP 200 with origin headers/body)
// and must be recorded as "allowed", not "blocked". eBlocker block, redirect
// and no-content substitutes are recognized by the generated response
// artifacts actually available in ICAP:
//   - 307 Temporary Redirect to about:blank (blocked subresource), empty body
//   - 303 See Other redirect without Content-Type (eBlocker block/redirect page)
//   - 204 No Content with Access-Control-Allow-Origin: * (no-content abort)
//   - 200 empty text/html; charset=utf-8 or text/css (blocked iframe/stylesheet)
//   - 200 image/svg+xml eBlocker one-pixel redirect SVG (blocked document/legacy)
//
// Everything else (origin responses prepared by the TLS forwarder or another
// allowed upstream response) is recorded as "allowed". Unknown eBlocker
// substitutes such as surrogates are delivered content and are treated as
// allowed responses. The classifier only inspects status, headers and body in
// memory; nothing from the response is copied into events or logs.
func classifyPreparedResponseDecision(prepared *preparedHTTPResponse) string {
	if prepared == nil {
		return "allowed"
	}
	contentType := strings.ToLower(strings.TrimSpace(prepared.headers.Get("Content-Type")))
	location := strings.TrimSpace(prepared.headers.Get("Location"))
	body := prepared.body
	switch prepared.status {
	case http.StatusTemporaryRedirect:
		if len(body) == 0 && strings.EqualFold(location, "about:blank") {
			return "blocked"
		}
	case http.StatusSeeOther:
		if len(body) == 0 && location != "" && contentType == "" {
			return "blocked"
		}
	case http.StatusNoContent:
		if len(body) == 0 && strings.TrimSpace(prepared.headers.Get("Access-Control-Allow-Origin")) == "*" {
			return "blocked"
		}
	case http.StatusOK:
		if len(body) == 0 && (contentType == "text/html; charset=utf-8" || contentType == "text/css") {
			return "blocked"
		}
		if strings.HasPrefix(contentType, "image/svg+xml") &&
			bytes.Contains(body, []byte("onload=\"redirect();\"")) &&
			bytes.Contains(body, []byte("document.location =")) &&
			bytes.Contains(body, []byte("/redirect/prepare?url=")) {
			return "blocked"
		}
	}
	return "allowed"
}

func (p *Proxy) writePreparedOrAbort(w http.ResponseWriter, method, host string, prepared *preparedHTTPResponse) {
	if err := writePreparedHTTPResponse(w, prepared); err != nil {
		// Headers may already be on the wire; aborting the stream is the only
		// safe signal left. The error itself is not logged because it can
		// contain request-dependent details.
		p.logf("writing HTTP/3 response failed for %s %s", method, host)
		panic(http.ErrAbortHandler)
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

	if p.cfg.EnableRESPMOD && isRESPMODResponseCandidate(reqMsg.Method, resp.StatusCode, resp.ContentLength,
		reqMsg.URL, resp.Header, p.cfg.MaxICAPBody) {
		p.tryRESPMOD(w, r, reqMsg, resp, clientIP)
		return
	}
	p.streamUpstreamResponse(w, reqMsg.Method, resp, resp.Body)
}

// downloadContentTypes mirrors the download/document/archive/dangerous types
// defined by SquidConfigController and HttpsShieldDownloadProtectionResponseProcessor
// so QUIC/HTTP3 responses reach the same ICAP RESPMOD download protection gate.
var downloadContentTypes = map[string]struct{}{
	"text/plain":                    {},
	"application/octet-stream":      {},
	"binary/octet-stream":           {},
	"application/x-download":        {},
	"application/force-download":    {},
	"application/download":          {},
	"application/pdf":               {},
	"application/zip":               {},
	"application/x-zip-compressed":  {},
	"application/zip-compressed":    {},
	"application/x-rar-compressed":  {},
	"application/x-rar":             {},
	"application/vnd.rar":           {},
	"application/x-7z-compressed":   {},
	"application/gzip":              {},
	"application/x-gzip":            {},
	"application/x-tar":             {},
	"application/x-bzip2":           {},
	"application/x-bzip":            {},
	"application/x-xz":              {},
	"application/epub+zip":          {},
	"application/msword":            {},
	"application/vnd.ms-excel":      {},
	"application/vnd.ms-powerpoint": {},
	"application/vnd.openxmlformats-officedocument.wordprocessingml.document":   {},
	"application/vnd.openxmlformats-officedocument.wordprocessingml.template":   {},
	"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":         {},
	"application/vnd.openxmlformats-officedocument.spreadsheetml.template":      {},
	"application/vnd.openxmlformats-officedocument.presentationml.presentation": {},
	"application/vnd.openxmlformats-officedocument.presentationml.template":     {},
	"application/vnd.ms-word.document.macroEnabled.12":                          {},
	"application/vnd.ms-excel.sheet.macroEnabled.12":                            {},
	"application/vnd.ms-powerpoint.presentation.macroEnabled.12":                {},
	"application/vnd.oasis.opendocument.text":                                   {},
	"application/vnd.oasis.opendocument.spreadsheet":                            {},
	"application/vnd.oasis.opendocument.presentation":                           {},
	"application/vnd.oasis.opendocument.graphics":                               {},
	"application/vnd.oasis.opendocument.formula":                                {},
	"application/vnd.oasis.opendocument.database":                               {},
	"application/x-msdownload":                                                  {},
	"application/x-msdos-program":                                               {},
	"application/x-dosexec":                                                     {},
	"application/x-executable":                                                  {},
	"application/x-msi":                                                         {},
	"application/x-msi-package":                                                 {},
	"application/x-ms-installer":                                                {},
	"application/x-installer":                                                   {},
	"application/java-archive":                                                  {},
	"application/vnd.android.package-archive":                                   {},
	"application/x-sh":                                                          {},
	"application/x-shellscript":                                                 {},
	"application/x-powershell":                                                  {},
	"application/hta":                                                           {},
	"application/x-hta":                                                         {},
	"application/x-vbs":                                                         {},
	"application/x-ms-shortcut":                                                 {},
	"application/vnd.microsoft.portable-executable":                             {},
}

// downloadURLSuffixes matches the dangerous/archive/document extensions covered
// by the Squid download_extension ACL. JavaScript is intentionally excluded to
// avoid routing every script asset through RESPMOD; downloads are still gated
// by attachment, missing and unlisted content-type rules.
var downloadURLSuffixes = map[string]struct{}{
	"exe": {}, "msi": {}, "msp": {}, "com": {}, "scr": {}, "cpl": {}, "lnk": {},
	"bat": {}, "cmd": {}, "ps1": {}, "psm1": {}, "vbs": {}, "vbe": {}, "jse": {},
	"wsf": {}, "wsh": {}, "hta": {}, "reg": {}, "jar": {}, "apk": {}, "appimage": {},
	"dll": {}, "sh": {}, "zip": {}, "rar": {}, "7z": {}, "tar": {}, "gz": {}, "tgz": {},
	"bz2": {}, "xz": {}, "pdf": {}, "doc": {}, "docx": {}, "docm": {}, "xls": {},
	"xlsx": {}, "xlsm": {}, "ppt": {}, "pptx": {}, "pptm": {}, "odt": {}, "ods": {},
	"odp": {}, "odg": {}, "odb": {}, "odf": {}, "epub": {},
}

func baseContentType(contentType string) string {
	if idx := strings.IndexByte(contentType, ';'); idx >= 0 {
		contentType = contentType[:idx]
	}
	return strings.ToLower(strings.TrimSpace(contentType))
}

func isHTMLContentType(contentType string) bool {
	base := baseContentType(contentType)
	return base == "text/html" || base == "text/xhtml" || base == "application/xhtml+xml"
}

func isDownloadProtectionContentType(contentType string) bool {
	base := baseContentType(contentType)
	if base == "" {
		// Missing or empty Content-Type: without its header a response cannot be
		// classified as HTML/media, so it must be inspected as a download candidate.
		return true
	}
	_, ok := downloadContentTypes[base]
	return ok
}

func isAttachmentDisposition(header http.Header) bool {
	for name, values := range header {
		if !strings.EqualFold(name, "Content-Disposition") {
			continue
		}
		for _, value := range values {
			disposition := strings.ToLower(strings.TrimSpace(value))
			if idx := strings.IndexByte(disposition, ';'); idx >= 0 {
				disposition = strings.TrimSpace(disposition[:idx])
			}
			if disposition == "attachment" {
				return true
			}
		}
	}
	return false
}

func hasDownloadURLSuffix(requestURL *url.URL) bool {
	if requestURL == nil {
		return false
	}
	segment := requestURL.Path
	if idx := strings.LastIndexAny(segment, "/\\"); idx >= 0 {
		segment = segment[idx+1:]
	}
	segment = strings.TrimRight(segment, " .")
	dot := strings.LastIndexByte(segment, '.')
	if dot < 0 || dot == len(segment)-1 {
		return false
	}
	_, ok := downloadURLSuffixes[strings.ToLower(segment[dot+1:])]
	return ok
}

// isRESPMODResponseCandidate decides whether an upstream response should be
// buffered (bounded by maxICAPBody) and inspected via ICAP RESPMOD. It covers
// HTML responses and download/document candidates that may not advertise a
// listed Content-Type (missing type, Content-Disposition attachment, or a
// dangerous/archive/document URL suffix). Known responses above maxICAPBody and
// large media streams stay on the direct streaming path.
func isRESPMODResponseCandidate(method string, statusCode int, contentLength int64,
	requestURL *url.URL, header http.Header, maxICAPBody int64) bool {
	if method != http.MethodGet && method != http.MethodPost {
		return false
	}
	if statusCode != http.StatusOK {
		return false
	}
	if maxICAPBody > 0 && contentLength > maxICAPBody {
		return false
	}
	if isHTMLContentType(header.Get("Content-Type")) {
		return true
	}
	if isDownloadProtectionContentType(header.Get("Content-Type")) {
		return true
	}
	if isAttachmentDisposition(header) {
		return true
	}
	return hasDownloadURLSuffix(requestURL)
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
		p.logf("reading response for RESPMOD failed for %s %s", reqMsg.Method, reqMsg.Host)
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
		p.logf("ICAP RESPMOD failed for %s %s", reqMsg.Method, reqMsg.Host)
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
			p.logf("ICAP RESPMOD returned invalid response for %s %s", reqMsg.Method, reqMsg.Host)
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
		p.logf("upstream response invalid for %s", method)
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
