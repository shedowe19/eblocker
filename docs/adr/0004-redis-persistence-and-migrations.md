# ADR-0004: Redis as primary store with sequential schema migrations

* **Status:** Accepted
* **Date:** 2026-12-18
* **Related:** `common/data/DataSource.java`, `common/data/JedisDataSource.java`, `common/data/RedisBackupService.java`, `common/data/migrations/Migrations.java`, `configuration.properties`

## Context

eBlocker's configuration and runtime data (devices, users, profiles, filter
settings, product/license info, OpenVPN state, events, stats, etc.) are
stored in Redis as JSON strings and hashes, accessed through Jedis
(`JedisDataSource`, `JedisDnsDataSource`, `JedisEventDataSource`,
`JedisFilterStatisticsDataSource`, `JedisDomainRecordingDataSource`).
Redis is also used for pub/sub between the Java backend, CoreDNS, and
`eblocker-network-tools` (`arp:in`, `arp:out`, `dhcp:in`, `ip6:in/out`,
`dns_config`, etc.).

Because Redis is schema-less, the project keeps an implicit schema and runs
sequential Java migrations at startup (`Migrations.run()`), currently
`SchemaMigrationVersion1` through `SchemaMigrationVersion48`. Redis
persistence (`dump.rdb`) can be corrupted by unclean shutdowns; the backend
keeps rotated backups (`dump.rdb.N`, max 5, checked every 60 s when the dump
changes) and restores them if Redis is down/corrupt (`RedisBackupService`).

## Decision

1. Keep **Redis** as the single primary datastore for the backend and the
   pub/sub control plane; do not introduce a relational database in this
   phase.
2. Schema changes are made only through **new sequential migrations** in
   `org.eblocker.server.common.data.migrations`:
   * the chain must start from an empty DB and be linear with no unused
     migrations (`Migrations.checkMigrationsPath()`);
   * migrations run on startup before core services; each migration sets
     the new schema version in Redis key `version`;
   * migrations must be forward-only and handle skipped releases.
3. Keep JSON-in-Redis entities and dedicated Jedis data sources; new
   persisted entities need a migration if their stored shape or defaults
   change.
4. Keep the Redis snapshot backup loop (`redis-backup` script,
   `redis.backup.period=60`, `redis.backup.max=5`) and `redis-check-rdb`
   validation; restore from the newest valid backup when corruption is
   detected.
5. Pub/sub channel names remain constants in `Channels` and must be kept in
   sync with CoreDNS and `eblocker-network-tools`.

## Consequences

* Startup requires a working Redis connection and a valid migration path;
  boot fails with a status error otherwise.
* All schema evolution requires a new sequential migration class and a
  registered binding in `MigrationsModule`.
* Redis is a trusted local service (`127.0.0.1:6379` by default); its dump
  and backups contain sensitive device/user data and must be protected by
  file permissions and backup handling.
* Data volume grows with recordings/statistics, so TTL/retention behavior in
  data sources remains important.

## Alternatives considered

* **SQLite/PostgreSQL** — rejected for this phase: migration cost and
  offline appliance constraints; Redis fits existing atomic/pub-sub needs.
* **Embedded MapDB for all state** — rejected: MapDB is only used for
  domain filter stats (`stats.db`); replacing Redis would break CoreDNS and
  network-tools integration.

## Verification / open items

* Current schema version is 48; verify migration tests continue to pass on
  Java 21.
* `eblocker-redis`/Redis version and persistence settings on the appliance
  come from external packaging/config and are to verify there.
