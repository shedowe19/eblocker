package main

import (
	"crypto/ecdsa"
	"crypto/tls"
	"crypto/x509"
	"encoding/pem"
	"fmt"
	"net"
	"testing"
	"time"
)

func pemBlock(typ string, der []byte) []byte {
	return pem.EncodeToMemory(&pem.Block{Type: typ, Bytes: der})
}

func marshalPrivateKeyForTest(key any) ([]byte, error) {
	switch k := key.(type) {
	case *ecdsa.PrivateKey:
		der, err := x509.MarshalPKCS8PrivateKey(k)
		if err != nil {
			return nil, err
		}
		return pemBlock("PRIVATE KEY", der), nil
	default:
		return nil, fmt.Errorf("unsupported key type %T", key)
	}
}

func TestNormalizeDNSName(t *testing.T) {
	valid := map[string]string{
		"example.com":           "example.com",
		"WWW.Example.COM":       "www.example.com",
		"a-b.example.test":      "a-b.example.test",
		"x.y.z.example.test":    "x.y.z.example.test",
		"example.com.":          "example.com",
		"localhost":             "localhost",
		"xn--bcher-kva.example": "xn--bcher-kva.example",
		"a":                     "a",
	}
	for in, want := range valid {
		got, err := normalizeDNSName(in)
		if err != nil {
			t.Errorf("normalizeDNSName(%q) error: %v", in, err)
			continue
		}
		if got != want {
			t.Errorf("normalizeDNSName(%q) = %q, want %q", in, got, want)
		}
	}

	invalid := []string{
		"",
		".",
		"..",
		"127.0.0.1",
		"192.168.1.1.",
		"::1",
		"[::1]",
		"2001:db8::1",
		"example.com:443",
		"user@example.com",
		"exa mple.com",
		" example.com",
		"example.com ",
		"-example.com",
		"example-.com",
		"exa_mple.com",
		"example..com",
		".example.com",
		"example.com..",
		"ex\u00e4mple.com",
		"example.123",
		"123",
		string(make([]byte, 64)) + ".example",
		"a." + string(make([]byte, 253)),
	}
	for _, in := range invalid {
		if got, err := normalizeDNSName(in); err == nil {
			t.Errorf("normalizeDNSName(%q) = %q, expected error", in, got)
		}
	}
	// An overlong but otherwise syntactically valid name (254 bytes) is invalid.
	long := ""
	for len(long) < 254 {
		long += "aaaaaaaaaa."
	}
	long = long[:253] + "a" // 253 characters, labels > 63? build properly below
	_ = long
	tooLong := ""
	for i := 0; i < 25; i++ {
		tooLong += "abcdefghij."
	}
	tooLong += "abcdefghij"
	if len(tooLong) <= 253 {
		tooLong += ".abcdefghij.abcdefghij.abcdefghij"
	}
	if _, err := normalizeDNSName(tooLong); err == nil {
		t.Error("expected overlong DNS name to be rejected")
	}
}

func TestHostFromAuthority(t *testing.T) {
	valid := map[string]string{
		"Example.COM":      "example.com",
		"example.com:443":  "example.com",
		"example.com.":     "example.com",
		"sub.example.test": "sub.example.test",
	}
	for in, want := range valid {
		got, err := hostFromAuthority(in)
		if err != nil {
			t.Errorf("hostFromAuthority(%q): %v", in, err)
			continue
		}
		if got != want {
			t.Errorf("hostFromAuthority(%q) = %q, want %q", in, got, want)
		}
	}
	invalid := []string{
		"", "127.0.0.1", "127.0.0.1:443", "[::1]:443", "::1", "example.com:8443",
		"example.com:", "user@example.com", "example.com/path", "example.com:abc",
		"example.com:0", "example.com:70000", "bad_host.example", "example.com:443:443",
	}
	for _, in := range invalid {
		if got, err := hostFromAuthority(in); err == nil {
			t.Errorf("hostFromAuthority(%q) = %q, expected error", in, got)
		}
	}
}

func TestValidateClientHelloSNI(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "SNI Test CA")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 8)
	if err != nil {
		t.Fatal(err)
	}
	srv := &Proxy{auth: authority}

	t.Run("valid", func(t *testing.T) {
		cfg, err := srv.getConfigForClient(&tls.ClientHelloInfo{ServerName: "WWW.Example.TEST"})
		if err != nil {
			t.Fatalf("getConfigForClient: %v", err)
		}
		if len(cfg.Certificates) != 1 {
			t.Fatalf("expected one certificate, got %d", len(cfg.Certificates))
		}
		if cfg.MinVersion != tls.VersionTLS13 {
			t.Fatalf("MinVersion = %x", cfg.MinVersion)
		}
	})
	cases := []struct {
		name       string
		serverName string
		extensions []uint16
	}{
		{name: "missing", serverName: ""},
		{name: "ipv4", serverName: "127.0.0.1"},
		{name: "ipv6", serverName: "::1"},
		{name: "bracket ipv6", serverName: "[::1]"},
		{name: "invalid dns", serverName: "bad_host.example"},
		{name: "host with port", serverName: "example.com:443"},
		{name: "legacy ech extension", serverName: "www.example.test", extensions: []uint16{0xff50}},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if cfg, err := srv.getConfigForClient(&tls.ClientHelloInfo{ServerName: tc.serverName, Extensions: tc.extensions}); err == nil || cfg != nil {
				t.Fatalf("expected rejection, got cfg=%v err=%v", cfg, err)
			}
		})
	}
	// Modern ECH (0xfe0d) is no longer rejected in the SNI callback: crypto/tls
	// rejects unknown ECH configs with retry_configs and decrypts retries before
	// calling this callback with the inner SNI.
	if cfg, err := srv.getConfigForClient(&tls.ClientHelloInfo{ServerName: "www.example.test", Extensions: []uint16{0xfe0d}}); err != nil || cfg == nil {
		t.Fatalf("modern ECH extension must reach the ECH/SNI handling, got cfg=%v err=%v", cfg, err)
	}
}

func TestClientIPFromRemoteAddr(t *testing.T) {
	valid := map[string]string{
		"192.0.2.10:54321":         "192.0.2.10",
		"[2001:db8::1]:443":        "2001:db8::1",
		"[::ffff:192.0.2.10]:1234": "192.0.2.10",
		"[::ffff:c000:020a]:1234":  "192.0.2.10",
		"127.0.0.1:1":              "127.0.0.1",
	}
	for in, want := range valid {
		got, err := clientIPFromRemoteAddr(in)
		if err != nil {
			t.Errorf("clientIPFromRemoteAddr(%q): %v", in, err)
			continue
		}
		if got != want {
			t.Errorf("clientIPFromRemoteAddr(%q) = %q, want %q", in, got, want)
		}
	}
	for _, in := range []string{"", "not-an-address", "127.0.0.1", "::1"} {
		if got, err := clientIPFromRemoteAddr(in); err == nil {
			t.Errorf("clientIPFromRemoteAddr(%q) = %q, expected error", in, got)
		}
	}
	// Ensure mapped IPv6 never leaks as ::ffff:...
	if got, _ := clientIPFromRemoteAddr("[::ffff:203.0.113.5]:9"); got != "203.0.113.5" {
		t.Fatalf("mapped IPv6 not normalized: %q", got)
	}
	// ParseIP of returned value must be IPv4 for mapped addresses.
	ip := net.ParseIP("::ffff:203.0.113.5")
	if ip.To4() == nil {
		t.Fatal("test assumption failed: To4 must be non-nil")
	}
}
