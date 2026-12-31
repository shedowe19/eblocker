package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.WireGuardSystemProbe;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.http.model.WireGuardIpv6Status;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPreflightServiceTest {

    private static final String ULA = "fd12:3456:789a:1::/64";

    private DeveloperModeService developerModeService;
    private DataSource dataSource;
    private WireGuardServerControlService controlService;
    private FeatureToggleRouter featureToggleRouter;
    private NetworkInterfaceWrapper networkInterface;
    private EblockerDnsServer dnsServer;
    private DynDnsService dynDnsService;
    private WireGuardSystemProbe probe;
    private Ip6PrefixMonitor ip6PrefixMonitor;
    private WireGuardPreflightService service;

    @BeforeEach
    void setUp() {
        developerModeService = Mockito.mock(DeveloperModeService.class);
        dataSource = Mockito.mock(DataSource.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        featureToggleRouter = Mockito.mock(FeatureToggleRouter.class);
        networkInterface = Mockito.mock(NetworkInterfaceWrapper.class);
        dnsServer = Mockito.mock(EblockerDnsServer.class);
        dynDnsService = Mockito.mock(DynDnsService.class);
        probe = Mockito.mock(WireGuardSystemProbe.class);
        ip6PrefixMonitor = Mockito.mock(Ip6PrefixMonitor.class);
        service = new WireGuardPreflightService(developerModeService, dataSource, controlService,
                featureToggleRouter, networkInterface, dnsServer, dynDnsService, probe, ip6PrefixMonitor);

        Mockito.when(developerModeService.isActive()).thenReturn(true);
        Mockito.when(controlService.getStatus()).thenReturn(status("down", true, true));
        Mockito.when(probe.isIpv4DefaultRoutePresent()).thenReturn(true);
        Mockito.when(probe.isWireGuardConfigDirPresent()).thenReturn(true);
        Mockito.when(probe.isIpv6ForwardingEnabled()).thenReturn(false);
        Mockito.when(probe.isIp6TablesNatAvailable()).thenReturn(false);
        Mockito.when(probe.isLocalDnsListenerReachable()).thenReturn(true);
        Mockito.doReturn(null).when(controlService).getUlaPrefix();
        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("2a00:1111::/64"));
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(false);
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(false);
        Mockito.when(dnsServer.isEnabled()).thenReturn(true);
        Mockito.when(dataSource.getOpenVpnServerState()).thenReturn(false);
        Mockito.when(dataSource.getAll(OpenVpnClientState.class)).thenReturn(List.of());
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42"));
    }

    private void enableHealthyFullIpv6() {
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(true);
        Mockito.when(probe.isIpv6ForwardingEnabled()).thenReturn(true);
        Mockito.when(probe.isIp6TablesNatAvailable()).thenReturn(true);
        Mockito.when(probe.isLocalDnsListenerReachable()).thenReturn(true);
        Mockito.doReturn(ULA).when(controlService).getUlaPrefix();
    }

    @Test
    void litePreflightPassesWithHealthyHostAndValidEndpoint() {
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertTrue(report.isPassed());
        assertFalse(report.isBlocked());
        assertEquals(0, report.getWarnings());
        assertFalse(report.isRequiresConfirmation());
        assertEquals("LITE", report.getTargetMode());
        assertEquals("AUS", report.getCurrentMode());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "developer_mode").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "openvpn_server").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "wireguard_module").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "wireguard_tools").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv4_default_route").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "endpoint").getStatus());
        assertEquals("FIXED_IP:203.0.113.42", check(report, "endpoint").getValue());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_lite_leak").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "dns").getStatus());
        assertNull(check(report, "ipv6_ula"));
        assertEquals("adminconsole.developer.wireguard.check.openvpn_server",
                check(report, "openvpn_server").getMessageKey());
    }

    @Test
    void preflightReportsAuthorizationStateAndWarnsForDeniedBoundPeers() {
        org.eblocker.server.common.data.wireguard.WireGuardPeer allowed =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        allowed.setId(1);
        allowed.setDeviceId("device:allowed");
        org.eblocker.server.common.data.wireguard.WireGuardPeer denied =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        denied.setId(2);
        denied.setDeviceId("device:denied");
        org.eblocker.server.common.data.wireguard.WireGuardPeer unbound =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        unbound.setId(3);
        Mockito.when(dataSource.getAll(org.eblocker.server.common.data.wireguard.WireGuardPeer.class))
                .thenReturn(List.of(allowed, denied, unbound));
        WireGuardAuthorizedRuntimePeerSelector selector =
                Mockito.mock(WireGuardAuthorizedRuntimePeerSelector.class);
        org.eblocker.server.common.data.Device allowedDevice =
                new org.eblocker.server.common.data.Device();
        allowedDevice.setId("device:allowed");
        allowedDevice.setWireGuardEnabled(true);
        org.eblocker.server.common.data.Device deniedDevice =
                new org.eblocker.server.common.data.Device();
        deniedDevice.setId("device:denied");
        UserService userService = Mockito.mock(UserService.class);
        Mockito.when(userService.getUserById(10)).thenReturn(
                new org.eblocker.server.common.data.UserModule(10, 1, "system", "SYSTEM",
                        null, null, true, null, null, null, null, null));
        org.eblocker.server.http.model.WireGuardPeerAuthorization allowedAuthorization =
                org.eblocker.server.http.model.WireGuardPeerAuthorization.fromDecision(allowed,
                        "device:allowed", true,
                        new WireGuardAuthorizationService(dataSource, userService)
                                .evaluateDevicePolicy(deviceWithSystemGrant(allowedDevice)));
        org.eblocker.server.http.model.WireGuardPeerAuthorization deniedAuthorization =
                org.eblocker.server.http.model.WireGuardPeerAuthorization.missingDevice(denied,
                        "device:denied");
        org.eblocker.server.http.model.WireGuardPeerAuthorization unboundAuthorization =
                org.eblocker.server.http.model.WireGuardPeerAuthorization.unbound(unbound);
        Mockito.when(selector.evaluate(allowed)).thenReturn(allowedAuthorization);
        Mockito.when(selector.evaluate(denied)).thenReturn(deniedAuthorization);
        Mockito.when(selector.evaluate(unbound)).thenReturn(unboundAuthorization);
        service.setWireGuardPeerSelector(selector);

        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);

        WireGuardPreflightCheck authorization = check(report, "authorization");
        assertEquals(org.eblocker.server.http.model.WireGuardPreflightCheck.WARN,
                authorization.getStatus());
        assertEquals("allowed=1,unbound=1,denied=1", authorization.getValue());
        assertEquals("adminconsole.developer.wireguard.check.authorization",
                authorization.getMessageKey());
        assertTrue(report.isRequiresConfirmation());
    }

    private org.eblocker.server.common.data.Device deviceWithSystemGrant(
            org.eblocker.server.common.data.Device device) {
        device.setDefaultSystemUser(10);
        device.setAssignedUser(10);
        device.setWireGuardEnabled(true);
        return device;
    }

    @Test
    void openvpnServerActiveBlocksPreflight() {
        Mockito.when(dataSource.getOpenVpnServerState()).thenReturn(true);
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertTrue(report.isBlocked());
        assertFalse(report.isPassed());
        assertEquals(WireGuardPreflightCheck.FAIL, check(report, "openvpn_server").getStatus());
        assertEquals("active", check(report, "openvpn_server").getValue());
    }

    @Test
    void fullPreflightPassesWithHealthyIpv6AndDnsPrerequisites() {
        enableHealthyFullIpv6();

        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertFalse(report.isBlocked());
        assertTrue(report.isPassed());
        assertEquals(0, report.getWarnings());
        assertFalse(report.isRequiresConfirmation());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "mode_supported").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_feature").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_global_address").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_forwarding").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_nat").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_ula").getStatus());
        assertEquals("present", check(report, "ipv6_ula").getValue());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_mtu").getStatus());
        assertEquals("1280", check(report, "ipv6_mtu").getValue());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "dns").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "dns_resolver").getStatus());
        assertNull(check(report, "ipv6_tunnel_deferred"));
        assertNull(check(report, "ipv6_lite_leak"));
        assertEquals("adminconsole.developer.wireguard.check.ipv6_ula",
                check(report, "ipv6_ula").getMessageKey());
        assertEquals("adminconsole.developer.wireguard.check.ipv6_mtu",
                check(report, "ipv6_mtu").getMessageKey());
        assertEquals("adminconsole.developer.wireguard.check.dns_resolver",
                check(report, "dns_resolver").getMessageKey());
    }

    @Test
    void fullPreflightIsHardBlockedWhenEachIpv6GateIsMissing() {
        enableHealthyFullIpv6();
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(false);
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_feature", "disabled");

        enableHealthyFullIpv6();
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(false);
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_global_address", "absent");

        enableHealthyFullIpv6();
        Mockito.when(probe.isIpv6ForwardingEnabled()).thenReturn(false);
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_forwarding", "disabled");

        enableHealthyFullIpv6();
        Mockito.when(probe.isIp6TablesNatAvailable()).thenReturn(false);
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_nat", "unavailable");
    }

    @Test
    void fullPreflightIsHardBlockedWhenDnsIsDisabledOrListenerUnreachable() {
        enableHealthyFullIpv6();
        Mockito.when(dnsServer.isEnabled()).thenReturn(false);
        WireGuardPreflightReport dnsDisabled = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertBlockedCheck(dnsDisabled, "dns", "disabled");
        assertFalse(dnsDisabled.isPassed());

        enableHealthyFullIpv6();
        Mockito.when(probe.isLocalDnsListenerReachable()).thenReturn(false);
        WireGuardPreflightReport unreachable = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertBlockedCheck(unreachable, "dns_resolver", "unreachable");
        assertFalse(unreachable.isPassed());
    }

    @Test
    void fullPreflightRejectsInvalidOrOverlappingUlaPrefixFromHelper() {
        enableHealthyFullIpv6();
        Mockito.doThrow(new IllegalArgumentException("invalid ULA")).when(controlService).getUlaPrefix();
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_ula", "invalid");

        enableHealthyFullIpv6();
        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("fd12:3456:789a:0::/63"));
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_ula", "overlap");

        enableHealthyFullIpv6();
        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("2a00:1111::/64"));
        WireGuardPreflightReport valid = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertFalse(valid.isBlocked());
        assertEquals(WireGuardPreflightCheck.PASS, check(valid, "ipv6_ula").getStatus());
        assertEquals("present", check(valid, "ipv6_ula").getValue());
    }

    @Test
    void fullPreflightUsesHelperUlaWithoutProbeFileAccessOrDataSourceMirror() {
        // Production path: /etc/wireguard is 0700 root:root so icapd cannot read
        // wg0.ip6; the helper is authoritative and DataSource mirror may be empty.
        enableHealthyFullIpv6();
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(null);
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertFalse(report.isBlocked());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_ula").getStatus());
        assertEquals("present", check(report, "ipv6_ula").getValue());

        // DataSource mirror is used as fallback when the helper reports no file
        // or is temporarily unavailable, and an invalid mirror is rejected.
        Mockito.doReturn(null).when(controlService).getUlaPrefix();
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ULA);
        WireGuardPreflightReport mirror = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertEquals(WireGuardPreflightCheck.PASS, check(mirror, "ipv6_ula").getStatus());
        assertEquals("present", check(mirror, "ipv6_ula").getValue());

        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn("fc00::/64");
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_ula", "invalid");

        // Invalid helper ULA fails closed even when a valid mirror exists.
        enableHealthyFullIpv6();
        Mockito.doThrow(new IllegalArgumentException("corrupt")).when(controlService).getUlaPrefix();
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ULA);
        assertBlockedCheck(service.evaluate(WireGuardExperimentMode.FULL, WireGuardExperimentMode.AUS),
                "ipv6_ula", "invalid");
    }

    @Test
    void fullPreflightMissingUlaReportsAbsentAndWillGenerate() {
        enableHealthyFullIpv6();
        Mockito.doReturn(null).when(controlService).getUlaPrefix();
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(null);
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertFalse(report.isBlocked());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_ula").getStatus());
        assertEquals("absent", check(report, "ipv6_ula").getValue());
    }

    @Test
    void ulaAcceptabilityChecksFormatAndLanOverlap() {
        assertFalse(service.isWireGuardUlaAcceptable(null));
        assertFalse(service.isWireGuardUlaAcceptable("fc00::/64"));
        assertFalse(service.isWireGuardUlaAcceptable("fd12:3456:789a:1::1/64"));
        assertTrue(service.isWireGuardUlaAcceptable(ULA));

        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("fd12:3456:789a:0::/63"));
        assertFalse(service.isWireGuardUlaAcceptable(ULA));
        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("2a00:1111::/64"));
        assertTrue(service.isWireGuardUlaAcceptable(ULA));

        // Interface-address fallback catches overlaps before Ip6PrefixMonitor is ready.
        Ip6Address lanAddress = Ip6Address.parse("fd12:3456:789a:1::abcd");
        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of());
        Mockito.when(networkInterface.getAddresses()).thenReturn(List.of(lanAddress));
        Mockito.when(networkInterface.getNetworkPrefixLength(lanAddress)).thenReturn(64);
        assertFalse(service.isWireGuardUlaAcceptable(ULA));
    }

    @Test
    void liteWithIpv6ActiveWarnsForLeakButFullWithoutPrerequisitesIsBlocked() {
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(true);

        WireGuardPreflightReport lite = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertFalse(lite.isBlocked());
        assertTrue(lite.isRequiresConfirmation());
        assertEquals(1, lite.getWarnings());
        assertEquals(WireGuardPreflightCheck.WARN, check(lite, "ipv6_lite_leak").getStatus());
        assertEquals("feature=true,global=true", check(lite, "ipv6_lite_leak").getValue());

        WireGuardPreflightReport full = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertTrue(full.isBlocked());
        assertEquals(WireGuardPreflightCheck.FAIL, check(full, "ipv6_forwarding").getStatus());
        assertEquals(WireGuardPreflightCheck.FAIL, check(full, "ipv6_nat").getStatus());
    }

    @Test
    void fullModeIsBlockedByOpenVpnServerAndMissingHelpersLikeLite() {
        enableHealthyFullIpv6();
        Mockito.when(dataSource.getOpenVpnServerState()).thenReturn(true);
        WireGuardPreflightReport openVpn = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertTrue(openVpn.isBlocked());
        assertEquals(WireGuardPreflightCheck.FAIL, check(openVpn, "openvpn_server").getStatus());

        Mockito.when(dataSource.getOpenVpnServerState()).thenReturn(false);
        Mockito.when(controlService.getStatus()).thenThrow(new IllegalStateException("missing"));
        WireGuardPreflightReport missing = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertTrue(missing.isBlocked());
        assertEquals(WireGuardPreflightCheck.FAIL, check(missing, "wireguard_helper").getStatus());
    }

    @Test
    void missingHelperModuleToolsAndRouteBlockPreflight() {
        Mockito.when(controlService.getStatus()).thenThrow(new IllegalStateException("missing"));
        Mockito.when(probe.isIpv4DefaultRoutePresent()).thenReturn(false);
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertTrue(report.isBlocked());
        assertEquals(WireGuardPreflightCheck.FAIL, check(report, "wireguard_helper").getStatus());
        assertEquals(WireGuardPreflightCheck.FAIL, check(report, "wireguard_module").getStatus());
        assertEquals(WireGuardPreflightCheck.FAIL, check(report, "wireguard_tools").getStatus());
        assertEquals(WireGuardPreflightCheck.FAIL, check(report, "ipv4_default_route").getStatus());
    }

    @Test
    void liteIpv6FactsAndStatusExposeLeakWarningWithoutTunnel() {
        enableHealthyFullIpv6();
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertEquals("enabled", check(report, "ipv6_feature").getValue());
        assertEquals("present", check(report, "ipv6_global_address").getValue());
        assertEquals("enabled", check(report, "ipv6_forwarding").getValue());
        assertEquals("available", check(report, "ipv6_nat").getValue());

        WireGuardIpv6Status ipv6 = service.getIpv6Status(WireGuardExperimentMode.LITE);
        assertTrue(ipv6.isAvailable());
        assertTrue(ipv6.isFeatureEnabled());
        assertTrue(ipv6.isGlobalAddressPresent());
        assertTrue(ipv6.isForwardingEnabled());
        assertTrue(ipv6.isNatAvailable());
        assertTrue(ipv6.isLeakWarning());
        assertFalse(ipv6.isDnsPushed());
        assertFalse(ipv6.isRoutingApi());
        assertEquals(ULA, ipv6.getPrefix());
    }

    @Test
    void fullIpv6StatusReportsPrefixDnsPushAndNoLeakWarning() {
        enableHealthyFullIpv6();
        WireGuardIpv6Status full = service.getIpv6Status(WireGuardExperimentMode.FULL);
        assertTrue(full.isAvailable());
        assertTrue(full.isRoutingApi());
        assertFalse(full.isLeakWarning());
        assertTrue(full.isDnsPushed());
        assertEquals(ULA, full.getPrefix());

        Mockito.when(dnsServer.isEnabled()).thenReturn(false);
        WireGuardIpv6Status dnsOff = service.getIpv6Status(WireGuardExperimentMode.FULL);
        assertFalse(dnsOff.isDnsPushed());
        assertFalse(dnsOff.isAvailable());

        assertFalse(service.getIpv6Status(WireGuardExperimentMode.LITE).isRoutingApi());
        assertFalse(service.getIpv6Status(WireGuardExperimentMode.AUS).isRoutingApi());
    }

    @Test
    void fullIpv6ReadyCheckRequiresAllGatesButAllowsAbsentUla() {
        assertFalse(service.isFullIpv6Ready());
        enableHealthyFullIpv6();
        assertTrue(service.isFullIpv6Ready());

        Mockito.doReturn(null).when(controlService).getUlaPrefix();
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(null);
        assertTrue(service.isFullIpv6Ready());

        Mockito.doThrow(new IllegalArgumentException("not-a-ula")).when(controlService).getUlaPrefix();
        assertFalse(service.isFullIpv6Ready());

        enableHealthyFullIpv6();
        Mockito.when(ip6PrefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("fd12:3456:789a:0::/63"));
        assertFalse(service.isFullIpv6Ready());
    }

    @Test
    void endpointMissingWarnsInvalidFailsAndDynDnsUnavailableWarns() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class)).thenReturn(null);
        WireGuardPreflightReport missing = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertFalse(missing.isBlocked());
        assertTrue(missing.isRequiresConfirmation());
        assertEquals(WireGuardPreflightCheck.WARN, check(missing, "endpoint").getStatus());

        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "not valid!"));
        WireGuardPreflightReport invalid = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertTrue(invalid.isBlocked());
        assertEquals(WireGuardPreflightCheck.FAIL, check(invalid, "endpoint").getStatus());

        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.EBLOCKER_DYN_DNS, null));
        Mockito.when(dynDnsService.isEnabled()).thenReturn(false);
        WireGuardPreflightReport dynDns = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertFalse(dynDns.isBlocked());
        assertEquals(WireGuardPreflightCheck.WARN, check(dynDns, "endpoint").getStatus());
    }

    @Test
    void ipv6EndpointIsAcceptedByPreflight() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "2001:DB8::42"));
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "endpoint").getStatus());
        assertEquals("FIXED_IP:2001:db8::42", check(report, "endpoint").getValue());
    }

    @Test
    void staleInterfaceWarnsAndActiveVpnConnectWarns() {
        Mockito.when(controlService.getStatus()).thenReturn(status("up", true, true));
        OpenVpnClientState state = new OpenVpnClientState();
        state.setState(OpenVpnClientState.State.ACTIVE);
        Mockito.when(dataSource.getAll(OpenVpnClientState.class)).thenReturn(List.of(state));

        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertFalse(report.isBlocked());
        assertEquals(WireGuardPreflightCheck.WARN, check(report, "stale_wireguard_interface").getStatus());
        assertEquals(WireGuardPreflightCheck.WARN, check(report, "vpn_connect").getStatus());
        assertEquals("1", check(report, "vpn_connect").getValue());
        assertEquals(2, report.getWarnings());
    }

    @Test
    void inactiveDeveloperModeFailsPreflightAndAusModeNeedsOnlyModeChecks() {
        Mockito.when(developerModeService.isActive()).thenReturn(false);
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertTrue(report.isBlocked());
        assertEquals(WireGuardPreflightCheck.FAIL, check(report, "developer_mode").getStatus());

        Mockito.when(developerModeService.isActive()).thenReturn(true);
        WireGuardPreflightReport aus = service.evaluate(WireGuardExperimentMode.AUS,
                WireGuardExperimentMode.LITE);
        assertTrue(aus.isPassed());
        assertTrue(check(aus, "openvpn_server") == null);
        assertTrue(check(aus, "mode_supported") != null);
        assertNull(check(aus, "ipv6_lite_leak"));
    }

    private void assertBlockedCheck(WireGuardPreflightReport report, String id, String expectedValue) {
        assertTrue(report.isBlocked(), "expected blocked preflight for " + id);
        assertFalse(report.isPassed());
        WireGuardPreflightCheck check = check(report, id);
        assertTrue(check != null, "expected check " + id);
        assertEquals(WireGuardPreflightCheck.FAIL, check.getStatus());
        assertEquals(expectedValue, check.getValue());
    }

    private WireGuardPreflightCheck check(WireGuardPreflightReport report, String id) {
        return report.getChecks().stream().filter(c -> id.equals(c.getId())).findFirst().orElse(null);
    }

    private WireGuardStatus status(String wg, boolean moduleAvailable, boolean toolsAvailable) {
        WireGuardStatus status = new WireGuardStatus("wg0", "active", wg, 0, "");
        status.setModuleAvailable(moduleAvailable);
        status.setToolsAvailable(toolsAvailable);
        return status;
    }
}
