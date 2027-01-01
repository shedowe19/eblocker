package org.eblocker.server.common.data.wireguard;

import java.util.ArrayList;
import java.util.List;

/**
 * Helper {@code status-json} result for {@code wg1}. Contains interface
 * presence, peer count, public-key handshake/counter telemetry and tool
 * availability; never private or preshared keys.
 */
public class WireGuardProviderRuntimeStatus {

    private String iface = "wg1";
    private String wg = "down";
    private int peers;
    private String error;
    private boolean moduleAvailable;
    private boolean toolsAvailable;
    private List<WireGuardProviderTelemetry> peerTelemetry = new ArrayList<>();

    public String getIface() {
        return iface;
    }

    public void setIface(String iface) {
        this.iface = iface;
    }

    public String getWg() {
        return wg;
    }

    public void setWg(String wg) {
        this.wg = wg;
    }

    public int getPeers() {
        return peers;
    }

    public void setPeers(int peers) {
        this.peers = peers;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public boolean isModuleAvailable() {
        return moduleAvailable;
    }

    public void setModuleAvailable(boolean moduleAvailable) {
        this.moduleAvailable = moduleAvailable;
    }

    public boolean isToolsAvailable() {
        return toolsAvailable;
    }

    public void setToolsAvailable(boolean toolsAvailable) {
        this.toolsAvailable = toolsAvailable;
    }

    public List<WireGuardProviderTelemetry> getPeerTelemetry() {
        return peerTelemetry == null ? new ArrayList<>() : new ArrayList<>(peerTelemetry);
    }

    public void setPeerTelemetry(List<WireGuardProviderTelemetry> peerTelemetry) {
        this.peerTelemetry = peerTelemetry == null ? new ArrayList<>() : new ArrayList<>(peerTelemetry);
    }

    public boolean isUp() {
        return "up".equalsIgnoreCase(wg);
    }

    public long latestHandshakeEpochSeconds() {
        long latest = 0;
        for (WireGuardProviderTelemetry telemetry : getPeerTelemetry()) {
            if (telemetry != null && telemetry.getLatestHandshakeEpochSeconds() > latest) {
                latest = telemetry.getLatestHandshakeEpochSeconds();
            }
        }
        return latest;
    }

    public long totalRxBytes() {
        long total = 0;
        for (WireGuardProviderTelemetry telemetry : getPeerTelemetry()) {
            if (telemetry != null && telemetry.getRxBytes() > 0) {
                total += telemetry.getRxBytes();
            }
        }
        return total;
    }

    public long totalTxBytes() {
        long total = 0;
        for (WireGuardProviderTelemetry telemetry : getPeerTelemetry()) {
            if (telemetry != null && telemetry.getTxBytes() > 0) {
                total += telemetry.getTxBytes();
            }
        }
        return total;
    }
}
