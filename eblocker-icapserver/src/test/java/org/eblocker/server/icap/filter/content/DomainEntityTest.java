/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.icap.filter.content;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class DomainEntityTest {
    @Test
    public void test() {
        DomainEntity entity = new DomainEntity("google.*");

        Assertions.assertTrue(entity.matches("google.com"));
        Assertions.assertTrue(entity.matches("google.co.uk"));
        Assertions.assertTrue(entity.matches("www.google.com"));
        Assertions.assertTrue(entity.matches("google.is.google.biz"));

        Assertions.assertFalse(entity.matches("google.evil.biz"));
        Assertions.assertFalse(entity.matches("www-google.com"));
        Assertions.assertFalse(entity.matches("localhost"));
        Assertions.assertFalse(entity.matches("google.tldnotfound"));
    }

    @Test
    public void testInvalidDomain() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DomainEntity("google.*").matches("let.me.google.this.4u");
        });
    }

    @Test
    public void testInvalidEntity() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DomainEntity("*.google.com");
        });
    }

    @Test
    public void testSpecificGenericFiltersNotSupported() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DomainEntity("*");
        });
    }

    @Test
    public void testEmptyEntity() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DomainEntity(".*");
        });
    }
}