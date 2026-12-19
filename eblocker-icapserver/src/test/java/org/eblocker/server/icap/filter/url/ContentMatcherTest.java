/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.icap.filter.url;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class ContentMatcherTest {

    @Test
    public void testAcceptType() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[]{ "type/subtype" }, new String[0]);

        // test
        Assertions.assertFalse(matcher.matches("*/*", null));
        Assertions.assertFalse(matcher.matches("type/*", null));
        Assertions.assertTrue(matcher.matches("type/subtype", null));
        Assertions.assertFalse(matcher.matches("type/anothersubtype", null));

        // must never match
        Assertions.assertFalse(matcher.matches(null, null));
        Assertions.assertFalse(matcher.matches("", null));
    }

    @Test
    public void testAcceptAllTypes() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[]{ "*/*" }, new String[0]);

        // test
        Assertions.assertTrue(matcher.matches("*/*", null));
        Assertions.assertTrue(matcher.matches("type/*", null));
        Assertions.assertTrue(matcher.matches("type/subtype", null));

        // must never match
        Assertions.assertFalse(matcher.matches(null, null));
        Assertions.assertFalse(matcher.matches("", null));
    }

    @Test
    public void testAcceptAllSubTypes() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[]{ "type/*" }, new String[0]);

        // test
        Assertions.assertFalse(matcher.matches("*/*", null));
        Assertions.assertTrue(matcher.matches("type/*", null));
        Assertions.assertTrue(matcher.matches("type/subtype", null));
        Assertions.assertTrue(matcher.matches("type/anothersubtype", null));

        // must never match
        Assertions.assertFalse(matcher.matches(null, null));
        Assertions.assertFalse(matcher.matches("", null));
    }

    @Test
    public void testAcceptNothing() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[0], new String[0]);

        // test
        Assertions.assertFalse(matcher.matches("*/*", null));
        Assertions.assertFalse(matcher.matches("type/*", null));
        Assertions.assertFalse(matcher.matches("type/subtype", null));
        Assertions.assertFalse(matcher.matches("type/anothersubtype", null));

        // must never match
        Assertions.assertFalse(matcher.matches(null, null));
        Assertions.assertFalse(matcher.matches("", null));
    }

    @Test
    public void testMultipleAccept() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[]{ "type/subtype", "type/anothersubtype", "fancy/*" }, new String[0]);

        // test
        Assertions.assertFalse(matcher.matches("*/*", null));
        Assertions.assertFalse(matcher.matches("type/*", null));
        Assertions.assertTrue(matcher.matches("type/subtype", null));
        Assertions.assertTrue(matcher.matches("type/anothersubtype", null));
        Assertions.assertFalse(matcher.matches("type/unkown", null));
        Assertions.assertTrue(matcher.matches("fancy/*", null));
        Assertions.assertTrue(matcher.matches("fancy/pants", null));

        // must never match
        Assertions.assertFalse(matcher.matches(null, null));
        Assertions.assertFalse(matcher.matches("", null));
    }

    @Test
    public void testSuffix() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[0], new String[]{ "js" });

        // test
        Assertions.assertTrue(matcher.matches(null, "http://fancy.new.site/random.js"));
        Assertions.assertTrue(matcher.matches(null, "http://fancy.new.site/random.js?key=value"));
        Assertions.assertFalse(matcher.matches(null, "http://fancy.new.site/random.css"));
        Assertions.assertFalse(matcher.matches(null, "http://fancy.new.site/random.css?key=value"));
    }

    @Test
    public void testDisjunction() {
        // setup
        ContentMatcher matcher = new ContentMatcher(new String[]{ "application/javascript" }, new String[]{ "js" });

        // test
        Assertions.assertFalse(matcher.matches(null, null));
        Assertions.assertTrue(matcher.matches(null, "http://fancy.new.site/random.js"));
        Assertions.assertTrue(matcher.matches("application/javascript", null));
        Assertions.assertTrue(matcher.matches("application/javascript", "http://fancy.new.site/random.js"));
    }
}
