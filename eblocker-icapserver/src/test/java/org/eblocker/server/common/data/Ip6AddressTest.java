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
package org.eblocker.server.common.data;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class Ip6AddressTest {

    @Test
    public void testParsing() {
        assertParse("20010db80001000200080800200c417a", "2001:db8:1:2:8:800:200c:417a");
        assertParse("20010db80000000000080800200c417a", "2001:db8::8:800:200c:417a");
        assertParse("FF010000000000000000000000000101", "FF01::101");
        assertParse("00010000000000000000000000000000", "1::");
        assertParse("00000000000000000000000000000001", "::1");
        assertParse("00000000000000000000000000000000", "::");

        assertParse("20010db8000000000001000000000001", "2001:db8:0:0:1:0:0:1");
        assertParse("20010db8000000000001000000000001", "2001:0db8:0:0:1:0:0:1");
        assertParse("20010db8000000000001000000000001", "2001:db8::1:0:0:1");
        assertParse("20010db8000000000001000000000001", "2001:db8::0:1:0:0:1");
        assertParse("20010db8000000000001000000000001", "2001:0db8::1:0:0:1");
        assertParse("20010db8000000000001000000000001", "2001:db8:0:0:1::1");
        assertParse("20010db8000000000001000000000001", "2001:db8:0000:0:1::1");
        assertParse("20010db8000000000001000000000001", "2001:DB8:0:0:1::1");
    }

    private void assertParse(String expectedHex, String ipAddress) {
        Assertions.assertArrayEquals(HexFormat.of().parseHex(expectedHex), Ip6Address.parse(ipAddress).getAddress());
    }

    @Test
    public void testParsingAmbiguousCollapsedZeros() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("1::1::1");
        });
    }

    @Test
    public void testParsingTooManyFieldsNoCollapsedZeros() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("2001:db8:0:0:0:800:200c:417a:abcd");
        });
    }

    @Test
    public void testParsingTooManyFieldsCollapsedZeros() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("2001:db8::800:200c:417a:dead:beef:dead");
        });
    }

    @Test
    public void testParsingTooLargeField() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("2001:db8:1:2:8:800:0200c:417a");
        });
    }

    @Test
    public void testParsingTooLargeField2() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("2001:db8:1::8:800:0200c:417a");
        });
    }

    @Test
    public void testParsingNonHexadecimalField() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("2001:db8:1:2:abcq:800:200c:417a");
        });
    }

    @Test
    public void testParsingNotEnoughFields() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("1:2:3:4:5:6:7");
        });
    }

    @Test
    public void testParsingEmptyString() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("");
        });
    }

    @Test
    public void testParsingTrailingGarbage() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("1:2:3:4:5:6:7:8::whatever");
        });
    }

    @Test
    public void testParsingLastFieldEmpty() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("1:2:3:4:5:6:7:");
        });
    }

    @Test
    public void testParsingLastFieldEmptyCollapsedZeros() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.parse("1:2:3::5:6:7:");
        });
    }

    @Test
    public void testOf() {
        Assertions.assertArrayEquals(HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f"), Ip6Address.of(HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f")).getAddress());
    }

    @Test
    public void testOfTooSmall() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.of(HexFormat.of().parseHex("000102030405060708090a0b0c0d0e"));
        });
    }

    @Test
    public void testOfTooLarge() {
        assertThrows(IllegalArgumentException.class, () -> {
            Ip6Address.of(HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f10"));
        });
    }

    @Test
    public void testToString() {
        assertToString("20010db8000000000001000000000001", "2001:db8::1:0:0:1");
        assertToString("20010db80001000200080800200c417a", "2001:db8:1:2:8:800:200c:417a");
        assertToString("20010db80000000000080800200c417a", "2001:db8::8:800:200c:417a");
        assertToString("FF010000000000000000000000000101", "ff01::101");
        assertToString("00010000000000000000000000000000", "1::");
        assertToString("00000000000000000000000000000001", "::1");
        assertToString("00000000000000000000000000000000", "::");
    }

    private void assertToString(String ipAddressHex, String expected) {
        Assertions.assertEquals(expected, Ip6Address.of(HexFormat.of().parseHex(ipAddressHex)).toString());
    }

    @Test
    public void testIsIpv4() {
        Assertions.assertFalse(Ip6Address.parse("::1").isIpv4());
    }

    @Test
    public void testIsIpv6() {
        Assertions.assertTrue(Ip6Address.parse("::1").isIpv6());
    }
}
