package localzones

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"sync/atomic"
	"time"

	"github.com/coredns/coredns/plugin"
	"github.com/coredns/coredns/plugin/metadata"
	"github.com/coredns/coredns/request"
	"github.com/eblocker/eblocker-coredns/domainfilter"
	"github.com/miekg/dns"
)

const (
	defaultFilterService = "localhost:7777"
	defaultBlockedIP     = "169.254.93.109"
)

var (
	upstreamTimeout    = 1500 * time.Millisecond
	udpRetryCount      = 2
	tcpRetryCount      = 2
	maxCNAMEDepth      = 4
	maxInflightPerRule = int64(128)
	maxCacheEntries    = 4096
)

// ViewRule is one validated rule inside a server block (view). Deny rules only
// carry a Zone and answer REFUSED locally without contacting any upstream, so
// local names are never leaked from profiles where local zones are not allowed.
type ViewRule struct {
	Zone      string
	Target    string
	Addr      netip.Addr
	Port      uint16
	Interface string
	Deny      bool
}

// PortString returns the decimal port.
func (r ViewRule) PortString() string { return strconv.Itoa(int(r.Port)) }

// Endpoint returns the canonical host:port endpoint.
func (r ViewRule) Endpoint() string {
	host := r.Target
	if r.Addr.Is6() && r.Interface != "" {
		host += "%" + r.Interface
	}
	return net.JoinHostPort(host, r.PortString())
}

// LocalZones is the plugin handler.
type LocalZones struct {
	Next          plugin.Handler
	rules         []ViewRule
	filterAction  string
	filterService string
	filter        *domainfilter.DomainFilter
	cache         *zoneCache
	stats         StatsRecorder
	now           func() time.Time
	inflight      []atomic.Int64
	maxInflight   int64
}

// NewLocalZones creates a localzones plugin handler.
func NewLocalZones(next plugin.Handler, rules []ViewRule, filterAction, filterService string, stats StatsRecorder) *LocalZones {
	if filterAction != "deny" && filterAction != "allow" {
		filterAction = "pass"
	}
	if filterService == "" {
		filterService = defaultFilterService
	}
	if stats == nil {
		stats = NoopStatsRecorder{}
	}
	lz := &LocalZones{
		Next:          next,
		rules:         rules,
		filterAction:  filterAction,
		filterService: filterService,
		cache:         newZoneCache(maxCacheEntries),
		stats:         stats,
		now:           time.Now,
		inflight:      make([]atomic.Int64, len(rules)),
		maxInflight:   maxInflightPerRule,
	}
	if filterAction == "deny" || filterAction == "allow" {
		lz.filter = domainfilter.NewDomainFilter(nil, filterService, filterAction)
	}
	return lz
}

// Name implements plugin.Handler.
func (lz *LocalZones) Name() string { return "localzones" }

type rcodeError struct {
	rcode  int
	reason string
}

func (e *rcodeError) Error() string { return e.reason }

// ServeDNS implements plugin.Handler.
func (lz *LocalZones) ServeDNS(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
	if len(r.Question) != 1 {
		return plugin.NextOrFailure(lz.Name(), lz.Next, ctx, w, r)
	}
	q := r.Question[0]
	qname := strings.ToLower(dns.Fqdn(q.Name))
	idx, rule := lz.match(qname)
	if rule == nil {
		return plugin.NextOrFailure(lz.Name(), lz.Next, ctx, w, r)
	}
	if rule.Deny {
		return dns.RcodeRefused, nil
	}
	if lz.maxInflight > 0 {
		n := lz.inflight[idx].Add(1)
		defer lz.inflight[idx].Add(-1)
		if n > lz.maxInflight {
			lz.stats.RecordError(rule.Zone, "concurrency limit exceeded", 0)
			return dns.RcodeServerFailure, nil
		}
	}

	start := time.Now()
	key := cacheKey(*rule, qname, q.Qtype, q.Qclass, r)
	if cached := lz.cache.get(key, lz.now()); cached != nil {
		cached.Id = r.Id
		cached.Response = true
		cached.AuthenticatedData = false
		if err := w.WriteMsg(cached); err != nil {
			lz.stats.RecordError(rule.Zone, "response write failed", time.Since(start))
			return dns.RcodeServerFailure, nil
		}
		lz.stats.RecordHit(rule.Zone, time.Since(start))
		return dns.RcodeSuccess, nil
	}

	state := request.Request{W: w, Req: r}
	overTCP := state.Proto() == "tcp"
	visited := map[string]bool{qname: true}
	resp, cacheable, err := lz.resolveRule(ctx, w, r, *rule, overTCP, 0, visited)
	if err != nil {
		rcode := dns.RcodeServerFailure
		reason := "upstream failure"
		var re *rcodeError
		if errors.As(err, &re) {
			rcode = re.rcode
			reason = re.reason
		}
		lz.stats.RecordError(rule.Zone, reason, time.Since(start))
		return rcode, nil
	}
	resp.Id = r.Id
	resp.Response = true
	resp.AuthenticatedData = false
	if cacheable {
		if ttl := responseCacheTTL(resp); ttl > 0 {
			lz.cache.put(key, resp, ttl, lz.now())
		}
	}
	if err := w.WriteMsg(resp); err != nil {
		lz.stats.RecordError(rule.Zone, "response write failed", time.Since(start))
		return dns.RcodeServerFailure, nil
	}
	lz.stats.RecordHit(rule.Zone, time.Since(start))
	return dns.RcodeSuccess, nil
}

func (lz *LocalZones) match(qname string) (int, *ViewRule) {
	best := -1
	for i := range lz.rules {
		rule := &lz.rules[i]
		if !dns.IsSubDomain(rule.Zone, qname) {
			continue
		}
		if best == -1 || len(rule.Zone) > len(lz.rules[best].Zone) {
			best = i
		}
	}
	if best == -1 {
		return -1, nil
	}
	return best, &lz.rules[best]
}

func (lz *LocalZones) resolveRule(ctx context.Context, w dns.ResponseWriter, req *dns.Msg, rule ViewRule, overTCP bool, depth int, visited map[string]bool) (*dns.Msg, bool, error) {
	query := req.Copy()
	query.Id = dns.Id()
	query.Response = false
	query.AuthenticatedData = false
	resp, err := exchangeUpstream(ctx, query, rule.Endpoint(), overTCP)
	if err != nil {
		return nil, false, err
	}
	resp.AuthenticatedData = false

	qtype := req.Question[0].Qtype
	if qtype == dns.TypeCNAME || qtype == dns.TypeANY {
		return resp, responseCacheTTL(resp) > 0, nil
	}
	var externalTarget string
	for _, rr := range resp.Answer {
		cname, ok := rr.(*dns.CNAME)
		if !ok {
			continue
		}
		target := strings.ToLower(dns.Fqdn(cname.Target))
		if dns.IsSubDomain(rule.Zone, target) {
			continue
		}
		externalTarget = target
		break
	}
	if externalTarget == "" {
		return resp, responseCacheTTL(resp) > 0, nil
	}
	if depth >= maxCNAMEDepth {
		return nil, false, &rcodeError{rcode: dns.RcodeServerFailure, reason: "CNAME chain too long"}
	}
	if visited[externalTarget] {
		return nil, false, &rcodeError{rcode: dns.RcodeServerFailure, reason: "CNAME loop detected"}
	}
	visited[externalTarget] = true

	targetReq := req.Copy()
	targetReq.Id = req.Id
	targetReq.AuthenticatedData = false
	targetReq.Question = []dns.Question{{
		Name:   externalTarget,
		Qtype:  qtype,
		Qclass: req.Question[0].Qclass,
	}}

	var targetResp *dns.Msg
	var targetCacheable bool
	if _, targetRule := lz.match(externalTarget); targetRule != nil {
		if targetRule.Deny {
			return nil, false, &rcodeError{rcode: dns.RcodeRefused, reason: "CNAME target denied in current profile"}
		}
		targetResp, targetCacheable, err = lz.resolveRule(ctx, w, targetReq, *targetRule, overTCP, depth+1, visited)
		if err != nil {
			return nil, false, err
		}
	} else {
		state := request.Request{W: w, Req: req}
		clientIP := state.IP()
		blocked, err := lz.checkFilter(ctx, clientIP, req, externalTarget)
		if err != nil {
			return nil, false, err
		}
		if blocked != nil {
			return blocked, false, nil
		}
		targetResp, err = lz.lookupNext(ctx, w, targetReq)
		if err != nil {
			return nil, false, err
		}
		if targetResp.Rcode != dns.RcodeSuccess && targetResp.Rcode != dns.RcodeNameError {
			return nil, false, &rcodeError{
				rcode:  targetResp.Rcode,
				reason: fmt.Sprintf("external CNAME target resolution returned %s", dns.RcodeToString[targetResp.Rcode]),
			}
		}
		targetCacheable = responseCacheTTL(targetResp) > 0
	}
	merged := mergeCNAMEResponse(req, resp, targetResp, rule.Zone)
	return merged, targetCacheable && responseCacheTTL(merged) > 0, nil
}

func (lz *LocalZones) checkFilter(ctx context.Context, clientIP string, req *dns.Msg, target string) (*dns.Msg, error) {
	if lz.filter == nil {
		return nil, nil
	}
	result, err := lz.filter.Lookup(clientIP, strings.TrimSuffix(target, "."))
	if err != nil {
		if lz.filterAction == "allow" {
			return nil, nil
		}
		return nil, &rcodeError{rcode: dns.RcodeServerFailure, reason: "domain filter unavailable"}
	}
	if !result.IsBlocked() {
		return nil, nil
	}
	if listID := result.ListID(); listID != "" {
		metadata.SetValueFunc(ctx, "domainfilter/blockedbylist", func() string { return listID })
	}
	targetIP := result.AccessDeniedIP()
	if targetIP == "" {
		targetIP = defaultBlockedIP
	}
	return domainfilter.BlockingResponse(req, targetIP), nil
}

func (lz *LocalZones) lookupNext(ctx context.Context, w dns.ResponseWriter, req *dns.Msg) (*dns.Msg, error) {
	if lz.Next == nil {
		return nil, &rcodeError{rcode: dns.RcodeServerFailure, reason: "no downstream resolver configured"}
	}
	cw := &captureWriter{ResponseWriter: w}
	rcode, err := plugin.NextOrFailure(lz.Name(), lz.Next, ctx, cw, req)
	if err != nil {
		return nil, err
	}
	if cw.msg == nil {
		if rcode == dns.RcodeSuccess {
			return nil, &rcodeError{rcode: dns.RcodeServerFailure, reason: "downstream resolver produced no response"}
		}
		return nil, &rcodeError{rcode: rcode, reason: fmt.Sprintf("downstream resolver returned %s", dns.RcodeToString[rcode])}
	}
	cw.msg.Id = req.Id
	return cw.msg, nil
}

// mergeCNAMEResponse combines the local CNAME chain of the matched zone with
// the answer resolved through the regular pipeline for the external target.
func mergeCNAMEResponse(req, local, target *dns.Msg, zone string) *dns.Msg {
	merged := new(dns.Msg)
	merged.SetReply(req)
	merged.RecursionDesired = req.RecursionDesired
	merged.RecursionAvailable = local.RecursionAvailable || target.RecursionAvailable
	merged.CheckingDisabled = local.CheckingDisabled
	merged.AuthenticatedData = false
	merged.Rcode = target.Rcode
	for _, rr := range local.Answer {
		if rr == nil || rr.Header() == nil {
			continue
		}
		owner := strings.ToLower(dns.Fqdn(rr.Header().Name))
		if dns.IsSubDomain(zone, owner) {
			merged.Answer = append(merged.Answer, dns.Copy(rr))
		}
	}
	for _, rr := range target.Answer {
		if rr != nil {
			merged.Answer = append(merged.Answer, dns.Copy(rr))
		}
	}
	if len(target.Ns) > 0 {
		for _, rr := range target.Ns {
			if rr != nil {
				merged.Ns = append(merged.Ns, dns.Copy(rr))
			}
		}
	} else {
		for _, rr := range local.Ns {
			if rr == nil || rr.Header() == nil {
				continue
			}
			owner := strings.ToLower(dns.Fqdn(rr.Header().Name))
			if dns.IsSubDomain(zone, owner) {
				merged.Ns = append(merged.Ns, dns.Copy(rr))
			}
		}
	}
	// Carry the EDNS0 OPT record (prefer the downstream response) and other
	// additional records from the local zone or the downstream answer.
	var localOPT, targetOPT *dns.OPT
	for _, rr := range local.Extra {
		if opt, ok := rr.(*dns.OPT); ok {
			localOPT = opt
			continue
		}
		if rr != nil && rr.Header() != nil {
			owner := strings.ToLower(dns.Fqdn(rr.Header().Name))
			if dns.IsSubDomain(zone, owner) {
				merged.Extra = append(merged.Extra, dns.Copy(rr))
			}
		}
	}
	for _, rr := range target.Extra {
		if opt, ok := rr.(*dns.OPT); ok {
			targetOPT = opt
			continue
		}
		if rr != nil {
			merged.Extra = append(merged.Extra, dns.Copy(rr))
		}
	}
	if targetOPT != nil {
		merged.Extra = append(merged.Extra, dns.Copy(targetOPT))
	} else if localOPT != nil {
		merged.Extra = append(merged.Extra, dns.Copy(localOPT))
	}
	return merged
}

func exchangeUpstream(ctx context.Context, req *dns.Msg, addr string, overTCP bool) (*dns.Msg, error) {
	if overTCP {
		return exchangeWithRetries(ctx, req, addr, "tcp", tcpRetryCount)
	}
	resp, err := exchangeWithRetries(ctx, req, addr, "udp", udpRetryCount)
	if err != nil {
		return nil, err
	}
	if resp.Truncated {
		tcpResp, err := exchangeWithRetries(ctx, req, addr, "tcp", tcpRetryCount)
		if err != nil {
			return nil, err
		}
		return tcpResp, nil
	}
	return resp, nil
}

func exchangeWithRetries(ctx context.Context, req *dns.Msg, addr, network string, attempts int) (*dns.Msg, error) {
	if attempts < 1 {
		attempts = 1
	}
	var lastErr error
	for i := 0; i < attempts; i++ {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		client := &dns.Client{Net: network, Timeout: upstreamTimeout}
		if network == "udp" {
			size := uint16(512)
			if opt := req.IsEdns0(); opt != nil && opt.UDPSize() > size {
				size = opt.UDPSize()
			}
			client.UDPSize = size
		}
		query := req.Copy()
		query.Id = dns.Id()
		resp, _, err := client.ExchangeContext(ctx, query, addr)
		if err != nil {
			lastErr = err
			continue
		}
		if resp == nil || !resp.Response || resp.Id != query.Id {
			lastErr = fmt.Errorf("invalid DNS response")
			continue
		}
		resp.Id = req.Id
		return resp, nil
	}
	if lastErr == nil {
		lastErr = fmt.Errorf("no DNS response")
	}
	return nil, lastErr
}

// captureWriter captures a response written by the next plugin chain without
// forwarding it to the original client yet.
type captureWriter struct {
	dns.ResponseWriter
	msg *dns.Msg
}

func (cw *captureWriter) WriteMsg(msg *dns.Msg) error {
	if msg != nil {
		cw.msg = msg.Copy()
	}
	return nil
}

func (cw *captureWriter) Write(buf []byte) (int, error) {
	var msg dns.Msg
	if err := msg.Unpack(buf); err == nil {
		cw.msg = &msg
	}
	return len(buf), nil
}
