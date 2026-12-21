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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.icap.filter;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

class FilterParserTest {

    @Test
    void parsesUtf8LinesAndDropsNullParserResults() throws Exception {
        List<String> parsedLines = new ArrayList<>();
        FilterParser parser = new FilterParser(() -> line -> {
            parsedLines.add(line);
            if (line.isEmpty()) {
                return null;
            }
            Filter filter = Mockito.mock(Filter.class);
            when(filter.getDefinition()).thenReturn(line);
            return filter;
        });
        String content = "||bücher.example^\r\n\r\n||例え.jp^\n";
        ByteArrayInputStream in = new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));

        List<Filter> filters = parser.parse(in);

        assertEquals(List.of("||bücher.example^", "", "||例え.jp^"), parsedLines);
        assertEquals(2, filters.size());
        assertEquals("||bücher.example^", filters.get(0).getDefinition());
        assertEquals("||例え.jp^", filters.get(1).getDefinition());
    }

    @Test
    void parseEmptyStreamReturnsEmptyList() throws Exception {
        FilterParser parser = new FilterParser(() -> line -> {
            throw new AssertionError("no line expected");
        });

        assertTrue(parser.parse(new ByteArrayInputStream(new byte[0])).isEmpty());
    }
}
