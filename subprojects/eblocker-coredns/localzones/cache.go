package localzones

import (
	"strings"
	"sync"
	"time"

	"github.com/miekg/dns"
)

// zoneCache is a small TTL-aware cache for local zone responses. It is
// instantiated per server block (view), additionally keys entries by the rule
// fingerprint and request attributes and is discarded on CoreDNS reload, which
// provides cache invalidation on rule changes/deactivation.
type zoneCache struct {
	mu      sync.Mutex
	max     int
	entries map[string]cacheEntry
}

type cacheEntry struct {
	msg     *dns.Msg
	stored  time.Time
	expires time.Time
}

func newZoneCache(max int) *zoneCache {
	if max <= 0 {
		max = 4096
	}
	return &zoneCache{max: max, entries: make(map[string]cacheEntry)}
}

func cacheKey(rule ViewRule, qname string, qtype, qclass uint16, req *dns.Msg) string {
	var b strings.Builder
	b.WriteString(rule.Zone)
	b.WriteByte('|')
	b.WriteString(rule.Target)
	b.WriteByte('|')
	b.WriteString(rule.PortString())
	b.WriteByte('|')
	b.WriteString(rule.Interface)
	b.WriteByte('|')
	b.WriteString(qname)
	b.WriteByte('|')
	b.WriteString(dns.TypeToString[qtype])
	b.WriteByte('|')
	b.WriteString(dns.ClassToString[qclass])
	if req != nil && req.IsEdns0() != nil {
		b.WriteByte('|')
		if req.IsEdns0().Do() {
			b.WriteByte('d')
		} else {
			b.WriteByte('-')
		}
		if req.CheckingDisabled {
			b.WriteByte('c')
		} else {
			b.WriteByte('-')
		}
	} else {
		b.WriteString("|--")
	}
	return b.String()
}

// responseCacheTTL returns the TTL in seconds to cache the response for.
// Positive responses use the smallest record TTL, negative responses
// (NXDOMAIN/NODATA) use the SOA TTL per RFC 2308. Responses without a SOA for
// negative answers or with TTL 0 are not cached.
func responseCacheTTL(msg *dns.Msg) uint32 {
	if msg == nil {
		return 0
	}
	if msg.Truncated {
		return 0
	}
	switch msg.Rcode {
	case dns.RcodeSuccess, dns.RcodeNameError:
	default:
		return 0
	}
	negative := msg.Rcode == dns.RcodeNameError || len(msg.Answer) == 0
	if negative {
		var soaTTL uint32
		found := false
		for _, rr := range msg.Ns {
			soa, ok := rr.(*dns.SOA)
			if !ok {
				continue
			}
			ttl := soa.Hdr.Ttl
			if soa.Minttl < ttl {
				ttl = soa.Minttl
			}
			if !found || ttl < soaTTL {
				soaTTL = ttl
				found = true
			}
		}
		if !found {
			return 0
		}
		return soaTTL
	}
	var ttl uint32
	found := false
	consider := func(rrs []dns.RR) {
		for _, rr := range rrs {
			if rr == nil {
				continue
			}
			h := rr.Header()
			if h == nil || h.Rrtype == dns.TypeOPT {
				continue
			}
			if !found || h.Ttl < ttl {
				ttl = h.Ttl
				found = true
			}
		}
	}
	consider(msg.Answer)
	consider(msg.Ns)
	consider(msg.Extra)
	if !found {
		return 0
	}
	return ttl
}

func (c *zoneCache) get(key string, now time.Time) *dns.Msg {
	c.mu.Lock()
	defer c.mu.Unlock()
	entry, ok := c.entries[key]
	if !ok {
		return nil
	}
	if !now.Before(entry.expires) {
		delete(c.entries, key)
		return nil
	}
	elapsed := uint32(now.Sub(entry.stored) / time.Second)
	msg := entry.msg.Copy()
	adjustTTL(msg, elapsed)
	return msg
}

func adjustTTL(msg *dns.Msg, elapsed uint32) {
	adjust := func(rrs []dns.RR) {
		for _, rr := range rrs {
			if rr == nil {
				continue
			}
			h := rr.Header()
			if h == nil || h.Rrtype == dns.TypeOPT {
				continue
			}
			if h.Ttl > elapsed {
				h.Ttl -= elapsed
			} else {
				h.Ttl = 0
			}
		}
	}
	adjust(msg.Answer)
	adjust(msg.Ns)
	adjust(msg.Extra)
}

func (c *zoneCache) put(key string, msg *dns.Msg, ttl uint32, now time.Time) {
	if msg == nil || ttl == 0 {
		return
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	if _, exists := c.entries[key]; !exists && len(c.entries) >= c.max {
		for k, e := range c.entries {
			if !now.Before(e.expires) {
				delete(c.entries, k)
			}
		}
	}
	if _, exists := c.entries[key]; !exists && len(c.entries) >= c.max {
		// Evict the oldest entry only when inserting a new key.
		var oldestKey string
		var oldest time.Time
		for k, e := range c.entries {
			if oldestKey == "" || e.stored.Before(oldest) {
				oldestKey = k
				oldest = e.stored
			}
		}
		if oldestKey != "" {
			delete(c.entries, oldestKey)
		}
	}
	c.entries[key] = cacheEntry{
		msg:     msg.Copy(),
		stored:  now,
		expires: now.Add(time.Duration(ttl) * time.Second),
	}
}

func (c *zoneCache) len() int {
	c.mu.Lock()
	defer c.mu.Unlock()
	return len(c.entries)
}
