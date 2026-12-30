# DNS transport modes and DNSSEC

The Vue 3 settings UI (`eblocker-ui/src-vue/settings`) offers the existing
DHCP, Tor and custom plain DNS modes alongside plain DNS with DNSSEC
validation, DNS-over-TLS (DoT) and DNS-over-HTTPS (DoH). DNSSEC, DoT and DoH
each have a separate tab and ordered server list, with independent
add/edit/remove/search/order operations and a separate selection strategy
(`default`/sequential, `round_robin` or `random`). Each tab can be edited
while another DNS mode is active. The DNS status page shows the active
transport and whether DNSSEC validation is enabled.

Existing DNS configuration remains compatible:

- DHCP, Tor, custom and per-device/VPN resolver configurations keep their
  existing format and behavior.
- Configurations without `secureDns` remain readable; the UI supplies safe
  defaults (Quad9) without changing the stored custom DNS list.
- Legacy single-provider `secure` configurations (`transport`, `provider`,
  `validateDnssec`) remain readable and valid. The UI presents legacy
  `dot`/`doh` transports as the corresponding encrypted mode.
- Default lists include published Quad9 and Cloudflare IPv4 and IPv6
  addresses. Existing custom lists are preserved. IPv6 entries are added
  automatically only when a list is empty or still matches the old
  two-address IPv4 preset for the selected provider.

## Endpoint syntax

Each encrypted endpoint uses an IP literal followed by `|` and the TLS
certificate name:

- DoT: `9.9.9.9|dns.quad9.net`, `2620:fe::fe|dns.quad9.net`
- DoH: `https://9.9.9.9/dns-query|dns.quad9.net`,
  `https://[2620:fe::fe]/dns-query|dns.quad9.net`
- Plain DNSSEC list: `9.9.9.9`, `2620:fe::fe`

The IP literal avoids bootstrap DNS recursion. Each endpoint has its own
verified TLS name. DoH supports the standard `/dns-query` path (HTTPS only,
no custom port, query or fragment). IPv6 requires a working IPv6 route on
the eBlocker host. Each list permits up to 15 distinct entries; plain lists
are deduplicated by canonical IP address. The default sequential policy
prefers the IPv4 entries while IPv6 routing is unavailable; select
`round_robin` or `random` only after verifying IPv6 transport.

## CoreDNS configuration contract (`eblocker/eblocker-coredns#8`)

The ICAP server persists the DNS configuration in Redis under the key
`DnsServerConfig` and publishes `update`/`flush` commands on the `dns_config`
channel. The CoreDNS resolver implementation is maintained in the CoreDNS
repository; this repository only provides the configuration model, validation
and UI. CoreDNS reads the following JSON contract:

```json
{
  "defaultResolver": "dhcp|custom|tor|secure|dot|doh|vpn-<id>",
  "resolverConfigs": {
    "custom": { "nameServers": [], "options": { "order": "round_robin" } }
  },
  "secureDns": {
    "transport": "plain|dot|doh",
    "provider": "cloudflare|quad9",
    "validateDnssec": true,
    "plainServers": ["9.9.9.9", "2620:fe::fe"],
    "plainMode": "default|round_robin|random",
    "dotServers": ["9.9.9.9|dns.quad9.net", "2620:fe::fe|dns.quad9.net"],
    "dotMode": "default|round_robin|random",
    "dohServers": ["https://9.9.9.9/dns-query|dns.quad9.net"],
    "dohMode": "default|round_robin|random"
  }
}
```

Validation rules enforced by `EblockerDnsServer` before persisting:

- `defaultResolver=secure` requires `secureDns` and the legacy
  `transport`/`provider` values `plain|dot|doh` and `cloudflare|quad9`.
- `defaultResolver=dot|doh` requires `secureDns` and a non-empty matching
  `dotServers`/`dohServers` list.
- Every list is capped at 15 entries; endpoint IPs, TLS names and DoH URLs are
  validated against the CoreDNS parser rules (literal IPs, `/dns-query`,
  no whitespace/unsafe characters, unique entries).

With `validateDnssec=true`, CoreDNS forwards to local Unbound on
`127.0.0.1:5354` and Unbound validates signed answers through the CoreDNS
loopback upstream on `127.0.0.1:5355` (no plain-recursion fallback). Without
local validation, CoreDNS forwards to the selected encrypted upstream(s).
For the multi-server lists CoreDNS starts one loopback listener per endpoint
(DoT ports `5360..5374`, DoH ports `5380..5394`, plain DNSSEC ports
`5400..5414`) with `tls_servername` set per endpoint and
`resolverstats <mode> <endpoint>` labels. The statistics endpoint therefore
matches the full list entry strings shown in the settings tables.

The CoreDNS package (0.9-12; 4.6.9 added the `localzones` plugin; final
4.6.10 release includes the hardened CoreDNS service, Unbound hardening
drop-in and Unbound `hide-identity: yes`/`hide-version: yes`) depends on
`unbound`, `unbound-anchor` and `dns-root-data`, installs
`/etc/unbound/unbound.conf.d/eblocker-dnssec.conf` plus
`/usr/lib/systemd/system/unbound.service.d/eblocker-hardening.conf`, and
maintains the root trust anchor in `/var/lib/unbound/root.key`. Local DNS zones (4.6.9) are
explicit administrator-configured exceptions forwarded over plaintext UDP/TCP
to internal targets; their answers clear the DNSSEC AD bit, while global
DNSSEC/DoT/DoH configuration and validation for all other names remain
unchanged. The VM and
Raspberry Pi image builders verify the three dependencies, the packaged Unbound
configuration and the enabled/active Unbound service. Client devices must use
eBlocker for DNS: client DNS queries over UDP and TCP port 53 (direct to the
eBlocker or, with the DNS firewall enabled, to external servers) are
redirected to CoreDNS on port 5300; CoreDNS answers the Firefox DoH canary
domain `use-application-dns.net` and curated DoH/DoT provider domains with
NXDOMAIN, and the IPv4/IPv6 firewall rejects client traffic to TCP/UDP port
853 (DoT/DoQ). eBlocker's own IP-based Secure DNS upstream connections remain
allowed in the OUTPUT chain. Local DNS zones use plaintext UDP/TCP to their
configured internal target; upstream TCP fallback (localzones on TC, or for
TCP clients) is separate from the client TCP/53 listener path. Limits
(4.6.10): IPv6 host rules are added dynamically; `::1:53` has no IPv6
loopback OUTPUT rule (existing boundary; `::1:5300` works); `tun33` and
Tor/VPN views are covered by unit/golden/Go tests but were not live-tested;
DoT/DoQ 853 remains blocked and Tor DNSPort 9053 stays UDP-only when the DNS
firewall is disabled. VM106 dev verification passed 74/74 checks with clean
rollback to 4.6.9; final 4.6.10 release verification on VM106 passed
**285/285** checks (DNS over TCP/53 + Localzones **22/22**, NAT IPv4 3/3 +
IPv6 31/31, CoreDNS `0.9-12` live binary equal to release); evidence
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`,
`CONTRACT_ADDENDUM.md` and
`/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`.
