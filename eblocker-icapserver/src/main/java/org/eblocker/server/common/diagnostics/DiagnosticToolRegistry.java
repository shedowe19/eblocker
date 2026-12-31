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
 * Registry of diagnostic tools. P0 ships the descriptors only; execution
 * handlers are attached to {@link DiagnosticRunService} in later phases.
 */
@Singleton
public class DiagnosticToolRegistry {

    public static final String DEVICE_ANALYSIS = "DEVICE_ANALYSIS";
    public static final String TOR_PROBE = "TOR_PROBE";

    private static final String KEY_PREFIX = "adminconsole.diagnostics.tools.";

    private final Map<String, DiagnosticToolDescriptor> descriptors = new LinkedHashMap<>();

    @Inject
    public DiagnosticToolRegistry() {
        register(new DiagnosticToolDescriptor(
                DEVICE_ANALYSIS,
                KEY_PREFIX + "deviceAnalysis.name",
                KEY_PREFIX + "deviceAnalysis.description",
                true,
                List.of("range", "compare", "unit", "deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                1800L,
                "EVENT_TIMELINE",
                true));
        register(new DiagnosticToolDescriptor(
                TOR_PROBE,
                KEY_PREFIX + "torProbe.name",
                KEY_PREFIX + "torProbe.description",
                true,
                List.of("range", "compare", "unit", "deviceId"),
                DiagnosticToolGating.DEVELOPER_MODE,
                60L,
                "PROBE_RESULT",
                true));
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
