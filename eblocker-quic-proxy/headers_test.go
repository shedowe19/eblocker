package main

import (
	"context"
	"io"
	"net/http"
	"testing"
)

func TestSanitizeHeaderRemovesHopByHopAndConnectionTokens(t *testing.T) {
	src := http.Header{
		"Connection":          {"keep-alive, X-Hop"},
		"X-Hop":               {"must-be-removed"},
		"Keep-Alive":          {"timeout=5"},
		"Proxy-Connection":    {"keep-alive"},
		"Proxy-Authenticate":  {"Basic"},
		"Proxy-Authorization": {"Basic c2VjcmV0"},
		"Te":                  {"trailers"},
		"Trailer":             {"X-Trailer"},
		"Transfer-Encoding":   {"chunked"},
		"Upgrade":             {"websocket"},
		"Content-Encoding":    {"gzip"},
		"Content-Length":      {"12"},
		"Set-Cookie":          {"a=1; Path=/", "b=2; HttpOnly"},
		"X-Keep":              {"one", "two"},
		":pseudo":             {"value"},
		"Host":                {"evil.example"},
		"X-Client-IP":         {"203.0.113.99"},
	}
	got := sanitizeHeader(src, "host", "content-length", "x-client-ip")
	if got.Get("Content-Encoding") != "gzip" {
		t.Fatalf("Content-Encoding = %q", got.Get("Content-Encoding"))
	}
	if cookies := got.Values("Set-Cookie"); len(cookies) != 2 || cookies[0] != "a=1; Path=/" || cookies[1] != "b=2; HttpOnly" {
		t.Fatalf("Set-Cookie = %v", cookies)
	}
	if vals := got.Values("X-Keep"); len(vals) != 2 || vals[0] != "one" || vals[1] != "two" {
		t.Fatalf("X-Keep = %v", vals)
	}
	for _, dropped := range []string{"Connection", "X-Hop", "Keep-Alive", "Proxy-Connection", "Proxy-Authenticate", "Proxy-Authorization", "Te", "Trailer", "Transfer-Encoding", "Upgrade", "Content-Length", "Host", "X-Client-IP", ":pseudo", "Pseudo"} {
		if got.Values(dropped) != nil {
			t.Errorf("header %q was not removed: %v", dropped, got.Values(dropped))
		}
	}
	if src.Get("Connection") != "keep-alive, X-Hop" {
		t.Fatal("sanitizeHeader mutated its input")
	}

	resp := sanitizeHeader(http.Header{
		"Connection":        {"close, X-Resp-Hop"},
		"X-Resp-Hop":        {"secret"},
		"Content-Length":    {"5"},
		"Content-Encoding":  {"br"},
		"Transfer-Encoding": {"chunked"},
		"Set-Cookie":        {"c=3"},
	})
	if resp.Get("Content-Length") != "5" || resp.Get("Content-Encoding") != "br" {
		t.Fatalf("response semantic headers lost: %v", resp)
	}
	if resp.Get("X-Resp-Hop") != "" || resp.Get("Transfer-Encoding") != "" || resp.Get("Connection") != "" {
		t.Fatalf("response hop-by-hop headers leaked: %v", resp)
	}
}

func TestNewUpstreamRequestSanitizesAndSetsBody(t *testing.T) {
	u := mustParseURL(t, "https://www.example.test/path?a=1")
	body := []byte("abc")
	req, err := newUpstreamRequest(context.Background(), "POST", u, "www.example.test", http.Header{
		"Connection":      {"X-Drop"},
		"X-Drop":          {"1"},
		"Host":            {"evil.example"},
		"Content-Length":  {"999"},
		"User-Agent":      {"TestAgent/2.0"},
		"Accept-Encoding": {"gzip, br"},
		"Cookie":          {"a=b"},
	}, body)
	if err != nil {
		t.Fatalf("newUpstreamRequest: %v", err)
	}
	if req.Method != "POST" || req.URL.String() != "https://www.example.test/path?a=1" {
		t.Fatalf("request = %s %s", req.Method, req.URL)
	}
	if req.Host != "www.example.test" {
		t.Fatalf("Host = %q", req.Host)
	}
	if req.ContentLength != 3 {
		t.Fatalf("ContentLength = %d", req.ContentLength)
	}
	if req.Header.Get("X-Drop") != "" || req.Header.Get("Host") != "" || req.Header.Get("Content-Length") != "" {
		t.Fatalf("unexpected headers: %v", req.Header)
	}
	if req.Header.Get("User-Agent") != "TestAgent/2.0" || req.Header.Get("Accept-Encoding") != "gzip, br" || req.Header.Get("Cookie") != "a=b" {
		t.Fatalf("headers = %v", req.Header)
	}
	gotBody, err := io.ReadAll(req.Body)
	if err != nil {
		t.Fatal(err)
	}
	if string(gotBody) != "abc" {
		t.Fatalf("body = %q", gotBody)
	}
	if req.GetBody == nil {
		t.Fatal("GetBody should be set for buffered body")
	}
	replay, err := req.GetBody()
	if err != nil {
		t.Fatal(err)
	}
	replayBody, _ := io.ReadAll(replay)
	if string(replayBody) != "abc" {
		t.Fatalf("replayed body = %q", replayBody)
	}
}

func TestNewUpstreamRequestSuppressesDefaultUserAgent(t *testing.T) {
	u := mustParseURL(t, "https://www.example.test/")
	req, err := newUpstreamRequest(context.Background(), "GET", u, "www.example.test", http.Header{"Accept": {"*/*"}}, nil)
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := req.Header["User-Agent"]; !ok {
		t.Fatal("expected explicit empty User-Agent marker to suppress Go default")
	}
	if req.Header.Get("User-Agent") != "" {
		t.Fatalf("User-Agent = %q", req.Header.Get("User-Agent"))
	}
	if req.Body != nil || req.ContentLength != 0 {
		t.Fatalf("unexpected body for GET: %v len=%d", req.Body, req.ContentLength)
	}
}
