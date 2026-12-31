package cachestats

import (
	"context"
	"crypto/rand"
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
	writeInterval = 5 * time.Second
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

// RedisRecorder aggregates hits/misses in memory and periodically writes them
// to the Redis hash dns_cache_stats.
type RedisRecorder struct {
	client       *redis.Client
	counters     sync.Mutex
	hits, misses int64
	writer       sync.Mutex
	queue        []windowBatch
	startOnce    sync.Once
}

// DefaultRecorder is the process-wide recorder used by all server blocks.
var DefaultRecorder = NewRedisRecorder()

// NewRedisRecorder creates a recorder writing to the local Redis instance.
func NewRedisRecorder() *RedisRecorder {
	return &RedisRecorder{client: redis.NewClient(&redis.Options{Addr: redisAddress})}
}

func (r *RedisRecorder) RecordHit() {
	r.counters.Lock()
	r.hits++
	r.counters.Unlock()
}

func (r *RedisRecorder) RecordMiss() {
	r.counters.Lock()
	r.misses++
	r.counters.Unlock()
}

// Start records a CoreDNS restart marker and starts the periodic flush loop.
func (r *RedisRecorder) Start(ctx context.Context) {
	r.startOnce.Do(func() {
		now := time.Now().UnixMilli()
		pipe := r.client.Pipeline()
		pipe.HIncrBy(ctx, statsKey, "restarts", 1)
		pipe.HSet(ctx, statsKey, "last_restart", now)
		pipe.HSetNX(ctx, statsKey, "window_start", now)
		if _, err := pipe.Exec(ctx); err != nil {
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

// A failed or ambiguously acknowledged write retains its ID until Redis
// confirms it. The recorder serializes writes, but never holds the counter
// lock while waiting for Redis.
type windowBatch struct {
	id                string
	end, hits, misses int64
	closed            bool
}

const pendingKey = "dns_cache_stats_pending"

// This is a separate FIFO from DNS resolver samples: one JSON object per
// completed cache window, with timestamps in Unix milliseconds. Validate
// before writing and only reset the active hash after a successful RPUSH.
var storeWindow = redis.NewScript(`
local key = KEYS[1]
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
if ARGV[5] == "1" then
  local flushes = exact(count("flushes", "0") + 1)
  local restarts = exact(count("restarts", "0"))
  local record = '{"version":1,"window_start":' .. start .. ',"window_end":' .. ARGV[2]
      .. ',"hits":' .. hits .. ',"misses":' .. misses .. ',"flushes":' .. flushes
      .. ',"restarts":' .. restarts .. '}'
  redis.call("RPUSH", KEYS[2], record)
  redis.call("HSET", key, "last_batch", ARGV[1], "last_flush", ARGV[2],
      "window_start", ARGV[2], "window_end", ARGV[2], "hits", 0, "misses", 0, "flushes", flushes)
else
  redis.call("HSET", key, "last_batch", ARGV[1], "window_start", start, "window_end", ARGV[2],
      "hits", hits, "misses", misses)
end
return 1
`)

func (r *RedisRecorder) persist(ctx context.Context, closeWindow bool) error {
	r.writer.Lock()
	defer r.writer.Unlock()

	// Preserve every explicit boundary, even during an outage. A failed
	// periodic write is retried first so ticks do not grow the queue.
	if !closeWindow && len(r.queue) > 0 {
		if err := r.send(ctx); err != nil {
			return err
		}
	}
	r.counters.Lock()
	r.queue = append(r.queue, windowBatch{
		id: rand.Text(), end: time.Now().UnixMilli(), hits: r.hits, misses: r.misses, closed: closeWindow,
	})
	r.hits, r.misses = 0, 0
	r.counters.Unlock()
	return r.send(ctx)
}

func (r *RedisRecorder) send(ctx context.Context) error {
	for len(r.queue) != 0 {
		b := r.queue[0]
		err := storeWindow.Run(ctx, r.client, []string{statsKey, pendingKey},
			b.id, b.end, b.hits, b.misses, b.closed).Err()
		if err != nil {
			return err
		}
		r.queue = r.queue[1:]
	}
	return nil
}

// RecordConfirmedFlush is called only after the actual cache reload.
func (r *RedisRecorder) RecordConfirmedFlush(ctx context.Context) error {
	return r.persist(ctx, true)
}

func (r *RedisRecorder) flush(ctx context.Context) {
	if err := r.persist(ctx, false); err != nil {
		log.Warningf("Could not write cache statistics; retaining pending data for retry: %v", err)
	}
}
