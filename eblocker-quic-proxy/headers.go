package main

import (
	"bytes"
	"context"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"sort"
	"strings"
)

// hopByHopHeaders are connection-specific headers that must never be
// forwarded across HTTP/3, ICAP-encapsulated HTTP, or the upstream client.
var hopByHopHeaders = map[string]bool{
	"connection":          true,
	"keep-alive":          true,
	"proxy-authenticate":  true,
	"proxy-authorization": true,
	"proxy-connection":    true,
	"te":                  true,
	"trailer":             true,
	"transfer-encoding":   true,
	"upgrade":             true,
}

func connectionTokens(h http.Header) map[string]bool {
	tokens := make(map[string]bool)
	for _, value := range h.Values("Connection") {
		for _, part := range strings.Split(value, ",") {
			token := strings.ToLower(strings.TrimSpace(part))
			if token != "" {
				tokens[token] = true
			}
		}
	}
	return tokens
}

// sanitizeHeader returns a deep-copied header map with HTTP/2+ pseudo headers,
// standard hop-by-hop headers, headers nominated in Connection, and extraDrop
// headers (matched case-insensitively) removed.
func sanitizeHeader(src http.Header, extraDrop ...string) http.Header {
	tokens := connectionTokens(src)
	extra := make(map[string]bool, len(extraDrop))
	for _, name := range extraDrop {
		extra[strings.ToLower(name)] = true
	}
	out := make(http.Header)
	for name, values := range src {
		lower := strings.ToLower(name)
		if strings.HasPrefix(name, ":") || hopByHopHeaders[lower] || tokens[lower] || extra[lower] {
			continue
		}
		canonical := http.CanonicalHeaderKey(name)
		if canonical == "" || !validHeaderName(canonical) {
			continue
		}
		if len(values) == 0 {
			out[canonical] = []string{}
			continue
		}
		out[canonical] = append(out[canonical], values...)
	}
	return out
}

func validHeaderName(name string) bool {
	return isValidHTTPToken(name)
}

func isValidHTTPToken(s string) bool {
	if s == "" {
		return false
	}
	for i := 0; i < len(s); i++ {
		c := s[i]
		switch {
		case c >= 'a' && c <= 'z', c >= 'A' && c <= 'Z', c >= '0' && c <= '9':
		case strings.ContainsRune("!#$%&'*+-.^_`|~", rune(c)):
		default:
			return false
		}
	}
	return true
}

// newUpstreamRequest creates a sanitized request for the fallback HTTP client
// (HTTP/2 or HTTP/1.1 over TLS). It never mutates the supplied headers.
func newUpstreamRequest(ctx context.Context, method string, u *url.URL, host string, header http.Header, body []byte) (*http.Request, error) {
	if !isValidHTTPToken(method) {
		return nil, fmt.Errorf("invalid HTTP method")
	}
	if u == nil || !strings.EqualFold(u.Scheme, "https") || u.Host == "" {
		return nil, fmt.Errorf("upstream URL must be an absolute https URL")
	}
	if host == "" {
		return nil, fmt.Errorf("missing upstream host")
	}
	var bodyReader io.Reader
	if len(body) > 0 {
		bodyReader = bytes.NewReader(body)
	}
	req, err := http.NewRequestWithContext(ctx, method, u.String(), bodyReader)
	if err != nil {
		return nil, fmt.Errorf("create upstream request: %w", err)
	}
	req.Host = host
	req.Header = sanitizeHeader(header, "host", "content-length", "x-client-ip")
	if _, ok := req.Header["User-Agent"]; !ok {
		// Key presence with an empty value suppresses Go's default User-Agent
		// without emitting a User-Agent header on the wire.
		req.Header["User-Agent"] = nil
	}
	return req, nil
}

func writeHeaderBlock(buf *bytes.Buffer, headers http.Header) {
	names := make([]string, 0, len(headers))
	for name := range headers {
		names = append(names, name)
	}
	sort.Strings(names)
	for _, name := range names {
		for _, value := range headers[name] {
			if strings.ContainsAny(name, "\r\n:") || strings.ContainsAny(value, "\r\n") {
				continue
			}
			buf.WriteString(name)
			buf.WriteString(": ")
			buf.WriteString(value)
			buf.WriteString("\r\n")
		}
	}
}

// resolveICAPRequestURL converts an encapsulated HTTP request target (absolute
// https URL or origin-form path) into a validated absolute https URL and host.
func resolveICAPRequestURL(target string, header http.Header) (*url.URL, string, error) {
	if target == "" || strings.TrimSpace(target) != target {
		return nil, "", fmt.Errorf("empty or malformed request target")
	}
	if strings.HasPrefix(target, "/") {
		hostHeader := header.Get("Host")
		if hostHeader == "" {
			return nil, "", fmt.Errorf("origin-form request target without Host header")
		}
		host, err := hostFromAuthority(hostHeader)
		if err != nil {
			return nil, "", fmt.Errorf("invalid Host header: %w", err)
		}
		u, err := url.Parse("https://" + host + target)
		if err != nil {
			return nil, "", fmt.Errorf("parse request target: %w", err)
		}
		return u, host, nil
	}
	u, err := url.Parse(target)
	if err != nil {
		return nil, "", fmt.Errorf("parse absolute request URL: %w", err)
	}
	if !strings.EqualFold(u.Scheme, "https") {
		return nil, "", fmt.Errorf("only https request URLs are supported")
	}
	if u.User != nil || u.Opaque != "" || u.Fragment != "" {
		return nil, "", fmt.Errorf("request URL must not contain userinfo, opaque data or fragment")
	}
	host, err := hostFromAuthority(u.Host)
	if err != nil {
		return nil, "", fmt.Errorf("invalid request URL host: %w", err)
	}
	u.Scheme = "https"
	u.Host = host
	if u.Path == "" && u.RawPath == "" {
		u.Path = "/"
	}
	return u, host, nil
}
