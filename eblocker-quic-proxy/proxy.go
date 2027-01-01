package main

import (
	"context"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"strings"
	"sync"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
	"github.com/quic-go/webtransport-go"
)

// Config contains all runtime settings of the eblocker-quic-proxy daemon.
type Config struct {
	ListenAddr            string
	ICAPAddr              string
	CACertPath            string
	CAKeyPath             string
	UpstreamInsecure      bool
	UpstreamCAFile        string
	UpstreamRootCAs       *x509.CertPool
	MaxICAPBody           int64
	ReadTimeout           time.Duration
	UpstreamHeaderTimeout time.Duration
	CertCacheSize         int
	EnableRESPMOD         bool
	TunnelIdleTimeout     time.Duration
	MaxTunnelStreams      int64
	MaxTunnelDatagramSize int
	StrictStatePath       string
	Verbose               bool
	Logger                *log.Logger

	// deviceEvents is an optional metadata-only local event sink for
	// DEVICE_ANALYSIS capture (P4.2). Nil keeps the sink inert.
	deviceEvents *deviceEventSink

	// UpstreamDialContext is an optional test/deployment hook. When nil, the
	// standard net.Dialer is used (normal DNS resolution).
	UpstreamDialContext func(ctx context.Context, network, addr string) (net.Conn, error)

	// UpstreamQUICDial is an optional test/deployment hook for upstream
	// WebTransport QUIC connections. When nil, quic.DialAddrEarly is used.
	UpstreamQUICDial func(ctx context.Context, addr string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error)
}

func DefaultConfig() Config {
	return Config{
		ListenAddr:            ":3140",
		ICAPAddr:              "127.0.0.1:1344",
		CACertPath:            "/opt/eblocker-icap/keys/ssl/eblocker.cert",
		CAKeyPath:             "/opt/eblocker-icap/keys/ssl/eblocker.key",
		UpstreamInsecure:      false,
		UpstreamCAFile:        "",
		MaxICAPBody:           16 << 20,
		ReadTimeout:           30 * time.Second,
		UpstreamHeaderTimeout: 30 * time.Second,
		CertCacheSize:         1024,
		EnableRESPMOD:         true,
		TunnelIdleTimeout:     2 * time.Minute,
		MaxTunnelStreams:      64,
		MaxTunnelDatagramSize: 1200,
		StrictStatePath:       defaultStrictStatePath,
	}
}

// Proxy is the transparent HTTP/3-to-ICAP proxy.
type Proxy struct {
	cfg         Config
	auth        *CertAuthority
	icap        *ICAPClient
	upstream    *http.Transport
	logger      *log.Logger
	server      *http3.Server
	wtServer    *webtransport.Server
	echKeys     *echKeyCache
	rejectLog   *rateLimitedLog
	quicDial    func(ctx context.Context, addr string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error)
	events      *deviceEventSink
	strictState *strictStateCache

	tlsRejectMu   sync.Mutex
	tlsRejections map[string]time.Time

	mu   sync.Mutex
	conn net.PacketConn
}

func NewProxy(cfg Config) (*Proxy, error) {
	if cfg.ListenAddr == "" {
		cfg.ListenAddr = ":3140"
	}
	if cfg.ICAPAddr == "" {
		cfg.ICAPAddr = "127.0.0.1:1344"
	}
	if cfg.MaxICAPBody <= 0 {
		cfg.MaxICAPBody = defaultMaxICAPBody
	}
	if cfg.ReadTimeout <= 0 {
		cfg.ReadTimeout = defaultICAPTimeout
	}
	if cfg.UpstreamHeaderTimeout <= 0 {
		cfg.UpstreamHeaderTimeout = 30 * time.Second
	}
	if cfg.CertCacheSize <= 0 {
		cfg.CertCacheSize = 1024
	}
	if cfg.TunnelIdleTimeout <= 0 {
		cfg.TunnelIdleTimeout = 2 * time.Minute
	}
	if cfg.MaxTunnelStreams <= 0 {
		cfg.MaxTunnelStreams = 64
	}
	if cfg.MaxTunnelDatagramSize <= 0 {
		cfg.MaxTunnelDatagramSize = 1200
	}
	if err := validateICAPAddr(cfg.ICAPAddr); err != nil {
		return nil, err
	}
	if cfg.CACertPath == "" || cfg.CAKeyPath == "" {
		return nil, fmt.Errorf("CA certificate and key paths are required")
	}
	auth, err := NewCertAuthority(cfg.CACertPath, cfg.CAKeyPath, cfg.CertCacheSize)
	if err != nil {
		return nil, fmt.Errorf("load eBlocker CA: %w", err)
	}

	var rootCAs *x509.CertPool
	if cfg.UpstreamRootCAs != nil {
		rootCAs = cfg.UpstreamRootCAs
	} else if cfg.UpstreamCAFile != "" {
		pemData, err := os.ReadFile(cfg.UpstreamCAFile)
		if err != nil {
			return nil, fmt.Errorf("read upstream CA file: %w", err)
		}
		rootCAs = x509.NewCertPool()
		if !rootCAs.AppendCertsFromPEM(pemData) {
			return nil, fmt.Errorf("upstream CA file contains no certificates")
		}
	}
	tlsCfg := &tls.Config{
		MinVersion:         tls.VersionTLS12,
		InsecureSkipVerify: cfg.UpstreamInsecure,
		RootCAs:            rootCAs,
	}
	dialContext := cfg.UpstreamDialContext
	if dialContext == nil {
		dialer := &net.Dialer{Timeout: 10 * time.Second, KeepAlive: 30 * time.Second}
		dialContext = dialer.DialContext
	}
	upstream := &http.Transport{
		Proxy:                 nil,
		DialContext:           dialContext,
		ForceAttemptHTTP2:     true,
		DisableCompression:    true,
		MaxIdleConns:          256,
		MaxIdleConnsPerHost:   32,
		IdleConnTimeout:       90 * time.Second,
		TLSHandshakeTimeout:   10 * time.Second,
		ResponseHeaderTimeout: cfg.UpstreamHeaderTimeout,
		ExpectContinueTimeout: time.Second,
		TLSClientConfig:       tlsCfg,
	}

	logger := cfg.Logger
	if logger == nil {
		logger = log.New(io.Discard, "", 0)
	}
	quicDial := cfg.UpstreamQUICDial
	if quicDial == nil {
		quicDial = func(ctx context.Context, addr string, tlsCfg *tls.Config, quicCfg *quic.Config) (*quic.Conn, error) {
			return quic.DialAddrEarly(ctx, addr, tlsCfg, quicCfg)
		}
	}
	p := &Proxy{
		cfg:      cfg,
		auth:     auth,
		icap:     NewICAPClient(cfg.ICAPAddr, cfg.ReadTimeout, cfg.MaxICAPBody),
		upstream: upstream,
		logger:   logger,
		echKeys:  newECHKeyCache(256, echDefaultCacheTTL),
		quicDial: quicDial,
		events:   cfg.deviceEvents,
	}
	p.rejectLog = newRateLimitedLog(30*time.Second, p.logf)
	p.strictState = newStrictStateCache(cfg.StrictStatePath)
	// http3.Server + ConfigureTLSConfig + webtransport.Server pattern
	// verified against quic-go v0.61.0 / webtransport-go v0.12.0 docs:
	// https://github.com/quic-go/docs/blob/master/content/docs/http3/server.md
	// https://github.com/quic-go/docs/blob/master/content/docs/webtransport/server.md
	//
	// Allow0RTT is enabled only at the QUIC layer: early-data HTTP requests
	// are rejected with 425 Too Early in ServeHTTP before ICAP or upstream
	// side effects. Datagrams and WebTransport are negotiated via the
	// webtransport.Server wrapper.
	p.server = &http3.Server{
		Handler:         p,
		ConnContext:     p.connContext,
		MaxHeaderBytes:  64 << 10,
		IdleTimeout:     60 * time.Second,
		EnableDatagrams: true,
		TLSConfig: http3.ConfigureTLSConfig(&tls.Config{
			MinVersion:                  tls.VersionTLS13,
			GetConfigForClient:          p.getConfigForClient,
			GetEncryptedClientHelloKeys: p.getEncryptedClientHelloKeys,
		}),
		QUICConfig: &quic.Config{
			HandshakeIdleTimeout:             5 * time.Second,
			MaxIdleTimeout:                   30 * time.Second,
			Allow0RTT:                        true,
			EnableDatagrams:                  true,
			EnableStreamResetPartialDelivery: true,
			MaxIncomingStreams:               256,
			MaxIncomingUniStreams:            256,
		},
	}
	p.wtServer = &webtransport.Server{
		H3: p.server,
		Config: &webtransport.Config{
			MaxIncomingStreams:    cfg.MaxTunnelStreams,
			MaxIncomingUniStreams: cfg.MaxTunnelStreams,
			MaxIncomingData:       16 << 20,
		},
		// The upstream endpoint decides whether a cross-origin WebTransport
		// session is acceptable; the proxy must not block legitimate
		// cross-origin sessions with a same-origin default policy.
		CheckOrigin: func(*http.Request) bool { return true },
	}
	return p, nil
}

func (p *Proxy) connContext(ctx context.Context, conn *quic.Conn) context.Context {
	if p.events == nil || conn == nil {
		return ctx
	}
	go p.recordQuicTLSHandshake(conn)
	return ctx
}

const tlsRejectionDedupeWindow = 5 * time.Second

func (p *Proxy) noteTLSRejection(ch *tls.ClientHelloInfo) {
	if ch == nil || ch.Conn == nil || ch.Conn.RemoteAddr() == nil {
		return
	}
	key := ch.Conn.RemoteAddr().String()
	now := time.Now()
	p.tlsRejectMu.Lock()
	defer p.tlsRejectMu.Unlock()
	if p.tlsRejections == nil {
		p.tlsRejections = make(map[string]time.Time)
	}
	for k, at := range p.tlsRejections {
		if now.Sub(at) > tlsRejectionDedupeWindow {
			delete(p.tlsRejections, k)
		}
	}
	if len(p.tlsRejections) >= 256 {
		var oldestKey string
		var oldest time.Time
		for k, at := range p.tlsRejections {
			if oldestKey == "" || at.Before(oldest) {
				oldestKey, oldest = k, at
			}
		}
		if oldestKey != "" {
			delete(p.tlsRejections, oldestKey)
		}
	}
	p.tlsRejections[key] = now
}

// takeTLSRejection reports whether a ClientHello rejection decision was already
// emitted for this connection address and consumes the marker so the
// ConnContext close path does not emit a duplicate failed TLS_HANDSHAKE event.
func (p *Proxy) takeTLSRejection(remoteAddr string) bool {
	now := time.Now()
	p.tlsRejectMu.Lock()
	defer p.tlsRejectMu.Unlock()
	if p.tlsRejections == nil {
		return false
	}
	at, ok := p.tlsRejections[remoteAddr]
	if !ok {
		return false
	}
	delete(p.tlsRejections, remoteAddr)
	return now.Sub(at) <= tlsRejectionDedupeWindow
}

func (p *Proxy) recordQuicTLSHandshake(conn *quic.Conn) {
	remote := conn.RemoteAddr().String()
	clientIP, err := clientIPFromRemoteAddr(remote)
	if err != nil {
		return
	}
	select {
	case <-conn.HandshakeComplete():
		p.takeTLSRejection(remote)
		p.emitTLSHandshake(clientIP, conn.ConnectionState().TLS.ServerName, "quic", "ok", nil)
	case <-conn.Context().Done():
		select {
		case <-conn.HandshakeComplete():
			p.takeTLSRejection(remote)
			p.emitTLSHandshake(clientIP, conn.ConnectionState().TLS.ServerName, "quic", "ok", nil)
		default:
			if p.takeTLSRejection(remote) {
				return
			}
			p.emitTLSHandshake(clientIP, "", "quic", "failed", nil)
		}
	}
}

func (p *Proxy) emitTLSHandshake(clientIP, domain, transport, decision string, latencyMs *int64) {
	if p == nil || p.events == nil || clientIP == "" {
		return
	}
	p.events.RecordEvent(clientIP, "TLS_HANDSHAKE", domain, 443, transport, latencyMs, decision)
}

func (p *Proxy) emitQuic(clientIP, domain, decision string, latencyMs *int64) {
	if p == nil || p.events == nil || clientIP == "" {
		return
	}
	p.events.RecordEvent(clientIP, "QUIC", domain, 443, "quic", latencyMs, decision)
}

func latencySince(started time.Time) *int64 {
	ms := time.Since(started).Milliseconds()
	return &ms
}

func (p *Proxy) getEncryptedClientHelloKeys(ch *tls.ClientHelloInfo) ([]tls.EncryptedClientHelloKey, error) {
	if ch == nil {
		return []tls.EncryptedClientHelloKey{}, nil
	}
	keys, err := p.echKeys.keysForServerName(ch.ServerName)
	if err != nil {
		// Missing or invalid outer SNI: return no key; a later handshake
		// rejection rejects the connection without exposing retry configs.
		return []tls.EncryptedClientHelloKey{}, nil
	}
	return keys, nil
}

func (p *Proxy) getConfigForClient(ch *tls.ClientHelloInfo) (*tls.Config, error) {
	if p.strictState != nil {
		clientIP, rawHost := clientHelloAttribution(ch)
		if clientIP != "" && p.strictState.IsStrictClientIP(clientIP) {
			if p.rejectLog != nil {
				p.rejectLog.logReject("strict_tor", "strict Tor mode client rejected")
			}
			p.noteTLSRejection(ch)
			p.emitTLSHandshake(clientIP, rawHost, "quic", "blocked", nil)
			return nil, fmt.Errorf("rejecting QUIC connection: strict Tor mode")
		}
	}
	sni, err := validateClientHelloSNI(ch)
	if err != nil {
		detail := err.Error()
		category := "invalid_sni"
		switch {
		case strings.Contains(detail, "missing SNI"):
			category = "missing_sni"
		case strings.Contains(detail, "encrypted ClientHello"):
			category = "legacy_ech"
		}
		p.rejectLog.logReject(category, detail)
		p.noteTLSRejection(ch)
		clientIP, rawHost := clientHelloAttribution(ch)
		p.emitTLSHandshake(clientIP, rawHost, "quic", "blocked", nil)
		return nil, fmt.Errorf("rejecting QUIC connection: %w", err)
	}
	cert, err := p.auth.LeafForSNI(sni)
	if err != nil {
		p.rejectLog.logReject("certificate", "cannot issue leaf certificate for requested SNI")
		p.noteTLSRejection(ch)
		clientIP, _ := clientHelloAttribution(ch)
		p.emitTLSHandshake(clientIP, sni, "quic", "failed", nil)
		return nil, fmt.Errorf("issuing certificate for SNI: %w", err)
	}
	p.verbosef("connection sni=%s", sni)
	return &tls.Config{
		MinVersion:                  tls.VersionTLS13,
		Certificates:                []tls.Certificate{cert},
		NextProtos:                  []string{"h3"},
		GetEncryptedClientHelloKeys: p.getEncryptedClientHelloKeys,
	}, nil
}

func clientHelloAttribution(ch *tls.ClientHelloInfo) (string, string) {
	if ch == nil {
		return "", ""
	}
	host := sanitizeSinkHost(ch.ServerName)
	if ch.Conn == nil {
		return "", host
	}
	clientIP, err := clientIPFromRemoteAddr(ch.Conn.RemoteAddr().String())
	if err != nil {
		return "", host
	}
	return clientIP, host
}

// Listen binds the configured UDP address (dual-stack for wildcard :3140 on
// Linux) and returns the actual local address.
func (p *Proxy) Listen() (net.Addr, error) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.conn != nil {
		return p.conn.LocalAddr(), nil
	}
	conn, err := net.ListenPacket("udp", p.cfg.ListenAddr)
	if err != nil {
		return nil, fmt.Errorf("listen UDP %s: %w", p.cfg.ListenAddr, err)
	}
	p.conn = conn
	return conn.LocalAddr(), nil
}

func (p *Proxy) Addr() net.Addr {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.conn == nil {
		return nil
	}
	return p.conn.LocalAddr()
}

// Serve blocks serving HTTP/3 on the packet connection created by Listen.
func (p *Proxy) Serve() error {
	p.mu.Lock()
	conn := p.conn
	p.mu.Unlock()
	if conn == nil {
		return fmt.Errorf("proxy is not listening; call Listen first")
	}
	err := p.wtServer.Serve(conn)
	if errors.Is(err, http.ErrServerClosed) || errors.Is(err, quic.ErrServerClosed) || errors.Is(err, context.Canceled) {
		return nil
	}
	return err
}

// Shutdown stops HTTP/3/WebTransport connections and closes the UDP socket.
func (p *Proxy) Shutdown(ctx context.Context) error {
	serverErr := p.wtServer.Close()
	p.mu.Lock()
	conn := p.conn
	p.conn = nil
	p.mu.Unlock()
	var closeErr error
	if conn != nil {
		closeErr = conn.Close()
	}
	p.upstream.CloseIdleConnections()
	return errors.Join(serverErr, closeErr)
}
