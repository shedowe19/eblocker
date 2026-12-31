package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Secret-free provider profile view. Exposes {@code hasPrivateKey},
 * {@code hasPresharedKey}, derived {@code publicKey}, addresses, routing,
 * DNS/MTU/kill-switch/device fields and secret-free peer views. Never
 * contains private or preshared key values.
 */
public class WireGuardProviderProfileView {

    private int id;
    private String name;
    private String description;
    private boolean enabled;

    private boolean hasPrivateKey;
    private boolean hasPresharedKey;
    private String publicKey;

    private List<String> addresses = new ArrayList<>();
    private List<String> dnsServers = new ArrayList<>();
    private String dnsMode;
    private Integer mtu;
    private int effectiveMtu;

    private String routingMode;
    private List<String> customAllowedIps = new ArrayList<>();
    private List<String> effectiveAllowedIps = new ArrayList<>();

    private boolean killSwitch;
    private boolean acceptDnsLeak;
    private Set<String> deviceIds = new LinkedHashSet<>();
    private List<WireGuardProviderPeerView> peers = new ArrayList<>();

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

    public boolean isHasPrivateKey() {
        return hasPrivateKey;
    }

    public void setHasPrivateKey(boolean hasPrivateKey) {
        this.hasPrivateKey = hasPrivateKey;
    }

    public boolean isHasPresharedKey() {
        return hasPresharedKey;
    }

    public void setHasPresharedKey(boolean hasPresharedKey) {
        this.hasPresharedKey = hasPresharedKey;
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

    public String getDnsMode() {
        return dnsMode;
    }

    public void setDnsMode(String dnsMode) {
        this.dnsMode = dnsMode;
    }

    public Integer getMtu() {
        return mtu;
    }

    public void setMtu(Integer mtu) {
        this.mtu = mtu;
    }

    public int getEffectiveMtu() {
        return effectiveMtu;
    }

    public void setEffectiveMtu(int effectiveMtu) {
        this.effectiveMtu = effectiveMtu;
    }

    public String getRoutingMode() {
        return routingMode;
    }

    public void setRoutingMode(String routingMode) {
        this.routingMode = routingMode;
    }

    public List<String> getCustomAllowedIps() {
        return customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public void setCustomAllowedIps(List<String> customAllowedIps) {
        this.customAllowedIps = customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public List<String> getEffectiveAllowedIps() {
        return effectiveAllowedIps == null ? new ArrayList<>() : new ArrayList<>(effectiveAllowedIps);
    }

    public void setEffectiveAllowedIps(List<String> effectiveAllowedIps) {
        this.effectiveAllowedIps = effectiveAllowedIps == null ? new ArrayList<>() : new ArrayList<>(effectiveAllowedIps);
    }

    public boolean isKillSwitch() {
        return killSwitch;
    }

    public void setKillSwitch(boolean killSwitch) {
        this.killSwitch = killSwitch;
    }

    public boolean isAcceptDnsLeak() {
        return acceptDnsLeak;
    }

    public void setAcceptDnsLeak(boolean acceptDnsLeak) {
        this.acceptDnsLeak = acceptDnsLeak;
    }

    public Set<String> getDeviceIds() {
        return deviceIds == null ? new LinkedHashSet<>() : new LinkedHashSet<>(deviceIds);
    }

    public void setDeviceIds(Set<String> deviceIds) {
        this.deviceIds = deviceIds == null ? new LinkedHashSet<>() : new LinkedHashSet<>(deviceIds);
    }

    public List<WireGuardProviderPeerView> getPeers() {
        return peers == null ? new ArrayList<>() : new ArrayList<>(peers);
    }

    public void setPeers(List<WireGuardProviderPeerView> peers) {
        this.peers = peers == null ? new ArrayList<>() : new ArrayList<>(peers);
    }
}
