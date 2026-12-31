package org.eblocker.server.common.data.wireguard;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.crypto.json.JsonEncrypt;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Persisted outgoing WireGuard provider profile. The private key is encrypted
 * at rest through the application ObjectMapper's {@link JsonEncrypt} support;
 * peer preshared keys are encrypted on {@link WireGuardProviderPeer}. Neither
 * secret is ever returned by secret-free views.
 *
 * All fields defined by the design (including IPv6 addressing/DNS/kill-switch
 * flags used by Phase 3b) are persisted and validated here. Phase 3a only
 * activates the IPv4 tunnel runtime; runtime capabilities report the deferred
 * parts explicitly.
 */
public class WireGuardProviderProfile {

    private int id;
    private String name;
    private String description;
    private boolean enabled;

    private String privateKey;
    private String publicKey;

    private List<String> addresses = new ArrayList<>();
    private List<String> dnsServers = new ArrayList<>();
    private WireGuardProviderDnsMode dnsMode;
    private Integer mtu;

    private WireGuardProviderRoutingMode routingMode = WireGuardProviderRoutingMode.FULL_TUNNEL;
    private List<String> customAllowedIps = new ArrayList<>();

    private boolean killSwitch = true;

    private Set<String> deviceIds = new LinkedHashSet<>();

    private List<WireGuardProviderPeer> peers = new ArrayList<>();

    private boolean acceptDnsLeak;

    public WireGuardProviderProfile() {
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @JsonProperty
    @JsonEncrypt
    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    public List<String> getAddresses() {
        return addresses == null ? new ArrayList<>() : new ArrayList<>(addresses);
    }

    public void setAddresses(List<String> addresses) {
        this.addresses = addresses == null ? new ArrayList<>() : new ArrayList<>(addresses);
    }

    public List<String> getDnsServers() {
        return dnsServers == null ? new ArrayList<>() : new ArrayList<>(dnsServers);
    }

    public void setDnsServers(List<String> dnsServers) {
        this.dnsServers = dnsServers == null ? new ArrayList<>() : new ArrayList<>(dnsServers);
    }

    public WireGuardProviderDnsMode getDnsMode() {
        return dnsMode;
    }

    public void setDnsMode(WireGuardProviderDnsMode dnsMode) {
        this.dnsMode = dnsMode;
    }

    public Integer getMtu() {
        return mtu;
    }

    public void setMtu(Integer mtu) {
        this.mtu = mtu;
    }

    public WireGuardProviderRoutingMode getRoutingMode() {
        return routingMode == null ? WireGuardProviderRoutingMode.FULL_TUNNEL : routingMode;
    }

    public void setRoutingMode(WireGuardProviderRoutingMode routingMode) {
        this.routingMode = routingMode == null ? WireGuardProviderRoutingMode.FULL_TUNNEL : routingMode;
    }

    public List<String> getCustomAllowedIps() {
        return customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public void setCustomAllowedIps(List<String> customAllowedIps) {
        this.customAllowedIps = customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public boolean isKillSwitch() {
        return killSwitch;
    }

    public void setKillSwitch(boolean killSwitch) {
        this.killSwitch = killSwitch;
    }

    public Set<String> getDeviceIds() {
        return deviceIds == null ? new LinkedHashSet<>() : new LinkedHashSet<>(deviceIds);
    }

    public void setDeviceIds(Set<String> deviceIds) {
        this.deviceIds = deviceIds == null ? new LinkedHashSet<>() : new LinkedHashSet<>(deviceIds);
    }

    public List<WireGuardProviderPeer> getPeers() {
        return peers == null ? new ArrayList<>() : new ArrayList<>(peers);
    }

    public void setPeers(List<WireGuardProviderPeer> peers) {
        this.peers = peers == null ? new ArrayList<>() : new ArrayList<>(peers);
    }

    public boolean isAcceptDnsLeak() {
        return acceptDnsLeak;
    }

    public void setAcceptDnsLeak(boolean acceptDnsLeak) {
        this.acceptDnsLeak = acceptDnsLeak;
    }
}
