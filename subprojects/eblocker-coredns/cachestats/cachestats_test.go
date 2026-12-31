package cachestats

import (
	"context"
	"errors"
	"testing"

	"github.com/coredns/coredns/plugin/metadata"
	"github.com/miekg/dns"
)

type fakeRecorder struct {
	hits   int
	misses int
}

func (f *fakeRecorder) RecordHit()  { f.hits++ }
func (f *fakeRecorder) RecordMiss() { f.misses++ }

type handlerFunc func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error)

func (f handlerFunc) ServeDNS(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
	return f(ctx, w, r)
}
func (f handlerFunc) Name() string { return "test" }

func TestCacheStatsCountsHitsAndMisses(t *testing.T) {
	recorder := &fakeRecorder{}
	hitNext := handlerFunc(func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		return dns.RcodeSuccess, nil
	})
	stats := NewCacheStatsWithRecorder(hitNext, recorder)
	ctx := metadata.ContextWithMetadata(context.Background())
	if rcode, err := stats.ServeDNS(ctx, nil, &dns.Msg{}); rcode != dns.RcodeSuccess || err != nil {
		t.Fatalf("unexpected result: %d %v", rcode, err)
	}
	if recorder.hits != 1 || recorder.misses != 0 {
		t.Fatalf("expected one hit, got hits=%d misses=%d", recorder.hits, recorder.misses)
	}

	missNext := handlerFunc(func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		metadata.SetValueFunc(ctx, "forward/upstream", func() string { return "9.9.9.9:53" })
		return dns.RcodeSuccess, nil
	})
	stats = NewCacheStatsWithRecorder(missNext, recorder)
	ctx = metadata.ContextWithMetadata(context.Background())
	if _, err := stats.ServeDNS(ctx, nil, &dns.Msg{}); err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if recorder.hits != 1 || recorder.misses != 1 {
		t.Fatalf("expected one hit and one miss, got hits=%d misses=%d", recorder.hits, recorder.misses)
	}
}

func TestCacheStatsHandlesErrors(t *testing.T) {
	recorder := &fakeRecorder{}
	next := handlerFunc(func(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
		return dns.RcodeServerFailure, errors.New("upstream failure")
	})
	stats := NewCacheStatsWithRecorder(next, recorder)
	ctx := metadata.ContextWithMetadata(context.Background())
	rcode, err := stats.ServeDNS(ctx, nil, &dns.Msg{})
	if rcode != dns.RcodeServerFailure || err == nil {
		t.Fatalf("expected failure result, got %d %v", rcode, err)
	}
	if recorder.hits != 1 {
		t.Fatalf("expected one hit, got %d", recorder.hits)
	}
}
