package org.eblocker.server.common.tor;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorProbeServiceStrictWiringTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void strictAbortEnforcedFlagComesFromRealStrictServiceNotStatusOverride() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId("device-1");
        device.setEnabled(true);
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        device.setTorStrictMode(true);
        when(deviceService.getDeviceById("device-1")).thenReturn(device);

        TorStatusService statusService = mock(TorStatusService.class);
        TorStatusResponse response = new TorStatusResponse();
        response.deviceId = "device-1";
        response.strictMode.supported = true;
        response.strictMode.enforced = true;
        response.capabilities.strictAbortProbe = true;
        response.capabilities.strictModeEnforcement = true;
        when(statusService.getStatus("device-1")).thenReturn(response);

        TorStrictModeService strictService = mock(TorStrictModeService.class);
        when(strictService.isStrictModeEnforced("device-1")).thenReturn(false);
        TorStrictAbortVerifier verifier = mock(TorStrictAbortVerifier.class);
        TorProbeExecution.StrictAbortOutcome outcome = new TorProbeExecution.StrictAbortOutcome();
        outcome.result = "strict_mode_not_enforced";
        outcome.strictModeEnforced = false;
        when(verifier.verify(eq("run-1"), eq("device-1"), any(), anyBoolean())).thenReturn(outcome);
        when(verifier.verify(eq("run-2"), eq("device-1"), any(), anyBoolean())).thenReturn(outcome);

        TorProbeService service = new TorProbeService(statusService, mock(TorPathProbeService.class),
                verifier, new TorProbeHistory(), deviceService, CLOCK, strictService);
        service.run("run-1", "device-1", "strict-abort", new ProbeControl(CLOCK, CLOCK.millis() + 30_000));
        verify(verifier).verify(eq("run-1"), eq("device-1"), any(), eq(false));

        when(strictService.isStrictModeEnforced("device-1")).thenReturn(true);
        service.run("run-2", "device-1", "strict-abort", new ProbeControl(CLOCK, CLOCK.millis() + 30_000));
        verify(verifier).verify(eq("run-2"), eq("device-1"), any(), eq(true));
    }

    @Test
    void pathProbeDoesNotRequireStrictModeAndNotesReflectEnforcement() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId("device-1");
        when(deviceService.getDeviceById("device-1")).thenReturn(device);
        TorStatusService statusService = mock(TorStatusService.class);
        TorStatusResponse response = new TorStatusResponse();
        response.deviceId = "device-1";
        response.notes.add("strict_mode_enforced");
        response.capabilities.pathProbe = true;
        response.capabilities.strictModeEnforcement = true;
        when(statusService.getStatus("device-1")).thenReturn(response);

        TorPathProbeService pathProbe = mock(TorPathProbeService.class);
        when(pathProbe.probeFamilies(anyString(), anyBoolean(), any())).thenReturn(new java.util.ArrayList<>());
        TorProbeService service = new TorProbeService(statusService, pathProbe,
                mock(TorStrictAbortVerifier.class), new TorProbeHistory(), deviceService, CLOCK,
                mock(TorStrictModeService.class));
        TorProbeExecution execution = service.run("run-p", "device-1", "path",
                new ProbeControl(CLOCK, CLOCK.millis() + 30_000));
        assertEquals("path", execution.mode);
        assertFalse(execution.notes.contains("strict_mode_enforcement_deferred"));
        assertEquals(true, execution.capabilities.strictModeEnforcement);
    }

    @Test
    void statusNullFallbackReportsRealTcpEgressCapability() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId("device-1");
        when(deviceService.getDeviceById("device-1")).thenReturn(device);
        TorPathProbeService pathProbe = mock(TorPathProbeService.class);
        when(pathProbe.probeFamilies(anyString(), anyBoolean(), any())).thenReturn(new java.util.ArrayList<>());
        TorTcpEgressProbeService tcpEgress = mock(TorTcpEgressProbeService.class);
        when(tcpEgress.isAvailable()).thenReturn(true);
        TorProbeService service = new TorProbeService(null, pathProbe,
                mock(TorStrictAbortVerifier.class), new TorProbeHistory(), deviceService, CLOCK,
                mock(TorStrictModeService.class), null, tcpEgress);
        TorProbeExecution execution = service.run("run-fallback", "device-1", "path",
                new ProbeControl(CLOCK, CLOCK.millis() + 30_000));
        assertEquals(true, execution.capabilities.torTcpEgressProbe);
        assertEquals(false, execution.capabilities.deviceBoundLeakProbe);
        assertTrue(execution.notes.contains("device_bound_probe_unavailable"));
    }

}
