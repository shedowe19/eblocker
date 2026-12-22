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
	"sync"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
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
	Logger                *log.Logger

	// UpstreamDialContext is an optional test/deployment hook. When nil, the
	// standard net.Dialer is used (normal DNS resolution).
	UpstreamDialContext func(ctx context.Context, network, addr string) (net.Conn, error)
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
	}
}

// Proxy is the transparent HTTP/3-to-ICAP proxy.
type Proxy struct {
	cfg      Config
	auth     *CertAuthority
	icap     *ICAPClient
	upstream *http.Transport
	logger   *log.Logger
	server   *http3.Server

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
	p := &Proxy{
		cfg:      cfg,
		auth:     auth,
		icap:     NewICAPClient(cfg.ICAPAddr, cfg.ReadTimeout, cfg.MaxICAPBody),
		upstream: upstream,
		logger:   logger,
	}
	// http3.Server + ConfigureTLSConfig + Serve(net.PacketConn) pattern verified
	// against quic-go v0.61.0 docs:
	// https://github.com/quic-go/docs/blob/master/content/docs/http3/server.md
	p.server = &http3.Server{
		Handler:         p,
		MaxHeaderBytes:  64 << 10,
		IdleTimeout:     60 * time.Second,
		EnableDatagrams: false,
		TLSConfig: &tls.Config{
			MinVersion:         tls.VersionTLS13,
			GetConfigForClient: p.getConfigForClient,
		},
		QUICConfig: &quic.Config{
			HandshakeIdleTimeout: 5 * time.Second,
			MaxIdleTimeout:       30 * time.Second,
			Allow0RTT:            false,
			EnableDatagrams:      false,
		},
	}
	return p, nil
}

func (p *Proxy) getConfigForClient(ch *tls.ClientHelloInfo) (*tls.Config, error) {
	sni, err := validateClientHelloSNI(ch)
	if err != nil {
		return nil, fmt.Errorf("rejecting QUIC connection: %w", err)
	}
	cert, err := p.auth.LeafForSNI(sni)
	if err != nil {
		return nil, fmt.Errorf("issuing certificate for SNI: %w", err)
	}
	return &tls.Config{
		MinVersion:   tls.VersionTLS13,
		Certificates: []tls.Certificate{cert},
		NextProtos:   []string{"h3"},
	}, nil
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
	err := p.server.Serve(conn)
	if errors.Is(err, http.ErrServerClosed) {
		return nil
	}
	return err
}

// Shutdown gracefully stops HTTP/3 connections and closes the UDP socket.
func (p *Proxy) Shutdown(ctx context.Context) error {
	serverErr := p.server.Shutdown(ctx)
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
