package cachestats

import (
	"context"
	"encoding/json"
	"os/exec"
	"path/filepath"
	"sync"
	"testing"
	"time"

	"github.com/redis/go-redis/v9"
)

// Start a disposable server without TCP, replication or disk persistence.
// Never use the appliance's configured Redis address in this test.
func isolatedCacheRedis(t *testing.T) *redis.Client {
	t.Helper()
	bin, err := exec.LookPath("redis-server")
	if err != nil {
		t.Skip("redis-server required for resolver archive integration test")
	}
	dir := t.TempDir()
	socket := filepath.Join(dir, "r.sock")
	cmd := exec.Command(bin, "--port", "0", "--unixsocket", socket,
		"--unixsocketperm", "700", "--dir", dir, "--save", "", "--appendonly", "no")
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		_ = cmd.Process.Kill()
		_ = cmd.Wait()
	})
	client := redis.NewClient(&redis.Options{Network: "unix", Addr: socket, MaxRetries: -1})
	t.Cleanup(func() { _ = client.Close() })
	for i := 0; i < 100; i++ {
		if client.Ping(context.Background()).Err() == nil {
			return client
		}
		time.Sleep(20 * time.Millisecond)
	}
	t.Fatal("isolated Redis unavailable")
	return nil
}

func cacheHistory(t *testing.T, client *redis.Client) []map[string]int64 {
	t.Helper()
	raw, err := client.LRange(context.Background(), pendingKey, 0, -1).Result()
	if err != nil {
		t.Fatal(err)
	}
	out := make([]map[string]int64, len(raw))
	for i := range raw {
		if err = json.Unmarshal([]byte(raw[i]), &out[i]); err != nil {
			t.Fatal(err)
		}
	}
	return out
}

func TestCacheWindowIncludesUnpublishedDeltas(t *testing.T) {
	client := isolatedCacheRedis(t)
	r := RedisRecorder{client: client}
	ctx := context.Background()
	if err := client.HSet(ctx, statsKey, "window_start", 123, "hits", 10, "misses", 3, "flushes", 4, "restarts", 2).Err(); err != nil {
		t.Fatal(err)
	}
	r.RecordHit()
	r.flush(ctx)
	r.RecordHit()
	r.RecordMiss()
	if err := r.RecordConfirmedFlush(ctx); err != nil {
		t.Fatal(err)
	}
	history := cacheHistory(t, client)
	if len(history) != 1 || history[0]["hits"] != 12 || history[0]["misses"] != 4 ||
		history[0]["window_start"] != 123 || history[0]["flushes"] != 5 || history[0]["restarts"] != 2 {
		t.Fatalf("wrong archived counters: %v", history)
	}
	active, err := client.HGetAll(ctx, statsKey).Result()
	if err != nil || active["hits"] != "0" || active["misses"] != "0" || active["flushes"] != "5" ||
		active["window_start"] != active["last_flush"] || active["last_flush"] != active["window_end"] {
		t.Fatalf("wrong active counters: %v %v", active, err)
	}
	r.RecordMiss()
	if err := r.RecordConfirmedFlush(ctx); err != nil {
		t.Fatal(err)
	}
	history = cacheHistory(t, client)
	if len(history) != 2 || history[1]["hits"] != 0 || history[1]["misses"] != 1 || history[1]["window_start"] != history[0]["window_end"] {
		t.Fatalf("wrong second window: %v", history)
	}
}

func TestCacheWindowFailureAndRetry(t *testing.T) {
	client := isolatedCacheRedis(t)
	r := RedisRecorder{client: client}
	ctx := context.Background()
	r.RecordHit()
	r.flush(ctx)
	if err := client.Set(ctx, pendingKey, "invalid type", 0).Err(); err != nil {
		t.Fatal(err)
	}
	r.RecordHit()
	if err := r.RecordConfirmedFlush(ctx); err == nil {
		t.Fatal("expected queue failure")
	}
	if got := client.HGet(ctx, statsKey, "hits").Val(); got != "1" {
		t.Fatalf("old hash was reset: %s", got)
	}
	r.RecordMiss()
	if err := r.RecordConfirmedFlush(ctx); err == nil {
		t.Fatal("expected repeated queue failure")
	}
	if err := client.Del(ctx, pendingKey).Err(); err != nil {
		t.Fatal(err)
	}
	r.RecordHit()
	r.flush(ctx)
	history := cacheHistory(t, client)
	if len(history) != 2 || history[0]["hits"] != 2 || history[0]["misses"] != 0 ||
		history[1]["hits"] != 0 || history[1]["misses"] != 1 || client.HGet(ctx, statsKey, "hits").Val() != "1" {
		t.Fatalf("wrong retry: %v", history)
	}
}

func TestCacheWindowReplayIsIdempotent(t *testing.T) {
	client := isolatedCacheRedis(t)
	for i := 0; i < 2; i++ {
		if err := storeWindow.Run(context.Background(), client, []string{statsKey, pendingKey},
			"same-write", 123, 10, 4, true).Err(); err != nil {
			t.Fatal(err)
		}
	}
	if history := cacheHistory(t, client); len(history) != 1 || history[0]["hits"] != 10 {
		t.Fatalf("duplicated write: %v", history)
	}
}

func TestCacheWindowConcurrentWrites(t *testing.T) {
	client := isolatedCacheRedis(t)
	r := RedisRecorder{client: client}
	ctx := context.Background()
	var workers sync.WaitGroup
	for i := 0; i < 4; i++ {
		workers.Add(1)
		go func() {
			defer workers.Done()
			for j := 0; j < 5000; j++ {
				r.RecordHit()
				r.RecordMiss()
			}
			r.flush(ctx)
		}()
	}
	for i := 0; i < 3; i++ {
		if err := r.RecordConfirmedFlush(ctx); err != nil {
			t.Fatal(err)
		}
	}
	workers.Wait()
	if err := r.RecordConfirmedFlush(ctx); err != nil {
		t.Fatal(err)
	}
	var hits, misses int64
	for _, row := range cacheHistory(t, client) {
		hits += row["hits"]
		misses += row["misses"]
	}
	if hits != 20000 || misses != 20000 {
		t.Fatalf("lost or duplicated increments: %d %d", hits, misses)
	}
}
