package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPreflightServiceTest {

    private DeveloperModeService developerModeService;
    private DataSource dataSource;
    private WireGuardServerControlService controlService;
    private FeatureToggleRouter featureToggleRouter;
    private NetworkInterfaceWrapper networkInterface;
    private EblockerDnsServer dnsServer;
    private DynDnsService dynDnsService;
    private WireGuardSystemProbe probe;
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
        service = new WireGuardPreflightService(developerModeService, dataSource, controlService,
                featureToggleRouter, networkInterface, dnsServer, dynDnsService, probe);

        Mockito.when(developerModeService.isActive()).thenReturn(true);
        Mockito.when(controlService.getStatus()).thenReturn(status("down", true, true));
        Mockito.when(probe.isIpv4DefaultRoutePresent()).thenReturn(true);
        Mockito.when(probe.isWireGuardConfigDirPresent()).thenReturn(true);
        Mockito.when(probe.isIpv6ForwardingEnabled()).thenReturn(false);
        Mockito.when(probe.isIp6TablesNatAvailable()).thenReturn(false);
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(false);
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(false);
        Mockito.when(dnsServer.isEnabled()).thenReturn(true);
        Mockito.when(dataSource.getOpenVpnServerState()).thenReturn(false);
        Mockito.when(dataSource.getAll(OpenVpnClientState.class)).thenReturn(List.of());
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42"));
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
        assertEquals("adminconsole.developer.wireguard.check.openvpn_server",
                check(report, "openvpn_server").getMessageKey());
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
    void fullModeIsSupportedInPhaseTwoAWithDeferredIpv6Warning() {
        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.AUS);
        assertFalse(report.isBlocked());
        assertTrue(report.isPassed());
        assertTrue(report.isRequiresConfirmation());
        assertEquals(1, report.getWarnings());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "mode_supported").getStatus());
        assertEquals("FULL", check(report, "mode_supported").getValue());
        WireGuardPreflightCheck deferred = check(report, "ipv6_tunnel_deferred");
        assertEquals(WireGuardPreflightCheck.WARN, deferred.getStatus());
        assertEquals("ipv4RoutingOnly", deferred.getValue());
        assertEquals("adminconsole.developer.wireguard.check.ipv6_tunnel_deferred",
                deferred.getMessageKey());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_lite_leak").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "openvpn_server").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "wireguard_module").getStatus());
    }

    @Test
    void fullModeWithIpv6ActiveWarnsForLeakAndDeferredTunnelWithoutHardGate() {
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(true);
        Mockito.when(probe.isIpv6ForwardingEnabled()).thenReturn(true);
        Mockito.when(probe.isIp6TablesNatAvailable()).thenReturn(true);

        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.FULL,
                WireGuardExperimentMode.LITE);
        assertFalse(report.isBlocked());
        assertTrue(report.isRequiresConfirmation());
        assertEquals(2, report.getWarnings());
        assertEquals(WireGuardPreflightCheck.WARN, check(report, "ipv6_tunnel_deferred").getStatus());
        assertEquals(WireGuardPreflightCheck.WARN, check(report, "ipv6_lite_leak").getStatus());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_feature").getStatus());
        assertEquals("enabled", check(report, "ipv6_feature").getValue());
        assertEquals(WireGuardPreflightCheck.PASS, check(report, "ipv6_nat").getStatus());

        WireGuardIpv6Status full = service.getIpv6Status(WireGuardExperimentMode.FULL);
        assertTrue(full.isRoutingApi());
        assertTrue(full.isLeakWarning());
        assertFalse(full.isDnsPushed());
        assertEquals(null, full.getPrefix());
        assertFalse(service.getIpv6Status(WireGuardExperimentMode.LITE).isRoutingApi());
        assertFalse(service.getIpv6Status(WireGuardExperimentMode.AUS).isRoutingApi());
    }

    @Test
    void fullModeIsBlockedByOpenVpnServerAndMissingHelpersLikeLite() {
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
    void ipv6ActiveNetworkProducesLiteLeakWarningAndFacts() {
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        Mockito.when(networkInterface.hasGlobalIp6Address()).thenReturn(true);
        Mockito.when(probe.isIpv6ForwardingEnabled()).thenReturn(true);
        Mockito.when(probe.isIp6TablesNatAvailable()).thenReturn(true);

        WireGuardPreflightReport report = service.evaluate(WireGuardExperimentMode.LITE,
                WireGuardExperimentMode.AUS);
        assertFalse(report.isBlocked());
        assertTrue(report.isRequiresConfirmation());
        assertEquals(1, report.getWarnings());
        WireGuardPreflightCheck leak = check(report, "ipv6_lite_leak");
        assertEquals(WireGuardPreflightCheck.WARN, leak.getStatus());
        assertEquals("feature=true,global=true", leak.getValue());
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
        assertEquals(null, ipv6.getPrefix());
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
