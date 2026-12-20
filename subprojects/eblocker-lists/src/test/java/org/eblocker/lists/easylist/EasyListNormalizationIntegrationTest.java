/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.lists.easylist;

import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.easylist.EasyListLineParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class EasyListNormalizationIntegrationTest {

    private Path directory;
    private Path source;

    @Before
    public void setUp() throws IOException {
        directory = Files.createTempDirectory("easylist-normalizer");
        source = directory.resolve("list.txt_src");
        Files.write(source, Arrays.asList(
                "! Title: test",
                "||example.com^$doc,domain=example.org",
                "",
                "   ",
                "\t",
                "@@||example.org^$generichide",
                "*$doc,ipaddress=178.16.53.131",
                "||com^$document,ipaddress=206.82.7.123",
                "||web.*.top^$doc,to=top,ipaddress=206.119.188.100",
                "! *$strict3p,ipaddress=::,domain=~localhost",
                "||literal.example/$price",
                "$script,redirect-rule=noop.js,domain=example.net"), StandardCharsets.UTF_8);
    }

    @After
    public void tearDown() throws IOException {
        Files.deleteIfExists(source);
        Files.deleteIfExists(directory);
    }

    @Test
    public void testValidatorNormalizesAndDropsRules() throws IOException {
        EasyListDescription description = new EasyListDescription("", source.toString(), 0, 3650, 100000, false, null);
        EasyListSyntaxValidator.verifyAndRepair(description);

        List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
        assertTrue(lines.contains("||example.com^$document,domain=example.org"));
        assertTrue(lines.contains("||literal.example/$price"));
        assertFalse(lines.stream().anyMatch(line -> line.contains("generichide")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("redirect-rule")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("ipaddress=")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("*$document")));
        assertFalse(lines.stream().anyMatch(line -> line.startsWith("||com^$document")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("$dummy")));
        assertFalse(lines.stream().anyMatch(line -> line.trim().isEmpty()));
        for (String line : lines) {
            if (line.startsWith("!") || line.startsWith("[")) {
                continue;
            }
            Filter filter = new EasyListLineParser().parseLine(line);
            assertNotNull("Line should parse: " + line, filter);
            assertFalse("Match-all CONTAINS rule: " + filter, filter.toString().contains("CONTAINS\t"));
        }
        assertEquals(3, lines.size());
    }
}
