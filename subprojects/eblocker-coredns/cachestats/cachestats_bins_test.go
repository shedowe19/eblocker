package cachestats

import (
	"context"
	"errors"
	"sync"
	"testing"
	"time"
)

type flushCall struct {
	hits     int64
	misses   int64
	nowMilli int64
	bins     []binDelta
}

type fakeStore struct {
	mu           sync.Mutex
	restartCalls []int64
	flushes      []flushCall
	trims        []int64
	bins         map[string]int64
	restartErr   error
	flushErr     error
	trimErr      error
}

func newFakeStore() *fakeStore {
	return &fakeStore{bins: make(map[string]int64)}
}

func (f *fakeStore) recordRestart(ctx context.Context, nowMillis int64) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.restartCalls = append(f.restartCalls, nowMillis)
	return f.restartErr
}

func (f *fakeStore) flush(ctx context.Context, hits, misses, nowMillis int64, bins []binDelta) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	copied := append([]binDelta(nil), bins...)
	f.flushes = append(f.flushes, flushCall{hits: hits, misses: misses, nowMilli: nowMillis, bins: copied})
	if f.flushErr != nil {
		return f.flushErr
	}
	if f.bins == nil {
		f.bins = make(map[string]int64)
	}
	if hits > 0 {
		f.bins["legacy:hits"] += hits
	}
	if misses > 0 {
		f.bins["legacy:misses"] += misses
	}
	for _, bin := range bins {
		if bin.hits > 0 {
			f.bins[binFieldName(bin.startMillis, "hits")] += bin.hits
		}
		if bin.misses > 0 {
			f.bins[binFieldName(bin.startMillis, "misses")] += bin.misses
		}
	}
	return nil
}

func (f *fakeStore) trimBins(ctx context.Context, trimBeforeMillis int64) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.trims = append(f.trims, trimBeforeMillis)
	if f.trimErr != nil {
		return f.trimErr
	}
	for field := range f.bins {
		if start, ok := parseBinField(field); ok && start < trimBeforeMillis {
			delete(f.bins, field)
		}
	}
	return nil
}

func newTestRecorder(store *fakeStore, clock *time.Time) *RedisRecorder {
	return newRedisRecorderWithStore(store, func() time.Time { return *clock })
}

func TestBinAccumulationFlushAndLegacyFields(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx := context.Background()

	recorder.RecordHit()
	recorder.RecordMiss()
	now = now.Add(30 * time.Second)
	recorder.RecordHit()
	recorder.RecordHit()
	now = now.Add(10 * time.Second)
	recorder.flush(ctx)

	if len(store.flushes) != 1 {
		t.Fatalf("expected one flush, got %d", len(store.flushes))
	}
	call := store.flushes[0]
	if call.hits != 3 || call.misses != 1 {
		t.Fatalf("unexpected legacy counters hits=%d misses=%d", call.hits, call.misses)
	}
	if call.nowMilli != now.UnixMilli() {
		t.Fatalf("unexpected window_end %d want %d", call.nowMilli, now.UnixMilli())
	}
	if len(call.bins) != 2 {
		t.Fatalf("expected two bins, got %+v", call.bins)
	}
	first := time.Date(2027, 1, 1, 10, 0, 0, 0, time.UTC).UnixMilli()
	second := time.Date(2027, 1, 1, 10, 1, 0, 0, time.UTC).UnixMilli()
	if call.bins[0] != (binDelta{startMillis: first, hits: 1, misses: 1}) {
		t.Fatalf("unexpected first bin %+v", call.bins[0])
	}
	if call.bins[1] != (binDelta{startMillis: second, hits: 2, misses: 0}) {
		t.Fatalf("unexpected second bin %+v", call.bins[1])
	}
	if store.bins[binFieldName(first, "hits")] != 1 || store.bins[binFieldName(first, "misses")] != 1 {
		t.Fatalf("first bin not published: %v", store.bins)
	}
	if store.bins[binFieldName(second, "hits")] != 2 {
		t.Fatalf("second bin not published: %v", store.bins)
	}

	// An empty flush still updates window_end and publishes no empty bins.
	now = now.Add(5 * time.Second)
	recorder.flush(ctx)
	if len(store.flushes) != 2 {
		t.Fatalf("expected second flush")
	}
	empty := store.flushes[1]
	if empty.hits != 0 || empty.misses != 0 || len(empty.bins) != 0 || empty.nowMilli != now.UnixMilli() {
		t.Fatalf("unexpected empty flush %+v", empty)
	}
}

func TestResetCountersDropsPendingButKeepsPublishedBins(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx := context.Background()

	recorder.RecordHit()
	recorder.flush(ctx)
	first := time.Date(2027, 1, 1, 10, 0, 0, 0, time.UTC).UnixMilli()
	second := time.Date(2027, 1, 1, 10, 1, 0, 0, time.UTC).UnixMilli()
	if store.bins[binFieldName(first, "hits")] != 1 {
		t.Fatalf("published bin missing before reset: %v", store.bins)
	}

	now = time.Date(2027, 1, 1, 10, 1, 20, 0, time.UTC)
	recorder.RecordHit()
	recorder.RecordMiss()
	recorder.ResetCounters()
	recorder.flush(ctx)

	last := store.flushes[len(store.flushes)-1]
	if last.hits != 0 || last.misses != 0 || len(last.bins) != 0 {
		t.Fatalf("expected unpublished deltas discarded after reset, got %+v", last)
	}
	if store.bins[binFieldName(first, "hits")] != 1 {
		t.Fatalf("published history bin was lost on reset: %v", store.bins)
	}
	if _, ok := store.bins[binFieldName(second, "hits")]; ok {
		t.Fatalf("unpublished bin should not have been published: %v", store.bins)
	}
	if _, ok := store.bins[binFieldName(second, "misses")]; ok {
		t.Fatalf("unpublished bin should not have been published: %v", store.bins)
	}
}

func TestResetDefaultRecorderCountersDelegates(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	previous := DefaultRecorder
	DefaultRecorder = newTestRecorder(store, &now)
	defer func() { DefaultRecorder = previous }()

	DefaultRecorder.RecordHit()
	ResetDefaultRecorderCounters()
	DefaultRecorder.flush(context.Background())
	if len(store.flushes) != 1 || store.flushes[0].hits != 0 || len(store.flushes[0].bins) != 0 {
		t.Fatalf("reset did not discard pending counters: %+v", store.flushes)
	}
}

func TestStartRecordsRestartAndHandlesError(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	recorder.Start(ctx)
	recorder.Start(ctx)

	store.mu.Lock()
	calls := append([]int64(nil), store.restartCalls...)
	store.mu.Unlock()
	if len(calls) != 1 || calls[0] != now.UnixMilli() {
		t.Fatalf("unexpected restart calls %v", calls)
	}
	// Wait for the canceled run loop to perform its final flush.
	deadline := time.Now().Add(2 * time.Second)
	for {
		store.mu.Lock()
		flushed := len(store.flushes) > 0
		store.mu.Unlock()
		if flushed {
			break
		}
		if time.Now().After(deadline) {
			t.Fatalf("final flush did not happen")
		}
		time.Sleep(5 * time.Millisecond)
	}

	store.restartErr = errors.New("redis down")
	failing := newTestRecorder(store, &now)
	failing.Start(ctx)
	if len(store.restartCalls) != 2 {
		t.Fatalf("expected restart attempt despite error")
	}
}

func TestFlushRedisErrorDropsPendingAndRecovers(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx := context.Background()

	store.flushErr = errors.New("redis unavailable")
	store.trimErr = errors.New("redis unavailable")
	recorder.RecordHit()
	recorder.flush(ctx)
	if len(store.flushes) != 1 || store.flushes[0].hits != 1 {
		t.Fatalf("flush attempt not recorded: %+v", store.flushes)
	}
	if len(store.bins) != 0 {
		t.Fatalf("failed flush must not publish bins: %v", store.bins)
	}

	store.flushErr = nil
	store.trimErr = nil
	recorder.RecordMiss()
	recorder.flush(ctx)
	second := time.Date(2027, 1, 1, 10, 0, 0, 0, time.UTC).UnixMilli()
	if store.flushes[len(store.flushes)-1].misses != 1 {
		t.Fatalf("recovery flush missing miss: %+v", store.flushes)
	}
	if store.bins[binFieldName(second, "misses")] != 1 {
		t.Fatalf("recovery flush missing bin: %v", store.bins)
	}
}

func TestPendingBinsAreBounded(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 0, 0, 0, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	totalBins := maxPendingBins + 25
	for i := 0; i < totalBins; i++ {
		now = time.Date(2027, 1, 1, 0, 0, 0, 0, time.UTC).Add(time.Duration(i) * time.Minute)
		recorder.RecordHit()
	}
	now = now.Add(30 * time.Second)
	recorder.flush(context.Background())
	if len(store.flushes) != 1 {
		t.Fatalf("expected one flush")
	}
	bins := store.flushes[0].bins
	if len(bins) != maxPendingBins {
		t.Fatalf("expected %d bounded pending bins, got %d", maxPendingBins, len(bins))
	}
	firstKept := time.Date(2027, 1, 1, 0, 0, 0, 0, time.UTC).Add(time.Duration(totalBins-maxPendingBins) * time.Minute)
	if bins[0].startMillis != firstKept.UnixMilli() {
		t.Fatalf("oldest bins not evicted first: first=%d want=%d", bins[0].startMillis, firstKept.UnixMilli())
	}
}

func TestClockChangesAndUTCBins(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx := context.Background()

	cet := time.FixedZone("CET", 3600)
	recorder.RecordHit() // 10:00 UTC, 11:00 CET
	recorder.flush(ctx)

	// Clock moves back one minute and back again: bins are keyed by UTC epoch minute.
	now = time.Date(2027, 1, 1, 9, 59, 20, 0, time.UTC)
	recorder.RecordMiss()
	now = time.Date(2027, 1, 1, 10, 1, 5, 0, time.UTC)
	recorder.RecordHit()
	now = time.Date(2027, 1, 1, 11, 1, 5, 0, cet)
	recorder.RecordHit()
	recorder.flush(ctx)

	last := store.flushes[len(store.flushes)-1]
	if len(last.bins) != 2 {
		t.Fatalf("expected two UTC bins in second flush, got %+v", last.bins)
	}
	b0959 := time.Date(2027, 1, 1, 9, 59, 0, 0, time.UTC).UnixMilli()
	b1000 := time.Date(2027, 1, 1, 10, 0, 0, 0, time.UTC).UnixMilli()
	b1001 := time.Date(2027, 1, 1, 10, 1, 0, 0, time.UTC).UnixMilli()
	if last.bins[0].startMillis != b0959 || last.bins[0].misses != 1 {
		t.Fatalf("unexpected backward-clock bin %+v", last.bins[0])
	}
	if last.bins[1].startMillis != b1001 || last.bins[1].hits != 2 {
		t.Fatalf("expected merged 10:01 UTC bin, got %+v", last.bins[1])
	}
	if b1000%binWidthMillis != 0 {
		t.Fatalf("bin start not minute aligned")
	}
}

func TestRetentionTrimScheduleAndCutoff(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx := context.Background()

	cutoff := retentionCutoffMillis(now)
	if cutoff != now.Add(-binRetention-time.Minute).UnixMilli() {
		t.Fatalf("unexpected cutoff %d", cutoff)
	}
	oldStart := cutoff - binWidthMillis
	boundaryStart := cutoff
	store.bins[binFieldName(oldStart, "hits")] = 1
	store.bins[binFieldName(boundaryStart, "hits")] = 2
	recorder.flush(ctx)
	if len(store.trims) != 1 || store.trims[0] != cutoff {
		t.Fatalf("unexpected trims %v", store.trims)
	}
	if _, ok := store.bins[binFieldName(oldStart, "hits")]; ok {
		t.Fatalf("expired bin not trimmed: %v", store.bins)
	}
	if store.bins[binFieldName(boundaryStart, "hits")] != 2 {
		t.Fatalf("boundary bin must be kept: %v", store.bins)
	}

	now = now.Add(30 * time.Second)
	recorder.flush(ctx)
	if len(store.trims) != 1 {
		t.Fatalf("trim should be rate limited within a minute: %v", store.trims)
	}
	now = now.Add(31 * time.Second)
	recorder.flush(ctx)
	if len(store.trims) != 2 {
		t.Fatalf("trim should run again after a minute: %v", store.trims)
	}
	if store.trims[1] != retentionCutoffMillis(now) {
		t.Fatalf("unexpected second cutoff %d", store.trims[1])
	}
	// A bin inside the 24h retention horizon stays available.
	recent := binStartMillis(now.Add(-24 * time.Hour))
	if recent < retentionCutoffMillis(now) {
		t.Fatalf("bin within 24h must not be cut off")
	}
}

func TestParseBinFieldAndExpiredBinFields(t *testing.T) {
	start := time.Date(2027, 1, 1, 10, 0, 0, 0, time.UTC).UnixMilli()
	validHits := binFieldName(start, "hits")
	validMisses := binFieldName(start, "misses")
	if parsed, ok := parseBinField(validHits); !ok || parsed != start {
		t.Fatalf("valid hits field rejected: %q", validHits)
	}
	if parsed, ok := parseBinField(validMisses); !ok || parsed != start {
		t.Fatalf("valid misses field rejected: %q", validMisses)
	}
	for _, bad := range []string{"", "hits", ":", "123:", ":hits", "abc:hits", "-60000:hits", "123:other"} {
		if _, ok := parseBinField(bad); ok {
			t.Fatalf("malformed field accepted: %q", bad)
		}
	}
	cutoff := start + binWidthMillis
	scan := []string{
		validHits, "3",
		"bad", "1",
		binFieldName(start+2*binWidthMillis, "misses"), "4",
		binFieldName(start, "misses"), "2",
		"123:other", "9",
	}
	expired := expiredBinFields(scan, cutoff)
	if len(expired) != 2 || expired[0] != validHits || expired[1] != validMisses {
		t.Fatalf("unexpected expired fields %v", expired)
	}
}

func TestConcurrentRecordFlushKeepsTotals(t *testing.T) {
	store := newFakeStore()
	now := time.Date(2027, 1, 1, 10, 0, 30, 0, time.UTC)
	recorder := newTestRecorder(store, &now)
	ctx := context.Background()

	const workers = 8
	const perWorker = 500
	var wg sync.WaitGroup
	for w := 0; w < workers; w++ {
		wg.Add(1)
		go func(id int) {
			defer wg.Done()
			for i := 0; i < perWorker; i++ {
				if (id+i)%2 == 0 {
					recorder.RecordHit()
				} else {
					recorder.RecordMiss()
				}
				if i%100 == 0 {
					recorder.flush(ctx)
				}
			}
		}(w)
	}
	wg.Wait()
	recorder.flush(ctx)

	var legacyHits, legacyMisses, binHits, binMisses int64
	for _, call := range store.flushes {
		legacyHits += call.hits
		legacyMisses += call.misses
		for _, bin := range call.bins {
			binHits += bin.hits
			binMisses += bin.misses
		}
	}
	wantHits := int64(workers * perWorker / 2)
	wantMisses := int64(workers * perWorker / 2)
	if legacyHits != wantHits || legacyMisses != wantMisses {
		t.Fatalf("legacy totals mismatch hits=%d misses=%d", legacyHits, legacyMisses)
	}
	if binHits != wantHits || binMisses != wantMisses {
		t.Fatalf("bin totals mismatch hits=%d misses=%d", binHits, binMisses)
	}
}
