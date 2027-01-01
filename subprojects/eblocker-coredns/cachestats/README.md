# cachestats

## Name

*cachestats* - count CoreDNS cache hits and misses in Redis.

## Description

The plugin runs before the *cache* plugin. A query that is answered from the
cache does not set the `forward/upstream` metadata label and is counted as a
hit; a query that reaches the forwarder is counted as a miss (unsuccessful
lookup). Counters are aggregated in memory and flushed periodically to the
Redis hash `dns_cache_stats`:

| Field | Meaning |
|-------|---------|
| `hits` | Cache hits in the current window |
| `misses` | Cache misses that reached the upstream forwarder |
| `window_start` / `window_end` | Time window in epoch milliseconds |
| `last_flush` | Last confirmed cache flush (written by the config updater) |
| `last_restart` / `restarts` | CoreDNS process starts |
| `flushes` | Confirmed cache flushes |

In addition, unpublished hits/misses are accumulated per UTC minute bin
(`binStartEpochMillis = floor(epochMillis / 60000) * 60000`) and flushed every
5 seconds to the Redis hash `dns_cache_bins`:

| Field | Meaning |
|-------|---------|
| `<binStartEpochMillis>:hits` | Cache hits in that UTC minute |
| `<binStartEpochMillis>:misses` | Cache misses in that UTC minute |

Bins are retained for at least 24 hours (fields older than 24 h + one bin are
trimmed on a once-per-minute schedule; the key carries a 26 h TTL refreshed
when bins are written). The legacy `dns_cache_stats` hash keeps its existing
flush/reset/restart semantics: a confirmed cache flush discards unpublished
counters (at most 5 s of deltas can be lost on a crash or Redis error), while
already published bins stay as historical coverage. Clock changes are handled
by keying bins in UTC epoch minutes; events are merged into the matching bin.

Local zones are answered by the *localzones* plugin before the cache and keep
their own `dns_localzone_stats:*` counters. Upstream resolver statistics are
collected separately by *resolverstats*.

## Syntax

~~~ corefile
cachestats
~~~

## Examples

~~~ corefile
. {
    cachestats
    cache 30
    forward . 1.1.1.1:53
    metadata
}
~~~

The ICAP server exposes the data through `GET /api/adminconsole/dns/cache/info`
(`JedisDnsDataSource.getCacheStats`, `DnsService.getCacheInfo`).
