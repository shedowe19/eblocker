/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.data;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.recorder.RecordedDomainBin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.params.SetParams;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Persists recorded domain requests. Requests are saved in bins which expire after a day.
 */
@Singleton
public class JedisDomainRecordingDataSource implements DomainRecordingDataSource {
    private static final Logger LOG = LoggerFactory.getLogger(JedisDomainRecordingDataSource.class);
    private static final String KEY_PREFIX = "recorded_domains:";

    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;
    private final long binLifetimeInSeconds;

    @Inject
    private org.eblocker.server.common.data.HistoryArchive archive;

    @Inject
    public JedisDomainRecordingDataSource(JedisPool jedisPool,
                                          ObjectMapper objectMapper,
                                          @Named("domainRecorder.binLifetimeInSeconds") long binLifetimeInSeconds) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
        this.binLifetimeInSeconds = binLifetimeInSeconds;
    }

    // Migrate surviving pre-upgrade bins before Redis can age them out.
    @Inject
    void archiveExisting(org.eblocker.server.common.data.HistoryArchive history) {
        try (Jedis jedis = jedisPool.getResource()) {
            for (String key : JedisUtils.scanKeys(jedis, KEY_PREFIX + "*")) {
                if (!key.matches("recorded_domains:device:[a-fA-F0-9]{12}:[0-9]+")) continue;
                String id = key.substring(KEY_PREFIX.length(), key.lastIndexOf(':'));
                jedis.persist(key);
                getBin(jedis, key).ifPresent(bin -> {
                    try {
                        history.firewall(id, bin.getBegin(), bin);
                        jedis.pexpireAt(key, getExpiration(bin).toEpochMilli());
                    } catch (RuntimeException e) {
                        LOG.error("Cannot archive previous firewall interval. Keeping it in Redis.", e);
                    }
                });
            }
        }
    }

    @Override
    public Set<RecordedDomainBin> getBins(String deviceId) {
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, getKeyPattern(deviceId));
            return keys.stream()
                    .map(key -> getBin(jedis, key))
                    .filter(Optional::isPresent)
                    .map(Optional::get)
                    .collect(Collectors.toSet());
        }
    }

    private String getKeyPattern(String deviceId) {
        return KEY_PREFIX + deviceId + ":*";
    }

    private Optional<RecordedDomainBin> getBin(Jedis jedis, String key) {
        try {
            String json = jedis.get(key);
            return Optional.of(objectMapper.readValue(json, RecordedDomainBin.class));
        } catch (Exception e) {
            LOG.error("Could not get RecordedDomainBin for key {}. Already expired?", key, e);
            return Optional.empty();
        }
    }

    @Override
    public void save(String deviceId, RecordedDomainBin bin) {
        String key = KEY_PREFIX + deviceId + ":" + bin.getBegin().toEpochMilli();
        Instant expiresAt = getExpiration(bin);
        try (Jedis jedis = jedisPool.getResource()) {
            String value = objectMapper.writeValueAsString(bin);
            if (archive != null) {
                try {
                    archive.firewall(deviceId, bin.getBegin(), bin);
                } catch (RuntimeException e) {
                    // Durable publication failed: keep the hot copy in Redis for a later retry.
                    LOG.error("Cannot archive firewall interval. Keeping it in Redis.", e);
                    jedis.set(key, value);
                    return;
                }
            }
            // Atomic write+expiry (Redis >= 6.2) so a failed write cannot leave an immortal key.
            jedis.set(key, value, SetParams.setParams().pxAt(expiresAt.toEpochMilli()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not persist recorded domains", e);
        }
    }

    @Override
    public void archiveExpired(String deviceId, RecordedDomainBin bin) {
        if (archive != null) archive.firewall(deviceId, bin.getBegin(), bin);
    }

    public Instant getExpiration(RecordedDomainBin bin) {
        return bin.getEnd().plusSeconds(binLifetimeInSeconds);
    }

    @Override
    public void removeBins(String deviceId) {
        if (deviceId == null || !deviceId.matches("device:[a-fA-F0-9]{12}")) {
            throw new IllegalArgumentException("Invalid device id");
        }
        RuntimeException failure = null;
        if (archive != null) {
            try {
                archive.purgeFirewall(deviceId);
            } catch (java.io.IOException e) {
                failure = new java.io.UncheckedIOException(e);
            } catch (RuntimeException e) {
                failure = e;
            }
        }
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, getKeyPattern(deviceId));
            if (!keys.isEmpty()) {
                Pipeline pipeline = jedis.pipelined();
                for (String key : keys) {
                    pipeline.del(key);
                }
                pipeline.sync();
            }
        } catch (RuntimeException e) {
            if (failure == null) {
                failure = e;
            } else {
                failure.addSuppressed(e);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
