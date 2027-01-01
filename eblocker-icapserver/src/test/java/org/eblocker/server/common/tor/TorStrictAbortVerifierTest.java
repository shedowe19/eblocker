package org.eblocker.server.common.tor;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorStrictAbortVerifierTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private TorPathProbeService pathProbeService(TorPathProbeService.DnsProbe dns,
                                                 TorPathProbeService.TcpProbe tcp,
                                                 Clock clock) {
        return new TorPathProbeService(dns, tcp, () -> true, 200, clock,
                "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private TorPathProbeService blockedProbeService(Clock clock) {
        return pathProbeService((name, type, timeout) -> "error: timeout",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                clock);
    }

    private TorDeviceLeakProbeService blockedDeviceProbe(Clock clock) {
        TorDeviceLeakProbeService probe = mock(TorDeviceLeakProbeService.class);
        TorDeviceLeakProbeService.ProbeOutcome outcome = new TorDeviceLeakProbeService.ProbeOutcome();
        outcome.available = true;
        for (String family : new String[]{"ipv4", "ipv6"}) {
            for (String method : new String[]{"device_dns", "device_tcp"}) {
                TorProbeRow row = new TorProbeRow();
                row.phase = "strict_abort";
                row.family = family;
                row.target = "ipv4".equals(family) ? "ipv4.eblocker.org" : "ipv6.eblocker.org";
                row.method = method;
                row.scope = "device";
                row.outcome = "blocked";
                row.reason = "timeout";
                row.directAnswer = false;
                row.at = clock.instant().toString();
                outcome.rows.add(row);
            }
        }
        outcome.ipv6Unsupported = false;
        when(probe.probe(anyString(), anyString(), any())).thenReturn(outcome);
        return probe;
    }

    private ProbeControl control(Clock clock) {
        return new ProbeControl(clock, clock.millis() + 30_000);
    }

    @Test
    void interruptsRestoresAndPassesOnlyWhenStrictModeEnforcedAndNoDirectAnswer() {
        FakeControl control = new FakeControl(CLOCK);
        TorAbortGuardStore guard = mock(TorAbortGuardStore.class);
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(control, blockedProbeService(CLOCK),
                guard, null, blockedDeviceProbe(CLOCK), 10_000L);
        ProbeControl probeControl = control(CLOCK);

        TorProbeExecution.StrictAbortOutcome outcome = verifier.verify("run-1", "device-1", probeControl, true);
        assertTrue(outcome.executed);
        assertTrue(outcome.interrupted);
        assertTrue(outcome.restored);
        assertTrue(outcome.restoreVerified);
        assertNull(outcome.restoreError);
        assertTrue(outcome.passed);
        assertEquals("passed", outcome.result);
        assertEquals("SETCONF DisableNetwork=1", outcome.interruptMethod);
        assertEquals(Boolean.FALSE, outcome.directAnswerDetected);
        assertEquals(Boolean.TRUE, outcome.ipv4NoDirectAnswer);
        assertEquals(Boolean.TRUE, outcome.ipv6NoDirectAnswer);
        assertEquals(8, outcome.rows.size());
        assertTrue(outcome.deviceBoundLeakProbe);
        assertTrue(outcome.rows.stream().anyMatch(r -> "device".equals(r.scope) && "device_dns".equals(r.method)));
        assertTrue(outcome.rows.stream().anyMatch(r -> "device".equals(r.scope) && "device_tcp".equals(r.method)));
        assertEquals("strict_abort", outcome.rows.get(0).phase);
        assertEquals("blocked", outcome.rows.get(0).outcome);
        assertFalse(control.present, "DisableNetwork must be restored to its previous unset state");
        assertEquals(List.of("GETCONF DisableNetwork", "SETCONF DisableNetwork=1", "GETCONF DisableNetwork",
                "RESETCONF DisableNetwork", "GETCONF DisableNetwork"), control.commands);
        verify(guard).begin(eq("run-1"), eq("device-1"), any());
        verify(guard).clear("run-1");
    }

    @Test
    void reportsStrictModeNotEnforcedHonestlyAndStillRestores() {
        FakeControl control = new FakeControl(CLOCK);
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(control, blockedProbeService(CLOCK), null);
        TorProbeExecution.StrictAbortOutcome outcome = verifier.verify("run-1", "device-1", control(CLOCK), false);
        assertTrue(outcome.executed);
        assertTrue(outcome.interrupted);
        assertTrue(outcome.restored);
        assertTrue(outcome.restoreVerified);
        assertFalse(outcome.strictModeEnforced);
        assertFalse(outcome.passed);
        assertEquals("strict_mode_not_enforced", outcome.result);
        assertEquals("strict_mode_not_enforced", outcome.reason);
        assertFalse(control.present);
    }

    @Test
    void restoresAfterTimeoutAbortAndProbeFailure() {
        MutableClock clock = new MutableClock(Instant.parse("2027-01-01T10:00:00Z"));
        FakeControl timeoutControl = new FakeControl(clock);
        TorPathProbeService slowDns = pathProbeService((name, type, timeout) -> {
            clock.advanceMillis(5000);
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"), clock);
        ProbeControl timeoutProbe = new ProbeControl(clock, clock.millis() + 1000);
        TorStrictAbortVerifier timeoutVerifier = new TorStrictAbortVerifier(timeoutControl, slowDns, null);
        TorProbeExecution.StrictAbortOutcome timedOut = timeoutVerifier.verify("run-t", "device-1", timeoutProbe, true);
        assertTrue(timedOut.interrupted);
        assertTrue(timedOut.restored);
        assertTrue(timedOut.restoreVerified);
        assertTrue(timedOut.passed == false);
        assertEquals("timeout", timedOut.result);
        assertEquals(Boolean.TRUE, timedOut.timedOut);
        assertFalse(timeoutControl.present);

        FakeControl abortControl = new FakeControl(CLOCK);
        AtomicReference<ProbeControl> abortRef = new AtomicReference<>();
        TorPathProbeService abortDns = pathProbeService((name, type, timeout) -> {
            abortRef.get().requestAbort("cancel");
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"), CLOCK);
        ProbeControl abortProbe = control(CLOCK);
        abortRef.set(abortProbe);
        TorProbeExecution.StrictAbortOutcome aborted = new TorStrictAbortVerifier(abortControl, abortDns, null)
                .verify("run-a", "device-1", abortProbe, true);
        assertTrue(aborted.interrupted);
        assertTrue(aborted.restored);
        assertTrue(aborted.restoreVerified);
        assertEquals("aborted", aborted.result);
        assertEquals("cancel", aborted.abortReason);
        assertFalse(abortControl.present);

        FakeControl errorControl = new FakeControl(CLOCK);
        TorPathProbeService throwing = mock(TorPathProbeService.class);
        org.mockito.Mockito.when(throwing.probeFamilies(anyString(), org.mockito.ArgumentMatchers.anyBoolean(), any()))
                .thenThrow(new IllegalStateException("probe boom"));
        TorProbeExecution.StrictAbortOutcome failed = new TorStrictAbortVerifier(errorControl, throwing, null)
                .verify("run-e", "device-1", control(CLOCK), true);
        assertTrue(failed.interrupted);
        assertTrue(failed.restored);
        assertTrue(failed.restoreVerified);
        assertFalse(failed.passed);
        assertEquals("failed", failed.result);
        assertEquals("probe_error", failed.reason);
        assertFalse(errorControl.present);
    }

    @Test
    void restoresPreviousZeroValueAndReportsRestoreFailure() {
        FakeControl zeroControl = new FakeControl(CLOCK);
        zeroControl.present = true;
        zeroControl.value = "0";
        TorProbeExecution.StrictAbortOutcome zero = new TorStrictAbortVerifier(zeroControl,
                blockedProbeService(CLOCK), null, null, blockedDeviceProbe(CLOCK), 10_000L)
                .verify("run-z", "device-1", control(CLOCK), true);
        assertEquals("0", zero.previousDisableNetwork);
        assertTrue(zero.restored);
        assertTrue(zero.restoreVerified);
        assertTrue(zero.passed);
        assertEquals("0", zeroControl.value);
        assertTrue(zeroControl.commands.contains("SETCONF DisableNetwork=0"));
        assertFalse(zeroControl.commands.stream().anyMatch(c -> c.equals("RESETCONF DisableNetwork")));

        FakeControl failingControl = new FakeControl(CLOCK);
        failingControl.failRestore = true;
        TorAbortGuardStore guard = mock(TorAbortGuardStore.class);
        TorProbeExecution.StrictAbortOutcome restoreFailed = new TorStrictAbortVerifier(failingControl,
                blockedProbeService(CLOCK), guard).verify("run-f", "device-1", control(CLOCK), true);
        assertTrue(restoreFailed.interrupted);
        assertFalse(restoreFailed.restored);
        assertFalse(restoreFailed.restoreVerified);
        assertEquals("restore_failed", restoreFailed.restoreError);
        assertFalse(restoreFailed.passed);
        assertEquals("restore_failed", restoreFailed.result);
        assertEquals("1", failingControl.value);
        verify(guard, never()).clear(anyString());
    }

    @Test
    void handlesUnavailableControlAlreadyDisabledInterruptFailureAndDirectAnswer() {
        FakeControl unavailable = new FakeControl(CLOCK);
        unavailable.failAll = true;
        TorProbeExecution.StrictAbortOutcome unsupported = new TorStrictAbortVerifier(unavailable, blockedProbeService(CLOCK), null)
                .verify("run-u", "device-1", control(CLOCK), true);
        assertFalse(unsupported.executed);
        assertFalse(unsupported.interrupted);
        assertEquals("unsupported", unsupported.result);
        assertEquals("control_unavailable", unsupported.reason);
        assertTrue(unavailable.commands.size() == 1);

        FakeControl alreadyDisabled = new FakeControl(CLOCK);
        alreadyDisabled.present = true;
        alreadyDisabled.value = "1";
        TorProbeExecution.StrictAbortOutcome disabled = new TorStrictAbortVerifier(alreadyDisabled, blockedProbeService(CLOCK), null)
                .verify("run-d", "device-1", control(CLOCK), true);
        assertFalse(disabled.executed);
        assertFalse(disabled.interrupted);
        assertEquals("unsupported", disabled.result);
        assertEquals("tor_already_disabled", disabled.reason);
        assertFalse(alreadyDisabled.commands.stream().anyMatch(c -> c.startsWith("SETCONF")));

        FakeControl interruptFail = new FakeControl(CLOCK);
        interruptFail.rejectSet = true;
        TorAbortGuardStore interruptGuard = mock(TorAbortGuardStore.class);
        TorProbeExecution.StrictAbortOutcome interruptedFail = new TorStrictAbortVerifier(interruptFail, blockedProbeService(CLOCK), interruptGuard)
                .verify("run-i", "device-1", control(CLOCK), true);
        verify(interruptGuard).clear("run-i");
        assertFalse(interruptedFail.interrupted);
        assertFalse(interruptedFail.passed);
        assertEquals("failed", interruptedFail.result);
        assertEquals("interrupt_failed", interruptedFail.reason);
        assertTrue(interruptedFail.restored);

        FakeControl directControl = new FakeControl(CLOCK);
        TorPathProbeService directAnswer = pathProbeService((name, type, timeout) -> "1.0.0.0 60 IN A 192.0.2.1\n",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(true, "direct", null), CLOCK);
        TorProbeExecution.StrictAbortOutcome leaked = new TorStrictAbortVerifier(directControl, directAnswer, null)
                .verify("run-x", "device-1", control(CLOCK), true);
        assertTrue(leaked.interrupted);
        assertTrue(leaked.restored);
        assertTrue(leaked.restoreVerified);
        assertEquals(Boolean.TRUE, leaked.directAnswerDetected);
        assertEquals(Boolean.FALSE, leaked.ipv4NoDirectAnswer);
        assertEquals(Boolean.FALSE, leaked.ipv6NoDirectAnswer);
        assertEquals(Boolean.TRUE, leaked.hostDirectEgressDetected);
        assertFalse(leaked.passed);
        assertEquals("failed", leaked.result);
        assertEquals("direct_answer_detected", leaked.reason);
        assertFalse(directControl.present);
    }

    @Test
    void abortsBeforeInterruptWithoutTouchingTorOrCreatingGuard() {
        FakeControl control = new FakeControl(CLOCK);
        TorAbortGuardStore guard = mock(TorAbortGuardStore.class);
        ProbeControl probe = control(CLOCK);
        probe.requestAbort("cancel");
        TorProbeExecution.StrictAbortOutcome aborted = new TorStrictAbortVerifier(control, blockedProbeService(CLOCK), guard)
                .verify("run-b", "device-1", probe, true);
        assertFalse(aborted.executed);
        assertFalse(aborted.interrupted);
        assertEquals("aborted", aborted.result);
        assertEquals("cancel", aborted.abortReason);
        assertEquals(List.of("GETCONF DisableNetwork"), control.commands);
        verify(guard, never()).begin(anyString(), anyString(), any());
        verify(guard, never()).clear(anyString());
    }

    @Test
    void setOkButVerificationFailureStillRestoresAndVerifiesBeforeClearingGuard() {
        FakeControl control = new FakeControl(CLOCK);
        control.failVerificationAfterSet = true;
        TorAbortGuardStore guard = mock(TorAbortGuardStore.class);
        TorProbeExecution.StrictAbortOutcome outcome = new TorStrictAbortVerifier(control, blockedProbeService(CLOCK), guard)
                .verify("run-vf", "device-1", control(CLOCK), true);
        assertTrue(outcome.executed);
        assertFalse(outcome.interrupted);
        assertEquals("failed", outcome.result);
        assertEquals("interrupt_failed", outcome.reason);
        assertTrue(outcome.restored, "restore must be performed after SETCONF even when verification fails");
        assertTrue(outcome.restoreVerified);
        assertNull(outcome.restoreError);
        assertFalse(control.present, "DisableNetwork must not remain enabled");
        assertTrue(control.commands.contains("RESETCONF DisableNetwork"));
        verify(guard).begin(eq("run-vf"), eq("device-1"), any());
        verify(guard).clear("run-vf");
    }

    @Test
    void lostSetConfReplyThatAppliedStillRestoresBeforeClearingGuard() {
        FakeControl control = new FakeControl(CLOCK);
        control.loseSetReplyButApply = true;
        TorAbortGuardStore guard = mock(TorAbortGuardStore.class);
        TorProbeExecution.StrictAbortOutcome outcome = new TorStrictAbortVerifier(control, blockedProbeService(CLOCK), guard)
                .verify("run-lost", "device-1", control(CLOCK), true);
        assertTrue(outcome.executed);
        assertFalse(outcome.interrupted);
        assertEquals("failed", outcome.result);
        assertEquals("interrupt_failed", outcome.reason);
        assertTrue(outcome.restored);
        assertTrue(outcome.restoreVerified);
        assertFalse(control.present, "reply-lost SETCONF may have applied and must be restored");
        assertTrue(control.commands.contains("RESETCONF DisableNetwork"));
        verify(guard).clear("run-lost");
    }

    @Test
    void restoreFailureAfterAmbiguousSetKeepsGuardAndNeverReportsRestored() {
        FakeControl control = new FakeControl(CLOCK);
        control.failVerificationAfterSet = true;
        control.failRestore = true;
        TorAbortGuardStore guard = mock(TorAbortGuardStore.class);
        TorProbeExecution.StrictAbortOutcome outcome = new TorStrictAbortVerifier(control, blockedProbeService(CLOCK), guard)
                .verify("run-amb", "device-1", control(CLOCK), true);
        assertFalse(outcome.restored);
        assertFalse(outcome.restoreVerified);
        assertEquals("restore_failed", outcome.restoreError);
        assertEquals("restore_failed", outcome.result);
        assertFalse(outcome.passed);
        verify(guard, never()).clear(anyString());
    }

    static final class FakeControl extends TorControlClient {
        boolean present;
        String value;
        boolean failAll;
        boolean failRestore;
        boolean rejectSet;
        boolean failVerificationAfterSet;
        boolean loseSetReplyButApply;
        int failNextGetConf;
        final List<String> commands = new ArrayList<>();

        FakeControl(Clock clock) {
            super("127.0.0.1", 1, "missing-cookie", clock, 100, 100, 1024, 10);
        }

        @Override
        public ConfResult getConf(String key) {
            commands.add("GETCONF " + key);
            if (failAll) {
                return new ConfResult(false, false, null);
            }
            if (failNextGetConf > 0) {
                failNextGetConf--;
                return new ConfResult(false, false, null);
            }
            return new ConfResult(true, present, value);
        }

        @Override
        public boolean setConfValue(String key, String value) {
            commands.add("SETCONF " + key + "=" + value);
            if ("DisableNetwork".equals(key) && "0".equals(value) && failRestore) {
                return false;
            }
            if ("DisableNetwork".equals(key) && "1".equals(value) && rejectSet) {
                return false;
            }
            this.present = true;
            this.value = value;
            if ("DisableNetwork".equals(key) && "1".equals(value)) {
                if (failVerificationAfterSet) {
                    failNextGetConf = 1;
                }
                if (loseSetReplyButApply) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public boolean resetConf(String... keys) {
            commands.add("RESETCONF " + String.join(" ", keys));
            if (failRestore) {
                return false;
            }
            present = false;
            value = null;
            return true;
        }
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advanceMillis(long millis) {
            now = now.plusMillis(millis);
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
            return now;
        }
    }
}
