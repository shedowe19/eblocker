package main

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"
)

func TestStrictStateCacheLoadsDevicesAndReloadsOnMtimeChange(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "tor-strict.state")
	cache := newStrictStateCacheWithTTL(path, time.Millisecond)
	now := time.Now()
	cache.now = func() time.Time { return now }

	if cache.IsStrictDevice("device:112233445566") {
		t.Fatal("missing state file must not match any device")
	}
	content := `{"v":1,"generation":1,"updatedAt":"2027-01-01T10:00:00Z","torState":"outage",` +
		`"strictDevices":[{"id":"device:112233445566","ip4":["192.168.1.50"],"ip6":[]}]}`
	if err := os.WriteFile(path, []byte(content), 0644); err != nil {
		t.Fatal(err)
	}
	now = now.Add(time.Second)
	if !cache.IsStrictDevice("device:112233445566") {
		t.Fatal("expected strict device to match")
	}
	if cache.IsStrictDevice("device:aabbccddeeff") {
		t.Fatal("non-strict device must not match")
	}

	updated := `{"v":1,"generation":2,"updatedAt":"2027-01-01T10:01:00Z","torState":"active",` +
		`"strictDevices":[{"id":"device:aabbccddeeff","ip4":[],"ip6":[]}]}`
	if err := os.WriteFile(path, []byte(updated), 0644); err != nil {
		t.Fatal(err)
	}
	newer := now.Add(2 * time.Second)
	if err := os.Chtimes(path, newer, newer); err != nil {
		t.Fatal(err)
	}
	now = now.Add(time.Second)
	if cache.IsStrictDevice("device:112233445566") {
		t.Fatal("old strict device must be gone after reload")
	}
	if !cache.IsStrictDevice("device:aabbccddeeff") {
		t.Fatal("updated strict device must match")
	}

	if err := os.WriteFile(path, []byte("{broken"), 0644); err != nil {
		t.Fatal(err)
	}
	newer2 := newer.Add(2 * time.Second)
	if err := os.Chtimes(path, newer2, newer2); err != nil {
		t.Fatal(err)
	}
	now = now.Add(time.Second)
	if cache.IsStrictDevice("device:aabbccddeeff") {
		t.Fatal("invalid state file must be treated as empty (fail-closed firewall remains primary)")
	}
}

func TestForwarderRejectsStrictDeviceHeaderAndAllowsNonStrict(t *testing.T) {
	var originHits atomic.Int32
	origin := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		originHits.Add(1)
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ok"))
	}))
	defer origin.Close()
	pool := buildTestPool(t, origin.Certificate())
	ft, err := NewFingerprintTransport(Config{
		Fingerprint:   "chrome",
		DialTimeout:   5 * time.Second,
		HeaderTimeout: 5 * time.Second,
		IdleTimeout:   30 * time.Second,
		RootCAs:       pool,
	})
	if err != nil {
		t.Fatalf("NewFingerprintTransport: %v", err)
	}
	defer ft.CloseIdleConnections()

	path := filepath.Join(t.TempDir(), "tor-strict.state")
	content := `{"v":1,"generation":1,"updatedAt":"2027-01-01T10:00:00Z","torState":"active",` +
		`"strictDevices":[{"id":"device:112233445566","ip4":["192.168.1.50"],"ip6":[]}]}`
	if err := os.WriteFile(path, []byte(content), 0644); err != nil {
		t.Fatal(err)
	}
	fwd := httptest.NewServer(NewForwarderHandlerWithStrict(ft, 5*time.Second, false,
		newStrictStateCache(path)))
	defer fwd.Close()
	fwdAddr := fwd.Listener.Addr().String()

	strictHeaders := http.Header{"X-eBlocker-Device-Id": {"device:112233445566"}}
	resp, body := squidCachePeerDo(t, fwdAddr, http.MethodGet, origin.URL+"/strict", strictHeaders, nil)
	if resp.StatusCode != http.StatusForbidden {
		t.Fatalf("strict device forward must be rejected with 403, got %d body=%s", resp.StatusCode, body)
	}
	if resp.Header.Get("X-eBlocker-Proxy-Error") != "1" {
		t.Fatalf("strict rejection must mark proxy error header")
	}
	if originHits.Load() != 0 {
		t.Fatalf("strict device request reached upstream: %d", originHits.Load())
	}

	nonStrictHeaders := http.Header{"X-eBlocker-Device-Id": {"device:aabbccddeeff"}}
	resp, body = squidCachePeerDo(t, fwdAddr, http.MethodGet, origin.URL+"/ok", nonStrictHeaders, nil)
	if resp.StatusCode != http.StatusOK || string(body) != "ok" {
		t.Fatalf("non-strict forward failed: status=%d body=%s", resp.StatusCode, body)
	}
	if originHits.Load() != 1 {
		t.Fatalf("non-strict request did not reach origin: %d", originHits.Load())
	}
}
