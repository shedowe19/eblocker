package org.eblocker.server.http.controller.impl;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DeviceRecording;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.recorder.RecordedDomainCounter;
import org.eblocker.server.common.statistics.DecisionQueryService;
import org.eblocker.server.common.statistics.FirewallDecisionsResponse;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DomainRecorderControllerImplTest {
    private DomainRequestRecorder recorder;
    private DeviceService deviceService;
    private DecisionQueryService decisionQueryService;
    private DomainRecorderControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    void setUp() {
        recorder = Mockito.mock(DomainRequestRecorder.class);
        deviceService = Mockito.mock(DeviceService.class);
        decisionQueryService = mock(DecisionQueryService.class);
        controller = new DomainRecorderControllerImpl(recorder, deviceService, decisionQueryService);
        request = Mockito.mock(Request.class);
        response = new Response();
        when(request.getBody()).thenReturn(io.netty.buffer.Unpooled.EMPTY_BUFFER);
    }

    @Test
    void returnsAdminRecordingWithRangeAndCounters() {
        Device device = new Device();
        device.setDomainRecordingEnabled(true);
        RecordedDomainCounter counter = new RecordedDomainCounter();
        counter.update(false, false);
        counter.update(true, true);
        counter.update(false, true);
        Map<String, RecordedDomainCounter> domains = Collections.singletonMap("example.com", counter);
        Instant start = Instant.parse("2026-12-31T09:00:00Z");
        Instant end = Instant.parse("2026-12-31T10:00:00Z");
        when(request.getHeader("deviceId")).thenReturn("device:010203040506");
        when(deviceService.getDeviceById("device:010203040506")).thenReturn(device);
        when(recorder.getRecordingStart("device:010203040506")).thenReturn(start);
        when(recorder.getRecordingEnd("device:010203040506")).thenReturn(end);
        when(recorder.getRecordedDomainRequests("device:010203040506")).thenReturn(domains);

        DeviceRecording recording = controller.getAdminRecording(request, response);

        assertEquals("device:010203040506", recording.getDeviceId());
        assertTrue(recording.isEnabled());
        assertEquals(start, recording.getFrom());
        assertEquals(end, recording.getTo());
        assertEquals(1, recording.getDomains().get("example.com").getCount());
        assertEquals(1, recording.getDomains().get("example.com").getPatternBlocked());
        assertEquals(1, recording.getDomains().get("example.com").getPatternPassed());
    }

    @Test
    void reportsDisabledRecordingAndMissingDeviceId() {
        Device device = new Device();
        device.setDomainRecordingEnabled(false);
        when(request.getHeader("deviceId")).thenReturn("device:010203040506");
        when(deviceService.getDeviceById("device:010203040506")).thenReturn(device);
        when(recorder.getRecordedDomainRequests("device:010203040506")).thenReturn(Collections.emptyMap());

        DeviceRecording recording = controller.getAdminRecording(request, response);
        assertFalse(recording.isEnabled());
        assertTrue(recording.getDomains().isEmpty());

        when(request.getHeader("deviceId")).thenReturn(null);
        assertThrows(NotFoundException.class, () -> controller.getAdminRecording(request, response));
    }

    @Test
    void dashboardReadsOnlyTheDashboardView() {
        when(request.getHeader("deviceId")).thenReturn("device:010203040506");
        controller.getRecordedDomains(request, response);
        verify(recorder).getDashboardRequests("device:010203040506");
    }

    @Test
    void resetRecordingDelegatesToRecorder() {
        when(request.getHeader("deviceId")).thenReturn("device:010203040506");
        controller.resetRecording(request, response);
        verify(recorder).resetRecording("device:010203040506");
    }

    @Test
    void deviceDecisionsReturnsNoStoreAndDelegatesValidatedQuery() {
        String deviceId = "device:010203040506";
        Device device = new Device();
        device.setId(deviceId);
        device.setDomainRecordingEnabled(false);
        when(request.getHeader("deviceId")).thenReturn(deviceId);
        when(request.getPath()).thenReturn("/api/adminconsole/device-recorder/" + deviceId
                + "/decisions?preset=1h&view=partial&layer=DNS&target=Example.com&limit=10");
        when(deviceService.getDeviceById(deviceId)).thenReturn(device);
        FirewallDecisionsResponse expected = new FirewallDecisionsResponse();
        expected.coverage.recordingEnabled = false;
        when(decisionQueryService.queryForDevice(eq(deviceId), any())).thenReturn(expected);

        FirewallDecisionsResponse actual = controller.getDeviceDecisions(request, response);

        assertEquals(expected, actual);
        assertEquals("no-store", response.getHeader("Cache-Control"));
        verify(decisionQueryService).queryForDevice(deviceId, Map.of(
                "preset", "1h", "view", "partial", "layer", "DNS",
                "target", "Example.com", "limit", "10"));
    }

    @Test
    void deviceDecisionsUnknownOrMissingDeviceIs404AndMalformedIs400() {
        when(request.getHeader("deviceId")).thenReturn(null);
        assertThrows(NotFoundException.class, () -> controller.getDeviceDecisions(request, response));
        when(request.getHeader("deviceId")).thenReturn("device:ffffffffffff");
        when(deviceService.getDeviceById("device:ffffffffffff")).thenReturn(null);
        assertThrows(NotFoundException.class, () -> controller.getDeviceDecisions(request, response));
        when(request.getHeader("deviceId")).thenReturn("bad id");
        BadRequestException malformed = assertThrows(BadRequestException.class,
                () -> controller.getDeviceDecisions(request, response));
        assertEquals("adminconsole.statistics.error.invalidRequest", malformed.getMessage());
        when(request.getHeader("deviceId")).thenReturn("a".repeat(129));
        BadRequestException oversized = assertThrows(BadRequestException.class,
                () -> controller.getDeviceDecisions(request, response));
        assertEquals("adminconsole.statistics.error.invalidRequest", oversized.getMessage());
        verifyNoInteractions(decisionQueryService);
    }

    @Test
    void deviceDecisionsRejectsDeviceIdInQueryAndUnknownKeys() {
        String deviceId = "device:010203040506";
        Device device = new Device();
        device.setId(deviceId);
        when(request.getHeader("deviceId")).thenReturn(deviceId);
        when(deviceService.getDeviceById(deviceId)).thenReturn(device);
        when(request.getPath()).thenReturn("/api/adminconsole/device-recorder/" + deviceId
                + "/decisions?deviceId=" + deviceId);
        BadRequestException deviceParam = assertThrows(BadRequestException.class,
                () -> controller.getDeviceDecisions(request, response));
        assertEquals("adminconsole.statistics.error.invalidRequest", deviceParam.getMessage());
        when(request.getPath()).thenReturn("/api/adminconsole/device-recorder/" + deviceId
                + "/decisions?unknown=1");
        assertThrows(BadRequestException.class, () -> controller.getDeviceDecisions(request, response));
        verifyNoInteractions(decisionQueryService);
    }

    @Test
    void deviceDecisionsRejectsInvalidLimitAndDuplicateKeys() {
        String deviceId = "device:010203040506";
        Device device = new Device();
        device.setId(deviceId);
        when(request.getHeader("deviceId")).thenReturn(deviceId);
        when(deviceService.getDeviceById(deviceId)).thenReturn(device);
        when(request.getPath()).thenReturn("/api/adminconsole/device-recorder/" + deviceId
                + "/decisions?limit=201");
        when(decisionQueryService.queryForDevice(eq(deviceId), any()))
                .thenThrow(new BadRequestException("adminconsole.statistics.error.invalidRequest"));
        BadRequestException tooLarge = assertThrows(BadRequestException.class,
                () -> controller.getDeviceDecisions(request, response));
        assertEquals("adminconsole.statistics.error.invalidRequest", tooLarge.getMessage());
        when(request.getPath()).thenReturn("/api/adminconsole/device-recorder/" + deviceId
                + "/decisions?preset=1h&preset=6h");
        assertThrows(BadRequestException.class, () -> controller.getDeviceDecisions(request, response));
    }
}
