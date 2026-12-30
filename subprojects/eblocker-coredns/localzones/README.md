# localzones

## Name

*localzones* - forward explicitly configured local DNS zones to internal resolvers.

## Description

The *localzones* plugin routes queries for configured local zones (including
true subdomains, longest matching zone wins) to explicit internal resolver
targets before the global *forward* plugin. Exact local entries in the *hosts*
plugin keep precedence because *hosts* runs earlier in the plugin chain.
*domainfilter* and *filterstats* also run before *localzones*, so blocking and
parental control/access rules remain effective.

Local zone responses are validated locally without DNSSEC; the AD bit is always
cleared. Local zone names are never passed to the global *forward* plugin on
timeouts, failures or negative answers. Timeouts are retried a bounded number
of times before returning SERVFAIL. External CNAME targets are re-checked
against *domainfilter* (if the view is filtered) and resolved through the
regular downstream pipeline (including Unbound DNSSEC validation and the
selected secure DNS transport). CNAME loops are bounded.

The plugin is generated from the persisted `localDnsZones` configuration by
`configupdater.go`; it is not intended to be configured manually. The section
below documents the strict generated syntax.

## Syntax

~~~ corefile
localzones {
    filter deny localhost:7777
    rule fritz.box. 192.168.1.1 53
    rule lan.example. fe80::1 5353 eth0
    deny vpn-only.example.
}
~~~

* `filter ACTION [SERVICE]` optionally configures re-checking of external CNAME
  targets against the domain filter service. ACTION is `pass`, `deny` or
  `allow`; SERVICE must be a loopback `host:port` (default `localhost:7777`).
* `rule ZONE TARGET PORT [INTERFACE]` forwards a zone to an internal resolver.
  Only RFC1918 IPv4, IPv6 ULA, IPv6 link-local (with mandatory interface) and
  loopback targets (except reserved eBlocker service ports) are accepted.
* `deny ZONE` answers queries for the zone with REFUSED locally without
  contacting any upstream. The generator emits this for profiles (Tor, VPN)
  where the rule is not explicitly allowed, preventing local names from
  leaking to public resolvers.

## Metrics

Per-zone hit/error/latency counters are written to Redis hashes under
`dns_localzone_stats:<zone>` (`hits`, `errors`, `latency_ms_sum`,
`latency_count`, `last_error`, `last_error_unix`) without query names or
client addresses. The eBlocker ICAP server reads these counters for the
`GET /api/adminconsole/dns/config/local-zones/stats` endpoint and clears them
when rules change.
