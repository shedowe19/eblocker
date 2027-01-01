package org.eblocker.server.http.controller;

import org.eblocker.server.common.diagnostics.DiagnosticAuditResponse;
import org.eblocker.server.common.diagnostics.DiagnosticEventsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticMarkersResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticToolDescriptor;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.util.List;

public interface DiagnosticToolsController {

    List<DiagnosticToolDescriptor> getTools(Request request, Response response);

    DiagnosticRunsResponse getRuns(Request request, Response response);

    Object startRun(Request request, Response response);

    Object startTorProbeRun(Request request, Response response);

    DiagnosticRun getRun(Request request, Response response);

    DiagnosticRun endRun(Request request, Response response);

    DiagnosticRun cancelRun(Request request, Response response);

    DiagnosticRun returnRun(Request request, Response response);

    DiagnosticMarkersResponse getMarkers(Request request, Response response);

    DiagnosticMarkersResponse addMarker(Request request, Response response);

    DiagnosticEventsResponse getEvents(Request request, Response response);

    DiagnosticAuditResponse getAudit(Request request, Response response);
}
