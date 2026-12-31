package org.eblocker.server.http.controller.impl;

import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.diagnostics.DiagnosticActor;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictException;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRunOrigin;
import org.eblocker.server.common.diagnostics.DiagnosticRunRequest;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticToolDescriptor;
import org.eblocker.server.common.diagnostics.DiagnosticToolRegistry;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.transaction.TransactionIdentifier;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    private SessionStore sessionStore;
    private DiagnosticToolsControllerImpl controller;

    @BeforeEach
    void setUp() {
        modeService = mock(DeveloperModeService.class);
        registry = mock(DiagnosticToolRegistry.class);
        runService = mock(DiagnosticRunService.class);
        sessionStore = mock(SessionStore.class);
        controller = new DiagnosticToolsControllerImpl(modeService, registry, runService, sessionStore);
    }

    private Request request() {
        return mock(Request.class);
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
    void allEndpointsRequireActiveDeveloperMode() {
        when(modeService.isActive()).thenReturn(false);
        Request request = mock(Request.class);
        Response response = new Response();

        ForbiddenException tools = assertThrows(ForbiddenException.class, () -> controller.getTools(request, response));
        assertEquals("adminconsole.developer.error.inactive", tools.getMessage());
        assertThrows(ForbiddenException.class, () -> controller.getRuns(request, response));
        assertThrows(ForbiddenException.class, () -> controller.startRun(request, response));
        assertThrows(ForbiddenException.class, () -> controller.getRun(request, response));
        assertThrows(ForbiddenException.class, () -> controller.endRun(request, response));
        assertThrows(ForbiddenException.class, () -> controller.cancelRun(request, response));

        verifyNoInteractions(registry, runService, sessionStore);
    }

    @Test
    void activeSessionListsToolsAndRuns() {
        when(modeService.isActive()).thenReturn(true);
        List<DiagnosticToolDescriptor> descriptors = List.of(
                new DiagnosticToolDescriptor("DEVICE_ANALYSIS", "name", "desc", true,
                        List.of("range"), org.eblocker.server.common.diagnostics.DiagnosticToolGating.DEVELOPER_MODE,
                        1800, "EVENT_TIMELINE", true));
        when(registry.getDescriptors()).thenReturn(descriptors);
        DiagnosticRunsResponse expected = new DiagnosticRunsResponse(List.of(run("run-1", DiagnosticRunState.RUNNING)), List.of());
        when(runService.listRuns(true, 0)).thenReturn(expected);
        Request request = mock(Request.class);
        when(request.getQueryStringMap()).thenReturn(Map.of("active", "true"));

        List<DiagnosticToolDescriptor> tools = controller.getTools(request, new Response());
        DiagnosticRunsResponse runs = controller.getRuns(request, new Response());

        assertEquals(descriptors, tools);
        assertEquals(expected, runs);
        verify(runService).listRuns(true, 0);
    }

    @Test
    void runsEndpointValidatesLimitAndPassesRecentFlag() {
        when(modeService.isActive()).thenReturn(true);
        Request request = mock(Request.class);
        when(request.getQueryStringMap()).thenReturn(Map.of("limit", "5"));
        when(runService.listRuns(false, 5)).thenReturn(new DiagnosticRunsResponse());

        controller.getRuns(request, new Response());
        verify(runService).listRuns(false, 5);

        Request invalid = mock(Request.class);
        when(invalid.getQueryStringMap()).thenReturn(Map.of("limit", "abc"));
        assertThrows(BadRequestException.class, () -> controller.getRuns(invalid, new Response()));
        Request zero = mock(Request.class);
        when(zero.getQueryStringMap()).thenReturn(Map.of("limit", "0"));
        assertThrows(BadRequestException.class, () -> controller.getRuns(zero, new Response()));
    }

    @Test
    void startRunDeserializesBodyAndPassesResolvedActor() {
        when(modeService.isActive()).thenReturn(true);
        DiagnosticRun expected = run("run-1", DiagnosticRunState.RUNNING);
        when(runService.startRun(any(DiagnosticRunRequest.class), any(DiagnosticActor.class))).thenReturn(expected);

        TransactionIdentifier transactionIdentifier = mock(TransactionIdentifier.class);
        Session session = mock(Session.class);
        when(session.getUserId()).thenReturn(7);
        when(session.getShortId()).thenReturn("abc12345");
        when(sessionStore.getSession(transactionIdentifier)).thenReturn(session);

        String body = "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\","
                + "\"params\":{\"preset\":\"1h\"},"
                + "\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer?tab=statistics&view=dns\"}}";
        Request request = ControllerTestUtils.createRequest(body, HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        request.putAttachment("transactionIdentifier", transactionIdentifier);

        Object result = controller.startRun(request, new Response());

        assertEquals(expected, result);
        ArgumentCaptor<DiagnosticRunRequest> requestCaptor = ArgumentCaptor.forClass(DiagnosticRunRequest.class);
        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(requestCaptor.capture(), actorCaptor.capture());
        assertEquals("DEVICE_ANALYSIS", requestCaptor.getValue().getTool());
        assertEquals("device-1", requestCaptor.getValue().getDeviceId());
        assertEquals(Map.of("preset", "1h"), requestCaptor.getValue().getParams());
        assertEquals("statistics:dns", requestCaptor.getValue().getOrigin().getView());
        assertEquals("/developer?tab=statistics&view=dns", requestCaptor.getValue().getOrigin().getUrl());
        assertEquals("user:7", actorCaptor.getValue().getUser());
        assertEquals("abc12345", actorCaptor.getValue().getSession());
    }

    @Test
    void startRunFallsBackToAdminActorWithoutSessionAndRejectsMissingBody() {
        when(modeService.isActive()).thenReturn(true);
        when(runService.startRun(any(), any())).thenReturn(run("run-1", DiagnosticRunState.RUNNING));
        Request request = ControllerTestUtils.createRequest(
                "{\"tool\":\"TOR_PROBE\",\"deviceId\":\"device-1\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");

        controller.startRun(request, new Response());

        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(any(), actorCaptor.capture());
        assertEquals("admin", actorCaptor.getValue().getUser());
        assertEquals("adminconsole", actorCaptor.getValue().getSession());

        Request missing = ControllerTestUtils.createRequest("", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        assertThrows(BadRequestException.class, () -> controller.startRun(missing, new Response()));
    }

    @Test
    void startRunReturnsStructured409WithActiveRunId() {
        when(modeService.isActive()).thenReturn(true);
        when(runService.startRun(any(), any())).thenThrow(
                new DiagnosticRunConflictException("adminconsole.diagnostics.error.conflictActiveDevice", "run-active", "device"));
        Response response = new Response();
        Request request = ControllerTestUtils.createRequest(
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");

        Object result = controller.startRun(request, response);

        assertEquals(HttpResponseStatus.CONFLICT, response.getResponseStatus());
        assertTrue(result instanceof DiagnosticRunConflictResponse);
        DiagnosticRunConflictResponse conflict = (DiagnosticRunConflictResponse) result;
        assertEquals("adminconsole.diagnostics.error.conflictActiveDevice", conflict.getError());
        assertEquals("run-active", conflict.getActiveRunId());
        assertEquals("device", conflict.getReason());
    }

    @Test
    void getEndAndCancelUsePathIdHeader() {
        when(modeService.isActive()).thenReturn(true);
        DiagnosticRun running = run("run-1", DiagnosticRunState.RUNNING);
        DiagnosticRun completed = run("run-1", DiagnosticRunState.COMPLETED);
        DiagnosticRun cancelled = run("run-1", DiagnosticRunState.CANCELLED);
        when(runService.getRun("run-1")).thenReturn(running);
        when(runService.endRun(eq("run-1"), any())).thenReturn(completed);
        when(runService.cancelRun(eq("run-1"), any())).thenReturn(cancelled);
        Request request = mock(Request.class);
        when(request.getHeader("id")).thenReturn("run-1");

        assertEquals(running, controller.getRun(request, new Response()));
        assertEquals(completed, controller.endRun(request, new Response()));
        assertEquals(cancelled, controller.cancelRun(request, new Response()));
        verify(runService).getRun("run-1");
        verify(runService).endRun(eq("run-1"), any(DiagnosticActor.class));
        verify(runService).cancelRun(eq("run-1"), any(DiagnosticActor.class));
    }

    @Test
    void sessionLookupFailuresFallBackToAdminActorWithoutLeakingIp() {
        when(modeService.isActive()).thenReturn(true);
        when(runService.startRun(any(), any())).thenReturn(run("run-1", DiagnosticRunState.RUNNING));
        TransactionIdentifier transactionIdentifier = mock(TransactionIdentifier.class);
        when(sessionStore.getSession(transactionIdentifier)).thenThrow(new RuntimeException("unknown device"));
        Request request = ControllerTestUtils.createRequest(
                "{\"tool\":\"TOR_PROBE\",\"deviceId\":\"device-1\"}", HttpMethod.POST,
                "/api/adminconsole/diagnostic-tools/runs");
        request.putAttachment("transactionIdentifier", transactionIdentifier);

        controller.startRun(request, new Response());

        ArgumentCaptor<DiagnosticActor> actorCaptor = ArgumentCaptor.forClass(DiagnosticActor.class);
        verify(runService).startRun(any(), actorCaptor.capture());
        assertEquals("admin", actorCaptor.getValue().getUser());
        assertEquals("adminconsole", actorCaptor.getValue().getSession());
        assertNotNull(actorCaptor.getValue().getSession());
        verify(runService, never()).getRun(any());
    }
}
