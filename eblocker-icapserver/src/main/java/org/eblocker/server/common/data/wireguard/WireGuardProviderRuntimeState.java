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
    private List<String> effectiveIpv6Cidrs = new ArrayList<>();
    private List<String> tunnelIpv4Addresses = new ArrayList<>();
    private List<String> tunnelIpv6Addresses = new ArrayList<>();
    private boolean dnsResolverAttached;
    private List<String> dnsServerAddresses = new ArrayList<>();
    private List<String> guardDnsServerAddresses = new ArrayList<>();
    private String endpointHost;
    private String endpointResolvedIp;
    private Integer endpointPort;
    private String lastError;
    // Phase 3b: health/retry scheduling metadata (non-secret).
    private int retryAttempt;
    private Long nextRetryEpochMillis;
    private Long connectedSinceEpochMillis;
    // SWITCHING guard overrides: guard the union of source/target devices
    // while the source profile's marks remain active. Empty/null falls back
    // to the regular deviceIds/effective*Cidrs/routingMode fields.
    private List<String> guardDeviceIds = new ArrayList<>();
    private List<String> guardEffectiveIpv4Cidrs = new ArrayList<>();
    private List<String> guardEffectiveIpv6Cidrs = new ArrayList<>();
    private Boolean guardFullTunnel;
    private List<String> ipv6BlockedDeviceIds = new ArrayList<>();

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

    public List<String> getEffectiveIpv6Cidrs() {
        return effectiveIpv6Cidrs == null ? new ArrayList<>() : new ArrayList<>(effectiveIpv6Cidrs);
    }

    public void setEffectiveIpv6Cidrs(List<String> effectiveIpv6Cidrs) {
        this.effectiveIpv6Cidrs = effectiveIpv6Cidrs == null ? new ArrayList<>() : new ArrayList<>(effectiveIpv6Cidrs);
    }

    public List<String> getTunnelIpv6Addresses() {
        return tunnelIpv6Addresses == null ? new ArrayList<>() : new ArrayList<>(tunnelIpv6Addresses);
    }

    public void setTunnelIpv6Addresses(List<String> tunnelIpv6Addresses) {
        this.tunnelIpv6Addresses = tunnelIpv6Addresses == null ? new ArrayList<>() : new ArrayList<>(tunnelIpv6Addresses);
    }

    public boolean isDnsResolverAttached() {
        return dnsResolverAttached;
    }

    public void setDnsResolverAttached(boolean dnsResolverAttached) {
        this.dnsResolverAttached = dnsResolverAttached;
    }

    public List<String> getDnsServerAddresses() {
        return dnsServerAddresses == null ? new ArrayList<>() : new ArrayList<>(dnsServerAddresses);
    }

    public void setDnsServerAddresses(List<String> dnsServerAddresses) {
        this.dnsServerAddresses = dnsServerAddresses == null ? new ArrayList<>() : new ArrayList<>(dnsServerAddresses);
    }

    public List<String> getGuardDnsServerAddresses() {
        return guardDnsServerAddresses == null ? new ArrayList<>() : new ArrayList<>(guardDnsServerAddresses);
    }

    public void setGuardDnsServerAddresses(List<String> guardDnsServerAddresses) {
        this.guardDnsServerAddresses = guardDnsServerAddresses == null ? new ArrayList<>() : new ArrayList<>(guardDnsServerAddresses);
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

    public int getRetryAttempt() {
        return retryAttempt;
    }

    public void setRetryAttempt(int retryAttempt) {
        this.retryAttempt = retryAttempt;
    }

    public Long getNextRetryEpochMillis() {
        return nextRetryEpochMillis;
    }

    public void setNextRetryEpochMillis(Long nextRetryEpochMillis) {
        this.nextRetryEpochMillis = nextRetryEpochMillis;
    }

    public Long getConnectedSinceEpochMillis() {
        return connectedSinceEpochMillis;
    }

    public void setConnectedSinceEpochMillis(Long connectedSinceEpochMillis) {
        this.connectedSinceEpochMillis = connectedSinceEpochMillis;
    }

    public List<String> getGuardDeviceIds() {
        return guardDeviceIds == null ? new ArrayList<>() : new ArrayList<>(guardDeviceIds);
    }

    public void setGuardDeviceIds(List<String> guardDeviceIds) {
        this.guardDeviceIds = guardDeviceIds == null ? new ArrayList<>() : new ArrayList<>(guardDeviceIds);
    }

    public List<String> getGuardEffectiveIpv4Cidrs() {
        return guardEffectiveIpv4Cidrs == null ? new ArrayList<>() : new ArrayList<>(guardEffectiveIpv4Cidrs);
    }

    public void setGuardEffectiveIpv4Cidrs(List<String> guardEffectiveIpv4Cidrs) {
        this.guardEffectiveIpv4Cidrs = guardEffectiveIpv4Cidrs == null ? new ArrayList<>() : new ArrayList<>(guardEffectiveIpv4Cidrs);
    }

    public List<String> getGuardEffectiveIpv6Cidrs() {
        return guardEffectiveIpv6Cidrs == null ? new ArrayList<>() : new ArrayList<>(guardEffectiveIpv6Cidrs);
    }

    public void setGuardEffectiveIpv6Cidrs(List<String> guardEffectiveIpv6Cidrs) {
        this.guardEffectiveIpv6Cidrs = guardEffectiveIpv6Cidrs == null ? new ArrayList<>() : new ArrayList<>(guardEffectiveIpv6Cidrs);
    }

    public Boolean getGuardFullTunnel() {
        return guardFullTunnel;
    }

    public void setGuardFullTunnel(Boolean guardFullTunnel) {
        this.guardFullTunnel = guardFullTunnel;
    }

    public List<String> getIpv6BlockedDeviceIds() {
        return ipv6BlockedDeviceIds == null ? new ArrayList<>() : new ArrayList<>(ipv6BlockedDeviceIds);
    }

    public void setIpv6BlockedDeviceIds(List<String> ipv6BlockedDeviceIds) {
        this.ipv6BlockedDeviceIds = ipv6BlockedDeviceIds == null ? new ArrayList<>() : new ArrayList<>(ipv6BlockedDeviceIds);
    }
}
