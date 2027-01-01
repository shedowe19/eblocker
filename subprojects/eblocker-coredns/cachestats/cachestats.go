package cachestats

import (
	"context"
	"sort"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/coredns/coredns/plugin"
	"github.com/coredns/coredns/plugin/metadata"
	clog "github.com/coredns/coredns/plugin/pkg/log"
	"github.com/miekg/dns"
	"github.com/redis/go-redis/v9"
)

const (
	redisAddress  = "localhost:6379"
	statsKey      = "dns_cache_stats"
	binsKey       = "dns_cache_bins"
	writeInterval = 5 * time.Second

	binWidth       = time.Minute
	binWidthMillis = int64(binWidth / time.Millisecond)
	binRetention   = 24 * time.Hour
	binKeyTTL      = 26 * time.Hour
	trimInterval   = time.Minute

	maxPendingBins        = int(binRetention/binWidth) + 2
	maxTrimScanIterations = 50
	trimScanCount         = 500
)

var log = clog.NewWithPlugin("cachestats")

// Recorder receives cache hit/miss events.
type Recorder interface {
	RecordHit()
	RecordMiss()
}

// CacheStats counts cache hits and misses that pass through the CoreDNS cache.
type CacheStats struct {
	Next     plugin.Handler
	recorder Recorder
}

// NewCacheStats creates a cachestats plugin using the default Redis recorder.
func NewCacheStats(next plugin.Handler) *CacheStats {
	return &CacheStats{Next: next, recorder: DefaultRecorder}
}

// NewCacheStatsWithRecorder is used by tests to inject a recorder.
func NewCacheStatsWithRecorder(next plugin.Handler, recorder Recorder) *CacheStats {
	return &CacheStats{Next: next, recorder: recorder}
}

func (c *CacheStats) Name() string {
	return "cachestats"
}

// ServeDNS counts a hit when no upstream metadata was set while handling the
// query and a miss when the request reached the forward plugin.
func (c *CacheStats) ServeDNS(ctx context.Context, writer dns.ResponseWriter, req *dns.Msg) (int, error) {
	hadUpstream := metadata.ValueFunc(ctx, "forward/upstream") != nil
	rcode, err := plugin.NextOrFailure(c.Name(), c.Next, ctx, writer, req)
	if hadUpstream {
		return rcode, err
	}
	if metadata.ValueFunc(ctx, "forward/upstream") != nil {
		c.recorder.RecordMiss()
	} else {
		c.recorder.RecordHit()
	}
	return rcode, err
}

// binDelta holds the hits and misses accumulated for one UTC minute bin.
type binDelta struct {
	startMillis int64
	hits        int64
	misses      int64
}

// statsStore abstracts Redis access so bin flushing can be tested without a
// running Redis server.
type statsStore interface {
	recordRestart(ctx context.Context, nowMillis int64) error
	flush(ctx context.Context, hits, misses, nowMillis int64, bins []binDelta) error
	trimBins(ctx context.Context, trimBeforeMillis int64) error
}

type redisStore struct {
	client *redis.Client
}

func newRedisStore(client *redis.Client) *redisStore {
	return &redisStore{client: client}
}

func (s *redisStore) recordRestart(ctx context.Context, nowMillis int64) error {
	pipe := s.client.Pipeline()
	pipe.HIncrBy(ctx, statsKey, "restarts", 1)
	pipe.HSet(ctx, statsKey, "last_restart", nowMillis)
	pipe.HSetNX(ctx, statsKey, "window_start", nowMillis)
	_, err := pipe.Exec(ctx)
	return err
}

func (s *redisStore) flush(ctx context.Context, hits, misses, nowMillis int64, bins []binDelta) error {
	pipe := s.client.Pipeline()
	if hits > 0 {
		pipe.HIncrBy(ctx, statsKey, "hits", hits)
	}
	if misses > 0 {
		pipe.HIncrBy(ctx, statsKey, "misses", misses)
	}
	pipe.HSet(ctx, statsKey, "window_end", nowMillis)
	for _, bin := range bins {
		if bin.hits > 0 {
			pipe.HIncrBy(ctx, binsKey, binFieldName(bin.startMillis, "hits"), bin.hits)
		}
		if bin.misses > 0 {
			pipe.HIncrBy(ctx, binsKey, binFieldName(bin.startMillis, "misses"), bin.misses)
		}
	}
	if len(bins) > 0 {
		pipe.Expire(ctx, binsKey, binKeyTTL)
	}
	_, err := pipe.Exec(ctx)
	return err
}

func (s *redisStore) trimBins(ctx context.Context, trimBeforeMillis int64) error {
	var cursor uint64
	for i := 0; i < maxTrimScanIterations; i++ {
		keys, next, err := s.client.HScan(ctx, binsKey, cursor, "*", trimScanCount).Result()
		if err != nil {
			return err
		}
		expired := expiredBinFields(keys, trimBeforeMillis)
		if len(expired) > 0 {
			if err := s.client.HDel(ctx, binsKey, expired...).Err(); err != nil {
				return err
			}
		}
		cursor = next
		if cursor == 0 {
			break
		}
	}
	return nil
}

// RedisRecorder aggregates hits/misses in memory and periodically writes them
// to the Redis hash dns_cache_stats. In addition, hits/misses are accumulated
// per UTC minute bin and published to the Redis hash dns_cache_bins
// (field "<binStartEpochMillis>:hits|misses") so the ICAP server can compute
// windowed cache counters. Already published bins are kept on cache flush;
// only unpublished deltas are discarded, matching the legacy hash reset.
type RedisRecorder struct {
	store     statsStore
	now       func() time.Time
	hits      atomic.Int64
	misses    atomic.Int64
	mu        sync.Mutex
	pending   map[int64]*binDelta
	lastTrim  time.Time
	startOnce sync.Once
}

// DefaultRecorder is the process-wide recorder used by all server blocks.
var DefaultRecorder = NewRedisRecorder()

// NewRedisRecorder creates a recorder writing to the local Redis instance.
func NewRedisRecorder() *RedisRecorder {
	return newRedisRecorderWithStore(newRedisStore(redis.NewClient(&redis.Options{Addr: redisAddress})), time.Now)
}

func newRedisRecorderWithStore(store statsStore, now func() time.Time) *RedisRecorder {
	if now == nil {
		now = time.Now
	}
	return &RedisRecorder{store: store, now: now}
}

func (r *RedisRecorder) RecordHit() {
	r.record(1, 0)
}

func (r *RedisRecorder) RecordMiss() {
	r.record(0, 1)
}

func (r *RedisRecorder) record(hits, misses int64) {
	start := binStartMillis(r.now())
	r.mu.Lock()
	r.hits.Add(hits)
	r.misses.Add(misses)
	if r.pending == nil {
		r.pending = make(map[int64]*binDelta)
	}
	bin := r.pending[start]
	if bin == nil {
		bin = &binDelta{startMillis: start}
		r.pending[start] = bin
		if len(r.pending) > maxPendingBins {
			r.evictOldestPendingLocked()
		}
	}
	bin.hits += hits
	bin.misses += misses
	r.mu.Unlock()
}

func (r *RedisRecorder) evictOldestPendingLocked() {
	var oldest int64
	first := true
	for start := range r.pending {
		if first || start < oldest {
			oldest = start
			first = false
		}
	}
	if !first {
		delete(r.pending, oldest)
	}
}

// ResetCounters discards unpublished deltas after a confirmed cache flush.
// Bins that were already flushed to Redis are kept as history.
func (r *RedisRecorder) ResetCounters() {
	r.mu.Lock()
	r.hits.Store(0)
	r.misses.Store(0)
	r.pending = make(map[int64]*binDelta)
	r.mu.Unlock()
}

// ResetDefaultRecorderCounters resets the default recorder counters.
func ResetDefaultRecorderCounters() {
	DefaultRecorder.ResetCounters()
}

// Start records a CoreDNS restart marker and starts the periodic flush loop.
func (r *RedisRecorder) Start(ctx context.Context) {
	r.startOnce.Do(func() {
		now := r.now().UnixMilli()
		if err := r.store.recordRestart(ctx, now); err != nil {
			log.Warningf("Could not record cachestats restart: %v", err)
		}
		go r.run(ctx)
	})
}

func (r *RedisRecorder) run(ctx context.Context) {
	ticker := time.NewTicker(writeInterval)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			r.flush(context.Background())
			return
		case <-ticker.C:
			r.flush(ctx)
		}
	}
}

func (r *RedisRecorder) flush(ctx context.Context) {
	now := r.now()
	r.mu.Lock()
	hits := r.hits.Swap(0)
	misses := r.misses.Swap(0)
	bins := r.takePendingLocked()
	trimDue := r.lastTrim.IsZero() || now.Sub(r.lastTrim) >= trimInterval
	if trimDue {
		r.lastTrim = now
	}
	r.mu.Unlock()
	if err := r.store.flush(ctx, hits, misses, now.UnixMilli(), bins); err != nil {
		log.Warningf("Could not write cachestats to Redis: %v", err)
	}
	if trimDue {
		if err := r.store.trimBins(ctx, retentionCutoffMillis(now)); err != nil {
			log.Warningf("Could not trim cachestats time bins: %v", err)
		}
	}
}

func (r *RedisRecorder) takePendingLocked() []binDelta {
	if len(r.pending) == 0 {
		r.pending = make(map[int64]*binDelta)
		return nil
	}
	starts := make([]int64, 0, len(r.pending))
	for start := range r.pending {
		starts = append(starts, start)
	}
	sort.Slice(starts, func(i, j int) bool { return starts[i] < starts[j] })
	bins := make([]binDelta, 0, len(starts))
	for _, start := range starts {
		bin := r.pending[start]
		bins = append(bins, *bin)
	}
	r.pending = make(map[int64]*binDelta)
	return bins
}

func binStartMillis(t time.Time) int64 {
	ms := t.UnixMilli()
	rem := ms % binWidthMillis
	if rem < 0 {
		rem += binWidthMillis
	}
	return ms - rem
}

func retentionCutoffMillis(now time.Time) int64 {
	return now.Add(-binRetention - binWidth).UnixMilli()
}

func binFieldName(startMillis int64, metric string) string {
	return strconv.FormatInt(startMillis, 10) + ":" + metric
}

func parseBinField(field string) (int64, bool) {
	idx := strings.LastIndexByte(field, ':')
	if idx <= 0 || idx == len(field)-1 {
		return 0, false
	}
	suffix := field[idx+1:]
	if suffix != "hits" && suffix != "misses" {
		return 0, false
	}
	start, err := strconv.ParseInt(field[:idx], 10, 64)
	if err != nil || start < 0 {
		return 0, false
	}
	return start, true
}

// expiredBinFields returns the hash fields from a flat HSCAN field/value list
// whose bin start is older than trimBeforeMillis. Malformed fields are ignored
// so they cannot break bin trimming.
func expiredBinFields(scanFields []string, trimBeforeMillis int64) []string {
	var expired []string
	for i := 0; i+1 < len(scanFields); i += 2 {
		field := scanFields[i]
		if start, ok := parseBinField(field); ok && start < trimBeforeMillis {
			expired = append(expired, field)
		}
	}
	return expired
}
