package main

import (
	"os"
	"strings"
	"testing"
)

func TestEncryptedListsGenerateIndependentTlsConnections(t *testing.T) {
	tests := []struct {
		mode     string
		config   SecureDnsConfig
		expected []string
	}{
		{"dot", SecureDnsConfig{
			DotServers: []string{"9.9.9.9|dns.quad9.net", "1.1.1.1|cloudflare-dns.com"},
			DotMode:    "round_robin",
		}, []string{"(resolver_dot)", "forward . 127.0.0.1:5360 127.0.0.1:5361",
			"policy round_robin", "metadata\n\tforward . tls://9.9.9.9", "tls_servername dns.quad9.net", "tls_servername cloudflare-dns.com",
			"resolverstats dot 9.9.9.9|dns.quad9.net"}},
		{"doh", SecureDnsConfig{
			DohServers:     []string{"https://9.9.9.9/dns-query|dns.quad9.net", "https://1.1.1.1/dns-query|cloudflare-dns.com"},
			DohMode:        "sequential",
			ValidateDnssec: true,
		}, []string{"(resolver_doh)", "forward . 127.0.0.1:5354", ".:5355",
			"forward . 127.0.0.1:5380 127.0.0.1:5381",
			"tls_servername dns.quad9.net", "tls_servername cloudflare-dns.com",
			"resolverstats doh https://1.1.1.1/dns-query|cloudflare-dns.com"}},
	}
	for _, test := range tests {
		t.Run(test.mode, func(t *testing.T) {
			cfg := DnsServerConfig{
				DefaultResolver: test.mode,
				SecureDns:       &test.config,
				ResolverConfigs: map[string]ResolverConfig{"custom": {NameServers: []NameServer{
					{Protocol: "UDP", Address: parseIP("192.0.2.1"), Port: 53},
				}}},
			}
			path := t.TempDir() + "/Corefile"
			if err := writeCorefile(path, "hosts", cfg); err != nil {
				t.Fatal(err)
			}
			got, err := os.ReadFile(path)
			if err != nil {
				t.Fatal(err)
			}
			for _, expected := range test.expected {
				if !strings.Contains(string(got), expected) {
					t.Errorf("missing %q in Corefile:\n%s", expected, got)
				}
			}
		})
	}
}

func TestIPv6EncryptedServers(t *testing.T) {
	tests := []struct{ mode, entry, address string }{
		{"dot", "2620:fe::fe|dns.quad9.net", "tls://[2620:fe::fe]"},
		{"doh", "https://[2620:fe::fe]/dns-query|dns.quad9.net", "https://[2620:fe::fe]"},
	}
	for _, test := range tests {
		t.Run(test.mode, func(t *testing.T) {
			servers, err := parseEncryptedServers(test.mode, []string{test.entry})
			if err != nil {
				t.Fatal(err)
			}
			if len(servers) != 1 || servers[0].address != test.address {
				t.Fatalf("got %+v, want %s", servers, test.address)
			}
		})
	}
}

func TestHostnameEncryptedServers(t *testing.T) {
	tests := []struct {
		mode     string
		entry    string
		address  string
		name     string
		hostname bool
	}{
		{"dot", "suinku6xnj.dns.controld.com|dns.controld.com", "tls://suinku6xnj.dns.controld.com", "dns.controld.com", true},
		{"dot", "suinku6xnj.dns.controld.com", "tls://suinku6xnj.dns.controld.com", "suinku6xnj.dns.controld.com", true},
		{"dot", "9.9.9.9|dns.quad9.net", "tls://9.9.9.9", "dns.quad9.net", false},
		{"doh", "https://dns.quad9.net/dns-query|dns.quad9.net", "https://dns.quad9.net", "dns.quad9.net", true},
		{"doh", "https://dns.quad9.net/dns-query", "https://dns.quad9.net", "dns.quad9.net", true},
		{"doh", "https://9.9.9.9/dns-query|dns.quad9.net", "https://9.9.9.9", "dns.quad9.net", false},
	}
	for _, test := range tests {
		t.Run(test.mode+"/"+test.entry, func(t *testing.T) {
			servers, err := parseEncryptedServers(test.mode, []string{test.entry})
			if err != nil {
				t.Fatal(err)
			}
			if len(servers) != 1 {
				t.Fatalf("got %d servers, want 1", len(servers))
			}
			server := servers[0]
			if server.address != test.address || server.name != test.name || server.hostname != test.hostname {
				t.Fatalf("got %+v, want address=%q name=%q hostname=%v", server, test.address, test.name, test.hostname)
			}
		})
	}
}

func TestInvalidHostnameEncryptedServers(t *testing.T) {
	tests := []struct{ mode, entry string }{
		{"dot", "9.9.9.9"},
		{"dot", "bad_host|dns.quad9.net"},
		{"dot", "bad_host"},
		{"dot", "-bad.example|dns.quad9.net"},
		{"dot", "999.9.9.9|dns.quad9.net"},
		{"dot", "suinku6xnj.dns.controld.com|bad name"},
		{"doh", "https://9.9.9.9/dns-query"},
		{"doh", "https://bad_host/dns-query|dns.quad9.net"},
		{"doh", "https://bad_host/dns-query"},
		{"doh", "https://dns.quad9.net/other|dns.quad9.net"},
		{"doh", "https://dns.quad9.net/dns-query|bad name"},
		{"doh", "https://999.9.9.9/dns-query|dns.quad9.net"},
		{"doh", "https://dns.quad9.net/dns-query?x=1|dns.quad9.net"},
	}
	for _, test := range tests {
		t.Run(test.mode+"/"+test.entry, func(t *testing.T) {
			if _, err := parseEncryptedServers(test.mode, []string{test.entry}); err == nil {
				t.Fatalf("accepted %q", test.entry)
			}
		})
	}
}

func TestHostnameEncryptedServersUseBootstrapResolver(t *testing.T) {
	tests := []struct {
		name       string
		mode       string
		config     SecureDnsConfig
		address    string
		serverName string
	}{
		{"dot hostname with tls name", "dot", SecureDnsConfig{DotServers: []string{"suinku6xnj.dns.controld.com|dns.controld.com"}},
			"tls://suinku6xnj.dns.controld.com", "dns.controld.com"},
		{"dot hostname alone", "dot", SecureDnsConfig{DotServers: []string{"dot.example.test"}},
			"tls://dot.example.test", "dot.example.test"},
		{"doh hostname with tls name", "doh", SecureDnsConfig{DohServers: []string{"https://dns.quad9.net/dns-query|dns.quad9.net"}},
			"https://dns.quad9.net", "dns.quad9.net"},
		{"doh hostname alone", "doh", SecureDnsConfig{DohServers: []string{"https://dns.quad9.net/dns-query"}},
			"https://dns.quad9.net", "dns.quad9.net"},
	}
	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			cfg := DnsServerConfig{
				DefaultResolver: test.mode,
				SecureDns:       &test.config,
				ResolverConfigs: map[string]ResolverConfig{
					"custom": {NameServers: []NameServer{
						{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53},
						{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53},
					}},
					"dhcp": {NameServers: []NameServer{
						{Protocol: "TCP", Address: parseIP("192.168.0.1"), Port: 53},
					}},
					"tor": {NameServers: []NameServer{
						{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: 9053},
					}},
				},
			}
			path := t.TempDir() + "/Corefile"
			if err := writeCorefile(path, "hosts", cfg); err != nil {
				t.Fatal(err)
			}
			got := getContent(path)
			block := "forward . " + test.address + " {\n\t\tpolicy sequential\n\t\ttls_servername " +
				test.serverName + "\n\t\tresolver 1.1.1.1 192.168.0.1\n\t}"
			if !strings.Contains(got, block) {
				t.Errorf("missing forward block %q in Corefile:\n%s", block, got)
			}
			if strings.Contains(got, "resolver 127.0.0.1") {
				t.Errorf("bootstrap resolver must not loop through 127.0.0.1:\n%s", got)
			}
		})
	}
}

func TestIPEncryptedServersDoNotUseBootstrapResolver(t *testing.T) {
	cfg := DnsServerConfig{
		DefaultResolver: "dot",
		SecureDns:       &SecureDnsConfig{DotServers: []string{"9.9.9.9|dns.quad9.net"}},
		ResolverConfigs: map[string]ResolverConfig{"custom": {NameServers: []NameServer{
			{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53},
		}}},
	}
	path := t.TempDir() + "/Corefile"
	if err := writeCorefile(path, "hosts", cfg); err != nil {
		t.Fatal(err)
	}
	got := getContent(path)
	if strings.Contains(got, "resolver 1.1.1.1") {
		t.Errorf("IP-only upstream must not add bootstrap resolver option:\n%s", got)
	}
}

func TestHostnameEncryptedServerWithoutBootstrapPreservesCorefile(t *testing.T) {
	configs := map[string]DnsServerConfig{
		"no resolvers": {DefaultResolver: "dot", SecureDns: &SecureDnsConfig{DotServers: []string{"dot.example.test"}}},
		"only loopback": {
			DefaultResolver: "dot",
			SecureDns:       &SecureDnsConfig{DotServers: []string{"dot.example.test"}},
			ResolverConfigs: map[string]ResolverConfig{"tor": {NameServers: []NameServer{
				{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: 9053},
			}}},
		},
	}
	for name, cfg := range configs {
		t.Run(name, func(t *testing.T) {
			path := t.TempDir() + "/Corefile"
			if err := os.WriteFile(path, []byte("working"), 0600); err != nil {
				t.Fatal(err)
			}
			if err := writeCorefile(path, "hosts", cfg); err == nil {
				t.Fatal("expected hostname upstream without bootstrap resolver to fail")
			}
			got, _ := os.ReadFile(path)
			if string(got) != "working" {
				t.Fatalf("invalid configuration replaced the existing Corefile: %q", got)
			}
		})
	}
}

func TestInvalidEncryptedListPreservesCorefile(t *testing.T) {
	tests := []string{"bad_host|dns.example", "9.9.9.9|bad name", "9.9.9.9|dns.example\nforward . 1.2.3.4"}
	for _, entry := range tests {
		path := t.TempDir() + "/Corefile"
		if err := os.WriteFile(path, []byte("working"), 0600); err != nil {
			t.Fatal(err)
		}
		cfg := DnsServerConfig{DefaultResolver: "dot", SecureDns: &SecureDnsConfig{DotServers: []string{entry}}}
		if err := writeCorefile(path, "hosts", cfg); err == nil {
			t.Fatalf("accepted %q", entry)
		}
		got, _ := os.ReadFile(path)
		if string(got) != "working" {
			t.Fatalf("invalid entry replaced Corefile: %q", got)
		}
	}
}

func TestPlainDnssecListUsesIndependentServers(t *testing.T) {
	cfg := DnsServerConfig{DefaultResolver: "secure", SecureDns: &SecureDnsConfig{
		Transport: "plain", Provider: "quad9", ValidateDnssec: true,
		PlainServers: []string{"9.9.9.9", "2620:fe::fe"}, PlainMode: "round_robin",
	}}
	path := t.TempDir() + "/Corefile"
	if err := writeCorefile(path, "hosts", cfg); err != nil {
		t.Fatal(err)
	}
	data, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	for _, expected := range []string{
		"forward . 127.0.0.1:5400 127.0.0.1:5401",
		"policy round_robin", "forward . 9.9.9.9:53", "forward . [2620:fe::fe]:53",
		"resolverstats secure 9.9.9.9", "resolverstats secure 2620:fe::fe",
	} {
		if !strings.Contains(string(data), expected) {
			t.Errorf("missing %q", expected)
		}
	}
}
