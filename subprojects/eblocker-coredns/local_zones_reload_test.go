package main

import (
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/miekg/dns"
)

func TestUpdateConfigRollsBackHostsWhenCorefileWriteFails(t *testing.T) {
	dir := t.TempDir()
	coreDir := filepath.Join(dir, "core-dir")
	if err := os.Mkdir(coreDir, 0755); err != nil {
		t.Fatal(err)
	}
	hostsPath := filepath.Join(dir, "hosts")
	if err := os.WriteFile(hostsPath, []byte("old-hosts"), 0644); err != nil {
		t.Fatal(err)
	}
	updater := ConfigUpdater{corefile: coreDir, hostsfile: hostsPath}
	config := testConfigWithZones([]LocalDnsZone{{
		Enabled:       true,
		Zone:          "fritz.box",
		TargetAddress: "192.168.0.1",
		Port:          53,
	}})
	configJson, err := json.Marshal(config)
	if err != nil {
		t.Fatal(err)
	}
	if err := updater.updateConfigWithReload(string(configJson), false); err == nil {
		t.Fatal("expected Corefile write failure")
	}
	if got := getContent(hostsPath); got != "old-hosts" {
		t.Fatalf("hosts file was not rolled back: %q", got)
	}
	if updater.lastConfigJson != "" {
		t.Fatalf("lastConfigJson must not be set after failed write")
	}
}

func TestReloadFailureRollsBackFilesAndKeepsCoreDNSOperational(t *testing.T) {
	external := startControlledResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{
			Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30},
			A:   net.ParseIP("203.0.113.44").To4(),
		}}
		_ = w.WriteMsg(resp)
	}, nil)
	_, extPort := basicZoneConfigForAddr(external.addr)
	goodConfig := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{{Protocol: "UDP", Address: parseIP("127.0.0.1"), Port: extPort}},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
	}
	dir := t.TempDir()
	var contents []byte
	instance, server, _ := startCoreDNSWithRetry(t, 1, func(ports []int) []byte {
		contents = newLocalZoneTestCorefile(t, dir, goodConfig, "", ports[0], "")
		return contents
	})
	t.Cleanup(func() { _ = instance.Stop() })

	resp := queryDNS(t, server, "before.example.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
		t.Fatalf("baseline query failed: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	corePath := filepath.Join(dir, "Corefile")
	hostsPath := filepath.Join(dir, "hosts")
	if err := os.WriteFile(corePath, contents, 0644); err != nil {
		t.Fatal(err)
	}
	updater := ConfigUpdater{corefile: corePath, hostsfile: hostsPath}
	// This configuration passes generator validation but produces an invalid
	// forward stanza (no upstream servers), so caddy Restart must fail.
	badConfig := DnsServerConfig{
		DefaultResolver: "test",
		ResolverConfigs: map[string]ResolverConfig{
			"test": {
				NameServers: []NameServer{},
				Options:     map[string]string{optionResolverStats: omitResolverStats},
			},
		},
	}
	badJson, err := json.Marshal(badConfig)
	if err != nil {
		t.Fatal(err)
	}
	if err := updater.updateConfigWithReload(string(badJson), true); err == nil {
		t.Fatal("expected reload/apply failure")
	}
	if got := getContent(corePath); !strings.Contains(got, "203.0.113") && got != string(contents) {
		t.Fatalf("Corefile was not rolled back on reload failure")
	}
	if got := getContent(corePath); got != string(contents) {
		t.Fatalf("Corefile differs from before failed reload")
	}
	if updater.lastConfigJson != "" {
		t.Fatalf("lastConfigJson must not be set after failed reload")
	}
	resp = queryDNS(t, server, "after.example.", dns.TypeA, false, true)
	if resp.Rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Answer[0].(*dns.A).A.String() != "203.0.113.44" {
		t.Fatalf("CoreDNS not operational after failed reload: rcode=%s answers=%v", dns.RcodeToString[resp.Rcode], resp.Answer)
	}
	_ = time.Now()
}
