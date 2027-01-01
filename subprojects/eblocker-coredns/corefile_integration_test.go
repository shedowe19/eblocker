/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package main

import (
	"fmt"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coredns/caddy"
	_ "github.com/coredns/coredns/core"
	"github.com/coredns/coredns/core/dnsserver"
	"github.com/miekg/dns"
)

type testCorefileInput struct {
	contents []byte
}

func (i *testCorefileInput) Body() []byte       { return i.contents }
func (i *testCorefileInput) Path() string       { return "Corefile" }
func (i *testCorefileInput) ServerType() string { return "dns" }

func startTestCoreDNS(t *testing.T, corefile string) string {
	t.Helper()
	caddy.Quiet = true
	dnsserver.Quiet = true
	instance, err := caddy.Start(&testCorefileInput{contents: []byte(corefile)})
	if err != nil {
		t.Fatalf("could not start CoreDNS: %v", err)
	}
	t.Cleanup(func() {
		instance.Stop()
	})
	servers := instance.Servers()
	if len(servers) == 0 || servers[0].LocalAddr() == nil {
		t.Fatalf("CoreDNS did not open a UDP listener")
	}
	return servers[0].LocalAddr().String()
}

func startMockUpstreamDNS(t *testing.T) string {
	t.Helper()
	packetConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("could not listen for mock upstream: %v", err)
	}
	handler := dns.HandlerFunc(func(writer dns.ResponseWriter, request *dns.Msg) {
		response := new(dns.Msg)
		response.SetReply(request)
		response.Authoritative = true
		if len(request.Question) > 0 {
			question := request.Question[0]
			header := dns.RR_Header{Name: question.Name, Class: dns.ClassINET, Ttl: 60}
			switch question.Qtype {
			case dns.TypeA:
				header.Rrtype = dns.TypeA
				response.Answer = append(response.Answer, &dns.A{Hdr: header, A: net.ParseIP("1.2.3.4").To4()})
			case dns.TypeAAAA:
				header.Rrtype = dns.TypeAAAA
				response.Answer = append(response.Answer, &dns.AAAA{Hdr: header, AAAA: net.ParseIP("2001:db8::1")})
			case dns.TypeHTTPS:
				header.Rrtype = dns.TypeHTTPS
				response.Answer = append(response.Answer, &dns.HTTPS{SVCB: dns.SVCB{
					Hdr:      header,
					Priority: 1,
					Target:   ".",
					Value: []dns.SVCBKeyValue{
						&dns.SVCBAlpn{Alpn: []string{"h3", "h2"}},
						&dns.SVCBIPv4Hint{Hint: []net.IP{net.ParseIP("1.2.3.4").To4()}},
					},
				}})
			case dns.TypeSVCB:
				header.Rrtype = dns.TypeSVCB
				response.Answer = append(response.Answer, &dns.SVCB{
					Hdr:      header,
					Priority: 1,
					Target:   ".",
					Value: []dns.SVCBKeyValue{
						&dns.SVCBAlpn{Alpn: []string{"h3"}},
					},
				})
			}
		}
		_ = writer.WriteMsg(response)
	})
	server := &dns.Server{PacketConn: packetConn, Handler: handler}
	started := make(chan struct{})
	server.NotifyStartedFunc = func() { close(started) }
	go func() {
		_ = server.ActivateAndServe()
	}()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		_ = packetConn.Close()
		t.Fatalf("mock upstream DNS did not start")
	}
	t.Cleanup(func() {
		_ = server.Shutdown()
		_ = packetConn.Close()
	})
	return packetConn.LocalAddr().String()
}

func startGeneratedTestCoreDNS(t *testing.T) (string, string) {
	t.Helper()
	dir := t.TempDir()
	hostsFile := filepath.Join(dir, "hosts")
	if err := os.WriteFile(hostsFile, nil, 0644); err != nil {
		t.Fatalf("could not write hosts file: %v", err)
	}
	upstream := startMockUpstreamDNS(t)
	host, portString, err := net.SplitHostPort(upstream)
	if err != nil {
		t.Fatalf("could not split upstream address: %v", err)
	}
	port, err := strconv.Atoi(portString)
	if err != nil {
		t.Fatalf("invalid upstream port: %v", err)
	}
	config := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{
					Protocol: "UDP",
					Address:  netip.MustParseAddr(host),
					Port:     uint16(port),
				}},
				Options: map[string]string{optionResolverStats: omitResolverStats},
			},
		},
	}
	corefilePath := filepath.Join(dir, "Corefile")
	if err := writeCorefile(corefilePath, hostsFile, config); err != nil {
		t.Fatalf("could not write Corefile: %v", err)
	}
	contentBytes, err := os.ReadFile(corefilePath)
	if err != nil {
		t.Fatalf("could not read Corefile: %v", err)
	}
	content := strings.ReplaceAll(string(contentBytes), ".:5300", ".:0")
	return content, startTestCoreDNS(t, content)
}

func queryTestDNS(t *testing.T, udpAddress, name string, qtype uint16, qclass uint16) *dns.Msg {
	t.Helper()
	request := new(dns.Msg)
	request.SetQuestion(name, qtype)
	request.Question[0].Qclass = qclass
	response, _, err := (&dns.Client{Timeout: 3 * time.Second}).Exchange(request, udpAddress)
	if err != nil {
		t.Fatalf("DNS query %s %s/%s failed: %v", name, dns.TypeToString[qtype], dns.ClassToString[qclass], err)
	}
	return response
}

func TestGeneratedCorefileSuppressesHTTPSAndSVCBWithoutTouchingAAndAAAA(t *testing.T) {
	content, udpAddress := startGeneratedTestCoreDNS(t)
	if strings.Index(content, "template IN HTTPS") > strings.Index(content, "cache 30") ||
		strings.Index(content, "template IN SVCB") > strings.Index(content, "cache 30") {
		t.Fatalf("HTTPS/SVCB templates must be generated before cache:\n%s", content)
	}

	query := func(name string, qtype uint16) *dns.Msg {
		t.Helper()
		return queryTestDNS(t, udpAddress, name, qtype, dns.ClassINET)
	}

	for _, qtype := range []uint16{dns.TypeHTTPS, dns.TypeSVCB} {
		response := query("example.com.", qtype)
		if response.Rcode != dns.RcodeSuccess {
			t.Fatalf("expected NOERROR for %s, got %s", dns.TypeToString[qtype], dns.RcodeToString[response.Rcode])
		}
		if len(response.Answer) != 0 {
			t.Fatalf("expected NODATA for %s, got %v", dns.TypeToString[qtype], response.Answer)
		}
	}

	aResponse := query("example.com.", dns.TypeA)
	if aResponse.Rcode != dns.RcodeSuccess || len(aResponse.Answer) != 1 {
		t.Fatalf("expected one A answer, got rcode=%s answers=%v", dns.RcodeToString[aResponse.Rcode], aResponse.Answer)
	}
	aRecord, ok := aResponse.Answer[0].(*dns.A)
	if !ok || !aRecord.A.Equal(net.ParseIP("1.2.3.4")) {
		t.Fatalf("unexpected A answer: %v", aResponse.Answer)
	}

	aaaaResponse := query("example.com.", dns.TypeAAAA)
	if aaaaResponse.Rcode != dns.RcodeSuccess || len(aaaaResponse.Answer) != 1 {
		t.Fatalf("expected one AAAA answer, got rcode=%s answers=%v", dns.RcodeToString[aaaaResponse.Rcode], aaaAResponseString(aaaaResponse))
	}
	aaaaRecord, ok := aaaaResponse.Answer[0].(*dns.AAAA)
	if !ok || !aaaaRecord.AAAA.Equal(net.ParseIP("2001:db8::1")) {
		t.Fatalf("unexpected AAAA answer: %v", aaaAResponseString(aaaaResponse))
	}
}

func TestGeneratedCorefileBlocksDoHCanaryAndProvidersWithNXDOMAIN(t *testing.T) {
	_, udpAddress := startGeneratedTestCoreDNS(t)

	for _, qtype := range []uint16{dns.TypeA, dns.TypeAAAA, dns.TypeHTTPS, dns.TypeSVCB, dns.TypeTXT, dns.TypeANY} {
		for _, qclass := range []uint16{dns.ClassINET, dns.ClassCHAOS, dns.ClassANY} {
			response := queryTestDNS(t, udpAddress, "use-application-dns.net.", qtype, qclass)
			if response.Rcode != dns.RcodeNameError {
				t.Errorf("expected NXDOMAIN for use-application-dns.net %s/%s, got %s",
					dns.TypeToString[qtype], dns.ClassToString[qclass], dns.RcodeToString[response.Rcode])
			}
			if len(response.Answer) != 0 || len(response.Ns) != 0 {
				t.Errorf("expected empty NXDOMAIN answer for use-application-dns.net %s/%s, got %v",
					dns.TypeToString[qtype], dns.ClassToString[qclass], response.String())
			}
		}
	}

	canarySubdomain := queryTestDNS(t, udpAddress, "www.use-application-dns.net.", dns.TypeA, dns.ClassINET)
	if canarySubdomain.Rcode != dns.RcodeNameError {
		t.Errorf("expected NXDOMAIN for canary subdomain, got %s", dns.RcodeToString[canarySubdomain.Rcode])
	}

	for _, domain := range requiredDohBypassDomains {
		response := queryTestDNS(t, udpAddress, dns.Fqdn(domain), dns.TypeA, dns.ClassINET)
		if response.Rcode != dns.RcodeNameError {
			t.Errorf("expected NXDOMAIN for DoH/DoT provider domain %s, got %s",
				domain, dns.RcodeToString[response.Rcode])
		}
	}

	for _, qtype := range []uint16{dns.TypeA, dns.TypeHTTPS, dns.TypeSVCB} {
		response := queryTestDNS(t, udpAddress, "mozilla.cloudflare-dns.com.", qtype, dns.ClassINET)
		if response.Rcode != dns.RcodeNameError {
			t.Errorf("expected NXDOMAIN for mozilla.cloudflare-dns.com %s, got %s",
				dns.TypeToString[qtype], dns.RcodeToString[response.Rcode])
		}
	}
	subdomain := queryTestDNS(t, udpAddress, "sub.cloudflare-dns.com.", dns.TypeA, dns.ClassINET)
	if subdomain.Rcode != dns.RcodeNameError {
		t.Errorf("expected NXDOMAIN for provider subdomain, got %s", dns.RcodeToString[subdomain.Rcode])
	}

	for _, name := range []string{"example.com.", "www.example.com.", "notuse-application-dns.net."} {
		response := queryTestDNS(t, udpAddress, name, dns.TypeA, dns.ClassINET)
		if response.Rcode != dns.RcodeSuccess || len(response.Answer) != 1 {
			t.Errorf("expected normal A answer for %s, got rcode=%s answers=%v",
				name, dns.RcodeToString[response.Rcode], response.Answer)
		}
	}
	exampleHTTPS := queryTestDNS(t, udpAddress, "example.com.", dns.TypeHTTPS, dns.ClassINET)
	if exampleHTTPS.Rcode != dns.RcodeSuccess || len(exampleHTTPS.Answer) != 0 {
		t.Errorf("expected NOERROR/NODATA for normal HTTPS query, got rcode=%s answers=%v",
			dns.RcodeToString[exampleHTTPS.Rcode], exampleHTTPS.Answer)
	}
}

func aaaAResponseString(response *dns.Msg) string {
	return strings.TrimSpace(response.String())
}

func startBootstrapDNSStub(t *testing.T, address string) string {
	t.Helper()
	packetConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("could not listen for bootstrap DNS stub: %v", err)
	}
	handler := dns.HandlerFunc(func(writer dns.ResponseWriter, request *dns.Msg) {
		response := new(dns.Msg)
		response.SetReply(request)
		response.Authoritative = true
		if len(request.Question) > 0 && request.Question[0].Qtype == dns.TypeA {
			response.Answer = append(response.Answer, &dns.A{
				Hdr: dns.RR_Header{Name: request.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 60},
				A:   net.ParseIP(address).To4(),
			})
		}
		_ = writer.WriteMsg(response)
	})
	server := &dns.Server{PacketConn: packetConn, Handler: handler}
	started := make(chan struct{})
	server.NotifyStartedFunc = func() { close(started) }
	go func() {
		_ = server.ActivateAndServe()
	}()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		_ = packetConn.Close()
		t.Fatalf("bootstrap DNS stub did not start")
	}
	t.Cleanup(func() {
		_ = server.Shutdown()
		_ = packetConn.Close()
	})
	return packetConn.LocalAddr().String()
}

func freeUDPPort(t *testing.T) int {
	t.Helper()
	packetConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("could not allocate UDP port: %v", err)
	}
	port := packetConn.LocalAddr().(*net.UDPAddr).Port
	_ = packetConn.Close()
	return port
}

func TestGeneratedHostnameCorefileIsAcceptedByCoreDNS(t *testing.T) {
	bootstrapAddress := startBootstrapDNSStub(t, "127.0.0.1")
	tests := []struct {
		name     string
		mode     string
		secure   SecureDnsConfig
		address  string
		server   string
		upstream string
	}{
		{
			name:     "DoT hostname with TLS name",
			mode:     "dot",
			secure:   SecureDnsConfig{DotServers: []string{"suinku6xnj.dns.controld.com|dns.controld.com"}, DotMode: "sequential"},
			address:  "tls://suinku6xnj.dns.controld.com",
			server:   "dns.controld.com",
			upstream: ".:5360",
		},
		{
			name:     "DoH hostname",
			mode:     "doh",
			secure:   SecureDnsConfig{DohServers: []string{"https://dns.quad9.net/dns-query"}, DohMode: "sequential"},
			address:  "https://dns.quad9.net",
			server:   "dns.quad9.net",
			upstream: ".:5380",
		},
	}
	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			dir := t.TempDir()
			hostsFile := filepath.Join(dir, "hosts")
			if err := os.WriteFile(hostsFile, nil, 0644); err != nil {
				t.Fatalf("could not write hosts file: %v", err)
			}
			config := DnsServerConfig{
				DefaultResolver: test.mode,
				SecureDns:       &test.secure,
				ResolverConfigs: map[string]ResolverConfig{
					"custom": {
						NameServers: []NameServer{{
							Protocol: "UDP",
							Address:  netip.MustParseAddr("192.0.2.1"),
							Port:     53,
						}},
						Options: map[string]string{optionResolverStats: omitResolverStats},
					},
				},
			}
			corefilePath := filepath.Join(dir, "Corefile")
			if err := writeCorefile(corefilePath, hostsFile, config); err != nil {
				t.Fatalf("could not write Corefile: %v", err)
			}
			content := getContent(corefilePath)
			for _, want := range []string{
				fmt.Sprintf("forward . %s {\n\t\tpolicy sequential\n\t\ttls_servername %s\n\t\tresolver 192.0.2.1\n\t}",
					test.address, test.server),
			} {
				if !strings.Contains(content, want) {
					t.Fatalf("generated Corefile missing %q:\n%s", want, content)
				}
			}
			// Point the generated bootstrap resolver and listening ports at
			// local test endpoints; CoreDNS still parses the generated forward
			// block with hostname target, tls_servername and resolver option.
			content = strings.ReplaceAll(content, "resolver 192.0.2.1", "resolver "+bootstrapAddress)
			content = strings.ReplaceAll(content, ".:5300 {", fmt.Sprintf(".:%d {", freeUDPPort(t)))
			content = strings.ReplaceAll(content, test.upstream+" {", fmt.Sprintf(".:%d {", freeUDPPort(t)))
			startTestCoreDNS(t, content)
		})
	}
}

func TestCoreDNSDirectiveOrderKeepsDomainfilterBeforeTemplateAndForward(t *testing.T) {
	indexOf := func(name string) int {
		for index, directive := range directives {
			if directive == name {
				return index
			}
		}
		return -1
	}
	domainfilterIndex := indexOf("domainfilter")
	templateIndex := indexOf("template")
	cacheIndex := indexOf("cache")
	forwardIndex := indexOf("forward")
	if domainfilterIndex < 0 || templateIndex < 0 || cacheIndex < 0 || forwardIndex < 0 {
		t.Fatalf("missing directive in %v", directives)
	}
	if !(domainfilterIndex < templateIndex && templateIndex < cacheIndex && cacheIndex < forwardIndex) {
		t.Fatalf("unexpected directive order: domainfilter=%d template=%d cache=%d forward=%d",
			domainfilterIndex, templateIndex, cacheIndex, forwardIndex)
	}
}

func startStrictMockUpstream(t *testing.T) (string, *atomic.Int64) {
	t.Helper()
	packetConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("could not listen for mock upstream: %v", err)
	}
	var hits atomic.Int64
	server := &dns.Server{
		PacketConn: packetConn,
		Handler: dns.HandlerFunc(func(writer dns.ResponseWriter, request *dns.Msg) {
			hits.Add(1)
			response := new(dns.Msg)
			response.SetReply(request)
			response.Authoritative = true
			if len(request.Question) > 0 {
				q := request.Question[0]
				if q.Qtype == dns.TypeA {
					response.Answer = append(response.Answer, &dns.A{
						Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 60},
						A:   net.ParseIP("1.2.3.4").To4(),
					})
				}
			}
			_ = writer.WriteMsg(response)
		}),
	}
	started := make(chan struct{})
	server.NotifyStartedFunc = func() { close(started) }
	go func() { _ = server.ActivateAndServe() }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		_ = packetConn.Close()
		t.Fatalf("mock upstream DNS did not start")
	}
	t.Cleanup(func() {
		_ = server.Shutdown()
		_ = packetConn.Close()
	})
	return packetConn.LocalAddr().String(), &hits
}

func startStrictCoreDNS(t *testing.T, cfg DnsServerConfig) (string, string, *caddy.Instance) {
	t.Helper()
	dir := t.TempDir()
	hostsFile := filepath.Join(dir, "hosts")
	if err := writeHostsFile(hostsFile, cfg.LocalDnsRecords); err != nil {
		t.Fatalf("could not write hosts file: %v", err)
	}
	corefilePath := filepath.Join(dir, "Corefile")
	if err := writeCorefile(corefilePath, hostsFile, cfg); err != nil {
		t.Fatalf("could not write Corefile: %v", err)
	}
	contentBytes, err := os.ReadFile(corefilePath)
	if err != nil {
		t.Fatalf("could not read Corefile: %v", err)
	}
	port := freeUDPPort(t)
	content := strings.ReplaceAll(string(contentBytes), ".:5300", fmt.Sprintf(".:%d", port))
	instance, server, _ := startCoreDNSContents(t, []byte(content))
	return string(contentBytes), server, instance
}

func TestStrictTorBlockedClientGetsRefusedWithoutUpstreamAndLocalNamesAnswer(t *testing.T) {
	upstream, hits := startStrictMockUpstream(t)
	host, portString, err := net.SplitHostPort(upstream)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(portString)
	if err != nil {
		t.Fatal(err)
	}
	local := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("192.168.1.150").To4()}}
		_ = w.WriteMsg(resp)
	}, nil)
	ips := parseIP(host)
	cfg := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {NameServers: []NameServer{{Protocol: "UDP", Address: ips, Port: uint16(port)}}},
			"tor":  {NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: 9053}}},
		},
		ResolverConfigNameByIp: map[string]string{"127.0.0.1": "tor"},
		StrictTorBlockedIps:    []string{"127.0.0.1"},
		LocalDnsRecords: []LocalDnsRecord{{
			Name:      "local.strict.test",
			IpAddress: netip.MustParseAddr("192.168.1.9"),
		}},
		LocalDnsZones: []LocalDnsZone{{
			Enabled:       true,
			Zone:          "strictzone.test",
			TargetAddress: "127.0.0.1",
			Port:          localPortOf(t, local.addr),
			AllowTor:      true,
		}},
	}
	_, server, instance := startStrictCoreDNS(t, cfg)
	resp := queryTestDNS(t, server, "example.com.", dns.TypeA, dns.ClassINET)
	if resp.Rcode != dns.RcodeRefused {
		t.Fatalf("expected REFUSED for external name from strict blocked client, got %s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	if hits.Load() != 0 {
		t.Fatalf("strict blocked client reached upstream: %d", hits.Load())
	}
	localResp := queryTestDNS(t, server, "local.strict.test.", dns.TypeA, dns.ClassINET)
	if localResp.Rcode != dns.RcodeSuccess || len(localResp.Answer) != 1 || localResp.Answer[0].(*dns.A).A.String() != "192.168.1.9" {
		t.Fatalf("local name not answered for strict blocked client: rcode=%s answers=%v", dns.RcodeToString[localResp.Rcode], localResp.Answer)
	}
	zoneResp := queryTestDNS(t, server, "device.strictzone.test.", dns.TypeA, dns.ClassINET)
	if zoneResp.Rcode != dns.RcodeSuccess || len(zoneResp.Answer) != 1 || zoneResp.Answer[0].(*dns.A).A.String() != "192.168.1.150" {
		t.Fatalf("local zone not answered for strict blocked client: rcode=%s answers=%v", dns.RcodeToString[zoneResp.Rcode], zoneResp.Answer)
	}
	if hits.Load() != 0 {
		t.Fatalf("local answers contacted upstream: %d", hits.Load())
	}
	_ = instance.Stop()

	// ACTIVE strict mode: blocked list cleared, client uses resolver_tor.
	cfg.StrictTorBlockedIps = nil
	cfg.ResolverConfigNameByIp = map[string]string{"127.0.0.1": "tor"}
	cfg.ResolverConfigs["tor"] = ResolverConfig{NameServers: []NameServer{{Protocol: "UDP", Address: ips, Port: uint16(port)}}}
	content, activeServer, _ := startStrictCoreDNS(t, cfg)
	if !strings.Contains(content, "import resolver_tor") || strings.Contains(content, "tor_strict_blocked") {
		t.Fatalf("active config missing resolver_tor or has blocked view:\n%s", content)
	}
	activeResp := queryTestDNS(t, activeServer, "example.com.", dns.TypeA, dns.ClassINET)
	if activeResp.Rcode != dns.RcodeSuccess || len(activeResp.Answer) != 1 || activeResp.Answer[0].(*dns.A).A.String() != "1.2.3.4" {
		t.Fatalf("active strict client did not resolve over resolver_tor: rcode=%s answers=%v", dns.RcodeToString[activeResp.Rcode], activeResp.Answer)
	}

	// Non-strict client unaffected by blocked list for a different IP.
	cfgDefault := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {NameServers: []NameServer{{Protocol: "UDP", Address: ips, Port: uint16(port)}}},
		},
		StrictTorBlockedIps: []string{"192.0.2.99"},
	}
	_, defaultServer, _ := startStrictCoreDNS(t, cfgDefault)
	defResp := queryTestDNS(t, defaultServer, "example.com.", dns.TypeA, dns.ClassINET)
	if defResp.Rcode != dns.RcodeSuccess || len(defResp.Answer) != 1 || defResp.Answer[0].(*dns.A).A.String() != "1.2.3.4" {
		t.Fatalf("non-strict client resolution changed: rcode=%s answers=%v", dns.RcodeToString[defResp.Rcode], defResp.Answer)
	}
	if hits.Load() == 0 {
		t.Fatalf("non-strict client did not reach upstream")
	}
}
