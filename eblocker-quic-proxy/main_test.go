package main

import (
	"bytes"
	"crypto/tls"
	"flag"
	"log"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestVerboseEnvDefaultAndFlagOverride(t *testing.T) {
	cases := []struct {
		name string
		env  string
		want bool
	}{
		{name: "one", env: "1", want: true},
		{name: "true", env: "true", want: true},
		{name: "on", env: "on", want: true},
		{name: "zero", env: "0", want: false},
		{name: "false", env: "false", want: false},
		{name: "empty", env: "", want: false},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			t.Setenv("EBLOCKER_QUIC_PROXY_VERBOSE", tc.env)
			fs := flag.NewFlagSet("quic-proxy-test", flag.ContinueOnError)
			verbose := registerVerboseFlag(fs)
			if err := fs.Parse(nil); err != nil {
				t.Fatalf("parse: %v", err)
			}
			if *verbose != tc.want {
				t.Fatalf("EBLOCKER_QUIC_PROXY_VERBOSE=%q: verbose=%v, want %v", tc.env, *verbose, tc.want)
			}
		})
	}

	t.Setenv("EBLOCKER_QUIC_PROXY_VERBOSE", "1")
	fs := flag.NewFlagSet("quic-proxy-test", flag.ContinueOnError)
	verbose := registerVerboseFlag(fs)
	if err := fs.Parse([]string{"-verbose=false"}); err != nil {
		t.Fatalf("parse override: %v", err)
	}
	if *verbose {
		t.Fatalf("-verbose=false must override EBLOCKER_QUIC_PROXY_VERBOSE=1")
	}

	t.Setenv("EBLOCKER_QUIC_PROXY_VERBOSE", "0")
	fs = flag.NewFlagSet("quic-proxy-test", flag.ContinueOnError)
	verbose = registerVerboseFlag(fs)
	if err := fs.Parse([]string{"-verbose"}); err != nil {
		t.Fatalf("parse override: %v", err)
	}
	if !*verbose {
		t.Fatalf("-verbose must override EBLOCKER_QUIC_PROXY_VERBOSE=0")
	}
}

func TestVerboseRequestLogOmitsQueryAndPayload(t *testing.T) {
	newRequest := func() *http.Request {
		req := httptest.NewRequest(http.MethodGet, "https://example.com/assets/app.js?token=secret-query", strings.NewReader("secret-body"))
		req.Host = "example.com"
		req.ProtoMajor = 3
		req.TLS = &tls.ConnectionState{ServerName: "example.com", HandshakeComplete: false}
		return req
	}

	var buf bytes.Buffer
	p := &Proxy{cfg: Config{Verbose: true}, logger: log.New(&buf, "", 0)}
	rec := httptest.NewRecorder()
	p.ServeHTTP(rec, newRequest())
	if rec.Code != http.StatusTooEarly {
		t.Fatalf("expected 425 for incomplete 0-RTT request, got %d", rec.Code)
	}
	logged := buf.String()
	if !strings.Contains(logged, "GET") || !strings.Contains(logged, "example.com") || !strings.Contains(logged, "/assets/app.js") {
		t.Fatalf("verbose request log missing method/host/path: %q", logged)
	}
	for _, secret := range []string{"secret-query", "secret-body", "token="} {
		if strings.Contains(logged, secret) {
			t.Fatalf("verbose request log leaked %q: %q", secret, logged)
		}
	}

	buf.Reset()
	quiet := &Proxy{cfg: Config{Verbose: false}, logger: log.New(&buf, "", 0)}
	quiet.ServeHTTP(httptest.NewRecorder(), newRequest())
	if buf.Len() != 0 {
		t.Fatalf("non-verbose proxy logged request: %q", buf.String())
	}
}
