package org.eblocker.server.common.recorder;

import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression tests for the P1.5 (PR #159 review) recorder snapshot changes:
 * returned bins/counters must be detached snapshots safe for concurrent
 * iteration, and persisted Redis bin reads must not hold the recordRequest
 * monitor.
 */
class DomainRequestRecorderSnapshotTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    @Test
    void returnedCurrentBinsAreDetachedSnapshots() {
        DomainRecordingDataSource dataSource = mock(DomainRecordingDataSource.class);
        when(dataSource.getBins(anyString())).thenReturn(Set.of());
        when(dataSource.getExpiration(any())).thenAnswer(inv ->
                ((RecordedDomainBin) inv.getArgument(0)).getEnd().plusSeconds(600));
        MutableClock clock = new MutableClock(NOW);
        DomainRequestRecorder recorder = new DomainRequestRecorder(3600, dataSource, clock);

        recorder.recordRequest("device-1", "a.example", true, false);
        List<RecordedDomainBin> snapshot = recorder.getRecordedDomainBins("device-1");
        assertEquals(1, snapshot.size());
        RecordedDomainBin snapshotBin = snapshot.get(0);
        assertEquals(1, snapshotBin.getRequests().get("a.example").getCount());
        assertTrue(snapshotBin.getRequests().get("a.example").isBlocked());

        // Subsequent writes into the live bin must not mutate an existing snapshot.
        recorder.recordRequest("device-1", "b.example", false, false);
        recorder.recordRequest("device-1", "a.example", false, false);
        Map<String, RecordedDomainCounter> snapshotRequests = snapshotBin.getRequests();
        assertEquals(1, snapshotRequests.size());
        assertEquals(1, snapshotRequests.get("a.example").getCount());
        assertTrue(snapshotRequests.get("a.example").isBlocked());
        assertNull(snapshotRequests.get("b.example"));

        // New snapshots see the updated state.
        List<RecordedDomainBin> fresh = recorder.getRecordedDomainBins("device-1");
        assertEquals(1, fresh.size());
        assertEquals(2, fresh.get(0).getRequests().get("a.example").getCount());
        assertFalse(fresh.get(0).getRequests().get("a.example").isBlocked());
        assertEquals(1, fresh.get(0).getRequests().get("b.example").getCount());
    }

    @Test
    void returnedPersistedBinsAreCopiedToo() {
        RecordedDomainBin sharedPersisted = new RecordedDomainBin(NOW.minusSeconds(3600), NOW);
        sharedPersisted.update("old.example", true, false);
        Set<RecordedDomainBin> stored = new HashSet<>();
        stored.add(sharedPersisted);
        DomainRecordingDataSource dataSource = mock(DomainRecordingDataSource.class);
        when(dataSource.getBins(anyString())).thenReturn(stored);
        when(dataSource.getExpiration(any())).thenReturn(NOW.plusSeconds(600));
        DomainRequestRecorder recorder = new DomainRequestRecorder(3600, dataSource, new MutableClock(NOW));

        List<RecordedDomainBin> snapshot = recorder.getRecordedDomainBins("device-1");
        assertEquals(1, snapshot.size());
        // Mutating the shared data-source object must not affect the snapshot.
        sharedPersisted.update("mutated.example", false, false);
        snapshot = recorder.getRecordedDomainBins("device-1");
        assertEquals(1, snapshot.size());
        // The new call copied the mutated shared object once, but the mutation after
        // copying is still detached from the returned snapshot.
        RecordedDomainBin returned = snapshot.get(0);
        int countAfterRead = returned.getRequests().size();
        sharedPersisted.update("after-read.example", false, false);
        assertEquals(countAfterRead, returned.getRequests().size());
        assertFalse(returned.getRequests().containsKey("after-read.example"));
    }

    @Test
    void slowPersistedFetchDoesNotBlockRecordRequest() throws Exception {
        CountDownLatch enteredGetBins = new CountDownLatch(1);
        CountDownLatch releaseGetBins = new CountDownLatch(1);
        DomainRecordingDataSource dataSource = mock(DomainRecordingDataSource.class);
        when(dataSource.getBins(anyString())).thenReturn(Set.of());
        when(dataSource.getExpiration(any())).thenAnswer(inv ->
                ((RecordedDomainBin) inv.getArgument(0)).getEnd().plusSeconds(600));
        DomainRequestRecorder recorder = new DomainRequestRecorder(3600, dataSource, new MutableClock(NOW));
        // Create the current bin first so subsequent recordRequest calls do not
        // need to read persisted bins themselves.
        recorder.recordRequest("device-1", "pre.example", false, false);
        when(dataSource.getBins(anyString())).thenAnswer(inv -> {
            enteredGetBins.countDown();
            assertTrue(releaseGetBins.await(5, TimeUnit.SECONDS));
            return Set.of();
        });
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<List<RecordedDomainBin>> read = executor.submit(() -> recorder.getRecordedDomainBins("device-1"));
            assertTrue(enteredGetBins.await(2, TimeUnit.SECONDS));

            // getBins is blocked on Redis I/O, but recordRequest uses the short
            // monitor only and must complete independently.
            Future<?> write = executor.submit(() -> recorder.recordRequest("device-1", "a.example", false, false));
            write.get(2, TimeUnit.SECONDS);

            releaseGetBins.countDown();
            read.get(2, TimeUnit.SECONDS);
            // The write is visible on the next snapshot.
            List<RecordedDomainBin> bins = recorder.getRecordedDomainBins("device-1");
            assertEquals(1, bins.size());
            assertEquals(1, bins.get(0).getRequests().get("pre.example").getCount());
            assertEquals(1, bins.get(0).getRequests().get("a.example").getCount());
        } finally {
            releaseGetBins.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentRecordRequestAndSnapshotIterationNeverThrows() throws Exception {
        DomainRecordingDataSource dataSource = mock(DomainRecordingDataSource.class);
        when(dataSource.getBins(anyString())).thenReturn(Set.of());
        when(dataSource.getExpiration(any())).thenAnswer(inv ->
                ((RecordedDomainBin) inv.getArgument(0)).getEnd().plusSeconds(86400));
        DomainRequestRecorder recorder = new DomainRequestRecorder(3600, dataSource, Clock.systemUTC());
        AtomicBoolean done = new AtomicBoolean(false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean readAny = new AtomicBoolean(false);
        Thread writer = new Thread(() -> {
            try {
                for (int i = 0; i < 5000; i++) {
                    recorder.recordRequest("device-1", "domain-" + (i % 500) + ".example", i % 2 == 0, false);
                }
            } catch (Throwable t) {
                failure.compareAndSet(null, t);
            } finally {
                done.set(true);
            }
        }, "recorder-writer");
        Thread reader = new Thread(() -> {
            try {
                while (!done.get()) {
                    for (RecordedDomainBin bin : recorder.getRecordedDomainBins("device-1")) {
                        int count = 0;
                        long requests = 0;
                        for (Map.Entry<String, RecordedDomainCounter> entry : bin.getRequests().entrySet()) {
                            count++;
                            requests += entry.getValue().getCount() + entry.getValue().getPatternBlocked()
                                    + entry.getValue().getPatternPassed();
                        }
                        if (count > 0) {
                            readAny.set(true);
                        }
                        if (requests < 0) {
                            throw new AssertionError("unexpected negative request sum");
                        }
                    }
                }
            } catch (Throwable t) {
                failure.compareAndSet(null, t);
            }
        }, "recorder-reader");
        writer.start();
        reader.start();
        writer.join(5000);
        reader.join(5000);
        assertFalse(writer.isAlive(), "writer did not finish");
        assertFalse(reader.isAlive(), "reader did not finish");
        assertNull(failure.get(), () -> "concurrent snapshot iteration failed: " + failure.get());
        assertTrue(readAny.get(), "reader must observe at least one non-empty snapshot");
        assertFalse(recorder.getRecordedDomainBins("device-1").isEmpty());
    }

    private static final class MutableClock extends Clock {
        private final Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
