package main

import (
	"encoding/json"
	"os"
	"strings"
	"testing"
)

func testConfigWithZones(zones []LocalDnsZone) DnsServerConfig {
	return DnsServerConfig{
		DefaultResolver: "custom",
		ResolverConfigs: map[string]ResolverConfig{
			"custom": {NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("1.1.1.1"), Port: 53}}, Options: map[string]string{optionResolverStats: omitResolverStats}},
			"dhcp":   {NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("192.168.0.1"), Port: 53}}, Options: map[string]string{optionResolverStats: omitResolverStats}},
			"tor":    {NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: 9053}}, Options: map[string]string{optionResolverStats: omitResolverStats}},
			"vpn-4":  {NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("10.96.0.1"), Port: 53}}, Options: map[string]string{optionResolverStats: omitResolverStats}},
		},
		ResolverConfigNameByIp: map[string]string{
			"192.168.0.7": "tor",
			"192.168.0.5": "vpn-4",
		},
		FilteredPeers: []string{"192.168.0.9"},
		LocalDnsZones: zones,
	}
}

func TestCorefileWithoutLocalZonesIsUnchanged(t *testing.T) {
	configJson := getContent("testdata/DnsServerConfig.json")
	var config DnsServerConfig
	if err := json.Unmarshal([]byte(configJson), &config); err != nil {
		t.Fatal(err)
	}
	baseline, err := generateCorefile("hosts-test", config)
	if err != nil {
		t.Fatal(err)
	}
	if baseline != getContent("testdata/Corefile") {
		t.Fatalf("baseline Corefile differs from fixture")
	}
	config.LocalDnsZones = []LocalDnsZone{}
	empty, err := generateCorefile("hosts-test", config)
	if err != nil {
		t.Fatal(err)
	}
	if empty != baseline {
		t.Fatalf("empty local zone list changed Corefile")
	}
	config.LocalDnsZones = []LocalDnsZone{{
		Enabled:       false,
		Zone:          "fritz.box",
		TargetAddress: "192.168.0.1",
		Port:          53,
	}}
	disabled, err := generateCorefile("hosts-test", config)
	if err != nil {
		t.Fatal(err)
	}
	if disabled != baseline {
		t.Fatalf("disabled local zone changed Corefile:\n%s", disabled)
	}
}

func TestGenerateLocalZonesPerView(t *testing.T) {
	config := testConfigWithZones([]LocalDnsZone{
		{
			Enabled:       true,
			Zone:          "Fritz.Box.",
			TargetAddress: "192.168.0.1",
			Port:          53,
			Description:   "Router",
		},
		{
			Enabled:       true,
			Zone:          "lan.example",
			TargetAddress: "fd00::1",
			Port:          5353,
			AllowTor:      true,
		},
		{
			Enabled:       false,
			Zone:          "disabled.example",
			TargetAddress: "192.168.0.2",
			Port:          53,
		},
	})
	content, err := generateCorefile("hosts", config)
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(content, "disabled.example") {
		t.Fatalf("disabled zone must not be emitted:\n%s", content)
	}
	if strings.Contains(content, "Router") {
		t.Fatalf("description must not be emitted into Corefile:\n%s", content)
	}
	if !strings.Contains(content, "rule fritz.box. 192.168.0.1 53") {
		t.Fatalf("missing normalized rule:\n%s", content)
	}
	if !strings.Contains(content, "rule lan.example. fd00::1 5353") {
		t.Fatalf("missing ULA rule:\n%s", content)
	}
	// Longest zone first within a block.
	if strings.Index(content, "rule fritz.box.") > strings.Index(content, "rule lan.example.") {
		// Different label counts are both 2/2; lexical order puts fritz before lan anyway.
		if strings.Index(content, "fritz.box.") > strings.Index(content, "lan.example.") {
			t.Fatalf("unexpected rule order:\n%s", content)
		}
	}

	// The filtered custom_deny view keeps domainfilter/filterstats and gets localzones with filter deny.
	denyBlock := blockContaining(content, "view custom_deny")
	if denyBlock == "" {
		t.Fatalf("missing custom_deny view:\n%s", content)
	}
	for _, want := range []string{"domainfilter localhost:7777 deny", "filterstats", "localzones {", "filter deny localhost:7777", "rule fritz.box. 192.168.0.1 53"} {
		if !strings.Contains(denyBlock, want) {
			t.Errorf("custom_deny block missing %q:\n%s", want, denyBlock)
		}
	}

	// Tor view: lan.example allowed (allowTor), fritz.box denied.
	torBlock := blockContaining(content, "view tor_pass")
	if torBlock == "" {
		t.Fatalf("missing tor_pass view:\n%s", content)
	}
	if !strings.Contains(torBlock, "rule lan.example. fd00::1 5353") {
		t.Errorf("tor view missing explicitly allowed zone:\n%s", torBlock)
	}
	if !strings.Contains(torBlock, "deny fritz.box.") {
		t.Errorf("tor view must deny non-allowed zone without forwarding:\n%s", torBlock)
	}
	if strings.Contains(torBlock, "rule fritz.box.") {
		t.Errorf("tor view must not route fritz.box without allowTor:\n%s", torBlock)
	}

	// VPN view: fritz.box allowed by default? No, allowVpn defaults false -> denied;
	// lan.example is not allowVpn -> denied too.
	vpnBlock := blockContaining(content, "view vpn-4_pass")
	if vpnBlock == "" {
		t.Fatalf("missing vpn-4_pass view:\n%s", content)
	}
	for _, want := range []string{"deny fritz.box.", "deny lan.example."} {
		if !strings.Contains(vpnBlock, want) {
			t.Errorf("vpn view missing %q:\n%s", want, vpnBlock)
		}
	}
	if strings.Contains(vpnBlock, "rule ") {
		t.Errorf("vpn view must not route zones without explicit allowVpn:\n%s", vpnBlock)
	}

	// Global and standard views include rules without filter option.
	globalBlock := lastBlock(content)
	if !strings.Contains(globalBlock, "localzones {") || !strings.Contains(globalBlock, "rule fritz.box. 192.168.0.1 53") {
		t.Errorf("global block missing local zones:\n%s", globalBlock)
	}
	if strings.Contains(globalBlock, "filter ") {
		t.Errorf("global pass view must not configure a filter action:\n%s", globalBlock)
	}
}

func TestLocalZonesAllowVpnFlag(t *testing.T) {
	config := testConfigWithZones([]LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "192.168.0.1",
		Port:          53,
		AllowVpn:      true,
	}})
	content, err := generateCorefile("hosts", config)
	if err != nil {
		t.Fatal(err)
	}
	vpnBlock := blockContaining(content, "view vpn-4_pass")
	if !strings.Contains(vpnBlock, "rule fritz.box. 192.168.0.1 53") {
		t.Errorf("vpn view missing explicitly allowed zone:\n%s", vpnBlock)
	}
	torBlock := blockContaining(content, "view tor_pass")
	if !strings.Contains(torBlock, "deny fritz.box.") {
		t.Errorf("tor view must still deny zone without allowTor:\n%s", torBlock)
	}
}

func blockContaining(content, marker string) string {
	index := strings.Index(content, marker)
	if index < 0 {
		return ""
	}
	start := strings.LastIndex(content[:index], ".:5300 {")
	if start < 0 {
		return ""
	}
	end := strings.Index(content[start:], "\n}\n")
	if end < 0 {
		return content[start:]
	}
	return content[start : start+end+2]
}

func lastBlock(content string) string {
	start := strings.LastIndex(content, ".:5300 {")
	if start < 0 {
		return ""
	}
	return content[start:]
}

func TestInvalidLocalZonesRejectedWithoutReplacingCorefile(t *testing.T) {
	dir := t.TempDir()
	corePath := dir + "/Corefile"
	hostsPath := dir + "/hosts"
	if err := os.WriteFile(corePath, []byte("existing-corefile"), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(hostsPath, []byte("existing-hosts"), 0644); err != nil {
		t.Fatal(err)
	}
	invalidCases := []LocalDnsZone{
		{Enabled: true, Zone: ".", TargetAddress: "192.168.0.1", Port: 53},
		{Enabled: true, Zone: "*.fritz.box", TargetAddress: "192.168.0.1", Port: 53},
		{Enabled: true, Zone: "fritz.box", TargetAddress: "8.8.8.8", Port: 53},
		{Enabled: true, Zone: "fritz.box", TargetAddress: "fe80::1", Port: 53},
		{Enabled: true, Zone: "fritz.box", TargetAddress: "127.0.0.1", Port: 5300},
		{Enabled: true, Zone: "fritz.box", TargetAddress: "192.168.0.1", Port: 70000},
	}
	config := testConfigWithZones([]LocalDnsZone{invalidCases[0]})
	config.LocalDnsZones = append(config.LocalDnsZones, invalidCases[1:]...)
	if err := writeCorefile(corePath, hostsPath, config); err == nil {
		t.Fatal("expected invalid local zones to be rejected")
	}
	if got := getContent(corePath); got != "existing-corefile" {
		t.Fatalf("Corefile was modified on invalid config: %q", got)
	}
	if got := getContent(hostsPath); got != "existing-hosts" {
		t.Fatalf("hosts file was modified on invalid config: %q", got)
	}
}

func TestDuplicateLocalZoneRejected(t *testing.T) {
	config := testConfigWithZones([]LocalDnsZone{
		{Enabled: true, Zone: "fritz.box", TargetAddress: "192.168.0.1", Port: 53},
		{Enabled: false, Zone: "FRITZ.BOX.", TargetAddress: "192.168.0.2", Port: 53},
	})
	if _, err := generateCorefile("hosts", config); err == nil {
		t.Fatal("expected duplicate zone to be rejected")
	}
}

func TestOwnAddressRejectedInLocalZones(t *testing.T) {
	config := testConfigWithZones([]LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "192.168.0.2",
		Port:          53,
	}})
	config.LocalDnsRecords = []LocalDnsRecord{{
		Name:      "eblocker.box",
		Builtin:   true,
		IpAddress: parseIP("192.168.0.2"),
	}}
	if _, err := generateCorefile("hosts", config); err == nil {
		t.Fatal("expected own eBlocker address to be rejected")
	}
}

func TestUpdateConfigInvalidLocalZonesKeepsPreviousFiles(t *testing.T) {
	dir := t.TempDir()
	updater := ConfigUpdater{corefile: dir + "/Corefile", hostsfile: dir + "/hosts"}
	validConfig := testConfigWithZones([]LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "192.168.0.1",
		Port:          53,
	}})
	validJson, err := json.Marshal(validConfig)
	if err != nil {
		t.Fatal(err)
	}
	if err := updater.updateConfigWithReload(string(validJson), false); err != nil {
		t.Fatal(err)
	}
	coreBefore := getContent(updater.corefile)
	hostsBefore := getContent(updater.hostsfile)
	lastBefore := updater.lastConfigJson

	invalidConfig := testConfigWithZones([]LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "8.8.8.8",
		Port:          53,
	}})
	invalidJson, err := json.Marshal(invalidConfig)
	if err != nil {
		t.Fatal(err)
	}
	if err := updater.updateConfigWithReload(string(invalidJson), false); err == nil {
		t.Fatal("expected invalid update to fail")
	}
	if got := getContent(updater.corefile); got != coreBefore {
		t.Fatalf("Corefile changed on rejected update")
	}
	if got := getContent(updater.hostsfile); got != hostsBefore {
		t.Fatalf("hosts file changed on rejected update")
	}
	if updater.lastConfigJson != lastBefore {
		t.Fatalf("lastConfigJson changed on rejected update")
	}
}

func TestLocalZonesDirectiveOrder(t *testing.T) {
	indexOf := func(name string) int {
		for i, directive := range directives {
			if directive == name {
				return i
			}
		}
		return -1
	}
	hosts := indexOf("hosts")
	domainfilter := indexOf("domainfilter")
	template := indexOf("template")
	localzones := indexOf("localzones")
	cache := indexOf("cache")
	forward := indexOf("forward")
	if !(hosts < domainfilter && domainfilter < template && template < localzones && localzones < cache && cache < forward) {
		t.Fatalf("unexpected directive order: hosts=%d domainfilter=%d template=%d localzones=%d cache=%d forward=%d",
			hosts, domainfilter, template, localzones, cache, forward)
	}
}
