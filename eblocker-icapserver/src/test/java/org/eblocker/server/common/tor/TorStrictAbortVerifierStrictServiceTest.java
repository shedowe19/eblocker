package org.eblocker.server.common.tor;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TorStrictAbortVerifierStrictServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private TorPathProbeService blockedProbeService(Clock clock) {
        return new TorPathProbeService((name, type, timeout) -> "error: timeout",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 200, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private TorPathProbeService directProbeService(Clock clock) {
        return new TorPathProbeService((name, type, timeout) -> "1.0.0.0 60 IN A 192.0.2.1\n",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(true, "direct", null),
                () -> true, 200, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private ProbeControl control(Clock clock) {
        return new ProbeControl(clock, clock.millis() + 30_000);
    }

    private TorStrictModeService strictService(AtomicReference<TorPathState> state,
                                               AtomicBoolean enforced,
                                               TorPathState probeState,
                                               TorPathState restoreState) {
        TorStrictModeService service = mock(TorStrictModeService.class);
        when(service.getState()).thenAnswer(inv -> state.get());
        when(service.getAppliedState()).thenAnswer(inv -> state.get());
        when(service.isStrictModeEnforced(anyString())).thenAnswer(inv -> enforced.get() && state.get() != TorPathState.UNKNOWN);
        doAnswer(inv -> {
            String trigger = inv.getArgument(0);
            if ("strict_abort_restore".equals(trigger)) {
                state.set(restoreState);
            } else if ("strict_abort".equals(trigger)) {
                state.set(probeState);
            }
            return null;
        }).when(service).evaluateNow(anyString());
        return service;
    }

    @Test
    void notEnabledAndPendingReportStrictModeNotEnforcedHonestly() {
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorStrictModeService notEnabled = strictService(new AtomicReference<>(TorPathState.ACTIVE),
                new AtomicBoolean(false), TorPathState.ACTIVE, TorPathState.ACTIVE);
        TorProbeExecution.StrictAbortOutcome notEnabledOutcome = new TorStrictAbortVerifier(
                control, blockedProbeService(CLOCK), null, notEnabled).verify("run-1", "device-1", control(CLOCK), true);
        assertTrue(notEnabledOutcome.interrupted);
        assertTrue(notEnabledOutcome.restored);
        assertTrue(notEnabledOutcome.restoreVerified);
        assertFalse(notEnabledOutcome.strictModeEnforced);
        assertEquals("strict_mode_not_enforced", notEnabledOutcome.result);
        assertFalse(notEnabledOutcome.passed);
        assertTrue(notEnabledOutcome.strictRestoreVerified);
        assertFalse(control.present);

        TorStrictAbortVerifierTest.FakeControl pendingControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorStrictModeService pending = strictService(new AtomicReference<>(TorPathState.ACTIVE),
                new AtomicBoolean(false), TorPathState.ACTIVE, TorPathState.ACTIVE);
        TorProbeExecution.StrictAbortOutcome pendingOutcome = new TorStrictAbortVerifier(
                pendingControl, blockedProbeService(CLOCK), null, pending).verify("run-p", "device-1", control(CLOCK), false);
        assertTrue(pendingOutcome.restored);
        assertFalse(pendingOutcome.strictModeEnforced);
        assertEquals("strict_mode_not_enforced", pendingOutcome.result);
        assertFalse(pendingOutcome.passed);
    }

    @Test
    void passesOnlyWhenServiceReportsEnabledAndEnforcedDuringOutage() {
        AtomicReference<TorPathState> state = new AtomicReference<>(TorPathState.ACTIVE);
        TorStrictModeService strict = strictService(state, new AtomicBoolean(true),
                TorPathState.OUTAGE, TorPathState.ACTIVE);
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);

        TorProbeExecution.StrictAbortOutcome outcome = new TorStrictAbortVerifier(control,
                blockedProbeService(CLOCK), null, strict).verify("run-ok", "device-1", control(CLOCK), true);
        assertTrue(outcome.passed);
        assertEquals("passed", outcome.result);
        assertTrue(outcome.strictModeEnforced);
        assertTrue(outcome.interrupted);
        assertTrue(outcome.restored);
        assertTrue(outcome.restoreVerified);
        assertTrue(outcome.strictRestoreVerified);
        assertEquals("active", outcome.strictState);
        assertTrue(outcome.strictRestoreVerified);
        assertFalse(control.present);
        Mockito.verify(strict).evaluateNow("strict_abort");
        Mockito.verify(strict).evaluateNow("strict_abort_restore");
    }

    @Test
    void directAnswerFailsEvenWhenStrictModeEnforced() {
        AtomicReference<TorPathState> state = new AtomicReference<>(TorPathState.ACTIVE);
        TorStrictModeService strict = strictService(state, new AtomicBoolean(true),
                TorPathState.OUTAGE, TorPathState.ACTIVE);
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);

        TorProbeExecution.StrictAbortOutcome outcome = new TorStrictAbortVerifier(control,
                directProbeService(CLOCK), null, strict).verify("run-direct", "device-1", control(CLOCK), true);
        assertFalse(outcome.passed);
        assertEquals("failed", outcome.result);
        assertEquals("direct_answer_detected", outcome.reason);
        assertTrue(outcome.strictModeEnforced);
        assertTrue(outcome.restored);
        assertTrue(outcome.restoreVerified);
    }

    @Test
    void restoreFailedAndUnverifiedAreDistinctHonestResults() {
        AtomicReference<TorPathState> state = new AtomicReference<>(TorPathState.ACTIVE);
        TorStrictModeService strict = strictService(state, new AtomicBoolean(true),
                TorPathState.OUTAGE, TorPathState.ACTIVE);
        TorStrictAbortVerifierTest.FakeControl failingRestore = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        failingRestore.failRestore = true;
        TorProbeExecution.StrictAbortOutcome failed = new TorStrictAbortVerifier(failingRestore,
                blockedProbeService(CLOCK), null, strict).verify("run-rf", "device-1", control(CLOCK), true);
        assertFalse(failed.passed);
        assertEquals("restore_failed", failed.restoreError);
        assertEquals("restore_failed", failed.result);
        assertFalse(failed.restored);

        AtomicReference<TorPathState> stuckState = new AtomicReference<>(TorPathState.ACTIVE);
        TorStrictModeService stuck = strictService(stuckState, new AtomicBoolean(true),
                TorPathState.OUTAGE, TorPathState.OUTAGE);
        TorStrictAbortVerifierTest.FakeControl restoredControl = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        TorProbeExecution.StrictAbortOutcome unverified = new TorStrictAbortVerifier(restoredControl,
                blockedProbeService(CLOCK), null, stuck, 40L).verify("run-ru", "device-1", control(CLOCK), true);
        assertTrue(unverified.restored);
        assertTrue(unverified.restoreVerified);
        assertFalse(unverified.passed);
        assertEquals(Boolean.FALSE, unverified.strictRestoreVerified);
        assertEquals("restore_unverified", unverified.result);
        assertEquals("outage", unverified.strictState);
        assertFalse(restoredControl.present);
    }

    @Test
    void abortAndTimeoutStillRestoreTorAndStrictState() {
        AtomicReference<TorPathState> state = new AtomicReference<>(TorPathState.ACTIVE);
        TorStrictModeService strict = strictService(state, new AtomicBoolean(true),
                TorPathState.OUTAGE, TorPathState.ACTIVE);
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        ProbeControl probe = control(CLOCK);
        probe.requestAbort("cancel");
        TorProbeExecution.StrictAbortOutcome aborted = new TorStrictAbortVerifier(control,
                blockedProbeService(CLOCK), null, strict).verify("run-abort", "device-1", probe, true);
        assertEquals("aborted", aborted.result);
        assertFalse(aborted.passed);
        assertFalse(control.present);
        assertTrue(aborted.restored);
        assertTrue(aborted.restoreVerified);
        assertEquals("active", aborted.strictState);
    }
}
