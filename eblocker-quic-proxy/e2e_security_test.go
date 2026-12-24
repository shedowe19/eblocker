package main

import (
	"bytes"
	"context"
	"crypto/tls"
	"errors"
	"io"
	"log"
	"net/http"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
)

func TestE2E_ZeroRTTRequestRejectedWithoutSideEffects(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "ZeroRTT CA")
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.Header().Set("Content-Type", "text/plain")
		_, _ = io.WriteString(w, "upstream-ok")
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	var logBuf bytes.Buffer
	logger := log.New(&logBuf, "", 0)
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, func(cfg *Config) {
		cfg.Logger = logger
	})
	pool := ca.pool(t)
	cache := tls.NewLRUClientSessionCache(8)
	newTransport := func() *http3.Transport {
		return &http3.Transport{
			TLSClientConfig: &tls.Config{
				RootCAs:            pool,
				MinVersion:         tls.VersionTLS13,
				ClientSessionCache: cache,
			},
			QUICConfig:         &quic.Config{Allow0RTT: true},
			DisableCompression: true,
			Dial: func(ctx context.Context, _ string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error) {
				return quic.DialAddrEarly(ctx, proxyAddr, tlsCfg, quicCfg)
			},
		}
	}

	// First connection obtains a TLS session ticket.
	tr1 := newTransport()
	client1 := &http.Client{Transport: tr1}
	resp1, err := client1.Get("https://www.example.test/warmup")
	if err != nil {
		t.Fatalf("warmup request: %v", err)
	}
	if body := readAllResponse(t, resp1); string(body) != "upstream-ok" {
		t.Fatalf("warmup body = %q", body)
	}
	_ = tr1.Close()
	// Give the TLS stack a moment to install the NewSessionTicket (it is sent
	// right after the server Finished message).
	deadline := time.Now().Add(time.Second)
	for {
		if _, ok := cache.Get("www.example.test"); ok {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("client session cache did not receive a session ticket")
		}
		time.Sleep(5 * time.Millisecond)
	}
	// text/plain is a download-protection candidate: REQMOD + RESPMOD.
	if icap.hits() != 2 || upstreamHits.Load() != 1 {
		t.Fatalf("warmup hits icap=%d upstream=%d", icap.hits(), upstreamHits.Load())
	}

	// Second connection sends a replayable 0-RTT GET. It must be rejected with
	// 425 before ICAP/upstream, while the same resumed connection stays usable
	// after the handshake completes.
	tr2 := newTransport()
	defer tr2.Close()
	client2 := &http.Client{Transport: tr2}
	earlyReq, err := http.NewRequest(http3.MethodGet0RTT, "https://www.example.test/early?secret=early-token", nil)
	if err != nil {
		t.Fatal(err)
	}
	earlyResp, err := client2.Do(earlyReq)
	if err != nil {
		t.Fatalf("0-RTT request failed: %v", err)
	}
	earlyBody := readAllResponse(t, earlyResp)
	if earlyResp.StatusCode != http.StatusTooEarly {
		t.Fatalf("0-RTT status = %d body=%q, want 425", earlyResp.StatusCode, earlyBody)
	}
	if icap.hits() != 2 || upstreamHits.Load() != 1 {
		t.Fatalf("0-RTT request caused side effects: icap=%d upstream=%d", icap.hits(), upstreamHits.Load())
	}

	resp2, err := client2.Get("https://www.example.test/after-handshake")
	if err != nil {
		t.Fatalf("post-handshake request on resumed connection: %v", err)
	}
	body2 := readAllResponse(t, resp2)
	if resp2.StatusCode != http.StatusOK || string(body2) != "upstream-ok" {
		t.Fatalf("post-handshake response: status=%d body=%q", resp2.StatusCode, body2)
	}
	if icap.hits() != 4 || upstreamHits.Load() != 2 {
		t.Fatalf("post-handshake hits icap=%d upstream=%d", icap.hits(), upstreamHits.Load())
	}
	if strings.Contains(logBuf.String(), "early-token") {
		t.Fatalf("sensitive query token leaked into logs: %q", logBuf.String())
	}
}

func TestE2E_ECHRejectionRetryConfigsAndDecryptedRetry(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "ECH E2E CA")
	var upstreamHits atomic.Int32
	_, upstreamAddr := startUpstreamHTTP2(t, ca, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		upstreamHits.Add(1)
		w.Header().Set("Content-Type", "text/plain")
		_, _ = io.WriteString(w, "ech-ok")
	}))
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	_, proxyAddr := startProxy(t, ca, icap.addr, upstreamAddr, nil)
	pool := ca.pool(t)

	bogus, err := newECHKeyForName("public.example.test", 7)
	if err != nil {
		t.Fatalf("bogus ECH config: %v", err)
	}
	clientTLS := &tls.Config{
		RootCAs:                        pool,
		MinVersion:                     tls.VersionTLS13,
		ServerName:                     "www.example.test",
		NextProtos:                     []string{http3.NextProtoH3},
		EncryptedClientHelloConfigList: echConfigList(bogus.Config),
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	qconn, err := quic.DialAddr(ctx, proxyAddr, clientTLS, nil)
	if err == nil {
		_ = qconn.CloseWithError(0, "")
		t.Fatal("ECH handshake with an unknown origin config unexpectedly succeeded without retry")
	}
	var echRejection *tls.ECHRejectionError
	if !errors.As(err, &echRejection) {
		t.Fatalf("expected ECHRejectionError with retry configs, got %T %v", err, err)
	}
	if len(echRejection.RetryConfigList) == 0 {
		t.Fatal("ECH rejection did not include retry_configs")
	}

	// Retry with the server-provided config list. The proxy must decrypt the
	// inner ClientHello, issue a leaf for the inner SNI and complete the HTTP/3
	// request through ICAP.
	retryTLS := &tls.Config{
		RootCAs:                        pool,
		MinVersion:                     tls.VersionTLS13,
		ServerName:                     "www.example.test",
		EncryptedClientHelloConfigList: echRejection.RetryConfigList,
	}
	transport := &http3.Transport{
		TLSClientConfig:    retryTLS,
		DisableCompression: true,
		Dial: func(ctx context.Context, _ string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error) {
			return quic.DialAddr(ctx, proxyAddr, tlsCfg, quicCfg)
		},
	}
	defer transport.Close()
	client := &http.Client{Transport: transport}
	resp, err := client.Get("https://www.example.test/ech?secret=ech-token")
	if err != nil {
		t.Fatalf("ECH retried request failed: %v", err)
	}
	body := readAllResponse(t, resp)
	if resp.StatusCode != http.StatusOK || string(body) != "ech-ok" {
		t.Fatalf("ECH response status=%d body=%q", resp.StatusCode, body)
	}
	if resp.TLS == nil || !resp.TLS.ECHAccepted {
		t.Fatal("server did not accept ECH on the retried handshake")
	}
	if len(resp.TLS.PeerCertificates) == 0 || len(resp.TLS.PeerCertificates[0].DNSNames) == 0 || resp.TLS.PeerCertificates[0].DNSNames[0] != "www.example.test" {
		t.Fatalf("unexpected inner certificate: %+v", resp.TLS.PeerCertificates)
	}
	if icap.hits() != 2 || upstreamHits.Load() != 1 {
		t.Fatalf("ECH request hits icap=%d upstream=%d", icap.hits(), upstreamHits.Load())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	if len(caps) != 2 || caps[0].Method != "REQMOD" || caps[0].RequestMethod != http.MethodGet || caps[0].RequestTarget != "https://www.example.test/ech?secret=ech-token" || caps[1].Method != "RESPMOD" {
		t.Fatalf("ICAP did not see the inner request and download-gated response: %+v", caps)
	}
}
