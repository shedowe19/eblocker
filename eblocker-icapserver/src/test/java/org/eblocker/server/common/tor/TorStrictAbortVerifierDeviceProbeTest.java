package org.eblocker.server.common.tor;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorStrictAbortVerifierDeviceProbeTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private TorPathProbeService blockedPathProbe() {
        return new TorPathProbeService((name, type, timeout) -> "error: timeout",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 200, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private TorPathProbeService hostDirectPathProbe() {
        return new TorPathProbeService((name, type, timeout) -> "error: timeout",
                (target, port, family, timeout) -> "ipv4".equals(family)
                        ? new TorPathProbeService.TcpProbeResult(true, "direct", null)
                        : new TorPathProbeService.TcpProbeResult(false, "blocked", "refused"),
                () -> true, 200, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private TorProbeRow row(String family, String method, String outcome, boolean directAnswer) {
        TorProbeRow row = new TorProbeRow();
        row.phase = "strict_abort";
        row.family = family;
        row.target = "ipv4".equals(family) ? "ipv4.eblocker.org" : "ipv6.eblocker.org";
        row.method = method;
        row.scope = "device";
        row.outcome = outcome;
        row.directAnswer = directAnswer;
        row.at = CLOCK.instant().toString();
        return row;
    }

    private TorDeviceLeakProbeService.ProbeOutcome outcome(boolean available, String reason, boolean ipv6Unsupported) {
        TorDeviceLeakProbeService.ProbeOutcome outcome = new TorDeviceLeakProbeService.ProbeOutcome();
        outcome.available = available;
        outcome.ipv6Unsupported = ipv6Unsupported;
        if (!available) {
            for (String family : new String[]{"ipv4", "ipv6"}) {
                for (String method : new String[]{"device_dns", "device_tcp"}) {
                    outcome.rows.add(row(family, method, "unsupported", false));
                    outcome.rows.get(outcome.rows.size() - 1).reason =
                            TorDeviceLeakProbeService.REASON_PROBE_HELPER_UNAVAILABLE;
                }
            }
            return outcome;
        }
        for (String family : new String[]{"ipv4", "ipv6"}) {
            for (String method : new String[]{"device_dns", "device_tcp"}) {
                if ("ipv6".equals(family) && ipv6Unsupported) {
                    TorProbeRow unsupported = row(family, method, "unsupported", false);
                    unsupported.reason = TorDeviceLeakProbeService.REASON_IPV6_UNAVAILABLE;
                    outcome.rows.add(unsupported);
                } else {
                    TorProbeRow blocked = row(family, method, "blocked", false);
                    blocked.reason = "timeout";
                    outcome.rows.add(blocked);
                }
            }
        }
        return outcome;
    }

    private TorDeviceLeakProbeService mockDevice(TorDeviceLeakProbeService.ProbeOutcome outcome) {
        TorDeviceLeakProbeService device = mock(TorDeviceLeakProbeService.class);
        when(device.probe(anyString(), anyString(), any())).thenReturn(outcome);
        return device;
    }

    private ProbeControl control() {
        return new ProbeControl(CLOCK, CLOCK.millis() + 30_000);
    }

    @Test
    void helperUnavailableNeverPassesAndReportsUnsupportedDeviceRows() {
        TorStrictAbortVerifierTest.FakeControl torControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService device = mockDevice(outcome(false, "probe_helper_unavailable", false));
        TorProbeExecution.StrictAbortOutcome result = new TorStrictAbortVerifier(torControl,
                blockedPathProbe(), null, null, device, 10_000L)
                .verify("run-unavail", "device-1", control(), true);
        assertFalse(result.passed);
        assertEquals("device_probe_unavailable", result.result);
        assertEquals("device_probe_unavailable", result.reason);
        assertFalse(result.deviceBoundLeakProbe);
        assertTrue(result.restored);
        assertTrue(result.restoreVerified);
        assertTrue(result.rows.stream().anyMatch(r -> "device".equals(r.scope)
                && "unsupported".equals(r.outcome) && "probe_helper_unavailable".equals(r.reason)));
    }

    @Test
    void ipv4DeviceDirectAnswerFailsEvenWhenTorPathIsBlocked() {
        TorStrictAbortVerifierTest.FakeControl torControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService.ProbeOutcome deviceOutcome = outcome(true, null, false);
        for (TorProbeRow row : deviceOutcome.rows) {
            if ("ipv4".equals(row.family) && "device_dns".equals(row.method)) {
                row.outcome = "direct";
                row.directAnswer = true;
                row.addresses = List.of("192.0.2.10");
            }
        }
        TorProbeExecution.StrictAbortOutcome result = new TorStrictAbortVerifier(torControl,
                blockedPathProbe(), null, null, mockDevice(deviceOutcome), 10_000L)
                .verify("run-v4", "device-1", control(), true);
        assertFalse(result.passed);
        assertEquals("failed", result.result);
        assertEquals("direct_answer_detected", result.reason);
        assertTrue(result.directAnswerDetected);
        assertEquals(Boolean.FALSE, result.ipv4NoDirectAnswer);
        assertTrue(result.deviceBoundLeakProbe);
    }

    @Test
    void ipv6UnsupportedFlaggedPassesOnlyWithCompleteNoDirectAnswerDeviceEvidence() {
        TorStrictAbortVerifierTest.FakeControl torControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorProbeExecution.StrictAbortOutcome passed = new TorStrictAbortVerifier(torControl,
                blockedPathProbe(), null, null, mockDevice(outcome(true, null, true)), 10_000L)
                .verify("run-v6", "device-1", control(), true);
        assertTrue(passed.passed);
        assertEquals("passed", passed.result);
        assertEquals(Boolean.TRUE, passed.ipv6Unsupported);
        assertTrue(passed.deviceBoundLeakProbe);
        assertTrue(passed.rows.stream().anyMatch(r -> "ipv6".equals(r.family)
                && "device".equals(r.scope) && "unsupported".equals(r.outcome)
                && "ipv6_unavailable".equals(r.reason)));
        assertTrue(torControl.commands.contains("SETCONF DisableNetwork=1"));
        assertTrue(torControl.commands.contains("RESETCONF DisableNetwork"));
        assertFalse(torControl.present);

        TorDeviceLeakProbeService.ProbeOutcome incomplete = outcome(true, null, true);
        incomplete.rows.removeIf(r -> "ipv4".equals(r.family) && "device_tcp".equals(r.method));
        TorStrictAbortVerifierTest.FakeControl secondControl =
                new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorProbeExecution.StrictAbortOutcome missingTcp = new TorStrictAbortVerifier(secondControl,
                blockedPathProbe(), null, null, mockDevice(incomplete), 10_000L)
                .verify("run-incomplete", "device-1", control(), true);
        assertFalse(missingTcp.passed);
        assertEquals("failed", missingTcp.result);
        assertEquals("probe_incomplete", missingTcp.reason);
    }

    @Test
    void hostDirectEgressIsInformationalWhileDeviceRowsDecide() {
        TorStrictAbortVerifierTest.FakeControl torControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorProbeExecution.StrictAbortOutcome result = new TorStrictAbortVerifier(torControl,
                hostDirectPathProbe(), null, null, mockDevice(outcome(true, null, false)), 10_000L)
                .verify("run-host", "device-1", control(), true);
        assertTrue(result.passed, String.valueOf(result.reason));
        assertEquals("passed", result.result);
        assertEquals(Boolean.TRUE, result.hostDirectEgressDetected);
        assertEquals(Boolean.FALSE, result.directAnswerDetected);
    }

    @Test
    void deviceRowFailureFailsProbeAndRestorePrecedenceIsPreserved() {
        TorStrictAbortVerifierTest.FakeControl torControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService.ProbeOutcome failedOutcome = outcome(true, null, false);
        failedOutcome.rows.get(0).outcome = "failed";
        failedOutcome.rows.get(0).reason = "helper_timeout";
        TorProbeExecution.StrictAbortOutcome failed = new TorStrictAbortVerifier(torControl,
                blockedPathProbe(), null, null, mockDevice(failedOutcome), 10_000L)
                .verify("run-failed", "device-1", control(), true);
        assertFalse(failed.passed);
        assertEquals("failed", failed.result);
        assertEquals("probe_error", failed.reason);
        assertTrue(failed.restored);
        assertTrue(failed.restoreVerified);
        assertFalse(torControl.present);

        TorStrictAbortVerifierTest.FakeControl failingRestore = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        failingRestore.failRestore = true;
        TorProbeExecution.StrictAbortOutcome restoreFailed = new TorStrictAbortVerifier(failingRestore,
                blockedPathProbe(), null, null, mockDevice(outcome(true, null, false)), 10_000L)
                .verify("run-restore", "device-1", control(), true);
        assertFalse(restoreFailed.passed);
        assertEquals("restore_failed", restoreFailed.result);
        assertEquals("restore_failed", restoreFailed.restoreError);
    }

    @Test
    void abortAndTimeoutCallDeviceProbeTeardown() {
        TorDeviceLeakProbeService device = mockDevice(outcome(true, null, false));
        ProbeControl aborted = control();
        TorPathProbeService abortingPath = new TorPathProbeService((name, type, timeout) -> {
            aborted.requestAbort("cancel");
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 200, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
        TorStrictAbortVerifierTest.FakeControl tor = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorProbeExecution.StrictAbortOutcome abortOutcome = new TorStrictAbortVerifier(tor,
                abortingPath, null, null, device, 10_000L)
                .verify("run-abort", "device-1", aborted, true);
        assertEquals("aborted", abortOutcome.result);
        assertFalse(abortOutcome.passed);
        assertFalse(tor.present);
        verify(device).teardown();

        TorStrictAbortVerifierTest.FakeControl errorControl =
                new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorPathProbeService throwing = mock(TorPathProbeService.class);
        when(throwing.probeFamilies(anyString(), org.mockito.ArgumentMatchers.anyBoolean(), any()))
                .thenThrow(new IllegalStateException("boom"));
        TorDeviceLeakProbeService crashDevice = mockDevice(outcome(true, null, false));
        TorProbeExecution.StrictAbortOutcome crash = new TorStrictAbortVerifier(errorControl,
                throwing, null, null, crashDevice, 10_000L)
                .verify("run-error", "device-1", control(), true);
        assertEquals("failed", crash.result);
        assertEquals("probe_error", crash.reason);
        assertFalse(errorControl.present);
        verify(crashDevice).teardown();
    }

    @Test
    void preconditionNoOpDoesNotTouchDeviceProbe() {
        TorStrictAbortVerifierTest.FakeControl tor = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService device = mock(TorDeviceLeakProbeService.class);
        TorStrictModeService strict = mock(TorStrictModeService.class);
        when(strict.isStrictModeEnabled("device-1")).thenReturn(false);
        TorProbeExecution.StrictAbortOutcome result = new TorStrictAbortVerifier(tor,
                blockedPathProbe(), null, strict, device, 10_000L)
                .verify("run-noop", "device-1", control(), true);
        assertEquals("strict_mode_not_enabled", result.result);
        assertFalse(result.passed);
        assertTrue(tor.commands.isEmpty());
        verify(device, never()).probe(anyString(), anyString(), any());
        verify(device, never()).teardown();
    }

    @Test
    void noRouteOrLocalSendErrorCannotCountAsValidBlockedEvidence() {
        TorStrictAbortVerifierTest.FakeControl torControl =
                new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService.ProbeOutcome blockedNoRoute = outcome(true, null, false);
        for (TorProbeRow row : blockedNoRoute.rows) {
            row.outcome = "blocked";
            row.reason = "no_route";
        }
        TorProbeExecution.StrictAbortOutcome blocked = new TorStrictAbortVerifier(torControl,
                blockedPathProbe(), null, null, mockDevice(blockedNoRoute), 10_000L)
                .verify("run-no-route", "device-1", control(), true);
        assertFalse(blocked.passed);
        assertEquals("failed", blocked.result);
        assertEquals("probe_incomplete", blocked.reason);
        assertFalse(TorStrictAbortVerifier.isObservedBlockedDeviceRow(blockedNoRoute.rows.get(0)));

        TorStrictAbortVerifierTest.FakeControl secondControl =
                new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService.ProbeOutcome failedNoRoute = outcome(true, null, false);
        failedNoRoute.rows.get(0).outcome = "failed";
        failedNoRoute.rows.get(0).reason = "no_route";
        TorProbeExecution.StrictAbortOutcome failed = new TorStrictAbortVerifier(secondControl,
                blockedPathProbe(), null, null, mockDevice(failedNoRoute), 10_000L)
                .verify("run-failed-route", "device-1", control(), true);
        assertFalse(failed.passed);
        assertEquals("failed", failed.result);
        assertEquals("probe_error", failed.reason);
    }

    @Test
    void endpointResolutionFailureIsPreparedBeforeInterruptAndFailsClosed() {
        TorStrictAbortVerifierTest.FakeControl torControl =
                new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorDeviceLeakProbeService.ProbeOutcome failedOutcome = outcome(true, null, false);
        failedOutcome.rows.get(3).outcome = "failed";
        failedOutcome.rows.get(3).reason = "endpoint_unresolved";
        TorDeviceLeakProbeService device = mock(TorDeviceLeakProbeService.class);
        java.util.concurrent.atomic.AtomicBoolean preparedBeforeTor = new java.util.concurrent.atomic.AtomicBoolean();
        when(device.prepare(anyString(), anyString())).thenAnswer(inv -> {
            assertFalse(torControl.present);
            assertTrue(torControl.commands.isEmpty(),
                    "targets must be prepared before any Tor control command: " + torControl.commands);
            preparedBeforeTor.set(true);
            return null;
        });
        when(device.probe(anyString(), anyString(), any())).thenReturn(failedOutcome);
        TorProbeExecution.StrictAbortOutcome result = new TorStrictAbortVerifier(torControl,
                blockedPathProbe(), null, null, device, 10_000L)
                .verify("run-resolve", "device-1", control(), true);
        assertTrue(preparedBeforeTor.get());
        assertFalse(result.passed);
        assertEquals("failed", result.result);
        assertEquals("probe_error", result.reason);
        assertTrue(torControl.commands.contains("SETCONF DisableNetwork=1"));
        assertFalse(torControl.present);
    }

}
