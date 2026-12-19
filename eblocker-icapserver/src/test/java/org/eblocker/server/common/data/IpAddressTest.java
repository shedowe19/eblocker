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
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class IpAddressTest {

    @Test
    public void testParseIpv4() {
        Assertions.assertEquals(Ip4Address.class, IpAddress.parse("192.168.3.4").getClass());
    }

    @Test
    public void testParseIpv6() {
        Assertions.assertEquals(Ip6Address.class, IpAddress.parse("2001:db8:aaaa:bbbb:cccc:dddd:eeee:ffff").getClass());
    }

    @Test
    public void testParseNonIp() {
        assertThrows(IllegalArgumentException.class, () -> {
            IpAddress.parse("address");
        });
    }

    @Test
    public void testOfIpv4() {
        Assertions.assertEquals(Ip4Address.class, IpAddress.of(HexFormat.of().parseHex("c0a80304")).getClass());
    }

    @Test
    public void testOfIpv6() {
        Assertions.assertEquals(Ip6Address.class, IpAddress.of(HexFormat.of().parseHex("20010db8aaaabbbbccccddddeeeeffff")).getClass());
    }

    @Test
    public void testOfInvalidAddressLength() {
        assertThrows(IllegalArgumentException.class, () -> {
            IpAddress.of(new byte[5]);
        });
    }

    @Test
    public void testOfInetAddress4() throws UnknownHostException {
        Assertions.assertEquals(Ip4Address.class, IpAddress.of(InetAddress.getByName("192.168.3.4")).getClass());
    }

    @Test
    public void testOfInetAddress6() throws UnknownHostException {
        Assertions.assertEquals(Ip6Address.class, IpAddress.of(InetAddress.getByName("2001:0db8:aaaa:bbbb:cccc:dddd:eeee:ffff")).getClass());
    }

    @Test
    public void testEquals() {
        IpAddress a = Ip4Address.parse("192.168.3.4");
        IpAddress b = Ip4Address.parse("192.168.3.4");
        IpAddress c = Ip4Address.parse("192.168.3.5");
        IpAddress d = Ip6Address.parse("2001:0db8:aaaa:bbbb:cccc:dddd:eeee:ffff");
        IpAddress e = Ip6Address.parse("2001:0db8:aaaa:bbbb:cccc:dddd:eeee:ffff");
        IpAddress f = Ip6Address.parse("2001:0db8:aaaa:bbbb:cccc:dddd:eeee:fff0");

        Assertions.assertEquals(a, a);
        Assertions.assertEquals(a, b);
        Assertions.assertNotEquals(a, c);
        Assertions.assertNotEquals(a, d);
        Assertions.assertNotEquals(a, e);
        Assertions.assertNotEquals(a, f);
        Assertions.assertEquals(b, b);
        Assertions.assertNotEquals(b, c);
        Assertions.assertNotEquals(b, d);
        Assertions.assertNotEquals(b, e);
        Assertions.assertNotEquals(b, f);
        Assertions.assertEquals(c, c);
        Assertions.assertNotEquals(c, d);
        Assertions.assertNotEquals(c, e);
        Assertions.assertNotEquals(c, f);
        Assertions.assertEquals(d, d);
        Assertions.assertEquals(d, e);
        Assertions.assertNotEquals(d, f);
        Assertions.assertEquals(e, e);
        Assertions.assertNotEquals(e, f);
        Assertions.assertEquals(f, f);

        Assertions.assertNotEquals(a, new Object());
    }

    @Test
    public void testHashCode() {
        byte[] ip4 = HexFormat.of().parseHex("c0a80304");
        Assertions.assertEquals(Arrays.hashCode(ip4), IpAddress.of(ip4).hashCode());

        byte[] ip6 = HexFormat.of().parseHex("20010db8aaaabbbbccccddddeeeeffff");
        Assertions.assertEquals(Arrays.hashCode(ip6), IpAddress.of(ip6).hashCode());
    }

}
