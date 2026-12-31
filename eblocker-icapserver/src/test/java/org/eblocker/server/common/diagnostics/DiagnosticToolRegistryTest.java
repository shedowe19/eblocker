package org.eblocker.server.common.diagnostics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticToolRegistryTest {

    @Test
    void registersDeviceAnalysisAndTorProbeDescriptors() {
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        List<DiagnosticToolDescriptor> descriptors = registry.getDescriptors();

        assertEquals(2, descriptors.size());
        DiagnosticToolDescriptor deviceAnalysis = registry.find("DEVICE_ANALYSIS").orElseThrow();
        assertEquals("DEVICE_ANALYSIS", deviceAnalysis.getId());
        assertEquals("adminconsole.diagnostics.tools.deviceAnalysis.name", deviceAnalysis.getNameKey());
        assertEquals("adminconsole.diagnostics.tools.deviceAnalysis.description", deviceAnalysis.getDescriptionKey());
        assertTrue(deviceAnalysis.isDeviceRequired());
        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, deviceAnalysis.getGating());
        assertEquals(1800L, deviceAnalysis.getMaxDurationSeconds());
        assertEquals("EVENT_TIMELINE", deviceAnalysis.getResultType());
        assertTrue(deviceAnalysis.isCancelSupported());
        assertEquals(List.of("range", "compare", "unit", "deviceId"), deviceAnalysis.getContextFields());

        DiagnosticToolDescriptor torProbe = registry.find("TOR_PROBE").orElseThrow();
        assertEquals("TOR_PROBE", torProbe.getId());
        assertTrue(torProbe.isDeviceRequired());
        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, torProbe.getGating());
        assertEquals(60L, torProbe.getMaxDurationSeconds());
        assertEquals("PROBE_RESULT", torProbe.getResultType());
        assertTrue(torProbe.isCancelSupported());
    }

    @Test
    void unknownToolIsEmptyAndIdsAreCaseSensitive() {
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        assertTrue(registry.find("device_analysis").isEmpty());
        assertTrue(registry.find("missing").isEmpty());
        assertTrue(registry.find(null).isEmpty());
    }

    @Test
    void registersAdditionalToolAndRejectsDuplicatesAndInvalidDescriptors() {
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        DiagnosticToolDescriptor custom = new DiagnosticToolDescriptor("CUSTOM", "name", "desc",
                false, List.of(), DiagnosticToolGating.EVERYONE, 30, "TEXT", false);
        registry.register(custom);
        assertEquals(3, registry.getDescriptors().size());
        assertTrue(registry.find("CUSTOM").isPresent());

        assertThrows(IllegalArgumentException.class, () -> registry.register(custom));
        assertThrows(IllegalArgumentException.class, () -> registry.register(
                new DiagnosticToolDescriptor(" ", "n", "d", false, List.of(),
                        DiagnosticToolGating.EVERYONE, 10, "TEXT", false)));
        assertThrows(IllegalArgumentException.class, () -> registry.register(
                new DiagnosticToolDescriptor("ZERO", "n", "d", false, List.of(),
                        DiagnosticToolGating.EVERYONE, 0, "TEXT", false)));
        assertThrows(IllegalArgumentException.class, () -> registry.register(
                new DiagnosticToolDescriptor("NO_GATING", "n", "d", false, List.of(),
                        null, 10, "TEXT", false)));
    }

    @Test
    void contextFieldsAreUnmodifiable() {
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        DiagnosticToolDescriptor descriptor = registry.find("DEVICE_ANALYSIS").orElseThrow();
        assertNotNull(descriptor.getContextFields());
        assertThrows(UnsupportedOperationException.class, () -> descriptor.getContextFields().add("x"));
        assertFalse(descriptor.getContextFields().isEmpty());
    }
}
