package org.eblocker.server.common.tor;

import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorDeviceProbeServiceTest {

    private LoggingProcess process(int exitCode, String... lines) throws Exception {
        LoggingProcess process = mock(LoggingProcess.class);
        when(process.isAlive()).thenReturn(false);
        when(process.waitFor()).thenReturn(exitCode);
        if (lines.length == 0) {
            when(process.pollStdout()).thenReturn(null);
        } else {
            String first = lines[0];
            org.mockito.stubbing.OngoingStubbing<String> stub = when(process.pollStdout()).thenReturn(first);
            for (int i = 1; i < lines.length; i++) {
                stub = stub.thenReturn(lines[i]);
            }
            stub.thenReturn(null);
        }
        return process;
    }

    private TorDeviceProbeService readyService(ScriptRunner runner) throws Exception {
        LoggingProcess setup = process(0,
                "{\"cmd\":\"setup\",\"ok\":true,\"netns\":\"userns\",\"selftest\":true}");
        when(runner.startScript(eq("eblocker-tor-probe"), eq("setup"))).thenReturn(setup);
        TorDeviceProbeService service = new TorDeviceProbeService(runner);
        assertTrue(service.ensureReady());
        return service;
    }

    @Test
    void setupIsLazyCachedAndFailureKeepsCapabilityFalseHonestly() throws Exception {
        ScriptRunner runner = mock(ScriptRunner.class);
        TorDeviceProbeService service = readyService(runner);
        assertTrue(service.isAvailable());
        assertEquals(TorDeviceProbeService.State.READY, service.getState());
        assertTrue(service.ensureReady());
        verify(runner, times(1)).startScript(eq("eblocker-tor-probe"), eq("setup"));

        ScriptRunner failing = mock(ScriptRunner.class);
        LoggingProcess failingSetup = process(3,
                "{\"cmd\":\"setup\",\"ok\":false,\"error\":\"selftest_failed\"}");
        when(failing.startScript(eq("eblocker-tor-probe"), eq("setup"))).thenReturn(failingSetup);
        TorDeviceProbeService unavailable = new TorDeviceProbeService(failing);
        assertFalse(unavailable.ensureReady());
        assertFalse(unavailable.isAvailable());
        assertEquals(TorDeviceProbeService.State.UNAVAILABLE, unavailable.getState());
        assertFalse(unavailable.ensureReady());
        // Setup failures are retried on the next explicit use, not sticky.
        verify(failing, times(2)).startScript(eq("eblocker-tor-probe"), eq("setup"));
        TorDeviceProbeService.HelperResult result = unavailable.probeV4("192.168.1.50", "192.168.1.1", 53, 500, "dns");
        assertEquals("helper_unavailable", result.error);
        verify(failing, times(3)).startScript(eq("eblocker-tor-probe"), eq("setup"));
        verify(failing, never()).startScript(eq("eblocker-tor-probe"), eq("probe-v4"),
                anyString(), anyString(), anyString(), anyString(), anyString());

        ScriptRunner malformed = mock(ScriptRunner.class);
        LoggingProcess malformedSetup = process(0, "not-json");
        when(malformed.startScript(eq("eblocker-tor-probe"), eq("setup"))).thenReturn(malformedSetup);
        assertFalse(new TorDeviceProbeService(malformed).ensureReady());

        ScriptRunner missing = mock(ScriptRunner.class);
        when(missing.startScript(eq("eblocker-tor-probe"), eq("setup"))).thenThrow(new IOException("missing"));
        assertFalse(new TorDeviceProbeService(missing).ensureReady());
    }

    @Test
    void validatesArgumentsStrictlyWithoutInvokingHelper() throws Exception {
        ScriptRunner runner = mock(ScriptRunner.class);
        TorDeviceProbeService service = new TorDeviceProbeService(runner);
        assertEquals("invalid_arguments", service.probeV4("bad", "192.168.1.1", 53, 500, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "310.1.1.1", 53, 500, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 0, 500, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 70000, 500, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 53, 49, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 53, 30001, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 53, 500, "udp").error);
        assertEquals("invalid_arguments", service.probeV6("192.168.1.50", "2001:db8::1", 53, 500, "dns").error);
        assertEquals("invalid_arguments", service.probeV6("2001:db8::50", "not-v6", 53, 500, "tcp").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 80, 500, "dns").error);
        assertEquals("invalid_arguments", service.probeV4("192.168.1.50", "192.168.1.1", 80, 500, "tcp").error);
        org.mockito.Mockito.verifyNoInteractions(runner);
    }

    @Test
    void invokesFixedHelperArgumentsAndParsesJsonResult() throws Exception {
        ScriptRunner runner = mock(ScriptRunner.class);
        TorDeviceProbeService service = readyService(runner);
        LoggingProcess answerProcess = process(0,
                "{\"family\":\"v4\",\"src\":\"192.168.1.50\",\"dst\":\"192.168.1.1\",\"port\":53,"
                        + "\"mode\":\"dns\",\"result\":\"answer\",\"latencyMs\":7,"
                        + "\"addresses\":[\"192.0.2.10\"]}");
        when(runner.startScript(eq("eblocker-tor-probe"), eq("probe-v4"), eq("192.168.1.50"),
                eq("192.168.1.1"), eq("53"), eq("1000"), eq("dns")))
                .thenReturn(answerProcess);
        TorDeviceProbeService.HelperResult result = service.probeV4("192.168.1.50", "192.168.1.1",
                53, 1000, "dns");
        assertNull(result.error);
        assertEquals("answer", result.outcome);
        assertEquals(7L, result.latencyMs);
        assertEquals(List.of("192.0.2.10"), result.addresses);
        verify(runner).startScript("eblocker-tor-probe", "probe-v4", "192.168.1.50",
                "192.168.1.1", "53", "1000", "dns");

        LoggingProcess connectedProcess = process(0,
                "{\"family\":\"v6\",\"result\":\"connected\",\"latencyMs\":3}");
        when(runner.startScript(eq("eblocker-tor-probe"), eq("probe-v6"), eq("2001:db8::50"),
                eq("2001:db8::1"), eq("443"), eq("1000"), eq("tcp")))
                .thenReturn(connectedProcess);
        TorDeviceProbeService.HelperResult connected = service.probeV6("2001:db8::50", "2001:db8::1",
                443, 1000, "tcp");
        assertEquals("connected", connected.outcome);
        assertEquals(3L, connected.latencyMs);
    }

    @Test
    void classifiesMalformedOutputHelperCrashAndTimeout() throws Exception {
        ScriptRunner malformed = mock(ScriptRunner.class);
        TorDeviceProbeService malformedService = readyService(malformed);
        LoggingProcess badProcess = process(0, "not-json");
        when(malformed.startScript(eq("eblocker-tor-probe"), eq("probe-v4"),
                anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(badProcess);
        TorDeviceProbeService.HelperResult bad = malformedService.probeV4("192.168.1.50",
                "192.168.1.1", 53, 500, "dns");
        assertEquals("invalid_output", bad.error);

        ScriptRunner crash = mock(ScriptRunner.class);
        TorDeviceProbeService crashService = readyService(crash);
        LoggingProcess crashProcess = process(3,
                "{\"cmd\":\"probe-v4\",\"ok\":false,\"error\":\"not_setup\"}");
        when(crash.startScript(eq("eblocker-tor-probe"), eq("probe-v4"),
                anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(crashProcess);
        TorDeviceProbeService.HelperResult crashed = crashService.probeV4("192.168.1.50",
                "192.168.1.1", 53, 500, "dns");
        assertEquals("not_setup", crashed.error);

        ScriptRunner slow = mock(ScriptRunner.class);
        TorDeviceProbeService slowService = readyService(slow);
        LoggingProcess hung = mock(LoggingProcess.class);
        when(hung.isAlive()).thenReturn(true);
        when(slow.startScript(eq("eblocker-tor-probe"), eq("probe-v4"),
                anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(hung);
        TorDeviceProbeService.HelperResult timeout = slowService.probeV4("192.168.1.50",
                "192.168.1.1", 53, 50, "dns");
        assertEquals("timeout", timeout.error);
        assertTrue(timeout.timedOut);
        verify(slow).stopScript(hung);
    }

    @Test
    void teardownAndShutdownInvokeHelperAndResetLifecycle() throws Exception {
        ScriptRunner runner = mock(ScriptRunner.class);
        TorDeviceProbeService service = readyService(runner);
        LoggingProcess teardownProcess = process(0, "{\"cmd\":\"teardown\",\"ok\":true}");
        when(runner.startScript(eq("eblocker-tor-probe"), eq("teardown")))
                .thenReturn(teardownProcess);
        service.teardown();
        verify(runner).startScript("eblocker-tor-probe", "teardown");
        assertEquals(TorDeviceProbeService.State.UNINITIALIZED, service.getState());
        assertFalse(service.isAvailable());

        LoggingProcess setupAgain = process(0,
                "{\"cmd\":\"setup\",\"ok\":true,\"netns\":\"userns\",\"selftest\":true}");
        when(runner.startScript(eq("eblocker-tor-probe"), eq("setup"))).thenReturn(setupAgain);
        assertTrue(service.ensureReady());
        service.shutdown();
        verify(runner, times(2)).startScript(eq("eblocker-tor-probe"), eq("teardown"));
        assertEquals(TorDeviceProbeService.State.UNINITIALIZED, service.getState());
    }

    @Test
    void startupInitRunsStaleCleanupTeardownBestEffort() throws Exception {
        ScriptRunner runner = mock(ScriptRunner.class);
        LoggingProcess teardown = process(0, "{\"cmd\":\"teardown\",\"ok\":true}");
        when(runner.startScript(eq("eblocker-tor-probe"), eq("teardown"))).thenReturn(teardown);
        TorDeviceProbeService service = new TorDeviceProbeService(runner);
        service.init();
        verify(runner).startScript("eblocker-tor-probe", "teardown");
        assertEquals(TorDeviceProbeService.State.UNINITIALIZED, service.getState());
    }

}
