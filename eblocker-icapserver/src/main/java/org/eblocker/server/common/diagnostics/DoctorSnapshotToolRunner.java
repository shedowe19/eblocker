package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.data.DoctorDiagnosisResult;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.service.DoctorService;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * P2 (#98) one-shot snapshot runs: SYSTEM_INFO, DOCTOR_DIAGNOSIS and the
 * read-only SSL_ERROR_RECORDING state card. None of these fabricate data or
 * mutate existing settings (SSL error recording toggling stays on the
 * existing endpoint).
 */
class DoctorSnapshotToolRunner implements DiagnosticToolRunnerV2 {

    static final String SYSTEM_LINK = "/settings/#!/developer?tab=statistics&view=system";
    static final String DOCTOR_LINK = "/settings/#!/doctor";
    static final String SSL_RECORDING_ENDPOINT = "/api/adminconsole/ssl/errors/recording";

    private final DiagnosticRunService runService;
    private final DoctorService doctorService;
    private final SquidWarningService squidWarningService;
    private final Supplier<DeveloperSystemInfo> systemInfoSupplier;
    private final Clock clock;
    private final Executor executor;
    private final ConcurrentHashMap<String, AtomicBoolean> stopFlags = new ConcurrentHashMap<>();

    DoctorSnapshotToolRunner(DiagnosticRunService runService,
                             DoctorService doctorService,
                             SquidWarningService squidWarningService,
                             Supplier<DeveloperSystemInfo> systemInfoSupplier,
                             Clock clock,
                             Executor executor) {
        this.runService = runService;
        this.doctorService = doctorService;
        this.squidWarningService = squidWarningService;
        this.systemInfoSupplier = systemInfoSupplier != null ? systemInfoSupplier : DeveloperSystemInfo::collect;
        this.clock = clock;
        this.executor = executor;
    }

    @Override
    public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
        AtomicBoolean stop = new AtomicBoolean(false);
        stopFlags.put(run.getId(), stop);
        try {
            executor.execute(() -> execute(run, stop));
        } catch (RuntimeException e) {
            stopFlags.remove(run.getId());
            throw e;
        }
    }

    @Override
    public void onEnd(DiagnosticRun run) {
        stop(run, "end");
    }

    @Override
    public void onCancel(DiagnosticRun run) {
        stop(run, "cancel");
    }

    @Override
    public void onExpire(DiagnosticRun run) {
        stop(run, "expire");
    }

    private void stop(DiagnosticRun run, String reason) {
        AtomicBoolean flag = stopFlags.get(run.getId());
        if (flag != null) {
            flag.set(true);
        }
        Map<String, Object> partial = new LinkedHashMap<>();
        partial.put("aborted", true);
        partial.put("abortSupported", false);
        partial.put("abortUnavailable", true);
        partial.put("abortReason", reason);
        partial.put("abortMessageKey", DoctorCommandToolRunner.ABORT_UNAVAILABLE_MESSAGE_KEY);
        Map<String, Object> merged = new LinkedHashMap<>();
        if (run.getResult() != null) {
            merged.putAll(run.getResult());
        }
        merged.putAll(partial);
        run.setResult(merged);
        run.setResultAvailable(true);
    }

    private void execute(DiagnosticRun run, AtomicBoolean stop) {
        try {
            if (stop.get()) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("aborted", true);
                result.put("abortSupported", false);
                result.put("abortUnavailable", true);
                result.put("abortedBeforeExecution", true);
                runService.attachResultToFinishedRun(run.getId(), result, null);
                return;
            }
            if (DiagnosticToolRegistry.SYSTEM_INFO.equals(run.getTool())) {
                executeSystemInfo(run, stop);
            } else if (DiagnosticToolRegistry.DOCTOR_DIAGNOSIS.equals(run.getTool())) {
                executeDoctorDiagnosis(run, stop);
            } else if (DiagnosticToolRegistry.SSL_ERROR_RECORDING.equals(run.getTool())) {
                executeSslState(run, stop);
            }
        } catch (RuntimeException e) {
            if (stop.get()) {
                runService.attachResultToFinishedRun(run.getId(),
                        Map.of("aborted", true, "abortSupported", false, "abortUnavailable", true), null);
            } else {
                runService.failRunAsync(run.getId(), DiagnosticRunService.ERROR_FAILED,
                        Map.of("error", "execution_failed"), null);
            }
        } finally {
            stopFlags.remove(run.getId());
        }
    }

    private void executeSystemInfo(DiagnosticRun run, AtomicBoolean stop) {
        if (stop.get()) {
            return;
        }
        DeveloperSystemInfo info = systemInfoSupplier.get();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("capturedAt", clock.instant().toString());
        if (info != null) {
            result.put("uptimeSeconds", info.getUptimeSeconds());
            result.put("loadAverage", info.getLoadAverage());
            result.put("processors", info.getProcessors());
            result.put("memoryTotalBytes", info.getMemoryTotalBytes());
            result.put("memoryAvailableBytes", info.getMemoryAvailableBytes());
            result.put("memoryFreeBytes", info.getMemoryFreeBytes());
            result.put("diskPath", info.getDiskPath());
            result.put("diskTotalBytes", info.getDiskTotalBytes());
            result.put("diskUsableBytes", info.getDiskUsableBytes());
            List<Map<String, Object>> interfaces = new ArrayList<>();
            if (info.getInterfaces() != null) {
                for (DeveloperSystemInfo.NetworkInterfaceInfo networkInterface : info.getInterfaces()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("name", networkInterface.getName());
                    item.put("displayName", networkInterface.getDisplayName());
                    item.put("up", networkInterface.isUp());
                    item.put("loopback", networkInterface.isLoopback());
                    item.put("addresses", networkInterface.getAddresses());
                    interfaces.add(item);
                }
            }
            result.put("interfaces", interfaces);
            List<Map<String, Object>> routes = new ArrayList<>();
            if (info.getRoutes() != null) {
                for (DeveloperSystemInfo.RouteEntry route : info.getRoutes()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("interfaceName", route.getInterfaceName());
                    item.put("destination", route.getDestination());
                    item.put("gateway", route.getGateway());
                    item.put("mask", route.getMask());
                    item.put("flags", route.getFlags());
                    item.put("metric", route.getMetric());
                    routes.add(item);
                }
            }
            result.put("routes", routes);
        }
        if (stop.get()) {
            result.put("aborted", true);
            result.put("abortUnavailable", true);
            runService.attachResultToFinishedRun(run.getId(), result, null);
        } else {
            runService.completeRunAsync(run.getId(), result, Map.of("system", SYSTEM_LINK));
        }
    }

    private void executeDoctorDiagnosis(DiagnosticRun run, AtomicBoolean stop) {
        if (stop.get()) {
            return;
        }
        List<DoctorDiagnosisResult> diagnoses = doctorService.runDiagnosis();
        List<Map<String, Object>> entries = new ArrayList<>();
        if (diagnoses != null) {
            for (DoctorDiagnosisResult diagnosis : diagnoses) {
                if (diagnosis == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("severity", diagnosis.getSeverity());
                item.put("audience", diagnosis.getAudience());
                item.put("tag", diagnosis.getTag());
                item.put("dynamicInfo", diagnosis.getDynamicInfo());
                item.put("severityOrder", diagnosis.getSeverityOrder());
                entries.add(item);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("diagnoses", entries);
        result.put("capturedAt", clock.instant().toString());
        if (stop.get()) {
            result.put("aborted", true);
            result.put("abortUnavailable", true);
            runService.attachResultToFinishedRun(run.getId(), result, null);
        } else {
            runService.completeRunAsync(run.getId(), result, Map.of("doctor", DOCTOR_LINK));
        }
    }

    private void executeSslState(DiagnosticRun run, AtomicBoolean stop) {
        if (stop.get()) {
            return;
        }
        boolean enabled = squidWarningService != null && squidWarningService.isEnabled();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", enabled);
        result.put("global", true);
        result.put("unbounded", true);
        result.put("runsUntilDisabled", true);
        result.put("unboundedReason", "until_disabled");
        result.put("readAt", clock.instant().toString());
        result.put("toggleEndpoint", SSL_RECORDING_ENDPOINT);
        if (stop.get()) {
            result.put("aborted", true);
            result.put("abortUnavailable", true);
            runService.attachResultToFinishedRun(run.getId(), result, null);
        } else {
            runService.completeRunAsync(run.getId(), result, Map.of("toggle", SSL_RECORDING_ENDPOINT));
        }
    }
}
