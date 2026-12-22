package main

import (
	"bufio"
	"bytes"
	"context"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"testing"
	"time"
)

func splitOnceCRLFCRLF(t *testing.T, raw []byte) ([]byte, []byte) {
	t.Helper()
	idx := bytes.Index(raw, []byte("\r\n\r\n"))
	if idx < 0 {
		t.Fatalf("missing header terminator in %q", raw)
	}
	return raw[:idx+4], raw[idx+4:]
}

func parseHeaderLinesForTest(t *testing.T, raw []byte) ([]string, http.Header) {
	t.Helper()
	text := strings.ReplaceAll(string(raw), "\r\n\r\n", "")
	lines := strings.Split(text, "\r\n")
	headers := make(http.Header)
	for _, line := range lines[1:] {
		if line == "" {
			continue
		}
		idx := strings.IndexByte(line, ':')
		if idx < 0 {
			t.Fatalf("malformed header line %q", line)
		}
		headers.Add(strings.TrimSpace(line[:idx]), strings.TrimSpace(line[idx+1:]))
	}
	return lines, headers
}

func TestEncodeICAPREQMODWithBodyAndHeaderSanitization(t *testing.T) {
	req := &HTTPRequestMessage{
		Method: "POST",
		URL:    mustParseURL(t, "https://www.example.test/api/items?x=1&y=2"),
		Host:   "www.example.test",
		Header: http.Header{
			"Connection":          {"keep-alive, X-Secret-Hop"},
			"X-Secret-Hop":        {"must-not-leak"},
			"Keep-Alive":          {"timeout=5"},
			"Proxy-Connection":    {"keep-alive"},
			"Proxy-Authorization": {"Basic c2VjcmV0"},
			"Te":                  {"trailers"},
			"Upgrade":             {"websocket"},
			"Transfer-Encoding":   {"chunked"},
			"User-Agent":          {"TestAgent/1.0"},
			"Cookie":              {"session=secret"},
			"Accept-Encoding":     {"gzip, br"},
			"X-Multi":             {"one", "two"},
			"Content-Length":      {"999"},
		},
		Body: []byte("hello world"),
	}
	raw, err := encodeICAPREQMOD(req, "::ffff:203.0.113.7", "127.0.0.1:1344")
	if err != nil {
		t.Fatalf("encodeICAPREQMOD: %v", err)
	}
	icapHead, rest := splitOnceCRLFCRLF(t, raw)
	lines, icapHeaders := parseHeaderLinesForTest(t, icapHead)
	if lines[0] != "REQMOD icap://127.0.0.1:1344/request ICAP/1.0" {
		t.Fatalf("ICAP request line = %q", lines[0])
	}
	if got := icapHeaders.Get("Host"); got != "127.0.0.1:1344" {
		t.Fatalf("ICAP Host = %q", got)
	}
	if got := icapHeaders.Get("Allow"); got != "204" {
		t.Fatalf("ICAP Allow = %q", got)
	}
	if got := icapHeaders.Get("X-Client-IP"); got != "203.0.113.7" {
		t.Fatalf("X-Client-IP = %q", got)
	}
	if got := icapHeaders.Get("Encapsulated"); got == "" {
		t.Fatal("missing Encapsulated header")
	}

	httpHead, bodyWire := splitOnceCRLFCRLF(t, rest)
	httpLines, httpHeaders := parseHeaderLinesForTest(t, httpHead)
	if httpLines[0] != "POST https://www.example.test/api/items?x=1&y=2 HTTP/1.1" {
		t.Fatalf("encapsulated request line = %q", httpLines[0])
	}
	if got := httpHeaders.Get("Host"); got != "www.example.test" {
		t.Fatalf("HTTP Host = %q", got)
	}
	if got := httpHeaders.Get("Content-Length"); got != "11" {
		t.Fatalf("HTTP Content-Length = %q", got)
	}
	if got := httpHeaders.Get("User-Agent"); got != "TestAgent/1.0" {
		t.Fatalf("User-Agent = %q", got)
	}
	if got := httpHeaders.Get("Cookie"); got != "session=secret" {
		t.Fatalf("Cookie = %q", got)
	}
	if got := httpHeaders.Get("Accept-Encoding"); got != "gzip, br" {
		t.Fatalf("Accept-Encoding = %q", got)
	}
	if got := httpHeaders.Values("X-Multi"); len(got) != 2 || got[0] != "one" || got[1] != "two" {
		t.Fatalf("X-Multi = %v", got)
	}
	for _, forbidden := range []string{"Connection", "X-Secret-Hop", "Keep-Alive", "Proxy-Connection", "Proxy-Authorization", "Te", "Upgrade", "Transfer-Encoding"} {
		if got := httpHeaders.Values(forbidden); len(got) != 0 {
			t.Errorf("hop-by-hop header %s leaked: %v", forbidden, got)
		}
	}
	encap := icapHeaders.Get("Encapsulated")
	wantEncap := fmt.Sprintf("req-hdr=0, req-body=%d", len(httpHead))
	if encap != wantEncap {
		t.Fatalf("Encapsulated = %q, want %q", encap, wantEncap)
	}
	body, trailers, err := readIEBody(bufio.NewReader(bytes.NewReader(bodyWire)), 1024)
	if err != nil {
		t.Fatalf("readIEBody: %v", err)
	}
	if string(body) != "hello world" {
		t.Fatalf("body = %q", body)
	}
	if len(trailers) != 0 {
		t.Fatalf("unexpected trailers: %v", trailers)
	}
}

func TestEncodeICAPREQMODWithoutBodyUsesNullBody(t *testing.T) {
	req := &HTTPRequestMessage{
		Method: "GET",
		URL:    mustParseURL(t, "https://www.example.test/"),
		Host:   "www.example.test",
		Header: http.Header{"Accept": {"text/html"}},
	}
	raw, err := encodeICAPREQMOD(req, "192.0.2.10", "127.0.0.1:1344")
	if err != nil {
		t.Fatalf("encodeICAPREQMOD: %v", err)
	}
	icapHead, rest := splitOnceCRLFCRLF(t, raw)
	_, icapHeaders := parseHeaderLinesForTest(t, icapHead)
	httpHead, bodyWire := splitOnceCRLFCRLF(t, rest)
	wantEncap := fmt.Sprintf("req-hdr=0, null-body=%d", len(httpHead))
	if got := icapHeaders.Get("Encapsulated"); got != wantEncap {
		t.Fatalf("Encapsulated = %q, want %q", got, wantEncap)
	}
	if len(bodyWire) != 0 {
		t.Fatalf("unexpected body bytes after null-body: %q", bodyWire)
	}
	if strings.Contains(string(httpHead), "Content-Length") {
		t.Fatalf("GET head unexpectedly has Content-Length: %q", httpHead)
	}
}

func TestEncodeICAPREQMODRejectsInvalidInput(t *testing.T) {
	if _, err := encodeICAPREQMOD(&HTTPRequestMessage{Method: "GET", URL: mustParseURL(t, "http://example.test/"), Host: "example.test"}, "192.0.2.1", "127.0.0.1:1344"); err == nil {
		t.Fatal("expected error for non-https URL")
	}
	if _, err := encodeICAPREQMOD(&HTTPRequestMessage{Method: "GET", URL: mustParseURL(t, "https://example.test/"), Host: "example.test"}, "", "127.0.0.1:1344"); err == nil {
		t.Fatal("expected error for missing client IP")
	}
	if _, err := encodeICAPREQMOD(&HTTPRequestMessage{Method: "GET", URL: mustParseURL(t, "https://example.test/"), Host: "example.test"}, "not-an-ip", "127.0.0.1:1344"); err == nil {
		t.Fatal("expected error for invalid client IP")
	}
}

func TestEncodeICAPRESPMODFramesRequestResponseAndBody(t *testing.T) {
	req := &HTTPRequestMessage{
		Method: "GET",
		URL:    mustParseURL(t, "https://www.example.test/page.html"),
		Host:   "www.example.test",
		Header: http.Header{"Accept": {"text/html"}},
	}
	resp := &HTTPResponseMessage{
		StatusCode: 200,
		Header: http.Header{
			"Content-Type":     {"text/html; charset=utf-8"},
			"Content-Encoding": {"gzip"},
			"Content-Length":   {"7"},
		},
		Body: []byte("rawhtml"),
	}
	raw, err := encodeICAPRESPMOD(req, resp, "192.0.2.44", "127.0.0.1:1344")
	if err != nil {
		t.Fatalf("encodeICAPRESPMOD: %v", err)
	}
	icapHead, rest := splitOnceCRLFCRLF(t, raw)
	lines, icapHeaders := parseHeaderLinesForTest(t, icapHead)
	if lines[0] != "RESPMOD icap://127.0.0.1:1344/response ICAP/1.0" {
		t.Fatalf("ICAP request line = %q", lines[0])
	}
	if icapHeaders.Get("Allow") != "204" || icapHeaders.Get("X-Client-IP") != "192.0.2.44" {
		t.Fatalf("ICAP headers = %v", icapHeaders)
	}
	reqHead, rest := splitOnceCRLFCRLF(t, rest)
	respHead, bodyWire := splitOnceCRLFCRLF(t, rest)
	wantEncap := fmt.Sprintf("req-hdr=0, res-hdr=%d, res-body=%d", len(reqHead), len(reqHead)+len(respHead))
	if got := icapHeaders.Get("Encapsulated"); got != wantEncap {
		t.Fatalf("Encapsulated = %q, want %q", got, wantEncap)
	}
	_, reqHeaders := parseHeaderLinesForTest(t, reqHead)
	if reqHeaders.Get("Host") != "www.example.test" {
		t.Fatalf("req-hdr Host = %q", reqHeaders.Get("Host"))
	}
	respLines, respHeaders := parseHeaderLinesForTest(t, respHead)
	if respLines[0] != "HTTP/1.1 200 OK" {
		t.Fatalf("res-hdr status line = %q", respLines[0])
	}
	if respHeaders.Get("Content-Encoding") != "gzip" || respHeaders.Get("Content-Length") != "7" {
		t.Fatalf("res-hdr headers = %v", respHeaders)
	}
	body, trailers, err := readIEBody(bufio.NewReader(bytes.NewReader(bodyWire)), 1024)
	if err != nil {
		t.Fatalf("readIEBody: %v", err)
	}
	if string(body) != "rawhtml" || len(trailers) != 0 {
		t.Fatalf("body = %q trailers=%v", body, trailers)
	}
}

func TestParseICAP204NoModification(t *testing.T) {
	raw := "ICAP/1.0 204 No Content\r\nISTag: test\r\nEncapsulated: null-body=0\r\n\r\n"
	decision, err := parseICAPDecision(bufio.NewReader(strings.NewReader(raw)), 1024)
	if err != nil {
		t.Fatalf("parseICAPDecision: %v", err)
	}
	if decision.Kind != ICAPNoModification {
		t.Fatalf("Kind = %v, want ICAPNoModification", decision.Kind)
	}
}

func TestParseICAP200ModifiedRequestWithBody(t *testing.T) {
	httpHead := "PUT https://www.example.test/new?q=1 HTTP/1.1\r\n" +
		"Host: www.example.test\r\n" +
		"Content-Type: text/plain\r\n" +
		"Content-Length: 5\r\n" +
		"X-Changed: yes\r\n" +
		"\r\n"
	raw := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: req-hdr=0, req-body=%d\r\n\r\n%s5\r\nabcde\r\n0\r\n\r\n", len(httpHead), httpHead)
	decision, err := parseICAPDecision(bufio.NewReader(strings.NewReader(raw)), 1024)
	if err != nil {
		t.Fatalf("parseICAPDecision: %v", err)
	}
	if decision.Kind != ICAPModifiedRequest || decision.Request == nil {
		t.Fatalf("unexpected decision: %+v", decision)
	}
	got := decision.Request
	if got.Method != "PUT" {
		t.Fatalf("method = %q", got.Method)
	}
	if got.URL.String() != "https://www.example.test/new?q=1" {
		t.Fatalf("URL = %q", got.URL)
	}
	if got.Host != "www.example.test" {
		t.Fatalf("Host = %q", got.Host)
	}
	if got.Header.Get("X-Changed") != "yes" || got.Header.Get("Content-Type") != "text/plain" {
		t.Fatalf("headers = %v", got.Header)
	}
	if string(got.Body) != "abcde" {
		t.Fatalf("body = %q", got.Body)
	}
}

func TestParseICAP200ModifiedRequestOriginFormNullBody(t *testing.T) {
	httpHead := "GET /origin?q=2 HTTP/1.1\r\nHost: www.example.test:443\r\nAccept: text/plain\r\n\r\n"
	raw := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: req-hdr=0, null-body=%d\r\n\r\n%s", len(httpHead), httpHead)
	decision, err := parseICAPDecision(bufio.NewReader(strings.NewReader(raw)), 1024)
	if err != nil {
		t.Fatalf("parseICAPDecision: %v", err)
	}
	if decision.Kind != ICAPModifiedRequest || decision.Request == nil {
		t.Fatalf("unexpected decision: %+v", decision)
	}
	if decision.Request.URL.String() != "https://www.example.test/origin?q=2" {
		t.Fatalf("URL = %q", decision.Request.URL)
	}
	if decision.Request.Host != "www.example.test" {
		t.Fatalf("Host = %q", decision.Request.Host)
	}
	if len(decision.Request.Body) != 0 {
		t.Fatalf("body = %q", decision.Request.Body)
	}
}

func TestParseICAP200ModifiedResponsePreservesHeadersAndBody(t *testing.T) {
	body := []byte{0x1f, 0x8b, 0x08, 0x00, 0x01}
	httpHead := "HTTP/1.1 200 OK\r\n" +
		"Content-Type: text/html\r\n" +
		"Content-Encoding: gzip\r\n" +
		"Content-Length: 5\r\n" +
		"Set-Cookie: a=1; Path=/\r\n" +
		"Set-Cookie: b=2; HttpOnly\r\n" +
		"\r\n"
	var chunks bytes.Buffer
	for i := 0; i < len(body); i += 2 {
		end := i + 2
		if end > len(body) {
			end = len(body)
		}
		fmt.Fprintf(&chunks, "%x\r\n", end-i)
		chunks.Write(body[i:end])
		chunks.WriteString("\r\n")
	}
	chunks.WriteString("0\r\n\r\n")
	raw := fmt.Sprintf("ICAP/1.0 200 OK\r\nService-ID: eblocker\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s%s", len(httpHead), httpHead, chunks.Bytes())
	decision, err := parseICAPDecision(bufio.NewReader(bytes.NewReader([]byte(raw))), 1024)
	if err != nil {
		t.Fatalf("parseICAPDecision: %v", err)
	}
	if decision.Kind != ICAPModifiedResponse || decision.Response == nil {
		t.Fatalf("unexpected decision: %+v", decision)
	}
	resp := decision.Response
	if resp.StatusCode != 200 {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	if resp.Header.Get("Content-Encoding") != "gzip" {
		t.Fatalf("Content-Encoding = %q", resp.Header.Get("Content-Encoding"))
	}
	if resp.Header.Get("Content-Length") != "5" {
		t.Fatalf("Content-Length = %q", resp.Header.Get("Content-Length"))
	}
	if cookies := resp.Header.Values("Set-Cookie"); len(cookies) != 2 || cookies[0] != "a=1; Path=/" || cookies[1] != "b=2; HttpOnly" {
		t.Fatalf("Set-Cookie = %v", cookies)
	}
	if !bytes.Equal(resp.Body, body) {
		t.Fatalf("body = %x, want %x", resp.Body, body)
	}
}

func TestParseICAP200ResponseNullBodyAndIEOFAndTrailers(t *testing.T) {
	blockHead := "HTTP/1.1 307 Temporary Redirect\r\nLocation: about:blank\r\nCache-Control: no-store\r\nContent-Length: 0\r\n\r\n"
	raw := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, null-body=%d\r\n\r\n%s", len(blockHead), blockHead)
	decision, err := parseICAPDecision(bufio.NewReader(strings.NewReader(raw)), 1024)
	if err != nil {
		t.Fatalf("null-body parse: %v", err)
	}
	if decision.Kind != ICAPModifiedResponse || decision.Response == nil {
		t.Fatalf("unexpected null-body decision: %+v", decision)
	}
	if decision.Response.StatusCode != 307 || decision.Response.Header.Get("Location") != "about:blank" || len(decision.Response.Body) != 0 {
		t.Fatalf("unexpected block response: %+v", decision.Response)
	}

	iofHead := "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n\r\n"
	iofRaw := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s5\r\nhello\r\n0; ieof\r\n\r\n", len(iofHead), iofHead)
	decision, err = parseICAPDecision(bufio.NewReader(strings.NewReader(iofRaw)), 1024)
	if err != nil {
		t.Fatalf("ieof parse: %v", err)
	}
	if string(decision.Response.Body) != "hello" {
		t.Fatalf("ieof body = %q", decision.Response.Body)
	}

	iofNoSpace := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s2\r\nok\r\n0;ieof\r\n\r\n", len(iofHead), iofHead)
	decision, err = parseICAPDecision(bufio.NewReader(strings.NewReader(iofNoSpace)), 1024)
	if err != nil {
		t.Fatalf("ieof no space parse: %v", err)
	}
	if string(decision.Response.Body) != "ok" {
		t.Fatalf("ieof no-space body = %q", decision.Response.Body)
	}

	trailerRaw := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s3\r\nabc\r\n0\r\nX-Trailer: yes\r\n\r\n", len(iofHead), iofHead)
	decision, err = parseICAPDecision(bufio.NewReader(strings.NewReader(trailerRaw)), 1024)
	if err != nil {
		t.Fatalf("trailer parse: %v", err)
	}
	if string(decision.Response.Body) != "abc" || decision.Response.Header.Get("X-Trailer") != "yes" {
		t.Fatalf("unexpected trailer result: body=%q headers=%v", decision.Response.Body, decision.Response.Header)
	}
}

func TestParseICAP100ContinueThen200(t *testing.T) {
	httpHead := "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n"
	raw := "ICAP/1.0 100 Continue\r\n\r\n" +
		fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s2\r\nok\r\n0\r\n\r\n", len(httpHead), httpHead)
	decision, err := parseICAPDecision(bufio.NewReader(strings.NewReader(raw)), 1024)
	if err != nil {
		t.Fatalf("parseICAPDecision: %v", err)
	}
	if decision.Kind != ICAPModifiedResponse || string(decision.Response.Body) != "ok" {
		t.Fatalf("unexpected decision: %+v", decision)
	}
}

func TestParseICAPErrorsFailClosed(t *testing.T) {
	httpHead := "HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\n"
	tooLargeRaw := fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s3\r\nabc\r\n0\r\n\r\n", len(httpHead), httpHead)
	cases := []struct {
		name string
		raw  string
		max  int64
	}{
		{name: "empty", raw: ""},
		{name: "not icap", raw: "HTTP/1.1 200 OK\r\n\r\n"},
		{name: "100 without final response", raw: "ICAP/1.0 100 Continue\r\n\r\n"},
		{name: "too many 100 responses", raw: "ICAP/1.0 100 Continue\r\n\r\nICAP/1.0 100 Continue\r\n\r\nICAP/1.0 204 No Content\r\n\r\n"},
		{name: "500 error", raw: "ICAP/1.0 500 Server Error\r\nEncapsulated: null-body=0\r\n\r\n"},
		{name: "400 error", raw: "ICAP/1.0 400 Bad Request\r\n\r\n"},
		{name: "206 unsupported", raw: "ICAP/1.0 206 Partial Content\r\nEncapsulated: null-body=0\r\n\r\n"},
		{name: "200 missing encapsulated", raw: "ICAP/1.0 200 OK\r\nService-ID: x\r\n\r\n"},
		{name: "malformed encapsulated", raw: "ICAP/1.0 200 OK\r\nEncapsulated: bogus\r\n\r\n"},
		{name: "unknown encapsulated entry", raw: "ICAP/1.0 200 OK\r\nEncapsulated: opt-body=0\r\n\r\n"},
		{name: "offset mismatch header", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=1, null-body=%d\r\n\r\n%s", len(httpHead)+1, httpHead)},
		{name: "offset mismatch body", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s1\r\na\r\n0\r\n\r\n", len(httpHead)+1, httpHead)},
		{name: "ambiguous req and res", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: req-hdr=0, res-hdr=%d\r\n\r\n%sHTTP/1.1 200 OK\r\n\r\n", len(httpHead), httpHead)},
		{name: "missing body marker", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0\r\n\r\n%s", httpHead)},
		{name: "truncated body", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s5\r\nab", len(httpHead), httpHead)},
		{name: "bad chunk size", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%sZZ\r\nabc\r\n0\r\n\r\n", len(httpHead), httpHead)},
		{name: "oversized body", raw: tooLargeRaw, max: 2},
		{name: "use-original-body unsupported", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=%d\r\n\r\n%s1\r\na\r\n0; use-original-body=1\r\n\r\n", len(httpHead), httpHead)},
		{name: "bad http response head", raw: fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, null-body=%d\r\n\r\nNOT HTTP\r\n\r\n", len("NOT HTTP\r\n\r\n"))},
		{name: "modified request http scheme", raw: func() string {
			head := "GET http://www.example.test/ HTTP/1.1\r\nHost: www.example.test\r\n\r\n"
			return fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: req-hdr=0, null-body=%d\r\n\r\n%s", len(head), head)
		}()},
		{name: "modified request connect", raw: func() string {
			head := "CONNECT www.example.test:443 HTTP/1.1\r\nHost: www.example.test\r\n\r\n"
			return fmt.Sprintf("ICAP/1.0 200 OK\r\nEncapsulated: req-hdr=0, null-body=%d\r\n\r\n%s", len(head), head)
		}()},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			max := tc.max
			if max == 0 {
				max = 1024
			}
			if decision, err := parseICAPDecision(bufio.NewReader(strings.NewReader(tc.raw)), max); err == nil {
				t.Fatalf("expected error, got decision %+v", decision)
			}
		})
	}
}

func TestICAPClientREQMODAgainstFakeServer(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	done := make(chan error, 1)
	go func() {
		conn, err := ln.Accept()
		if err != nil {
			done <- err
			return
		}
		defer conn.Close()
		br := bufio.NewReader(conn)
		head, err := br.ReadString('\n')
		if err != nil {
			done <- err
			return
		}
		if !strings.HasPrefix(head, "REQMOD icap://") {
			done <- fmt.Errorf("unexpected request line %q", head)
			return
		}
		var total int
		for {
			line, err := br.ReadString('\n')
			if err != nil {
				done <- err
				return
			}
			total += len(line)
			if line == "\r\n" {
				break
			}
		}
		// Consume the encapsulated HTTP request head and null-body (GET).
		for {
			line, err := br.ReadString('\n')
			if err != nil {
				done <- err
				return
			}
			if line == "\r\n" {
				break
			}
		}
		_, err = io.WriteString(conn, "ICAP/1.0 204 No Content\r\nService-ID: test\r\nEncapsulated: null-body=0\r\n\r\n")
		done <- err
	}()
	client := NewICAPClient(ln.Addr().String(), time.Second, 1024)
	req := &HTTPRequestMessage{
		Method: "GET",
		URL:    mustParseURL(t, "https://www.example.test/hello"),
		Host:   "www.example.test",
		Header: http.Header{"X-Test": {"1"}},
	}
	decision, err := client.REQMOD(context.Background(), req, "192.0.2.50")
	if err != nil {
		t.Fatalf("REQMOD: %v", err)
	}
	if decision.Kind != ICAPNoModification {
		t.Fatalf("Kind = %v", decision.Kind)
	}
	if err := <-done; err != nil {
		t.Fatalf("fake server: %v", err)
	}
}

func TestICAPClientTimeoutAndConnectionFailure(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	addr := ln.Addr().String()
	release := make(chan struct{})
	go func() {
		conn, err := ln.Accept()
		if err != nil {
			return
		}
		defer conn.Close()
		<-release
	}()
	client := NewICAPClient(addr, 150*time.Millisecond, 1024)
	req := &HTTPRequestMessage{Method: "GET", URL: mustParseURL(t, "https://www.example.test/"), Host: "www.example.test"}
	start := time.Now()
	_, err = client.REQMOD(context.Background(), req, "192.0.2.1")
	elapsed := time.Since(start)
	if err == nil {
		t.Fatal("expected timeout error")
	}
	if elapsed > 2*time.Second {
		t.Fatalf("timeout took too long: %v", elapsed)
	}
	close(release)
	ln.Close()

	client = NewICAPClient(addr, 200*time.Millisecond, 1024)
	if _, err := client.REQMOD(context.Background(), req, "192.0.2.1"); err == nil {
		t.Fatal("expected connection failure error")
	}
}

func TestNormalizeIPLiteralAndClientIP(t *testing.T) {
	for in, want := range map[string]string{
		"192.0.2.1":        "192.0.2.1",
		"::ffff:192.0.2.1": "192.0.2.1",
		"2001:db8::1":      "2001:db8::1",
	} {
		got, err := normalizeIPLiteral(in)
		if err != nil {
			t.Errorf("normalizeIPLiteral(%q): %v", in, err)
			continue
		}
		if got != want {
			t.Errorf("normalizeIPLiteral(%q) = %q, want %q", in, got, want)
		}
	}
	if _, err := normalizeIPLiteral("example.test"); err == nil {
		t.Fatal("expected error for hostname")
	}
}

func mustParseURL(t *testing.T, raw string) *url.URL {
	t.Helper()
	u, err := url.Parse(raw)
	if err != nil {
		t.Fatalf("url.Parse(%q): %v", raw, err)
	}
	return u
}
