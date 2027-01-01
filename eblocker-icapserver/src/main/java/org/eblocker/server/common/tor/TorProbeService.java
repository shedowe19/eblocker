package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeviceService;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Executes a bounded TOR_PROBE run (path check or confirmation-gated strict
 * mode abort check) and converts its typed execution into the DiagnosticRun
 * result map. No results are fabricated: unsupported/unavailable capabilities
 * are reported explicitly. The strict-mode abort check is executed through
 * {@link TorStrictAbortVerifier}, which restores runtime Tor state in a
 * finally guard and never edits saved Tor settings.
 */
@Singleton
public class TorProbeService {

    public static final String MODE_PATH = "path";
    public static final String MODE_STRICT_ABORT = "strict-abort";

    public static final String LINK_DOCTOR_TOR_PREFIX = "/settings/#!/doctor?tab=tor&deviceId=";

    private final TorStatusService statusService;
    private final TorPathProbeService pathProbeService;
    private final TorStrictAbortVerifier abortVerifier;
    private final TorProbeHistory probeHistory;
    private final DeviceService deviceService;
    private final Clock clock;
    private final TorStrictModeService strictModeService;
    private final TorDeviceLeakProbeService deviceLeakProbeService;
    private final TorTcpEgressProbeService tcpEgressProbeService;

    public TorProbeService(TorStatusService statusService,
                           TorPathProbeService pathProbeService,
                           TorStrictAbortVerifier abortVerifier,
                           TorProbeHistory probeHistory,
                           DeviceService deviceService,
                           Clock clock) {
        this(statusService, pathProbeService, abortVerifier, probeHistory, deviceService, clock,
                null, null, null);
    }

    public TorProbeService(TorStatusService statusService,
                           TorPathProbeService pathProbeService,
                           TorStrictAbortVerifier abortVerifier,
                           TorProbeHistory probeHistory,
                           DeviceService deviceService,
                           Clock clock,
                           TorStrictModeService strictModeService) {
        this(statusService, pathProbeService, abortVerifier, probeHistory, deviceService, clock,
                strictModeService, null, null);
    }

    public TorProbeService(TorStatusService statusService,
                           TorPathProbeService pathProbeService,
                           TorStrictAbortVerifier abortVerifier,
                           TorProbeHistory probeHistory,
                           DeviceService deviceService,
                           Clock clock,
                           TorStrictModeService strictModeService,
                           TorDeviceLeakProbeService deviceLeakProbeService) {
        this(statusService, pathProbeService, abortVerifier, probeHistory, deviceService, clock,
                strictModeService, deviceLeakProbeService, null);
    }

    @Inject
    public TorProbeService(TorStatusService statusService,
                           TorPathProbeService pathProbeService,
                           TorStrictAbortVerifier abortVerifier,
                           TorProbeHistory probeHistory,
                           DeviceService deviceService,
                           Clock clock,
                           TorStrictModeService strictModeService,
                           TorDeviceLeakProbeService deviceLeakProbeService,
                           TorTcpEgressProbeService tcpEgressProbeService) {
        this.statusService = statusService;
        this.pathProbeService = pathProbeService;
        this.abortVerifier = abortVerifier;
        this.probeHistory = probeHistory;
        this.deviceService = deviceService;
        this.clock = clock;
        this.strictModeService = strictModeService;
        this.deviceLeakProbeService = deviceLeakProbeService;
        this.tcpEgressProbeService = tcpEgressProbeService;
    }

    public static String normalizeMode(String mode) {
        if (mode == null || mode.trim().isEmpty()) {
            return MODE_PATH;
        }
        String normalized = mode.trim().toLowerCase(Locale.ROOT);
        return MODE_STRICT_ABORT.equals(normalized) ? MODE_STRICT_ABORT : MODE_PATH;
    }

    public TorProbeExecution run(String runId,
                                 String deviceId,
                                 String mode,
                                 ProbeControl control) {
        TorProbeExecution execution = new TorProbeExecution();
        String effectiveMode = normalizeMode(mode);
        execution.mode = effectiveMode;
        execution.deviceId = deviceId;
        Instant started = clock.instant();
        execution.startedAt = started.toString();
        execution.notes = new ArrayList<>();
        execution.notes.add("tls_quic_bypass_not_inspected");
        execution.notes.add("ipv6_not_carried_by_tor");
        execution.notes.add("probes_host_scope_only");
        execution.notes.add("device_bound_probe_unavailable");
        if (strictModeService != null) {
            execution.notes.add("strict_mode_enforced");
        } else {
            execution.notes.add("strict_mode_enforcement_deferred");
        }

        if (deviceLeakProbeService != null) {
            // Lazy helper setup+self-test runs inside the developer-gated
            // TOR_PROBE so status capabilities below reflect real readiness.
            try {
                deviceLeakProbeService.ensureReady();
            } catch (RuntimeException e) {
                // capability stays false honestly
            }
        }
        Device device = deviceService != null && deviceId != null ? deviceService.getDeviceById(deviceId) : null;
        TorStatusResponse status;
        try {
            status = statusService != null ? statusService.getStatus(deviceId) : null;
        } catch (RuntimeException e) {
            status = null;
        }
        if (status != null) {
            execution.strictMode = status.strictMode;
            execution.capabilities = status.capabilities;
            execution.latency = status.latency != null ? status.latency : new TorStatusResponse.Latency();
            if (status.device != null) {
                execution.deviceUsesTor = status.device.usesTor;
                execution.deviceState = status.device.state;
            }
            if (status.notes != null && !status.notes.isEmpty()) {
                execution.notes = new ArrayList<>(status.notes);
            }
            if (deviceLeakProbeService != null) {
                boolean deviceAvailable = deviceLeakProbeService.isAvailable();
                execution.capabilities.deviceBoundLeakProbe = deviceAvailable;
                if (deviceAvailable) {
                    execution.notes.remove("probes_host_scope_only");
                    execution.notes.remove("device_bound_probe_unavailable");
                } else if (!execution.notes.contains("device_bound_probe_unavailable")) {
                    if (!execution.notes.contains("probes_host_scope_only")) {
                        execution.notes.add("probes_host_scope_only");
                    }
                    execution.notes.add("device_bound_probe_unavailable");
                }
            }
            if (tcpEgressProbeService != null) {
                execution.capabilities.torTcpEgressProbe = tcpEgressProbeService.isAvailable();
            }
        } else {
            execution.capabilities.pathProbe = true;
            execution.capabilities.strictAbortProbe = true;
            execution.capabilities.localGeoIp = false;
            execution.capabilities.controlProtocol = true;
            boolean deviceAvailable = deviceLeakProbeService != null && deviceLeakProbeService.isAvailable();
            execution.capabilities.deviceBoundLeakProbe = deviceAvailable;
            execution.capabilities.torTcpEgressProbe = tcpEgressProbeService != null
                    && tcpEgressProbeService.isAvailable();
            execution.capabilities.strictModeEnforcement = strictModeService != null;
            if (deviceAvailable) {
                execution.notes.remove("probes_host_scope_only");
                execution.notes.remove("device_bound_probe_unavailable");
            }
        }
        if (device != null) {
            boolean usesTor = device.isEnabled() && device.isUseAnonymizationService() && device.isRoutedThroughTor();
            execution.deviceUsesTor = usesTor;
            execution.deviceState = !device.isEnabled() ? "device_disabled"
                    : !device.isUseAnonymizationService() ? "tor_disabled"
                    : !device.isRoutedThroughTor() ? "not_routed" : "routed";
        }
        if (device != null && Boolean.FALSE.equals(execution.deviceUsesTor)
                && !execution.notes.contains("device_not_using_tor")) {
            execution.notes.add("device_not_using_tor");
        }
        if (device == null) {
            execution.error = "device_unavailable";
            execution.aborted = control != null && control.isAborted();
            execution.abortReason = control != null ? control.getAbortReason() : null;
            execution.timedOut = control != null && control.isTimedOut();
            execution.finishedAt = clock.instant().toString();
            execution.durationMs = Math.max(0L, clock.millis() - started.toEpochMilli());
            execution.torEventDecision = "probe_device_unavailable";
            return execution;
        }

        if (MODE_STRICT_ABORT.equals(effectiveMode)) {
            if (!execution.notes.contains("strict_abort_interrupts_tor_globally")) {
                execution.notes.add("strict_abort_interrupts_tor_globally");
            }
            boolean enforced = strictModeService != null
                    ? strictModeService.isStrictModeEnforced(deviceId)
                    : execution.strictMode != null && execution.strictMode.enforced && execution.strictMode.supported;
            TorProbeExecution.StrictAbortOutcome outcome = abortVerifier != null
                    ? abortVerifier.verify(runId, deviceId, control, enforced)
                    : null;
            execution.strictAbort = outcome;
            if (outcome != null) {
                execution.rows = outcome.rows != null ? new ArrayList<>(outcome.rows) : new ArrayList<>();
                execution.aborted = Boolean.TRUE.equals(outcome.aborted);
                execution.abortReason = outcome.abortReason;
                execution.timedOut = Boolean.TRUE.equals(outcome.timedOut);
                execution.torEventDecision = "strict_abort_" + safeToken(outcome.result);
                execution.torEventLatencyMs = null;
            } else {
                execution.error = "strict_abort_unavailable";
                execution.torEventDecision = "strict_abort_unavailable";
            }
        } else {
            List<TorProbeRow> rows = pathProbeService != null
                    ? pathProbeService.probeFamilies("path", false, control) : new ArrayList<>();
            execution.rows = rows != null ? rows : new ArrayList<>();
            execution.aborted = control != null && control.isAborted();
            execution.abortReason = control != null ? control.getAbortReason() : null;
            execution.timedOut = control != null && control.isTimedOut();
            applyLatency(execution, deviceId, runId);
            execution.torEventDecision = buildPathEventDecision(execution.rows);
            execution.torEventLatencyMs = execution.latency != null && execution.latency.lastProbe != null
                    ? execution.latency.lastProbe.latencyMs : null;
        }
        execution.finishedAt = clock.instant().toString();
        execution.durationMs = Math.max(0L, clock.millis() - started.toEpochMilli());
        if (statusService != null) {
            statusService.invalidate(deviceId);
        }
        return execution;
    }

    private void applyLatency(TorProbeExecution execution, String deviceId, String runId) {
        TorProbeRow chosen = null;
        for (TorProbeRow row : execution.rows) {
            if (row == null) {
                continue;
            }
            if ("ipv4".equals(row.family) && TorPathProbeService.METHOD_TOR_DNS.equals(row.method)) {
                chosen = row;
                break;
            }
        }
        if (chosen == null) {
            execution.latency = new TorStatusResponse.Latency();
            execution.latency.measured = false;
            execution.latency.messageKey = "adminconsole.doctor.tor.latency.notMeasured";
            return;
        }
        TorStatusResponse.LastProbe probe = new TorStatusResponse.LastProbe();
        probe.at = chosen.at;
        probe.latencyMs = chosen.latencyMs;
        probe.target = chosen.target;
        probe.family = chosen.family;
        probe.method = chosen.method;
        probe.outcome = chosen.outcome;
        probe.success = TorPathProbeService.OUTCOME_OVER_TOR.equals(chosen.outcome);
        probe.runId = runId;
        execution.latency = new TorStatusResponse.Latency();
        execution.latency.measured = probe.latencyMs != null;
        execution.latency.lastProbe = probe;
        execution.latency.messageKey = null;
        if (probeHistory != null && probe.latencyMs != null) {
            probeHistory.record(deviceId, probe);
        }
    }

    private String buildPathEventDecision(List<TorProbeRow> rows) {
        String ipv4 = "unknown";
        String ipv6 = "unknown";
        for (TorProbeRow row : rows) {
            if (row == null || !TorPathProbeService.METHOD_TOR_DNS.equals(row.method)) {
                continue;
            }
            if ("ipv4".equals(row.family)) {
                ipv4 = safeToken(row.outcome);
            } else if ("ipv6".equals(row.family)) {
                ipv6 = safeToken(row.outcome);
            }
        }
        String decision = "probe_ipv4_" + ipv4 + "_ipv6_" + ipv6;
        return decision.length() > 64 ? decision.substring(0, 64) : decision;
    }

    private static String safeToken(String value) {
        if (value == null) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length() && sb.length() < 32; i++) {
            char c = Character.toLowerCase(value.charAt(i));
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
            sb.append(allowed ? c : '_');
        }
        return sb.length() == 0 ? "unknown" : sb.toString();
    }

    public Map<String, Object> toResultMap(TorProbeExecution execution) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (execution == null) {
            result.put("error", "execution_unavailable");
            return result;
        }
        result.put("kind", "tor-probe");
        put(result, "mode", execution.mode);
        put(result, "deviceId", execution.deviceId);
        put(result, "startedAt", execution.startedAt);
        put(result, "finishedAt", execution.finishedAt);
        result.put("durationMs", execution.durationMs);
        result.put("aborted", execution.aborted);
        put(result, "abortReason", execution.abortReason);
        result.put("abortSupported", execution.abortSupported);
        result.put("timedOut", execution.timedOut);
        put(result, "error", execution.error);
        result.put("tlsQuicBypassNoteKey", "adminconsole.doctor.tor.note.tlsQuicBypass");
        Map<String, Object> deviceInfo = new LinkedHashMap<>();
        put(deviceInfo, "id", execution.deviceId);
        if (execution.deviceUsesTor != null) {
            deviceInfo.put("usesTor", execution.deviceUsesTor);
        }
        put(deviceInfo, "state", execution.deviceState);
        result.put("device", deviceInfo);
        if (execution.notes != null) {
            result.put("notes", new ArrayList<>(execution.notes));
        }
        if (execution.capabilities != null) {
            result.put("capabilities", capabilitiesMap(execution.capabilities));
        }
        if (execution.strictMode != null) {
            result.put("strictMode", strictModeMap(execution.strictMode));
        }
        if (execution.latency != null) {
            result.put("latency", latencyMap(execution.latency));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        if (execution.rows != null) {
            for (TorProbeRow row : execution.rows) {
                if (row != null) {
                    rows.add(rowMap(row));
                }
            }
        }
        result.put("rows", rows);
        if (execution.strictAbort != null) {
            result.put("strictAbort", strictAbortMap(execution.strictAbort));
        }
        if (execution.torEventDecision != null) {
            Map<String, Object> torEvent = new LinkedHashMap<>();
            torEvent.put("stage", "TOR");
            torEvent.put("decision", execution.torEventDecision);
            if (execution.torEventLatencyMs != null) {
                torEvent.put("latencyMs", execution.torEventLatencyMs);
            }
            result.put("torEvent", torEvent);
        }
        return result;
    }

    private Map<String, Object> rowMap(TorProbeRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        put(map, "phase", row.phase);
        put(map, "family", row.family);
        put(map, "target", row.target);
        put(map, "method", row.method);
        put(map, "scope", row.scope);
        put(map, "outcome", row.outcome);
        put(map, "at", row.at);
        if (row.latencyMs != null) {
            map.put("latencyMs", row.latencyMs);
        }
        if (row.durationMs != null) {
            map.put("durationMs", row.durationMs);
        }
        if (row.directAnswer != null) {
            map.put("directAnswer", row.directAnswer);
        }
        put(map, "reason", row.reason);
        put(map, "detailKey", row.detailKey);
        if (row.addresses != null && !row.addresses.isEmpty()) {
            map.put("addresses", new ArrayList<>(row.addresses));
        }
        return map;
    }

    private Map<String, Object> latencyMap(TorStatusResponse.Latency latency) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("measured", latency.measured);
        put(map, "messageKey", latency.messageKey);
        if (latency.lastProbe != null) {
            Map<String, Object> probe = new LinkedHashMap<>();
            put(probe, "at", latency.lastProbe.at);
            if (latency.lastProbe.latencyMs != null) {
                probe.put("latencyMs", latency.lastProbe.latencyMs);
            }
            put(probe, "target", latency.lastProbe.target);
            put(probe, "family", latency.lastProbe.family);
            put(probe, "method", latency.lastProbe.method);
            put(probe, "outcome", latency.lastProbe.outcome);
            if (latency.lastProbe.success != null) {
                probe.put("success", latency.lastProbe.success);
            }
            put(probe, "runId", latency.lastProbe.runId);
            map.put("lastProbe", probe);
        }
        return map;
    }

    private Map<String, Object> strictAbortMap(TorProbeExecution.StrictAbortOutcome outcome) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("executed", outcome.executed);
        map.put("interrupted", outcome.interrupted);
        map.put("restored", outcome.restored);
        map.put("restoreVerified", outcome.restoreVerified);
        put(map, "previousDisableNetwork", outcome.previousDisableNetwork);
        put(map, "interruptMethod", outcome.interruptMethod);
        put(map, "interruptScope", outcome.interruptScope);
        if (outcome.ipv4NoDirectAnswer != null) {
            map.put("ipv4NoDirectAnswer", outcome.ipv4NoDirectAnswer);
        }
        if (outcome.ipv6NoDirectAnswer != null) {
            map.put("ipv6NoDirectAnswer", outcome.ipv6NoDirectAnswer);
        }
        if (outcome.directAnswerDetected != null) {
            map.put("directAnswerDetected", outcome.directAnswerDetected);
        }
        if (outcome.hostDirectEgressDetected != null) {
            map.put("hostDirectEgressDetected", outcome.hostDirectEgressDetected);
        }
        map.put("strictModeEnforced", outcome.strictModeEnforced);
        put(map, "strictState", outcome.strictState);
        if (outcome.strictRestoreVerified != null) {
            map.put("strictRestoreVerified", outcome.strictRestoreVerified);
        }
        if (outcome.ipv6Unsupported != null) {
            map.put("ipv6Unsupported", outcome.ipv6Unsupported);
        }
        map.put("deviceBoundLeakProbe", outcome.deviceBoundLeakProbe);
        map.put("passed", outcome.passed);
        put(map, "result", outcome.result);
        put(map, "reason", outcome.reason);
        put(map, "restoreError", outcome.restoreError);
        if (outcome.timedOut != null) {
            map.put("timedOut", outcome.timedOut);
        }
        if (outcome.aborted != null) {
            map.put("aborted", outcome.aborted);
        }
        put(map, "abortReason", outcome.abortReason);
        return map;
    }

    private Map<String, Object> strictModeMap(TorStatusResponse.StrictMode strictMode) {
        Map<String, Object> map = new LinkedHashMap<>();
        put(map, "deviceId", strictMode.deviceId);
        map.put("supported", strictMode.supported);
        map.put("available", strictMode.available);
        map.put("enabled", strictMode.enabled);
        map.put("enforced", strictMode.enforced);
        map.put("failClosed", strictMode.failClosed);
        put(map, "reason", strictMode.reason);
        put(map, "noteKey", strictMode.noteKey);
        put(map, "state", strictMode.state);
        put(map, "outageSince", strictMode.outageSince);
        put(map, "lastTransitionAt", strictMode.lastTransitionAt);
        put(map, "appliedAt", strictMode.appliedAt);
        if (strictMode.generation != null) {
            map.put("generation", strictMode.generation);
        }
        if (strictMode.torStrictNodes != null) {
            map.put("torStrictNodes", strictMode.torStrictNodes);
        }
        map.put("exitNodesRestricted", strictMode.exitNodesRestricted);
        Map<String, Object> blocks = new LinkedHashMap<>();
        if (strictMode.blocks != null) {
            blocks.put("ipv4", strictMode.blocks.ipv4);
            blocks.put("ipv6", strictMode.blocks.ipv6);
            blocks.put("quic", strictMode.blocks.quic);
            blocks.put("lan", strictMode.blocks.lan);
        }
        map.put("blocks", blocks);
        if (strictMode.plannedBlocks != null) {
            map.put("plannedBlocks", new ArrayList<>(strictMode.plannedBlocks));
        }
        return map;
    }

    private Map<String, Object> capabilitiesMap(TorStatusResponse.Capabilities capabilities) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("pathProbe", capabilities.pathProbe);
        map.put("strictAbortProbe", capabilities.strictAbortProbe);
        map.put("localGeoIp", capabilities.localGeoIp);
        map.put("controlProtocol", capabilities.controlProtocol);
        map.put("deviceBoundLeakProbe", capabilities.deviceBoundLeakProbe);
        map.put("torTcpEgressProbe", capabilities.torTcpEgressProbe);
        map.put("strictModeEnforcement", capabilities.strictModeEnforcement);
        return map;
    }

    private static void put(Map<String, Object> map, String key, String value) {
        if (value != null) {
            map.put(key, value);
        }
    }
}
