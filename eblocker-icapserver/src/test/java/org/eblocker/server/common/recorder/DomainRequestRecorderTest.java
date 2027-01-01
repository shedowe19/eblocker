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
import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.eblocker.server.common.data.JedisDomainRecordingDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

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
}
