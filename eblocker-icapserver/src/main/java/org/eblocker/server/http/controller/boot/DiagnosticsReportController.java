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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.service.diagnostics.PreviewResponse;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.io.IOException;

@Singleton
public class DiagnosticsReportController {

    private final DiagnosticsReportService diagnosticsReportService;
    private final String diagnosticsReportFile;

    @Inject
    public DiagnosticsReportController(@Named("diagnostics.report.file") String diagnosticsReportFile,
                                       DiagnosticsReportService diagnosticsReportService) {
        this.diagnosticsReportService = diagnosticsReportService;
        this.diagnosticsReportFile = diagnosticsReportFile;
    }

    public static class StartReportRequest {
        private final String profile;

        @JsonCreator
        public StartReportRequest(@JsonProperty("profile") String profile) {
            this.profile = profile;
        }

        public String getProfile() {
            return profile;
        }
    }

    @SuppressWarnings("unused")
    public DiagnosticsReportStatus startReport(Request request, Response response) throws IOException {
        DiagnosticsProfile profile = parseProfile(request);
        DiagnosticsReportStatus status = diagnosticsReportService.startGeneration(remoteAddress(request), profile);
        response.setResponseStatus(HttpResponseStatus.ACCEPTED);
        return status;
    }

    private DiagnosticsProfile parseProfile(Request request) {
        StartReportRequest body;
        try {
            body = request.getBodyAs(StartReportRequest.class);
        } catch (RuntimeException e) {
            throw new BadRequestException("diagnostics.report.invalidRequest");
        }
        if (body == null || body.getProfile() == null) {
            return DiagnosticsProfile.getDefault();
        }
        DiagnosticsProfile profile = DiagnosticsProfile.parseOrNull(body.getProfile());
        if (profile == null) {
            throw new BadRequestException("diagnostics.report.invalidProfile");
        }
        return profile;
    }

    private String remoteAddress(Request request) {
        if (request.getRemoteAddress() == null || request.getRemoteAddress().getAddress() == null) {
            return null;
        }
        return request.getRemoteAddress().getAddress().getHostAddress();
    }

    @SuppressWarnings("unused")
    public ByteBuf getReport(Request request, Response response) throws IOException {
        String jobId = request.getQueryStringMap().get("jobId");
        byte[] report = diagnosticsReportService.downloadReport(jobId);
        response.addHeader("Content-Type", "application/zip");
        response.addHeader("Content-Disposition", "attachment; filename=\"" + diagnosticsReportFile + "\"");
        response.addHeader("Cache-Control", "no-store");
        return Unpooled.wrappedBuffer(report);
    }

    @SuppressWarnings("unused")
    public DiagnosticsReportStatus getReportStatus(Request request, Response response) {
        return diagnosticsReportService.getStatus();
    }

    @SuppressWarnings("unused")
    public PreviewResponse getPreview(Request request, Response response) {
        return diagnosticsReportService.getPreview();
    }

    @SuppressWarnings("unused")
    public void cancelReport(Request request, Response response) {
        diagnosticsReportService.cancel();
        response.setResponseNoContent();
    }
}
