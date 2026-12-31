package localzones

import (
	"context"
	"errors"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coredns/coredns/plugin/pkg/dnstest"
	"github.com/coredns/coredns/plugin/test"
	"github.com/miekg/dns"
)

type testNext struct {
	calls atomic.Int64
	fn    func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error)
}

func (n *testNext) Name() string { return "testnext" }

func (n *testNext) ServeDNS(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
	n.calls.Add(1)
	if n.fn != nil {
		return n.fn(ctx, w, r)
	}
	return dns.RcodeSuccess, nil
}

type mockResolver struct {
	addr     string
	udpConn  net.PacketConn
	tcpLn    net.Listener
	udpSrv   *dns.Server
	tcpSrv   *dns.Server
	udpCount atomic.Int64
	tcpCount atomic.Int64
}

func startMockResolver(t *testing.T, udpHandler, tcpHandler dns.HandlerFunc) *mockResolver {
	t.Helper()
	mr := &mockResolver{}
	var udpConn net.PacketConn
	var tcpLn net.Listener
	var err error
	for i := 0; i < 5; i++ {
		udpConn, err = net.ListenPacket("udp4", "127.0.0.1:0")
		if err != nil {
			t.Fatalf("could not listen udp: %v", err)
		}
		port := udpConn.LocalAddr().(*net.UDPAddr).Port
		if tcpHandler != nil {
			tcpLn, err = net.Listen("tcp4", net.JoinHostPort("127.0.0.1", strconv.Itoa(port)))
			if err != nil {
				_ = udpConn.Close()
				continue
			}
		}
		mr.addr = net.JoinHostPort("127.0.0.1", strconv.Itoa(port))
		break
	}
	if mr.addr == "" {
		t.Fatalf("could not allocate resolver sockets")
	}
	mr.udpConn = udpConn
	mr.tcpLn = tcpLn
	udp := dns.HandlerFunc(func(w dns.ResponseWriter, r *dns.Msg) {
		mr.udpCount.Add(1)
		if udpHandler != nil {
			udpHandler(w, r)
		}
	})
	mr.udpSrv = &dns.Server{PacketConn: udpConn, Handler: udp}
	started := make(chan struct{})
	mr.udpSrv.NotifyStartedFunc = func() { close(started) }
	go func() { _ = mr.udpSrv.ActivateAndServe() }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		t.Fatalf("mock udp resolver did not start")
	}
	if tcpHandler != nil {
		tcp := dns.HandlerFunc(func(w dns.ResponseWriter, r *dns.Msg) {
			mr.tcpCount.Add(1)
			tcpHandler(w, r)
		})
		mr.tcpSrv = &dns.Server{Listener: tcpLn, Handler: tcp}
		startedTCP := make(chan struct{})
		mr.tcpSrv.NotifyStartedFunc = func() { close(startedTCP) }
		go func() { _ = mr.tcpSrv.ActivateAndServe() }()
		select {
		case <-startedTCP:
		case <-time.After(3 * time.Second):
			t.Fatalf("mock tcp resolver did not start")
		}
	}
	t.Cleanup(func() {
		_ = mr.udpSrv.Shutdown()
		_ = mr.udpConn.Close()
		if mr.tcpSrv != nil {
			_ = mr.tcpSrv.Shutdown()
			_ = mr.tcpLn.Close()
		}
	})
	return mr
}

func startIPv6MockResolver(t *testing.T, handler dns.HandlerFunc) (string, bool) {
	t.Helper()
	conn, err := net.ListenPacket("udp6", "[::1]:0")
	if err != nil {
		return "", false
	}
	srv := &dns.Server{PacketConn: conn, Handler: handler}
	started := make(chan struct{})
	srv.NotifyStartedFunc = func() { close(started) }
	go func() { _ = srv.ActivateAndServe() }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		_ = conn.Close()
		return "", false
	}
	t.Cleanup(func() {
		_ = srv.Shutdown()
		_ = conn.Close()
	})
	return conn.LocalAddr().String(), true
}

func hostPort(t *testing.T, addr string) (string, int) {
	t.Helper()
	host, portString, err := net.SplitHostPort(addr)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(portString)
	if err != nil {
		t.Fatal(err)
	}
	return host, port
}

func mustRule(t *testing.T, zone, addr string) ViewRule {
	t.Helper()
	host, port := hostPort(t, addr)
	normalized, err := NormalizeZone(zone)
	if err != nil {
		t.Fatal(err)
	}
	target, err := ValidateTarget(host, port, "", nil)
	if err != nil {
		t.Fatal(err)
	}
	return ViewRule{Zone: normalized, Target: target.Addr.String(), Addr: target.Addr, Port: target.Port, Interface: target.Interface}
}

func runQuery(t *testing.T, lz *LocalZones, qname string, qtype uint16, tcp bool) (*dns.Msg, int) {
	t.Helper()
	req := new(dns.Msg)
	req.SetQuestion(dns.Fqdn(qname), qtype)
	rec := dnstest.NewRecorder(&test.ResponseWriter{TCP: tcp})
	rcode, err := lz.ServeDNS(context.Background(), rec, req)
	if err != nil {
		t.Fatalf("ServeDNS(%s %s) returned error: %v", qname, dns.TypeToString[qtype], err)
	}
	if rec.Msg != nil {
		if rec.Msg.Rcode != rcode && rcode == 0 {
			// Plugin wrote a response with its own rcode.
		}
		return rec.Msg, rec.Msg.Rcode
	}
	return &dns.Msg{Rcode: rcode}, rcode
}

func answeringHandler(ttl uint32, ad bool) dns.HandlerFunc {
	return func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.AuthenticatedData = ad
		if len(r.Question) == 0 {
			_ = w.WriteMsg(resp)
			return
		}
		q := r.Question[0]
		hdr := dns.RR_Header{Name: q.Name, Class: dns.ClassINET, Ttl: ttl}
		switch q.Qtype {
		case dns.TypeA:
			hdr.Rrtype = dns.TypeA
			resp.Answer = append(resp.Answer, &dns.A{Hdr: hdr, A: net.ParseIP("192.168.1.50").To4()})
		case dns.TypeAAAA:
			hdr.Rrtype = dns.TypeAAAA
			resp.Answer = append(resp.Answer, &dns.AAAA{Hdr: hdr, AAAA: net.ParseIP("fd00::50")})
		case dns.TypeSOA:
			hdr.Rrtype = dns.TypeSOA
			resp.Answer = append(resp.Answer, &dns.SOA{Hdr: hdr, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Serial: 1, Refresh: 60, Retry: 60, Expire: 60, Minttl: 30})
		case dns.TypeSRV:
			hdr.Rrtype = dns.TypeSRV
			resp.Answer = append(resp.Answer, &dns.SRV{Hdr: hdr, Priority: 1, Weight: 2, Port: 8080, Target: "host.fritz.box."})
		case dns.TypeTXT:
			hdr.Rrtype = dns.TypeTXT
			resp.Answer = append(resp.Answer, &dns.TXT{Hdr: hdr, Txt: []string{"hello", "world"}})
		case dns.TypeCNAME:
			hdr.Rrtype = dns.TypeCNAME
			resp.Answer = append(resp.Answer, &dns.CNAME{Hdr: hdr, Target: "other.fritz.box."})
		default:
			hdr.Rrtype = dns.TypeA
			resp.Answer = append(resp.Answer, &dns.A{Hdr: hdr, A: net.ParseIP("192.168.1.50").To4()})
		}
		_ = w.WriteMsg(resp)
	}
}

func TestForwardsZoneAndSubdomainsWithLongestMatch(t *testing.T) {
	rootResolver := startMockResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 10}, A: net.ParseIP("192.168.1.10").To4()}}
		_ = w.WriteMsg(resp)
	}, nil)
	specificResolver := startMockResolver(t, answeringHandler(42, true), nil)
	next := &testNext{}
	lz := NewLocalZones(next, []ViewRule{
		mustRule(t, "box.", rootResolver.addr),
		mustRule(t, "fritz.box.", specificResolver.addr),
	}, "pass", "", NoopStatsRecorder{})

	for _, tc := range []struct {
		name string
		ip   string
	}{
		{"fritz.box.", "192.168.1.50"},
		{"device.fritz.box.", "192.168.1.50"},
		{"deep.device.FRITZ.BOX.", "192.168.1.50"},
		{"other.box.", "192.168.1.10"},
	} {
		resp, rcode := runQuery(t, lz, tc.name, dns.TypeA, false)
		if rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
			t.Fatalf("%s: expected answer, got rcode=%s answers=%v", tc.name, dns.RcodeToString[rcode], resp.Answer)
		}
		if got := resp.Answer[0].(*dns.A).A.String(); got != tc.ip {
			t.Errorf("%s: got %s, want %s", tc.name, got, tc.ip)
		}
		if resp.AuthenticatedData {
			t.Errorf("%s: AD bit must be cleared for local answers", tc.name)
		}
	}

	resp, rcode := runQuery(t, lz, "fritz.box.example.org.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess {
		t.Fatalf("similar domain: unexpected rcode %s", dns.RcodeToString[rcode])
	}
	if len(resp.Answer) != 0 {
		t.Fatalf("similar domain must not be answered by local rules: %v", resp.Answer)
	}
	if next.calls.Load() != 1 {
		t.Errorf("similar domain must be passed to next plugin, got %d calls", next.calls.Load())
	}
	if specificResolver.udpCount.Load() == 0 || rootResolver.udpCount.Load() != 1 {
		t.Errorf("unexpected upstream counters root=%d specific=%d", rootResolver.udpCount.Load(), specificResolver.udpCount.Load())
	}
}

func TestAllRecordTypesAndIPv6OnlyDevice(t *testing.T) {
	handler := func(w dns.ResponseWriter, r *dns.Msg) {
		q := r.Question[0]
		resp := new(dns.Msg)
		resp.SetReply(r)
		switch q.Qtype {
		case dns.TypeA:
			if strings.HasPrefix(q.Name, "v6only.") {
				resp.Ns = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: "fritz.box.", Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 60}, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Minttl: 30}}
			} else {
				resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 60}, A: net.ParseIP("192.168.1.51").To4()}}
			}
		case dns.TypeAAAA:
			resp.Answer = []dns.RR{&dns.AAAA{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeAAAA, Class: dns.ClassINET, Ttl: 60}, AAAA: net.ParseIP("fd00::51")}}
		case dns.TypeSOA:
			resp.Answer = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 60}, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Minttl: 30}}
		case dns.TypeSRV:
			resp.Answer = []dns.RR{&dns.SRV{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeSRV, Class: dns.ClassINET, Ttl: 60}, Target: "host.fritz.box.", Port: 80}}
		case dns.TypeTXT:
			resp.Answer = []dns.RR{&dns.TXT{Hdr: dns.RR_Header{Name: q.Name, Rrtype: dns.TypeTXT, Class: dns.ClassINET, Ttl: 60}, Txt: []string{"router"}}}
		}
		_ = w.WriteMsg(resp)
	}
	resolver := startMockResolver(t, handler, nil)
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	for _, qtype := range []uint16{dns.TypeA, dns.TypeAAAA, dns.TypeSOA, dns.TypeSRV, dns.TypeTXT} {
		resp, rcode := runQuery(t, lz, "host.fritz.box.", qtype, false)
		if rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
			t.Errorf("%s: expected answer, got rcode=%s answers=%v", dns.TypeToString[qtype], dns.RcodeToString[rcode], resp.Answer)
		}
	}
	// IPv6-only device: A must be NODATA, never synthesize an A record.
	resp, rcode := runQuery(t, lz, "v6only.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess || len(resp.Answer) != 0 {
		t.Errorf("IPv6-only A: expected NODATA, got rcode=%s answers=%v", dns.RcodeToString[rcode], resp.Answer)
	}
	resp, rcode = runQuery(t, lz, "v6only.fritz.box.", dns.TypeAAAA, false)
	if rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
		t.Errorf("IPv6-only AAAA: expected answer, got rcode=%s answers=%v", dns.RcodeToString[rcode], resp.Answer)
	}
}

func TestPreservesNXDOMAINAndNODATA(t *testing.T) {
	resolver := startMockResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		q := r.Question[0]
		if q.Name == "missing.fritz.box." {
			resp.Rcode = dns.RcodeNameError
		}
		resp.Ns = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: "fritz.box.", Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 60}, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Minttl: 60}}
		_ = w.WriteMsg(resp)
	}, nil)
	next := &testNext{}
	lz := NewLocalZones(next, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	resp, rcode := runQuery(t, lz, "missing.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeNameError {
		t.Fatalf("expected NXDOMAIN, got %s", dns.RcodeToString[rcode])
	}
	if len(resp.Ns) != 1 {
		t.Fatalf("expected SOA in NXDOMAIN response")
	}
	resp, rcode = runQuery(t, lz, "present.fritz.box.", dns.TypeAAAA, false)
	if rcode != dns.RcodeSuccess || len(resp.Answer) != 0 || len(resp.Ns) != 1 {
		t.Fatalf("expected NODATA with SOA, got rcode=%s answers=%v ns=%v", dns.RcodeToString[rcode], resp.Answer, resp.Ns)
	}
	if next.calls.Load() != 0 {
		t.Fatalf("local negative answers must never fall through to next plugin")
	}
}

func TestTimeoutRetriesThenSERVFAILWithoutLeak(t *testing.T) {
	oldTimeout, oldUDP := upstreamTimeout, udpRetryCount
	upstreamTimeout = 50 * time.Millisecond
	udpRetryCount = 2
	t.Cleanup(func() {
		upstreamTimeout, udpRetryCount = oldTimeout, oldUDP
	})
	dropHandler := func(w dns.ResponseWriter, r *dns.Msg) {}
	resolver := startMockResolver(t, dropHandler, nil)
	next := &testNext{fn: func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		t.Fatalf("local name leaked to next resolver: %s", r.Question[0].Name)
		return dns.RcodeSuccess, nil
	}}
	lz := NewLocalZones(next, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	resp, rcode := runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeServerFailure {
		t.Fatalf("expected SERVFAIL, got %s (%v)", dns.RcodeToString[rcode], resp)
	}
	if next.calls.Load() != 0 {
		t.Fatalf("next plugin must not be called on upstream failure")
	}
	if got := resolver.udpCount.Load(); got != 2 {
		t.Errorf("expected 2 bounded attempts, got %d", got)
	}
}

func TestUDPTruncatedFallsBackToTCP(t *testing.T) {
	fullHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("192.168.1.77").To4()}}
		_ = w.WriteMsg(resp)
	}
	udpHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Truncated = true
		_ = w.WriteMsg(resp)
	}
	resolver := startMockResolver(t, udpHandler, fullHandler)
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	resp, rcode := runQuery(t, lz, "big.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess || len(resp.Answer) != 1 || resp.Truncated {
		t.Fatalf("expected full TCP answer, got rcode=%s truncated=%v answers=%v", dns.RcodeToString[rcode], resp.Truncated, resp.Answer)
	}
	if resolver.udpCount.Load() != 1 || resolver.tcpCount.Load() != 1 {
		t.Fatalf("expected 1 UDP + 1 TCP upstream query, got udp=%d tcp=%d", resolver.udpCount.Load(), resolver.tcpCount.Load())
	}
}

func TestTCPClientUsesTCPUpstream(t *testing.T) {
	resolver := startMockResolver(t, answeringHandler(30, false), answeringHandler(30, false))
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	_, rcode := runQuery(t, lz, "device.fritz.box.", dns.TypeA, true)
	if rcode != dns.RcodeSuccess {
		t.Fatalf("expected success over TCP, got %s", dns.RcodeToString[rcode])
	}
	if resolver.tcpCount.Load() != 1 || resolver.udpCount.Load() != 0 {
		t.Fatalf("expected only TCP upstream query, got udp=%d tcp=%d", resolver.udpCount.Load(), resolver.tcpCount.Load())
	}
}

func TestDeniedZoneReturnsRefusedWithoutLeak(t *testing.T) {
	resolver := startMockResolver(t, answeringHandler(30, false), nil)
	next := &testNext{fn: func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		t.Fatalf("denied zone leaked to next resolver: %s", r.Question[0].Name)
		return dns.RcodeSuccess, nil
	}}
	lz := NewLocalZones(next, []ViewRule{
		{Zone: "fritz.box.", Deny: true},
		mustRule(t, "box.", resolver.addr),
	}, "pass", "", NoopStatsRecorder{})
	_, rcode := runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeRefused {
		t.Fatalf("expected REFUSED for denied profile zone, got %s", dns.RcodeToString[rcode])
	}
	if next.calls.Load() != 0 || resolver.udpCount.Load() != 0 {
		t.Fatalf("denied zone must not contact any upstream (next=%d local=%d)", next.calls.Load(), resolver.udpCount.Load())
	}
	// A different, allowed zone still works.
	_, rcode = runQuery(t, lz, "device.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess {
		t.Fatalf("expected allowed zone to work, got %s", dns.RcodeToString[rcode])
	}
}

func TestCacheRespectsRouterTTLAndInvalidatesByAge(t *testing.T) {
	resolver := startMockResolver(t, answeringHandler(5, false), nil)
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	now := time.Unix(1700000000, 0)
	lz.now = func() time.Time { return now }

	resp, rcode := runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess || resp.Answer[0].Header().Ttl != 5 {
		t.Fatalf("expected TTL 5 from router, got rcode=%s answers=%v", dns.RcodeToString[rcode], resp.Answer)
	}
	now = now.Add(3 * time.Second)
	resp, _ = runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if len(resp.Answer) != 1 || resp.Answer[0].Header().Ttl != 2 {
		t.Fatalf("expected cached TTL 2 after 3s, got %v", resp.Answer)
	}
	if resolver.udpCount.Load() != 1 {
		t.Fatalf("expected cache hit, upstream queried %d times", resolver.udpCount.Load())
	}
	now = now.Add(3 * time.Second)
	_, rcode = runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess || resolver.udpCount.Load() != 2 {
		t.Fatalf("expected cache expiry after TTL, upstream queries=%d", resolver.udpCount.Load())
	}
}

func TestNegativeCacheRespectsSOATTL(t *testing.T) {
	handler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Rcode = dns.RcodeNameError
		resp.Ns = []dns.RR{&dns.SOA{Hdr: dns.RR_Header{Name: "fritz.box.", Rrtype: dns.TypeSOA, Class: dns.ClassINET, Ttl: 60}, Ns: "ns.fritz.box.", Mbox: "admin.fritz.box.", Minttl: 2}}
		_ = w.WriteMsg(resp)
	}
	resolver := startMockResolver(t, handler, nil)
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	now := time.Unix(1700000000, 0)
	lz.now = func() time.Time { return now }
	for i := 0; i < 2; i++ {
		_, rcode := runQuery(t, lz, "missing.fritz.box.", dns.TypeA, false)
		if rcode != dns.RcodeNameError {
			t.Fatalf("expected NXDOMAIN, got %s", dns.RcodeToString[rcode])
		}
	}
	if resolver.udpCount.Load() != 1 {
		t.Fatalf("expected negative cache hit, upstream queries=%d", resolver.udpCount.Load())
	}
	now = now.Add(3 * time.Second)
	_, _ = runQuery(t, lz, "missing.fritz.box.", dns.TypeA, false)
	if resolver.udpCount.Load() != 2 {
		t.Fatalf("expected negative cache expiry after SOA TTL, upstream queries=%d", resolver.udpCount.Load())
	}
}

func TestExternalCNAMEIsReResolvedThroughNext(t *testing.T) {
	localHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{
			&dns.CNAME{Hdr: dns.RR_Header{Name: "alias.fritz.box.", Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30}, Target: "www.example.org."},
			&dns.A{Hdr: dns.RR_Header{Name: "www.example.org.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("10.9.9.9").To4()},
		}
		resp.AuthenticatedData = true
		_ = w.WriteMsg(resp)
	}
	resolver := startMockResolver(t, localHandler, nil)
	var nextQName string
	var nextCalls atomic.Int64
	next := &testNext{fn: func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		nextCalls.Add(1)
		nextQName = r.Question[0].Name
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.AuthenticatedData = true
		resp.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 20}, A: net.ParseIP("203.0.113.5").To4()}}
		_ = w.WriteMsg(resp)
		return dns.RcodeSuccess, nil
	}}
	lz := NewLocalZones(next, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", NoopStatsRecorder{})
	resp, rcode := runQuery(t, lz, "alias.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess {
		t.Fatalf("expected success, got %s", dns.RcodeToString[rcode])
	}
	if nextCalls.Load() != 1 || nextQName != "www.example.org." {
		t.Fatalf("expected external target resolved via next, calls=%d qname=%q", nextCalls.Load(), nextQName)
	}
	if len(resp.Answer) != 2 {
		t.Fatalf("expected CNAME chain plus resolved target answer, got %v", resp.Answer)
	}
	if got := resp.Answer[1].(*dns.A).A.String(); got != "203.0.113.5" {
		t.Fatalf("router-provided external address was used instead of pipeline answer: got %s", got)
	}
	if resp.AuthenticatedData {
		t.Fatal("AD bit must be cleared when a local unsigned CNAME is part of the answer")
	}
}

func TestExternalCNAMETargetIsCheckedByDomainFilter(t *testing.T) {
	localHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{
			&dns.CNAME{Hdr: dns.RR_Header{Name: "alias.fritz.box.", Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30}, Target: "blocked.example."},
			&dns.A{Hdr: dns.RR_Header{Name: "blocked.example.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 30}, A: net.ParseIP("10.9.9.9").To4()},
		}
		_ = w.WriteMsg(resp)
	}
	resolver := startMockResolver(t, localHandler, nil)
	filterConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer filterConn.Close()
	filterAddr := filterConn.LocalAddr().String()
	go func() {
		buf := make([]byte, 1024)
		for {
			n, addr, err := filterConn.ReadFrom(buf)
			if err != nil {
				return
			}
			req := string(buf[:n])
			if strings.Contains(req, "blocked.example") {
				_, _ = filterConn.WriteTo([]byte("OK message=,7,,,192.0.2.99\n"), addr)
			} else {
				_, _ = filterConn.WriteTo([]byte("ERR\n"), addr)
			}
		}
	}()
	next := &testNext{fn: func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		t.Fatalf("blocked external CNAME target leaked to next resolver")
		return dns.RcodeSuccess, nil
	}}
	lz := NewLocalZones(next, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "deny", filterAddr, NoopStatsRecorder{})
	resp, rcode := runQuery(t, lz, "alias.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess {
		t.Fatalf("expected blocking response, got %s", dns.RcodeToString[rcode])
	}
	if len(resp.Answer) != 1 {
		t.Fatalf("expected single blocking A answer, got %v", resp.Answer)
	}
	if got := resp.Answer[0].(*dns.A).A.String(); got != "192.0.2.99" {
		t.Fatalf("expected access denied IP, got %s", got)
	}
	if next.calls.Load() != 0 {
		t.Fatalf("blocked target must not be resolved externally")
	}
}

func TestFilterFailureFailsClosed(t *testing.T) {
	localHandler := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{
			&dns.CNAME{Hdr: dns.RR_Header{Name: "alias.fritz.box.", Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30}, Target: "ext.example."},
		}
		_ = w.WriteMsg(resp)
	}
	resolver := startMockResolver(t, localHandler, nil)
	// Pick a port with no listener.
	deadConn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	deadAddr := deadConn.LocalAddr().String()
	_ = deadConn.Close()
	next := &testNext{fn: func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		t.Fatalf("must not resolve target when filter is unavailable and action=deny")
		return dns.RcodeSuccess, nil
	}}
	lz := NewLocalZones(next, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "deny", deadAddr, NoopStatsRecorder{})
	_, rcode := runQuery(t, lz, "alias.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeServerFailure {
		t.Fatalf("expected SERVFAIL on filter failure with deny action, got %s", dns.RcodeToString[rcode])
	}
}

func TestStatsRecorderSeesHitsAndErrors(t *testing.T) {
	oldTimeout := upstreamTimeout
	upstreamTimeout = 50 * time.Millisecond
	t.Cleanup(func() { upstreamTimeout = oldTimeout })
	resolver := startMockResolver(t, answeringHandler(5, false), nil)
	recorder := &recordingStats{}
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", recorder)
	_, _ = runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if recorder.hits.Load() != 1 || recorder.errors.Load() != 0 {
		t.Fatalf("expected one hit, got hits=%d errors=%d", recorder.hits.Load(), recorder.errors.Load())
	}
	dropping := startMockResolver(t, func(w dns.ResponseWriter, r *dns.Msg) {}, nil)
	lzDrop := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "lan.", dropping.addr)}, "pass", "", recorder)
	_, rcode := runQuery(t, lzDrop, "host.lan.", dns.TypeA, false)
	if rcode != dns.RcodeServerFailure || recorder.errors.Load() != 1 {
		t.Fatalf("expected one error, rcode=%s errors=%d", dns.RcodeToString[rcode], recorder.errors.Load())
	}
	if recorder.lastReason == "" || strings.Contains(recorder.lastReason, "host.lan") {
		t.Fatalf("error reason must be generic and must not contain query names: %q", recorder.lastReason)
	}
}

type recordingStats struct {
	hits       atomic.Int64
	errors     atomic.Int64
	lastReason string
	mu         sync.Mutex
}

func (r *recordingStats) Start() {}
func (r *recordingStats) Stop()  {}
func (r *recordingStats) RecordHit(string, time.Duration) {
	r.hits.Add(1)
}
func (r *recordingStats) RecordError(_ string, reason string, _ time.Duration) {
	r.errors.Add(1)
	r.mu.Lock()
	r.lastReason = reason
	r.mu.Unlock()
}

func TestIPv6Upstream(t *testing.T) {
	addr, ok := startIPv6MockResolver(t, answeringHandler(30, false))
	if !ok {
		t.Skip("IPv6 loopback not available")
	}
	host, port := hostPort(t, addr)
	target, err := ValidateTarget(host, port, "", nil)
	if err != nil {
		t.Fatal(err)
	}
	rule := ViewRule{Zone: "fritz.box.", Target: target.Addr.String(), Addr: target.Addr, Port: target.Port}
	lz := NewLocalZones(&testNext{}, []ViewRule{rule}, "pass", "", NoopStatsRecorder{})
	resp, rcode := runQuery(t, lz, "v6.fritz.box.", dns.TypeAAAA, false)
	if rcode != dns.RcodeSuccess || len(resp.Answer) != 1 {
		t.Fatalf("IPv6 upstream query failed: rcode=%s answers=%v", dns.RcodeToString[rcode], resp.Answer)
	}
}

func TestCNAMELoopBetweenLocalZonesIsBounded(t *testing.T) {
	handlerA := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.CNAME{
			Hdr:    dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30},
			Target: "y.b.test.",
		}}
		_ = w.WriteMsg(resp)
	}
	handlerB := func(w dns.ResponseWriter, r *dns.Msg) {
		resp := new(dns.Msg)
		resp.SetReply(r)
		resp.Answer = []dns.RR{&dns.CNAME{
			Hdr:    dns.RR_Header{Name: r.Question[0].Name, Rrtype: dns.TypeCNAME, Class: dns.ClassINET, Ttl: 30},
			Target: "x.a.test.",
		}}
		_ = w.WriteMsg(resp)
	}
	resolverA := startMockResolver(t, handlerA, nil)
	resolverB := startMockResolver(t, handlerB, nil)
	next := &testNext{fn: func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		t.Fatalf("looping CNAME chain must not fall through to next resolver")
		return dns.RcodeSuccess, nil
	}}
	lz := NewLocalZones(next, []ViewRule{
		mustRule(t, "a.test.", resolverA.addr),
		mustRule(t, "b.test.", resolverB.addr),
	}, "pass", "", NoopStatsRecorder{})
	_, rcode := runQuery(t, lz, "x.a.test.", dns.TypeA, false)
	if rcode != dns.RcodeServerFailure {
		t.Fatalf("expected SERVFAIL for CNAME loop, got %s", dns.RcodeToString[rcode])
	}
	if resolverA.udpCount.Load() != 1 || resolverB.udpCount.Load() != 1 || next.calls.Load() != 0 {
		t.Fatalf("CNAME loop not bounded: a=%d b=%d next=%d",
			resolverA.udpCount.Load(), resolverB.udpCount.Load(), next.calls.Load())
	}
}

func TestCacheKeySeparatesRulesAndProfiles(t *testing.T) {
	r1 := ViewRule{Zone: "a.example.", Target: "192.168.1.1", Addr: mustAddr("192.168.1.1"), Port: 53}
	r2 := ViewRule{Zone: "b.example.", Target: "192.168.1.1", Addr: mustAddr("192.168.1.1"), Port: 53}
	r3 := ViewRule{Zone: "a.example.", Target: "192.168.1.2", Addr: mustAddr("192.168.1.2"), Port: 53}
	req := new(dns.Msg)
	req.SetQuestion("x.example.", dns.TypeA)
	k1 := cacheKey(r1, "x.example.", dns.TypeA, dns.ClassINET, req)
	k2 := cacheKey(r2, "x.example.", dns.TypeA, dns.ClassINET, req)
	k3 := cacheKey(r3, "x.example.", dns.TypeA, dns.ClassINET, req)
	if k1 == k2 || k1 == k3 || k2 == k3 {
		t.Fatalf("cache keys must differ per rule zone and target: %q %q %q", k1, k2, k3)
	}
}

func mustAddr(s string) netip.Addr {
	return netip.MustParseAddr(s)
}

func TestViewRuleEndpoint(t *testing.T) {
	rule := ViewRule{Zone: "fritz.box.", Target: "192.168.1.1", Addr: mustAddr("192.168.1.1"), Port: 53}
	if rule.Endpoint() != "192.168.1.1:53" {
		t.Fatalf("unexpected endpoint %q", rule.Endpoint())
	}
	linkLocal := ViewRule{Zone: "lan.", Target: "fe80::1", Addr: mustAddr("fe80::1"), Port: 5353, Interface: "eth0"}
	if linkLocal.Endpoint() != "[fe80::1%eth0]:5353" {
		t.Fatalf("unexpected link-local endpoint %q", linkLocal.Endpoint())
	}
}

func TestCacheFullReplacesExistingKeyWithoutEvictingOther(t *testing.T) {
	cache := newZoneCache(2)
	now := time.Unix(1700000000, 0)
	msgA := new(dns.Msg)
	msgA.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: "a.example.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 60}, A: net.ParseIP("192.168.1.1").To4()}}
	msgA2 := new(dns.Msg)
	msgA2.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: "a.example.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 60}, A: net.ParseIP("192.168.1.9").To4()}}
	msgB := new(dns.Msg)
	msgB.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: "b.example.", Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 60}, A: net.ParseIP("192.168.1.2").To4()}}

	cache.put("a", msgA, 60, now)
	cache.put("b", msgB, 60, now.Add(time.Second))
	cache.put("a", msgA2, 60, now.Add(2*time.Second))

	if cache.len() != 2 {
		t.Fatalf("expected cache size 2, got %d", cache.len())
	}
	gotB := cache.get("b", now.Add(3*time.Second))
	if gotB == nil || len(gotB.Answer) != 1 {
		t.Fatalf("expected key b to remain in full cache, got %v", gotB)
	}
	gotA := cache.get("a", now.Add(3*time.Second))
	if gotA == nil || len(gotA.Answer) != 1 || !gotA.Answer[0].(*dns.A).A.Equal(net.ParseIP("192.168.1.9")) {
		t.Fatalf("expected key a to be replaced, got %v", gotA)
	}
}

type failingResponseWriter struct {
	test.ResponseWriter
}

func (f *failingResponseWriter) WriteMsg(*dns.Msg) error {
	return errors.New("delivery failed")
}

func TestCachedHitDeliveryFailureIsRecordedAsErrorNotHit(t *testing.T) {
	resolver := startMockResolver(t, answeringHandler(60, false), nil)
	recorder := &recordingStats{}
	lz := NewLocalZones(&testNext{}, []ViewRule{mustRule(t, "fritz.box.", resolver.addr)}, "pass", "", recorder)

	_, rcode := runQuery(t, lz, "device.fritz.box.", dns.TypeA, false)
	if rcode != dns.RcodeSuccess || recorder.hits.Load() != 1 || recorder.errors.Load() != 0 {
		t.Fatalf("expected priming query to succeed with one hit, rcode=%s hits=%d errors=%d",
			dns.RcodeToString[rcode], recorder.hits.Load(), recorder.errors.Load())
	}

	req := new(dns.Msg)
	req.SetQuestion("device.fritz.box.", dns.TypeA)
	rcode, err := lz.ServeDNS(context.Background(), &failingResponseWriter{}, req)
	if err != nil {
		t.Fatalf("ServeDNS returned unexpected error: %v", err)
	}
	if rcode != dns.RcodeServerFailure {
		t.Fatalf("expected SERVFAIL on cached response write failure, got %s", dns.RcodeToString[rcode])
	}
	if recorder.hits.Load() != 1 || recorder.errors.Load() != 1 {
		t.Fatalf("expected delivery failure to count as error only, hits=%d errors=%d", recorder.hits.Load(), recorder.errors.Load())
	}
	if recorder.lastReason != "response write failed" {
		t.Fatalf("expected write failure reason, got %q", recorder.lastReason)
	}
	if resolver.udpCount.Load() != 1 {
		t.Fatalf("expected cached response not to query upstream again, queries=%d", resolver.udpCount.Load())
	}
}
