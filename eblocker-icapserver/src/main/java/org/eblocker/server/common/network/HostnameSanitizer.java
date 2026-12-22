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
package org.eblocker.server.common.network;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Decodes and sanitizes DHCP host names before they are used as device names.
 */
public final class HostnameSanitizer {
    public static final int MAX_HOSTNAME_LENGTH = 64;
    public static final int MAX_HEX_LENGTH = 255 * 2;

    private HostnameSanitizer() {
    }

    /**
     * Decodes a lowercase/uppercase hex string as UTF-8 and sanitizes the result.
     * Returns null if the hex string or UTF-8 content is invalid or the sanitized
     * host name is empty.
     */
    public static String decodeHexAndSanitize(String hex) {
        if (hex == null) {
            return null;
        }
        if (hex.isEmpty() || (hex.length() & 1) != 0 || hex.length() > MAX_HEX_LENGTH) {
            return null;
        }
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int high = Character.digit(hex.charAt(2 * i), 16);
            int low = Character.digit(hex.charAt(2 * i + 1), 16);
            if (high < 0 || low < 0) {
                return null;
            }
            bytes[i] = (byte) ((high << 4) | low);
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            String decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString();
            return sanitize(decoded);
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /**
     * Trims whitespace, removes control and formatting characters, collapses
     * whitespace and limits the length to MAX_HOSTNAME_LENGTH code points.
     */
    public static String sanitize(String hostname) {
        if (hostname == null) {
            return null;
        }
        StringBuilder result = new StringBuilder();
        boolean pendingSpace = false;
        int codePoints = 0;
        for (int i = 0; i < hostname.length(); ) {
            int codePoint = hostname.codePointAt(i);
            i += Character.charCount(codePoint);

            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                if (codePoints > 0) {
                    pendingSpace = true;
                }
                continue;
            }
            if (Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT) {
                continue;
            }

            if (pendingSpace) {
                if (codePoints >= MAX_HOSTNAME_LENGTH) {
                    break;
                }
                result.append(' ');
                codePoints++;
                pendingSpace = false;
            }
            if (codePoints >= MAX_HOSTNAME_LENGTH) {
                break;
            }
            result.appendCodePoint(codePoint);
            codePoints++;
        }
        return result.length() == 0 ? null : result.toString();
    }
}
