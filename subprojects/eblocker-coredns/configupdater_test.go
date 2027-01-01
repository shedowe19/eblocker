/*
 * Copyright 2024 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package main

import (
	"cmp"
	"context"
	"encoding/json"
	"errors"
	"net/netip"
	"os"
	"os/signal"
	"slices"
	"strings"
	"syscall"
	"testing"
	"time"
)

// check aborts on errors.
func check(err error) {
	if err != nil {
		panic(err)
	}
}

// getContent reads the content of a file into a string.
func getContent(file string) string {
	data, err := os.ReadFile(file)
	check(err)
	return string(data)
}

// hostsEntry maps an IP address to a list of names.
type hostsEntry struct {
	ip    string
	names []string
}

// compareHostsEntries is used for sorting a list of hostEntry structs.
func compareHostsEntries(a, b hostsEntry) int {
	return cmp.Or(
		cmp.Compare(a.ip, b.ip),
		slices.Compare(a.names, b.names),
	)
}

// equalHostsEntries returns true if two hostsEntry structs are equal.
func equalHostsEntries(a, b hostsEntry) bool {
	return compareHostsEntries(a, b) == 0
}

// parseHosts reads a configuration file for the "hosts" plugin.
// A sorted list of hostsEntry structs is returned.
func parseHosts(file string) []hostsEntry {
	all := getContent(file)
	lines := strings.Trim(all, "\n ")
	var entries []hostsEntry
	if lines == "" {
		return nil
	}
	for _, line := range strings.Split(lines, "\n") {
		keyval := strings.SplitN(line, " ", 2)
		ip := keyval[0]
		names := strings.Split(keyval[1], " ")
		slices.Sort(names)
		entries = append(entries, hostsEntry{ip: ip, names: names})
	}
	slices.SortFunc(entries, compareHostsEntries)
	return entries
}

// parseIP parses an IP address from a string.
// It aborts if the given string is not an IP address.
func parseIP(ip string) netip.Addr {
	result, err := netip.ParseAddr(ip)
	check(err)
	return result
}

// fileExists checks whether a file (or directory) exists.
func fileExists(filename string) bool {
	_, err := os.Stat(filename)
	if os.IsNotExist(err) {
		return false
	}
	check(err)
	return true
}

// TestInvalidConfig ensures that no CoreDNS configuration is written
// if the given JSON object is invalid.
func TestInvalidConfig(t *testing.T) {
	updater := ConfigUpdater{corefile: "Corefile-invalid", hostsfile: "hosts-invalid"}
	var err error
	if err = updater.updateConfig("{\"defaultResolver\":"); err == nil {
		t.Errorf("Expected error")
	}
	for _, file := range []string{updater.corefile, updater.hostsfile} {
		if fileExists(file) {
			t.Errorf("Expected '%s' not to exist. But it does.", file)
		}
	}
}

// TestNoChangeInJson makes sure that the CoreDNS configuration is only
// rewritten if the JSON object changes.
func TestNoChangeInJson(t *testing.T) {
	coreFile := "Corefile-test"
	hostsFile := "hosts-test"
	updater := ConfigUpdater{corefile: coreFile, hostsfile: hostsFile}
	configJson := getContent("testdata/DnsServerConfig.json")
	updater.updateConfig(configJson)
	for _, file := range []string{coreFile, hostsFile} {
		if !fileExists(file) {
			t.Errorf("Expected file '%s' to be written.", file)
		}
	}
	os.Remove(coreFile)
	os.Remove(hostsFile)

	notRewritten := func() {
		// the files should not be re-written:
		for _, file := range []string{coreFile, hostsFile} {
			if fileExists(file) {
				t.Errorf("Expected file '%s' not to be re-written.", file)
			}
		}
	}

	// run again with same JSON:
	updater.updateConfig(configJson)
	notRewritten()

	// run again with invalid JSON:
	updater.updateConfig("{ups ...")
	notRewritten()

	// run again with valid JSON:
	updater.updateConfig(configJson)
	notRewritten()
}

// TestWriteHostsFile verifies that local DNS records are written correctly.
func TestWriteHostsFile(t *testing.T) {
	hostsFile := "hosts-test"
	defer os.Remove(hostsFile)

	var tests = []struct {
		testname string
		records  []LocalDnsRecord
		entries  []hostsEntry
	}{
		{
			"empty", nil, nil,
		},
		{
			"multiple IPs and names",
			[]LocalDnsRecord{
				{Name: "my.host", IpAddress: parseIP("192.168.0.42"), Ip6Address: parseIP("fe80::1234")},
				{Name: "example.org", IpAddress: parseIP("5.4.3.2")},
				{Name: "your.host", IpAddress: parseIP("192.168.0.42")},
			},
			[]hostsEntry{
				{"192.168.0.42", []string{"my.host", "your.host"}},
				{"5.4.3.2", []string{"example.org"}},
				{"fe80::1234", []string{"my.host"}},
			},
		},
		{
			"with VPN",
			[]LocalDnsRecord{
				{Name: "my.host", IpAddress: parseIP("1.2.3.4"), Ip6Address: parseIP("fe80::1234"), VpnIpAddress: parseIP("10.8.0.7"), VpnIp6Address: parseIP("fe80::1807")},
			},
			[]hostsEntry{
				{"1.2.3.4", []string{"my.host"}},
				//{"10.8.0.7", []string{"my.host"}}, // ignored for now
				{"fe80::1234", []string{"my.host"}},
				//{"fe80::1807", []string{"my.host"}}, // ignored for now
			},
		},
	}
	for _, tt := range tests {
		t.Run(tt.testname, func(t *testing.T) {
			writeHostsFile(hostsFile, tt.records)
			entries := parseHosts(hostsFile)
			if !slices.EqualFunc(entries, tt.entries, equalHostsEntries) {
				t.Errorf("Hosts file mismatch!\nExpected: %v\nbut got:  %v", tt.entries, entries)
			}
		})
	}
}

// MockDatabase replaces RedisDatabase for tests.
// Initially it is not connected. Query() will return an error.
type MockDatabase struct {
	connected bool
	channel   chan string
}

// NewMockDatabase creates a MockDatabase and the channel for receiving message from Redis channel "dns_config"
func NewMockDatabase() *MockDatabase {
	return &MockDatabase{
		channel: make(chan string),
	}
}

// Query implements interface Database.
func (md *MockDatabase) Query(ctx context.Context, query string) (string, error) {
	if !md.connected {
		return "", errors.New("Not connected to mock database")
	}
	if query == "DnsServerConfig" {
		return getContent("testdata/DnsServerConfig.json"), nil
	} else {
		return "", nil
	}
}

// Subscribe implements Database.
func (md *MockDatabase) Subscribe(ctx context.Context, channelName string) (<-chan string, error) {
	return md.channel, nil
}

var requiredDohBypassDomains = []string{
	"cloudflare-dns.com",
	"mozilla.cloudflare-dns.com",
	"chrome.cloudflare-dns.com",
	"dns.google",
	"dns.google.com",
	"dns.quad9.net",
	"dns11.quad9.net",
	"doh.opendns.com",
	"dns.nextdns.io",
	"doh.dns.sb",
	"dns.adguard-dns.com",
	"doh.cleanbrowsing.org",
	"dns.mullvad.net",
	"doh.dns0.eu",
	"dns.dns0.eu",
	"dns.comss.one",
	"doh.mullvad.net",
}

// TestCorefileContainsDohCanaryAndProviderTemplates verifies that the shared
// CoreDNS configuration suppresses the Firefox DoH canary domain and the
// curated DoH/DoT provider domains for every query type and class before the
// generic HTTPS/SVCB NODATA templates and the cache.
func TestCorefileContainsDohCanaryAndProviderTemplates(t *testing.T) {
	path := t.TempDir() + "/Corefile"
	if err := writeCorefile(path, "hosts", getDefaultConfig()); err != nil {
		t.Fatal(err)
	}
	got := getContent(path)

	canaryTemplate := "template ANY ANY use-application-dns.net {\n\t\trcode NXDOMAIN\n\t}"
	if !strings.Contains(got, canaryTemplate) {
		t.Errorf("missing DoH canary NXDOMAIN template in Corefile:\n%s", got)
	}

	var providerDomains []string
	providerTemplateIndex := -1
	for _, line := range strings.Split(got, "\n") {
		trimmed := strings.TrimSpace(line)
		if !strings.HasPrefix(trimmed, "template ANY ANY ") {
			continue
		}
		fields := strings.Fields(trimmed)
		if len(fields) < 5 || fields[len(fields)-1] != "{" {
			t.Fatalf("unexpected template line: %q", line)
		}
		domains := fields[3 : len(fields)-1]
		if slices.Contains(domains, "use-application-dns.net") {
			continue
		}
		if providerTemplateIndex == -1 {
			providerTemplateIndex = strings.Index(got, trimmed)
		}
		providerDomains = append(providerDomains, domains...)
	}
	for _, domain := range requiredDohBypassDomains {
		if !slices.Contains(providerDomains, domain) {
			t.Errorf("missing DoH/DoT provider domain %q in Corefile:\n%s", domain, got)
		}
	}
	if strings.Count(got, "\t\trcode NXDOMAIN") != 2 {
		t.Errorf("expected exactly two NXDOMAIN template blocks in Corefile:\n%s", got)
	}

	canaryIndex := strings.Index(got, "template ANY ANY use-application-dns.net")
	httpsIndex := strings.Index(got, "template IN HTTPS")
	svcbIndex := strings.Index(got, "template IN SVCB")
	cacheIndex := strings.Index(got, "cache 30")
	cacheStatsIndex := strings.Index(got, "cachestats")
	if canaryIndex < 0 || providerTemplateIndex < 0 || httpsIndex < 0 || svcbIndex < 0 || cacheIndex < 0 || cacheStatsIndex < 0 {
		t.Fatalf("missing expected Corefile directives:\n%s", got)
	}
	if !(canaryIndex < httpsIndex && providerTemplateIndex < httpsIndex && httpsIndex < svcbIndex && svcbIndex < cacheStatsIndex && cacheStatsIndex < cacheIndex) {
		t.Errorf("NXDOMAIN templates must precede HTTPS/SVCB templates, cachestats and cache:\n%s", got)
	}
}

func TestPlainBootstrapResolvers(t *testing.T) {
	cfg := DnsServerConfig{ResolverConfigs: map[string]ResolverConfig{
		"custom": {NameServers: []NameServer{
			{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53},
			{Protocol: "UDP", Address: parseIP("::1"), Port: 53},
			{Protocol: "UDP", Address: parseIP("2606:4700:4700::1111"), Port: 53},
		}},
		"dhcp": {NameServers: []NameServer{
			{Protocol: "UDP", Address: parseIP("192.168.0.1"), Port: 53},
			{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53},
			{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: 53},
			{Protocol: "TCP", Address: parseIP("192.168.0.2"), Port: 5353},
			{Protocol: "DOT", Address: parseIP("8.8.8.8"), Port: 853},
		}},
	}}
	got := plainBootstrapResolvers(cfg)
	want := []string{"1.1.1.1", "2606:4700:4700::1111", "192.168.0.1", "192.168.0.2:5353"}
	if !slices.Equal(got, want) {
		t.Fatalf("got %v, want %v", got, want)
	}
}

// TestUpdateConfig starts with an unconnected database and verifies that
// the default configuration is written.
// Then the configuration is updated via the Redis channel "dns_config".
func TestUpdateConfig(t *testing.T) {
	md := NewMockDatabase()
	updater := ConfigUpdater{
		corefile:  "Corefile-test",
		hostsfile: "hosts-test",
		db:        md,
	}
	updater.Start()
	// Since the database is down and there is no existing config,
	// we expect the default config to be written:
	defaultConfigExpected := getContent("testdata/Corefile-default")
	defaultConfigGot := getContent(updater.corefile)
	if defaultConfigGot != defaultConfigExpected {
		t.Errorf("Default Corefile mismatch!\nExpected:\n>>%s<<\nbut got:\n>>%s<<\n", defaultConfigExpected, defaultConfigGot)
	}
	defer os.Remove(updater.corefile)
	defer os.Remove(updater.hostsfile)
	// Now the database is running
	md.connected = true

	sigChan := make(chan os.Signal, 1)
	signal.Notify(sigChan, syscall.SIGUSR1)
	md.channel <- "update"
	close(md.channel)
	// wait for the USR1 signal that the updater sends to the process
	select {
	case <-sigChan:
		signal.Stop(sigChan)
		close(sigChan)
	case <-time.After(3 * time.Second):
		t.Errorf("Timeout waiting for USR1 signal")
	}

	// check Corefile
	expected := getContent("testdata/Corefile")
	got := getContent(updater.corefile)
	if got != expected {
		t.Errorf("Corefile mismatch!\nExpected:\n>>%s<<\nbut got:\n>>%s<<\n", expected, got)
	}

	// check hosts file
	gotEntries := parseHosts(updater.hostsfile)
	expectedEntries := []hostsEntry{
		{"139.59.206.208", []string{"controlbar.eblocker.org"}},
		{"192.168.0.1", []string{"fritz.box"}},
		{"192.168.0.2", []string{"dnscheck.eblocker.com", "dnscheck.eblocker.org", "eblocker.box"}},
		{"fd00::f:b:1:2", []string{"fritz.box"}},
		{"fe80::e:b:10:c", []string{"dnscheck.eblocker.com", "dnscheck.eblocker.org", "eblocker.box"}},
	}
	if !slices.EqualFunc(gotEntries, expectedEntries, equalHostsEntries) {
		t.Errorf("Hosts file mismatch!\nExpected: %v\nbut got:  %v", expectedEntries, gotEntries)
	}
}

func TestProviderResolversRenderDualStackViews(t *testing.T) {
	raw, err := os.ReadFile("testdata/DnsServerConfig.json")
	if err != nil {
		t.Fatal(err)
	}
	var cfg DnsServerConfig
	if err := json.Unmarshal(raw, &cfg); err != nil {
		t.Fatal(err)
	}
	cfg.ResolverConfigs["wgprovider-1"] = ResolverConfig{
		NameServers: []NameServer{{Address: parseIP("10.99.0.53"), Port: 53}},
	}
	cfg.ResolverConfigs["wgprovider-1-v6"] = ResolverConfig{
		NameServers: []NameServer{{Address: parseIP("2001:db8::53"), Port: 53}},
	}
	cfg.ResolverConfigNameByIp["192.168.0.50"] = "wgprovider-1"
	cfg.ResolverConfigNameByIp["2001:db8:1::50"] = "wgprovider-1-v6"
	out, err := generateCorefile("hosts-provider", cfg)
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{
		"(resolver_wgprovider-1) {",
		"forward . 10.99.0.53:53",
		"(resolver_wgprovider-1-v6) {",
		"forward . [2001:db8::53]:53",
		"view wgprovider-1_pass {",
		"view wgprovider-1-v6_pass {",
		"import resolver_wgprovider-1\n",
		"import resolver_wgprovider-1-v6\n",
		"192.168.0.50",
		"2001:db8:1::50",
	} {
		if !strings.Contains(out, want) {
			t.Fatalf("generated Corefile missing %q:\n%s", want, out)
		}
	}
}

func TestStrictTorBlockedIpsRenderRefusedViewWithoutForward(t *testing.T) {
	cfg := DnsServerConfig{
		DefaultResolver: "custom",
		ResolverConfigs: map[string]ResolverConfig{
			"custom": {NameServers: []NameServer{{Address: netip.MustParseAddr("192.0.2.53"), Port: 53}}},
			"tor":    {NameServers: []NameServer{{Address: netip.MustParseAddr("127.0.0.1"), Port: 9053}}},
		},
		ResolverConfigNameByIp: map[string]string{
			"192.168.0.50": "tor",
			"192.168.0.51": "custom",
			"192.168.0.52": "tor",
		},
		StrictTorBlockedIps: []string{"192.168.0.50", "2001:db8::50"},
	}
	out, err := generateCorefile("hosts-strict", cfg)
	if err != nil {
		t.Fatal(err)
	}
	resolverStart := strings.Index(out, "(resolver_tor_strict_blocked) {")
	if resolverStart < 0 {
		t.Fatalf("missing strict blocked resolver block:\n%s", out)
	}
	resolverEnd := strings.Index(out[resolverStart:], "\n}\n")
	if resolverEnd < 0 {
		t.Fatalf("unterminated strict blocked resolver block:\n%s", out)
	}
	resolverBlock := out[resolverStart : resolverStart+resolverEnd+3]
	for _, want := range []string{"strictrefuse", "rcode REFUSED"} {
		if !strings.Contains(resolverBlock, want) {
			t.Fatalf("strict resolver block missing %q:\n%s", want, resolverBlock)
		}
	}
	if strings.Contains(resolverBlock, "forward") {
		t.Fatalf("strict resolver block must not forward:\n%s", resolverBlock)
	}
	view := blockContaining(out, "view tor_strict_blocked_pass")
	if view == "" {
		t.Fatalf("missing tor_strict_blocked view:\n%s", out)
	}
	for _, want := range []string{"192.168.0.50", "2001:db8::50", "import resolver_tor_strict_blocked"} {
		if !strings.Contains(view, want) {
			t.Fatalf("blocked view missing %q:\n%s", want, view)
		}
	}
	if strings.Contains(view, "2a00:1111::beef") || strings.Contains(view, "192.168.0.51") {
		t.Fatalf("unlisted client must not be captured by blocked view:\n%s", view)
	}
	if strings.Contains(view, "forward") {
		t.Fatalf("blocked view must not contain forward:\n%s", view)
	}
	// The blocked IP overrides its normal resolver mapping.
	torView := blockContaining(out, "view tor_pass")
	if strings.Contains(torView, "192.168.0.50") {
		t.Fatalf("blocked IP must not remain in regular tor view:\n%s", torView)
	}
	if !strings.Contains(torView, "192.168.0.52") || !strings.Contains(torView, "import resolver_tor") {
		t.Fatalf("regular tor view missing non-blocked IP or resolver_tor:\n%s", torView)
	}
}

func TestNoStrictBlockedIpsRendersNoBlockedView(t *testing.T) {
	raw, err := os.ReadFile("testdata/DnsServerConfig.json")
	if err != nil {
		t.Fatal(err)
	}
	var cfg DnsServerConfig
	if err := json.Unmarshal(raw, &cfg); err != nil {
		t.Fatal(err)
	}
	out, err := generateCorefile("hosts-none", cfg)
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(out, "tor_strict_blocked") {
		t.Fatalf("unexpected strict blocked view without blocked IPs:\n%s", out)
	}
}
