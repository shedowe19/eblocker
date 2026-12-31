package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only preflight evaluation for the WireGuard server experiment
 * (AUS/LITE/FULL), including the IPv6 facts surfaced to the UI and the IPv6
 * leak warning on IPv6-active networks. In Phase 2a FULL enables per-peer
 * IPv4 routing; the IPv6 tunnel, NAT66 and DNS push are Phase 2b, so FULL
 * warns that IPv6 remains inert and requires confirmation instead of hard
 * IPv6 gates. No host state is mutated here.
 */
@Singleton
public class WireGuardPreflightService {

    private final DeveloperModeService developerModeService;
    private final DataSource dataSource;
    private final WireGuardServerControlService controlService;
    private final FeatureToggleRouter featureToggleRouter;
    private final NetworkInterfaceWrapper networkInterface;
    private final EblockerDnsServer eblockerDnsServer;
    private final DynDnsService dynDnsService;
    private final WireGuardSystemProbe systemProbe;

    @Inject
    public WireGuardPreflightService(DeveloperModeService developerModeService,
                                     DataSource dataSource,
                                     WireGuardServerControlService controlService,
                                     FeatureToggleRouter featureToggleRouter,
                                     NetworkInterfaceWrapper networkInterface,
                                     EblockerDnsServer eblockerDnsServer,
                                     DynDnsService dynDnsService,
                                     WireGuardSystemProbe systemProbe) {
        this.developerModeService = developerModeService;
        this.dataSource = dataSource;
        this.controlService = controlService;
        this.featureToggleRouter = featureToggleRouter;
        this.networkInterface = networkInterface;
        this.eblockerDnsServer = eblockerDnsServer;
        this.dynDnsService = dynDnsService;
        this.systemProbe = systemProbe;
    }

    public WireGuardPreflightReport evaluate(WireGuardExperimentMode targetMode,
                                             WireGuardExperimentMode currentMode) {
        if (targetMode == null) {
            throw new IllegalArgumentException("WireGuard target mode is required.");
        }
        List<WireGuardPreflightCheck> checks = new ArrayList<>();

        boolean developerActive = developerModeService != null && developerModeService.isActive();
        add(checks, "developer_mode", developerActive ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                "inactive", developerActive ? "active" : "inactive");

        add(checks, "mode_supported", WireGuardPreflightCheck.PASS, "modeSupported", targetMode.name());

        if (targetMode == WireGuardExperimentMode.FULL) {
            // Phase 2a exposes FULL as IPv4 routing only; the dual-stack IPv6
            // tunnel, ULA/NAT66 and DNS push (with hard IPv6 prerequisites)
            // are Phase 2b. Keep the warning explicit and confirmable.
            add(checks, "ipv6_tunnel_deferred", WireGuardPreflightCheck.WARN,
                    "ipv6TunnelDeferred", "ipv4RoutingOnly");
        }

        if (targetMode != WireGuardExperimentMode.AUS) {
            boolean openVpnActive = dataSource != null && dataSource.getOpenVpnServerState();
            add(checks, "openvpn_server", openVpnActive ? WireGuardPreflightCheck.FAIL : WireGuardPreflightCheck.PASS,
                    "openvpnActive", openVpnActive ? "active" : "off");

            WireGuardStatus runtimeStatus = null;
            try {
                runtimeStatus = controlService != null ? controlService.getStatus() : null;
            } catch (RuntimeException e) {
                runtimeStatus = null;
            }
            add(checks, "wireguard_helper", runtimeStatus != null ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "helperUnavailable", runtimeStatus != null ? "available" : "unavailable");
            boolean moduleAvailable = runtimeStatus != null && runtimeStatus.isModuleAvailable();
            add(checks, "wireguard_module", moduleAvailable ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "moduleMissing", moduleAvailable ? "available" : "missing");
            boolean toolsAvailable = runtimeStatus != null && runtimeStatus.isToolsAvailable();
            add(checks, "wireguard_tools", toolsAvailable ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "toolsMissing", toolsAvailable ? "available" : "missing");

            boolean defaultRoute = systemProbe != null && systemProbe.isIpv4DefaultRoutePresent();
            add(checks, "ipv4_default_route", defaultRoute ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "ipv4DefaultRouteMissing", defaultRoute ? "present" : "missing");

            boolean configDir = systemProbe != null && systemProbe.isWireGuardConfigDirPresent();
            add(checks, "wireguard_config_dir", WireGuardPreflightCheck.PASS,
                    "configDir", configDir ? "present" : "missing");

            boolean staleInterface = runtimeStatus != null && "up".equalsIgnoreCase(runtimeStatus.getWg())
                    && currentMode == WireGuardExperimentMode.AUS;
            add(checks, "stale_wireguard_interface", staleInterface ? WireGuardPreflightCheck.WARN : WireGuardPreflightCheck.PASS,
                    "staleInterface", runtimeStatus != null && runtimeStatus.getWg() != null ? runtimeStatus.getWg() : "unknown");

            evaluateEndpoint(checks, targetMode);
            evaluateDns(checks);
            evaluateVpnConnect(checks);
        }

        evaluateIpv6(checks);

        WireGuardPreflightReport report = new WireGuardPreflightReport();
        report.setTargetMode(targetMode.name());
        report.setCurrentMode(currentMode != null ? currentMode.name() : WireGuardExperimentMode.AUS.name());
        report.setChecks(checks);
        int warnings = 0;
        boolean blocked = false;
        for (WireGuardPreflightCheck check : checks) {
            if (WireGuardPreflightCheck.FAIL.equals(check.getStatus())) {
                blocked = true;
            } else if (WireGuardPreflightCheck.WARN.equals(check.getStatus())) {
                warnings++;
            }
        }
        report.setWarnings(warnings);
        report.setBlocked(blocked);
        report.setPassed(!blocked);
        report.setRequiresConfirmation(!blocked && warnings > 0);
        return report;
    }

    private void evaluateEndpoint(List<WireGuardPreflightCheck> checks, WireGuardExperimentMode targetMode) {
        WireGuardEndpointConfig endpoint = dataSource != null
                ? dataSource.get(WireGuardEndpointConfig.class) : null;
        if (endpoint == null || endpoint.getType() == null) {
            add(checks, "endpoint", WireGuardPreflightCheck.WARN, "endpointMissing", "not configured");
            return;
        }
        try {
            WireGuardEndpointConfig normalized = WireGuardEndpointValidator.normalize(endpoint);
            if (normalized.getType() == WireGuardEndpointType.EBLOCKER_DYN_DNS) {
                boolean available = dynDnsService != null && dynDnsService.isEnabled()
                        && dynDnsService.getHostname() != null
                        && WireGuardEndpointValidator.isValidDomainName(dynDnsService.getHostname());
                add(checks, "endpoint", available ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.WARN,
                        "endpointEblockerDynDnsUnavailable",
                        available ? "EBLOCKER_DYN_DNS" : "eBlocker DynDNS unavailable");
                return;
            }
            add(checks, "endpoint", WireGuardPreflightCheck.PASS, "endpointValid",
                    normalized.getType().name() + ":" + normalized.getHost());
        } catch (IllegalArgumentException e) {
            add(checks, "endpoint", WireGuardPreflightCheck.FAIL, "endpointInvalid", "invalid");
        }
    }

    private void evaluateDns(List<WireGuardPreflightCheck> checks) {
        boolean dnsEnabled = eblockerDnsServer != null && eblockerDnsServer.isEnabled();
        // Phase 2a (Lite and Full) never pushes DNS; Full DNS push is Phase
        // 2b. Record the fact without creating a hard gate.
        add(checks, "dns", WireGuardPreflightCheck.PASS, "dnsNotPushedInPhase2a",
                dnsEnabled ? "enabled" : "disabled");
    }

    private void evaluateVpnConnect(List<WireGuardPreflightCheck> checks) {
        List<OpenVpnClientState> clients = dataSource != null
                ? dataSource.getAll(OpenVpnClientState.class) : null;
        int active = 0;
        if (clients != null) {
            for (OpenVpnClientState client : clients) {
                if (client != null && client.getState() == OpenVpnClientState.State.ACTIVE) {
                    active++;
                }
            }
        }
        add(checks, "vpn_connect", active > 0 ? WireGuardPreflightCheck.WARN : WireGuardPreflightCheck.PASS,
                "vpnConnectActive", Integer.toString(active));
    }

    private void evaluateIpv6(List<WireGuardPreflightCheck> checks) {
        boolean featureEnabled = featureToggleRouter != null && featureToggleRouter.isIp6Enabled();
        boolean globalAddress = networkInterface != null && networkInterface.hasGlobalIp6Address();
        boolean forwarding = systemProbe != null && systemProbe.isIpv6ForwardingEnabled();
        boolean nat = systemProbe != null && systemProbe.isIp6TablesNatAvailable();

        add(checks, "ipv6_feature", WireGuardPreflightCheck.PASS, "ipv6Feature",
                featureEnabled ? "enabled" : "disabled");
        add(checks, "ipv6_global_address", WireGuardPreflightCheck.PASS, "ipv6GlobalAddress",
                globalAddress ? "present" : "absent");
        add(checks, "ipv6_forwarding", WireGuardPreflightCheck.PASS, "ipv6Forwarding",
                forwarding ? "enabled" : "disabled");
        add(checks, "ipv6_nat", WireGuardPreflightCheck.PASS, "ipv6Nat",
                nat ? "available" : "unavailable");
        boolean leakRisk = featureEnabled || globalAddress;
        add(checks, "ipv6_lite_leak", leakRisk ? WireGuardPreflightCheck.WARN : WireGuardPreflightCheck.PASS,
                "ipv6LiteLeak", "feature=" + featureEnabled + ",global=" + globalAddress);
    }

    /**
     * IPv6 tunnel/DNS/NAT66 are Phase 2b; Phase 2a status keeps them inactive
     * and reports the read-only host facts plus the leak warning for both
     * Lite and Phase 2a Full.
     */

    public WireGuardIpv6Status getIpv6Status(WireGuardExperimentMode mode) {
        boolean featureEnabled = featureToggleRouter != null && featureToggleRouter.isIp6Enabled();
        boolean globalAddress = networkInterface != null && networkInterface.hasGlobalIp6Address();
        boolean forwarding = systemProbe != null && systemProbe.isIpv6ForwardingEnabled();
        boolean nat = systemProbe != null && systemProbe.isIp6TablesNatAvailable();
        WireGuardIpv6Status status = new WireGuardIpv6Status();
        status.setFeatureEnabled(featureEnabled);
        status.setGlobalAddressPresent(globalAddress);
        status.setForwardingEnabled(forwarding);
        status.setNatAvailable(nat);
        status.setAvailable(featureEnabled && globalAddress);
        status.setPrefix(null);
        status.setDnsPushed(false);
        status.setRoutingApi(mode == WireGuardExperimentMode.FULL);
        status.setLeakWarning(featureEnabled || globalAddress);
        return status;
    }

    private void add(List<WireGuardPreflightCheck> checks, String id, String status, String keySuffix, String value) {
        checks.add(new WireGuardPreflightCheck(id, status,
                "adminconsole.developer.wireguard.check." + id, value));
    }
}
