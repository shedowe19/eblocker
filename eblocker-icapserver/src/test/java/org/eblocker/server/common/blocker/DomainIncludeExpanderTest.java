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
package org.eblocker.server.common.blocker;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DomainIncludeExpanderTest {

    @Test
    public void expandsSameOriginIncludesAndRejectsCrossOriginAndCycles() throws IOException {
        Map<String, String> remote = new HashMap<>();
        remote.put("https://lists.example.org/main.txt", "||main.example^\n!#include sub.txt\n!#include https://evil.example/ssrf.txt\n");
        remote.put("https://lists.example.org/sub.txt", "||sub.example^\n!#include main.txt\n");
        remote.put("https://evil.example/ssrf.txt", "||evil.example^\n");

        List<String> fetched = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DomainIncludeExpander.expand("https://lists.example.org/main.txt", url -> {
            fetched.add(url);
            String body = remote.get(url);
            if (body == null) {
                throw new IOException("not found: " + url);
            }
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }, out);

        String expanded = out.toString(StandardCharsets.UTF_8);
        Assertions.assertTrue(expanded.contains("||main.example^"));
        Assertions.assertTrue(expanded.contains("||sub.example^"));
        Assertions.assertFalse(expanded.contains("||evil.example^"));
        Assertions.assertEquals(List.of(
                "https://lists.example.org/main.txt",
                "https://lists.example.org/sub.txt"), fetched);
    }

    @Test
    public void enforcesConfiguredByteLimitAndSkipsLaterIncludes() throws IOException {
        Map<String, String> remote = new HashMap<>();
        remote.put("https://lists.example.org/main.txt", "||a.example^\n||b.example^\n!#include sub.txt\n");
        remote.put("https://lists.example.org/sub.txt", "||c.example^\n");

        List<String> fetched = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DomainIncludeExpander.expand("https://lists.example.org/main.txt", url -> {
            fetched.add(url);
            InputStream in = new ByteArrayInputStream(remote.get(url).getBytes(StandardCharsets.UTF_8));
            return in;
        }, out, 4, 64, 20);

        String expanded = out.toString(StandardCharsets.UTF_8);
        Assertions.assertTrue(expanded.contains("||a.example^"));
        Assertions.assertFalse(expanded.contains("||c.example^"));
        Assertions.assertEquals(List.of("https://lists.example.org/main.txt"), fetched);
    }

    @Test
    public void propagatesRootDownloadFailure() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IOException error = Assertions.assertThrows(IOException.class,
                () -> DomainIncludeExpander.expand("https://lists.example.org/missing.txt", url -> {
                    throw new IOException("404 Not Found: " + url);
                }, out));
        Assertions.assertTrue(error.getMessage().contains("404 Not Found"));
    }
}
