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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.service;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DomainRecordingServiceTest {

    @Test
    public void consumerContinuesAfterRuntimeFailureAndExitsOnInterrupt() throws InterruptedException {
        DomainRequestRecorder recorder = Mockito.mock(DomainRequestRecorder.class);
        CountDownLatch secondRequestRecorded = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Mockito.doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("recorder failed");
            }
            secondRequestRecorded.countDown();
            return null;
        }).when(recorder).recordRequest(Mockito.anyString(), Mockito.anyString(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyLong());

        Thread[] threadHolder = new Thread[1];
        Executor capturingExecutor = command -> {
            Thread thread = new Thread(command, "domain-recording-service-test");
            threadHolder[0] = thread;
            thread.start();
        };
        DomainRecordingService service = new DomainRecordingService(recorder, capturingExecutor);

        Device device = Mockito.mock(Device.class);
        Mockito.when(device.getId()).thenReturn("device:1");
        Mockito.when(device.isDomainRecordingEnabled()).thenReturn(true);
        Mockito.when(recorder.getPurgeGeneration("device:1")).thenReturn(7L);

        service.log(device, "first.example", false, false);
        service.log(device, "second.example", true, false);

        assertTrue(secondRequestRecorded.await(5, TimeUnit.SECONDS));
        Mockito.verify(recorder, Mockito.times(2))
                .recordRequest(Mockito.eq("device:1"), Mockito.anyString(), Mockito.anyBoolean(),
                        Mockito.anyBoolean(), Mockito.eq(7L));
        Mockito.verify(recorder, Mockito.times(2)).getPurgeGeneration("device:1");

        threadHolder[0].interrupt();
        threadHolder[0].join(5000);
        assertFalse(threadHolder[0].isAlive());
        assertTrue(threadHolder[0].isInterrupted());
    }

    @Test
    public void queuedPrePurgeEntryIsDroppedAfterReAddWhileNewGenerationRecords() throws Exception {
        String deviceId = "device:012345abcdef";
        DomainRecordingDataSource dataSource = Mockito.mock(DomainRecordingDataSource.class);
        Mockito.when(dataSource.getBins(Mockito.anyString())).thenReturn(Set.of());
        Mockito.when(dataSource.getExpiration(Mockito.any()))
                .thenReturn(Instant.MAX);
        DomainRequestRecorder recorder = new DomainRequestRecorder(3600L, dataSource,
                Clock.fixed(Instant.parse("2030-01-01T09:00:00Z"), ZoneOffset.UTC));
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Device device = device(deviceId, true);
        Mockito.when(deviceService.getDeviceById(deviceId)).thenReturn(device);
        AtomicReference<DeviceService.DeviceChangeListener> listener = new AtomicReference<>();
        Mockito.doAnswer(invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(deviceService).addListener(Mockito.any(DeviceService.DeviceChangeListener.class));
        recorder.setDeviceService(deviceService);
        recorder.init();

        AtomicReference<Runnable> worker = new AtomicReference<>();
        Executor capturingExecutor = worker::set;
        DomainRecordingService service = new DomainRecordingService(recorder, capturingExecutor);

        // Enqueued before delete/reset: carries the old purge generation.
        service.log(device, "queued-before-purge.example", true, false);
        assertNotNull(listener.get());
        Mockito.when(deviceService.getDeviceById(deviceId)).thenReturn(null);
        listener.get().onDelete(device);

        // Same MAC re-added with recording enabled; old queued entry must still be dropped.
        Device readded = device(deviceId, true);
        Mockito.when(deviceService.getDeviceById(deviceId)).thenReturn(readded);
        service.log(readded, "post-purge.example", false, false);

        Thread thread = new Thread(worker.get(), "domain-recording-service-epoch-test");
        thread.setDaemon(true);
        thread.start();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Set<String> observed = Set.of();
            while (System.nanoTime() < deadline) {
                observed = recorder.getRecordedDomainRequests(deviceId).keySet();
                if (observed.contains("post-purge.example")) {
                    break;
                }
                Thread.sleep(10);
            }
            assertEquals(Set.of("post-purge.example"), observed);
            assertEquals(Set.of("post-purge.example"), recorder.getRecordedDomainRequests(deviceId).keySet());
        } finally {
            thread.interrupt();
            thread.join(5000);
        }
        assertFalse(thread.isAlive());
    }

    private static Device device(String id, boolean recording) {
        Device device = new Device();
        device.setId(id);
        device.setEnabled(true);
        device.setDomainRecordingEnabled(recording);
        return device;
    }
}
