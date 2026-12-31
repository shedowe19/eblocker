package org.eblocker.server.http.backup;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.crypto.json.JsonEncrypt;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Backup payload of the WireGuard server experiment (v7 encrypted backup).
 * Peer private/preshared keys use the same {@code @JsonEncrypt} annotation
 * as the persisted model, so they are encrypted with the backup key.
 */
public class WireGuardServerBackup {
    private String mode;
    private WireGuardEndpointConfig endpoint;
    private String privateKey;
    private String publicKey;
    private String ulaPrefix;
    private int peerIdSequence;
    private List<WireGuardPeer> peers = new ArrayList<>();

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    @Nullable
    public WireGuardEndpointConfig getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(@Nullable WireGuardEndpointConfig endpoint) {
        this.endpoint = endpoint;
    }

    @JsonProperty
    @JsonEncrypt
    @Nullable
    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(@Nullable String privateKey) {
        this.privateKey = privateKey;
    }

    @Nullable
    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(@Nullable String publicKey) {
        this.publicKey = publicKey;
    }

    @Nullable
    public String getUlaPrefix() {
        return ulaPrefix;
    }

    public void setUlaPrefix(@Nullable String ulaPrefix) {
        this.ulaPrefix = ulaPrefix;
    }

    public int getPeerIdSequence() {
        return peerIdSequence;
    }

    public void setPeerIdSequence(int peerIdSequence) {
        this.peerIdSequence = peerIdSequence;
    }

    public List<WireGuardPeer> getPeers() {
        return peers == null ? new ArrayList<>() : peers;
    }

    public void setPeers(List<WireGuardPeer> peers) {
        this.peers = peers == null ? new ArrayList<>() : peers;
    }
}
