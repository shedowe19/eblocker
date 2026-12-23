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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.controller;

import org.eblocker.server.common.data.CompressionMode;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.util.Map;

public interface FeatureController {
    CompressionMode getCompressionMode(Request request, Response response);

    CompressionMode setCompressionMode(Request request, Response response);

    Map<String, String> getHttpsShieldContentBlockerMode(Request request, Response response);

    Map<String, String> setHttpsShieldContentBlockerMode(Request request, Response response);

    Map<String, Boolean> getHttpsShieldMediaAdblock(Request request, Response response);

    Map<String, Boolean> setHttpsShieldMediaAdblock(Request request, Response response);

    Map<String, String> getHttpsShieldDownloadProtection(Request request, Response response);

    Map<String, String> setHttpsShieldDownloadProtection(Request request, Response response);

    Map<String, Object> getHttpsShieldVirusTotalKey(Request request, Response response);

    Map<String, Object> setHttpsShieldVirusTotalKey(Request request, Response response);

    Map<String, Object> deleteHttpsShieldVirusTotalKey(Request request, Response response);
}
