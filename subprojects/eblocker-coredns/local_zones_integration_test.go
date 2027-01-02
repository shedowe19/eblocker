package main

import (
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coredns/caddy"
	"github.com/coredns/coredns/core/dnsserver"
	"github.com/miekg/dns"
)

type controlledResolver struct {
	addr     string
	udpCount atomic.Int64
	tcpCount atomic.Int64
	udpConn  net.PacketConn
	tcpLn    net.Listener
	udpSrv   *dns.Server
	tcpSrv   *dns.Server
}

func startControlledResolver(t *testing.T, udpHandler, tcpHandler dns.HandlerFunc) *controlledResolver {
	t.Helper()
	cr := &controlledResolver{}
	var udpConn net.PacketConn
	var tcpLn net.Listener
	var err error
	for i := 0; i < 8; i++ {
		udpConn, err = net.ListenPacket("udp4", "127.0.0.1:0")
		if err != nil {
			t.Fatalf("could not listen udp: %v", err)
		}
		port := udpConn.LocalAddr().(*net.UDPAddr).Port
		if tcpHandler != nil {
			tcpLn, err = net.Listen("tcp4", net.JoinHostPort("127.0.0.1", strconv.Itoa(port)))
			if err != nil {
				_ = udpConn.Close()
				continue
			}
		}
		cr.addr = net.JoinHostPort("127.0.0.1", strconv.Itoa(port))
		break
	}
	if cr.addr == "" {
		t.Fatalf("could not allocate controlled resolver sockets")
	}
	cr.udpConn = udpConn
	cr.tcpLn = tcpLn
	udp := dns.HandlerFunc(func(w dns.ResponseWriter, r *dns.Msg) {
		cr.udpCount.Add(1)
		if udpHandler != nil {
			udpHandler(w, r)
		}
	})
	cr.udpSrv = &dns.Server{PacketConn: udpConn, Handler: udp}
	started := make(chan struct{})
	cr.udpSrv.NotifyStartedFunc = func() { close(started) }
	go func() { _ = cr.udpSrv.ActivateAndServe() }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		t.Fatalf("controlled udp resolver did not start")
	}
	if tcpHandler != nil {
		tcp := dns.HandlerFunc(func(w dns.ResponseWriter, r *dns.Msg) {
			cr.tcpCount.Add(1)
			tcpHandler(w, r)
		})
		cr.tcpSrv = &dns.Server{Listener: tcpLn, Handler: tcp}
		startedTCP := make(chan struct{})
		cr.tcpSrv.NotifyStartedFunc = func() { close(startedTCP) }
		go func() { _ = cr.tcpSrv.ActivateAndServe() }()
		select {
		case <-startedTCP:
		case <-time.After(3 * time.Second):
			t.Fatalf("controlled tcp resolver did not start")
		}
	}
	t.Cleanup(func() {
		_ = cr.udpSrv.Shutdown()
		_ = cr.udpConn.Close()
		if cr.tcpSrv != nil {
			_ = cr.tcpSrv.Shutdown()
			_ = cr.tcpLn.Close()
		}
	})
	return cr
}

func resolverHostPort(t *testing.T, addr string) (string, uint16) {
	t.Helper()
	host, portString, err := net.SplitHostPort(addr)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(portString)
	if err != nil {
		t.Fatal(err)
	}
	return host, uint16(port)
}

func newLocalZoneTestCorefile(t *testing.T, dir string, config DnsServerConfig, hostsContent string, port int, filterAddr string) []byte {
	t.Helper()
	hostsFile := filepath.Join(dir, "hosts")
	if err := os.WriteFile(hostsFile, []byte(hostsContent), 0644); err != nil {
		t.Fatalf("could not write hosts: %v", err)
	}
	content, err := generateCorefile(hostsFile, config)
	if err != nil {
		t.Fatalf("could not generate Corefile: %v", err)
	}
	content = strings.ReplaceAll(content, ".:5300", fmt.Sprintf(".:%d", port))
	if filterAddr != "" {
		content = strings.ReplaceAll(content, "localhost:7777", filterAddr)
	}
	return []byte(content)
}

// freeTestPorts reserves distinct ports that are free for both TCP and UDP on
// all interfaces, then releases them for CoreDNS to bind. CoreDNS listens on
// both protocols, so probing only UDP (or only loopback) races with concurrent
// test packages and other processes. Because the probe sockets are closed
// before CoreDNS binds, callers must use startCoreDNSWithRetry to handle a
// concurrent grab of a port.
func freeTestPorts(t *testing.T, count int) []int {
	t.Helper()
	type reservation struct {
		packet   net.PacketConn
		listener net.Listener
	}
	reservations := make([]reservation, 0, count)
	ports := make([]int, 0, count)
	defer func() {
		for _, r := range reservations {
			_ = r.listener.Close()
			_ = r.packet.Close()
		}
	}()
	for attempts := 0; len(ports) < count; attempts++ {
		if attempts >= 1000 {
			t.Fatalf("could not reserve %d free TCP/UDP ports", count)
		}
		packet, err := net.ListenPacket("udp", ":0")
		if err != nil {
			t.Fatalf("could not reserve free UDP port: %v", err)
		}
		port := packet.LocalAddr().(*net.UDPAddr).Port
		listener, err := net.Listen("tcp", fmt.Sprintf(":%d", port))
		if err != nil {
			_ = packet.Close()
			continue
		}
		reservations = append(reservations, reservation{packet: packet, listener: listener})
		ports = append(ports, port)
	}
	return ports
}

func describeStartedCoreDNS(t *testing.T, instance *caddy.Instance) (string, int) {
	t.Helper()
	servers := instance.Servers()
	if len(servers) == 0 || servers[0].LocalAddr() == nil {
		_ = instance.Stop()
		t.Fatalf("CoreDNS did not open a listener")
	}
	addr := servers[0].LocalAddr().String()
	_, portString, err := net.SplitHostPort(addr)
	if err != nil {
		_ = instance.Stop()
		t.Fatalf("unexpected listener address %q: %v", addr, err)
	}
	port, err := strconv.Atoi(portString)
	if err != nil {
		_ = instance.Stop()
		t.Fatalf("unexpected listener port %q: %v", portString, err)
	}
	t.Cleanup(func() {
		_ = instance.Stop()
	})
	return net.JoinHostPort("127.0.0.1", portString), port
}

func startCoreDNSWithRetry(t *testing.T, portCount int, build func(ports []int) []byte) (*caddy.Instance, string, int) {
	t.Helper()
	caddy.Quiet = true
	dnsserver.Quiet = true
	const maxAttempts = 20
	var lastErr error
	var lastContents []byte
	for attempt := 0; attempt < maxAttempts; attempt++ {
		ports := freeTestPorts(t, portCount)
		contents := build(ports)
		instance, err := caddy.Start(&testCorefileInput{contents: contents})
		if err == nil {
			server, port := describeStartedCoreDNS(t, instance)
			return instance, server, port
		}
		lastErr = err
		lastContents = contents
		if instance != nil {
			_ = instance.Stop()
		}
		if !strings.Contains(err.Error(), "address already in use") {
			t.Fatalf("could not start CoreDNS: %v\n%s", err, contents)
		}
	}
	t.Fatalf("could not start CoreDNS after %d attempts due to port collisions: %v\n%s", maxAttempts, lastErr, lastContents)
	return nil, "", 0
}

func startLocalZoneTestCoreDNS(t *testing.T, dir string, config DnsServerConfig, hostsContent, filterAddr string) (*caddy.Instance, string, int) {
	t.Helper()
	return startCoreDNSWithRetry(t, 1, func(ports []int) []byte {
		return newLocalZoneTestCorefile(t, dir, config, hostsContent, ports[0], filterAddr)
	})
}

func queryDNS(t *testing.T, server, name string, qtype uint16, tcp bool, edns bool) *dns.Msg {
	t.Helper()
	req := new(dns.Msg)
	req.SetQuestion(dns.Fqdn(name), qtype)
	req.RecursionDesired = true
	if edns {
		req.SetEdns0(4096, false)
	}
	client := &dns.Client{Net: "udp", Timeout: 6 * time.Second}
	if tcp {
		client.Net = "tcp"
	}
	resp, _, err := client.Exchange(req, server)
	if err != nil {
		t.Fatalf("DNS query %s %s failed: %v", name, dns.TypeToString[qtype], err)
	}
	if resp == nil {
		t.Fatalf("DNS query %s %s returned nil response", name, dns.TypeToString[qtype])
	}
	return resp
}

func basicZoneConfigForAddr(externalAddr string) (string, uint16) {
	host, portString, _ := net.SplitHostPort(externalAddr)
	port, _ := strconv.Atoi(portString)
	return host, uint16(port)
}

func TestLocalZoneIntegrationRoutesOnlyLocalNamesAndPreservesAnswers(t *testing.T) {
	local := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		q := r.Question[0]
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.AuthenticatedData = true
		name := strings.ToLower(q.Name)
		switch name {
		case "device.fritz.box.":
			switch q.Qtype {
			case dns.TypeA:
				resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 10}, A: net.ParseIP("192.168.1.50").To4()}}
			case dns.TypeAAAA:
				resp.Answer = []dns.RR{&dns.AAAA{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeAAAA, Class: dns.ClassINET, Ttl: 10}, AAAA: net.ParseIP("fd00::50")}}
			}
		case "missing.fritz.box.":
			resp.Rcode = dns.RcodeNameError
			resp.Ns = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: "fritz.box.", Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 60}, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Minttl: 60}}
		case "v6only.fritz.box.":
			if q.Qtype == dns.TypeA {
				resp.Ns = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: "fritz.box.", Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 60}, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Minttl: 60}}
			} else if q.Qtype == dns.TypeAAAA {
				resp.Answer = []dns.RR{&dns.AAAA{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeAAAA, Class: dns.ClassINET, Ttl: 60}, AAAA: net.ParseIP("fd00::60")}}
			}
		case "alias.fritz.box.":
			if q.Qtype == dns.TypeA {
				resp.Answer = []dns.RR{
					&dns.CNAME{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30}, Target: "external.example."},
					&dns.A{Hdr: dns.RR_Header{Name: "external.example.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("10.9.9.9").To4()},
				}
			}
		}
		_ = w.WriteMsg(resp)
	}, nil)

	var leakCount atomic.Int64
	external := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		q := r.Question[0]
		name := strings.ToLower(q.Name)
		if strings.HasSuffix(name, ".fritz.box.") || name == "fritz.box." {
			leakCount.Add(1)
		}
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.AuthenticatedData = true
		switch name {
		case "external.example.":
			resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 20}, A: net.ParseIP("203.0.113.5").To4()}}
		case "similar.example.", "fritz.box.example.org.":
			resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 20}, A: net.ParseIP("203.0.113.9").To4()}}
		default:
			resp.Rcode = dns.RcodeNameError
		}
		_ = w.WriteMsg(resp)
	}, nil)

	host, port := basicZoneConfigForAddr(external.addr)
	_ = host
	config := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: port}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
		LocalDnsRecords: []LocalDnsRecord{{
			Name:      "local.fritz.box",
			IpAddress: parseIP("192.168.1.99"),
		}},
		LocalDnsZones: []LocalDnsZone{{
			Enabled:       true,
			Zone:          "fritz.box",
			TargetAddress: "127.0.0.1",
			Port:          localPortOf(t, local.addr),
		}},
	}
	dir := t.TempDir()
	_, server, _ := startLocalZoneTestCoreDNS(t, dir, config, generateHostsFile(config.LocalDnsRecords), "")

	// Local zone A/AAAA answers come from local resolver; AD bit is cleared.
	resp := queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.50" {
		t.Fatalf("unexpected local A answer: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if resp.AuthenticatedData {
		t.Fatal("AD bit must be cleared for local zone answers")
	}
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeAAAA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.AAAA).AAAA.String() != "fd00::50" {
		t.Fatalf("unexpected local AAAA answer: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	// Second query is served from local cache.
	beforeLocal := local.udpCount.Load()
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || local.udpCount.Load() != beforeLocal {
		t.Fatalf("expected cached local answer, upstream count changed %d -> %d", beforeLocal, local.udpCount.Load())
	}

	// Exact local host record keeps precedence over the local zone.
	resp = queryDNS(t, server, "local.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.99" {
		t.Fatalf("local host record lost precedence: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if local.udpCount.Load() != beforeLocal {
		t.Fatalf("exact local host was forwarded to local resolver")
	}

	// NXDOMAIN/NODATA are preserved and never leaked.
	resp = queryDNS(t, server, "missing.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeNameError {
		t.Fatalf("expected NXDOMAIN, got %s", dns.RcodeToString[resp.Rcode])
	}
	resp = queryDNS(t, server, "v6only.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 0 {
		t.Fatalf("expected NODATA without synthetic A, got rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	resp = queryDNS(t, server, "v6only.fritz.box.", dns.TypeAAAA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
		t.Fatalf("expected AAAA answer, got rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if leakCount.Load() != 0 {
		t.Fatalf("local names leaked to external resolver: %d queries", leakCount.Load())
	}

	// Similar and external names still use the global resolver and unchanged pipeline.
	resp = queryDNS(t, server, "similar.example.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "203.0.113.9" {
		t.Fatalf("similar domain not resolved externally: %v", resp.Answer)
	}
	resp = queryDNS(t, server, "fritz.box.example.org.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "203.0.113.9" {
		t.Fatalf("similar suffix domain not resolved externally: %v", resp.Answer)
	}

	// External CNAME target is re-resolved through the regular pipeline.
	resp = queryDNS(t, server, "alias.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 2 {
		t.Fatalf("unexpected CNAME answer: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if got := resp.Answer[1].(*dns.A).A.String(); got != "203.0.113.5" {
		t.Fatalf("external CNAME target was not resolved through pipeline: got %s", got)
	}
	if resp.AuthenticatedData {
		t.Fatal("AD bit must be cleared for merged local CNAME response")
	}
	if leakCount.Load() != 0 {
		t.Fatalf("local names leaked to external resolver: %d queries", leakCount.Load())
	}
}

func localPortOf(t *testing.T, addr string) int {
	t.Helper()
	_, portString, err := net.SplitHostPort(addr)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(portString)
	if err != nil {
		t.Fatal(err)
	}
	return port
}

func TestLocalZoneTimeoutSERVFAILWithoutLeakAndServerStaysOperational(t *testing.T) {
	dropping := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {}, nil)
	external := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		if r.Question[0].Qtype == dns.TypeA {
			resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("203.0.113.20").To4()}}
		}
		_ = w.WriteMsg(resp)
	}, nil)
	_, port := basicZoneConfigForAddr(external.addr)
	config := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: port}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
		LocalDnsZones: []LocalDnsZone{{
			Enabled:       true,
			Zone:          "fritz.box",
			TargetAddress: "127.0.0.1",
			Port:          localPortOf(t, dropping.addr),
		}},
	}
	dir := t.TempDir()
	_, server, _ := startLocalZoneTestCoreDNS(t, dir, config, "", "")

	start := time.Now()
	resp := queryDNS(t, server, "dead.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeServerFailure {
		t.Fatalf("expected SERVFAIL on timeout, got %s", dns.RcodeToString[resp.Rcode])
	}
	if elapsed := time.Since(start); elapsed > 5*time.Second {
		t.Fatalf("timeout handling took too long: %v", elapsed)
	}
	if external.udpCount.Load() != 0 || external.tcpCount.Load() != 0 {
		t.Fatalf("local name leaked to external resolver on timeout: udp=%d tcp=%d", external.udpCount.Load(), external.tcpCount.Load())
	}
	// CoreDNS remains operational for other queries.
	resp = queryDNS(t, server, "unrelated.example.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
		t.Fatalf("global resolution broken after local timeout: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
}

func TestLocalZoneIPv6UpstreamAndLargeTCPFallback(t *testing.T) {
	v6Conn, err := net.ListenPacket("udp6", "[::1]:0")
	if err != nil {
		t.Skipf("IPv6 loopback not available: %v", err)
	}
	v6Srv := &dns.Server{PacketConn: v6Conn, Handler: dns.HandlerFunc(func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("192.168.50.5").To4()}}
		_ = w.WriteMsg(resp)
	})}
	started := make(chan struct{})
	v6Srv.NotifyStartedFunc = func() { close(started) }
	go func() { _ = v6Srv.ActivateAndServe() }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		_ = v6Conn.Close()
		t.Skip("IPv6 mock resolver did not start")
	}
	t.Cleanup(func() {
		_ = v6Srv.Shutdown()
		_ = v6Conn.Close()
	})
	v6Port := v6Conn.LocalAddr().(*net.UDPAddr).Port

	largeHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		for i := 0; i < 12; i++ {
			resp.Answer = append(resp.Answer, &dns.TXT{
				Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeTXT, Class: dns.ClassINET, Ttl: 30},
				Txt: []string{strings.Repeat("x", 200)},
			})
		}
		_ = w.WriteMsg(resp)
	}
	udpTruncated := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Truncated = true
		_ = w.WriteMsg(resp)
	}
	largeResolver := startControlledResolver(t, udpTruncated, largeHandler)

	config := DnsServerConfig{
		DefaultResolver: "custom",
		ResolverConfigs: map[string]ResolverConfig{
			"custom": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
		LocalDnsZones: []LocalDnsZone{
			{Enabled: true, Zone: "v6.example", TargetAddress: "::1", Port: v6Port},
			{Enabled: true, Zone: "fritz.box", TargetAddress: "127.0.0.1", Port: localPortOf(t, largeResolver.addr)},
		},
	}
	dir := t.TempDir()
	_, server, _ := startLocalZoneTestCoreDNS(t, dir, config, "", "")

	resp := queryDNS(t, server, "host.v6.example.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.50.5" {
		t.Fatalf("IPv6 upstream failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	resp = queryDNS(t, server, "host.v6.example.", dns.TypeA, true, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
		t.Fatalf("IPv6 upstream over TCP failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}

	resp = queryDNS(t, server, "large.fritz.box.", dns.TypeTXT, false, true)
	if resp.Rcode != dns.RcodeSuccess || resp.Truncated || len(resp.Answer) != 12 {
		t.Fatalf("large response failed: rcode=%s truncated=%v answers=%d", dns.RcodeToString[resp.Rcode], resp.Truncated, len(resp.Answer))
	}
	if largeResolver.tcpCount.Load() < 1 {
		t.Fatalf("expected TCP fallback to upstream, tcp count=%d", largeResolver.tcpCount.Load())
	}
	resp = queryDNS(t, server, "large.fritz.box.", dns.TypeTXT, true, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 12 {
		t.Fatalf("large response over TCP failed: rcode=%s answers=%d", dns.RcodeToString[resp.Rcode], len(resp.Answer))
	}
}

func TestCacheInvalidationOnRuleChangeTargetChangeAndDeactivation(t *testing.T) {
	externalMode := atomic.Int32{} // 0 = NXDOMAIN, 1 = A answer
	external := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		if externalMode.Load() == 0 {
			resp.Rcode = dns.RcodeNameError
			resp.Ns = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: "fritz.box.", Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 300}, Ns: "ns1.fritz.box.", Mbox: "admin.avm.de.", Minttl: 300}}
		} else {
			resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("203.0.113.77").To4()}}
		}
		_ = w.WriteMsg(resp)
	}, nil)
	localOne := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("192.168.1.101").To4()}}
		_ = w.WriteMsg(resp)
	}, nil)
	localTwo := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("192.168.1.202").To4()}}
		_ = w.WriteMsg(resp)
	}, nil)

	_, extPort := basicZoneConfigForAddr(external.addr)
	base := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: extPort}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
	}
	dir := t.TempDir()
	instance, server, port := startLocalZoneTestCoreDNS(t, dir, base, "", "")

	// Before activation: external NXDOMAIN is cached.
	resp := queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeNameError {
		t.Fatalf("expected initial NXDOMAIN, got %s", dns.RcodeToString[resp.Rcode])
	}
	countAfterFirst := external.udpCount.Load()
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeNameError {
		t.Fatalf("expected cached NXDOMAIN, got %s", dns.RcodeToString[resp.Rcode])
	}
	if external.udpCount.Load() != countAfterFirst {
		t.Fatalf("expected negative cache hit before activation")
	}

	restart := func(cfg DnsServerConfig) {
		t.Helper()
		newContents := newLocalZoneTestCorefile(t, dir, cfg, "", port, "")
		next, err := instance.Restart(&testCorefileInput{contents: newContents})
		if err != nil {
			t.Fatalf("CoreDNS restart failed: %v\n%s", err, newContents)
		}
		instance = next
		t.Cleanup(func() { _ = instance.Stop() })
	}

	// Activate rule targeting resolver one; stale negative cache must not win.
	withRule := base
	withRule.LocalDnsZones = []LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "127.0.0.1",
		Port:          localPortOf(t, localOne.addr),
	}}
	restart(withRule)
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.101" {
		t.Fatalf("stale negative cache served after activation: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if external.udpCount.Load() != countAfterFirst {
		t.Fatalf("external resolver queried after activation")
	}

	// Target change must not serve the old target answer.
	withNewTarget := base
	withNewTarget.LocalDnsZones = []LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "127.0.0.1",
		Port:          localPortOf(t, localTwo.addr),
	}}
	restart(withNewTarget)
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.202" {
		t.Fatalf("stale target answer after rule change: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}

	// Deactivation must return to global resolution and not serve stale local answers.
	externalMode.Store(1)
	restart(base)
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "203.0.113.77" {
		t.Fatalf("stale local answer served after deactivation: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
}

func TestProfileViewsTorDenyAndFilteredView(t *testing.T) {
	localHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("192.168.1.150").To4()}}
		_ = w.WriteMsg(resp)
	}
	local := startControlledResolver(t, localHandler, localHandler)
	external := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("203.0.113.88").To4()}}
		_ = w.WriteMsg(resp)
	}, nil)
	_, extPort := basicZoneConfigForAddr(external.addr)
	base := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: extPort}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
			"tor": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: extPort}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
		ResolverConfigNameByIp: map[string]string{"127.0.0.1": "tor"},
		LocalDnsZones: []LocalDnsZone{{
			Enabled:       true,
			Zone:          "fritz.box",
			TargetAddress: "127.0.0.1",
			Port:          localPortOf(t, local.addr),
		}},
	}
	dir := t.TempDir()
	instance, server, port := startLocalZoneTestCoreDNS(t, dir, base, "", "")

	// Default: Tor profile is not allowed -> REFUSED, no upstream contact at all.
	resp := queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeRefused {
		t.Fatalf("expected REFUSED for Tor profile without allowTor, got %s", dns.RcodeToString[resp.Rcode])
	}
	if local.udpCount.Load() != 0 || external.udpCount.Load() != 0 {
		t.Fatalf("denied Tor profile contacted an upstream: local=%d external=%d", local.udpCount.Load(), external.udpCount.Load())
	}

	// Explicitly allowing Tor forwards to local resolver.
	allowed := base
	allowed.LocalDnsZones = []LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "127.0.0.1",
		Port:          localPortOf(t, local.addr),
		AllowTor:      true,
	}}
	newContents := newLocalZoneTestCorefile(t, dir, allowed, "", port, "")
	instance, err := instance.Restart(&testCorefileInput{contents: newContents})
	if err != nil {
		t.Fatalf("restart failed: %v", err)
	}
	t.Cleanup(func() { _ = instance.Stop() })
	resp = queryDNS(t, server, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.150" {
		t.Fatalf("allowed Tor profile did not resolve locally: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}

	// Filtered view: domainfilter stays in front of localzones and CNAME targets are re-checked.
	filterConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer filterConn.Close()
	filterAddr := filterConn.LocalAddr().String()
	filterCalls := atomic.Int64{}
	go func() {
		buf := make([]byte, 1024)
		for {
			n, addr, err := filterConn.ReadFrom(buf)
			if err != nil {
				return
			}
			filterCalls.Add(1)
			req := string(buf[:n])
			if strings.Contains(req, "blocked") {
				_, _ = filterConn.WriteTo([]byte("OK message=,9,,,192.0.2.123\n"), addr)
			} else {
				_, _ = filterConn.WriteTo([]byte("ERR\n"), addr)
			}
		}
	}()
	cnameLocal := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		q := r.Question[0]
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{
			&dns.CNAME{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30}, Target: "blocked.example."},
			&dns.A{Hdr: dns.RR_Header{Name: "blocked.example.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("10.9.9.9").To4()},
		}
		_ = w.WriteMsg(resp)
	}, nil)
	filteredConfig := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: extPort}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
		FilteredPeers: []string{"127.0.0.1"},
		LocalDnsZones: []LocalDnsZone{
			{
				Enabled:       true,
				Zone:          "fritz.box",
				TargetAddress: "127.0.0.1",
				Port:          localPortOf(t, local.addr),
			},
			{
				Enabled:       true,
				Zone:          "alias.box",
				TargetAddress: "127.0.0.1",
				Port:          localPortOf(t, cnameLocal.addr),
			},
		},
	}
	_ = instance.Stop()
	_, filteredServer, _ := startLocalZoneTestCoreDNS(t, dir, filteredConfig, "", filterAddr)

	beforeLocal := local.udpCount.Load()
	resp = queryDNS(t, filteredServer, "device.fritz.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.150" {
		t.Fatalf("filtered view local resolution failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if local.udpCount.Load() != beforeLocal+1 {
		t.Fatalf("filtered view did not reach local resolver")
	}
	if filterCalls.Load() == 0 {
		t.Fatalf("domainfilter was not consulted for filtered view")
	}
	beforeExternal := external.udpCount.Load()
	resp = queryDNS(t, filteredServer, "x.alias.box.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.0.2.123" {
		t.Fatalf("blocked external CNAME target not blocked in filtered view: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if external.udpCount.Load() != beforeExternal {
		t.Fatalf("blocked CNAME target was resolved externally")
	}

	// TCP client path through the filtered view: domainfilter + localzones + cache work over TCP,
	// and localzones uses TCP towards the local upstream resolver.
	beforeLocalTCP := local.tcpCount.Load()
	resp = queryDNS(t, filteredServer, "tcpdevice.fritz.box.", dns.TypeA, true, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.150" {
		t.Fatalf("filtered view local resolution over TCP failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if local.tcpCount.Load() != beforeLocalTCP+1 {
		t.Fatalf("filtered view TCP query did not reach local resolver over TCP: before=%d after=%d", beforeLocalTCP, local.tcpCount.Load())
	}
	// Repeated TCP query is served from the localzones cache without another upstream query.
	resp = queryDNS(t, filteredServer, "tcpdevice.fritz.box.", dns.TypeA, true, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.168.1.150" {
		t.Fatalf("cached TCP answer failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if local.tcpCount.Load() != beforeLocalTCP+1 {
		t.Fatalf("TCP cache hit contacted local resolver again: before=%d after=%d", beforeLocalTCP, local.tcpCount.Load())
	}
	beforeFilterCalls := filterCalls.Load()
	resp = queryDNS(t, filteredServer, "blocked.fritz.box.", dns.TypeA, true, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "192.0.2.123" {
		t.Fatalf("domainfilter block over TCP failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if filterCalls.Load() <= beforeFilterCalls {
		t.Fatalf("domainfilter was not consulted for the TCP query")
	}
}
