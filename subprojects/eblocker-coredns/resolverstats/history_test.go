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
	"fmt"
	"os/exec"
	"path/filepath"
	"slices"
	"testing"
	"time"

	"github.com/redis/go-redis/v9"
)

// Start a disposable server without TCP, replication or disk persistence.
// Never use the appliance's configured Redis address in this test.
func isolatedRedis(t *testing.T) *redis.Client {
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

func TestResolverHistoryOverflow(t *testing.T) {
	client := isolatedRedis(t)
	db := RedisDatabase{client: client}
	ctx := context.Background()
	const active = "dns_stats:2001:db8::1"
	const pending = "dns_stats_pending:2001:db8::1"
	all := make([]string, maxEvents+1027)
	for i := range all {
		all[i] = fmt.Sprintf("1700000000.123456,2001:db8::1,valid,%d", i)
	}
	all[512] = all[511] // two identical observations across the chunk boundary
	db.append(ctx, active, all[:maxEvents])
	if count, err := client.Exists(ctx, pending).Result(); err != nil || count != 0 {
		t.Fatalf("unexpected pending queue at limit: %d %v", count, err)
	}
	db.append(ctx, active, all[maxEvents:maxEvents+1])
	db.append(ctx, active, all[maxEvents+1:])
	prefix, err := client.LRange(ctx, pending, 0, -1).Result()
	if err != nil || !slices.Equal(prefix, all[:1027]) {
		t.Fatalf("pending history differs: %d %v", len(prefix), err)
	}
	tail, err := client.LRange(ctx, active, 0, -1).Result()
	if err != nil || !slices.Equal(tail, all[1027:]) {
		t.Fatalf("active history differs: %d %v", len(tail), err)
	}
}

func TestResolverHistoryFailedTransferKeepsActiveData(t *testing.T) {
	client := isolatedRedis(t)
	db := RedisDatabase{client: client}
	ctx := context.Background()
	const active = "dns_stats:local"
	const pending = "dns_stats_pending:local"
	if err := client.Set(ctx, pending, "wrong-type", 0).Err(); err != nil {
		t.Fatal(err)
	}
	events := make([]string, maxEvents+1)
	events[0] = "first"
	events[maxEvents] = "last"
	db.append(ctx, active, events)
	full, err := client.LRange(ctx, active, 0, -1).Result()
	if err != nil || !slices.Equal(full, events) {
		t.Fatalf("active list was changed after failed handoff: %d %v", len(full), err)
	}
	if err := client.Del(ctx, pending).Err(); err != nil {
		t.Fatal(err)
	}
	db.append(ctx, active, []string{"new"})
	prefix, err := client.LRange(ctx, pending, 0, -1).Result()
	if err != nil || !slices.Equal(prefix, events[:2]) {
		t.Fatalf("retry failed: %v %v", prefix, err)
	}
}
