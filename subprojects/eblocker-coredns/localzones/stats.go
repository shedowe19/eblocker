package localzones

import (
	"context"
	"sync"
	"time"

	clog "github.com/coredns/coredns/plugin/pkg/log"
	"github.com/redis/go-redis/v9"
)

const (
	statsKeyPrefix = "dns_localzone_stats:"
	statsBuffer    = 1000
	statsInterval  = 10 * time.Second
	redisAddress   = "localhost:6379"
)

var log = clog.NewWithPlugin("localzones")

// StatsRecorder records per-rule counters. It deliberately does not receive
// query names or client addresses so private device names are never persisted.
type StatsRecorder interface {
	Start()
	Stop()
	RecordHit(zone string, latency time.Duration)
	RecordError(zone string, reason string, latency time.Duration)
}

// NoopStatsRecorder discards all counters. Useful for tests.
type NoopStatsRecorder struct{}

func (NoopStatsRecorder) Start()                                    {}
func (NoopStatsRecorder) Stop()                                     {}
func (NoopStatsRecorder) RecordHit(string, time.Duration)           {}
func (NoopStatsRecorder) RecordError(string, string, time.Duration) {}

type statsEvent struct {
	zone      string
	hit       bool
	latencyMs int64
	reason    string
}

type zoneCounters struct {
	hits          int64
	errors        int64
	latencyMsSum  int64
	latencyCount  int64
	lastError     string
	lastErrorUnix int64
}

type redisStatsRecorder struct {
	client  *redis.Client
	events  chan statsEvent
	started sync.Once
	stopped sync.Once
}

// NewRedisStatsRecorder creates a recorder writing per-zone counters to Redis
// hashes under dns_localzone_stats:<zone>. Start must be called before Stop.
func NewRedisStatsRecorder() *redisStatsRecorder {
	return &redisStatsRecorder{
		client: redis.NewClient(&redis.Options{Addr: redisAddress}),
		events: make(chan statsEvent, statsBuffer),
	}
}

func (r *redisStatsRecorder) Start() {
	r.started.Do(func() {
		go r.run(context.Background())
	})
}

func (r *redisStatsRecorder) Stop() {
	r.stopped.Do(func() {
		close(r.events)
	})
}

func (r *redisStatsRecorder) RecordHit(zone string, latency time.Duration) {
	select {
	case r.events <- statsEvent{zone: zone, hit: true, latencyMs: latency.Milliseconds()}:
	default:
		log.Warningf("localzones stats channel full; dropping event")
	}
}

func (r *redisStatsRecorder) RecordError(zone string, reason string, latency time.Duration) {
	select {
	case r.events <- statsEvent{zone: zone, hit: false, latencyMs: latency.Milliseconds(), reason: reason}:
	default:
		log.Warningf("localzones stats channel full; dropping event")
	}
}

func (r *redisStatsRecorder) run(ctx context.Context) {
	counters := make(map[string]*zoneCounters)
	ticker := time.NewTicker(statsInterval)
	defer ticker.Stop()
	flush := func() {
		if len(counters) == 0 {
			return
		}
		pipe := r.client.Pipeline()
		for zone, c := range counters {
			key := statsKeyPrefix + zone
			if c.hits > 0 {
				pipe.HIncrBy(ctx, key, "hits", c.hits)
			}
			if c.errors > 0 {
				pipe.HIncrBy(ctx, key, "errors", c.errors)
			}
			if c.latencyMsSum != 0 {
				pipe.HIncrBy(ctx, key, "latency_ms_sum", c.latencyMsSum)
			}
			if c.latencyCount > 0 {
				pipe.HIncrBy(ctx, key, "latency_count", c.latencyCount)
			}
			if c.lastError != "" {
				pipe.HSet(ctx, key, "last_error", c.lastError)
				pipe.HSet(ctx, key, "last_error_unix", c.lastErrorUnix)
			}
		}
		if _, err := pipe.Exec(ctx); err != nil {
			log.Warningf("Dropping local zone stats: could not write them to Redis: %v", err)
		}
		clear(counters)
	}
	for {
		select {
		case ev, ok := <-r.events:
			if !ok {
				flush()
				_ = r.client.Close()
				return
			}
			c := counters[ev.zone]
			if c == nil {
				c = &zoneCounters{}
				counters[ev.zone] = c
			}
			c.latencyMsSum += ev.latencyMs
			c.latencyCount++
			if ev.hit {
				c.hits++
			} else {
				c.errors++
				if ev.reason != "" {
					c.lastError = ev.reason
					c.lastErrorUnix = time.Now().Unix()
				}
			}
		case <-ticker.C:
			flush()
		}
	}
}
