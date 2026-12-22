package main

import (
	"context"
	"io"
	"log"
	"net"
	"testing"
	"time"
)

func TestWildcardUDPListenerIsDualStack(t *testing.T) {
	// Skip only if the host has no IPv6 loopback at all; the wildcard socket
	// itself must accept both address families on Linux.
	if ln, err := net.Listen("tcp6", "[::1]:0"); err != nil {
		t.Skipf("IPv6 loopback unavailable: %v", err)
	} else {
		_ = ln.Close()
	}
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "Dualstack CA")
	cfg := DefaultConfig()
	cfg.ListenAddr = ":0"
	cfg.ICAPAddr = "127.0.0.1:1"
	cfg.CACertPath = ca.certFile
	cfg.CAKeyPath = ca.keyFile
	cfg.UpstreamRootCAs = ca.pool(t)
	cfg.Logger = log.New(io.Discard, "", 0)
	proxy, err := NewProxy(cfg)
	if err != nil {
		t.Fatalf("NewProxy: %v", err)
	}
	addr, err := proxy.Listen()
	if err != nil {
		t.Fatalf("Listen: %v", err)
	}
	t.Cleanup(func() {
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		defer cancel()
		_ = proxy.Shutdown(ctx)
	})
	udpAddr, ok := addr.(*net.UDPAddr)
	if !ok || udpAddr.Port == 0 {
		t.Fatalf("unexpected listen address %v", addr)
	}
	targets := []struct {
		network string
		ip      net.IP
	}{
		{"udp4", net.IPv4(127, 0, 0, 1)},
		{"udp6", net.IPv6loopback},
	}
	for _, target := range targets {
		conn, err := net.DialUDP(target.network, nil, &net.UDPAddr{IP: target.ip, Port: udpAddr.Port})
		if err != nil {
			t.Fatalf("dial %s wildcard socket: %v", target.network, err)
		}
		if _, err := conn.Write([]byte("probe")); err != nil {
			_ = conn.Close()
			t.Fatalf("write %s wildcard socket: %v", target.network, err)
		}
		_ = conn.Close()
	}
}
