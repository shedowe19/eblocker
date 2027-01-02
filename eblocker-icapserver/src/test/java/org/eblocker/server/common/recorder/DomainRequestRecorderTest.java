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
package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.EmbeddedRedisTestBase;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.eblocker.server.common.data.JedisDomainRecordingDataSource;
import org.eblocker.server.common.data.JedisUtils;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class DomainRequestRecorderTest extends EmbeddedRedisTestBase {
    private TestClock clock;
    private DomainRecordingDataSource dataSource;
    private DomainRequestRecorder recorder;
    private String deviceId1 = "device:abcdef012345";
    private String deviceId2 = "device:0123456789ab";
    private final int binLifetime = 30;
    private final int binLength = 10;

    @Override
    protected void doSetup() {
        super.doSetup();
        objectMapper.registerModule(new JavaTimeModule());
        dataSource = new JedisDomainRecordingDataSource(jedisPool, objectMapper, binLifetime);
    }

    @BeforeEach
    public void setUp() {
        clock = new TestClock(LocalDateTime.now());
        recorder = new DomainRequestRecorder(binLength, dataSource, clock);
    }

    @Test
    public void recordDomains() {
        for (int i = 0; i < 10; i++) {
            recorder.recordRequest(deviceId1, "tracker.com", true, false);
        }
        recorder.recordRequest(deviceId2, "eblocker.org", false, false);

        RecordedDomainCounter c1 = recorder.getRecordedDomainRequests(deviceId1).get("tracker.com");
        Assertions.assertTrue(c1.isBlocked());
        Assertions.assertEquals(10, c1.getCount());

        RecordedDomainCounter c2 = recorder.getRecordedDomainRequests(deviceId2).get("eblocker.org");
        Assertions.assertFalse(c2.isBlocked());
        Assertions.assertEquals(1, c2.getCount());
    }

    @Test
    public void emptyResult() {
        Map<String, RecordedDomainCounter> requests = recorder.getRecordedDomainRequests(deviceId1);
        Assertions.assertTrue(requests.isEmpty());
    }

    @Test
    public void mergeBins() {
        recorder.recordRequest(deviceId1, "tracker.com", false, false);
        clock.setInstant(clock.instant().plusSeconds(binLength + 1)); // force new bin
        recorder.recordRequest(deviceId1, "tracker.com", true, false);

        RecordedDomainCounter c1 = recorder.getRecordedDomainRequests(deviceId1).get("tracker.com");
        Assertions.assertTrue(c1.isBlocked());
        Assertions.assertEquals(2, c1.getCount());
    }

    @Test
    public void patternOnlyBinDoesNotResetBlockedStateAcrossIntervalBoundary() {
        // Identical order: blocked DNS request followed by an allowed pattern request.
        // Within one interval the domain stays blocked.
        recorder.recordRequest(deviceId1, "blocked-then-pattern.test", true, false);
        recorder.recordRequest(deviceId1, "blocked-then-pattern.test", false, true);

        RecordedDomainCounter sameInterval = recorder.getRecordedDomainRequests(deviceId1).get("blocked-then-pattern.test");
        Assertions.assertTrue(sameInterval.isBlocked());
        Assertions.assertEquals(1, sameInterval.getCount());

        // Same order across the interval boundary: the pattern-only counter in the second
        // interval has count == 0 and must not overwrite the blocked DNS state.
        recorder.resetRecording(deviceId1);
        recorder.recordRequest(deviceId1, "across-boundary.test", true, false);
        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        recorder.recordRequest(deviceId1, "across-boundary.test", false, true);

        RecordedDomainCounter acrossBoundary = recorder.getRecordedDomainRequests(deviceId1).get("across-boundary.test");
        Assertions.assertTrue(acrossBoundary.isBlocked());
        Assertions.assertEquals(1, acrossBoundary.getCount());
    }

    @Test
    public void dontCountSavedCurrentBinTwice() throws IOException {
        recorder.recordRequest(deviceId1, "tracker.com", true, false);
        recorder.saveCurrent();

        RecordedDomainCounter c1 = recorder.getRecordedDomainRequests(deviceId1).get("tracker.com");
        Assertions.assertTrue(c1.isBlocked());
        Assertions.assertEquals(1, c1.getCount());
    }

    @Test
    public void recordingRangeCoversAllBins() {
        java.time.Instant start = clock.instant();
        recorder.recordRequest(deviceId1, "tracker.com", true, false);
        Assertions.assertEquals(start, recorder.getRecordingStart(deviceId1));
        Assertions.assertEquals(start.plusSeconds(binLength), recorder.getRecordingEnd(deviceId1));

        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        recorder.recordRequest(deviceId1, "tracker.com", false, false);
        Assertions.assertEquals(start, recorder.getRecordingStart(deviceId1));
        Assertions.assertEquals(clock.instant().plusSeconds(binLength), recorder.getRecordingEnd(deviceId1));
        Assertions.assertNull(recorder.getRecordingStart(deviceId2));
    }

    @Test
    public void recordedDomainBinsExposeTimestampedBinsWithoutDuplicates() {
        recorder.recordRequest(deviceId1, "tracker.com", true, false);
        java.time.Instant firstBegin = clock.instant();
        List<RecordedDomainBin> first = recorder.getRecordedDomainBins(deviceId1);
        Assertions.assertEquals(1, first.size());
        Assertions.assertEquals(firstBegin, first.get(0).getBegin());
        Assertions.assertEquals(firstBegin.plusSeconds(binLength), first.get(0).getEnd());
        Assertions.assertEquals(1, first.get(0).getRequests().get("tracker.com").getCount());

        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        recorder.recordRequest(deviceId1, "tracker.com", false, false);
        recorder.recordRequest(deviceId1, "other.example", false, false);
        List<RecordedDomainBin> bins = recorder.getRecordedDomainBins(deviceId1);
        Assertions.assertEquals(2, bins.size());
        Assertions.assertTrue(bins.get(0).getBegin().isBefore(bins.get(1).getBegin()));
        Assertions.assertEquals(1, bins.get(0).getRequests().get("tracker.com").getCount());
        Assertions.assertEquals(1, bins.get(1).getRequests().get("tracker.com").getCount());
        Assertions.assertTrue(bins.get(1).getRequests().containsKey("other.example"));

        // Saved current bin must not be returned twice.
        recorder.saveCurrent();
        List<RecordedDomainBin> afterSave = recorder.getRecordedDomainBins(deviceId1);
        Assertions.assertEquals(2, afterSave.size());
        Assertions.assertEquals(firstBegin, afterSave.get(0).getBegin());

        Assertions.assertTrue(recorder.getRecordedDomainBins(deviceId2).isEmpty());
        Assertions.assertTrue(recorder.getRecordedDomainBins(null).isEmpty());
        recorder.recordRequest(deviceId2, "second.example", false, false);
        recorder.resetRecording(deviceId1);
        // #109: resetRecording only clears the dashboard view; recorded bins and totals stay.
        Assertions.assertTrue(recorder.getDashboardRequests(deviceId1).isEmpty());
        Assertions.assertEquals(2, recorder.getRecordedDomainBins(deviceId1).size());
        Assertions.assertEquals(2, recorder.getRecordedDomainRequests(deviceId1).get("tracker.com").getCount());
        Assertions.assertEquals(1, recorder.getRecordedDomainRequests(deviceId1).get("other.example").getCount());
        // The other device's dashboard and history are unaffected.
        Assertions.assertEquals(1, recorder.getDashboardRequests(deviceId2).get("second.example").getCount());
        Assertions.assertEquals(1, recorder.getRecordedDomainRequests(deviceId2).get("second.example").getCount());
    }

    @Test
    public void reset() {
        recorder.recordRequest(deviceId1, "tracker.com", false, false);
        clock.setInstant(clock.instant().plusSeconds(binLength + 1)); // force new bin
        recorder.recordRequest(deviceId1, "tracker.com", true, false);

        recorder.resetRecording(deviceId1);

        Assertions.assertTrue(recorder.getDashboardRequests(deviceId1).isEmpty());
        Assertions.assertEquals(2, recorder.getRecordedDomainRequests(deviceId1).get("tracker.com").getCount());
    }

    @Test
    public void expiredBinInMemory() {
        recorder.recordRequest(deviceId1, "tracker.com", true, false);
        clock.setInstant(clock.instant().plusSeconds(binLength + binLifetime + 1)); // bin is now expired
        Assertions.assertEquals(0, recorder.getRecordedDomainRequests(deviceId1).size());
    }

    @Test
    public void dontSaveExpiredBin() {
        recorder.recordRequest(deviceId1, "tracker.com", true, false);
        clock.setInstant(clock.instant().plusSeconds(binLength + binLifetime + 1)); // bin is now expired
        // continue recording
        recorder.recordRequest(deviceId1, "adserver.com", true, false);
        // the expired bin has not been saved to the database:
        Assertions.assertTrue(dataSource.getBins(deviceId1).isEmpty());
    }

    @Test
    public void resetOnlyAffectsOneDashboardAcrossRestartAndBinRotation() {
        for (int i = 0; i < 5; i++) {
            recorder.recordRequest(deviceId1, "same.example", true, false);
        }
        recorder.recordRequest(deviceId1, "same.example", true, true);
        recorder.recordRequest(deviceId2, "other.example", true, false);
        recorder.saveCurrent();
        recorder = new DomainRequestRecorder(binLength, dataSource, clock);
        recorder.resetRecording(deviceId1);
        recorder.resetRecording(deviceId1);
        recorder = new DomainRequestRecorder(binLength, dataSource, clock);
        Assertions.assertTrue(recorder.getDashboardRequests(deviceId1).isEmpty());
        Assertions.assertTrue(recorder.getDashboardRequests(deviceId2).containsKey("other.example"));
        recorder.recordRequest(deviceId1, "same.example", false, true);
        RecordedDomainCounter fresh = recorder.getDashboardRequests(deviceId1).get("same.example");
        Assertions.assertEquals(0, fresh.getCount());
        Assertions.assertFalse(fresh.isBlocked());
        Assertions.assertEquals(0, fresh.getPatternBlocked());
        Assertions.assertEquals(1, fresh.getPatternPassed());
        recorder.recordRequest(deviceId1, "same.example", false, false);
        recorder.recordRequest(deviceId1, "same.example", true, false);
        recorder.saveCurrent();
        recorder = new DomainRequestRecorder(binLength, dataSource, clock);
        Assertions.assertEquals(2, recorder.getDashboardRequests(deviceId1).get("same.example").getCount());
        Assertions.assertEquals(7, recorder.getRecordedDomainRequests(deviceId1).get("same.example").getCount());
        Assertions.assertEquals(1, recorder.getRecordedDomainRequests(deviceId1).get("same.example").getPatternBlocked());
        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        recorder.recordRequest(deviceId1, "same.example", false, false);
        Assertions.assertEquals(3, recorder.getDashboardRequests(deviceId1).get("same.example").getCount());
        Assertions.assertEquals(8, recorder.getRecordedDomainRequests(deviceId1).get("same.example").getCount());
        recorder.resetRecording(deviceId1);
        Assertions.assertTrue(recorder.getDashboardRequests(deviceId1).isEmpty());
        Assertions.assertEquals(8, recorder.getRecordedDomainRequests(deviceId1).get("same.example").getCount());
        Assertions.assertThrows(IllegalArgumentException.class, () -> recorder.purgeHistory("device:*"));
        recorder.purgeHistory(deviceId1);
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId2).containsKey("other.example"));
    }

    @Test
    public void failedPersistenceLeavesViewAndHistoryUntouched() {
        DomainRecordingDataSource broken = org.mockito.Mockito.mock(DomainRecordingDataSource.class);
        org.mockito.Mockito.when(broken.getExpiration(org.mockito.Mockito.any())).thenReturn(java.time.Instant.MAX);
        org.mockito.Mockito.doThrow(new IllegalStateException("write failed")).when(broken)
                .save(org.mockito.Mockito.eq(deviceId1), org.mockito.Mockito.any());
        DomainRequestRecorder isolated = new DomainRequestRecorder(binLength, broken, clock);
        isolated.recordRequest(deviceId1, "original.example", false, false);
        Assertions.assertThrows(IllegalStateException.class, () -> isolated.resetRecording(deviceId1));
        Assertions.assertTrue(isolated.getDashboardRequests(deviceId1).containsKey("original.example"));
        Assertions.assertTrue(isolated.getRecordedDomainRequests(deviceId1).containsKey("original.example"));
    }

    @Test
    public void deviceDeleteListenerPurgesAllLegacyBinsOnlyForThatDeviceAndReaddStartsClean() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device1 = device(deviceId1, true, true);
        Device device2 = device(deviceId2, true, true);
        when(deviceService.getDeviceById(deviceId1)).thenReturn(device1);
        when(deviceService.getDeviceById(deviceId2)).thenReturn(device2);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, recorder);

        recorder.recordRequest(deviceId1, "delete-a.example", true, false);
        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        recorder.recordRequest(deviceId1, "delete-a-2.example", false, false);
        recorder.recordRequest(deviceId2, "keep-b.example", true, false);
        recorder.saveCurrent();

        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertEquals(2, JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").size());
            Assertions.assertEquals(1, JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId2 + ":*").size());
            jedis.set("recorded_domains:keep:1", "keep");
            jedis.set("recorded_domains:device:0123456789ac:1", "neighbor");
            jedis.set("pf:decisions:" + deviceId1, "keep");
            jedis.set("analysis:run:keep", "keep");
        }

        when(deviceService.getDeviceById(deviceId1)).thenReturn(null);
        listener.onDelete(device1);
        listener.onDelete(device1);

        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertTrue(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
            Assertions.assertEquals(1, JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId2 + ":*").size());
            Assertions.assertEquals("keep", jedis.get("recorded_domains:keep:1"));
            Assertions.assertEquals("neighbor", jedis.get("recorded_domains:device:0123456789ac:1"));
            Assertions.assertEquals("keep", jedis.get("pf:decisions:" + deviceId1));
            Assertions.assertEquals("keep", jedis.get("analysis:run:keep"));
        }
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());
        Assertions.assertTrue(recorder.getRecordedDomainBins(deviceId1).isEmpty());
        Assertions.assertNull(recorder.getRecordingStart(deviceId1));
        Assertions.assertNull(recorder.getRecordingEnd(deviceId1));
        Assertions.assertEquals(1, recorder.getRecordedDomainRequests(deviceId2).get("keep-b.example").getCount());

        recorder.recordRequest(deviceId1, "stale-after-delete.example", true, false);
        recorder.saveCurrent();
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertTrue(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
        }

        when(deviceService.getDeviceById(deviceId1)).thenReturn(device(deviceId1, true, true));
        recorder.recordRequest(deviceId1, "fresh.example", false, false);
        recorder.saveCurrent();
        Map<String, RecordedDomainCounter> requests = recorder.getRecordedDomainRequests(deviceId1);
        Assertions.assertEquals(Set.of("fresh.example"), requests.keySet());
        Assertions.assertEquals(1, recorder.getRecordedDomainBins(deviceId1).size());
        Assertions.assertEquals(1, recorder.getRecordedDomainRequests(deviceId2).get("keep-b.example").getCount());
    }

    @Test
    public void deviceResetListenerPurgesLegacyBinsAndReaddStartsClean() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device1 = device(deviceId1, true, true);
        Device device2 = device(deviceId2, true, true);
        when(deviceService.getDeviceById(deviceId1)).thenReturn(device1);
        when(deviceService.getDeviceById(deviceId2)).thenReturn(device2);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, recorder);

        recorder.recordRequest(deviceId1, "reset-old.example", true, false);
        recorder.recordRequest(deviceId2, "keep-reset-b.example", true, false);
        recorder.saveCurrent();
        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        recorder.recordRequest(deviceId1, "reset-old-2.example", false, false);
        recorder.saveCurrent();
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertEquals(2, JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").size());
            Assertions.assertEquals(1, JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId2 + ":*").size());
            jedis.set("recorded_domains:keep:reset", "keep");
        }

        Device resetDevice = device(deviceId1, true, false);
        listener.onReset(resetDevice);
        listener.onReset(resetDevice);

        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertTrue(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
            Assertions.assertEquals(1, JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId2 + ":*").size());
            Assertions.assertEquals("keep", jedis.get("recorded_domains:keep:reset"));
        }
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());
        Assertions.assertTrue(recorder.getDashboardRequests(deviceId1).isEmpty());
        Assertions.assertTrue(recorder.getRecordedDomainBins(deviceId1).isEmpty());
        Assertions.assertNull(recorder.getRecordingStart(deviceId1));
        Assertions.assertEquals(1, recorder.getRecordedDomainRequests(deviceId2).get("keep-reset-b.example").getCount());

        when(deviceService.getDeviceById(deviceId1)).thenReturn(resetDevice);
        recorder.recordRequest(deviceId1, "stale-after-reset.example", true, false);
        recorder.saveCurrent();
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());

        resetDevice.setDomainRecordingEnabled(true);
        recorder.recordRequest(deviceId1, "fresh-after-reset.example", false, false);
        recorder.saveCurrent();
        Assertions.assertEquals(Set.of("fresh-after-reset.example"),
                recorder.getRecordedDomainRequests(deviceId1).keySet());
    }

    @Test
    public void deviceListenerNormalizesDeviceIdAndHardwareAddressAndRejectsInvalidIds() {
        DeviceService deviceService = mock(DeviceService.class);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, recorder);
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.set("recorded_domains:device:abcdef012345:1000", "{}");
            jedis.set("recorded_domains:device:0123456789ab:1000", "{}");
            jedis.set("recorded_domains:keep:1", "{}");
        }

        Device upperCaseId = new Device();
        upperCaseId.setId("device:ABCDEF012345");
        listener.onDelete(upperCaseId);
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertFalse(jedis.exists("recorded_domains:device:abcdef012345:1000"));
            Assertions.assertTrue(jedis.exists("recorded_domains:device:0123456789ab:1000"));
            Assertions.assertTrue(jedis.exists("recorded_domains:keep:1"));
            jedis.set("recorded_domains:device:abcdef012345:2000", "{}");
        }

        Device hardwareAddressOnly = new Device() {
            @Override
            public String getId() {
                return null;
            }

            @Override
            public String getHardwareAddress() {
                return "ab:cd:ef:01:23:45";
            }
        };
        listener.onReset(hardwareAddressOnly);
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertFalse(jedis.exists("recorded_domains:device:abcdef012345:2000"));
            Assertions.assertTrue(jedis.exists("recorded_domains:device:0123456789ab:1000"));
            jedis.set("recorded_domains:device:abcdef012345:3000", "{}");
        }

        Device malformed = new Device();
        malformed.setId("device:*");
        Device empty = new Device();
        listener.onDelete(malformed);
        listener.onDelete(empty);
        listener.onDelete(null);
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertTrue(jedis.exists("recorded_domains:device:abcdef012345:3000"));
            Assertions.assertTrue(jedis.exists("recorded_domains:device:0123456789ab:1000"));
        }

        Assertions.assertEquals("device:abcdef012345", DomainRequestRecorder.canonicalDeviceId("abcdef012345"));
        Assertions.assertEquals("device:abcdef012345", DomainRequestRecorder.canonicalDeviceId("ab:cd:ef:01:23:45"));
        Assertions.assertEquals("device:abcdef012345", DomainRequestRecorder.canonicalDeviceId("device:AB:CD:EF:01:23:45"));
        Assertions.assertEquals("device:abcdef012345", DomainRequestRecorder.canonicalDeviceId("device:ABCDEF012345"));
        Assertions.assertNull(DomainRequestRecorder.canonicalDeviceId("device:*"));
        Assertions.assertNull(DomainRequestRecorder.canonicalDeviceId("device:abcdef01234"));
        Assertions.assertNull(DomainRequestRecorder.canonicalDeviceId((String) null));
    }

    @Test
    public void deviceDeleteListenerFailureIsLoggedAndDoesNotBreakDelete() {
        DomainRecordingDataSource failing = mock(DomainRecordingDataSource.class);
        when(failing.getBins(deviceId1)).thenReturn(Set.of());
        when(failing.getExpiration(any())).thenReturn(Instant.MAX);
        doThrow(new IllegalStateException("redis down")).when(failing).removeBins(deviceId1);
        DomainRequestRecorder isolated = new DomainRequestRecorder(binLength, failing, clock);
        DeviceService deviceService = mock(DeviceService.class);
        Device device1 = device(deviceId1, true, true);
        when(deviceService.getDeviceById(deviceId1)).thenReturn(device1);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, isolated);
        isolated.recordRequest(deviceId1, "in-memory.example", true, false);
        Assertions.assertFalse(isolated.getRecordedDomainBins(deviceId1).isEmpty());

        Assertions.assertDoesNotThrow(() -> listener.onDelete(device1));

        verify(failing).removeBins(deviceId1);
        Assertions.assertTrue(isolated.getRecordedDomainBins(deviceId1).isEmpty());
    }

    @Test
    public void staleWritePassingGuardBeforeDeletePurgeCannotReappearAfterPurge() throws Exception {
        DeviceService deviceService = mock(DeviceService.class);
        Device device1 = device(deviceId1, true, true);
        AtomicBoolean blockGuard = new AtomicBoolean(false);
        CountDownLatch guardEntered = new CountDownLatch(1);
        CountDownLatch releaseGuard = new CountDownLatch(1);
        when(deviceService.getDeviceById(deviceId1)).thenAnswer(invocation -> {
            if (blockGuard.get()) {
                guardEntered.countDown();
                if (!releaseGuard.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("guard was not released");
                }
            }
            return device1;
        });
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, recorder);

        recorder.recordRequest(deviceId1, "before-delete.example", true, false);
        recorder.saveCurrent();
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertFalse(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
        }

        blockGuard.set(true);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> staleWrite = executor.submit(() ->
                    recorder.recordRequest(deviceId1, "stale-during-delete.example", true, false));
            Assertions.assertTrue(guardEntered.await(5, TimeUnit.SECONDS));
            // Purge completes while the writer is paused between guard and monitor.
            listener.onDelete(device1);
            releaseGuard.countDown();
            staleWrite.get(5, TimeUnit.SECONDS);
        } finally {
            releaseGuard.countDown();
            executor.shutdownNow();
        }

        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());
        Assertions.assertTrue(recorder.getRecordedDomainBins(deviceId1).isEmpty());
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertTrue(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
        }

        when(deviceService.getDeviceById(deviceId1)).thenReturn(device(deviceId1, true, true));
        recorder.recordRequest(deviceId1, "fresh-after-race.example", false, false);
        recorder.saveCurrent();
        Assertions.assertEquals(Set.of("fresh-after-race.example"),
                recorder.getRecordedDomainRequests(deviceId1).keySet());
    }

    @Test
    public void queuedOldGenerationWriteAfterResetIsDroppedAndNewGenerationRecords() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device1 = device(deviceId1, true, true);
        when(deviceService.getDeviceById(deviceId1)).thenReturn(device1);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, recorder);

        long oldGeneration = recorder.getPurgeGeneration(deviceId1);
        Assertions.assertEquals(0L, oldGeneration);
        recorder.recordRequest(deviceId1, "pre-reset.example", true, false);
        recorder.saveCurrent();

        listener.onReset(device(deviceId1, true, false));
        long newGeneration = recorder.getPurgeGeneration(deviceId1);
        Assertions.assertEquals(oldGeneration + 1, newGeneration);

        when(deviceService.getDeviceById(deviceId1)).thenReturn(device(deviceId1, true, true));
        recorder.recordRequest(deviceId1, "stale-old-epoch.example", true, false, oldGeneration);
        recorder.saveCurrent();
        Assertions.assertTrue(recorder.getRecordedDomainRequests(deviceId1).isEmpty());
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertTrue(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
        }

        recorder.recordRequest(deviceId1, "post-reset.example", false, false, newGeneration);
        recorder.saveCurrent();
        Assertions.assertEquals(Set.of("post-reset.example"),
                recorder.getRecordedDomainRequests(deviceId1).keySet());
        try (Jedis jedis = jedisPool.getResource()) {
            Assertions.assertFalse(JedisUtils.scanKeys(jedis, "recorded_domains:" + deviceId1 + ":*").isEmpty());
        }
    }

    @Test
    public void staleGenerationDoesNotWriteCurrentBinsOrPersist() {
        DomainRecordingDataSource mockSource = mock(DomainRecordingDataSource.class);
        when(mockSource.getBins(deviceId1)).thenReturn(Set.of());
        when(mockSource.getExpiration(any())).thenReturn(Instant.MAX);
        DomainRequestRecorder isolated = new DomainRequestRecorder(binLength, mockSource, clock);
        DeviceService deviceService = mock(DeviceService.class);
        Device device1 = device(deviceId1, true, true);
        when(deviceService.getDeviceById(deviceId1)).thenReturn(device1);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, isolated);
        long staleGeneration = isolated.getPurgeGeneration(deviceId1);
        isolated.recordRequest(deviceId1, "pre-purge.example", true, false);
        listener.onDelete(device1);

        clock.setInstant(clock.instant().plusSeconds(binLength + 1));
        isolated.recordRequest(deviceId1, "stale.example", true, false, staleGeneration);

        Assertions.assertTrue(isolated.getRecordedDomainBins(deviceId1).isEmpty());
        verify(mockSource, never()).save(any(), any());
        verify(mockSource, never()).archiveExpired(any(), any());

        isolated.recordRequest(deviceId1, "fresh.example", false, false,
                isolated.getPurgeGeneration(deviceId1));
        Assertions.assertEquals(Set.of("fresh.example"),
                isolated.getRecordedDomainRequests(deviceId1).keySet());
        verify(mockSource, never()).save(any(), any());
    }

    @Test
    public void purgeGenerationIncrementsPerDeviceAndPurgePath() {
        DeviceService deviceService = mock(DeviceService.class);
        DeviceService.DeviceChangeListener listener = registerListener(deviceService, recorder);
        long generationA = recorder.getPurgeGeneration(deviceId1);
        long generationB = recorder.getPurgeGeneration(deviceId2);

        listener.onDelete(device(deviceId1, true, true));
        Assertions.assertEquals(generationA + 1, recorder.getPurgeGeneration(deviceId1));
        Assertions.assertEquals(generationB, recorder.getPurgeGeneration(deviceId2));

        listener.onReset(device(deviceId1, true, false));
        Assertions.assertEquals(generationA + 2, recorder.getPurgeGeneration(deviceId1));

        recorder.purgeHistory(deviceId1);
        Assertions.assertEquals(generationA + 3, recorder.getPurgeGeneration(deviceId1));
        Assertions.assertEquals(generationB, recorder.getPurgeGeneration(deviceId2));
    }

    private static Device device(String id, boolean enabled, boolean recording) {
        Device device = new Device();
        device.setId(id);
        device.setEnabled(enabled);
        device.setDomainRecordingEnabled(recording);
        return device;
    }

    private static DeviceService.DeviceChangeListener registerListener(DeviceService deviceService,
                                                                       DomainRequestRecorder target) {
        AtomicReference<DeviceService.DeviceChangeListener> listener = new AtomicReference<>();
        doAnswer(invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(deviceService).addListener(any(DeviceService.DeviceChangeListener.class));
        target.setDeviceService(deviceService);
        target.init();
        target.init();
        verify(deviceService, times(1)).addListener(any(DeviceService.DeviceChangeListener.class));
        Assertions.assertNotNull(listener.get());
        return listener.get();
    }
}
