package main

import (
	"crypto/tls"
	"net"
	"strings"
	"sync"
	"testing"
	"time"
)

func testLeafPEM(t *testing.T, ca *testCA, sni string) tls.Certificate {
	t.Helper()
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 8)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}
	leaf, err := authority.LeafForSNI(sni)
	if err != nil {
		t.Fatalf("LeafForSNI: %v", err)
	}
	return leaf
}

func TestECHConfigRoundTripWithTLSServer(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "ECH Unit CA")
	leaf := testLeafPEM(t, ca, "www.example.test")
	key, err := newECHKeyForName("public.example.test", 42)
	if err != nil {
		t.Fatalf("newECHKeyForName: %v", err)
	}
	serverTLS := &tls.Config{
		MinVersion:               tls.VersionTLS13,
		Certificates:             []tls.Certificate{leaf},
		EncryptedClientHelloKeys: []tls.EncryptedClientHelloKey{key},
	}
	clientTLS := &tls.Config{
		MinVersion:                     tls.VersionTLS13,
		RootCAs:                        ca.pool(t),
		ServerName:                     "www.example.test",
		EncryptedClientHelloConfigList: echConfigList(key.Config),
	}
	serverConn, clientConn := net.Pipe()
	defer serverConn.Close()
	defer clientConn.Close()
	var wg sync.WaitGroup
	wg.Add(1)
	var serverState tls.ConnectionState
	var serverErr error
	go func() {
		defer wg.Done()
		srv := tls.Server(serverConn, serverTLS)
		serverErr = srv.Handshake()
		if serverErr == nil {
			serverState = srv.ConnectionState()
		}
	}()
	cli := tls.Client(clientConn, clientTLS)
	if err := cli.Handshake(); err != nil {
		wg.Wait()
		t.Fatalf("client ECH handshake failed: %v (server: %v)", err, serverErr)
	}
	clientState := cli.ConnectionState()
	wg.Wait()
	if serverErr != nil {
		t.Fatalf("server ECH handshake failed: %v", serverErr)
	}
	if !clientState.ECHAccepted || !serverState.ECHAccepted {
		t.Fatalf("ECH was not accepted: client=%v server=%v", clientState.ECHAccepted, serverState.ECHAccepted)
	}
	if serverState.ServerName != "www.example.test" {
		t.Fatalf("server saw SNI %q, want inner SNI", serverState.ServerName)
	}
}

func TestECHKeyCacheReusesKeyPerOuterName(t *testing.T) {
	cache := newECHKeyCache(2, time.Hour)
	now := time.Unix(1000, 0)
	cache.now = func() time.Time { return now }
	first, err := cache.keysForServerName("Public.Example.TEST")
	if err != nil {
		t.Fatalf("keysForServerName: %v", err)
	}
	second, err := cache.keysForServerName("public.example.test")
	if err != nil {
		t.Fatalf("keysForServerName second: %v", err)
	}
	if len(first) != 1 || len(second) != 1 || string(first[0].Config) != string(second[0].Config) {
		t.Fatal("ECH key cache did not reuse the key for the same outer name")
	}
	if !first[0].SendAsRetry {
		t.Fatal("ECH key must be offered as retry config")
	}
	if _, err := cache.keysForServerName("bad_host.example"); err == nil {
		t.Fatal("invalid outer SNI must not get an ECH key")
	}
}

func TestRateLimitedLogSuppressesRepeatedRejects(t *testing.T) {
	now := time.Unix(2000, 0)
	var mu sync.Mutex
	var lines []string
	limiter := newRateLimitedLog(30*time.Second, func(format string, args ...any) {
		mu.Lock()
		defer mu.Unlock()
		lines = append(lines, format)
	})
	limiter.now = func() time.Time { return now }
	limiter.logReject("missing_sni", "missing SNI")
	limiter.logReject("missing_sni", "missing SNI")
	limiter.logReject("missing_sni", "missing SNI")
	if len(lines) != 1 {
		t.Fatalf("expected one immediate reject log, got %d", len(lines))
	}
	now = now.Add(31 * time.Second)
	limiter.logReject("missing_sni", "missing SNI")
	if len(lines) != 2 {
		t.Fatalf("expected one log after interval, got %d", len(lines))
	}
	limiter.mu.Lock()
	entry := limiter.entries["missing_sni"]
	limiter.mu.Unlock()
	if entry == nil || entry.suppressed != 0 {
		t.Fatalf("unexpected rate limit state: %+v", entry)
	}
	if !strings.Contains(lines[0], "rejected ClientHello") {
		t.Fatalf("unexpected log line: %q", lines[0])
	}
}
