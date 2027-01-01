package cachestats

import (
	"context"
	"crypto/rand"
	"sort"
	"strconv"
	"strings"
	"sync"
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

// batchStore is an optional extension implemented by the Redis store so that
// cache deltas, per-minute bins and the archival window record are written in
// one idempotent script.
type batchStore interface {
	flushWindow(ctx context.Context, batch windowBatch) error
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

func (s *redisStore) flushWindow(ctx context.Context, batch windowBatch) error {
	args := []interface{}{batch.id, batch.end, batch.hits, batch.misses, batch.closed}
	keys := []string{statsKey, pendingKey}
	var fields []interface{}
	for _, bin := range batch.bins {
		if bin.hits > 0 {
			fields = append(fields, binFieldName(bin.startMillis, "hits"), bin.hits)
		}
		if bin.misses > 0 {
			fields = append(fields, binFieldName(bin.startMillis, "misses"), bin.misses)
		}
	}
	if len(fields) > 0 {
		keys = append(keys, binsKey)
		args = append(args, int64(binKeyTTL/time.Second))
		args = append(args, fields...)
	}
	return storeWindow.Run(ctx, s.client, keys, args...).Err()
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
// windowed cache counters. A confirmed cache flush archives published and
// unpublished counters together in the dns_cache_stats_pending FIFO. Failed
// writes retain their batch until Redis confirms it; already acknowledged
// batches are guarded by last_batch so a retry cannot duplicate them.
type RedisRecorder struct {
	client *redis.Client
	store  statsStore
	now    func() time.Time

	mu       sync.Mutex
	hits     int64
	misses   int64
	pending  map[int64]*binDelta
	lastTrim time.Time

	writer    sync.Mutex
	queue     []windowBatch
	startOnce sync.Once
}

// DefaultRecorder is the process-wide recorder used by all server blocks.
var DefaultRecorder = NewRedisRecorder()

// NewRedisRecorder creates a recorder writing to the local Redis instance.
func NewRedisRecorder() *RedisRecorder {
	client := redis.NewClient(&redis.Options{Addr: redisAddress})
	r := newRedisRecorderWithStore(newRedisStore(client), time.Now)
	r.client = client
	return r
}

func newRedisRecorderWithStore(store statsStore, now func() time.Time) *RedisRecorder {
	if now == nil {
		now = time.Now
	}
	return &RedisRecorder{store: store, now: now}
}

func (r *RedisRecorder) storeOrDefault() statsStore {
	if r.store != nil {
		return r.store
	}
	if r.client != nil {
		return newRedisStore(r.client)
	}
	return nil
}

func (r *RedisRecorder) clockNow() time.Time {
	if r.now != nil {
		return r.now()
	}
	return time.Now()
}

func (r *RedisRecorder) RecordHit() {
	r.record(1, 0)
}

func (r *RedisRecorder) RecordMiss() {
	r.record(0, 1)
}

func (r *RedisRecorder) record(hits, misses int64) {
	start := binStartMillis(r.clockNow())
	r.mu.Lock()
	r.hits += hits
	r.misses += misses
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
	r.hits = 0
	r.misses = 0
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
		now := r.clockNow().UnixMilli()
		if st := r.storeOrDefault(); st != nil {
			if err := st.recordRestart(ctx, now); err != nil {
				log.Warningf("Could not record cachestats restart: %v", err)
			}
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

// A failed or ambiguously acknowledged write retains its ID until Redis
// confirms it. The recorder serializes writes, but never holds the counter
// lock while waiting for Redis.
type windowBatch struct {
	id                string
	end, hits, misses int64
	bins              []binDelta
	closed            bool
}

const pendingKey = "dns_cache_stats_pending"

// This is a separate FIFO from DNS resolver samples: one JSON object per
// completed cache window, with timestamps in Unix milliseconds. Validate
// before writing and only reset the active hash after a successful RPUSH.
// Optional KEYS[3] is dns_cache_bins; ARGV[6] is its TTL and ARGV[7..] are
// field/delta pairs written in the same idempotent step.
var storeWindow = redis.NewScript(`
local key = KEYS[1]
local pending = KEYS[2]
local keyType = redis.call("TYPE", key).ok
if keyType ~= "hash" and keyType ~= "none" then error("invalid cache statistic hash") end
local pendingType = redis.call("TYPE", pending).ok
if pendingType ~= "list" and pendingType ~= "none" then error("invalid cache history queue") end
if redis.call("HGET", key, "last_batch") == ARGV[1] then return 0 end
local function count(name, fallback)
  local v = redis.call("HGET", key, name) or fallback
  if not string.match(v, "^%d+$") then error("invalid cache statistic " .. name) end
  return tonumber(v)
end
local function exact(n)
  if n > 9007199254740991 then error("cache statistic exceeds safe range") end
  return string.format("%.0f", n)
end
local hits = exact(count("hits", "0") + tonumber(ARGV[3]))
local misses = exact(count("misses", "0") + tonumber(ARGV[4]))
local start = exact(count("window_start", ARGV[2]))
local hasBins = false
if #KEYS >= 3 then
  local binsType = redis.call("TYPE", KEYS[3]).ok
  if binsType ~= "hash" and binsType ~= "none" then error("invalid cache bin hash") end
  hasBins = #ARGV >= 8
end
local function publishBins()
  if not hasBins then return end
  for i = 7, #ARGV, 2 do
    redis.call("HINCRBY", KEYS[3], ARGV[i], ARGV[i+1])
  end
  redis.call("EXPIRE", KEYS[3], ARGV[6])
end
if ARGV[5] == "1" then
  local flushes = exact(count("flushes", "0") + 1)
  local restarts = exact(count("restarts", "0"))
  local record = '{"version":1,"window_start":' .. start .. ',"window_end":' .. ARGV[2]
      .. ',"hits":' .. hits .. ',"misses":' .. misses .. ',"flushes":' .. flushes
      .. ',"restarts":' .. restarts .. '}'
  redis.call("RPUSH", pending, record)
  publishBins()
  redis.call("HSET", key, "last_batch", ARGV[1], "last_flush", ARGV[2],
      "window_start", ARGV[2], "window_end", ARGV[2], "hits", 0, "misses", 0, "flushes", flushes)
else
  publishBins()
  redis.call("HSET", key, "last_batch", ARGV[1], "window_start", start, "window_end", ARGV[2],
      "hits", hits, "misses", misses)
end
return 1
`)

func (r *RedisRecorder) persist(ctx context.Context, closeWindow bool, now time.Time) error {
	r.writer.Lock()
	defer r.writer.Unlock()

	st := r.storeOrDefault()
	if st == nil {
		return nil
	}
	// Preserve every explicit boundary, even during an outage. A failed
	// periodic write is retried first so ticks do not grow the queue.
	if !closeWindow && len(r.queue) > 0 {
		if err := r.send(ctx, st); err != nil {
			return err
		}
	}
	r.mu.Lock()
	batch := windowBatch{
		id:     rand.Text(),
		end:    now.UnixMilli(),
		hits:   r.hits,
		misses: r.misses,
		bins:   r.takePendingLocked(),
		closed: closeWindow,
	}
	r.hits, r.misses = 0, 0
	r.queue = append(r.queue, batch)
	r.mu.Unlock()
	return r.send(ctx, st)
}

func (r *RedisRecorder) send(ctx context.Context, st statsStore) error {
	for len(r.queue) != 0 {
		batch := r.queue[0]
		var err error
		if batchSt, ok := st.(batchStore); ok {
			err = batchSt.flushWindow(ctx, batch)
		} else {
			err = st.flush(ctx, batch.hits, batch.misses, batch.end, batch.bins)
		}
		if err != nil {
			return err
		}
		r.queue = r.queue[1:]
	}
	return nil
}

// RecordConfirmedFlush is called only after the actual cache reload.
func (r *RedisRecorder) RecordConfirmedFlush(ctx context.Context) error {
	return r.persist(ctx, true, r.clockNow())
}

func (r *RedisRecorder) flush(ctx context.Context) {
	now := r.clockNow()
	r.mu.Lock()
	trimDue := r.lastTrim.IsZero() || now.Sub(r.lastTrim) >= trimInterval
	if trimDue {
		r.lastTrim = now
	}
	r.mu.Unlock()
	if err := r.persist(ctx, false, now); err != nil {
		log.Warningf("Could not write cache statistics; retaining pending data for retry: %v", err)
	}
	if trimDue {
		if st := r.storeOrDefault(); st != nil {
			if err := st.trimBins(ctx, retentionCutoffMillis(now)); err != nil {
				log.Warningf("Could not trim cachestats time bins: %v", err)
			}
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
