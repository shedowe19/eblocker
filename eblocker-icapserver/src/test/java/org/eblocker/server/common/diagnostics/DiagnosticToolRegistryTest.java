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
    void registersFullToolInventoryFromDesign() {
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        List<DiagnosticToolDescriptor> descriptors = registry.getDescriptors();

        assertEquals(12, descriptors.size());
        assertEquals(List.of(
                "DOCTOR_DIAGNOSIS", "PING", "TRACEROUTE", "DNS_QUERY", "SYSTEM_INFO",
                "DIAGNOSTICS_REPORT", "MANUAL_RECORDING", "PF_DOMAIN_RECORDING",
                "SSL_ERROR_RECORDING", "UPDATE_CHECK", "TOR_PROBE", "DEVICE_ANALYSIS"),
                descriptors.stream().map(DiagnosticToolDescriptor::getId).toList());

        DiagnosticToolDescriptor deviceAnalysis = registry.find("DEVICE_ANALYSIS").orElseThrow();
        assertEquals("adminconsole.diagnostics.tools.deviceAnalysis.name", deviceAnalysis.getNameKey());
        assertEquals("adminconsole.diagnostics.tools.deviceAnalysis.description", deviceAnalysis.getDescriptionKey());
        assertTrue(deviceAnalysis.isDeviceRequired());
        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, deviceAnalysis.getGating());
        assertEquals(1800L, deviceAnalysis.getMaxDurationSeconds());
        assertEquals(600L, deviceAnalysis.getDefaultDurationSeconds());
        assertEquals("EVENT_TIMELINE", deviceAnalysis.getResultType());
        assertTrue(deviceAnalysis.isCancelSupported());
        assertEquals(List.of("range", "compare", "unit", "deviceId"), deviceAnalysis.getContextFields());

        DiagnosticToolDescriptor torProbe = registry.find("TOR_PROBE").orElseThrow();
        assertTrue(torProbe.isDeviceRequired());
        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, torProbe.getGating());
        assertEquals(30L, torProbe.getMaxDurationSeconds());
        assertEquals("PROBE_RESULT", torProbe.getResultType());
        assertTrue(torProbe.isCancelSupported());

        DiagnosticToolDescriptor doctor = registry.find("DOCTOR_DIAGNOSIS").orElseThrow();
        assertEquals(DiagnosticToolGating.EVERYONE, doctor.getGating());
        assertEquals(30L, doctor.getMaxDurationSeconds());
        assertFalse(doctor.isDeviceRequired());

        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, registry.find("PING").orElseThrow().getGating());
        assertEquals(15L, registry.find("PING").orElseThrow().getMaxDurationSeconds());
        assertEquals(60L, registry.find("TRACEROUTE").orElseThrow().getMaxDurationSeconds());
        assertEquals(10L, registry.find("DNS_QUERY").orElseThrow().getMaxDurationSeconds());
        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, registry.find("SYSTEM_INFO").orElseThrow().getGating());
        assertEquals(DiagnosticToolGating.EVERYONE, registry.find("DIAGNOSTICS_REPORT").orElseThrow().getGating());
        assertEquals(120L, registry.find("DIAGNOSTICS_REPORT").orElseThrow().getMaxDurationSeconds());
        DiagnosticToolDescriptor manual = registry.find("MANUAL_RECORDING").orElseThrow();
        assertEquals(DiagnosticToolGating.EVERYONE, manual.getGating());
        assertTrue(manual.isDeviceRequired());
        assertEquals(600L, manual.getDefaultDurationSeconds());
        assertEquals(DiagnosticToolGating.EVERYONE, registry.find("PF_DOMAIN_RECORDING").orElseThrow().getGating());
        assertEquals(DiagnosticToolGating.EVERYONE, registry.find("SSL_ERROR_RECORDING").orElseThrow().getGating());
        assertEquals(DiagnosticToolGating.EVERYONE, registry.find("UPDATE_CHECK").orElseThrow().getGating());
        assertEquals(120L, registry.find("UPDATE_CHECK").orElseThrow().getMaxDurationSeconds());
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
        assertEquals(13, registry.getDescriptors().size());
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
        DiagnosticToolDescriptor badDefault = new DiagnosticToolDescriptor("BAD_DEFAULT", "n", "d", false,
                List.of(), DiagnosticToolGating.EVERYONE, 10, "TEXT", false);
        badDefault.setDefaultDurationSeconds(20);
        assertThrows(IllegalArgumentException.class, () -> registry.register(badDefault));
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
