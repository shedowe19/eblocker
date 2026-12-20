/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.blacklist;

import org.eblocker.server.common.data.parentalcontrol.BlockedDomainLogEntry;
import org.eblocker.server.common.data.statistic.BlockedDomainsStatisticService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockedDomainLogTest {

    private BlockedDomainLog log;
    private BlockedDomainsStatisticService statisticService;

    @BeforeEach
    void setup() {
        statisticService = Mockito.mock(BlockedDomainsStatisticService.class);
        Executor executor = Executors.newSingleThreadExecutor();
        log = new BlockedDomainLog(statisticService, executor);
    }

    @Test
    void test() throws InterruptedException {
        log.addEntry("device:10101099", "setup.eblocker.com", 2);

        Thread.sleep(100);

        ArgumentCaptor<BlockedDomainLogEntry> captor = ArgumentCaptor.forClass(BlockedDomainLogEntry.class);
        Mockito.verify(statisticService).countBlockedDomain(captor.capture());

        BlockedDomainLogEntry entry = captor.getValue();
        assertEquals("device:10101099", entry.getDeviceId());
        assertEquals("setup.eblocker.com", entry.getDomain());
        assertEquals(Integer.valueOf(2), entry.getListId());
    }

    @Test
    void consumerContinuesAfterRuntimeFailureAndExitsOnInterrupt() throws InterruptedException {
        BlockedDomainsStatisticService failingStatisticService = Mockito.mock(BlockedDomainsStatisticService.class);
        CountDownLatch secondEntryProcessed = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Mockito.doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("statistic backend failed");
            }
            secondEntryProcessed.countDown();
            return null;
        }).when(failingStatisticService).countBlockedDomain(Mockito.any());

        Thread[] threadHolder = new Thread[1];
        Executor capturingExecutor = command -> {
            Thread thread = new Thread(command, "blocked-domain-log-test");
            threadHolder[0] = thread;
            thread.start();
        };
        BlockedDomainLog blockedDomainLog = new BlockedDomainLog(failingStatisticService, capturingExecutor);

        blockedDomainLog.addEntry("device:1", "first.example", 1);
        blockedDomainLog.addEntry("device:2", "second.example", 2);

        assertTrue(secondEntryProcessed.await(5, TimeUnit.SECONDS));
        Mockito.verify(failingStatisticService, Mockito.times(2)).countBlockedDomain(Mockito.any());

        threadHolder[0].interrupt();
        threadHolder[0].join(5000);
        assertFalse(threadHolder[0].isAlive());
        assertTrue(threadHolder[0].isInterrupted());
    }

}
