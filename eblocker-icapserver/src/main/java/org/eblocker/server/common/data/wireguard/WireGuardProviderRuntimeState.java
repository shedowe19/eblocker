package org.eblocker.server.common.data.wireguard;

import java.util.ArrayList;
import java.util.List;

/**
 * Persisted, non-secret runtime snapshot of the outgoing provider. The
 * firewall generators, Squid config generator and DNS layer derive their
 * rules from this state plus the persisted profiles. It is not trusted across
 * restarts: the provider service re-derives and cleans stale state at init.
 */
public class WireGuardProviderRuntimeState {

    private String state = WireGuardProviderState.DISABLED.name();
    private Integer activeProfileId;
    private String activeProfileName;
    private Integer route;
    private String interfaceName = "wg1";
    private boolean marksActive;
    private boolean guardActive;
    private boolean ipv6Blocked;
    private boolean killSwitch = true;
    private String routingMode;
    private List<String> deviceIds = new ArrayList<>();
    private List<String> effectiveIpv4Cidrs = new ArrayList<>();
    private List<String> tunnelIpv4Addresses = new ArrayList<>();
    private boolean dnsResolverAttached;
    private String endpointHost;
    private String endpointResolvedIp;
    private Integer endpointPort;
    private String lastError;

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state == null ? WireGuardProviderState.DISABLED.name() : state;
    }

    public WireGuardProviderState stateEnum() {
        return WireGuardProviderState.parse(state);
    }

    public Integer getActiveProfileId() {
        return activeProfileId;
    }

    public void setActiveProfileId(Integer activeProfileId) {
        this.activeProfileId = activeProfileId;
    }

    public String getActiveProfileName() {
        return activeProfileName;
    }

    public void setActiveProfileName(String activeProfileName) {
        this.activeProfileName = activeProfileName;
    }

    public Integer getRoute() {
        return route;
    }

    public void setRoute(Integer route) {
        this.route = route;
    }

    public String getInterfaceName() {
        return interfaceName == null ? "wg1" : interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName == null ? "wg1" : interfaceName;
    }

    public boolean isMarksActive() {
        return marksActive;
    }

    public void setMarksActive(boolean marksActive) {
        this.marksActive = marksActive;
    }

    public boolean isGuardActive() {
        return guardActive;
    }

    public void setGuardActive(boolean guardActive) {
        this.guardActive = guardActive;
    }

    public boolean isIpv6Blocked() {
        return ipv6Blocked;
    }

    public void setIpv6Blocked(boolean ipv6Blocked) {
        this.ipv6Blocked = ipv6Blocked;
    }

    public boolean isKillSwitch() {
        return killSwitch;
    }

    public void setKillSwitch(boolean killSwitch) {
        this.killSwitch = killSwitch;
    }

    public String getRoutingMode() {
        return routingMode;
    }

    public void setRoutingMode(String routingMode) {
        this.routingMode = routingMode;
    }

    public List<String> getDeviceIds() {
        return deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
    }

    public void setDeviceIds(List<String> deviceIds) {
        this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
    }

    public List<String> getEffectiveIpv4Cidrs() {
        return effectiveIpv4Cidrs == null ? new ArrayList<>() : new ArrayList<>(effectiveIpv4Cidrs);
    }

    public void setEffectiveIpv4Cidrs(List<String> effectiveIpv4Cidrs) {
        this.effectiveIpv4Cidrs = effectiveIpv4Cidrs == null ? new ArrayList<>() : new ArrayList<>(effectiveIpv4Cidrs);
    }

    public List<String> getTunnelIpv4Addresses() {
        return tunnelIpv4Addresses == null ? new ArrayList<>() : new ArrayList<>(tunnelIpv4Addresses);
    }

    public void setTunnelIpv4Addresses(List<String> tunnelIpv4Addresses) {
        this.tunnelIpv4Addresses = tunnelIpv4Addresses == null ? new ArrayList<>() : new ArrayList<>(tunnelIpv4Addresses);
    }

    public boolean isDnsResolverAttached() {
        return dnsResolverAttached;
    }

    public void setDnsResolverAttached(boolean dnsResolverAttached) {
        this.dnsResolverAttached = dnsResolverAttached;
    }

    public String getEndpointHost() {
        return endpointHost;
    }

    public void setEndpointHost(String endpointHost) {
        this.endpointHost = endpointHost;
    }

    public String getEndpointResolvedIp() {
        return endpointResolvedIp;
    }

    public void setEndpointResolvedIp(String endpointResolvedIp) {
        this.endpointResolvedIp = endpointResolvedIp;
    }

    public Integer getEndpointPort() {
        return endpointPort;
    }

    public void setEndpointPort(Integer endpointPort) {
        this.endpointPort = endpointPort;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }
}
