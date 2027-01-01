/*
 * Copyright 2024 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package resolverstats

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"os"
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
	bufferSize    = 1000
	maxEvents     = 25000
	writeInterval = 10
	redisAddress  = "localhost:6379"
)

var log = clog.NewWithPlugin("resolverstats")

// ResolverStats represents the plugin's configuration
type ResolverStats struct {
	Next        plugin.Handler
	eventLogger EventLogger
	serverLabel string
}

// Newresolverstats creates a resolverstats logging to the Redis database.
func NewResolverStats(next plugin.Handler, resolverName string, serverLabel ...string) *ResolverStats {
	stats := ResolverStats{
		Next: next,
		eventLogger: &BackgroundLogger{
			eventChannel: make(chan string, bufferSize),
			dbKey:        "dns_stats:" + resolverName,
			db: &RedisDatabase{
				client: redis.NewClient(&redis.Options{
					Addr: redisAddress,
				}),
			},
		},
	}
	if len(serverLabel) > 0 {
		stats.serverLabel = serverLabel[0]
	}
	go stats.eventLogger.start(context.Background())
	return &stats
}

// EventLogger logs resolver events.
type EventLogger interface {
	start(ctx context.Context)
	stop()
	append(event string)
}

// BackgroundCounter has a channel to send events to.
// It uses a Database to store events.
// Closing the stopChannel stops the background process.
type BackgroundLogger struct {
	eventChannel chan string
	dbKey        string
	db           Database
	mu           sync.Mutex
	done         chan struct{}
}

// Database receives events in a slice. The events are to be stored in a Redis list under the given key.
type Database interface {
	append(ctx context.Context, key string, events []string)
}

// RedisDatabase connects to Redis.
type RedisDatabase struct {
	client *redis.Client
}

// Name implements plugin.Handler.
func (stats *ResolverStats) Name() string {
	return "resolverstats"
}

// ServeDNS implements plugin.Handler.
func (stats *ResolverStats) ServeDNS(ctx context.Context, writer dns.ResponseWriter, req *dns.Msg) (int, error) {
	t0 := time.Now()
	rcode, err := plugin.NextOrFailure(stats.Name(), stats.Next, ctx, writer, req)
	duration := time.Since(t0).Seconds()
	state := "valid"
	if err != nil {
		if errors.Is(err, os.ErrDeadlineExceeded) {
			state = "timeout"
		} else {
			state = "error"
		}
	}
	upstream := metadata.ValueFunc(ctx, "forward/upstream")
	if upstream != nil {
		resolver := stats.serverLabel
		if resolver == "" {
			resolver = resolverFromUpstream(upstream())
		} // legacy key format
		event := fmt.Sprintf("%f,%s,%s,%f", float64(time.Now().UnixMicro())/1e6, resolver, state, duration)
		stats.eventLogger.append(event)
	}
	return rcode, err
}

// append sends a single event to the event channel.
func (bglog *BackgroundLogger) append(event string) {
	// We do not want DNS responses to be blocked by the background logger,
	// so we just drop the count if the channel does not accept data.
	select {
	case bglog.eventChannel <- event:
	default:
		log.Warningf("Increment channel full. Dropping event.")
	}
}

// stop stops the BackgroundLogger and waits until buffered events have been flushed.
func (bglog *BackgroundLogger) stop() {
	close(bglog.eventChannel)
	bglog.mu.Lock()
	done := bglog.done
	bglog.mu.Unlock()
	if done != nil {
		<-done
	}
}

// start runs the BackgroundLogger. Events are collected in a slice and
// written periodically to the database.
func (bglog *BackgroundLogger) start(ctx context.Context) {
	done := make(chan struct{})
	bglog.mu.Lock()
	bglog.done = done
	bglog.mu.Unlock()
	defer close(done)
	log.Debugf("Starting event logger")
	newSlice := func() []string { return make([]string, 0, bufferSize) }
	events := newSlice()
	tick := time.NewTicker(writeInterval * time.Second)
	defer tick.Stop()
	for {
		select {
		case event, more := <-bglog.eventChannel:
			if more {
				events = append(events, event)
			} else { // channel was closed
				if len(events) > 0 {
					bglog.db.append(ctx, bglog.dbKey, events)
				}
				log.Debugf("Stopping event logger")
				return
			}
		case <-tick.C:
			if len(events) > 0 {
				bglog.db.append(ctx, bglog.dbKey, events)
				events = newSlice()
			}
		}
	}
}

// Transfer each excess prefix atomically. Redis scripts do not roll back:
// copy to the pending FIFO first, so a failed RPUSH leaves the source intact.
// Recompute the prefix in Redis because the Java archive worker may be draining
// older entries concurrently. No timestamp parsing, sorting or deduplication.
var moveOverflow = redis.NewScript(`
local count = math.min(redis.call('LLEN', KEYS[1]) - tonumber(ARGV[1]), 512)
if count <= 0 then return 0 end
local entries = redis.call('LRANGE', KEYS[1], 0, count - 1)
redis.call('RPUSH', KEYS[2], unpack(entries))
redis.call('LTRIM', KEYS[1], count, -1)
return count
`)

// append implements Database.
func (rdb *RedisDatabase) append(ctx context.Context, key string, events []string) {
	if len(events) == 0 {
		return
	}
	length, err := rdb.client.RPush(ctx, key, events).Result()
	if err != nil {
		log.Warningf("Could not append %d resolver events for key '%s' in Redis: %v", len(events), key, err)
		return
	}
	pending := "dns_stats_pending:" + strings.TrimPrefix(key, "dns_stats:")
	for length > maxEvents {
		n, err := moveOverflow.Run(ctx, rdb.client, []string{key, pending}, maxEvents).Int64()
		if err != nil {
			log.Warningf("Cannot queue resolver history for key '%s'; retaining active events: %v", key, err)
			return
		}
		if n == 0 {
			return
		}
		length -= n
	}
}

// resolverFromUpstream extracts the resolver address without truncating IPv6
// literals at a colon.
func resolverFromUpstream(upstream string) string {
	if ip, err := netip.ParseAddr(upstream); err == nil {
		return ip.String()
	}
	if host, _, err := net.SplitHostPort(upstream); err == nil {
		return host
	}
	if idx := strings.LastIndexByte(upstream, ':'); idx > 0 {
		if port, err := strconv.Atoi(upstream[idx+1:]); err == nil && port >= 0 && port <= 65535 {
			if ip, err := netip.ParseAddr(upstream[:idx]); err == nil {
				return ip.String()
			}
		}
	}
	return strings.TrimSuffix(strings.TrimPrefix(upstream, "["), "]")
}
