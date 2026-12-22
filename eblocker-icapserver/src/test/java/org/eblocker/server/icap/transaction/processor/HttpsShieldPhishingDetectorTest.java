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
package org.eblocker.server.icap.transaction.processor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpsShieldPhishingDetectorTest {

    @Test
    public void blocksCrossDomainHttpAndHttpsPasswordForms() {
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/login\"><input type=\"password\" name=\"pw\"></form>",
                "www.example.com"));
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form method=\"post\" action='http://phish.test/collect'><input name='user'><input type='PASSWORD'></form>",
                "www.example.com"));
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<FORM ACTION=\"HTTPS://EVIL.EXAMPLE/LOGIN\"><INPUT TYPE=\"PASSWORD\"></FORM>",
                "www.example.com"));
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"//evil.example/login\"><input type=\"password\"></form>",
                "example.com"));
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/login?next=x&amp;lang=en\"><input type=\"password\"></form>",
                "example.com"));
    }

    @Test
    public void allowsSameDomainSameSiteSubdomainRelativeEmptyAndMissingActions() {
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://www.example.com/login\"><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://accounts.example.com/login\"><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"/login\"><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"login\"><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"\"><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"#\"><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"?next=1\"><input type=\"password\"></form>",
                "www.example.com"));
    }

    @Test
    public void allowsFormsWithoutPasswordFieldOrPasswordInputOutsideForm() {
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/search\"><input type=\"text\" name=\"q\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/search\"><input type=\"email\"></form><input type=\"password\">",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<input type=\"password\"><form action=\"https://evil.example/login\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://www.example.com/login\"><input type=\"password\"></form>"
                        + "<form action=\"https://evil.example/login\"><input type=\"text\"></form>",
                "www.example.com"));
    }

    @Test
    public void ignoresFormsInsideCommentsScriptsAndStyles() {
        String html = "<!-- <form action=\"https://evil.example\"><input type=\"password\"></form> -->"
                + "<script>var s = '<form action=\"https://evil.example\"><input type=\"password\"></form>';</script>"
                + "<style>/* <form action=\"https://evil.example\"><input type=\"password\"></form> */</style>"
                + "<form action=\"/login\"><input type=\"password\"></form>";
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(html, "www.example.com"));
    }

    @Test
    public void handlesAttributeValuesWithGreaterThanAndOtherAttributes() {
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form data-note=\"a > b\" action=\"https://evil.example/login\" class=\"login\">"
                        + "<input placeholder=\"password\" type=\"password\" autocomplete=\"current-password\"></form>",
                "www.example.com"));
        assertTrue(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=https://evil.example/login><input type=password></form>",
                "www.example.com"));
    }

    @Test
    public void failsOpenOnUnclearOrMalformedHtmlAndMissingHost() {
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/login\"><input type=\"password\"", "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/login\" data-x=\"unterminated><input type=\"password\"></form>",
                "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"http://[invalid\"><input type=\"password\"></form>", "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"https://evil.example/login\"><input type=\"password\"></form>", null));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(null, "www.example.com"));
        assertFalse(HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(
                "<form action=\"javascript:alert(1)\"><input type=\"password\"></form>", "www.example.com"));
    }
}
