package cachestats

import (
	"context"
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
	client    *redis.Client
	hits      atomic.Int64
	misses    atomic.Int64
	startOnce sync.Once
}

// DefaultRecorder is the process-wide recorder used by all server blocks.
var DefaultRecorder = NewRedisRecorder()

// NewRedisRecorder creates a recorder writing to the local Redis instance.
func NewRedisRecorder() *RedisRecorder {
	return &RedisRecorder{client: redis.NewClient(&redis.Options{Addr: redisAddress})}
}

func (r *RedisRecorder) RecordHit() {
	r.hits.Add(1)
}

func (r *RedisRecorder) RecordMiss() {
	r.misses.Add(1)
}

// ResetCounters discards unpublished deltas after a confirmed cache flush.
func (r *RedisRecorder) ResetCounters() {
	r.hits.Store(0)
	r.misses.Store(0)
}

// ResetDefaultRecorderCounters resets the default recorder counters.
func ResetDefaultRecorderCounters() {
	DefaultRecorder.ResetCounters()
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

func (r *RedisRecorder) flush(ctx context.Context) {
	hits := r.hits.Swap(0)
	misses := r.misses.Swap(0)
	now := time.Now().UnixMilli()
	pipe := r.client.Pipeline()
	if hits > 0 {
		pipe.HIncrBy(ctx, statsKey, "hits", hits)
	}
	if misses > 0 {
		pipe.HIncrBy(ctx, statsKey, "misses", misses)
	}
	pipe.HSet(ctx, statsKey, "window_end", now)
	if _, err := pipe.Exec(ctx); err != nil {
		log.Warningf("Could not write cachestats to Redis: %v", err)
	}
}
