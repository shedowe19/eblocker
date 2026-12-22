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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.network;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

public class HostnameSanitizerTest {

    @Test
    public void testDecodeHexAndSanitize() {
        Assertions.assertEquals("My Phone",
                HostnameSanitizer.decodeHexAndSanitize(hex("My Phone")));
        Assertions.assertEquals("Büro 📱",
                HostnameSanitizer.decodeHexAndSanitize(hex("  Büro\t📱  ")));
        Assertions.assertEquals("My Phone",
                HostnameSanitizer.decodeHexAndSanitize(hex("My Phone").toUpperCase()));
    }

    @Test
    public void testInvalidHexOrUtf8() {
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize(null));
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize(""));
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize("abc"));
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize("zz"));
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize("ff"));
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize("c3"));
    }

    @Test
    public void testSanitizeRemovesControlsAndCollapsesWhitespace() {
        Assertions.assertEquals("Mein Phone",
                HostnameSanitizer.sanitize("  \tMein\nPhone\u0000  "));
        Assertions.assertEquals("Name 1",
                HostnameSanitizer.sanitize("Name\r\n1"));
        Assertions.assertEquals("ab",
                HostnameSanitizer.sanitize("a\u200Bb"));
        Assertions.assertNull(HostnameSanitizer.sanitize(" \t\n\u0000 "));
        Assertions.assertNull(HostnameSanitizer.sanitize(null));
    }

    @Test
    public void testLengthLimit() {
        String overlong = "a".repeat(100);
        Assertions.assertEquals("a".repeat(HostnameSanitizer.MAX_HOSTNAME_LENGTH),
                HostnameSanitizer.sanitize(overlong));
        Assertions.assertEquals(64, HostnameSanitizer.sanitize(overlong).length());

        String emojis = "😀".repeat(100);
        Assertions.assertEquals(64, HostnameSanitizer.sanitize(emojis).codePointCount(0, HostnameSanitizer.sanitize(emojis).length()));

        String maxHex = HexFormat.of().formatHex("x".repeat(255).getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals("x".repeat(64), HostnameSanitizer.decodeHexAndSanitize(maxHex));
        Assertions.assertNull(HostnameSanitizer.decodeHexAndSanitize(maxHex + "00"));
    }

    private static String hex(String value) {
        return HexFormat.of().formatHex(value.getBytes(StandardCharsets.UTF_8));
    }
}
