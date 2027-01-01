package org.eblocker.server.http.controller;

import io.netty.buffer.ByteBuf;
import org.eblocker.server.common.diagnostics.DeviceAnalysisComparisonResponse;
import org.eblocker.server.common.diagnostics.DeviceAnalysisExceptionResponse;
import org.eblocker.server.common.diagnostics.DeviceAnalysisSummary;
import org.eblocker.server.common.diagnostics.DeviceAnalysisTimelineResponse;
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

    DeviceAnalysisTimelineResponse getTimeline(Request request, Response response);

    DeviceAnalysisSummary getSummary(Request request, Response response);

    DeviceAnalysisComparisonResponse getComparison(Request request, Response response);

    DeviceAnalysisExceptionResponse getException(Request request, Response response);

    DeviceAnalysisExceptionResponse createException(Request request, Response response);

    DeviceAnalysisExceptionResponse deleteException(Request request, Response response);

    DeviceAnalysisExceptionResponse deleteExceptionByExceptionId(Request request, Response response);

    DiagnosticMarkersResponse renameMarker(Request request, Response response);

    DiagnosticMarkersResponse removeMarker(Request request, Response response);

    DiagnosticMarkersResponse setReferenceMarker(Request request, Response response);

    ByteBuf downloadRun(Request request, Response response);

    void deleteRun(Request request, Response response);
}
