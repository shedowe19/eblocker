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
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"syscall"
	"time"

	"github.com/coredns/caddy"
	log "github.com/coredns/coredns/plugin/pkg/log"
	"github.com/eblocker/eblocker-coredns/cachestats"
	"github.com/eblocker/eblocker-coredns/localzones"
	"github.com/redis/go-redis/v9"
)

const (
	localPort           = 5300
	debugEnabled        = false // show debug messages?
	cacheTTL            = 30
	redisAddress        = "localhost:6379"
	redisRetrySec       = 15 // seconds to wait before retrying to subscribe to Redis channel
	channelName         = "dns_config"
	filterService       = "localhost:7777" // address of Icapserver's domain filter service
	optionResolverStats = "stats"
	omitResolverStats   = "omit"
)

type Database interface {
	Query(ctx context.Context, query string) (string, error)
	Subscribe(ctx context.Context, channelName string) (<-chan string, error)
}

type RedisDatabase struct {
	client redis.Client
}

type ConfigUpdater struct {
	corefile       string
	hostsfile      string
	lastConfigJson string
	db             Database
}

// NewConfigUpdater creates a default ConfigUpdater with a Redis client.
func NewConfigUpdater() *ConfigUpdater {
	return &ConfigUpdater{
		corefile:  "Corefile",
		hostsfile: "hosts",
		db: &RedisDatabase{
			client: *redis.NewClient(&redis.Options{
				Addr: redisAddress,
			}),
		},
	}
}

// The following types are used to parse the JSON configuration
// stored under the Redis key "DnsServerConfig".
type NameServer struct {
	Protocol string
	Address  netip.Addr
	Port     uint16
}
type ResolverConfig struct {
	NameServers []NameServer
	Options     map[string]string
}
type SecureDnsConfig struct {
	Transport      string
	Provider       string
	ValidateDnssec bool
	DotServers     []string
	DohServers     []string
	PlainServers   []string
	PlainMode      string
	DotMode        string
	DohMode        string
}
type LocalDnsRecord struct {
	Name          string
	Builtin       bool
	Hidden        bool
	IpAddress     netip.Addr
	Ip6Address    netip.Addr
	VpnIpAddress  netip.Addr
	VpnIp6Address netip.Addr
}
type LocalDnsZone struct {
	Enabled       bool
	Zone          string
	TargetAddress string
	Port          int
	Description   string
	InterfaceName string
	AllowTor      bool
	AllowVpn      bool
}
type DnsServerConfig struct {
	DefaultResolver           string
	ResolverConfigs           map[string]ResolverConfig
	SecureDns                 *SecureDnsConfig
	ResolverConfigNameByIp    map[string]string
	StrictTorBlockedIps       []string
	LocalDnsRecords           []LocalDnsRecord
	LocalDnsZones             []LocalDnsZone
	FilteredPeers             []string
	FilteredPeersDefaultAllow []string
	AccessDeniedIp            netip.Addr
	VpnSubnetIp               netip.Addr
	VpnSubnetNetmask          netip.Addr
}

type compiledZone struct {
	zone     string
	target   localzones.Target
	allowTor bool
	allowVpn bool
}

// ownIPs collects eBlocker's own addresses from builtin local DNS records so
// local zone rules cannot target an eBlocker listener/address.
func ownIPs(config DnsServerConfig) []netip.Addr {
	var ips []netip.Addr
	for _, record := range config.LocalDnsRecords {
		if !record.Builtin {
			continue
		}
		for _, addr := range []netip.Addr{record.IpAddress, record.Ip6Address, record.VpnIpAddress, record.VpnIp6Address} {
			if addr.IsValid() {
				ips = append(ips, addr.Unmap())
			}
		}
	}
	return ips
}

// compileLocalZones validates every configured rule (including disabled rules,
// mirroring API/backup validation) and returns normalized compiled zones.
func compileLocalZones(config DnsServerConfig) ([]compiledZone, error) {
	seen := make(map[string]bool, len(config.LocalDnsZones))
	compiled := make([]compiledZone, 0, len(config.LocalDnsZones))
	ips := ownIPs(config)
	for _, rule := range config.LocalDnsZones {
		zone, err := localzones.NormalizeZone(rule.Zone)
		if err != nil {
			return nil, fmt.Errorf("invalid local DNS zone %q: %w", rule.Zone, err)
		}
		if seen[zone] {
			return nil, fmt.Errorf("duplicate local DNS zone %q", zone)
		}
		seen[zone] = true
		port := rule.Port
		if port == 0 {
			port = localzones.DefaultPort
		}
		target, err := localzones.ValidateTarget(rule.TargetAddress, port, rule.InterfaceName, ips)
		if err != nil {
			return nil, fmt.Errorf("invalid target for local DNS zone %q: %w", zone, err)
		}
		if err := localzones.ValidDescription(rule.Description); err != nil {
			return nil, fmt.Errorf("invalid description for local DNS zone %q: %w", zone, err)
		}
		if !rule.Enabled {
			continue
		}
		compiled = append(compiled, compiledZone{
			zone:     zone,
			target:   target,
			allowTor: rule.AllowTor,
			allowVpn: rule.AllowVpn,
		})
	}
	return compiled, nil
}

// Start makes sure that there is a configuration for CoreDNS.
// It tries to subscribe to Redis for configuration updates.
func (updater *ConfigUpdater) Start() error {
	// try to get initial config from redis
	if err := updater.reloadInitialConfig(context.Background()); err != nil {
		log.Errorf("Could not get initial config from redis: %v", err)

		if regularFileExists(updater.corefile) {
			log.Info("Continuing with existing Corefile")
		} else {
			// if all else fails: use default config
			defaultConfig := getDefaultConfig()
			if err := writeCorefile(updater.corefile, updater.hostsfile, defaultConfig); err != nil {
				log.Errorf("Could not even write Corefile with default configuration: %v. Giving up.", err)
				return err
			} else {
				log.Infof("Continuing with default config. Resolvers: %v", defaultConfig.ResolverConfigs)
			}
		}
	}
	go updater.subscribeForUpdates()
	return nil
}

// logCurrentWorkingDirectory gives more information in case writing the Corefile failed.
func logCurrentWorkingDirectory() {
	if workingDir, err := os.Getwd(); err != nil {
		log.Errorf("Could not get current working directory: %v", err)
	} else {
		log.Errorf("Current working directory: %s", workingDir)
	}
}

// regularFileExists returns true if the file exists and is not a directory.
func regularFileExists(filename string) bool {
	info, err := os.Stat(filename)
	if os.IsNotExist(err) {
		return false
	}
	if err == nil && !info.IsDir() {
		return true
	}
	if err != nil {
		log.Errorf("Could not find out whether %s exists: %v", filename, err)
	}
	return false
}

// getDefaultConfig returns the default DnsServerConfig that can be used
// if no specific configuration can be found.
// It just forwards everything to 1.1.1.1 or 9.9.9.9
func getDefaultConfig() DnsServerConfig {
	return DnsServerConfig{
		DefaultResolver: "default",
		ResolverConfigs: map[string]ResolverConfig{
			"default": {
				[]NameServer{
					{"UDP", netip.AddrFrom4([4]byte{1, 1, 1, 1}), 53},
					{"UDP", netip.AddrFrom4([4]byte{9, 9, 9, 9}), 53},
				},
				map[string]string{
					// Don't collect resolver stats because Redis is probably down:
					optionResolverStats: omitResolverStats,
				},
			},
		},
	}
}

// subscribeForUpdates subscribes to the "dns_config" Redis channel and
// processes incoming messages.
func (updater *ConfigUpdater) subscribeForUpdates() {
	ctx := context.Background()

	var channel <-chan string
	var err error
	for {
		channel, err = updater.db.Subscribe(ctx, channelName)
		if err != nil {
			log.Errorf("Could not subscribe to dns_config channel: %v. Will re-try in %d seconds", err, redisRetrySec)
			time.Sleep(redisRetrySec * time.Second)
		} else {
			log.Info("Subscribed to channel dns_config")
			break
		}
	}

	// Consume messages.
	for msg := range channel {
		log.Debugf("Received message from channel %s, message: %s", channelName, msg)
		switch msg {
		case "update":
			if err := updater.reloadConfig(ctx); err != nil {
				log.Errorf("Could not reload config: %v", err)
			}
		case "flush":
			updater.flushCache()
		default:
			log.Warningf("Ignoring unknown message in channel %s: %s", channelName, msg)
		}
	}
}

// reloadConfig loads the JSON object "DnsServerConfig" from the database and
// updates the CoreDNS configuration.
func (updater *ConfigUpdater) reloadConfig(ctx context.Context) error {
	configJson, err := updater.db.Query(ctx, "DnsServerConfig")
	if err != nil {
		log.Error("Could not get DnsServerConfig from database")
		return err
	}

	return updater.updateConfig(configJson)
}

// reloadInitialConfig loads the configuration before CoreDNS has started. It
// writes the generated files atomically but does not trigger a reload yet,
// because CoreDNS reads the Corefile right after Start returns.
func (updater *ConfigUpdater) reloadInitialConfig(ctx context.Context) error {
	configJson, err := updater.db.Query(ctx, "DnsServerConfig")
	if err != nil {
		log.Error("Could not get DnsServerConfig from database")
		return err
	}
	return updater.updateConfigWithReload(configJson, false)
}

// updateConfig writes the CoreDNS configuration files (if the given JSON has
// changed since the last call) and applies them to CoreDNS.
func (updater *ConfigUpdater) updateConfig(configJson string) error {
	return updater.updateConfigWithReload(configJson, true)
}

func (updater *ConfigUpdater) updateConfigWithReload(configJson string, reload bool) error {
	if updater.lastConfigJson == configJson {
		log.Debugf("Not updating config because JSON has not changed")
		return nil
	}
	var dnsConfig DnsServerConfig
	err := json.Unmarshal([]byte(configJson), &dnsConfig)
	if err != nil {
		log.Errorf("Could not parse JSON: %v", err)
		return err
	}

	// Generate and validate everything before touching the running files.
	coreContent, err := generateCorefile(updater.hostsfile, dnsConfig)
	if err != nil {
		log.Errorf("Could not generate %v: %v", updater.corefile, err)
		return err
	}
	hostsContent := generateHostsFile(dnsConfig.LocalDnsRecords)

	oldCore := backupFile(updater.corefile)
	oldHosts := backupFile(updater.hostsfile)
	if err := writeFileAtomic(updater.hostsfile, hostsContent); err != nil {
		log.Errorf("Could not write %v: %v", updater.hostsfile, err)
		return err
	}
	if err := writeFileAtomic(updater.corefile, coreContent); err != nil {
		log.Errorf("Could not write %v: %v", updater.corefile, err)
		_ = restoreFile(oldHosts)
		return err
	}
	if reload {
		if err := reloadCoreDNSWithContent([]byte(coreContent), updater.corefile); err != nil {
			log.Errorf("Could not apply CoreDNS configuration, rolling back: %v", err)
			_ = restoreFile(oldCore)
			_ = restoreFile(oldHosts)
			return err
		}
	}
	updater.lastConfigJson = configJson
	log.Info("Successfully updated config. Notifying CoreDNS...")
	return nil
}

func reloadCoreDNS() {
	// Notify the DNS server to reload its config
	if err := syscall.Kill(syscall.Getpid(), syscall.SIGUSR1); err != nil {
		log.Errorf("Could not send CoreDNS the USR1 signal: %v", err)
	}
}

// reloadCoreDNSWithContent restarts the running CoreDNS instance
// synchronously when one exists so that a failed apply can be rolled back
// immediately (caddy keeps the old instance running when Restart fails). When
// no instance is running yet (e.g. unit tests), fall back to SIGUSR1.
func reloadCoreDNSWithContent(contents []byte, coreFile string) error {
	instances := caddy.Instances()
	if len(instances) == 0 {
		reloadCoreDNS()
		return nil
	}
	input := caddy.CaddyfileInput{
		Contents:       contents,
		Filepath:       coreFile,
		ServerTypeName: "dns",
	}
	_, err := instances[len(instances)-1].Restart(input)
	return err
}

type fileBackup struct {
	path    string
	existed bool
	content []byte
}

func backupFile(path string) fileBackup {
	data, err := os.ReadFile(path)
	if err != nil {
		return fileBackup{path: path}
	}
	return fileBackup{path: path, existed: true, content: data}
}

func restoreFile(backup fileBackup) error {
	if !backup.existed {
		err := os.Remove(backup.path)
		if os.IsNotExist(err) {
			return nil
		}
		return err
	}
	return writeFileAtomic(backup.path, string(backup.content))
}

// writeFileAtomic writes content to a temporary file in the same directory and
// renames it over filename, so readers never see a partially written file.
func writeFileAtomic(filename, content string) error {
	dir := filepath.Dir(filename)
	tmp, err := os.CreateTemp(dir, "."+filepath.Base(filename)+".tmp-")
	if err != nil {
		return err
	}
	tmpName := tmp.Name()
	cleanup := func() {
		_ = os.Remove(tmpName)
	}
	if _, err := tmp.WriteString(content); err != nil {
		_ = tmp.Close()
		cleanup()
		return err
	}
	if err := tmp.Chmod(0644); err != nil {
		_ = tmp.Close()
		cleanup()
		return err
	}
	if err := tmp.Sync(); err != nil {
		_ = tmp.Close()
		cleanup()
		return err
	}
	if err := tmp.Close(); err != nil {
		cleanup()
		return err
	}
	if err := os.Rename(tmpName, filename); err != nil {
		cleanup()
		return err
	}
	return nil
}

// FilterConfig is used internally to configure the CoreDNS configurations for the view plugin
type FilterConfig struct {
	resolverName string
	clientIPs    []string
	action       string // "pass" (no filter), "deny" (filter, deny on error), "allow" (filter, allow on error)
}

const (
	secureDnsResolverPort = 5354 // Unbound validates DNSSEC on loopback.
	secureDnsUpstreamPort = 5355 // CoreDNS forwards Unbound queries to the selected provider.
)

// dohCanaryDomain is Mozilla's DNS-over-HTTPS canary domain. Firefox disables
// DoH when this domain resolves to NXDOMAIN.
const dohCanaryDomain = "use-application-dns.net"

// dohBypassDomains is a curated list of dedicated DoH/DoT bootstrap hostnames
// (see eblocker/eblocker#133). CoreDNS template zones also match subdomains,
// so a parent zone such as cloudflare-dns.com covers its provider endpoints.
// Only add hostnames that are exclusively used for encrypted DNS bootstrap;
// do not add general provider websites. Secure DNS upstreams configured in
// eBlocker use IP-literal endpoints and are therefore not affected by these
// client-facing NXDOMAIN templates.
var dohBypassDomains = []string{
	"cloudflare-dns.com",
	"mozilla.cloudflare-dns.com",
	"chrome.cloudflare-dns.com",
	"one.one.one.one",
	"dns.google",
	"dns.google.com",
	"dns.quad9.net",
	"dns10.quad9.net",
	"dns11.quad9.net",
	"doh.opendns.com",
	"dns.nextdns.io",
	"doh.dns.sb",
	"dot.dns.sb",
	"doh.sb",
	"dot.sb",
	"dns.adguard-dns.com",
	"dns.adguard.com",
	"doh.cleanbrowsing.org",
	"security-filter-dns.cleanbrowsing.org",
	"family-filter-dns.cleanbrowsing.org",
	"adult-filter-dns.cleanbrowsing.org",
	"dns.mullvad.net",
	"doh.mullvad.net",
	"doh.dns0.eu",
	"dns.dns0.eu",
	"dns.comss.one",
}

// generateCorefile builds the CoreDNS configuration in memory. It validates
// local zone rules and all other configurable fields before anything is
// written, so invalid configurations never replace the active Corefile.
func generateCorefile(hostsFile string, dnsConfig DnsServerConfig) (string, error) {
	zones, err := compileLocalZones(dnsConfig)
	if err != nil {
		return "", err
	}
	secureUpstreams, secureName, err := secureDnsUpstreams(dnsConfig.SecureDns)
	mode := dnsConfig.DefaultResolver
	var plainServers []netip.Addr
	if mode == "secure" && dnsConfig.SecureDns != nil && len(dnsConfig.SecureDns.PlainServers) > 0 {
		plainServers, err = parsePlainServers(dnsConfig.SecureDns.PlainServers)
		if err != nil {
			return "", err
		}
	}
	if err != nil && mode == "secure" {
		return "", err
	}
	if (mode == "secure" || mode == "dot" || mode == "doh") && dnsConfig.SecureDns == nil {
		return "", fmt.Errorf("encrypted DNS resolver selected without configuration")
	}
	var encrypted []encryptedServer
	var bootstrap []string
	if mode == "dot" || mode == "doh" {
		raw := dnsConfig.SecureDns.DotServers
		if mode == "doh" {
			raw = dnsConfig.SecureDns.DohServers
		}
		encrypted, err = parseEncryptedServers(mode, raw)
		if err != nil {
			return "", err
		}
		for _, server := range encrypted {
			if server.hostname {
				bootstrap = plainBootstrapResolvers(dnsConfig)
				if len(bootstrap) == 0 {
					return "", fmt.Errorf("hostname-based encrypted DNS server %q requires at least one plain resolver for bootstrap resolution", server.label)
				}
				break
			}
		}
	}
	var buf strings.Builder
	fmt.Fprintf(&buf, "(shared_config) {\n")
	fmt.Fprintf(&buf, "\ttemplate ANY ANY %s {\n\t\trcode NXDOMAIN\n\t}\n", dohCanaryDomain)
	fmt.Fprintf(&buf, "\ttemplate ANY ANY %s {\n\t\trcode NXDOMAIN\n\t}\n", strings.Join(dohBypassDomains, " "))
	fmt.Fprintf(&buf, "\ttemplate IN HTTPS {\n\t\trcode NOERROR\n\t}\n")
	fmt.Fprintf(&buf, "\ttemplate IN SVCB {\n\t\trcode NOERROR\n\t}\n")
	fmt.Fprintf(&buf, "\tcachestats\n")
	fmt.Fprintf(&buf, "\tcache %d\n", cacheTTL)
	fmt.Fprintf(&buf, "\thosts \"%s\" {\n\t\tfallthrough\n\t}\n", hostsFile)
	if debugEnabled {
		fmt.Fprintf(&buf, "\tlog\n")
		fmt.Fprintf(&buf, "\tpprof\n")
		fmt.Fprintf(&buf, "\tdebug\n")
	}
	fmt.Fprintf(&buf, "\terrors\n")
	fmt.Fprintf(&buf, "\tmetadata\n")
	fmt.Fprintf(&buf, "}\n")
	var resolverNames []string
	for name := range dnsConfig.ResolverConfigs {
		resolverNames = append(resolverNames, name)
	}
	if mode == "secure" || mode == "dot" || mode == "doh" {
		resolverNames = append(resolverNames, mode)
	}
	slices.Sort(resolverNames)
	if len(nonEmptyStrings(dnsConfig.StrictTorBlockedIps)) > 0 {
		fmt.Fprintf(&buf, "(resolver_%s) {\n\t# strict Tor outage: rcode REFUSED\n\tstrictrefuse\n}\n", torStrictBlockedResolver)
	}
	for _, name := range resolverNames {
		if name == "dot" || name == "doh" {
			if dnsConfig.SecureDns.ValidateDnssec {
				fmt.Fprintf(&buf, "(resolver_%s) {\n\tforward . 127.0.0.1:%d {\n\t\tpolicy sequential\n\t}\n}\n", name, secureDnsResolverPort)
			} else {
				writeEncryptedAggregator(&buf, fmt.Sprintf("(resolver_%s)", name), name, len(encrypted), dnsConfig.SecureDns)
			}
			continue
		}
		if name == "secure" {
			if dnsConfig.SecureDns.ValidateDnssec {
				fmt.Fprintf(&buf, "(resolver_secure) {\n\tforward . 127.0.0.1:%d {\n\t\tpolicy sequential\n\t}\n\tresolverstats secure\n}\n", secureDnsResolverPort)
			} else if len(plainServers) > 0 {
				writePlainAggregator(&buf, "(resolver_secure)", plainServers, dnsConfig.SecureDns.PlainMode)
			} else {
				writeSecureForward(&buf, "(resolver_secure)", secureUpstreams, secureName, true)
			}
			continue
		}
		resolver := dnsConfig.ResolverConfigs[name]
		fmt.Fprintf(&buf, "(resolver_%s) {\n\tforward .", name)
		for _, server := range resolver.NameServers {
			fmt.Fprintf(&buf, " %s", netip.AddrPortFrom(server.Address, server.Port))
		}
		var policy string
		switch resolver.Options["order"] {
		case "round_robin":
			policy = "round_robin"
		case "random":
			policy = "random"
		default:
			policy = "sequential"
		}
		fmt.Fprintf(&buf, " {\n")
		fmt.Fprintf(&buf, "\t\tpolicy %s\n\t}\n", policy)
		if resolver.Options[optionResolverStats] != omitResolverStats {
			fmt.Fprintf(&buf, "\tresolverstats %s\n", name)
		}
		fmt.Fprintf(&buf, "}\n")
	}
	if dnsConfig.SecureDns != nil && dnsConfig.SecureDns.ValidateDnssec {
		if mode == "secure" {
			if len(plainServers) > 0 {
				writePlainAggregator(&buf, fmt.Sprintf(".:%d", secureDnsUpstreamPort), plainServers, dnsConfig.SecureDns.PlainMode)
			} else {
				writeSecureForward(&buf, fmt.Sprintf(".:%d", secureDnsUpstreamPort), secureUpstreams, secureName, false)
			}
		} else if mode == "dot" || mode == "doh" {
			writeEncryptedAggregator(&buf, fmt.Sprintf(".:%d", secureDnsUpstreamPort), mode, len(encrypted), dnsConfig.SecureDns)
		}
	}
	if mode == "dot" || mode == "doh" {
		writeEncryptedListeners(&buf, mode, encrypted, bootstrap)
	} else if mode == "secure" && len(plainServers) > 0 {
		writePlainListeners(&buf, plainServers)
	}
	filterConfigs := getFilterConfigs(resolverNames, dnsConfig)
	for _, cfg := range filterConfigs {
		writeDnsServer(&buf, cfg, zones)
	}
	global := FilterConfig{
		resolverName: dnsConfig.DefaultResolver,
		action:       "pass",
	}
	writeDnsServer(&buf, global, zones)
	return buf.String(), nil
}

// writeCorefile validates and atomically writes the CoreDNS configuration file.
func writeCorefile(coreFile string, hostsFile string, dnsConfig DnsServerConfig) error {
	content, err := generateCorefile(hostsFile, dnsConfig)
	if err != nil {
		return err
	}
	if err := writeFileAtomic(coreFile, content); err != nil {
		log.Errorf("Error writing file %s: %v", coreFile, err)
		logCurrentWorkingDirectory()
		return err
	}
	return nil
}

type encryptedServer struct {
	address  string
	name     string
	label    string
	hostname bool
}

func encryptedPort(mode string, index int) int {
	if mode == "dot" {
		return 5360 + index
	}
	return 5380 + index
}

// validTlsName accepts the same DNS hostname syntax as the Java and UI
// validators: labels of 1 to 63 alphanumeric/hyphen characters that start and
// end with an alphanumeric character, total length up to 253 characters.
func validTlsName(name string) bool {
	if len(name) == 0 || len(name) > 253 {
		return false
	}
	for _, label := range strings.Split(name, ".") {
		if len(label) == 0 || len(label) > 63 {
			return false
		}
		isAlnum := func(c byte) bool {
			return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
		}
		if !isAlnum(label[0]) || !isAlnum(label[len(label)-1]) {
			return false
		}
		for i := 1; i < len(label)-1; i++ {
			c := label[i]
			if !isAlnum(c) && c != '-' {
				return false
			}
		}
	}
	return true
}

// validHostname validates a hostname target. It must be a valid DNS name and
// contain at least one ASCII letter so malformed IPv4 literals such as
// "999.9.9.9" are not silently treated as hostnames.
func validHostname(name string) bool {
	if !validTlsName(name) {
		return false
	}
	for i := 0; i < len(name); i++ {
		c := name[i]
		if (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') {
			return true
		}
	}
	return false
}

// parseEncryptedServers validates one encrypted DNS server list.
//
// Persisted entries use the user-supplied form:
//   - DoT:  "IP|TLS-NAME", "HOSTNAME|TLS-NAME" or "HOSTNAME" (TLS name defaults
//     to the hostname). An IP address without a TLS name is rejected.
//   - DoH:  "https://IP/dns-query|TLS-NAME", "https://HOSTNAME/dns-query|TLS-NAME"
//     or "https://HOSTNAME/dns-query" (TLS name defaults to the hostname).
//     The path must be exactly /dns-query and an IP address without a TLS name
//     is rejected.
//
// Hostname targets are marked so that writeEncryptedListeners adds the
// CoreDNS forward "resolver" bootstrap option. Validation happens before the
// Corefile is opened, preserving the working configuration on errors.
func parseEncryptedServers(mode string, raw []string) ([]encryptedServer, error) {
	if len(raw) == 0 || len(raw) > 15 {
		return nil, fmt.Errorf("encrypted DNS list must contain 1 to 15 servers")
	}
	seen := make(map[string]bool)
	servers := make([]encryptedServer, 0, len(raw))
	for _, entry := range raw {
		if strings.ContainsAny(entry, " \t\n\r,{}") {
			return nil, fmt.Errorf("invalid encrypted DNS entry %q", entry)
		}
		parts := strings.Split(entry, "|")
		if len(parts) < 1 || len(parts) > 2 || parts[0] == "" {
			return nil, fmt.Errorf("invalid encrypted DNS entry %q", entry)
		}
		target := parts[0]
		hasTlsName := len(parts) == 2
		name := ""
		if hasTlsName {
			name = parts[1]
			if !validTlsName(name) {
				return nil, fmt.Errorf("invalid TLS name %q", name)
			}
		}
		var address string
		hostnameTarget := false
		if mode == "dot" {
			if ip, err := netip.ParseAddr(target); err == nil && ip.IsValid() {
				if ip.Zone() != "" {
					return nil, fmt.Errorf("invalid DoT IP %q", target)
				}
				if !hasTlsName {
					return nil, fmt.Errorf("missing TLS name for DoT IP %q", target)
				}
				address = "tls://" + ip.String()
				if ip.Is6() {
					address = "tls://[" + ip.String() + "]"
				}
			} else if validHostname(target) {
				hostnameTarget = true
				if !hasTlsName {
					name = target
				}
				address = "tls://" + target
			} else {
				return nil, fmt.Errorf("invalid DoT server %q", target)
			}
		} else {
			u, err := url.Parse(target)
			if err != nil || u.Scheme != "https" || u.Opaque != "" || u.User != nil ||
				u.RawQuery != "" || u.Fragment != "" || u.Path != "/dns-query" ||
				(u.RawPath != "" && u.RawPath != "/dns-query") || u.Port() != "" {
				return nil, fmt.Errorf("invalid DoH URL %q", target)
			}
			host := u.Hostname()
			if ip, err := netip.ParseAddr(host); err == nil && ip.IsValid() {
				if ip.Zone() != "" {
					return nil, fmt.Errorf("invalid DoH IP %q", host)
				}
				if !hasTlsName {
					return nil, fmt.Errorf("missing TLS name for DoH IP %q", host)
				}
				address = "https://" + u.Host
			} else if validHostname(host) && u.Host == host {
				hostnameTarget = true
				if !hasTlsName {
					name = host
				}
				address = "https://" + host
			} else {
				return nil, fmt.Errorf("invalid DoH host %q", host)
			}
		}
		if seen[entry] {
			return nil, fmt.Errorf("duplicate encrypted DNS entry %q", entry)
		}
		seen[entry] = true
		servers = append(servers, encryptedServer{address: address, name: name, label: entry, hostname: hostnameTarget})
	}
	return servers, nil
}

// plainBootstrapResolvers collects usable plain DNS resolver IPs from
// DnsServerConfig.ResolverConfigs for CoreDNS' forward "resolver" option, which
// resolves hostname-based encrypted upstreams without consulting
// /etc/resolv.conf (which points back to CoreDNS itself). Only UDP/TCP
// resolvers with valid, non-loopback, non-unspecified IP addresses are used,
// deduplicated in deterministic order (resolver config names sorted, entries
// in configured order). Hostnames are never accepted as bootstrap resolvers.
func plainBootstrapResolvers(config DnsServerConfig) []string {
	names := make([]string, 0, len(config.ResolverConfigs))
	for name := range config.ResolverConfigs {
		names = append(names, name)
	}
	slices.Sort(names)
	seen := make(map[string]bool)
	var resolvers []string
	for _, name := range names {
		resolverConfig := config.ResolverConfigs[name]
		for _, server := range resolverConfig.NameServers {
			if !strings.EqualFold(server.Protocol, "UDP") && !strings.EqualFold(server.Protocol, "TCP") {
				continue
			}
			addr := server.Address
			if !addr.IsValid() || addr.Zone() != "" {
				continue
			}
			addr = addr.Unmap()
			if addr.IsLoopback() || addr.IsUnspecified() {
				continue
			}
			value := addr.String()
			if server.Port != 0 && server.Port != 53 {
				value = netip.AddrPortFrom(addr, server.Port).String()
			}
			if seen[value] {
				continue
			}
			seen[value] = true
			resolvers = append(resolvers, value)
		}
	}
	return resolvers
}

func parsePlainServers(raw []string) ([]netip.Addr, error) {
	if len(raw) == 0 || len(raw) > 15 {
		return nil, fmt.Errorf("plain DNSSEC list must contain 1 to 15 servers")
	}
	seen := make(map[string]bool)
	servers := make([]netip.Addr, 0, len(raw))
	for _, entry := range raw {
		ip, err := netip.ParseAddr(entry)
		if err != nil || ip.Zone() != "" || seen[ip.String()] {
			return nil, fmt.Errorf("invalid or duplicate plain DNSSEC server %q", entry)
		}
		seen[ip.String()] = true
		servers = append(servers, ip)
	}
	return servers, nil
}

func writePlainAggregator(file io.Writer, block string, servers []netip.Addr, strategy string) {
	writeAggregator(file, block, 5400, len(servers), strategy)
}

func writePlainListeners(file io.Writer, servers []netip.Addr) {
	for i, ip := range servers {
		upstream := netip.AddrPortFrom(ip, 53).String()
		fmt.Fprintf(file, ".:%d {\n\tbind 127.0.0.1\n\tmetadata\n\tforward . %s {\n\t\tpolicy sequential\n\t}\n\tresolverstats secure %s\n\terrors\n}\n", 5400+i, upstream, ip.String())
	}
}

func writeEncryptedAggregator(file io.Writer, block, mode string, count int, config *SecureDnsConfig) {
	strategy := config.DotMode
	if mode == "doh" {
		strategy = config.DohMode
	}
	writeAggregator(file, block, encryptedPort(mode, 0), count, strategy)
}

func writeAggregator(file io.Writer, block string, firstPort, count int, strategy string) {
	loopback := strings.HasPrefix(block, ".:")
	fmt.Fprintf(file, "%s {\n", block)
	if loopback {
		fmt.Fprint(file, "\tbind 127.0.0.1\n")
	}
	fmt.Fprint(file, "\tforward .")
	for i := 0; i < count; i++ {
		fmt.Fprintf(file, " 127.0.0.1:%d", firstPort+i)
	}
	if strategy != "round_robin" && strategy != "random" {
		strategy = "sequential"
	}
	fmt.Fprintf(file, " {\n\t\tpolicy %s\n\t}\n", strategy)
	if loopback {
		fmt.Fprint(file, "\terrors\n")
	}
	fmt.Fprint(file, "}\n")
}

func writeEncryptedListeners(file io.Writer, mode string, servers []encryptedServer, bootstrap []string) {
	for index, server := range servers {
		fmt.Fprintf(file, ".:%d {\n\tbind 127.0.0.1\n\tmetadata\n\tforward . %s {\n\t\tpolicy sequential\n\t\ttls_servername %s\n",
			encryptedPort(mode, index), server.address, server.name)
		if server.hostname {
			fmt.Fprintf(file, "\t\tresolver %s\n", strings.Join(bootstrap, " "))
		}
		fmt.Fprintf(file, "\t}\n\tresolverstats %s %s\n\terrors\n}\n", mode, server.label)
	}
}

// secureDnsUpstreams only accepts fixed provider profiles. This prevents a
// malformed or unauthenticated endpoint from entering a generated Corefile.
func secureDnsUpstreams(config *SecureDnsConfig) ([]string, string, error) {
	if config == nil {
		return nil, "", nil
	}
	var addresses []string
	var serverName string
	switch config.Provider {
	case "cloudflare":
		addresses = []string{"1.1.1.1", "1.0.0.1"}
		serverName = "cloudflare-dns.com"
	case "quad9":
		addresses = []string{"9.9.9.9", "149.112.112.112"}
		serverName = "dns.quad9.net"
	default:
		return nil, "", fmt.Errorf("unsupported secure DNS provider: %q", config.Provider)
	}
	var prefix, suffix string
	switch config.Transport {
	case "plain":
		suffix = ":53"
		serverName = ""
	case "dot":
		prefix = "tls://"
	case "doh":
		prefix = "https://"
	default:
		return nil, "", fmt.Errorf("unsupported secure DNS transport: %q", config.Transport)
	}
	upstreams := make([]string, 0, len(addresses))
	for _, address := range addresses {
		upstreams = append(upstreams, prefix+address+suffix)
	}
	return upstreams, serverName, nil
}

func writeSecureForward(file io.Writer, serverBlock string, upstreams []string, serverName string, stats bool) {
	fmt.Fprintf(file, "%s {\n", serverBlock)
	if serverBlock == fmt.Sprintf(".:%d", secureDnsUpstreamPort) {
		fmt.Fprint(file, "\tbind 127.0.0.1\n")
	}
	fmt.Fprintf(file, "\tforward . %s {\n\t\tpolicy sequential\n", strings.Join(upstreams, " "))
	if serverName != "" {
		fmt.Fprintf(file, "\t\ttls_servername %s\n", serverName)
	}
	fmt.Fprint(file, "\t}\n")
	if stats {
		fmt.Fprint(file, "\tresolverstats secure\n")
	} else {
		fmt.Fprint(file, "\terrors\n")
	}
	fmt.Fprint(file, "}\n")
}

const torStrictBlockedResolver = "tor_strict_blocked"

func nonEmptyStrings(values []string) []string {
	if len(values) == 0 {
		return nil
	}
	result := make([]string, 0, len(values))
	for _, value := range values {
		if strings.TrimSpace(value) != "" {
			result = append(result, strings.TrimSpace(value))
		}
	}
	return result
}

func getFilterConfigs(resolverNames []string, dnsConfig DnsServerConfig) []FilterConfig {
	capacity := 3 * len(resolverNames)
	cfgs := make([]FilterConfig, 0, capacity)
	ip2action := make(map[string]string, len(dnsConfig.ResolverConfigNameByIp)+len(dnsConfig.FilteredPeers)+len(dnsConfig.FilteredPeersDefaultAllow))
	ip2resolver := make(map[string]string, len(dnsConfig.ResolverConfigNameByIp))
	for ip, resolver := range dnsConfig.ResolverConfigNameByIp {
		ip2resolver[ip] = resolver
	}
	for _, ip := range dnsConfig.FilteredPeers {
		ip2action[ip] = "deny"
	}
	for _, ip := range dnsConfig.FilteredPeersDefaultAllow {
		ip2action[ip] = "allow"
	}
	for ip := range dnsConfig.ResolverConfigNameByIp {
		if ip2action[ip] == "" {
			ip2action[ip] = "pass"
		}
	}
	blockedIps := nonEmptyStrings(dnsConfig.StrictTorBlockedIps)
	if len(blockedIps) > 0 {
		// Strict Tor clients in outage must be answered REFUSED without any
		// forward, overriding whatever resolver mapping exists for their IP.
		resolverNames = append(slices.Clone(resolverNames), torStrictBlockedResolver)
		for _, ip := range blockedIps {
			ip2action[ip] = "pass"
			ip2resolver[ip] = torStrictBlockedResolver
		}
	}
	// map filtered peers to the default resolver (unless mapped already)
	for ip := range ip2action {
		if ip2resolver[ip] == "" {
			ip2resolver[ip] = dnsConfig.DefaultResolver
		}
	}
	for _, resolver := range resolverNames {
		for _, action := range []string{"pass", "deny", "allow"} {
			if resolver == dnsConfig.DefaultResolver && action == "pass" {
				// The default resolver can not have any client IPs.
				// It is added later as the last server.
				continue
			}
			// collect IPs for this combination of resolver and action:
			clientIPs := make([]string, 0)
			for ip, res := range ip2resolver {
				if res == resolver && ip2action[ip] == action {
					clientIPs = append(clientIPs, ip)
				}
			}
			if len(clientIPs) > 0 {
				slices.Sort(clientIPs) // for testability
				cfg := FilterConfig{
					resolverName: resolver,
					clientIPs:    clientIPs,
					action:       action,
				}
				cfgs = append(cfgs, cfg)
			}
		}
	}
	return cfgs
}

func viewAllowsZone(cfg FilterConfig, zone compiledZone) bool {
	switch {
	case cfg.resolverName == "tor":
		return zone.allowTor
	case strings.HasPrefix(cfg.resolverName, "vpn-"):
		return zone.allowVpn
	default:
		return true
	}
}

func zoneNameOrder(a, b string) int {
	labelsA := strings.Count(a, ".")
	labelsB := strings.Count(b, ".")
	if labelsA != labelsB {
		return labelsB - labelsA
	}
	return strings.Compare(a, b)
}

func zoneOrder(a, b compiledZone) int {
	return zoneNameOrder(a.zone, b.zone)
}

func writeLocalZones(file io.Writer, cfg FilterConfig, zones []compiledZone) {
	if len(zones) == 0 {
		return
	}
	var allowed []compiledZone
	var denied []string
	for _, zone := range zones {
		if viewAllowsZone(cfg, zone) {
			allowed = append(allowed, zone)
		} else {
			denied = append(denied, zone.zone)
		}
	}
	if len(allowed) == 0 && len(denied) == 0 {
		return
	}
	slices.SortFunc(allowed, zoneOrder)
	slices.SortFunc(denied, zoneNameOrder)
	fmt.Fprintf(file, "\tlocalzones {\n")
	if cfg.action != "pass" {
		fmt.Fprintf(file, "\t\tfilter %s %s\n", cfg.action, filterService)
	}
	for _, zone := range allowed {
		if zone.target.Interface != "" {
			fmt.Fprintf(file, "\t\trule %s %s %d %s\n", zone.zone, zone.target.Addr, zone.target.Port, zone.target.Interface)
		} else {
			fmt.Fprintf(file, "\t\trule %s %s %d\n", zone.zone, zone.target.Addr, zone.target.Port)
		}
	}
	for _, zone := range denied {
		fmt.Fprintf(file, "\t\tdeny %s\n", zone)
	}
	fmt.Fprintf(file, "\t}\n")
}

func writeDnsServer(file io.Writer, cfg FilterConfig, zones []compiledZone) {
	fmt.Fprintf(file, ".:%d {\n", localPort)
	if len(cfg.clientIPs) > 0 {
		fmt.Fprintf(file, "\tview %s_%s {\n", cfg.resolverName, cfg.action)
		clientIP := "split(client_ip(), '%')[0]" // remove %eth0 from link-local IPv6 addresses
		fmt.Fprintf(file, "\t\texpr %s in ['%s']\n", clientIP, strings.Join(cfg.clientIPs, "', '"))
		fmt.Fprintf(file, "\t}\n")
	}
	if cfg.action != "pass" {
		fmt.Fprintf(file, "\tdomainfilter %s %s\n", filterService, cfg.action)
		fmt.Fprintf(file, "\tfilterstats\n")
	}
	writeLocalZones(file, cfg, zones)
	fmt.Fprintf(file, "\timport resolver_%s\n", cfg.resolverName)
	fmt.Fprintf(file, "\timport shared_config\n")
	fmt.Fprintf(file, "}\n")
}

// generateHostsFile builds the hosts file content for the "hosts" plugin.
func generateHostsFile(records []LocalDnsRecord) string {
	ip2names := make(map[string]map[string]bool)
	for _, record := range records {
		ips := []netip.Addr{record.IpAddress, record.Ip6Address}
		for _, ip := range ips {
			if ip.IsValid() {
				ipStr := ip.String()
				if ip2names[ipStr] == nil {
					ip2names[ipStr] = make(map[string]bool)
				}
				ip2names[ipStr][record.Name] = true
			}
		}
	}
	var buf strings.Builder
	ips := make([]string, 0, len(ip2names))
	for ip := range ip2names {
		ips = append(ips, ip)
	}
	slices.Sort(ips)
	for _, ip := range ips {
		names := make([]string, 0, len(ip2names[ip]))
		for name := range ip2names[ip] {
			names = append(names, name)
		}
		slices.Sort(names)
		buf.WriteString(ip)
		for _, name := range names {
			buf.WriteString(" ")
			buf.WriteString(name)
		}
		buf.WriteString("\n")
	}
	return buf.String()
}

// writeHostsFile writes the local DNS records to a file that can be read by the "hosts" plugin.
func writeHostsFile(hostsFile string, records []LocalDnsRecord) error {
	if err := writeFileAtomic(hostsFile, generateHostsFile(records)); err != nil {
		log.Errorf("Error writing file %s: %v", hostsFile, err)
		logCurrentWorkingDirectory()
		return err
	}
	return nil
}

func (updater *ConfigUpdater) flushCache() {
	log.Infof("Flushing the cache by reloading CoreDNS")
	var err error
	if contents, readErr := os.ReadFile(updater.corefile); readErr == nil {
		err = reloadCoreDNSWithContent(contents, updater.corefile)
	} else {
		reloadCoreDNS()
	}
	if err != nil {
		log.Errorf("Could not flush the cache: %v", err)
		return
	}
	cachestats.ResetDefaultRecorderCounters()
	if recorder, ok := updater.db.(interface {
		RecordConfirmedFlush(ctx context.Context) error
	}); ok && recorder != nil {
		if err := recorder.RecordConfirmedFlush(context.Background()); err != nil {
			log.Warningf("Could not record confirmed cache flush: %v", err)
		}
	}
}

// Query implements interface Database.
func (rdb *RedisDatabase) Query(ctx context.Context, query string) (string, error) {
	return rdb.client.Get(ctx, query).Result()
}

// RecordConfirmedFlush marks a successful cache reload and resets the window.
func (rdb *RedisDatabase) RecordConfirmedFlush(ctx context.Context) error {
	now := time.Now().UnixMilli()
	pipe := rdb.client.Pipeline()
	pipe.HSet(ctx, "dns_cache_stats", "last_flush", now)
	pipe.HSet(ctx, "dns_cache_stats", "window_start", now)
	pipe.HSet(ctx, "dns_cache_stats", "window_end", now)
	pipe.HSet(ctx, "dns_cache_stats", "hits", 0)
	pipe.HSet(ctx, "dns_cache_stats", "misses", 0)
	pipe.HIncrBy(ctx, "dns_cache_stats", "flushes", 1)
	_, err := pipe.Exec(ctx)
	return err
}

// Subscribe implements interface Database.
// It subscribes to the Redis channel "dns_config".
// The payload of every incoming Redis message is sent to the channel returned by this method.
func (rdb *RedisDatabase) Subscribe(ctx context.Context, channelName string) (<-chan string, error) {
	pubsub := rdb.client.Subscribe(ctx, channelName)
	_, err := pubsub.Receive(ctx)
	if err != nil {
		log.Errorf("Could not subscribe to dns_config Redis channel: %v", err)
		return nil, err
	}
	ch := pubsub.Channel()
	result := make(chan string)
	go func() {
		for {
			// convert every incoming redis.Message to a string (the payload)
			msg := <-ch
			log.Debugf("Converting redis Message")
			result <- msg.Payload
		}
	}()
	return result, nil
}
