package main

import (
	"net/http"
	"net/url"
	"testing"
	"time"
)

func TestClassifyPreparedResponseDecision(t *testing.T) {
	svgBlock := []byte(`<svg id="x" xmlns="http://www.w3.org/2000/svg" width="1px" height="1px" onload="redirect();" visibility="hidden"><script>function redirect() { document.location = 'http://eblocker/redirect/prepare?url=https%3A%2F%2Fexample.test%2F'; }</script></svg>`)
	cases := []struct {
		name     string
		prepared *preparedHTTPResponse
		want     string
	}{
		{
			name: "allowed origin 200 forwarded by tls-forwarder",
			prepared: &preparedHTTPResponse{
				status:      http.StatusOK,
				headers:     http.Header{"Content-Type": {"text/plain"}, "Content-Length": {"9"}},
				body:        []byte("ORIGIN OK"),
				bodyAllowed: true,
			},
			want: "allowed",
		},
		{
			name: "allowed origin 200 html",
			prepared: &preparedHTTPResponse{
				status:      http.StatusOK,
				headers:     http.Header{"Content-Type": {"text/html; charset=utf-8"}},
				body:        []byte("<html>ok</html>"),
				bodyAllowed: true,
			},
			want: "allowed",
		},
		{
			name: "allowed origin 303 redirect with content type",
			prepared: &preparedHTTPResponse{
				status:      http.StatusSeeOther,
				headers:     http.Header{"Location": {"https://example.test/next"}, "Content-Type": {"text/html"}},
				bodyAllowed: false,
			},
			want: "allowed",
		},
		{
			name: "allowed origin 204 without eblocker header",
			prepared: &preparedHTTPResponse{
				status:      http.StatusNoContent,
				headers:     http.Header{"Content-Length": {"0"}},
				bodyAllowed: false,
			},
			want: "allowed",
		},
		{
			name: "blocked subresource 307 about:blank",
			prepared: &preparedHTTPResponse{
				status:      http.StatusTemporaryRedirect,
				headers:     http.Header{"Location": {"about:blank"}, "Cache-Control": {"no-store"}, "Content-Length": {"0"}},
				bodyAllowed: false,
			},
			want: "blocked",
		},
		{
			name: "blocked redirect 303 without content type",
			prepared: &preparedHTTPResponse{
				status:      http.StatusSeeOther,
				headers:     http.Header{"Location": {"http://eblocker/dashboard/#!/redirect/x/example.test"}},
				bodyAllowed: false,
			},
			want: "blocked",
		},
		{
			name: "blocked no-content 204 with ACAO",
			prepared: &preparedHTTPResponse{
				status: http.StatusNoContent,
				headers: http.Header{
					"Content-Length":              {"0"},
					"Access-Control-Allow-Origin": {"*"},
				},
				bodyAllowed: false,
			},
			want: "blocked",
		},
		{
			name: "allowed origin 307 redirect",
			prepared: &preparedHTTPResponse{
				status:      http.StatusTemporaryRedirect,
				headers:     http.Header{"Location": {"https://example.test/moved"}},
				bodyAllowed: false,
			},
			want: "allowed",
		},
		{
			name: "blocked iframe empty html",
			prepared: &preparedHTTPResponse{
				status:      http.StatusOK,
				headers:     http.Header{"Content-Type": {"text/html; charset=utf-8"}, "Content-Length": {"0"}},
				bodyAllowed: true,
			},
			want: "blocked",
		},
		{
			name: "blocked stylesheet empty css",
			prepared: &preparedHTTPResponse{
				status:      http.StatusOK,
				headers:     http.Header{"Content-Type": {"text/css"}, "Content-Length": {"0"}},
				bodyAllowed: true,
			},
			want: "blocked",
		},
		{
			name: "blocked one-pixel svg block content",
			prepared: &preparedHTTPResponse{
				status:      http.StatusOK,
				headers:     http.Header{"Content-Type": {"image/svg+xml"}},
				body:        svgBlock,
				bodyAllowed: true,
			},
			want: "blocked",
		},
		{
			name: "allowed origin svg without eblocker block markers",
			prepared: &preparedHTTPResponse{
				status:      http.StatusOK,
				headers:     http.Header{"Content-Type": {"image/svg+xml"}},
				body:        []byte(`<svg xmlns="http://www.w3.org/2000/svg"><rect width="1" height="1"/></svg>`),
				bodyAllowed: true,
			},
			want: "allowed",
		},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := classifyPreparedResponseDecision(tc.prepared); got != tc.want {
				t.Fatalf("classifyPreparedResponseDecision() = %q, want %q", got, tc.want)
			}
		})
	}
}

func TestPrepareHTTPResponseMapsHeadersAndBody(t *testing.T) {
	msg := &HTTPResponseMessage{
		StatusCode: http.StatusOK,
		Header: http.Header{
			"Connection":        {"keep-alive, X-Hop"},
			"X-Hop":             {"drop"},
			"Keep-Alive":        {"timeout=5"},
			"Transfer-Encoding": {"chunked"},
			"Content-Encoding":  {"gzip"},
			"Content-Length":    {"4"},
			"Content-Type":      {"text/plain"},
			"Set-Cookie":        {"a=1", "b=2"},
		},
		Body: []byte("body"),
	}
	prepared, err := prepareHTTPResponse(http.MethodGet, msg)
	if err != nil {
		t.Fatalf("prepareHTTPResponse: %v", err)
	}
	if prepared.status != http.StatusOK || !prepared.bodyAllowed || string(prepared.body) != "body" {
		t.Fatalf("unexpected prepared response: %+v", prepared)
	}
	if prepared.headers.Get("Content-Encoding") != "gzip" || prepared.headers.Get("Content-Length") != "4" {
		t.Fatalf("semantic headers lost: %v", prepared.headers)
	}
	if cookies := prepared.headers.Values("Set-Cookie"); len(cookies) != 2 || cookies[0] != "a=1" || cookies[1] != "b=2" {
		t.Fatalf("Set-Cookie = %v", cookies)
	}
	for _, dropped := range []string{"Connection", "X-Hop", "Keep-Alive", "Transfer-Encoding"} {
		if prepared.headers.Get(dropped) != "" {
			t.Errorf("hop-by-hop header %q leaked: %v", dropped, prepared.headers)
		}
	}
}

func TestPrepareHTTPResponseValidation(t *testing.T) {
	cases := []struct {
		name   string
		method string
		msg    *HTTPResponseMessage
	}{
		{
			name:   "nil response",
			method: http.MethodGet,
			msg:    nil,
		},
		{
			name:   "status too low",
			method: http.MethodGet,
			msg:    &HTTPResponseMessage{StatusCode: 199},
		},
		{
			name:   "status too high",
			method: http.MethodGet,
			msg:    &HTTPResponseMessage{StatusCode: 600},
		},
		{
			name:   "content-length mismatch",
			method: http.MethodGet,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header:     http.Header{"Content-Length": {"5"}},
				Body:       []byte("abc"),
			},
		},
		{
			name:   "conflicting content-length",
			method: http.MethodGet,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header:     http.Header{"Content-Length": {"3", "4"}},
				Body:       []byte("abc"),
			},
		},
		{
			name:   "invalid content-length",
			method: http.MethodGet,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header:     http.Header{"Content-Length": {"-1"}},
				Body:       []byte("abc"),
			},
		},
		{
			name:   "invalid header value",
			method: http.MethodGet,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header:     http.Header{"X-Bad": {"line1\nline2"}},
				Body:       []byte("abc"),
			},
		},
		{
			name:   "204 with body",
			method: http.MethodGet,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusNoContent,
				Body:       []byte("x"),
			},
		},
		{
			name:   "304 with body",
			method: http.MethodGet,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusNotModified,
				Body:       []byte("x"),
			},
		},
		{
			name:   "head with body",
			method: http.MethodHead,
			msg: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Body:       []byte("x"),
			},
		},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if prepared, err := prepareHTTPResponse(tc.method, tc.msg); err == nil {
				t.Fatalf("expected error, got prepared %+v", prepared)
			}
		})
	}
}

func TestPrepareHTTPResponseAllowsHEADAnd204WithPreservedContentLength(t *testing.T) {
	head, err := prepareHTTPResponse(http.MethodHead, &HTTPResponseMessage{
		StatusCode: http.StatusOK,
		Header:     http.Header{"Content-Length": {"12345"}, "Content-Type": {"video/mp4"}},
	})
	if err != nil {
		t.Fatalf("HEAD prepare: %v", err)
	}
	if head.bodyAllowed || head.headers.Get("Content-Length") != "12345" {
		t.Fatalf("HEAD prepared: %+v", head)
	}
	noContent, err := prepareHTTPResponse(http.MethodGet, &HTTPResponseMessage{
		StatusCode: http.StatusNoContent,
		Header:     http.Header{"Content-Length": {"0"}},
	})
	if err != nil {
		t.Fatalf("204 prepare: %v", err)
	}
	if noContent.bodyAllowed {
		t.Fatalf("204 should not allow a body: %+v", noContent)
	}
}

func TestResolveICAPRequestURL(t *testing.T) {
	valid := []struct {
		target   string
		host     string
		wantURL  string
		wantHost string
	}{
		{
			target:   "https://WWW.Example.TEST:443/path?q=1",
			wantURL:  "https://www.example.test/path?q=1",
			wantHost: "www.example.test",
		},
		{
			target:   "https://www.example.test",
			wantURL:  "https://www.example.test/",
			wantHost: "www.example.test",
		},
		{
			target:   "/origin?q=2",
			host:     "www.example.test:443",
			wantURL:  "https://www.example.test/origin?q=2",
			wantHost: "www.example.test",
		},
	}
	for _, tc := range valid {
		headers := make(http.Header)
		if tc.host != "" {
			headers.Set("Host", tc.host)
		}
		u, host, err := resolveICAPRequestURL(tc.target, headers)
		if err != nil {
			t.Errorf("resolveICAPRequestURL(%q): %v", tc.target, err)
			continue
		}
		if u.String() != tc.wantURL || host != tc.wantHost {
			t.Errorf("resolveICAPRequestURL(%q) = %q host=%q, want %q host=%q", tc.target, u, host, tc.wantURL, tc.wantHost)
		}
	}
	invalid := []struct {
		target string
		host   string
	}{
		{target: "http://www.example.test/"},
		{target: "https://user:pass@www.example.test/"},
		{target: "https://127.0.0.1/"},
		{target: "https://www.example.test:8443/"},
		{target: "www.example.test/path"},
		{target: "/path"},
		{target: "/path", host: "bad_host.example"},
		{target: ""},
	}
	for _, tc := range invalid {
		headers := make(http.Header)
		if tc.host != "" {
			headers.Set("Host", tc.host)
		}
		if u, host, err := resolveICAPRequestURL(tc.target, headers); err == nil {
			t.Errorf("resolveICAPRequestURL(%q, host=%q) = %q %q, expected error", tc.target, tc.host, u, host)
		}
	}
}

func TestApplyREQMODDecisionNormalRequestHostGuard(t *testing.T) {
	p := &Proxy{cfg: DefaultConfig()}
	original := &HTTPRequestMessage{
		Method: http.MethodGet,
		URL:    &url.URL{Scheme: "https", Host: "www.example.test", Path: "/original"},
		Host:   "www.example.test",
		Header: http.Header{},
	}
	modified := &HTTPRequestMessage{
		Method: http.MethodPost,
		URL:    &url.URL{Scheme: "https", Host: "www.example.test", Path: "/modified"},
		Host:   "www.example.test",
		Header: http.Header{"X-Policy": {"rewritten"}, "Content-Length": {"999"}, "Host": {"www.example.test"}},
		Body:   []byte("body"),
	}
	final, prepared, err := p.applyREQMODDecision(original, &ICAPDecision{Kind: ICAPModifiedRequest, Request: modified}, "www.example.test", "www.example.test", false)
	if err != nil || prepared != nil || final == nil {
		t.Fatalf("valid modified request rejected: final=%v prepared=%v err=%v", final, prepared, err)
	}
	if final.URL.Path != "/modified" || final.Header.Get("X-Policy") != "rewritten" || final.Header.Get("Host") != "" || final.Header.Get("Content-Length") != "" {
		t.Fatalf("modified request not normalized: %+v headers=%v", final.URL, final.Header)
	}
	evil := *modified
	evil.URL = &url.URL{Scheme: "https", Host: "evil.example.test", Path: "/x"}
	evil.Host = "evil.example.test"
	if _, _, err := p.applyREQMODDecision(original, &ICAPDecision{Kind: ICAPModifiedRequest, Request: &evil}, "www.example.test", "www.example.test", false); err == nil {
		t.Fatal("modified request switching host was not rejected")
	}
	if _, _, err := p.applyREQMODDecision(original, &ICAPDecision{Kind: ICAPModifiedRequest, Request: modified}, "www.example.test", "www.example.test", true); err == nil {
		t.Fatal("tunnel decision accepted a non-CONNECT modified request")
	}
}

func TestRESPMODResponseCandidateClassification(t *testing.T) {
	const maxBody int64 = 1024
	mustURL := func(raw string) *url.URL {
		u, err := url.Parse(raw)
		if err != nil {
			t.Fatalf("url.Parse(%q): %v", raw, err)
		}
		return u
	}
	cases := []struct {
		name          string
		method        string
		status        int
		contentLength int64
		url           string
		header        http.Header
		want          bool
	}{
		{name: "html", method: "GET", status: 200, contentLength: 10, url: "https://example.test/page", header: http.Header{"Content-Type": {"text/html; charset=utf-8"}}, want: true},
		{name: "xhtml legacy", method: "GET", status: 200, contentLength: 10, url: "https://example.test/page", header: http.Header{"Content-Type": {"text/xhtml"}}, want: true},
		{name: "xhtml+xml", method: "GET", status: 200, contentLength: 10, url: "https://example.test/page", header: http.Header{"Content-Type": {"application/xhtml+xml"}}, want: true},
		{name: "missing content type", method: "GET", status: 200, contentLength: 68, url: "https://secure.eicar.org/eicar.com", header: http.Header{}, want: true},
		{name: "empty content type", method: "GET", status: 200, contentLength: 68, url: "https://example.test/download", header: http.Header{"Content-Type": {""}}, want: true},
		{name: "text plain", method: "GET", status: 200, contentLength: 68, url: "https://example.test/eicar.txt", header: http.Header{"Content-Type": {"text/plain; charset=utf-8"}}, want: true},
		{name: "octet stream", method: "GET", status: 200, contentLength: 68, url: "https://example.test/eicar.bin", header: http.Header{"Content-Type": {"application/octet-stream"}}, want: true},
		{name: "zip", method: "GET", status: 200, contentLength: 68, url: "https://example.test/a", header: http.Header{"Content-Type": {"application/zip"}}, want: true},
		{name: "pdf", method: "GET", status: 200, contentLength: 68, url: "https://example.test/a", header: http.Header{"Content-Type": {"application/pdf"}}, want: true},
		{name: "docx", method: "GET", status: 200, contentLength: 68, url: "https://example.test/a", header: http.Header{"Content-Type": {"application/vnd.openxmlformats-officedocument.wordprocessingml.document"}}, want: true},
		{name: "dangerous content type", method: "GET", status: 200, contentLength: 68, url: "https://example.test/a", header: http.Header{"Content-Type": {"application/x-msdownload"}}, want: true},
		{name: "download content type alias", method: "GET", status: 200, contentLength: 68, url: "https://example.test/a", header: http.Header{"Content-Type": {"application/x-download"}}, want: true},
		{name: "binary octet stream alias", method: "GET", status: 200, contentLength: 68, url: "https://example.test/a", header: http.Header{"Content-Type": {"binary/octet-stream"}}, want: true},
		{name: "attachment unlisted content type", method: "GET", status: 200, contentLength: 68, url: "https://example.test/download?id=1", header: http.Header{"Content-Type": {"application/x-unknown"}, "Content-Disposition": {"attachment; filename=\"eicar\""}}, want: true},
		{name: "attachment uppercase", method: "GET", status: 200, contentLength: 68, url: "https://example.test/download", header: http.Header{"Content-Type": {"application/x-unknown"}, "Content-Disposition": {" Attachment ; filename=\"eicar\""}}, want: true},
		{name: "inline filename with attachment word", method: "GET", status: 200, contentLength: 68, url: "https://example.test/download", header: http.Header{"Content-Type": {"application/x-unknown"}, "Content-Disposition": {"inline; filename=\"my-attachment.pdf\""}}, want: false},
		{name: "extension com unlisted type", method: "GET", status: 200, contentLength: 68, url: "https://example.test/files/eicar.com", header: http.Header{"Content-Type": {"application/x-unknown"}}, want: true},
		{name: "extension exe uppercase", method: "GET", status: 200, contentLength: 68, url: "https://example.test/files/EICAR.EXE", header: http.Header{"Content-Type": {"application/x-unknown"}}, want: true},
		{name: "extension zip", method: "GET", status: 200, contentLength: 68, url: "https://example.test/files/a.zip", header: http.Header{"Content-Type": {"application/x-unknown"}}, want: true},
		{name: "extension docx", method: "GET", status: 200, contentLength: 68, url: "https://example.test/files/a.docx", header: http.Header{"Content-Type": {"application/x-unknown"}}, want: true},
		{name: "extension with trailing dot", method: "GET", status: 200, contentLength: 68, url: "https://example.test/files/eicar.exe.", header: http.Header{"Content-Type": {"application/x-unknown"}}, want: true},
		{name: "unknown type without download signal", method: "GET", status: 200, contentLength: 68, url: "https://example.test/api/data", header: http.Header{"Content-Type": {"application/x-unknown"}}, want: false},
		{name: "json", method: "GET", status: 200, contentLength: 68, url: "https://example.test/api/data", header: http.Header{"Content-Type": {"application/json"}}, want: false},
		{name: "javascript asset", method: "GET", status: 200, contentLength: 68, url: "https://example.test/app.js", header: http.Header{"Content-Type": {"application/javascript"}}, want: false},
		{name: "css asset", method: "GET", status: 200, contentLength: 68, url: "https://example.test/site.css", header: http.Header{"Content-Type": {"text/css"}}, want: false},
		{name: "image", method: "GET", status: 200, contentLength: 68, url: "https://example.test/pic.png", header: http.Header{"Content-Type": {"image/png"}}, want: false},
		{name: "video", method: "GET", status: 200, contentLength: 68, url: "https://example.test/video.mp4", header: http.Header{"Content-Type": {"video/mp4"}}, want: false},
		{name: "post text plain", method: "POST", status: 200, contentLength: 10, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: true},
		{name: "put text plain", method: "PUT", status: 200, contentLength: 10, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: false},
		{name: "head text plain", method: "HEAD", status: 200, contentLength: 10, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: false},
		{name: "status partial content", method: "GET", status: 206, contentLength: 10, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: false},
		{name: "status not found", method: "GET", status: 404, contentLength: 10, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: false},
		{name: "known length at limit", method: "GET", status: 200, contentLength: maxBody, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: true},
		{name: "known length above limit", method: "GET", status: 200, contentLength: maxBody + 1, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: false},
		{name: "unknown length", method: "GET", status: 200, contentLength: -1, url: "https://example.test/download", header: http.Header{"Content-Type": {"text/plain"}}, want: true},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got := isRESPMODResponseCandidate(tc.method, tc.status, tc.contentLength, mustURL(tc.url), tc.header, maxBody)
			if got != tc.want {
				t.Fatalf("isRESPMODResponseCandidate() = %v, want %v", got, tc.want)
			}
		})
	}
}

func TestDefaultConfigMatchesDocumentedContract(t *testing.T) {
	cfg := DefaultConfig()
	if cfg.ListenAddr != ":3140" {
		t.Fatalf("ListenAddr = %q", cfg.ListenAddr)
	}
	if cfg.ICAPAddr != "127.0.0.1:1344" {
		t.Fatalf("ICAPAddr = %q", cfg.ICAPAddr)
	}
	if cfg.CACertPath != "/opt/eblocker-icap/keys/ssl/eblocker.cert" || cfg.CAKeyPath != "/opt/eblocker-icap/keys/ssl/eblocker.key" {
		t.Fatalf("CA defaults = %q %q", cfg.CACertPath, cfg.CAKeyPath)
	}
	if cfg.UpstreamInsecure || !cfg.EnableRESPMOD || cfg.MaxICAPBody != 16<<20 {
		t.Fatalf("unexpected defaults: %+v", cfg)
	}
	if cfg.TunnelIdleTimeout != 2*time.Minute || cfg.MaxTunnelStreams != 64 || cfg.MaxTunnelDatagramSize != 1200 {
		t.Fatalf("unexpected tunnel defaults: %+v", cfg)
	}
}
