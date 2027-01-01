package org.eblocker.server.common.data.dns;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalDnsZoneValidatorTest {

    private static LocalDnsZone rule(String zone, String target) {
        LocalDnsZone rule = new LocalDnsZone();
        rule.setEnabled(true);
        rule.setZone(zone);
        rule.setTargetAddress(target);
        return rule;
    }

    @Test
    void normalizesZoneTargetAndPort() {
        LocalDnsZone input = rule(" FRITZ.Box. ", " 192.168.1.1 ");
        input.setDescription("  Router  ");
        List<LocalDnsZone> result = LocalDnsZoneValidator.validateAndNormalize(
                List.of(input), Set.of("192.168.1.2"));

        assertEquals(1, result.size());
        LocalDnsZone normalized = result.get(0);
        assertEquals("fritz.box.", normalized.getZone());
        assertEquals("192.168.1.1", normalized.getTargetAddress());
        assertEquals(53, normalized.getPort());
        assertEquals("  Router  ", normalized.getDescription());
        assertTrue(normalized.isEnabled());
        assertFalse(normalized.isAllowTor());
        assertFalse(normalized.isAllowVpn());
    }

    @Test
    void normalizesIPv6TargetsAndDropsBlankInterface() {
        LocalDnsZone ul = rule("lan.example", "FD00:0:0:0::1");
        ul.setInterfaceName("  ");
        LocalDnsZone normalized = LocalDnsZoneValidator.validateAndNormalize(ul, Collections.emptySet());
        assertEquals("fd00::1", normalized.getTargetAddress());
        assertNull(normalized.getInterfaceName());

        LocalDnsZone linkLocal = rule("link.example", "fe80::1");
        linkLocal.setPort(5353);
        linkLocal.setInterfaceName("eth0");
        LocalDnsZone normalizedLinkLocal = LocalDnsZoneValidator.validateAndNormalize(linkLocal, Collections.emptySet());
        assertEquals("fe80::1", normalizedLinkLocal.getTargetAddress());
        assertEquals("eth0", normalizedLinkLocal.getInterfaceName());
        assertEquals(5353, normalizedLinkLocal.getPort());
    }

    @Test
    void rejectsInvalidZones() {
        for (String zone : Arrays.asList(null, "", " ", ".", "*", "*.fritz.box", "fritz.*.box", ".fritz.box",
                "fritz..box", "fritz box", "-fritz.box", "fritz-.box", "fritz_box.box", "fritz$box",
                String.join("", Collections.nCopies(64, "a")) + ".box",
                String.join(".", Collections.nCopies(25, "abcdefghij")) + ".box")) {
            LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                    () -> LocalDnsZoneValidator.normalizeZone(zone), String.valueOf(zone));
            assertEquals(LocalDnsZoneValidator.ERROR_INVALID_ZONE, e.getCode());
        }
    }

    @Test
    void rejectsDuplicateZonesCaseInsensitively() {
        List<LocalDnsZone> zones = Arrays.asList(rule("fritz.box", "192.168.1.1"), rule("FRITZ.BOX.", "192.168.1.2"));
        LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                () -> LocalDnsZoneValidator.validateAndNormalize(zones, Collections.emptySet()));
        assertEquals(LocalDnsZoneValidator.ERROR_DUPLICATE, e.getCode());
    }

    @Test
    void rejectsPublicAndUnsupportedTargets() {
        for (String target : Arrays.asList(null, "", "not-an-ip", "8.8.8.8", "1.1.1.1", "2001:4860:4860::8888",
                "2001:db8::1", "192.0.2.1", "169.254.1.1", "0.0.0.0", "::", "224.0.0.1", "::ffff:192.168.1.1",
                "192.168.1.1:53", "[fd00::1]", "192.168.1.1%eth0")) {
            LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                    () -> LocalDnsZoneValidator.validateAndNormalize(rule("fritz.box", target), Collections.emptySet()),
                    String.valueOf(target));
            assertTrue(e.getCode().equals(LocalDnsZoneValidator.ERROR_INVALID_TARGET)
                            || e.getCode().equals(LocalDnsZoneValidator.ERROR_TARGET_NOT_ALLOWED),
                    "unexpected code " + e.getCode() + " for " + target);
        }
    }

    @Test
    void rejectsOwnAddressAndLoopbackServicePorts() {
        LocalDnsZoneValidationException own = assertThrows(LocalDnsZoneValidationException.class,
                () -> LocalDnsZoneValidator.validateAndNormalize(rule("fritz.box", "192.168.1.2"), Set.of("192.168.1.2")));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_OWN_ADDRESS, own.getCode());

        LocalDnsZoneValidationException own6 = assertThrows(LocalDnsZoneValidationException.class,
                () -> LocalDnsZoneValidator.validateAndNormalize(rule("fritz.box", "fd00::2"), Set.of("fd00::2")));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_OWN_ADDRESS, own6.getCode());

        for (int port : new int[]{53, 5300, 5354, 5355, 5360, 5400, 9053, 3128, 7443, 3140, 12347}) {
            LocalDnsZone loopback = rule("fritz.box", "127.0.0.1");
            loopback.setPort(port);
            LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                    () -> LocalDnsZoneValidator.validateAndNormalize(loopback, Collections.emptySet()), "port " + port);
            assertEquals(LocalDnsZoneValidator.ERROR_TARGET_LOOPBACK_SERVICE, e.getCode());
        }
        LocalDnsZone allowedLoopback = rule("fritz.box", "127.0.0.1");
        allowedLoopback.setPort(5353);
        assertEquals("127.0.0.1", LocalDnsZoneValidator.validateAndNormalize(allowedLoopback, Collections.emptySet()).getTargetAddress());
    }

    @Test
    void validatesLinkLocalInterfaceAndPortRange() {
        LocalDnsZone missingInterface = rule("fritz.box", "fe80::1");
        assertEquals(LocalDnsZoneValidator.ERROR_INTERFACE_REQUIRED,
                assertThrows(LocalDnsZoneValidationException.class,
                        () -> LocalDnsZoneValidator.validateAndNormalize(missingInterface, Collections.emptySet())).getCode());

        LocalDnsZone badInterface = rule("fritz.box", "fe80::1");
        badInterface.setInterfaceName("bad iface");
        assertEquals(LocalDnsZoneValidator.ERROR_INVALID_INTERFACE,
                assertThrows(LocalDnsZoneValidationException.class,
                        () -> LocalDnsZoneValidator.validateAndNormalize(badInterface, Collections.emptySet())).getCode());

        LocalDnsZone interfaceOnRfc1918 = rule("fritz.box", "192.168.1.1");
        interfaceOnRfc1918.setInterfaceName("eth0");
        assertEquals(LocalDnsZoneValidator.ERROR_INTERFACE_NOT_ALLOWED,
                assertThrows(LocalDnsZoneValidationException.class,
                        () -> LocalDnsZoneValidator.validateAndNormalize(interfaceOnRfc1918, Collections.emptySet())).getCode());

        for (int port : new int[]{0, -1, 65536}) {
            LocalDnsZone badPort = rule("fritz.box", "192.168.1.1");
            badPort.setPort(port);
            assertEquals(LocalDnsZoneValidator.ERROR_INVALID_PORT,
                    assertThrows(LocalDnsZoneValidationException.class,
                            () -> LocalDnsZoneValidator.validateAndNormalize(badPort, Collections.emptySet())).getCode());
        }
    }

    @Test
    void validatesDescriptionAndQueryNames() {
        LocalDnsZone tooLong = rule("fritz.box", "192.168.1.1");
        tooLong.setDescription("x".repeat(201));
        assertEquals(LocalDnsZoneValidator.ERROR_INVALID_DESCRIPTION,
                assertThrows(LocalDnsZoneValidationException.class,
                        () -> LocalDnsZoneValidator.validateAndNormalize(tooLong, Collections.emptySet())).getCode());

        LocalDnsZone control = rule("fritz.box", "192.168.1.1");
        control.setDescription("line1\nline2");
        assertEquals(LocalDnsZoneValidator.ERROR_INVALID_DESCRIPTION,
                assertThrows(LocalDnsZoneValidationException.class,
                        () -> LocalDnsZoneValidator.validateAndNormalize(control, Collections.emptySet())).getCode());

        assertEquals("testgeraet.fritz.box.", LocalDnsZoneValidator.normalizeQueryName(" Testgeraet.Fritz.Box. "));
        assertTrue(LocalDnsZoneValidator.isSubdomain("fritz.box.", "fritz.box."));
        assertTrue(LocalDnsZoneValidator.isSubdomain("fritz.box.", "device.fritz.box."));
        assertFalse(LocalDnsZoneValidator.isSubdomain("fritz.box.", "fritz.box.example.org."));
        assertFalse(LocalDnsZoneValidator.isSubdomain("fritz.box.", "notfritz.box."));
    }
}
