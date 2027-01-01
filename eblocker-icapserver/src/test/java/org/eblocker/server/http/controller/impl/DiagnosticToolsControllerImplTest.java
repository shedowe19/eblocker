package org.eblocker.server.http.controller.impl;

import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.diagnostics.DiagnosticActor;
import org.eblocker.server.common.diagnostics.DiagnosticAuditEntry;
import org.eblocker.server.common.diagnostics.DiagnosticAuditResponse;
import org.eblocker.server.common.diagnostics.DiagnosticEventQuery;
import org.eblocker.server.common.diagnostics.DiagnosticEventsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticMarkerRequest;
import org.eblocker.server.common.diagnostics.DiagnosticMarkersResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictException;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRunOrigin;
import org.eblocker.server.common.diagnostics.DiagnosticRunRequest;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticToolDescriptor;
import org.eblocker.server.common.diagnostics.DiagnosticToolGating;
import org.eblocker.server.common.diagnostics.DiagnosticToolRegistry;
import org.eblocker.server.common.recorder.DeviceEventQueryResult;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DiagnosticToolsControllerImplTest {

    private DeveloperModeService modeService;
    private DiagnosticToolRegistry registry;
    private DiagnosticRunService runService;
    private DiagnosticToolDescriptor deviceAnalysisDescriptor;
    private DiagnosticToolDescriptor doctorDescriptor;
    private DiagnosticToolsControllerImpl controller;

    @BeforeEach
    void setUp() {
        modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        registry = mock(DiagnosticToolRegistry.class);
        runService = mock(DiagnosticRunService.class);
        deviceAnalysisDescriptor = new DiagnosticToolDescriptor("DEVICE_ANALYSIS", "name", "desc", true,
                List.of("range"), DiagnosticToolGating.DEVELOPER_MODE, 1800, "EVENT_TIMELINE", true);
        doctorDescriptor = new DiagnosticToolDescriptor("DOCTOR_DIAGNOSIS", "name", "desc", false,
                List.of(), DiagnosticToolGating.EVERYONE, 30, "DIAGNOSIS_TABLE", false);
        when(registry.find("DEVICE_ANALYSIS")).thenReturn(Optional.of(deviceAnalysisDescriptor));
        when(registry.find("TOR_PROBE")).thenReturn(Optional.of(new DiagnosticToolDescriptor("TOR_PROBE",
                "name", "desc", true, List.of(), DiagnosticToolGating.DEVELOPER_MODE, 30, "PROBE_RESULT", true)));
        when(registry.find("DOCTOR_DIAGNOSIS")).thenReturn(Optional.of(doctorDescriptor));
        controller = new DiagnosticToolsControllerImpl(modeService, registry, runService);
    }

    private static DiagnosticRun run(String id, DiagnosticRunState state) {
        DiagnosticRun run = new DiagnosticRun();
        run.setId(id);
        run.setTool("DEVICE_ANALYSIS");
        run.setState(state);
        run.setDeviceId("device-1");
        return run;
    }

    @Test
    void registryAndPerToolGatingAreEnforcedWhileInactive() {
        when(modeService.isActive()).thenReturn(false);
        DiagnosticToolDescriptor descriptor = deviceAnalysisDescriptor;
        when(registry.getDescriptors()).thenReturn(List.of(descriptor));

        List<DiagnosticToolDescriptor> tools = controller.getTools(mock(Request.class), new Response());
        assertEquals(List.of(descriptor), tools);

        Request startDev = ControllerTestUtils.createRequest(
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        ForbiddenException forbidden = assertThrows(ForbiddenException.class,
                () -> controller.startRun(startDev, new Response()));
        assertEquals("adminconsole.developer.error.inactive", forbidden.getMessage());

        Request startEveryone = ControllerTestUtils.createRequest(
                "{\"tool\":\"DOCTOR_DIAGNOSIS\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        when(runService.startRun(any(), any())).thenReturn(run("run-1", DiagnosticRunState.RUNNING));
        assertNotNull(controller.startRun(startEveryone, new Response()));

        ForbiddenException auditForbidden = assertThrows(ForbiddenException.class,
                () -> controller.getAudit(mock(Request.class), new Response()));
        assertEquals("adminconsole.developer.error.inactive", auditForbidden.getMessage());
        verify(runService, never()).listAudit(0);
    }

    @Test
    void listsToolsAndRunsWithValidatedFilters() {
        List<DiagnosticToolDescriptor> descriptors = List.of(deviceAnalysisDescriptor);
        when(registry.getDescriptors()).thenReturn(descriptors);
        DiagnosticRunsResponse expected = new DiagnosticRunsResponse(
                List.of(run("run-1", DiagnosticRunState.RUNNING)), List.of());
        when(runService.listRuns(true, 0)).thenReturn(expected);
        Request request = mock(Request.class);
        when(request.getQueryStringMap()).thenReturn(Map.of("active", "true"));

        List<DiagnosticToolDescriptor> tools = controller.getTools(request, new Response());
        DiagnosticRunsResponse runs = controller.getRuns(request, new Response());

        assertEquals(descriptors, tools);
        assertEquals(expected, runs);
        verify(runService).listRuns(true, 0);

        Request recent = mock(Request.class);
        when(recent.getQueryStringMap()).thenReturn(Map.of("active", "false", "limit", "5"));
        when(runService.listRuns(false, 5)).thenReturn(new DiagnosticRunsResponse());
        controller.getRuns(recent, new Response());
        verify(runService).listRuns(false, 5);

        String[][] invalidQueries = { { "limit", "abc" }, { "limit", "0" }, { "limit", "101" },
                { "active", "yes" } };
        for (String[] query : invalidQueries) {
            Request invalid = mock(Request.class);
            when(invalid.getQueryStringMap()).thenReturn(Map.of(query[0], query[1]));
            assertThrows(BadRequestException.class, () -> controller.getRuns(invalid, new Response()));
        }
    }

    @Test
    void startRunDeserializesBodyStrictlyAndPassesAdminConsoleActor() {
        DiagnosticRun expected = run("run-1", DiagnosticRunState.RUNNING);
        when(runService.startRun(any(DiagnosticRunRequest.class), any(DiagnosticActor.class))).thenReturn(expected);

        String body = "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\","
                + "\"params\":{\"preset\":\"1h\",\"durationSeconds\":300},"
                + "\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer?tab=statistics&view=dns\"}}";
        Request request = ControllerTestUtils.createRequest(body, HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        request.putAttachment("transactionIdentifier", mock(Object.class));

        Object result = controller.startRun(request, new Response());

        assertEquals(expected, result);
        ArgumentCaptor<DiagnosticRunRequest> requestCaptor = ArgumentCaptor.forClass(DiagnosticRunRequest.class);
        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(requestCaptor.capture(), actorCaptor.capture());
        assertEquals("DEVICE_ANALYSIS", requestCaptor.getValue().getTool());
        assertEquals("device-1", requestCaptor.getValue().getDeviceId());
        assertEquals(Map.of("preset", "1h", "durationSeconds", 300L), requestCaptor.getValue().getParams());
        assertEquals("statistics:dns", requestCaptor.getValue().getOrigin().getView());
        assertEquals("/developer?tab=statistics&view=dns", requestCaptor.getValue().getOrigin().getUrl());
        assertEquals("admin", actorCaptor.getValue().getUser());
        assertEquals("adminconsole", actorCaptor.getValue().getSession());
    }

    @Test
    void startRunRejectsMalformedWrongTypeTrailingAndOversizedBodiesWithoutRawJackson() {
        String[][] invalid = {
                { "", "adminconsole.diagnostics.error.invalidRequest" },
                { "{bad", "adminconsole.diagnostics.error.invalidRequest" },
                { "[]", "adminconsole.diagnostics.error.invalidRequest" },
                { "null", "adminconsole.diagnostics.error.invalidRequest" },
                { "\"text\"", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DEVICE_ANALYSIS\"} trailing", "adminconsole.diagnostics.error.invalidRequest" },
                { "{}", "adminconsole.diagnostics.error.invalidTool" },
                { "{\"tool\":123}", "adminconsole.diagnostics.error.invalidTool" },
                { "{\"tool\":\"   \"}", "adminconsole.diagnostics.error.invalidTool" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":123}", "adminconsole.diagnostics.error.invalidDevice" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"params\":[]}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"params\":{\"preset\":42}}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"params\":{\"unknown\":\"x\"}}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"params\":{\"durationSeconds\":1.5}}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"origin\":[]}", "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"origin\":{\"view\":123}}", "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"origin\":{\"view\":\"statistics:dns\",\"url\":123}}", "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"unknown\":true}", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DOCTOR_DIAGNOSIS\",\"tool\":\"PING\"}", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"extra\":1}}", "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"view\":\"other\"}}", "adminconsole.diagnostics.error.invalidRequest" }
        };
        for (String[] entry : invalid) {
            Request request = ControllerTestUtils.createRequest(entry[0], HttpMethod.POST,
                    "/api/adminconsole/diagnostic-tools/runs");
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.startRun(request, new Response()), entry[0]);
            assertEquals(entry[1], exception.getMessage(), entry[0]);
            String message = String.valueOf(exception.getMessage());
            assertTrue(!message.contains("Jackson") && !message.contains("Cannot deserialize"), message);
        }
        verifyNoInteractions(runService);

        String large = "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"" + "a".repeat(70_000) + "\"}";
        Request tooLarge = ControllerTestUtils.createRequest(large, HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        ServiceException exception = assertThrows(ServiceException.class,
                () -> controller.startRun(tooLarge, new Response()));
        assertEquals(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, exception.getHttpStatus());
        assertEquals(DiagnosticToolsControllerImpl.ERROR_BODY_TOO_LARGE, exception.getMessage());
    }

    @Test
    void startRunFallsBackToAdminActorWithoutSessionAndReturnsStructured409() {
        when(runService.startRun(any(), any())).thenReturn(run("run-1", DiagnosticRunState.RUNNING));
        Request request = ControllerTestUtils.createRequest(
                "{\"tool\":\"DOCTOR_DIAGNOSIS\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");

        controller.startRun(request, new Response());
        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(any(), actorCaptor.capture());
        assertEquals("admin", actorCaptor.getValue().getUser());
        assertEquals("adminconsole", actorCaptor.getValue().getSession());

        when(runService.startRun(any(), any())).thenThrow(
                new DiagnosticRunConflictException("adminconsole.diagnostics.error.conflictActiveDevice", "run-active", "device"));
        Response conflictResponse = new Response();
        Request conflictRequest = ControllerTestUtils.createRequest(
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        Object result = controller.startRun(conflictRequest, conflictResponse);
        assertEquals(HttpResponseStatus.CONFLICT, conflictResponse.getResponseStatus());
        assertTrue(result instanceof DiagnosticRunConflictResponse);
        DiagnosticRunConflictResponse conflict = (DiagnosticRunConflictResponse) result;
        assertEquals("adminconsole.diagnostics.error.conflictActiveDevice", conflict.getError());
        assertEquals("run-active", conflict.getActiveRunId());
        assertEquals("device", conflict.getReason());
    }

    @Test
    void getEndCancelAndMarkersUsePathIdHeader() {
        DiagnosticRun running = run("run-1", DiagnosticRunState.RUNNING);
        DiagnosticRun completed = run("run-1", DiagnosticRunState.COMPLETED);
        DiagnosticRun cancelled = run("run-1", DiagnosticRunState.CANCELLED);
        DiagnosticMarkersResponse markers = new DiagnosticMarkersResponse(running, List.of());
        when(runService.getRun("run-1")).thenReturn(running);
        when(runService.endRun(eq("run-1"), any())).thenReturn(completed);
        when(runService.cancelRun(eq("run-1"), any())).thenReturn(cancelled);
        when(runService.listMarkers("run-1")).thenReturn(markers);
        when(runService.addMarker(eq("run-1"), any(), any())).thenReturn(markers);
        Request request = mock(Request.class);
        when(request.getHeader("id")).thenReturn("run-1");

        assertEquals(running, controller.getRun(request, new Response()));
        assertEquals(completed, controller.endRun(request, new Response()));
        assertEquals(cancelled, controller.cancelRun(request, new Response()));
        assertEquals(markers, controller.getMarkers(request, new Response()));

        Request addRequest = ControllerTestUtils.createRequest(
                "{\"at\":\"2026-12-31T09:42:10Z\",\"label\":\"Wiedergabestart\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs/run-1/markers");
        addRequest.addRouteParameter("id", "run-1");
        assertEquals(markers, controller.addMarker(addRequest, new Response()));
        ArgumentCaptor<DiagnosticMarkerRequest> markerCaptor = ArgumentCaptor.forClass(DiagnosticMarkerRequest.class);
        verify(runService).addMarker(eq("run-1"), markerCaptor.capture(), any(DiagnosticActor.class));
        assertEquals("2026-12-31T09:42:10Z", markerCaptor.getValue().getAt());
        assertEquals("Wiedergabestart", markerCaptor.getValue().getLabel());

        Request emptyMarker = ControllerTestUtils.createRequest("{}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs/run-1/markers");
        emptyMarker.addRouteParameter("id", "run-1");
        controller.addMarker(emptyMarker, new Response());
        ArgumentCaptor<DiagnosticMarkerRequest> emptyCaptor = ArgumentCaptor.forClass(DiagnosticMarkerRequest.class);
        verify(runService, org.mockito.Mockito.times(2)).addMarker(eq("run-1"), emptyCaptor.capture(), any());
        assertNull(emptyCaptor.getValue().getAt());
        assertNull(emptyCaptor.getValue().getLabel());

        String[][] invalidMarkerBodies = {
                { "{bad", "adminconsole.diagnostics.error.invalidRequest" },
                { "[]", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"at\":123}", "adminconsole.diagnostics.error.invalidMarker" },
                { "{\"label\":123}", "adminconsole.diagnostics.error.invalidMarker" },
                { "{} trailing", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"label\":\"x\",\"extra\":1}", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"label\":\"a\",\"label\":\"b\"}", "adminconsole.diagnostics.error.invalidRequest" }
        };
        for (String[] entry : invalidMarkerBodies) {
            Request invalid = ControllerTestUtils.createRequest(entry[0], HttpMethod.POST,
                    "/api/adminconsole/diagnostic-tools/runs/run-1/markers");
            invalid.addRouteParameter("id", "run-1");
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.addMarker(invalid, new Response()), entry[0]);
            assertEquals(entry[1], exception.getMessage(), entry[0]);
        }
    }

    @Test
    void auditEndpointValidatesLimitAndReturnsEntries() {
        DiagnosticAuditResponse expected = new DiagnosticAuditResponse(List.of(
                new DiagnosticAuditEntry(Instant.parse("2026-12-31T09:00:00Z"), "START", "run-1",
                        "PING", null, "admin", "adminconsole")));
        when(runService.listAudit(10)).thenReturn(expected);
        Request request = mock(Request.class);
        when(request.getQueryStringMap()).thenReturn(Map.of("limit", "10"));
        assertEquals(expected, controller.getAudit(request, new Response()));
        verify(runService).listAudit(10);

        for (String invalid : List.of("abc", "0", "501")) {
            Request bad = mock(Request.class);
            when(bad.getQueryStringMap()).thenReturn(Map.of("limit", invalid));
            assertThrows(BadRequestException.class, () -> controller.getAudit(bad, new Response()));
        }
    }

    @Test
    void startRunNeverRecordsDeviceSessionAsAdminActor() {
        when(runService.startRun(any(), any())).thenReturn(run("run-1", DiagnosticRunState.RUNNING));
        Request request = ControllerTestUtils.createRequest(
                "{\"tool\":\"DOCTOR_DIAGNOSIS\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        request.putAttachment("transactionIdentifier", mock(Object.class));

        controller.startRun(request, new Response());

        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(any(), actorCaptor.capture());
        assertEquals("admin", actorCaptor.getValue().getUser());
        assertEquals("adminconsole", actorCaptor.getValue().getSession());
        assertNotNull(actorCaptor.getValue().getSession());
        verify(runService, never()).getRun(any());
    }

    @Test
    void startRunFallsBackToAdminActorForEveryoneToolWithoutSession() {
        when(runService.startRun(any(), any())).thenReturn(run("run-1", DiagnosticRunState.RUNNING));
        Request request = ControllerTestUtils.createRequest(
                "{\"tool\":\"DOCTOR_DIAGNOSIS\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        controller.startRun(request, new Response());
        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(any(), actorCaptor.capture());
        assertEquals("admin", actorCaptor.getValue().getUser());
        assertEquals("adminconsole", actorCaptor.getValue().getSession());
    }

    @Test
    void eventsEndpointValidatesStrictQueryAndNormalizesFilters() {
        DiagnosticEventsResponse expected = new DiagnosticEventsResponse("run-1", null,
                new DeviceEventQueryResult(List.of(), List.of(), null, false, 0));
        when(runService.listEvents(eq("run-1"), any(DiagnosticEventQuery.class))).thenReturn(expected);

        Request request = mock(Request.class);
        when(request.getHeader("id")).thenReturn("run-1");
        when(request.getQueryStringMap()).thenReturn(Map.of(
                "afterSeq", "5", "stage", "DNS_QUERY", "domain", "Example.COM", "limit", "25"));
        assertEquals(expected, controller.getEvents(request, new Response()));
        ArgumentCaptor<DiagnosticEventQuery> captor = ArgumentCaptor.forClass(DiagnosticEventQuery.class);
        verify(runService).listEvents(eq("run-1"), captor.capture());
        assertEquals(5L, captor.getValue().getAfterSeq());
        assertEquals(DeviceEventStage.DNS_QUERY, captor.getValue().getStage());
        assertEquals("example.com", captor.getValue().getDomain());
        assertEquals(25, captor.getValue().getLimit());

        Request empty = mock(Request.class);
        when(empty.getHeader("id")).thenReturn("run-1");
        when(empty.getQueryStringMap()).thenReturn(Map.of());
        when(runService.listEvents(eq("run-1"), any(DiagnosticEventQuery.class))).thenReturn(expected);
        controller.getEvents(empty, new Response());
        ArgumentCaptor<DiagnosticEventQuery> defaults = ArgumentCaptor.forClass(DiagnosticEventQuery.class);
        verify(runService, org.mockito.Mockito.times(2)).listEvents(eq("run-1"), defaults.capture());
        assertEquals(0L, defaults.getValue().getAfterSeq());
        assertNull(defaults.getValue().getStage());
        assertNull(defaults.getValue().getDomain());
        assertEquals(DiagnosticEventQuery.DEFAULT_LIMIT, defaults.getValue().getLimit());

        String[][] invalid = {
                { "unknown", "1" },
                { "afterSeq", "" }, { "afterSeq", "abc" }, { "afterSeq", "-1" },
                { "afterSeq", "+1" },
                { "stage", "" }, { "stage", "dns_query" }, { "stage", "UNKNOWN" },
                { "domain", "" }, { "domain", "bad domain" }, { "domain", "a/b" },
                { "domain", "https://example.com" },
                { "limit", "" }, { "limit", "abc" }, { "limit", "0" }, { "limit", "501" },
                { "limit", "+5" }
        };
        for (String[] entry : invalid) {
            Request bad = mock(Request.class);
            when(bad.getHeader("id")).thenReturn("run-1");
            when(bad.getQueryStringMap()).thenReturn(Map.of(entry[0], entry[1]));
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.getEvents(bad, new Response()), entry[0] + "=" + entry[1]);
            assertEquals("adminconsole.diagnostics.error.invalidRequest", exception.getMessage());
        }
        Request duplicate = mock(Request.class);
        when(duplicate.getHeader("id")).thenReturn("run-1");
        when(duplicate.getPath()).thenReturn(
                "/api/adminconsole/diagnostic-tools/runs/run-1/events?afterSeq=1&afterSeq=2");
        when(duplicate.getQueryStringMap()).thenReturn(Map.of("afterSeq", "1"));
        BadRequestException duplicateException = assertThrows(BadRequestException.class,
                () -> controller.getEvents(duplicate, new Response()));
        assertEquals("adminconsole.diagnostics.error.invalidRequest", duplicateException.getMessage());
        verify(runService, org.mockito.Mockito.times(2)).listEvents(eq("run-1"), any());
    }
}
