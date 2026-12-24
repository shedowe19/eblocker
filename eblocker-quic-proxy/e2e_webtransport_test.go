package main

import (
	"bytes"
	"context"
	"crypto/tls"
	"io"
	"log"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
	"github.com/quic-go/webtransport-go"
)

type wtUpstreamCapture struct {
	path   string
	query  string
	header http.Header
}

type wtUpstream struct {
	addr     string
	udp      *net.UDPConn
	wt       *webtransport.Server
	hits     atomic.Int32
	sessions atomic.Int32
	uniAcks  atomic.Int32
	mu       sync.Mutex
	caps     []wtUpstreamCapture
	closed   chan struct{}
}

func defaultEchoWTSession(sess *webtransport.Session) {
	ctx := sess.Context()
	go func() {
		for {
			data, err := sess.ReceiveDatagram(ctx)
			if err != nil {
				return
			}
			_ = sess.SendDatagram(data)
		}
	}()
	go func() {
		for {
			str, err := sess.AcceptStream(ctx)
			if err != nil {
				return
			}
			go func(str *webtransport.Stream) {
				defer str.Close()
				_, _ = io.CopyBuffer(str, str, make([]byte, 4096))
			}(str)
		}
	}()
	go func() {
		for {
			rs, err := sess.AcceptUniStream(ctx)
			if err != nil {
				return
			}
			go func(rs *webtransport.ReceiveStream) {
				data, err := io.ReadAll(rs)
				if err == nil && len(data) > 0 {
					_ = sess.SendDatagram(append([]byte("uni:"), data...))
				}
			}(rs)
		}
	}()
	// Server-initiated bidirectional and unidirectional streams exercise the
	// reverse direction of the proxy bridge.
	go func() {
		str, err := sess.OpenStreamSync(ctx)
		if err != nil {
			return
		}
		_, _ = str.Write([]byte("server-bidi"))
		_ = str.Close()
		_, _ = io.Copy(io.Discard, str)
	}()
	go func() {
		str, err := sess.OpenUniStreamSync(ctx)
		if err != nil {
			return
		}
		_, _ = str.Write([]byte("server-uni"))
		_ = str.Close()
	}()
}

func minimalEchoWTSession(sess *webtransport.Session) {
	ctx := sess.Context()
	go func() {
		for {
			data, err := sess.ReceiveDatagram(ctx)
			if err != nil {
				return
			}
			_ = sess.SendDatagram(data)
		}
	}()
	go func() {
		for {
			str, err := sess.AcceptStream(ctx)
			if err != nil {
				return
			}
			go func(str *webtransport.Stream) {
				defer str.Close()
				_, _ = io.CopyBuffer(str, str, make([]byte, 4096))
			}(str)
		}
	}()
}

func startWebTransportUpstream(t *testing.T, ca *testCA, protocols []string, onSession func(*webtransport.Session)) *wtUpstream {
	t.Helper()
	leaf := testLeafPEM(t, ca, "www.example.test")
	u := &wtUpstream{closed: make(chan struct{})}
	mux := http.NewServeMux()
	h3Srv := &http3.Server{
		Handler: mux,
		TLSConfig: http3.ConfigureTLSConfig(&tls.Config{
			MinVersion:   tls.VersionTLS13,
			Certificates: []tls.Certificate{leaf},
		}),
		QUICConfig: &quic.Config{
			EnableDatagrams:                  true,
			EnableStreamResetPartialDelivery: true,
			MaxIncomingStreams:               64,
			MaxIncomingUniStreams:            64,
		},
	}
	wtSrv := &webtransport.Server{
		H3:                   h3Srv,
		ApplicationProtocols: protocols,
		CheckOrigin:          func(*http.Request) bool { return true },
		Config: &webtransport.Config{
			MaxIncomingStreams:    64,
			MaxIncomingUniStreams: 64,
			MaxIncomingData:       16 << 20,
		},
	}
	u.wt = wtSrv
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		u.mu.Lock()
		u.caps = append(u.caps, wtUpstreamCapture{path: r.URL.Path, query: r.URL.RawQuery, header: r.Header.Clone()})
		u.mu.Unlock()
		sess, err := wtSrv.Upgrade(w, r)
		if err != nil {
			http.Error(w, "upgrade failed", http.StatusInternalServerError)
			return
		}
		u.hits.Add(1)
		u.sessions.Add(1)
		if onSession != nil {
			go onSession(sess)
		} else {
			go defaultEchoWTSession(sess)
		}
		<-sess.Context().Done()
	})
	udp, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1), Port: 0})
	if err != nil {
		t.Fatalf("listen webtransport upstream: %v", err)
	}
	u.udp = udp
	u.addr = udp.LocalAddr().String()
	serveDone := make(chan error, 1)
	go func() { serveDone <- wtSrv.Serve(udp) }()
	t.Cleanup(func() {
		_ = wtSrv.Close()
		_ = udp.Close()
		select {
		case <-serveDone:
		case <-time.After(2 * time.Second):
		}
		close(u.closed)
	})
	return u
}

func (u *wtUpstream) snapshot() []wtUpstreamCapture {
	u.mu.Lock()
	defer u.mu.Unlock()
	return append([]wtUpstreamCapture(nil), u.caps...)
}

func newWTClientForProxy(t *testing.T, ca *testCA, proxyAddr string, protocols []string, modify func(*webtransport.Transport)) *webtransport.Transport {
	t.Helper()
	tr := &webtransport.Transport{
		TLSClientConfig: &tls.Config{
			RootCAs:    ca.pool(t),
			MinVersion: tls.VersionTLS13,
			ServerName: "www.example.test",
		},
		QUICConfig: &quic.Config{
			EnableDatagrams:                  true,
			EnableStreamResetPartialDelivery: true,
		},
		ApplicationProtocols: protocols,
		DialAddr: func(ctx context.Context, _ string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error) {
			return quic.DialAddr(ctx, proxyAddr, tlsCfg, quicCfg)
		},
	}
	if modify != nil {
		modify(tr)
	}
	t.Cleanup(func() { _ = tr.Close() })
	return tr
}

func startProxyWithWTUpstream(t *testing.T, ca *testCA, icapAddr, upstreamAddr string, dialHits *atomic.Int32, modify func(*Config)) (*Proxy, string) {
	t.Helper()
	return startProxy(t, ca, icapAddr, "127.0.0.1:1", func(cfg *Config) {
		cfg.UpstreamQUICDial = func(ctx context.Context, _ string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error) {
			if dialHits != nil {
				dialHits.Add(1)
			}
			return quic.DialAddr(ctx, upstreamAddr, tlsCfg, quicCfg)
		}
		if modify != nil {
			modify(cfg)
		}
	})
}

func recvDatagram(t *testing.T, sess *webtransport.Session, timeout time.Duration) []byte {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	data, err := sess.ReceiveDatagram(ctx)
	if err != nil {
		t.Fatalf("ReceiveDatagram: %v", err)
	}
	return data
}

func TestE2E_WebTransportTunnelFiltersAndBridges(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WebTransport CA")
	upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, nil)
	icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
	var logBuf bytes.Buffer
	logger := log.New(&logBuf, "", 0)
	var dialHits atomic.Int32
	_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, func(cfg *Config) {
		cfg.Logger = logger
	})

	tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	rsp, sess, err := tr.Dial(ctx, "https://www.example.test/wt?token=wt-secret", http.Header{"X-Client": {"yes"}})
	if err != nil {
		t.Fatalf("client WebTransport Dial: %v", err)
	}
	defer func() { _ = sess.CloseWithError(0, "") }()
	if rsp.StatusCode != http.StatusOK {
		t.Fatalf("WebTransport status = %d", rsp.StatusCode)
	}
	if sess.SessionState().ApplicationProtocol != "test-proto" {
		t.Fatalf("negotiated application protocol = %q", sess.SessionState().ApplicationProtocol)
	}

	// Bidirectional stream, client-initiated.
	bidi, err := sess.OpenStreamSync(ctx)
	if err != nil {
		t.Fatalf("open bidi stream: %v", err)
	}
	if _, err := bidi.Write([]byte("hello-wt")); err != nil {
		t.Fatalf("write bidi: %v", err)
	}
	if err := bidi.Close(); err != nil {
		t.Fatalf("close bidi send side: %v", err)
	}
	_ = bidi.SetReadDeadline(time.Now().Add(2 * time.Second))
	reply, err := io.ReadAll(bidi)
	if err != nil || string(reply) != "hello-wt" {
		t.Fatalf("bidi echo = %q err=%v", reply, err)
	}

	// Unidirectional stream client -> upstream and resulting upstream datagram.
	uni, err := sess.OpenUniStreamSync(ctx)
	if err != nil {
		t.Fatalf("open uni stream: %v", err)
	}
	if _, err := uni.Write([]byte("uni-payload")); err != nil {
		t.Fatalf("write uni: %v", err)
	}
	if err := uni.Close(); err != nil {
		t.Fatalf("close uni: %v", err)
	}
	if got := string(recvDatagram(t, sess, 2*time.Second)); got != "uni:uni-payload" {
		t.Fatalf("uni acknowledgement datagram = %q", got)
	}

	// Datagrams client <-> upstream.
	if err := sess.SendDatagram([]byte("ping")); err != nil {
		t.Fatalf("send datagram: %v", err)
	}
	if got := string(recvDatagram(t, sess, 2*time.Second)); got != "ping" {
		t.Fatalf("datagram echo = %q", got)
	}

	// Server-initiated bidirectional stream.
	srvBidi, err := sess.AcceptStream(ctx)
	if err != nil {
		t.Fatalf("accept server bidi stream: %v", err)
	}
	srvBuf := make([]byte, len("server-bidi"))
	if _, err := io.ReadFull(srvBidi, srvBuf); err != nil {
		t.Fatalf("read server bidi: %v", err)
	}
	if string(srvBuf) != "server-bidi" {
		t.Fatalf("server bidi data = %q", srvBuf)
	}
	if _, err := srvBidi.Write([]byte("client-reply")); err != nil {
		t.Fatalf("write server bidi reply: %v", err)
	}
	_ = srvBidi.Close()

	// Server-initiated unidirectional stream.
	srvUni, err := sess.AcceptUniStream(ctx)
	if err != nil {
		t.Fatalf("accept server uni stream: %v", err)
	}
	uniData, err := io.ReadAll(srvUni)
	if err != nil || string(uniData) != "server-uni" {
		t.Fatalf("server uni data = %q err=%v", uniData, err)
	}

	if dialHits.Load() != 1 || upstream.sessions.Load() != 1 {
		t.Fatalf("upstream dial/session hits = %d/%d", dialHits.Load(), upstream.sessions.Load())
	}
	ucaps := upstream.snapshot()
	if len(ucaps) != 1 || ucaps[0].path != "/wt" || ucaps[0].query != "token=wt-secret" {
		t.Fatalf("upstream WebTransport request = %+v", ucaps)
	}
	if ucaps[0].header.Get("X-Client") != "yes" || ucaps[0].header.Get("WT-Available-Protocols") == "" {
		t.Fatalf("upstream WebTransport headers = %v", ucaps[0].header)
	}

	caps, errs := icap.snapshot()
	if len(errs) != 0 {
		t.Fatalf("ICAP errors: %v", errs)
	}
	if len(caps) != 2 || caps[0].Method != "REQMOD" || caps[1].Method != "RESPMOD" {
		t.Fatalf("ICAP exchanges = %+v", caps)
	}
	if caps[0].RequestLine != "CONNECT https://www.example.test/wt?token=wt-secret HTTP/1.1" {
		t.Fatalf("ICAP REQMOD line = %q", caps[0].RequestLine)
	}
	if caps[0].RequestHeader.Get("Host") != "www.example.test" || caps[0].RequestHeader.Get("X-Client") != "yes" || len(caps[0].RequestBody) != 0 {
		t.Fatalf("ICAP REQMOD captured = %+v", caps[0])
	}
	if caps[1].RequestTarget != "https://www.example.test/wt?token=wt-secret" || caps[1].ResponseStatus != http.StatusOK {
		t.Fatalf("ICAP RESPMOD target/status = %q/%d", caps[1].RequestTarget, caps[1].ResponseStatus)
	}
	if caps[1].ResponseHeader.Get("WT-Protocol") == "" || len(caps[1].ResponseBody) != 0 {
		t.Fatalf("ICAP RESPMOD headers/body = %v/%q", caps[1].ResponseHeader, caps[1].ResponseBody)
	}
	logs := logBuf.String()
	for _, secret := range []string{"wt-secret", "/wt"} {
		if strings.Contains(logs, secret) {
			t.Fatalf("sensitive WebTransport data %q leaked into logs: %q", secret, logs)
		}
	}
}

func TestServeConnectAcceptsLegacyWebTransportProtocolName(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT Legacy Protocol CA")
	blockedHead := "HTTP/1.1 307 Temporary Redirect\r\nLocation: about:blank\r\nCache-Control: no-store\r\nContent-Length: 0\r\n\r\n"
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		return makeICAPResResponse(blockedHead, nil)
	})
	cfg := DefaultConfig()
	cfg.ICAPAddr = icap.addr
	cfg.CACertPath = ca.certFile
	cfg.CAKeyPath = ca.keyFile
	cfg.Logger = log.New(io.Discard, "", 0)
	proxy, err := NewProxy(cfg)
	if err != nil {
		t.Fatalf("NewProxy: %v", err)
	}
	req := httptest.NewRequest(http.MethodConnect, "https://www.example.test/wt?x=1", nil)
	req.Method = http.MethodConnect
	req.Proto = "webtransport"
	req.ProtoMajor = 3
	req.ProtoMinor = 0
	req.Host = "www.example.test"
	req.URL = &url.URL{Scheme: "https", Host: "www.example.test", Path: "/wt", RawQuery: "x=1"}
	req.TLS = &tls.ConnectionState{ServerName: "www.example.test", HandshakeComplete: true}
	req.RemoteAddr = "127.0.0.1:1234"
	req.ContentLength = -1
	rec := httptest.NewRecorder()
	proxy.ServeHTTP(rec, req)
	if rec.Code != http.StatusTemporaryRedirect {
		t.Fatalf("legacy webtransport protocol status=%d body=%q", rec.Code, rec.Body.String())
	}
	caps, errs := icap.snapshot()
	if len(errs) != 0 || len(caps) != 1 || caps[0].RequestLine != "CONNECT https://www.example.test/wt?x=1 HTTP/1.1" {
		t.Fatalf("legacy webtransport ICAP capture = %+v errors=%v", caps, errs)
	}
}

func TestE2E_WebTransportUnchangedICAP200HandshakeStillBridges(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT ICAP200 CA")
	upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, minimalEchoWTSession)
	icap := newFakeICAP(t, func(c capturedICAP) []byte {
		if c.Method == "REQMOD" {
			return icap204Response()
		}
		// Mirror the real eBlocker 4.6.5 ICAP RESPMOD rewrite of an unchanged
		// empty handshake response: ICAP 200 + null-body + Content-Length: 0.
		return makeICAPResResponseHeaders(c.ResponseStatus, c.ResponseHeader.Clone(), nil)
	})
	var dialHits atomic.Int32
	_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, nil)
	tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	rsp, sess, err := tr.Dial(ctx, "https://www.example.test/wt-icap200", nil)
	if err != nil {
		t.Fatalf("WebTransport Dial through ICAP 200 equivalent handshake: %v", err)
	}
	defer func() { _ = sess.CloseWithError(0, "") }()
	if rsp.StatusCode != http.StatusOK || sess.SessionState().ApplicationProtocol != "test-proto" {
		t.Fatalf("unexpected session response status=%d protocol=%q", rsp.StatusCode, sess.SessionState().ApplicationProtocol)
	}
	if err := sess.SendDatagram([]byte("wt-icap200")); err != nil {
		t.Fatalf("send datagram: %v", err)
	}
	if got := string(recvDatagram(t, sess, 2*time.Second)); got != "wt-icap200" {
		t.Fatalf("datagram echo = %q", got)
	}
	if icap.hits() != 2 || dialHits.Load() != 1 || upstream.sessions.Load() != 1 {
		t.Fatalf("hits icap=%d dial=%d sessions=%d", icap.hits(), dialHits.Load(), upstream.sessions.Load())
	}
}

func TestE2E_WebTransportICAPPolicyAndFailClosed(t *testing.T) {
	t.Run("blocked by REQMOD", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT Block CA")
		upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, nil)
		blockedHead := "HTTP/1.1 307 Temporary Redirect\r\nLocation: about:blank\r\nCache-Control: no-store\r\nContent-Length: 0\r\n\r\n"
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return makeICAPResResponse(blockedHead, nil)
			}
			return icap204Response()
		})
		var dialHits atomic.Int32
		_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, nil)
		tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		defer cancel()
		rsp, sess, err := tr.Dial(ctx, "https://www.example.test/wt", nil)
		if err == nil || sess != nil {
			t.Fatalf("blocked WebTransport handshake unexpectedly succeeded: rsp=%v sess=%v", rsp, sess)
		}
		if rsp == nil || rsp.StatusCode != http.StatusTemporaryRedirect {
			t.Fatalf("blocked WebTransport status = %v", rsp)
		}
		if dialHits.Load() != 0 || upstream.hits.Load() != 0 || icap.hits() != 1 {
			t.Fatalf("blocked WT reached upstream: dial=%d upstream=%d icap=%d", dialHits.Load(), upstream.hits.Load(), icap.hits())
		}
	})

	t.Run("modified request reaches upstream", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT Modify CA")
		upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, nil)
		modifiedHead := "CONNECT https://www.example.test/wt-mod HTTP/1.1\r\n" +
			"Host: www.example.test\r\n" +
			"X-Policy: rewritten\r\n" +
			"WT-Available-Protocols: \"test-proto\"\r\n" +
			"\r\n"
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return makeICAPReqResponse(modifiedHead, nil)
			}
			return icap204Response()
		})
		var dialHits atomic.Int32
		_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, nil)
		tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		rsp, sess, err := tr.Dial(ctx, "https://www.example.test/wt-original", nil)
		if err != nil {
			t.Fatalf("modified WebTransport handshake failed: %v", err)
		}
		defer func() { _ = sess.CloseWithError(0, "") }()
		if rsp.StatusCode != http.StatusOK {
			t.Fatalf("modified WT status = %d", rsp.StatusCode)
		}
		if err := sess.SendDatagram([]byte("mod")); err != nil {
			t.Fatalf("send datagram: %v", err)
		}
		if got := string(recvDatagram(t, sess, 2*time.Second)); got != "mod" {
			t.Fatalf("datagram echo after modified request = %q", got)
		}
		ucaps := upstream.snapshot()
		if len(ucaps) != 1 || ucaps[0].path != "/wt-mod" || ucaps[0].header.Get("X-Policy") != "rewritten" {
			t.Fatalf("modified WT request = %+v", ucaps)
		}
		caps, _ := icap.snapshot()
		if len(caps) < 1 || caps[0].RequestTarget != "https://www.example.test/wt-original" {
			t.Fatalf("ICAP original WT request = %+v", caps)
		}
	})

	t.Run("RESPMOD replaces handshake response", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT RESPMOD CA")
		upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, nil)
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return icap204Response()
			}
			return makeICAPResResponseHeaders(http.StatusForbidden, http.Header{
				"Content-Type":   {"text/plain"},
				"Content-Length": {"7"},
			}, []byte("blocked"))
		})
		var dialHits atomic.Int32
		_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, nil)
		tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		defer cancel()
		rsp, sess, err := tr.Dial(ctx, "https://www.example.test/wt-policy", nil)
		if err == nil || sess != nil {
			t.Fatalf("RESPMOD-blocked WebTransport unexpectedly succeeded")
		}
		if rsp == nil || rsp.StatusCode != http.StatusForbidden {
			t.Fatalf("RESPMOD-blocked WebTransport status = %v", rsp)
		}
		if icap.hits() != 2 || upstream.hits.Load() != 1 || dialHits.Load() != 1 {
			t.Fatalf("hits icap=%d upstream=%d dial=%d", icap.hits(), upstream.hits.Load(), dialHits.Load())
		}
	})

	t.Run("RESPMOD failure fails closed", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT RESPMOD Fail CA")
		upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, nil)
		icap := newFakeICAP(t, func(c capturedICAP) []byte {
			if c.Method == "REQMOD" {
				return icap204Response()
			}
			return icap500Response()
		})
		var dialHits atomic.Int32
		_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, nil)
		tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		defer cancel()
		rsp, sess, err := tr.Dial(ctx, "https://www.example.test/wt-fail", nil)
		if err == nil || sess != nil {
			t.Fatalf("RESPMOD failure WebTransport unexpectedly succeeded")
		}
		if rsp == nil || rsp.StatusCode != http.StatusBadGateway {
			t.Fatalf("RESPMOD failure WebTransport status = %v", rsp)
		}
		if icap.hits() != 2 || upstream.hits.Load() != 1 {
			t.Fatalf("hits icap=%d upstream=%d", icap.hits(), upstream.hits.Load())
		}
	})
}

func TestE2E_WebTransportLimitsAndIdleTimeout(t *testing.T) {
	t.Run("stream and datagram limits", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT Limits CA")
		upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, minimalEchoWTSession)
		icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
		var dialHits atomic.Int32
		_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, func(cfg *Config) {
			cfg.MaxTunnelStreams = 1
			cfg.MaxTunnelDatagramSize = 4
		})
		tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_, sess, err := tr.Dial(ctx, "https://www.example.test/wt-limits", nil)
		if err != nil {
			t.Fatalf("Dial: %v", err)
		}
		defer func() { _ = sess.CloseWithError(0, "") }()

		// Oversized datagram is dropped; a following small datagram still works.
		if err := sess.SendDatagram([]byte("12345")); err != nil {
			t.Fatalf("send oversized datagram: %v", err)
		}
		if err := sess.SendDatagram([]byte("ok")); err != nil {
			t.Fatalf("send small datagram: %v", err)
		}
		if got := string(recvDatagram(t, sess, 2*time.Second)); got != "ok" {
			t.Fatalf("first relayed datagram = %q, want ok (oversized must be dropped)", got)
		}

		// One active stream is allowed; a second concurrent stream is rejected.
		s1, err := sess.OpenStreamSync(ctx)
		if err != nil {
			t.Fatalf("open stream 1: %v", err)
		}
		if _, err := s1.Write([]byte("a")); err != nil {
			t.Fatalf("write stream 1: %v", err)
		}
		_ = s1.SetReadDeadline(time.Now().Add(2 * time.Second))
		one := make([]byte, 1)
		if _, err := io.ReadFull(s1, one); err != nil || string(one) != "a" {
			t.Fatalf("stream 1 echo = %q err=%v", one, err)
		}
		s2, err := sess.OpenStreamSync(ctx)
		if err != nil {
			t.Fatalf("open stream 2: %v", err)
		}
		_, _ = s2.Write([]byte("b"))
		_ = s2.SetReadDeadline(time.Now().Add(2 * time.Second))
		if _, err := s2.Read(one); err == nil {
			t.Fatal("second concurrent WebTransport stream was not rejected")
		}
		s2.CancelRead(0)
		s2.CancelWrite(0)

		// Closing the first stream frees a slot for a new stream.
		s1.Close()
		s1.CancelRead(0)
		deadline := time.Now().Add(2 * time.Second)
		for {
			s3, err := sess.OpenStreamSync(ctx)
			if err == nil {
				_, _ = s3.Write([]byte("c"))
				_ = s3.Close()
				_ = s3.SetReadDeadline(time.Now().Add(time.Second))
				data, readErr := io.ReadAll(s3)
				if readErr == nil && string(data) == "c" {
					break
				}
				s3.CancelRead(0)
			}
			if time.Now().After(deadline) {
				t.Fatal("stream slot was not released after closing stream 1")
			}
			time.Sleep(25 * time.Millisecond)
		}
	})

	t.Run("idle timeout closes session", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "WT Idle CA")
		upstream := startWebTransportUpstream(t, ca, []string{"test-proto"}, nil)
		icap := newFakeICAP(t, func(c capturedICAP) []byte { return icap204Response() })
		var dialHits atomic.Int32
		_, proxyAddr := startProxyWithWTUpstream(t, ca, icap.addr, upstream.addr, &dialHits, func(cfg *Config) {
			cfg.TunnelIdleTimeout = 150 * time.Millisecond
		})
		tr := newWTClientForProxy(t, ca, proxyAddr, []string{"test-proto"}, nil)
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_, sess, err := tr.Dial(ctx, "https://www.example.test/wt-idle", nil)
		if err != nil {
			t.Fatalf("Dial: %v", err)
		}
		defer func() { _ = sess.CloseWithError(0, "") }()
		select {
		case <-sess.Context().Done():
		case <-time.After(2 * time.Second):
			t.Fatal("idle WebTransport session was not closed")
		}
	})
}
