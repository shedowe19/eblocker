package main

import (
	"bufio"
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"strconv"
	"strings"
	"time"
)

const (
	defaultICAPTimeout = 30 * time.Second
	defaultMaxICAPBody = 16 << 20
	maxICAPLineBytes   = 8 << 10
	maxICAPHeaderBytes = 64 << 10
	maxICAPHeaderCount = 512
)

// HTTPRequestMessage is the HTTP request representation exchanged with ICAP.
// ICAP framing follows RFC 3507 (https://datatracker.ietf.org/doc/html/rfc3507)
// and matches the netty-icap 2.1.5 encoder/decoder used by eblocker-icapserver
// (e.g. Encapsulated offsets and "0; ieof" chunk termination).
type HTTPRequestMessage struct {
	Method string
	URL    *url.URL
	Host   string
	Header http.Header
	Body   []byte
}

// HTTPResponseMessage is the HTTP response representation exchanged with ICAP.
type HTTPResponseMessage struct {
	StatusCode int
	Reason     string
	Header     http.Header
	Body       []byte
}

type ICAPDecisionKind int

const (
	ICAPNoModification ICAPDecisionKind = iota
	ICAPModifiedRequest
	ICAPModifiedResponse
)

type ICAPDecision struct {
	Kind     ICAPDecisionKind
	Request  *HTTPRequestMessage
	Response *HTTPResponseMessage
}

// ICAPClient performs one REQMOD/RESPMOD exchange over a short-lived TCP
// connection. A dedicated connection per request avoids desynchronization
// after timeouts or malformed server responses.
type ICAPClient struct {
	Addr    string
	Timeout time.Duration
	MaxBody int64
}

func NewICAPClient(addr string, timeout time.Duration, maxBody int64) *ICAPClient {
	if timeout <= 0 {
		timeout = defaultICAPTimeout
	}
	if maxBody <= 0 {
		maxBody = defaultMaxICAPBody
	}
	return &ICAPClient{Addr: addr, Timeout: timeout, MaxBody: maxBody}
}

func normalizeIPLiteral(raw string) (string, error) {
	if raw == "" {
		return "", fmt.Errorf("empty IP address")
	}
	addr, err := netip.ParseAddr(raw)
	if err != nil {
		return "", fmt.Errorf("invalid IP address")
	}
	if addr.Zone() != "" {
		return "", fmt.Errorf("IP address with zone is not supported")
	}
	return addr.Unmap().String(), nil
}

func validateICAPAddr(addr string) error {
	if addr == "" || strings.ContainsAny(addr, "\r\n \t") {
		return fmt.Errorf("invalid ICAP address")
	}
	if _, _, err := net.SplitHostPort(addr); err != nil {
		return fmt.Errorf("invalid ICAP address: %w", err)
	}
	return nil
}

func (c *ICAPClient) REQMOD(ctx context.Context, req *HTTPRequestMessage, clientIP string) (*ICAPDecision, error) {
	if req == nil {
		return nil, fmt.Errorf("nil request")
	}
	if c.MaxBody > 0 && int64(len(req.Body)) > c.MaxBody {
		return nil, fmt.Errorf("request body exceeds ICAP limit")
	}
	raw, err := encodeICAPREQMOD(req, clientIP, c.Addr)
	if err != nil {
		return nil, err
	}
	return c.exchange(ctx, raw)
}

func (c *ICAPClient) RESPMOD(ctx context.Context, req *HTTPRequestMessage, resp *HTTPResponseMessage, clientIP string) (*ICAPDecision, error) {
	if req == nil || resp == nil {
		return nil, fmt.Errorf("nil request or response")
	}
	if c.MaxBody > 0 && int64(len(resp.Body)) > c.MaxBody {
		return nil, fmt.Errorf("response body exceeds ICAP limit")
	}
	raw, err := encodeICAPRESPMOD(req, resp, clientIP, c.Addr)
	if err != nil {
		return nil, err
	}
	return c.exchange(ctx, raw)
}

func (c *ICAPClient) exchange(ctx context.Context, raw []byte) (*ICAPDecision, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	if err := validateICAPAddr(c.Addr); err != nil {
		return nil, err
	}
	timeout := c.Timeout
	if timeout <= 0 {
		timeout = defaultICAPTimeout
	}
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	dialer := &net.Dialer{}
	conn, err := dialer.DialContext(ctx, "tcp", c.Addr)
	if err != nil {
		return nil, fmt.Errorf("dial ICAP: %w", err)
	}
	defer conn.Close()
	if deadline, ok := ctx.Deadline(); ok {
		_ = conn.SetDeadline(deadline)
	}
	stop := context.AfterFunc(ctx, func() { _ = conn.Close() })
	defer stop()
	if err := writeAll(conn, raw); err != nil {
		return nil, fmt.Errorf("write ICAP request: %w", err)
	}
	br := bufio.NewReaderSize(conn, 32*1024)
	maxBody := c.MaxBody
	if maxBody <= 0 {
		maxBody = defaultMaxICAPBody
	}
	decision, err := parseICAPDecision(br, maxBody)
	if err != nil {
		return nil, fmt.Errorf("read ICAP response: %w", err)
	}
	return decision, nil
}

func writeAll(w io.Writer, data []byte) error {
	for len(data) > 0 {
		n, err := w.Write(data)
		if err != nil {
			return err
		}
		if n <= 0 {
			return io.ErrShortWrite
		}
		data = data[n:]
	}
	return nil
}

func encodeHTTPRequestHead(req *HTTPRequestMessage) ([]byte, error) {
	if req == nil || req.URL == nil {
		return nil, fmt.Errorf("nil request URL")
	}
	if !isValidHTTPToken(req.Method) {
		return nil, fmt.Errorf("invalid HTTP method")
	}
	if !strings.EqualFold(req.URL.Scheme, "https") || req.URL.Host == "" {
		return nil, fmt.Errorf("request URL must be absolute https")
	}
	if req.URL.User != nil || req.URL.Fragment != "" {
		return nil, fmt.Errorf("request URL must not contain userinfo or fragment")
	}
	urlHost, err := hostFromAuthority(req.URL.Host)
	if err != nil {
		return nil, fmt.Errorf("invalid request URL host: %w", err)
	}
	host := urlHost
	if req.Host != "" {
		host, err = hostFromAuthority(req.Host)
		if err != nil {
			return nil, fmt.Errorf("invalid request Host: %w", err)
		}
	}
	var buf bytes.Buffer
	buf.WriteString(req.Method)
	buf.WriteByte(' ')
	buf.WriteString(req.URL.String())
	buf.WriteString(" HTTP/1.1\r\n")
	buf.WriteString("Host: ")
	buf.WriteString(host)
	buf.WriteString("\r\n")
	headers := sanitizeHeader(req.Header, "host", "content-length", "x-client-ip")
	writeHeaderBlock(&buf, headers)
	if len(req.Body) > 0 {
		fmt.Fprintf(&buf, "Content-Length: %d\r\n", len(req.Body))
	}
	buf.WriteString("\r\n")
	return buf.Bytes(), nil
}

func encodeHTTPResponseHead(resp *HTTPResponseMessage) ([]byte, error) {
	if resp == nil {
		return nil, fmt.Errorf("nil response")
	}
	if resp.StatusCode < 200 || resp.StatusCode > 599 {
		return nil, fmt.Errorf("invalid HTTP response status %d", resp.StatusCode)
	}
	reason := resp.Reason
	if reason == "" {
		reason = http.StatusText(resp.StatusCode)
	}
	if strings.ContainsAny(reason, "\r\n") {
		return nil, fmt.Errorf("invalid HTTP reason phrase")
	}
	var buf bytes.Buffer
	fmt.Fprintf(&buf, "HTTP/1.1 %d %s\r\n", resp.StatusCode, reason)
	headers := sanitizeHeader(resp.Header, "content-length")
	if resp.StatusCode != http.StatusNoContent && resp.StatusCode != http.StatusNotModified {
		fmt.Fprintf(&buf, "Content-Length: %d\r\n", len(resp.Body))
	}
	writeHeaderBlock(&buf, headers)
	buf.WriteString("\r\n")
	return buf.Bytes(), nil
}

func encodeICAPREQMOD(req *HTTPRequestMessage, clientIP, icapAddr string) ([]byte, error) {
	if req == nil {
		return nil, fmt.Errorf("nil request")
	}
	if err := validateICAPAddr(icapAddr); err != nil {
		return nil, err
	}
	ip, err := normalizeIPLiteral(clientIP)
	if err != nil {
		return nil, fmt.Errorf("invalid X-Client-IP: %w", err)
	}
	httpHead, err := encodeHTTPRequestHead(req)
	if err != nil {
		return nil, err
	}
	hasBody := len(req.Body) > 0
	var buf bytes.Buffer
	fmt.Fprintf(&buf, "REQMOD icap://%s/request ICAP/1.0\r\n", icapAddr)
	fmt.Fprintf(&buf, "Host: %s\r\n", icapAddr)
	buf.WriteString("Allow: 204\r\n")
	fmt.Fprintf(&buf, "X-Client-IP: %s\r\n", ip)
	if hasBody {
		fmt.Fprintf(&buf, "Encapsulated: req-hdr=0, req-body=%d\r\n\r\n", len(httpHead))
	} else {
		fmt.Fprintf(&buf, "Encapsulated: req-hdr=0, null-body=%d\r\n\r\n", len(httpHead))
	}
	buf.Write(httpHead)
	if hasBody {
		writeIEBody(&buf, req.Body)
	}
	return buf.Bytes(), nil
}

func encodeICAPRESPMOD(req *HTTPRequestMessage, resp *HTTPResponseMessage, clientIP, icapAddr string) ([]byte, error) {
	if req == nil || resp == nil {
		return nil, fmt.Errorf("nil request or response")
	}
	if err := validateICAPAddr(icapAddr); err != nil {
		return nil, err
	}
	ip, err := normalizeIPLiteral(clientIP)
	if err != nil {
		return nil, fmt.Errorf("invalid X-Client-IP: %w", err)
	}
	reqHead, err := encodeHTTPRequestHead(req)
	if err != nil {
		return nil, err
	}
	respHead, err := encodeHTTPResponseHead(resp)
	if err != nil {
		return nil, err
	}
	hasBody := resp.StatusCode != http.StatusNoContent && resp.StatusCode != http.StatusNotModified && req.Method != http.MethodHead
	var buf bytes.Buffer
	fmt.Fprintf(&buf, "RESPMOD icap://%s/response ICAP/1.0\r\n", icapAddr)
	fmt.Fprintf(&buf, "Host: %s\r\n", icapAddr)
	buf.WriteString("Allow: 204\r\n")
	fmt.Fprintf(&buf, "X-Client-IP: %s\r\n", ip)
	respHeadOffset := len(reqHead)
	bodyOffset := len(reqHead) + len(respHead)
	if hasBody {
		fmt.Fprintf(&buf, "Encapsulated: req-hdr=0, res-hdr=%d, res-body=%d\r\n\r\n", respHeadOffset, bodyOffset)
	} else {
		fmt.Fprintf(&buf, "Encapsulated: req-hdr=0, res-hdr=%d, null-body=%d\r\n\r\n", respHeadOffset, bodyOffset)
	}
	buf.Write(reqHead)
	buf.Write(respHead)
	if hasBody {
		writeIEBody(&buf, resp.Body)
	}
	return buf.Bytes(), nil
}

func writeIEBody(buf *bytes.Buffer, body []byte) {
	const chunkSize = 32 * 1024
	for len(body) > 0 {
		n := len(body)
		if n > chunkSize {
			n = chunkSize
		}
		fmt.Fprintf(buf, "%x\r\n", n)
		buf.Write(body[:n])
		buf.WriteString("\r\n")
		body = body[n:]
	}
	buf.WriteString("0\r\n\r\n")
}

func readLineLimited(br *bufio.Reader, max int) (string, error) {
	var line []byte
	for {
		frag, err := br.ReadSlice('\n')
		if len(line)+len(frag) > max {
			return "", fmt.Errorf("ICAP line exceeds %d bytes", max)
		}
		line = append(line, frag...)
		if err == nil {
			break
		}
		if errors.Is(err, bufio.ErrBufferFull) {
			continue
		}
		return "", err
	}
	if len(line) < 2 || line[len(line)-2] != '\r' || line[len(line)-1] != '\n' {
		return "", fmt.Errorf("line is not CRLF terminated")
	}
	return string(line[:len(line)-2]), nil
}

func parseHeaderLine(line string) (string, string, error) {
	idx := strings.IndexByte(line, ':')
	if idx <= 0 {
		return "", "", fmt.Errorf("malformed header line")
	}
	name := line[:idx]
	if !validHeaderName(name) {
		return "", "", fmt.Errorf("invalid header name")
	}
	value := strings.Trim(line[idx+1:], " \t")
	if strings.ContainsAny(value, "\r\n") {
		return "", "", fmt.Errorf("invalid header value")
	}
	return http.CanonicalHeaderKey(name), value, nil
}

func readHeadersLimited(br *bufio.Reader, maxBytes int) (http.Header, int, error) {
	headers := make(http.Header)
	total := 0
	count := 0
	for {
		line, err := readLineLimited(br, maxICAPLineBytes)
		if err != nil {
			return nil, total, err
		}
		total += len(line) + 2
		if total > maxBytes {
			return nil, total, fmt.Errorf("ICAP headers exceed %d bytes", maxBytes)
		}
		if line == "" {
			return headers, total, nil
		}
		count++
		if count > maxICAPHeaderCount {
			return nil, total, fmt.Errorf("too many ICAP headers")
		}
		name, value, err := parseHeaderLine(line)
		if err != nil {
			return nil, total, err
		}
		headers.Add(name, value)
	}
}

type icapResponseHead struct {
	code   int
	reason string
	header http.Header
}

func readICAPResponseHead(br *bufio.Reader) (*icapResponseHead, error) {
	line, err := readLineLimited(br, maxICAPLineBytes)
	if err != nil {
		return nil, err
	}
	parts := strings.SplitN(line, " ", 3)
	if len(parts) < 2 || !strings.HasPrefix(parts[0], "ICAP/1.") {
		return nil, fmt.Errorf("invalid ICAP status line")
	}
	code, err := strconv.Atoi(parts[1])
	if err != nil || code < 100 || code > 599 {
		return nil, fmt.Errorf("invalid ICAP status code")
	}
	reason := ""
	if len(parts) == 3 {
		reason = parts[2]
	}
	headers, _, err := readHeadersLimited(br, maxICAPHeaderBytes)
	if err != nil {
		return nil, err
	}
	return &icapResponseHead{code: code, reason: reason, header: headers}, nil
}

type encapsulatedEntry struct {
	name   string
	offset int64
}

func parseEncapsulatedHeader(value string) ([]encapsulatedEntry, error) {
	if strings.TrimSpace(value) == "" {
		return nil, fmt.Errorf("empty Encapsulated header")
	}
	parts := strings.Split(value, ",")
	entries := make([]encapsulatedEntry, 0, len(parts))
	seen := make(map[string]bool)
	for _, part := range parts {
		part = strings.TrimSpace(part)
		if part == "" {
			return nil, fmt.Errorf("empty Encapsulated entry")
		}
		kv := strings.Split(part, "=")
		if len(kv) != 2 {
			return nil, fmt.Errorf("malformed Encapsulated entry")
		}
		name := strings.ToLower(strings.TrimSpace(kv[0]))
		offStr := strings.TrimSpace(kv[1])
		switch name {
		case "req-hdr", "res-hdr", "req-body", "res-body", "null-body":
			// supported
		default:
			return nil, fmt.Errorf("unsupported Encapsulated entry %q", name)
		}
		if seen[name] {
			return nil, fmt.Errorf("duplicate Encapsulated entry %q", name)
		}
		seen[name] = true
		offset, err := strconv.ParseInt(offStr, 10, 64)
		if err != nil || offset < 0 {
			return nil, fmt.Errorf("invalid Encapsulated offset")
		}
		entries = append(entries, encapsulatedEntry{name: name, offset: offset})
	}
	if len(entries) == 0 || entries[0].offset != 0 {
		return nil, fmt.Errorf("Encapsulated must start at offset 0")
	}
	for i := 1; i < len(entries); i++ {
		if entries[i].offset <= entries[i-1].offset {
			return nil, fmt.Errorf("Encapsulated offsets must be strictly ascending")
		}
	}
	return entries, nil
}

func readHTTPHeadBlock(br *bufio.Reader, maxBytes int) (string, http.Header, int, error) {
	firstLine, err := readLineLimited(br, maxBytes)
	if err != nil {
		return "", nil, 0, err
	}
	total := len(firstLine) + 2
	if total > maxBytes {
		return "", nil, 0, fmt.Errorf("HTTP header block too large")
	}
	headers := make(http.Header)
	count := 0
	for {
		line, err := readLineLimited(br, maxBytes)
		if err != nil {
			return "", nil, 0, err
		}
		total += len(line) + 2
		if total > maxBytes {
			return "", nil, 0, fmt.Errorf("HTTP header block too large")
		}
		if line == "" {
			break
		}
		count++
		if count > maxICAPHeaderCount {
			return "", nil, 0, fmt.Errorf("too many HTTP headers")
		}
		name, value, err := parseHeaderLine(line)
		if err != nil {
			return "", nil, 0, err
		}
		headers.Add(name, value)
	}
	return firstLine, headers, total, nil
}

func readCRLF(br *bufio.Reader) error {
	var pair [2]byte
	if _, err := io.ReadFull(br, pair[:]); err != nil {
		return err
	}
	if pair[0] != '\r' || pair[1] != '\n' {
		return fmt.Errorf("missing CRLF after ICAP chunk")
	}
	return nil
}

func readIEBody(br *bufio.Reader, maxBody int64) ([]byte, http.Header, error) {
	if maxBody < 0 {
		return nil, nil, fmt.Errorf("negative body limit")
	}
	var out bytes.Buffer
	trailers := make(http.Header)
	trailerBytes := 0
	for {
		line, err := readLineLimited(br, 4096)
		if err != nil {
			return nil, nil, fmt.Errorf("read ICAP chunk size: %w", err)
		}
		sizePart := line
		extPart := ""
		if idx := strings.IndexByte(line, ';'); idx >= 0 {
			sizePart = line[:idx]
			extPart = line[idx+1:]
		}
		sizePart = strings.TrimSpace(sizePart)
		if sizePart == "" {
			return nil, nil, fmt.Errorf("empty ICAP chunk size")
		}
		if len(sizePart) > 16 {
			return nil, nil, fmt.Errorf("ICAP chunk size too large")
		}
		size, err := strconv.ParseUint(sizePart, 16, 63)
		if err != nil {
			return nil, nil, fmt.Errorf("invalid ICAP chunk size")
		}
		ieof := false
		for _, ext := range strings.Split(extPart, ";") {
			ext = strings.TrimSpace(ext)
			if ext == "" {
				continue
			}
			name := ext
			if eq := strings.IndexByte(ext, '='); eq >= 0 {
				name = ext[:eq]
			}
			switch strings.ToLower(strings.TrimSpace(name)) {
			case "ieof":
				ieof = true
			case "use-original-body":
				return nil, nil, fmt.Errorf("use-original-body is not supported without preview")
			}
		}
		if size == 0 {
			if ieof {
				line2, err := readLineLimited(br, 4096)
				if err != nil {
					if errors.Is(err, io.EOF) {
						return out.Bytes(), trailers, nil
					}
					return nil, nil, fmt.Errorf("read final CRLF after ieof: %w", err)
				}
				if line2 != "" {
					return nil, nil, fmt.Errorf("unexpected data after ieof")
				}
				return out.Bytes(), trailers, nil
			}
			for {
				tline, err := readLineLimited(br, maxICAPLineBytes)
				if err != nil {
					return nil, nil, fmt.Errorf("read ICAP chunk trailer: %w", err)
				}
				trailerBytes += len(tline) + 2
				if trailerBytes > maxICAPHeaderBytes {
					return nil, nil, fmt.Errorf("ICAP chunk trailers too large")
				}
				if tline == "" {
					return out.Bytes(), trailers, nil
				}
				name, value, err := parseHeaderLine(tline)
				if err != nil {
					return nil, nil, err
				}
				trailers.Add(name, value)
			}
		}
		if size > uint64(maxBody) || uint64(out.Len()) > uint64(maxBody)-size {
			return nil, nil, fmt.Errorf("ICAP body exceeds %d bytes", maxBody)
		}
		chunk := make([]byte, int(size))
		if _, err := io.ReadFull(br, chunk); err != nil {
			return nil, nil, fmt.Errorf("read ICAP chunk data: %w", err)
		}
		out.Write(chunk)
		if err := readCRLF(br); err != nil {
			return nil, nil, err
		}
	}
}

func parseICAPDecision(br *bufio.Reader, maxBody int64) (*ICAPDecision, error) {
	if maxBody <= 0 {
		maxBody = defaultMaxICAPBody
	}
	for interim := 0; interim < 2; interim++ {
		head, err := readICAPResponseHead(br)
		if err != nil {
			return nil, err
		}
		switch head.code {
		case 100:
			// We never send Preview, so 100 Continue is unexpected. Tolerate it
			// as an interim response and wait for a final response within the
			// client deadline; if none arrives the exchange fails closed.
			continue
		case 204:
			return &ICAPDecision{Kind: ICAPNoModification}, nil
		case 200:
			return parseICAP200(head, br, maxBody)
		default:
			return nil, fmt.Errorf("ICAP returned status %d", head.code)
		}
	}
	return nil, fmt.Errorf("too many interim ICAP responses")
}

func parseICAP200(head *icapResponseHead, br *bufio.Reader, maxBody int64) (*ICAPDecision, error) {
	encValues := head.header.Values("Encapsulated")
	if len(encValues) == 0 {
		return nil, fmt.Errorf("ICAP 200 response misses Encapsulated header")
	}
	if len(encValues) > 1 {
		return nil, fmt.Errorf("ICAP 200 response has multiple Encapsulated headers")
	}
	entries, err := parseEncapsulatedHeader(encValues[0])
	if err != nil {
		return nil, err
	}
	if len(entries) != 2 {
		return nil, fmt.Errorf("ICAP 200 response must contain one header and one body entry")
	}
	headerEntry, bodyEntry := entries[0], entries[1]
	if headerEntry.offset != 0 {
		return nil, fmt.Errorf("ICAP encapsulated header must start at offset 0")
	}
	switch headerEntry.name {
	case "req-hdr":
		if bodyEntry.name != "req-body" && bodyEntry.name != "null-body" {
			return nil, fmt.Errorf("req-hdr cannot be combined with %s", bodyEntry.name)
		}
	case "res-hdr":
		if bodyEntry.name != "res-body" && bodyEntry.name != "null-body" {
			return nil, fmt.Errorf("res-hdr cannot be combined with %s", bodyEntry.name)
		}
	default:
		return nil, fmt.Errorf("ICAP 200 response must start with req-hdr or res-hdr")
	}

	firstLine, headers, headerLen, err := readHTTPHeadBlock(br, maxICAPHeaderBytes)
	if err != nil {
		return nil, fmt.Errorf("read encapsulated HTTP headers: %w", err)
	}
	if int64(headerLen) != bodyEntry.offset {
		return nil, fmt.Errorf("Encapsulated body offset does not match HTTP header length")
	}
	var body []byte
	var trailers http.Header
	if bodyEntry.name == "req-body" || bodyEntry.name == "res-body" {
		body, trailers, err = readIEBody(br, maxBody)
		if err != nil {
			return nil, err
		}
	}

	if headerEntry.name == "req-hdr" {
		req, err := parseEncapsulatedHTTPRequest(firstLine, headers, body)
		if err != nil {
			return nil, err
		}
		for name, values := range trailers {
			for _, v := range values {
				req.Header.Add(name, v)
			}
		}
		return &ICAPDecision{Kind: ICAPModifiedRequest, Request: req}, nil
	}
	resp, err := parseEncapsulatedHTTPResponse(firstLine, headers, body)
	if err != nil {
		return nil, err
	}
	for name, values := range trailers {
		for _, v := range values {
			resp.Header.Add(name, v)
		}
	}
	return &ICAPDecision{Kind: ICAPModifiedResponse, Response: resp}, nil
}

func parseEncapsulatedHTTPRequest(firstLine string, headers http.Header, body []byte) (*HTTPRequestMessage, error) {
	parts := strings.SplitN(firstLine, " ", 3)
	if len(parts) != 3 {
		return nil, fmt.Errorf("malformed encapsulated HTTP request line")
	}
	method, target, version := parts[0], parts[1], parts[2]
	if !isValidHTTPToken(method) {
		return nil, fmt.Errorf("invalid encapsulated HTTP method")
	}
	if method == http.MethodConnect {
		return nil, fmt.Errorf("CONNECT is not supported in modified requests")
	}
	if version != "HTTP/1.1" && version != "HTTP/1.0" {
		return nil, fmt.Errorf("unsupported encapsulated HTTP version")
	}
	u, host, err := resolveICAPRequestURL(target, headers)
	if err != nil {
		return nil, err
	}
	return &HTTPRequestMessage{
		Method: method,
		URL:    u,
		Host:   host,
		Header: headers,
		Body:   body,
	}, nil
}

func parseEncapsulatedHTTPResponse(firstLine string, headers http.Header, body []byte) (*HTTPResponseMessage, error) {
	parts := strings.SplitN(firstLine, " ", 3)
	if len(parts) < 2 || (parts[0] != "HTTP/1.1" && parts[0] != "HTTP/1.0") {
		return nil, fmt.Errorf("malformed encapsulated HTTP response line")
	}
	status, err := strconv.Atoi(parts[1])
	if err != nil || status < 200 || status > 599 {
		return nil, fmt.Errorf("invalid encapsulated HTTP status")
	}
	reason := ""
	if len(parts) == 3 {
		reason = parts[2]
	}
	return &HTTPResponseMessage{
		StatusCode: status,
		Reason:     reason,
		Header:     headers,
		Body:       body,
	}, nil
}
