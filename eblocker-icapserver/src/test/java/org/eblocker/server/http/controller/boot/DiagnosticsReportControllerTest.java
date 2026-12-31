/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.controller.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsManifest;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.service.diagnostics.DiagnosticsScope;
import org.eblocker.server.http.service.diagnostics.AnonymizationMode;
import org.eblocker.server.http.service.diagnostics.PreviewResponse;
import org.eblocker.server.http.service.diagnostics.PreviewSnippet;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class DiagnosticsReportControllerTest {
    private static final String IP_ADDRESS = "192.168.3.4";
    private static final String REPORT_PATH = "/api/adminconsole/diagnostics/report";
    private static final String PREVIEW_PATH = "/api/adminconsole/diagnostics/preview";
    private static final String DOWNLOAD_PATH = "/api/adminconsole/diagnostics/download";

    private DiagnosticsReportService reportService;
    private DiagnosticsReportController controller;

    @BeforeEach
    public void setUp() {
        reportService = Mockito.mock(DiagnosticsReportService.class);
        controller = new DiagnosticsReportController("eblocker-diagnostics-report.zip", reportService);
    }

    private Request request(HttpMethod method, String uri, String body) {
        ByteBuf content = body == null
                ? Unpooled.EMPTY_BUFFER
                : Unpooled.copiedBuffer(body, StandardCharsets.UTF_8);
        DefaultFullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, method, uri, content);
        return new Request(new InetSocketAddress(IP_ADDRESS, 48123), httpRequest, null,
                JsonHttpSerializer.standard());
    }

    @Test
    public void testStartGenerationWithProfile() throws IOException {
        Mockito.when(reportService.startGeneration(IP_ADDRESS, DiagnosticsProfile.DETAIL))
                .thenReturn(new DiagnosticsReportStatus("job-1", DiagnosticsProfile.DETAIL,
                        DiagnosticsJobState.RUNNING, null));
        Response response = new Response();

        DiagnosticsReportStatus status = controller.startReport(
                request(HttpMethod.POST, REPORT_PATH, "{\"profile\":\"DETAIL\"}"), response);

        Mockito.verify(reportService).startGeneration(IP_ADDRESS, DiagnosticsProfile.DETAIL);
        Assertions.assertEquals(HttpResponseStatus.ACCEPTED, response.getResponseStatus());
        Assertions.assertEquals("job-1", status.getJobId());
        Assertions.assertEquals(DiagnosticsProfile.DETAIL, status.getProfile());
        Assertions.assertEquals(DiagnosticsJobState.RUNNING, status.getState());

        JsonNode json = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(status));
        Assertions.assertEquals("job-1", json.get("jobId").asText());
        Assertions.assertEquals("DETAIL", json.get("profile").asText());
        Assertions.assertEquals("RUNNING", json.get("state").asText());
    }

    @Test
    public void testBodyLessPostDefaultsToShort() throws IOException {
        Mockito.when(reportService.startGeneration(Mockito.eq(IP_ADDRESS), Mockito.eq(DiagnosticsProfile.SHORT)))
                .thenReturn(new DiagnosticsReportStatus("job-short", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        Response response = new Response();

        controller.startReport(request(HttpMethod.POST, REPORT_PATH, null), response);

        Mockito.verify(reportService).startGeneration(IP_ADDRESS, DiagnosticsProfile.SHORT);
        Assertions.assertEquals(HttpResponseStatus.ACCEPTED, response.getResponseStatus());

        Mockito.clearInvocations(reportService);
        Response emptyObjectResponse = new Response();
        controller.startReport(request(HttpMethod.POST, REPORT_PATH, "{}"), emptyObjectResponse);
        Mockito.verify(reportService).startGeneration(IP_ADDRESS, DiagnosticsProfile.SHORT);
        Assertions.assertEquals(HttpResponseStatus.ACCEPTED, emptyObjectResponse.getResponseStatus());
    }

    @Test
    public void testInvalidProfileAndMalformedBodyReturnBadRequest() {
        BadRequestException invalid = Assertions.assertThrows(BadRequestException.class,
                () -> controller.startReport(request(HttpMethod.POST, REPORT_PATH, "{\"profile\":\"BOGUS\"}"),
                        new Response()));
        Assertions.assertEquals(400, invalid.getHttpStatus().code());
        Assertions.assertThrows(BadRequestException.class,
                () -> controller.startReport(request(HttpMethod.POST, REPORT_PATH, "{\"profile\":\"  \"}"),
                        new Response()));
        Assertions.assertThrows(BadRequestException.class,
                () -> controller.startReport(request(HttpMethod.POST, REPORT_PATH, "{not-json"),
                        new Response()));
        Mockito.verifyNoInteractions(reportService);
    }

    @Test
    public void testGetStatus() throws Exception {
        Mockito.when(reportService.getStatus())
                .thenReturn(new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null));
        DiagnosticsReportStatus idle = controller.getReportStatus(
                request(HttpMethod.GET, REPORT_PATH, null), new Response());
        Assertions.assertEquals(DiagnosticsJobState.NOT_STARTED, idle.getState());
        Assertions.assertNull(idle.getJobId());

        JsonNode idleJson = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(idle));
        Assertions.assertEquals("NOT_STARTED", idleJson.get("state").asText());
        Assertions.assertFalse(idleJson.has("jobId"));
        Assertions.assertFalse(idleJson.has("profile"));

        Mockito.when(reportService.getStatus())
                .thenReturn(new DiagnosticsReportStatus("job-2", DiagnosticsProfile.SUPPORT,
                        DiagnosticsJobState.RUNNING, null));
        DiagnosticsReportStatus running = controller.getReportStatus(
                request(HttpMethod.GET, REPORT_PATH, null), new Response());
        Assertions.assertEquals("job-2", running.getJobId());
        Assertions.assertEquals(DiagnosticsProfile.SUPPORT, running.getProfile());
        Assertions.assertEquals(DiagnosticsJobState.RUNNING, running.getState());
    }

    @Test
    public void testPreviewDelegatesAndPreservesErrors() throws Exception {
        Map<String, Integer> counts = Collections.singletonMap("secrets", 0);
        DiagnosticsManifest manifest = new DiagnosticsManifest(1, "report-1", DiagnosticsProfile.SHORT,
                DiagnosticsScope.MINIMAL, AnonymizationMode.AGGREGATE, "2026-12-31T12:00:00Z", "hash",
                Collections.emptyList(), counts, Collections.emptyList());
        PreviewResponse preview = new PreviewResponse("job-1", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.FINISHED, 100L, 2, manifest,
                List.of(new PreviewSnippet("overview", "Report overview", "Profile: SHORT", false)),
                List.of("SecretGuard: 0 secret span(s) excluded."));
        Mockito.when(reportService.getPreview()).thenReturn(preview);

        PreviewResponse result = controller.getPreview(request(HttpMethod.GET, PREVIEW_PATH, null), new Response());
        Assertions.assertSame(preview, result);
        JsonNode json = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(result));
        Assertions.assertEquals("job-1", json.get("jobId").asText());
        Assertions.assertEquals("FINISHED", json.get("state").asText());
        Assertions.assertEquals("SHORT", json.get("profile").asText());
        Assertions.assertEquals(100L, json.get("sizeBytes").asLong());
        Assertions.assertEquals(2, json.get("fileCount").asInt());
        Assertions.assertEquals("overview", json.get("snippets").get(0).get("id").asText());

        Mockito.doThrow(new ConflictException("diagnostics.report.notFinished"))
                .when(reportService).getPreview();
        ConflictException conflict = Assertions.assertThrows(ConflictException.class,
                () -> controller.getPreview(request(HttpMethod.GET, PREVIEW_PATH, null), new Response()));
        Assertions.assertEquals(409, conflict.getHttpStatus().code());

        Mockito.doThrow(new NotFoundException("diagnostics.report.notFound"))
                .when(reportService).getPreview();
        NotFoundException notFound = Assertions.assertThrows(NotFoundException.class,
                () -> controller.getPreview(request(HttpMethod.GET, PREVIEW_PATH, null), new Response()));
        Assertions.assertEquals(404, notFound.getHttpStatus().code());
    }

    @Test
    public void testDownloadRequiresMatchingJobIdAndSetsZipHeaders() throws IOException {
        byte[] report = new byte[]{1, 2, 3, 4};
        Mockito.when(reportService.downloadReport("job-1")).thenReturn(report);
        Response response = new Response();

        ByteBuf body = controller.getReport(
                request(HttpMethod.GET, DOWNLOAD_PATH + "?jobId=job-1", null), response);

        Assertions.assertArrayEquals(report, ByteBufUtil.getBytes(body));
        Assertions.assertEquals("application/zip", response.getHeader("Content-Type"));
        Assertions.assertEquals("attachment; filename=\"eblocker-diagnostics-report.zip\"",
                response.getHeader("Content-Disposition"));
        Assertions.assertEquals("no-store", response.getHeader("Cache-Control"));

        Mockito.when(reportService.downloadReport(null))
                .thenThrow(new NotFoundException("diagnostics.report.jobIdRequired"));
        NotFoundException missing = Assertions.assertThrows(NotFoundException.class,
                () -> controller.getReport(request(HttpMethod.GET, DOWNLOAD_PATH, null), new Response()));
        Assertions.assertEquals(404, missing.getHttpStatus().code());
        Mockito.verify(reportService).downloadReport(null);

        Mockito.when(reportService.downloadReport("wrong-job"))
                .thenThrow(new NotFoundException("diagnostics.report.notFound"));
        NotFoundException wrong = Assertions.assertThrows(NotFoundException.class,
                () -> controller.getReport(
                        request(HttpMethod.GET, DOWNLOAD_PATH + "?jobId=wrong-job", null), new Response()));
        Assertions.assertEquals(404, wrong.getHttpStatus().code());

        Mockito.when(reportService.downloadReport("job-running"))
                .thenThrow(new ConflictException("diagnostics.report.notFinished"));
        ConflictException conflict = Assertions.assertThrows(ConflictException.class,
                () -> controller.getReport(
                        request(HttpMethod.GET, DOWNLOAD_PATH + "?jobId=job-running", null), new Response()));
        Assertions.assertEquals(409, conflict.getHttpStatus().code());
    }

    @Test
    public void testCancelReturnsNoContent() {
        Response response = new Response();
        controller.cancelReport(request(HttpMethod.DELETE, REPORT_PATH, null), response);
        Mockito.verify(reportService).cancel();
        Assertions.assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
    }
}
