package org.eblocker.server.common.data.wireguard;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Ipv4CidrTest {

    @Test
    void parsesAndCanonicalizesNetworkAddress() {
        assertEquals("10.0.0.0/8", Ipv4Cidr.parse("10.1.2.3/8").toString());
        assertEquals("172.16.0.0/12", Ipv4Cidr.parse("172.16.0.5/12").toString());
        assertEquals("192.168.1.0/24", Ipv4Cidr.parse("192.168.1.42/24").toString());
        assertEquals("0.0.0.0/0", Ipv4Cidr.parse("203.0.113.9/0").toString());
        assertEquals("10.13.13.7/32", Ipv4Cidr.parse("10.13.13.7/32").toString());
        assertEquals("169.254.0.0/16", Ipv4Cidr.parse("169.254.1.2/16").toString());
    }

    @Test
    void exposesPrefixAndNetworkAddress() {
        Ipv4Cidr cidr = Ipv4Cidr.parse("10.1.2.3/8");
        assertEquals(8, cidr.getPrefixLength());
        assertEquals("10.0.0.0", cidr.getNetworkAddress());
        assertTrue(cidr.contains(0x0A000001));
        assertFalse(cidr.contains(0x0B000001));
        assertTrue(cidr.contains(0x0AFFFFFF));
    }

    @Test
    void equalityAndHashCodeUseNetworkAndPrefix() {
        Ipv4Cidr first = Ipv4Cidr.parse("10.1.2.3/8");
        Ipv4Cidr second = Ipv4Cidr.parse("10.0.0.0/8");
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, Ipv4Cidr.parse("10.0.0.0/9"));
    }

    @Test
    void rejectsMalformedInput() {
        for (String value : new String[]{
                null, "", " ", "10.0.0.0", "10.0.0.0/", "/24", "10.0.0.0/33", "10.0.0.0/-1",
                "10.0.0.0/08", "10.0.0.0/24/1", "10.0.0.256/24", "10.0.01.0/24", "10.0.0/24",
                "10.0.0.0.0/24", "a.b.c.d/24", "10.0.0.0 /24", "10.0.0.0/24\n",
                "fd00::/8", "10.0.0.0/abc", "10.0.0.0/ 24", "10.0.0.0/+24"}) {
            assertThrows(IllegalArgumentException.class, () -> Ipv4Cidr.parse(value),
                    "expected rejection for " + value);
        }
    }
}
