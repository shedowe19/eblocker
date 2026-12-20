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
package org.eblocker.lists.util;

import com.google.common.base.Strings;
import org.apache.http.HttpResponse;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;

public class DefaultHttpClient implements HttpClient {

    private static final Logger log = LoggerFactory.getLogger(DefaultHttpClient.class);
    private static final int CONNECT_TIMEOUT_MILLIS = 30000;
    private static final int SOCKET_TIMEOUT_MILLIS = 60000;
    private static final int MAX_ATTEMPTS = 4;

    @Override
    public InputStream download(String url, String username, String password) throws IOException {
        IOException lastFailure = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return downloadOnce(url, username, password);
            } catch (HttpStatusException e) {
                lastFailure = e;
                if (!e.isRetryable() || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                log.warn("download attempt {} for {} failed ({}), retrying", attempt, url, e.toString());
                sleepBeforeRetry(attempt, e);
            } catch (IOException e) {
                lastFailure = e;
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                log.warn("download attempt {} for {} failed ({}), retrying", attempt, url, e.toString());
                sleepBeforeRetry(attempt, e);
            }
        }
        throw lastFailure;
    }

    private void sleepBeforeRetry(int attempt, IOException failure) throws IOException {
        try {
            Thread.sleep(1000L * attempt);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw failure;
        }
    }

    private InputStream downloadOnce(String url, String username, String password) throws IOException {
        log.debug("downloading {}", url);
        try (CloseableHttpClient client = HttpClients.createDefault()) {
            HttpGet request = new HttpGet(url);
            RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectTimeout(CONNECT_TIMEOUT_MILLIS)
                    .setConnectionRequestTimeout(CONNECT_TIMEOUT_MILLIS)
                    .setSocketTimeout(SOCKET_TIMEOUT_MILLIS)
                    .build();
            request.setConfig(requestConfig);
            request.setHeader("User-agent", "eBlockerLists/1.0");
            request.addHeader("Accept", "*/*");
            request.addHeader("Accept-Encoding", "gzip");
            request.addHeader("Cache-Control", "no-cache");
            request.addHeader("Pragma", "no-cache");
            if (!Strings.isNullOrEmpty(username)) {
                request.addHeader("Authorization", encodeBasicAuthzHeader(username, password));
            }
            HttpResponse response = client.execute(request);
            log.debug("downloaded {}: {} {}", url, response.getStatusLine().getStatusCode(), response.getStatusLine().getReasonPhrase());
            int status = response.getStatusLine().getStatusCode();
            if (status != 200) {
                throw new HttpStatusException("Could not download " + url + ". Status " + status + " returned", status);
            }

            return new ByteArrayInputStream(EntityUtils.toByteArray(response.getEntity()));
        }
    }

    private static class HttpStatusException extends IOException {
        private final int status;

        HttpStatusException(String message, int status) {
            super(message);
            this.status = status;
        }

        boolean isRetryable() {
            return status == 404 || status == 408 || status == 429 || status >= 500;
        }
    }

    private String encodeBasicAuthzHeader(String username, String password) {
        String usernamePassword = username + ":" + password;
        return "Basic " + Base64.getEncoder().encodeToString(usernamePassword.getBytes());
    }

}
