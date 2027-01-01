package main

import (
	"crypto/tls"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestStrictStateCacheLoadsValidMissingInvalidAndReloadsOnMtimeChange(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "tor-strict.state")
	cache := newStrictStateCacheWithTTL(path, time.Millisecond)
	now := time.Now()
	cache.now = func() time.Time { return now }

	if cache.IsStrictClientIP("192.168.1.50") {
		t.Fatal("missing state file must not match any client")
	}

	content := `{"v":1,"generation":1,"updatedAt":"2027-01-01T10:00:00Z","torState":"outage",` +
		`"strictDevices":[{"id":"device:112233445566","ip4":["192.168.1.50"],"ip6":["2a00:1111::50"]}]}`
	if err := os.WriteFile(path, []byte(content), 0644); err != nil {
		t.Fatal(err)
	}
	now = now.Add(time.Second)
	if !cache.IsStrictClientIP("192.168.1.50") {
		t.Fatal("expected strict IPv4 to match")
	}
	if !cache.IsStrictClientIP("2a00:1111::50") {
		t.Fatal("expected strict IPv6 to match")
	}
	if cache.IsStrictClientIP("192.168.1.51") {
		t.Fatal("non-strict client must not match")
	}

	updated := `{"v":1,"generation":2,"updatedAt":"2027-01-01T10:01:00Z","torState":"active",` +
		`"strictDevices":[{"id":"device:112233445566","ip4":["192.168.1.51"],"ip6":[]}]}`
	if err := os.WriteFile(path, []byte(updated), 0644); err != nil {
		t.Fatal(err)
	}
	newer := now.Add(2 * time.Second)
	if err := os.Chtimes(path, newer, newer); err != nil {
		t.Fatal(err)
	}
	now = now.Add(time.Second)
	if cache.IsStrictClientIP("192.168.1.50") {
		t.Fatal("old strict IP must be gone after state file update")
	}
	if !cache.IsStrictClientIP("192.168.1.51") {
		t.Fatal("updated strict IP must match")
	}

	if err := os.WriteFile(path, []byte("not-json"), 0644); err != nil {
		t.Fatal(err)
	}
	newer2 := newer.Add(2 * time.Second)
	if err := os.Chtimes(path, newer2, newer2); err != nil {
		t.Fatal(err)
	}
	now = now.Add(time.Second)
	if cache.IsStrictClientIP("192.168.1.51") {
		t.Fatal("invalid state file must be treated as empty (firewall remains primary)")
	}
}

func TestQuicProxyHandshakeRejectsStrictClientIp(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "tor-strict.state")
	content := `{"v":1,"generation":1,"updatedAt":"2027-01-01T10:00:00Z","torState":"active",` +
		`"strictDevices":[{"id":"device:112233445566","ip4":["192.168.1.50"],"ip6":[]}]}`
	if err := os.WriteFile(path, []byte(content), 0644); err != nil {
		t.Fatal(err)
	}
	ca := newTestCA(t, time.Now().Add(time.Hour), "test")
	proxy, _ := startProxy(t, ca, "127.0.0.1:1", "127.0.0.1:1", func(cfg *Config) {
		cfg.StrictStatePath = path
	})

	strictConn := &fakeRemoteConn{addr: &net.UDPAddr{IP: net.ParseIP("192.168.1.50"), Port: 4242}}
	if _, err := proxy.getConfigForClient(&tls.ClientHelloInfo{
		ServerName: "example.test",
		Conn:       strictConn,
	}); err == nil || !strings.Contains(err.Error(), "strict Tor mode") {
		t.Fatalf("expected strict Tor rejection, got %v", err)
	}

	nonStrictConn := &fakeRemoteConn{addr: &net.UDPAddr{IP: net.ParseIP("192.168.1.51"), Port: 4243}}
	cfg, err := proxy.getConfigForClient(&tls.ClientHelloInfo{
		ServerName: "example.test",
		Conn:       nonStrictConn,
	})
	if err != nil {
		t.Fatalf("non-strict client must still reach normal handshake config: %v", err)
	}
	if cfg == nil || len(cfg.Certificates) == 0 {
		t.Fatal("expected certificate config for non-strict client")
	}
}

func TestQuicProxyStrictStateMissingFileFailsEmptyNotOpen(t *testing.T) {
	path := filepath.Join(t.TempDir(), "missing.state")
	cache := newStrictStateCacheWithTTL(path, time.Millisecond)
	if cache.IsStrictClientIP("192.168.1.50") {
		t.Fatal("missing state file must not match strict client")
	}
	// Firewall remains primary: handshake path continues, not blocked by missing file.
	ca := newTestCA(t, time.Now().Add(time.Hour), "test")
	proxy, _ := startProxy(t, ca, "127.0.0.1:1", "127.0.0.1:1", func(cfg *Config) {
		cfg.StrictStatePath = path
	})
	conn := &fakeRemoteConn{addr: &net.UDPAddr{IP: net.ParseIP("192.168.1.50"), Port: 4242}}
	if cfg, err := proxy.getConfigForClient(&tls.ClientHelloInfo{ServerName: "example.test", Conn: conn}); err != nil || cfg == nil {
		t.Fatalf("missing state file must not disable normal handshake path: cfg=%v err=%v", cfg, err)
	}
}
