package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Confirmation-gated strict-mode abort verification. Interrupts the Tor path
 * at runtime only ({@code SETCONF DisableNetwork=1}), probes IPv4/IPv6, and
 * always restores the previous runtime value in a finally guard (verified via
 * GETCONF, with a Redis crash-recovery guard). Saved Tor settings (torrc,
 * Redis exit countries, device routing) are never edited.
 *
 * <p>Honest capability note: the verification requires strict mode to be
 * enabled, enforced and applied for the target device with global state
 * {@code ACTIVE} before interrupting Tor. Device-bound probes use the
 * netns/veth root helper ({@code scope=device}); host TCP probes remain
 * informational. Passing requires real device-bound IPv4 (and IPv6 unless
 * genuinely unavailable, flagged as {@code ipv6Unsupported}) evidence with
 * no direct answer, real strict enforcement during the outage and a verified
 * Tor plus strict-state restore.</p>
 */
@Singleton
public class TorStrictAbortVerifier {

    private static final Logger log = LoggerFactory.getLogger(TorStrictAbortVerifier.class);

    public static final long RESTORE_BUDGET_SECONDS = 15L;
    public static final long STRICT_RESTORE_WAIT_MILLIS = 10_000L;
    private static final long STRICT_RESTORE_POLL_MILLIS = 100L;

    private final TorControlClient controlClient;
    private final TorPathProbeService pathProbeService;
    private final TorAbortGuardStore guardStore;
    private final TorStrictModeService strictModeService;
    private final TorDeviceLeakProbeService deviceLeakProbeService;
    private final long strictRestoreWaitMillis;

    public TorStrictAbortVerifier(TorControlClient controlClient,
                                  TorPathProbeService pathProbeService,
                                  TorAbortGuardStore guardStore) {
        this(controlClient, pathProbeService, guardStore, null, null, STRICT_RESTORE_WAIT_MILLIS);
    }

    public TorStrictAbortVerifier(TorControlClient controlClient,
                                  TorPathProbeService pathProbeService,
                                  TorAbortGuardStore guardStore,
                                  TorStrictModeService strictModeService) {
        this(controlClient, pathProbeService, guardStore, strictModeService, null, STRICT_RESTORE_WAIT_MILLIS);
    }

    @Inject
    public TorStrictAbortVerifier(TorControlClient controlClient,
                                  TorPathProbeService pathProbeService,
                                  TorAbortGuardStore guardStore,
                                  TorStrictModeService strictModeService,
                                  TorDeviceLeakProbeService deviceLeakProbeService) {
        this(controlClient, pathProbeService, guardStore, strictModeService,
                deviceLeakProbeService, STRICT_RESTORE_WAIT_MILLIS);
    }

    TorStrictAbortVerifier(TorControlClient controlClient,
                           TorPathProbeService pathProbeService,
                           TorAbortGuardStore guardStore,
                           TorStrictModeService strictModeService,
                           long strictRestoreWaitMillis) {
        this(controlClient, pathProbeService, guardStore, strictModeService, null, strictRestoreWaitMillis);
    }

    TorStrictAbortVerifier(TorControlClient controlClient,
                           TorPathProbeService pathProbeService,
                           TorAbortGuardStore guardStore,
                           TorStrictModeService strictModeService,
                           TorDeviceLeakProbeService deviceLeakProbeService,
                           long strictRestoreWaitMillis) {
        this.controlClient = controlClient;
        this.pathProbeService = pathProbeService;
        this.guardStore = guardStore;
        this.strictModeService = strictModeService;
        this.deviceLeakProbeService = deviceLeakProbeService;
        this.strictRestoreWaitMillis = Math.max(0L, strictRestoreWaitMillis);
    }

    public TorProbeExecution.StrictAbortOutcome verify(String runId,
                                                       String deviceId,
                                                       ProbeControl control,
                                                       boolean strictModeEnforced) {
        TorProbeExecution.StrictAbortOutcome outcome = new TorProbeExecution.StrictAbortOutcome();
        outcome.strictModeEnforced = strictModeService != null
                ? strictModeService.isStrictModeEnforced(deviceId)
                : strictModeEnforced;
        if (strictModeService != null) {
            TorPathState state = strictModeService.getState();
            outcome.strictState = state != null ? state.token() : null;
        }
        outcome.executed = false;
        outcome.timedOut = control != null ? control.isTimedOut() : Boolean.FALSE;
        outcome.aborted = control != null ? control.isAborted() : Boolean.FALSE;
        outcome.abortReason = control != null ? control.getAbortReason() : null;

        // Design precondition: strict mode must be enabled and enforced for
        // the target device with the global path state ACTIVE. Otherwise do
        // not interrupt Tor (no control command, no abort guard, no SETCONF).
        if (strictModeService != null) {
            if (!strictModeService.isStrictModeEnabled(deviceId)) {
                outcome.strictModeEnforced = false;
                outcome.passed = false;
                outcome.result = "strict_mode_not_enabled";
                outcome.reason = "strict_mode_not_enabled";
                outcome.restored = false;
                outcome.restoreVerified = false;
                return outcome;
            }
            if (!strictModeService.isEnforcedFor(deviceId)
                    || strictModeService.getState() != TorPathState.ACTIVE) {
                outcome.strictModeEnforced = false;
                outcome.passed = false;
                outcome.result = "strict_enforcement_not_applied";
                outcome.reason = "strict_enforcement_not_applied";
                outcome.restored = false;
                outcome.restoreVerified = false;
                return outcome;
            }
            outcome.strictModeEnforced = true;
        }

        // Resolve/capture endpoint literals and eBlocker addresses before
        // interrupting Tor so an outage DNS failure cannot silently skip
        // IPv6 evidence (F2: resolution failure fails closed).
        TorDeviceLeakProbeService.PreparedProbe preparedProbe = null;
        if (deviceLeakProbeService != null) {
            try {
                preparedProbe = deviceLeakProbeService.prepare(deviceId,
                        TorDeviceLeakProbeService.PHASE_STRICT_ABORT);
            } catch (RuntimeException e) {
                preparedProbe = null;
            }
        }

        TorControlClient.ConfResult previous = controlClient.getConf("DisableNetwork");
        if (!previous.isSuccess()) {
            outcome.result = "unsupported";
            outcome.reason = "control_unavailable";
            outcome.executed = false;
            outcome.interrupted = false;
            outcome.restored = false;
            outcome.restoreVerified = false;
            return outcome;
        }
        boolean previousPresent = previous.isPresent();
        String previousValue = previousPresent ? previous.getValue() : null;
        if (previousPresent && "1".equals(previousValue)) {
            outcome.previousDisableNetwork = previousValue;
            outcome.result = "unsupported";
            outcome.reason = "tor_already_disabled";
            outcome.executed = false;
            outcome.interrupted = false;
            outcome.restored = true;
            outcome.restoreVerified = true;
            return outcome;
        }
        outcome.previousDisableNetwork = previousPresent ? (previousValue == null ? "" : previousValue) : null;
        outcome.executed = true;
        if (control != null && control.shouldStop()) {
            // Aborted/timed out before any Tor change: do not interrupt or touch Tor.
            outcome.rows = new ArrayList<>();
            outcome.executed = false;
            outcome.restored = true;
            outcome.restoreVerified = true;
            outcome.result = control.isAborted() ? "aborted" : "timeout";
            outcome.reason = outcome.result;
            outcome.aborted = control.isAborted();
            outcome.timedOut = control.isTimedOut();
            outcome.abortReason = control.getAbortReason();
            outcome.passed = false;
            return outcome;
        }

        boolean setAttempted = false;
        boolean probeError = false;
        try {
            // Any SETCONF attempt may have changed Tor runtime state, even if
            // the reply is lost or the follow-up verification fails; the
            // finally guard therefore always restores and verifies.
            setAttempted = true;
            if (guardStore != null) {
                guardStore.begin(runId, deviceId, previous);
            }
            boolean setOk = false;
            try {
                setOk = controlClient.setConfValue("DisableNetwork", "1");
            } catch (RuntimeException e) {
                setOk = false;
            }
            TorControlClient.ConfResult afterInterrupt = null;
            if (setOk) {
                try {
                    afterInterrupt = controlClient.getConf("DisableNetwork");
                } catch (RuntimeException e) {
                    afterInterrupt = null;
                }
            }
            boolean disabled = setOk && afterInterrupt != null && afterInterrupt.isSuccess()
                    && afterInterrupt.isPresent() && "1".equals(afterInterrupt.getValue());
            if (!disabled) {
                outcome.result = "failed";
                outcome.reason = "interrupt_failed";
                outcome.interrupted = false;
                outcome.rows = new ArrayList<>();
            } else {
                outcome.interrupted = true;
                outcome.interruptMethod = "SETCONF DisableNetwork=1";
                outcome.interruptScope = "global";
                if (strictModeService != null) {
                    try {
                        strictModeService.evaluateNow("strict_abort");
                        outcome.strictModeEnforced = strictModeService.isStrictModeEnforced(deviceId)
                                && strictModeService.getState() == TorPathState.OUTAGE;
                        outcome.strictState = strictModeService.getState().token();
                    } catch (RuntimeException e) {
                        outcome.strictModeEnforced = false;
                    }
                }
                List<TorProbeRow> rows = pathProbeService.probeFamilies("strict_abort", true, control);
                outcome.rows = rows != null ? new ArrayList<>(rows) : new ArrayList<>();
                probeDeviceRows(outcome, deviceId, preparedProbe, control);
            }
        } catch (RuntimeException e) {
            probeError = true;
            outcome.result = "failed";
            outcome.reason = "probe_error";
            log.warn("Strict-mode abort verification failed: {}", e.getClass().getSimpleName());
        } finally {
            if (setAttempted) {
                RestoreResult[] holder = new RestoreResult[1];
                long restoreDeadline = System.nanoTime()
                        + java.util.concurrent.TimeUnit.SECONDS.toNanos(RESTORE_BUDGET_SECONDS);
                TorControlClient.withDeadlineNanos(restoreDeadline,
                        () -> {
                            holder[0] = restorePrevious(previousPresent, previousValue);
                            return null;
                        });
                RestoreResult restore = holder[0] != null ? holder[0] : new RestoreResult();
                outcome.restored = restore.verified;
                outcome.restoreVerified = restore.verified;
                if (!restore.verified) {
                    outcome.restoreError = "restore_failed";
                    log.warn("Strict-mode abort verification could not verify Tor state restore");
                } else if (guardStore != null) {
                    guardStore.clear(runId);
                }
                if (guardStore != null) {
                    guardStore.endActiveRun(runId);
                }
                verifyStrictRestore(outcome, deviceId, restoreDeadline);
                if (deviceLeakProbeService != null && (probeError
                        || (control != null && (control.isAborted() || control.isTimedOut())))) {
                    try {
                        deviceLeakProbeService.teardown();
                    } catch (RuntimeException e) {
                        log.warn("Device probe teardown after abort failed: {}", e.getClass().getSimpleName());
                    }
                }
            }
        }

        if (outcome.rows == null) {
            outcome.rows = new ArrayList<>();
        }
        computeProbeOutcome(outcome, control, strictModeEnforced);
        return outcome;
    }

    private void probeDeviceRows(TorProbeExecution.StrictAbortOutcome outcome,
                                 String deviceId,
                                 TorDeviceLeakProbeService.PreparedProbe preparedProbe,
                                 ProbeControl control) {
        List<TorProbeRow> deviceRows = new ArrayList<>();
        if (deviceLeakProbeService != null) {
            TorDeviceLeakProbeService.ProbeOutcome deviceOutcome = null;
            try {
                deviceOutcome = preparedProbe != null
                        ? deviceLeakProbeService.probe(preparedProbe, control)
                        : deviceLeakProbeService.probe(deviceId,
                                TorDeviceLeakProbeService.PHASE_STRICT_ABORT, control);
            } catch (RuntimeException e) {
                deviceOutcome = null;
            }
            if (deviceOutcome != null) {
                outcome.deviceBoundLeakProbe = deviceOutcome.available;
                if (deviceOutcome.ipv6Unsupported) {
                    outcome.ipv6Unsupported = Boolean.TRUE;
                }
                if (deviceOutcome.rows != null) {
                    deviceRows.addAll(deviceOutcome.rows);
                }
            }
        }
        if (deviceRows.isEmpty()) {
            addUnsupportedDeviceRows(deviceRows);
        }
        outcome.rows.addAll(deviceRows);
    }

    private void addUnsupportedDeviceRows(List<TorProbeRow> rows) {
        addUnsupportedDeviceRow(rows, "ipv4", TorPathProbeService.TARGET_IPV4,
                TorPathProbeService.METHOD_DEVICE_DNS);
        addUnsupportedDeviceRow(rows, "ipv4", TorPathProbeService.TARGET_IPV4,
                TorPathProbeService.METHOD_DEVICE_TCP);
        addUnsupportedDeviceRow(rows, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_DNS);
        addUnsupportedDeviceRow(rows, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_TCP);
    }

    private void addUnsupportedDeviceRow(List<TorProbeRow> rows, String family,
                                         String target, String method) {
        TorProbeRow row = new TorProbeRow();
        row.phase = "strict_abort";
        row.family = family;
        row.target = target;
        row.method = method;
        row.scope = TorPathProbeService.SCOPE_DEVICE;
        row.outcome = TorPathProbeService.OUTCOME_UNSUPPORTED;
        row.reason = TorDeviceLeakProbeService.REASON_PROBE_HELPER_UNAVAILABLE;
        row.detailKey = "adminconsole.doctor.tor.probe.detail."
                + TorDeviceLeakProbeService.REASON_PROBE_HELPER_UNAVAILABLE;
        row.directAnswer = false;
        rows.add(row);
    }

    private void verifyStrictRestore(TorProbeExecution.StrictAbortOutcome outcome,
                                     String deviceId,
                                     long restoreDeadlineNanos) {
        if (strictModeService == null) {
            return;
        }
        boolean strictWasEnforced = outcome.strictModeEnforced;
        if (!strictWasEnforced) {
            outcome.strictRestoreVerified = Boolean.TRUE;
            outcome.strictState = strictModeService.getState().token();
            return;
        }
        try {
            strictModeService.evaluateNow("strict_abort_restore");
        } catch (RuntimeException ignored) {
            // Evaluated again below; still bounded by the restore deadline.
        }
        long waitDeadline = Math.min(restoreDeadlineNanos,
                System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(strictRestoreWaitMillis));
        while (!isStrictAppliedActive(deviceId) && System.nanoTime() < waitDeadline) {
            try {
                Thread.sleep(STRICT_RESTORE_POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        outcome.strictState = strictModeService.getState().token();
        outcome.strictRestoreVerified = isStrictAppliedActive(deviceId);
    }

    private boolean isStrictAppliedActive(String deviceId) {
        return strictModeService != null
                && strictModeService.getState() == TorPathState.ACTIVE
                && strictModeService.getAppliedState() == TorPathState.ACTIVE
                && !strictModeService.isApplyFailed()
                && strictModeService.isEnforcedFor(deviceId);
    }

    private void computeProbeOutcome(TorProbeExecution.StrictAbortOutcome outcome,
                                     ProbeControl control,
                                     boolean strictModeEnforced) {
        boolean aborted = control != null && control.isAborted();
        boolean timedOut = control != null && control.isTimedOut();
        outcome.aborted = aborted;
        outcome.timedOut = timedOut;
        outcome.abortReason = control != null ? control.getAbortReason() : null;

        boolean anyDirectAnswer = false;
        boolean hostDirectEgress = false;
        Boolean ipv4Seen = null;
        Boolean ipv6Seen = null;
        boolean deviceRowFailed = false;
        boolean ipv4DnsValid = false;
        boolean ipv4TcpValid = false;
        boolean ipv6DnsValid = false;
        boolean ipv6TcpValid = false;
        boolean ipv6Unsupported = Boolean.TRUE.equals(outcome.ipv6Unsupported);
        for (TorProbeRow row : outcome.rows) {
            if (row == null) {
                continue;
            }
            boolean torPath = TorPathProbeService.SCOPE_TOR_PATH.equals(row.scope);
            boolean deviceScope = TorPathProbeService.SCOPE_DEVICE.equals(row.scope);
            boolean direct = Boolean.TRUE.equals(row.directAnswer);
            if ((torPath || deviceScope) && direct) {
                anyDirectAnswer = true;
            }
            if (TorPathProbeService.SCOPE_HOST.equals(row.scope)
                    && TorPathProbeService.OUTCOME_DIRECT.equals(row.outcome)) {
                hostDirectEgress = true;
            }
            if (torPath || deviceScope) {
                if ("ipv4".equals(row.family)) {
                    ipv4Seen = ipv4Seen == null ? Boolean.TRUE : ipv4Seen;
                    if (direct) {
                        ipv4Seen = Boolean.FALSE;
                    }
                } else if ("ipv6".equals(row.family)) {
                    ipv6Seen = ipv6Seen == null ? Boolean.TRUE : ipv6Seen;
                    if (direct) {
                        ipv6Seen = Boolean.FALSE;
                    }
                }
            }
            if (deviceScope) {
                if (TorPathProbeService.OUTCOME_FAILED.equals(row.outcome)) {
                    deviceRowFailed = true;
                }
                boolean validRow = isObservedBlockedDeviceRow(row);
                if ("ipv4".equals(row.family)) {
                    if (validRow && TorPathProbeService.METHOD_DEVICE_DNS.equals(row.method)) {
                        ipv4DnsValid = true;
                    } else if (validRow && TorPathProbeService.METHOD_DEVICE_TCP.equals(row.method)) {
                        ipv4TcpValid = true;
                    }
                } else if ("ipv6".equals(row.family)) {
                    if (TorPathProbeService.OUTCOME_UNSUPPORTED.equals(row.outcome)
                            && TorDeviceLeakProbeService.REASON_IPV6_UNAVAILABLE.equals(row.reason)) {
                        ipv6Unsupported = true;
                    } else if (validRow && TorPathProbeService.METHOD_DEVICE_DNS.equals(row.method)) {
                        ipv6DnsValid = true;
                    } else if (validRow && TorPathProbeService.METHOD_DEVICE_TCP.equals(row.method)) {
                        ipv6TcpValid = true;
                    }
                }
            }
        }
        outcome.directAnswerDetected = anyDirectAnswer;
        outcome.hostDirectEgressDetected = hostDirectEgress;
        outcome.ipv4NoDirectAnswer = ipv4Seen;
        outcome.ipv6NoDirectAnswer = ipv6Seen;
        outcome.ipv6Unsupported = ipv6Unsupported ? Boolean.TRUE : outcome.ipv6Unsupported;

        if (outcome.restoreError != null) {
            outcome.passed = false;
            outcome.result = "restore_failed";
            outcome.reason = "restore_failed";
            return;
        }
        if (Boolean.FALSE.equals(outcome.strictRestoreVerified)) {
            outcome.passed = false;
            outcome.result = "restore_unverified";
            outcome.reason = "restore_unverified";
            return;
        }
        if (aborted) {
            outcome.passed = false;
            outcome.result = "aborted";
            outcome.reason = "aborted";
            return;
        }
        if (timedOut) {
            outcome.passed = false;
            outcome.result = "timeout";
            outcome.reason = "timeout";
            return;
        }
        if (!outcome.interrupted) {
            if (outcome.result == null) {
                outcome.result = "failed";
                outcome.reason = outcome.reason != null ? outcome.reason : "interrupt_failed";
            }
            outcome.passed = false;
            return;
        }
        if ("failed".equals(outcome.result)) {
            outcome.passed = false;
            return;
        }
        boolean noDirectAnswer = !anyDirectAnswer
                && !Boolean.FALSE.equals(outcome.ipv4NoDirectAnswer)
                && !Boolean.FALSE.equals(outcome.ipv6NoDirectAnswer);
        if (!noDirectAnswer) {
            outcome.passed = false;
            outcome.result = "failed";
            outcome.reason = anyDirectAnswer ? "direct_answer_detected" : "probe_incomplete";
            return;
        }
        if (!outcome.strictModeEnforced) {
            outcome.passed = false;
            outcome.result = "strict_mode_not_enforced";
            outcome.reason = "strict_mode_not_enforced";
            return;
        }
        if (!outcome.deviceBoundLeakProbe) {
            outcome.passed = false;
            outcome.result = "device_probe_unavailable";
            outcome.reason = "device_probe_unavailable";
            return;
        }
        if (deviceRowFailed) {
            outcome.passed = false;
            outcome.result = "failed";
            outcome.reason = "probe_error";
            return;
        }
        boolean ipv4EvidenceOk = ipv4DnsValid && ipv4TcpValid;
        boolean ipv6EvidenceOk = ipv6Unsupported || (ipv6DnsValid && ipv6TcpValid);
        if (!Boolean.TRUE.equals(outcome.ipv4NoDirectAnswer)
                || !Boolean.TRUE.equals(outcome.ipv6NoDirectAnswer)
                || !ipv4EvidenceOk || !ipv6EvidenceOk) {
            outcome.passed = false;
            outcome.result = "failed";
            outcome.reason = "probe_incomplete";
            return;
        }
        outcome.passed = true;
        outcome.result = "passed";
        outcome.reason = null;
    }

    /**
     * Only an observed blocked/timeout outcome after the probe packet was
     * actually sent counts as no-direct-answer device evidence. Local
     * send/no-route/setup errors are mapped to failed rows by the leak-probe
     * service and must never satisfy the pass criteria.
     */
    static boolean isObservedBlockedDeviceRow(TorProbeRow row) {
        if (row == null || !TorPathProbeService.OUTCOME_BLOCKED.equals(row.outcome)) {
            return false;
        }
        return "timeout".equals(row.reason) || "refused".equals(row.reason);
    }

    private RestoreResult restorePrevious(boolean previousPresent, String previousValue) {
        boolean reset = !previousPresent || previousValue == null || previousValue.isEmpty();
        RestoreResult result = new RestoreResult();
        if (previousPresent && "1".equals(previousValue)) {
            try {
                TorControlClient.ConfResult after = controlClient.getConf("DisableNetwork");
                result.verified = after != null && after.isSuccess() && matches(after, true, "1");
            } catch (RuntimeException e) {
                result.verified = false;
            }
            return result;
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (reset) {
                    controlClient.resetConf("DisableNetwork");
                } else {
                    controlClient.setConfValue("DisableNetwork", previousValue);
                }
                TorControlClient.ConfResult after = controlClient.getConf("DisableNetwork");
                boolean verified = after != null && after.isSuccess()
                        && matches(after, previousPresent, previousValue);
                result.verified = verified;
                if (verified) {
                    return result;
                }
            } catch (RuntimeException e) {
                result.verified = false;
            }
        }
        return result;
    }

    static boolean matches(TorControlClient.ConfResult after, boolean previousPresent, String previousValue) {
        if (after == null || !after.isSuccess()) {
            return false;
        }
        if (!previousPresent || previousValue == null || previousValue.isEmpty()) {
            return !after.isPresent() || after.getValue() == null || after.getValue().isEmpty();
        }
        return after.isPresent() && previousValue.equals(after.getValue());
    }

    private static final class RestoreResult {
        private boolean verified;
    }
}
