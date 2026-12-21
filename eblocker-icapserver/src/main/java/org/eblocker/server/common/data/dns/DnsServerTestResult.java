/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
package org.eblocker.server.common.data.dns;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public class DnsServerTestResult {
    private final boolean reachable;
    private final long responseTimeMs;
    private final String error;

    @JsonCreator
    public DnsServerTestResult(@JsonProperty("reachable") boolean reachable,
                               @JsonProperty("responseTimeMs") long responseTimeMs,
                               @JsonProperty("error") String error) {
        this.reachable = reachable;
        this.responseTimeMs = responseTimeMs;
        this.error = error;
    }

    public boolean isReachable() {
        return reachable;
    }

    public long getResponseTimeMs() {
        return responseTimeMs;
    }

    public String getError() {
        return error;
    }
}
