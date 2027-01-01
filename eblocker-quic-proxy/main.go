package main

import (
	"context"
	"flag"
	"fmt"
	"log"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"
)

func envFlagEnabled(name string) bool {
	switch strings.ToLower(strings.TrimSpace(os.Getenv(name))) {
	case "1", "true", "yes", "on":
		return true
	default:
		return false
	}
}

func registerVerboseFlag(fs *flag.FlagSet) *bool {
	return fs.Bool("verbose", envFlagEnabled("EBLOCKER_QUIC_PROXY_VERBOSE"),
		"log each proxied request and accepted connection (default from EBLOCKER_QUIC_PROXY_VERBOSE=1)")
}

func main() {
	cfg := DefaultConfig()
	flag.StringVar(&cfg.ListenAddr, "listen", cfg.ListenAddr, "UDP address to listen on (wildcard uses dual-stack IPv4/IPv6)")
	flag.StringVar(&cfg.ICAPAddr, "icap", cfg.ICAPAddr, "local ICAP server address (host:port)")
	flag.StringVar(&cfg.CACertPath, "ca-cert", cfg.CACertPath, "eBlocker CA certificate (PEM)")
	flag.StringVar(&cfg.CAKeyPath, "ca-key", cfg.CAKeyPath, "eBlocker CA private key (PEM)")
	flag.BoolVar(&cfg.UpstreamInsecure, "upstream-insecure", cfg.UpstreamInsecure, "skip TLS verification for direct upstream HTTPS fallback")
	flag.StringVar(&cfg.UpstreamCAFile, "upstream-ca", cfg.UpstreamCAFile, "optional PEM CA bundle for direct upstream HTTPS fallback (system roots when empty)")
	flag.Int64Var(&cfg.MaxICAPBody, "max-icap-body", cfg.MaxICAPBody, "maximum request/ICAP body size in bytes buffered by the proxy")
	flag.DurationVar(&cfg.ReadTimeout, "read-timeout", cfg.ReadTimeout, "timeout for a complete ICAP REQMOD/RESPMOD exchange")
	flag.DurationVar(&cfg.UpstreamHeaderTimeout, "upstream-header-timeout", cfg.UpstreamHeaderTimeout, "timeout waiting for direct upstream response headers")
	flag.IntVar(&cfg.CertCacheSize, "cert-cache-size", cfg.CertCacheSize, "maximum number of dynamic leaf certificates cached per CA generation")
	flag.BoolVar(&cfg.EnableRESPMOD, "resmod", cfg.EnableRESPMOD, "run ICAP RESPMOD for bufferable HTML responses, download/document candidates and CONNECT handshake responses")
	flag.DurationVar(&cfg.TunnelIdleTimeout, "tunnel-idle-timeout", cfg.TunnelIdleTimeout, "idle timeout for WebSocket and WebTransport tunnels")
	flag.Int64Var(&cfg.MaxTunnelStreams, "max-tunnel-streams", cfg.MaxTunnelStreams, "maximum concurrent relayed WebTransport streams per tunnel")
	flag.IntVar(&cfg.MaxTunnelDatagramSize, "max-tunnel-datagram-size", cfg.MaxTunnelDatagramSize, "maximum relayed WebTransport datagram payload size in bytes")
	deviceEventsSocket := flag.String("device-events-socket",
		envDefault("EBLOCKER_DEVICE_EVENTS_SOCKET", defaultDeviceEventsSocket),
		"local Unix socket for metadata-only DEVICE_ANALYSIS events (empty disables)")
	deviceEventsState := flag.String("device-events-state",
		envDefault("EBLOCKER_DEVICE_EVENTS_STATE", defaultDeviceEventsState),
		"active-run registration file read before emitting device analysis events")
	verbose := registerVerboseFlag(flag.CommandLine)
	flag.Parse()
	if flag.NArg() != 0 {
		fmt.Fprintf(os.Stderr, "unexpected arguments: %v\n", flag.Args())
		os.Exit(2)
	}
	cfg.Verbose = *verbose

	cfg.Logger = log.New(os.Stderr, "eblocker-quic-proxy: ", log.LstdFlags|log.LUTC)
	events := newDeviceEventSink("quic-proxy", *deviceEventsSocket, *deviceEventsState)
	defer events.Close()
	cfg.deviceEvents = events
	proxy, err := NewProxy(cfg)
	if err != nil {
		cfg.Logger.Printf("startup failed: %v", err)
		os.Exit(1)
	}
	addr, err := proxy.Listen()
	if err != nil {
		cfg.Logger.Printf("startup failed: %v", err)
		os.Exit(1)
	}
	cfg.Logger.Printf("listening on udp %s (icap=%s, resmod=%t)", addr, cfg.ICAPAddr, cfg.EnableRESPMOD)

	serveErr := make(chan error, 1)
	go func() { serveErr <- proxy.Serve() }()
	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	select {
	case err := <-serveErr:
		if err != nil {
			cfg.Logger.Printf("server error: %v", err)
			os.Exit(1)
		}
	case sig := <-sigCh:
		cfg.Logger.Printf("received signal %s, shutting down", sig)
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := proxy.Shutdown(ctx); err != nil {
			cfg.Logger.Printf("shutdown failed: %v", err)
		}
		if err := <-serveErr; err != nil {
			cfg.Logger.Printf("server error during shutdown: %v", err)
			os.Exit(1)
		}
	}
}
