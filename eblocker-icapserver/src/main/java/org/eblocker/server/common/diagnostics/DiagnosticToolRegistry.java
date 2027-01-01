package org.eblocker.server.common.diagnostics;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of diagnostic tools from the diagnostics/device-analysis design
 * (#92/#95/#98/#99). P0 ships the complete descriptor inventory; execution
 * handlers are attached to {@link DiagnosticRunService} in later phases.
 */
@Singleton
public class DiagnosticToolRegistry {

    public static final String DEVICE_ANALYSIS = "DEVICE_ANALYSIS";
    public static final String TOR_PROBE = "TOR_PROBE";
    public static final String DOCTOR_DIAGNOSIS = "DOCTOR_DIAGNOSIS";
    public static final String PING = "PING";
    public static final String TRACEROUTE = "TRACEROUTE";
    public static final String DNS_QUERY = "DNS_QUERY";
    public static final String SYSTEM_INFO = "SYSTEM_INFO";
    public static final String DIAGNOSTICS_REPORT = "DIAGNOSTICS_REPORT";
    public static final String MANUAL_RECORDING = "MANUAL_RECORDING";
    public static final String PF_DOMAIN_RECORDING = "PF_DOMAIN_RECORDING";
    public static final String SSL_ERROR_RECORDING = "SSL_ERROR_RECORDING";

    private static final String KEY_PREFIX = "adminconsole.diagnostics.tools.";

    public static final String AVAILABILITY_AVAILABLE = "available";
    public static final String AVAILABILITY_PLACEHOLDER = "placeholder";
    public static final String REASON_TOR_DOKTOR_PENDING = "issue_92_tor_doktor_pending";
    public static final String REASON_DEVICE_ANALYSIS_PENDING = "issue_99_device_analysis_pending";

    private final Map<String, DiagnosticToolDescriptor> descriptors = new LinkedHashMap<>();

    @Inject
    public DiagnosticToolRegistry() {
        DiagnosticToolDescriptor doctorDiagnosis = new DiagnosticToolDescriptor(
                DOCTOR_DIAGNOSIS,
                KEY_PREFIX + "doctorDiagnosis.name",
                KEY_PREFIX + "doctorDiagnosis.description",
                false,
                List.of(),
                DiagnosticToolGating.EVERYONE,
                30L,
                "DIAGNOSIS_TABLE",
                false);
        doctorDiagnosis.setEndSupported(false);
        register(doctorDiagnosis);
        DiagnosticToolDescriptor ping = new DiagnosticToolDescriptor(
                PING,
                KEY_PREFIX + "ping.name",
                KEY_PREFIX + "ping.description",
                false,
                List.of("deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                15L,
                "TOOL_OUTPUT",
                true);
        ping.setAbortSupported(true);
        ping.setParamFields(List.of("host"));
        register(ping);
        DiagnosticToolDescriptor traceroute = new DiagnosticToolDescriptor(
                TRACEROUTE,
                KEY_PREFIX + "traceroute.name",
                KEY_PREFIX + "traceroute.description",
                false,
                List.of("deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                60L,
                "TOOL_OUTPUT",
                true);
        traceroute.setAbortSupported(true);
        traceroute.setParamFields(List.of("host"));
        register(traceroute);
        DiagnosticToolDescriptor dnsQuery = new DiagnosticToolDescriptor(
                DNS_QUERY,
                KEY_PREFIX + "dnsQuery.name",
                KEY_PREFIX + "dnsQuery.description",
                false,
                List.of("deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                10L,
                "TOOL_OUTPUT",
                true);
        dnsQuery.setParamFields(List.of("name", "type"));
        register(dnsQuery);
        DiagnosticToolDescriptor systemInfo = new DiagnosticToolDescriptor(
                SYSTEM_INFO,
                KEY_PREFIX + "systemInfo.name",
                KEY_PREFIX + "systemInfo.description",
                false,
                List.of(),
                DiagnosticToolGating.DEVELOPER_MODE,
                10L,
                "SYSTEM_INFO",
                false);
        systemInfo.setEndSupported(false);
        register(systemInfo);
        DiagnosticToolDescriptor diagnosticsReport = new DiagnosticToolDescriptor(
                DIAGNOSTICS_REPORT,
                KEY_PREFIX + "diagnosticsReport.name",
                KEY_PREFIX + "diagnosticsReport.description",
                false,
                List.of(),
                DiagnosticToolGating.EVERYONE,
                120L,
                "REPORT_ARTIFACT",
                true);
        diagnosticsReport.setParamFields(List.of("profile"));
        register(diagnosticsReport);
        DiagnosticToolDescriptor manualRecording = new DiagnosticToolDescriptor(
                MANUAL_RECORDING,
                KEY_PREFIX + "manualRecording.name",
                KEY_PREFIX + "manualRecording.description",
                true,
                List.of("deviceId"),
                DiagnosticToolGating.EVERYONE,
                1800L,
                "RECORDING_METADATA",
                true);
        manualRecording.setDefaultDurationSeconds(600L);
        manualRecording.setParamFields(List.of("sizeLimit"));
        register(manualRecording);
        DiagnosticToolDescriptor pfDomainRecording = new DiagnosticToolDescriptor(
                PF_DOMAIN_RECORDING,
                KEY_PREFIX + "pfDomainRecording.name",
                KEY_PREFIX + "pfDomainRecording.description",
                true,
                List.of("deviceId"),
                DiagnosticToolGating.EVERYONE,
                1800L,
                "COUNTERS",
                true);
        pfDomainRecording.setRunsUntilDisabled(true);
        register(pfDomainRecording);
        DiagnosticToolDescriptor sslErrorRecording = new DiagnosticToolDescriptor(
                SSL_ERROR_RECORDING,
                KEY_PREFIX + "sslErrorRecording.name",
                KEY_PREFIX + "sslErrorRecording.description",
                false,
                List.of(),
                DiagnosticToolGating.EVERYONE,
                3600L,
                "RECORDING_METADATA",
                true);
        sslErrorRecording.setRunsUntilDisabled(true);
        register(sslErrorRecording);
        DiagnosticToolDescriptor torProbe = new DiagnosticToolDescriptor(
                TOR_PROBE,
                KEY_PREFIX + "torProbe.name",
                KEY_PREFIX + "torProbe.description",
                true,
                List.of("range", "compare", "unit", "deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                30L,
                "PROBE_RESULT",
                true);
        torProbe.setAvailability(AVAILABILITY_PLACEHOLDER);
        torProbe.setAvailabilityReason(REASON_TOR_DOKTOR_PENDING);
        register(torProbe);
        DiagnosticToolDescriptor deviceAnalysis = new DiagnosticToolDescriptor(
                DEVICE_ANALYSIS,
                KEY_PREFIX + "deviceAnalysis.name",
                KEY_PREFIX + "deviceAnalysis.description",
                true,
                List.of("range", "compare", "unit", "deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                1800L,
                "EVENT_TIMELINE",
                true);
        deviceAnalysis.setDefaultDurationSeconds(600L);
        deviceAnalysis.setAvailability(AVAILABILITY_AVAILABLE);
        deviceAnalysis.setAvailabilityReason(null);
        deviceAnalysis.setAllowedDurationsSeconds(List.of(300L, 600L, 900L, 1800L));
        deviceAnalysis.setParamFields(List.of("durationSeconds"));
        deviceAnalysis.setPreRollSeconds(120L);
        deviceAnalysis.setPreRollMaxEvents(500);
        deviceAnalysis.setPreRollSupported(false);
        deviceAnalysis.setPreRollReason("sync_start_no_preparing_phase");
        deviceAnalysis.setPrivacyNoteKey(KEY_PREFIX + "deviceAnalysis.privacyNote");
        deviceAnalysis.setNotRecordedNoteKey(KEY_PREFIX + "deviceAnalysis.notRecordedNote");
        deviceAnalysis.setVisibilityNoteKey(KEY_PREFIX + "deviceAnalysis.visibilityNote");
        deviceAnalysis.setRetentionNoteKey(KEY_PREFIX + "deviceAnalysis.retentionNote");
        deviceAnalysis.setExceptionSupported(true);
        deviceAnalysis.setExceptionDefaultDurationSeconds(300L);
        deviceAnalysis.setExceptionMaxDurationSeconds(1800L);
        deviceAnalysis.setExceptionDurationsSeconds(List.of(60L, 300L, 600L, 900L, 1800L));
        deviceAnalysis.setExceptionLayers(List.of("dns", "pattern", "https"));
        deviceAnalysis.setExceptionDeferredLayers(List.of("pf"));
        register(deviceAnalysis);
    }

    public synchronized void register(DiagnosticToolDescriptor descriptor) {
        if (descriptor == null || descriptor.getId() == null || descriptor.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("Diagnostic tool descriptor requires an id");
        }
        String id = descriptor.getId().trim();
        if (descriptors.containsKey(id)) {
            throw new IllegalArgumentException("Duplicate diagnostic tool id: " + id);
        }
        if (descriptor.getMaxDurationSeconds() <= 0) {
            throw new IllegalArgumentException("Diagnostic tool requires a positive maxDurationSeconds");
        }
        if (descriptor.getDefaultDurationSeconds() <= 0
                || descriptor.getDefaultDurationSeconds() > descriptor.getMaxDurationSeconds()) {
            throw new IllegalArgumentException("Diagnostic tool requires a valid defaultDurationSeconds");
        }
        if (descriptor.getGating() == null) {
            throw new IllegalArgumentException("Diagnostic tool requires gating");
        }
        descriptor.setId(id);
        descriptors.put(id, descriptor);
    }

    public synchronized List<DiagnosticToolDescriptor> getDescriptors() {
        return Collections.unmodifiableList(new ArrayList<>(descriptors.values()));
    }

    public synchronized Optional<DiagnosticToolDescriptor> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(descriptors.get(id.trim()));
    }
}
