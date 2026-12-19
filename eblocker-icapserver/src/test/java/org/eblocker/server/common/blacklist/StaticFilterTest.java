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
package org.eblocker.server.common.blacklist;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.stream.Collectors;

public class StaticFilterTest {

    @Test
    public void getSize() {
        Assertions.assertEquals(0, StaticFilter.FALSE.getSize());
    }

    @Test
    public void getDomains() {
        Assertions.assertEquals(Collections.emptyList(), StaticFilter.FALSE.getDomains().collect(Collectors.toList()));
    }

    @Test
    public void isBlocked() {
        Assertions.assertFalse(StaticFilter.FALSE.isBlocked("google.com").isBlocked());
        Assertions.assertTrue(StaticFilter.TRUE.isBlocked("google.com").isBlocked());
    }

    @Test
    public void getChildFilters() {
        Assertions.assertEquals(Collections.emptyList(), StaticFilter.FALSE.getChildFilters());
    }
}
