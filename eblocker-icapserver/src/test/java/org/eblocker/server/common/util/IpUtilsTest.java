/*
 * Copyright 2023 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.util;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.api.Assertions;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class IpUtilsTest {
    @Test
    public void testIsIpAddress() {
        Assertions.assertTrue(IpUtils.isIPAddress("1.2.3.4"));
        Assertions.assertTrue(IpUtils.isIPAddress("0.0.0.0"));
        Assertions.assertTrue(IpUtils.isIPAddress("::"));
        Assertions.assertTrue(IpUtils.isIPAddress("2603:1000::"));

        Assertions.assertFalse(IpUtils.isIPAddress(""));
        Assertions.assertFalse(IpUtils.isIPAddress("localhost"));
        Assertions.assertFalse(IpUtils.isIPAddress("1.2.3"));
        Assertions.assertFalse(IpUtils.isIPAddress("2603:1000::/25"));
    }

    @Test
    public void testIsIpRange() {
        Assertions.assertTrue(IpUtils.isIpRange("1.2.3.4/32"));
        Assertions.assertTrue(IpUtils.isIpRange("17.0.0.0/8"));
        Assertions.assertTrue(IpUtils.isIpRange("::/128"));
        Assertions.assertTrue(IpUtils.isIpRange("2603:1000::/25"));
        Assertions.assertFalse(IpUtils.isIpRange(""));
        Assertions.assertFalse(IpUtils.isIpRange("localhost/32"));
        Assertions.assertFalse(IpUtils.isIpRange("1.2.3"));
        Assertions.assertFalse(IpUtils.isIpRange("2603:1000::"));
    }

    @Test
    public void testShrinkRange() {
        Assertions.assertEquals("123.123.123.123/8", IpUtils.shrinkIpRange("123.123.123.123/0"));
        Assertions.assertEquals("123.123.123.123/8", IpUtils.shrinkIpRange("123.123.123.123/1"));
        Assertions.assertEquals("123.123.123.123/8", IpUtils.shrinkIpRange("123.123.123.123/2"));
        Assertions.assertEquals("123.123.123.123/8", IpUtils.shrinkIpRange("123.123.123.123/7"));
        Assertions.assertEquals("123.123.123.123/8", IpUtils.shrinkIpRange("123.123.123.123/8"));
        Assertions.assertEquals("123.123.123.123/9", IpUtils.shrinkIpRange("123.123.123.123/9"));
        Assertions.assertEquals("123.123.123.123/10", IpUtils.shrinkIpRange("123.123.123.123/10"));
        Assertions.assertEquals("123.123.123.123/31", IpUtils.shrinkIpRange("123.123.123.123/31"));
        Assertions.assertEquals("123.123.123.123/32", IpUtils.shrinkIpRange("123.123.123.123/32"));

        Assertions.assertEquals("2603:1000::/32", IpUtils.shrinkIpRange("2603:1000::/0"));
        Assertions.assertEquals("2603:1000::/32", IpUtils.shrinkIpRange("2603:1000::/25"));
        Assertions.assertEquals("2603:1000::/32", IpUtils.shrinkIpRange("2603:1000::/31"));
        Assertions.assertEquals("2603:1000::/32", IpUtils.shrinkIpRange("2603:1000::/32"));
        Assertions.assertEquals("2603:1000::/33", IpUtils.shrinkIpRange("2603:1000::/33"));
        Assertions.assertEquals("2603:1000::/64", IpUtils.shrinkIpRange("2603:1000::/64"));
    }

    @Test
    public void shrinkRangeNotAnIpAddress() {
        assertThrows(IllegalArgumentException.class, () -> {
            IpUtils.shrinkIpRange("localhost/7");
        });
    }

    @Test
    public void shrinkRangeNotANumber() {
        assertThrows(IllegalArgumentException.class, () -> {
            IpUtils.shrinkIpRange("1.2.3.4/a");
        });
    }

    @Test
    public void shrinkRangeBadFormat() {
        assertThrows(IllegalArgumentException.class, () -> {
            IpUtils.shrinkIpRange("1.2.3.4/5/6");
        });
    }
}
