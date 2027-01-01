package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.WireGuardSystemProbe;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.common.util.Ip6Utils;
import org.eblocker.server.http.model.WireGuardIpv6Status;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardStatus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Read-only preflight evaluation for the WireGuard server experiment
 * (AUS/LITE/FULL). Full mode runs the dual-stack IPv6 tunnel with DNS push, so
 * Full is hard-gated on IPv6 feature, a global IPv6 address on eth0, IPv6
 * forwarding, ip6tables NAT66, DNS enabled/reachable and valid ULA/MTU
 * prerequisites. Lite remains IPv4-only and only warns about IPv6 leaks on
 * IPv6-active networks. No host state is mutated here.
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
    private final Ip6PrefixMonitor ip6PrefixMonitor;
    private WireGuardAuthorizedRuntimePeerSelector wireGuardPeerSelector;

    @Inject
    public WireGuardPreflightService(DeveloperModeService developerModeService,
                                     DataSource dataSource,
                                     WireGuardServerControlService controlService,
                                     FeatureToggleRouter featureToggleRouter,
                                     NetworkInterfaceWrapper networkInterface,
                                     EblockerDnsServer eblockerDnsServer,
                                     DynDnsService dynDnsService,
                                     WireGuardSystemProbe systemProbe,
                                     Ip6PrefixMonitor ip6PrefixMonitor) {
        this.developerModeService = developerModeService;
        this.dataSource = dataSource;
        this.controlService = controlService;
        this.featureToggleRouter = featureToggleRouter;
        this.networkInterface = networkInterface;
        this.eblockerDnsServer = eblockerDnsServer;
        this.dynDnsService = dynDnsService;
        this.systemProbe = systemProbe;
        this.ip6PrefixMonitor = ip6PrefixMonitor;
    }

    public WireGuardPreflightService(DeveloperModeService developerModeService,
                                     DataSource dataSource,
                                     WireGuardServerControlService controlService,
                                     FeatureToggleRouter featureToggleRouter,
                                     NetworkInterfaceWrapper networkInterface,
                                     EblockerDnsServer eblockerDnsServer,
                                     DynDnsService dynDnsService,
                                     WireGuardSystemProbe systemProbe) {
        this(developerModeService, dataSource, controlService, featureToggleRouter, networkInterface,
                eblockerDnsServer, dynDnsService, systemProbe, null);
    }

    @Inject(optional = true)
    public void setWireGuardPeerSelector(WireGuardAuthorizedRuntimePeerSelector wireGuardPeerSelector) {
        this.wireGuardPeerSelector = wireGuardPeerSelector;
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

        boolean fullTarget = targetMode == WireGuardExperimentMode.FULL;
        Ip6Facts facts = readIpv6Facts();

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
            evaluateAuthorization(checks);
            evaluateDns(checks, facts, fullTarget);
            evaluateVpnConnect(checks);
        }

        evaluateIpv6(checks, targetMode, facts);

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

    /**
     * Non-mutating Full readiness check used at boot to fail closed when IPv6
     * or DNS prerequisites disappeared. A missing ULA file is fine (it will
     * be generated), an invalid or overlapping one fails.
     */
    public boolean isFullIpv6Ready() {
        Ip6Facts facts = readIpv6Facts();
        if (!facts.featureEnabled || !facts.globalAddress || !facts.forwarding
                || !facts.nat || !facts.dnsEnabled || !facts.dnsReachable) {
            return false;
        }
        return !facts.ulaInvalid && !facts.ulaOverlapsLan;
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

    private void evaluateAuthorization(List<WireGuardPreflightCheck> checks) {
        List<WireGuardPeer> peers = dataSource != null ? dataSource.getAll(WireGuardPeer.class) : null;
        int unbound = 0;
        int allowed = 0;
        int denied = 0;
        if (peers != null) {
            for (WireGuardPeer peer : peers) {
                if (peer == null) {
                    continue;
                }
                if (wireGuardPeerSelector == null) {
                    unbound++;
                    continue;
                }
                WireGuardPeerAuthorization authorization = wireGuardPeerSelector.evaluate(peer);
                if (authorization == null) {
                    continue;
                }
                if (!authorization.isAuthorized()) {
                    denied++;
                } else if (authorization.getDeviceId() == null) {
                    unbound++;
                } else {
                    allowed++;
                }
            }
        }
        String value = "allowed=" + allowed + ",unbound=" + unbound + ",denied=" + denied;
        add(checks, "authorization",
                denied > 0 ? WireGuardPreflightCheck.WARN : WireGuardPreflightCheck.PASS,
                "authorization", value);
    }

    private void evaluateDns(List<WireGuardPreflightCheck> checks, Ip6Facts facts, boolean fullTarget) {
        if (fullTarget) {
            add(checks, "dns", facts.dnsEnabled ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "dnsFullRequired", facts.dnsEnabled ? "enabled" : "disabled");
            add(checks, "dns_resolver",
                    facts.dnsEnabled && facts.dnsReachable ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "dnsResolverUnreachable",
                    facts.dnsReachable ? "reachable" : "unreachable");
        } else {
            // Lite never pushes DNS; record the fact without a hard gate.
            add(checks, "dns", WireGuardPreflightCheck.PASS, "dnsNotPushedInLite",
                    facts.dnsEnabled ? "enabled" : "disabled");
        }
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

    private void evaluateIpv6(List<WireGuardPreflightCheck> checks, WireGuardExperimentMode targetMode,
                              Ip6Facts facts) {
        if (targetMode == WireGuardExperimentMode.FULL) {
            add(checks, "ipv6_feature", facts.featureEnabled ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "ipv6Feature", facts.featureEnabled ? "enabled" : "disabled");
            add(checks, "ipv6_global_address",
                    facts.globalAddress ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "ipv6GlobalAddress", facts.globalAddress ? "present" : "absent");
            add(checks, "ipv6_forwarding",
                    facts.forwarding ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "ipv6Forwarding", facts.forwarding ? "enabled" : "disabled");
            add(checks, "ipv6_nat", facts.nat ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                    "ipv6Nat", facts.nat ? "available" : "unavailable");
            String ulaValue;
            String ulaStatus;
            if (facts.ulaInvalid) {
                ulaValue = "invalid";
                ulaStatus = WireGuardPreflightCheck.FAIL;
            } else if (facts.ulaOverlapsLan) {
                ulaValue = "overlap";
                ulaStatus = WireGuardPreflightCheck.FAIL;
            } else if (facts.ulaPresent) {
                ulaValue = "present";
                ulaStatus = WireGuardPreflightCheck.PASS;
            } else {
                ulaValue = "absent";
                ulaStatus = WireGuardPreflightCheck.PASS;
            }
            add(checks, "ipv6_ula", ulaStatus, "ipv6Ula", ulaValue);
            add(checks, "ipv6_mtu", WireGuardPreflightCheck.PASS, "ipv6Mtu",
                    Integer.toString(WireGuardClientConfigurationService.FULL_IPV6_MTU));
            return;
        }

        add(checks, "ipv6_feature", WireGuardPreflightCheck.PASS, "ipv6Feature",
                facts.featureEnabled ? "enabled" : "disabled");
        add(checks, "ipv6_global_address", WireGuardPreflightCheck.PASS, "ipv6GlobalAddress",
                facts.globalAddress ? "present" : "absent");
        add(checks, "ipv6_forwarding", WireGuardPreflightCheck.PASS, "ipv6Forwarding",
                facts.forwarding ? "enabled" : "disabled");
        add(checks, "ipv6_nat", WireGuardPreflightCheck.PASS, "ipv6Nat",
                facts.nat ? "available" : "unavailable");
        if (targetMode == WireGuardExperimentMode.LITE) {
            boolean leakRisk = facts.featureEnabled || facts.globalAddress;
            add(checks, "ipv6_lite_leak", leakRisk ? WireGuardPreflightCheck.WARN : WireGuardPreflightCheck.PASS,
                    "ipv6LiteLeak", "feature=" + facts.featureEnabled + ",global=" + facts.globalAddress);
        }
    }

    public WireGuardIpv6Status getIpv6Status(WireGuardExperimentMode mode) {
        Ip6Facts facts = readIpv6Facts();
        WireGuardIpv6Status status = new WireGuardIpv6Status();
        status.setFeatureEnabled(facts.featureEnabled);
        status.setGlobalAddressPresent(facts.globalAddress);
        status.setForwardingEnabled(facts.forwarding);
        status.setNatAvailable(facts.nat);
        status.setAvailable(facts.featureEnabled && facts.globalAddress && facts.forwarding
                && facts.nat && facts.dnsEnabled && facts.dnsReachable
                && !facts.ulaInvalid && !facts.ulaOverlapsLan);
        String prefix = currentUlaPrefix();
        status.setPrefix(prefix);
        boolean full = mode == WireGuardExperimentMode.FULL;
        status.setDnsPushed(full && facts.dnsEnabled && prefix != null);
        status.setRoutingApi(full);
        status.setLeakWarning(!full && (facts.featureEnabled || facts.globalAddress));
        return status;
    }

    public boolean isDnsPushActive(WireGuardExperimentMode mode) {
        return mode == WireGuardExperimentMode.FULL && eblockerDnsServer != null
                && eblockerDnsServer.isEnabled();
    }

    private Ip6Facts readIpv6Facts() {
        Ip6Facts facts = new Ip6Facts();
        facts.featureEnabled = featureToggleRouter != null && featureToggleRouter.isIp6Enabled();
        facts.globalAddress = networkInterface != null && networkInterface.hasGlobalIp6Address();
        facts.forwarding = systemProbe != null && systemProbe.isIpv6ForwardingEnabled();
        facts.nat = systemProbe != null && systemProbe.isIp6TablesNatAvailable();
        facts.dnsEnabled = eblockerDnsServer != null && eblockerDnsServer.isEnabled();
        facts.dnsReachable = systemProbe != null && systemProbe.isLocalDnsListenerReachable();
        // The helper (running as root via script_wrapper) is the authoritative
        // ULA source: /etc/wireguard is 0700 root:root and unreadable by icapd.
        String existingUla = null;
        if (controlService != null) {
            try {
                existingUla = controlService.getUlaPrefix();
            } catch (IllegalArgumentException e) {
                facts.ulaInvalid = true;
            } catch (RuntimeException e) {
                // Helper lookup failed; the helper/other preflight checks will
                // fail, but fall back to the DataSource mirror for this fact.
                existingUla = null;
            }
        }
        if (!facts.ulaInvalid && existingUla == null && dataSource != null) {
            String mirror = dataSource.getWireGuardIpv6Prefix();
            if (mirror != null && !mirror.trim().isEmpty()) {
                existingUla = mirror.trim();
            }
        }
        if (!facts.ulaInvalid && existingUla != null && !existingUla.trim().isEmpty()) {
            facts.ulaPresent = true;
            try {
                Ipv6Cidr ula = WireGuardIpv6Addressing.parseUlaPrefix(existingUla.trim());
                facts.ulaOverlapsLan = overlapsLanPrefixes(ula);
            } catch (IllegalArgumentException e) {
                facts.ulaInvalid = true;
                facts.ulaPresent = false;
            }
        }
        return facts;
    }

    /**
     * Validates a ULA prefix before activation/use: canonical fd00::/8 /64,
     * network form and no overlap with LAN/interface prefixes.
     */
    public boolean isWireGuardUlaAcceptable(String ulaPrefix) {
        try {
            Ipv6Cidr ula = WireGuardIpv6Addressing.parseUlaPrefix(ulaPrefix);
            return !overlapsLanPrefixes(ula);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean overlapsLanPrefixes(Ipv6Cidr ula) {
        for (String prefix : currentLanPrefixes()) {
            try {
                if (ula.overlaps(Ipv6Cidr.parse(prefix.trim()))) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed LAN prefix entries.
            }
        }
        return false;
    }

    private Set<String> currentLanPrefixes() {
        Set<String> prefixes = new HashSet<>();
        if (ip6PrefixMonitor != null) {
            Set<String> monitored = ip6PrefixMonitor.getCurrentPrefixes();
            if (monitored != null) {
                for (String prefix : monitored) {
                    if (prefix != null && !prefix.trim().isEmpty()) {
                        prefixes.add(prefix.trim());
                    }
                }
            }
        }
        // Fallback/extra source for early boot (before Ip6PrefixMonitor init):
        // inspect the standard interface addresses directly.
        if (networkInterface != null) {
            List<IpAddress> addresses = networkInterface.getAddresses();
            if (addresses != null) {
                for (IpAddress address : addresses) {
                    if (address instanceof Ip6Address) {
                        Ip6Address ip6 = (Ip6Address) address;
                        if (Ip6Utils.isLinkLocal(ip6)) {
                            continue;
                        }
                        int prefixLength = networkInterface.getNetworkPrefixLength(address);
                        if (prefixLength > 0 && prefixLength <= 128) {
                            prefixes.add(Ip6Utils.getNetworkAddress(ip6, prefixLength) + "/" + prefixLength);
                        }
                    }
                }
            }
        }
        return prefixes;
    }

    private String currentUlaPrefix() {
        String mirror = canonicalUlaOrNull(dataSource != null ? dataSource.getWireGuardIpv6Prefix() : null);
        if (mirror != null) {
            return mirror;
        }
        try {
            return canonicalUlaOrNull(controlService != null ? controlService.getUlaPrefix() : null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String canonicalUlaOrNull(String candidate) {
        if (candidate == null || candidate.trim().isEmpty()) {
            return null;
        }
        try {
            return WireGuardIpv6Addressing.canonicalUlaPrefix(candidate.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void add(List<WireGuardPreflightCheck> checks, String id, String status, String keySuffix, String value) {
        checks.add(new WireGuardPreflightCheck(id, status,
                "adminconsole.developer.wireguard.check." + id, value));
    }

    private static final class Ip6Facts {
        boolean featureEnabled;
        boolean globalAddress;
        boolean forwarding;
        boolean nat;
        boolean dnsEnabled;
        boolean dnsReachable;
        boolean ulaPresent;
        boolean ulaInvalid;
        boolean ulaOverlapsLan;
    }
}
