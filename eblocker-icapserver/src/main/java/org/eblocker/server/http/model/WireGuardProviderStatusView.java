package org.eblocker.server.http.model;

import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Provider status view (no private or preshared keys). Reports the state
 * machine state, active profile, wg1 addressing, endpoint, handshake
 * telemetry, guard/kill-switch flag, IPv6-blocked flag, assigned devices,
 * DNS mode and resolver attachment state, last error, server-mode
 * compatibility and truthful capability flags.
 */
public class WireGuardProviderStatusView {

    private String state = "DISABLED";
    private boolean enabled;
    private Integer activeProfileId;
    private String activeProfileName;
    private String interfaceName = "wg1";
    private Integer route;
    private List<String> addresses = new ArrayList<>();
    private String endpointHost;
    private String endpointResolvedIp;
    private Integer endpointPort;
    private Long latestHandshakeEpochSeconds;
    private Long latestHandshakeAgeSeconds;
    private long rxBytes;
    private long txBytes;
    private boolean guardActive;
    private boolean killSwitchActive;
    private boolean killSwitchConfigured;
    private boolean ipv6Blocked;
    private List<String> assignedDeviceIds = new ArrayList<>();
    private String dnsMode;
    private boolean dnsResolverAttached;
    private String lastError;
    private String serverMode;
    private int retryAttempt;
    private Integer retryInSeconds;
    private WireGuardProviderRuntimeStatus helper;
    private WireGuardProviderCapabilities capabilities = new WireGuardProviderCapabilities();

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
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

    public String getInterfaceName() {
        return interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName;
    }

    public Integer getRoute() {
        return route;
    }

    public void setRoute(Integer route) {
        this.route = route;
    }

    public List<String> getAddresses() {
        return addresses == null ? new ArrayList<>() : new ArrayList<>(addresses);
    }

    public void setAddresses(List<String> addresses) {
        this.addresses = addresses == null ? new ArrayList<>() : new ArrayList<>(addresses);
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

    public Long getLatestHandshakeEpochSeconds() {
        return latestHandshakeEpochSeconds;
    }

    public void setLatestHandshakeEpochSeconds(Long latestHandshakeEpochSeconds) {
        this.latestHandshakeEpochSeconds = latestHandshakeEpochSeconds;
    }

    public Long getLatestHandshakeAgeSeconds() {
        return latestHandshakeAgeSeconds;
    }

    public void setLatestHandshakeAgeSeconds(Long latestHandshakeAgeSeconds) {
        this.latestHandshakeAgeSeconds = latestHandshakeAgeSeconds;
    }

    public long getRxBytes() {
        return rxBytes;
    }

    public void setRxBytes(long rxBytes) {
        this.rxBytes = rxBytes;
    }

    public long getTxBytes() {
        return txBytes;
    }

    public void setTxBytes(long txBytes) {
        this.txBytes = txBytes;
    }

    public boolean isGuardActive() {
        return guardActive;
    }

    public void setGuardActive(boolean guardActive) {
        this.guardActive = guardActive;
    }

    /**
     * True while the kill-switch guard is currently enforced (alias of
     * guardActive; false in CONNECTED). See killSwitchConfigured for the
     * profile setting.
     */
    public boolean isKillSwitchActive() {
        return killSwitchActive;
    }

    public void setKillSwitchActive(boolean killSwitchActive) {
        this.killSwitchActive = killSwitchActive;
    }

    /**
     * Configured killSwitch flag of the active profile (true by default),
     * regardless of whether the guard is currently enforced.
     */
    public boolean isKillSwitchConfigured() {
        return killSwitchConfigured;
    }

    public void setKillSwitchConfigured(boolean killSwitchConfigured) {
        this.killSwitchConfigured = killSwitchConfigured;
    }

    public boolean isIpv6Blocked() {
        return ipv6Blocked;
    }

    public void setIpv6Blocked(boolean ipv6Blocked) {
        this.ipv6Blocked = ipv6Blocked;
    }

    public List<String> getAssignedDeviceIds() {
        return assignedDeviceIds == null ? new ArrayList<>() : new ArrayList<>(assignedDeviceIds);
    }

    public void setAssignedDeviceIds(List<String> assignedDeviceIds) {
        this.assignedDeviceIds = assignedDeviceIds == null ? new ArrayList<>() : new ArrayList<>(assignedDeviceIds);
    }

    public String getDnsMode() {
        return dnsMode;
    }

    public void setDnsMode(String dnsMode) {
        this.dnsMode = dnsMode;
    }

    public boolean isDnsResolverAttached() {
        return dnsResolverAttached;
    }

    public void setDnsResolverAttached(boolean dnsResolverAttached) {
        this.dnsResolverAttached = dnsResolverAttached;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public String getServerMode() {
        return serverMode;
    }

    public void setServerMode(String serverMode) {
        this.serverMode = serverMode;
    }

    public int getRetryAttempt() {
        return retryAttempt;
    }

    public void setRetryAttempt(int retryAttempt) {
        this.retryAttempt = retryAttempt;
    }

    public Integer getRetryInSeconds() {
        return retryInSeconds;
    }

    public void setRetryInSeconds(Integer retryInSeconds) {
        this.retryInSeconds = retryInSeconds;
    }

    public WireGuardProviderRuntimeStatus getHelper() {
        return helper;
    }

    public void setHelper(WireGuardProviderRuntimeStatus helper) {
        this.helper = helper;
    }

    public WireGuardProviderCapabilities getCapabilities() {
        return capabilities;
    }

    public void setCapabilities(WireGuardProviderCapabilities capabilities) {
        this.capabilities = capabilities == null ? new WireGuardProviderCapabilities() : capabilities;
    }
}
