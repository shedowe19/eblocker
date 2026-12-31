package org.eblocker.server.common.data.wireguard;

/**
 * Secret-free per-peer telemetry reported by the provider helper
 * {@code status-json} (public key, handshake epoch and byte counters only).
 */
public class WireGuardProviderTelemetry {

    private String publicKey;
    private long latestHandshakeEpochSeconds;
    private long rxBytes;
    private long txBytes;

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    public long getLatestHandshakeEpochSeconds() {
        return latestHandshakeEpochSeconds;
    }

    public void setLatestHandshakeEpochSeconds(long latestHandshakeEpochSeconds) {
        this.latestHandshakeEpochSeconds = latestHandshakeEpochSeconds;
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
}
