package org.eblocker.server.common.data.wireguard;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class Ipv6CidrTest {

    @Test
    void parsesAndCanonicalizesRfc5952NetworkForm() {
        assertEquals("fd00::/8", Ipv6Cidr.parse("FD00:0DB8:0000:0000:0000:0000:0000:0001/8").toString());
        assertEquals("2001:db8::/32", Ipv6Cidr.parse("2001:0DB8:0000:0000:0000:0000:0000:0001/32").toString());
        assertEquals("fd00:0:0:1::/64", Ipv6Cidr.parse("fd00:0:0:1:abcd:ef01:2345:6789/64").toString());
        assertEquals("fc00::/7", Ipv6Cidr.parse("fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff/7").toString());
        assertEquals("fe80::/10", Ipv6Cidr.parse("febf::1/10").toString());
        assertEquals("::/0", Ipv6Cidr.parse("2001:db8::1/0").toString());
        assertEquals("::/128", Ipv6Cidr.parse("::/128").toString());
        assertEquals("::1/128", Ipv6Cidr.parse("0:0:0:0:0:0:0:1/128").toString());
        assertEquals("2001:db8:0:1::1/128", Ipv6Cidr.parse("2001:db8:0:1:0:0:0:1/128").toString());
        assertEquals("2001:db8::1:0:0:1/128", Ipv6Cidr.parse("2001:db8:0:0:1:0:0:1/128").toString());
        assertEquals("fd00:0:0:1::/64", Ipv6Cidr.parse("fd00:0:0:1::5/64").toString());
    }

    @Test
    void compressesFirstLongestZeroRun() {
        // Run of 3 before run of 2 is compressed; the later run stays expanded.
        assertEquals("2001:db8::1:0:0/128",
                Ipv6Cidr.parse("2001:db8:0:0:0:1:0:0/128").toString());
        // Equal-length runs: first one wins.
        assertEquals("2001::1:0:0:2:3/128",
                Ipv6Cidr.parse("2001:0:0:1:0:0:2:3/128").toString());
        // A single zero group is never replaced by ::.
        assertEquals("2001:db8:0:1:2:3:4:5/128",
                Ipv6Cidr.parse("2001:db8:0:1:2:3:4:5/128").toString());
    }

    @Test
    void exposesPrefixAndEquality() {
        Ipv6Cidr first = Ipv6Cidr.parse("FD00:0DB8::1/8");
        Ipv6Cidr second = Ipv6Cidr.parse("fd00::/8");
        assertEquals(8, first.getPrefixLength());
        assertEquals("fd00::", first.getNetworkAddress());
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, Ipv6Cidr.parse("fd00::/16"));
    }

    @Test
    void rejectsMalformedZoneBracketAndPrefixInput() {
        for (String value : new String[]{
                null, "", " ", "fd00::/8 ", " fd00::/8", "fd00::", "fd00::/", "/64", "fd00::/129",
                "fd00::/-1", "fd00::/064", "fd00::/64/1", "fd00::1%eth0/64", "[fd00::1]/64",
                "10.0.0.0/8", "10.0.0.0/24", "gggg::/8", "2001:db8:::1/64", "1:2:3:4:5:6:7:8:9/128",
                "fd00::/abc", "fd00::/ 64", "fd00::/+64", "fd00::1 /64", "fd00::1/64\n"}) {
            assertThrows(IllegalArgumentException.class, () -> Ipv6Cidr.parse(value),
                    "expected rejection for " + value);
        }
    }
}
