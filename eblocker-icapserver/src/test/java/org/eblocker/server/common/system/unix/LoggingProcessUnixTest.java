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
package org.eblocker.server.common.system.unix;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Timeout;
public class LoggingProcessUnixTest {

    private ExecutorService executorService;

    @BeforeEach
    public void setUp() {
        executorService = Executors.newFixedThreadPool(3);  // 1 for process, 2 for stdout/stderr readers
    }

    @AfterEach
    public void tearDown() {
        executorService.shutdownNow();
    }

    @Test
    @Timeout(value = 3000, unit = TimeUnit.MILLISECONDS)
    public void testWaitFor() throws IOException, InterruptedException {
        LoggingProcessUnix process = new LoggingProcessUnix("testWaitFor", executorService);
        long start = System.currentTimeMillis();
        process.start(new String[]{ "/bin/bash", "-c", "sleep 1" });
        Assertions.assertEquals(0, process.waitFor());
        long elapsed = System.currentTimeMillis() - start;
        Assertions.assertTrue(elapsed >= 1000);
    }

    @Test
    public void testGetPid() throws IOException, InterruptedException {
        LoggingProcessUnix process = new LoggingProcessUnix("testGetPid", executorService);
        process.start(new String[]{ "/bin/bash", "-c", "echo $$" });
        Assertions.assertEquals(0, process.waitFor());
        String output = process.pollStdout();
        Assertions.assertNotNull(output);
        Assertions.assertEquals(Integer.parseInt(output), process.getPid());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testPollStdout() throws IOException, InterruptedException {
        LoggingProcessUnix process = new LoggingProcessUnix("testPollStdout", executorService);
        process.start(new String[]{ "/bin/bash", "-c", "sleep 1; echo line 1; sleep 1; echo line 2" });
        Assertions.assertNull(process.pollStdout());
        Thread.sleep(1200);
        Assertions.assertEquals("line 1", process.pollStdout());
        Assertions.assertNull(process.pollStdout());
        Thread.sleep(1200);
        Assertions.assertEquals("line 2", process.pollStdout());
        Assertions.assertNull(process.pollStdout());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testTakeStdout() throws IOException, InterruptedException {
        LoggingProcessUnix process = new LoggingProcessUnix("testTakeStdout", executorService);
        process.start(new String[]{ "/bin/bash", "-c", "sleep 1; echo line 1; sleep 1; echo line 2" });
        Assertions.assertEquals("line 1", process.takeStdout());
        Assertions.assertEquals("line 2", process.takeStdout());
        Assertions.assertNull(process.takeStdout());
    }

}
