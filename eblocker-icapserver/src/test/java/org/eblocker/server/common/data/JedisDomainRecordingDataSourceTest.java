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

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.EmbeddedRedisTestBase;
import org.eblocker.server.common.recorder.RecordedDomainBin;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.params.SetParams;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class JedisDomainRecordingDataSourceTest extends EmbeddedRedisTestBase {
    private JedisDomainRecordingDataSource dataSource;
    private final static String deviceId = "device:012345abcdef";

    @Override
    protected void doSetup() {
        super.doSetup();
        objectMapper.registerModule(new JavaTimeModule());
        dataSource = new JedisDomainRecordingDataSource(jedisPool, objectMapper, 86400);
    }

    @Test
    public void testBinLifecycle() throws IOException {
        Instant t0 = Instant.now();
        Instant t1 = t0.plusMillis(1000);
        Instant t2 = t1.plusMillis(1000);

        RecordedDomainBin bin1 = new RecordedDomainBin(t0, t1);
        bin1.update("tracker.com", true, false);
        bin1.update("eblocker.org", false, false);

        RecordedDomainBin bin2 = new RecordedDomainBin(t1, t2);
        bin2.update("eblocker.org", false, false);

        dataSource.save(deviceId, bin1);
        dataSource.save(deviceId, bin2);

        Set<RecordedDomainBin> result = dataSource.getBins(deviceId);
        assertEquals(2, result.size());
        assertTrue(result.contains(bin1));
        assertTrue(result.contains(bin2));

        dataSource.removeBins(deviceId);
        assertTrue(dataSource.getBins(deviceId).isEmpty());
    }

    @Test
    public void saveSetsValueAndExpiryAtomically() {
        Instant t0 = Instant.now();
        Instant t1 = t0.plusMillis(1000);
        RecordedDomainBin bin = new RecordedDomainBin(t0, t1);
        bin.update("tracker.com", true, false);

        dataSource.save(deviceId, bin);

        String key = "recorded_domains:" + deviceId + ":" + t0.toEpochMilli();
        try (Jedis jedis = jedisPool.getResource()) {
            long ttl = jedis.pttl(key);
            long expectedTtl = dataSource.getExpiration(bin).toEpochMilli() - System.currentTimeMillis();
            assertTrue(ttl > 0, "TTL must be set by the atomic SET PXAT");
            assertTrue(Math.abs(ttl - expectedTtl) < 5000, "TTL should match the bin expiration");
        }
    }

    @Test
    public void saveFailurePropagatesWithoutSeparateExpireCall() {
        Jedis jedis = Mockito.mock(Jedis.class);
        JedisPool pool = Mockito.mock(JedisPool.class);
        Mockito.when(pool.getResource()).thenReturn(jedis);
        Mockito.doThrow(new JedisConnectionException("write failed"))
                .when(jedis).set(ArgumentMatchers.anyString(), ArgumentMatchers.anyString(),
                        ArgumentMatchers.any(SetParams.class));
        JedisDomainRecordingDataSource failing = new JedisDomainRecordingDataSource(pool, objectMapper, 86400);
        RecordedDomainBin bin = new RecordedDomainBin(Instant.now(), Instant.now().plusSeconds(60));
        bin.update("tracker.com", true, false);

        assertThrows(JedisConnectionException.class, () -> failing.save(deviceId, bin));
        // The write and expiry are one command: no non-atomic follow-up PEXPIREAT.
        Mockito.verify(jedis, Mockito.never())
                .pexpireAt(ArgumentMatchers.anyString(), ArgumentMatchers.anyLong());
        Mockito.verify(jedis).close();
    }
}