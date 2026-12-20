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
package org.eblocker.server.icap.filter.easylist;

import org.eblocker.server.icap.filter.Filter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class EasyListLineParserTest {

    @Test
    void blankAndWhitespaceDefinitionsReturnNull() {
        EasyListLineParser parser = new EasyListLineParser();
        assertNull(parser.parseLine(null));
        assertNull(parser.parseLine(""));
        assertNull(parser.parseLine("   "));
        assertNull(parser.parseLine("\t"));
        assertNull(parser.parseLine(" \t \r"));
    }

    @Test
    void realRuleStillParses() {
        Filter filter = new EasyListLineParser().parseLine("||example.org^");
        assertNotNull(filter);
        assertEquals("||example.org^", filter.getDefinition());
        assertEquals("example.org", filter.getDomain());
    }
}
