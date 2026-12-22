/*
 * Copyright 2026 eBlocker Open Source GmbH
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
package org.eblocker.server.common.data;

/**
 * Operating mode of the network-wide HTTPS shield content/header blocker.
 * <p>
 * OFF is the default because blocking third-party resources can break websites.
 * STANDARD blocks third-party scripts and strips fingerprinting headers.
 * STRICT additionally blocks third-party frames/XHR/fetch and removes
 * third-party cookies from requests and responses.
 */
public enum HttpsShieldMode {
    OFF,
    STANDARD,
    STRICT;

    public static HttpsShieldMode getDefault() {
        return OFF;
    }

    public static HttpsShieldMode failSafeValueOf(String mode) {
        if (mode == null) {
            return getDefault();
        }
        String trimmed = mode.trim();
        for (HttpsShieldMode candidate : values()) {
            if (candidate.name().equalsIgnoreCase(trimmed)) {
                return candidate;
            }
        }
        return getDefault();
    }
}
