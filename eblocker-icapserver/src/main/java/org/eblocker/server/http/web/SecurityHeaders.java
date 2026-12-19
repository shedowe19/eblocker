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
package org.eblocker.server.http.web;

/**
 * Common HTTP security response headers shared by static file and API responses.
 */
public final class SecurityHeaders {
    public static final String X_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options";
    public static final String NOSNIFF = "nosniff";
    public static final String REFERRER_POLICY = "Referrer-Policy";
    public static final String SAME_ORIGIN = "same-origin";
    public static final String PERMISSIONS_POLICY = "Permissions-Policy";
    public static final String PERMISSIONS_POLICY_VALUE = "geolocation=(), camera=(), microphone=(), payment=(), usb=()";
    public static final String STRICT_TRANSPORT_SECURITY = "Strict-Transport-Security";
    public static final String HSTS_VALUE = "max-age=31536000";
    public static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";

    // Vue 3 + Vite SPAs (setup and advice) do not use inline scripts, so script-src can stay strict.
    // style-src allows inline styles because Vue binds style attributes dynamically.
    // frame-src allows https: because the advice page embeds an external promo iframe and setup
    // embeds the same-origin controlbar.
    private static final String VUE_CSP_BASE = "default-src 'self'; script-src 'self'; connect-src 'self'; "
            + "img-src 'self' data:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; "
            + "frame-src 'self' https:; ";
    public static final String CSP_SETUP = VUE_CSP_BASE + "frame-ancestors 'self'";
    public static final String CSP_ADVICE = VUE_CSP_BASE + "frame-ancestors *";
    // controlbar is embedded into arbitrary third-party pages via controlbar-inlay iframe.
    public static final String CSP_CONTROLBAR = VUE_CSP_BASE + "frame-ancestors *";
    // The dashboard runs same-origin API calls, SSL test listeners, setup/domain-check helper
    // endpoints over HTTP(S), and embeds search/blocker iframes (incl. external pages).
    public static final String CSP_DASHBOARD = "default-src 'self'; script-src 'self'; "
            + "style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; "
            + "connect-src 'self' https: http://setup.eblocker.org http://ipv6.eblocker.org "
            + "http://ads.domainblockercheck.eblocker.org http://tracker.domainblockercheck.eblocker.org "
            + "http://dnscheck.eblocker.org http://controlbar.eblocker.org https://setup.eblocker.org; "
            + "frame-src 'self' https: http:; frame-ancestors 'self'";
    public static final String CSP_SETTINGS = VUE_CSP_BASE + "frame-ancestors 'self'";

    private SecurityHeaders() {
    }

    public static void addBaseSecurityHeaders(Request request, Response response) {
        addIfAbsent(response, X_CONTENT_TYPE_OPTIONS, NOSNIFF);
        addIfAbsent(response, REFERRER_POLICY, SAME_ORIGIN);
        addIfAbsent(response, PERMISSIONS_POLICY, PERMISSIONS_POLICY_VALUE);
        if (request.isSecure()) {
            addIfAbsent(response, STRICT_TRANSPORT_SECURITY, HSTS_VALUE);
        }
    }

    public static void addIfAbsent(Response response, String name, String value) {
        if (!response.hasHeader(name)) {
            response.addHeader(name, value);
        }
    }
}
