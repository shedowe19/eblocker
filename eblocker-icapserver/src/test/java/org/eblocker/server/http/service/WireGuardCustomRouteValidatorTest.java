package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardCustomRouteValidatorTest {

    @Test
    void nonCustomModesRequireEmptyCustomList() {
        assertEquals(List.of(), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.FULL_TUNNEL, null));
        assertEquals(List.of(), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.FULL_TUNNEL, List.of()));
        assertEquals(List.of(), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.LAN_ONLY, List.of()));

        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.FULL_TUNNEL, List.of("10.0.0.0/8")));
        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.LAN_ONLY, List.of("10.0.0.0/8")));
        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.LAN_ONLY, Arrays.asList((String) null)));
    }

    @Test
    void customRequiresAtLeastOneEntry() {
        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, null));
        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, List.of()));
    }

    @Test
    void canonicalizesMixedCidrsAndDeduplicatesInStableOrder() {
        List<String> result = WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM,
                List.of("10.1.2.3/8", "FD00:0DB8:0000:0000:0000:0000:0000:0001/8",
                        "10.0.0.0/8", " 192.168.1.42/24 ", "fd00::/8", "0.0.0.0/0", "::/0"));
        assertEquals(List.of("10.0.0.0/8", "fd00::/8", "192.168.1.0/24", "0.0.0.0/0", "::/0"), result);
    }

    @Test
    void customAcceptsIpv6OnlyRoutesSincePhaseTwoB() {
        assertEquals(List.of("10.0.0.0/8", "::/0"), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, List.of("10.0.0.0/8", "::/0")));
        assertEquals(List.of("::/0"), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, List.of("::/0")));
        assertEquals(List.of("fd00::/8"), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, List.of("FD00:0:0:0::1/8")));
        assertEquals(List.of("fd00::/8", "2001:db8::/32"), WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, List.of("fd00::/8", "2001:db8::/32")));
    }

    @Test
    void rejectsInvalidEntries() {
        for (List<String> input : List.of(
                List.of("10.0.0.0/33"),
                List.of("10.0.0.0/8", "not-a-cidr"),
                List.of("10.0.0.0/8", ""),
                List.of("10.0.0.0/8", "   "),
                Arrays.asList("10.0.0.0/8", null),
                List.of("10.0.0.0/8, 192.168.0.0/16"),
                List.of("10.0.0.0/8\n192.168.0.0/16"),
                List.of("fd00::/129"))) {
            assertThrows(IllegalArgumentException.class,
                    () -> WireGuardCustomRouteValidator.validateAndNormalize(
                            WireGuardTunnelMode.CUSTOM, input),
                    "expected rejection for " + input);
        }
    }

    @Test
    void enforcesEntryLimitAndInputCharacterLimit() {
        List<String> maxEntries = new ArrayList<>();
        for (int i = 0; i < WireGuardCustomRouteValidator.MAX_ENTRIES; i++) {
            maxEntries.add("10." + (i / 256) + "." + (i % 256) + ".0/24");
        }
        assertEquals(WireGuardCustomRouteValidator.MAX_ENTRIES,
                WireGuardCustomRouteValidator.validateAndNormalize(WireGuardTunnelMode.CUSTOM, maxEntries).size());

        List<String> tooMany = new ArrayList<>(maxEntries);
        tooMany.add("172.16.0.0/12");
        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, tooMany));
    }

    @Test
    void enforcesTotalInputCharacterLimit() {
        // Valid entries padded with whitespace: each entry is valid after
        // trimming, but the raw input exceeds 4096 characters.
        List<String> tooLong = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            tooLong.add("10.0.0.0/24" + " ".repeat(60));
        }
        long total = tooLong.stream().mapToLong(String::length).sum();
        assertTrue(total > WireGuardCustomRouteValidator.MAX_INPUT_CHARS);
        assertThrows(IllegalArgumentException.class, () -> WireGuardCustomRouteValidator.validateAndNormalize(
                WireGuardTunnelMode.CUSTOM, tooLong));
    }

    @Test
    void helperMethodsValidateSingleCidrsAndSplitFamilies() {
        assertTrue(WireGuardCustomRouteValidator.isValidCidr("10.0.0.0/8"));
        assertTrue(WireGuardCustomRouteValidator.isValidCidr("fd00::/8"));
        assertFalse(WireGuardCustomRouteValidator.isValidCidr("bad"));
        assertFalse(WireGuardCustomRouteValidator.isValidCidr(null));
        assertEquals(List.of("10.0.0.0/8", "192.168.0.0/16"),
                WireGuardCustomRouteValidator.ipv4Entries(List.of("10.0.0.0/8", "fd00::/8", "192.168.0.0/16")));
        assertEquals(List.of("fd00::/8"),
                WireGuardCustomRouteValidator.ipv6Entries(List.of("10.0.0.0/8", "fd00::/8")));
    }
}
