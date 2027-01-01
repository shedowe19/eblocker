package org.eblocker.server.http.model;

import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;

/**
 * Secret-free provider peer view: public key, PSK presence flag, endpoint,
 * port and keepalive. Never includes the preshared key.
 */
public class WireGuardProviderPeerView {

    private String publicKey;
    private boolean hasPresharedKey;
    private String endpoint;
    private int port;
    private int persistentKeepalive;

    public WireGuardProviderPeerView() {
    }

    public static WireGuardProviderPeerView fromPeer(WireGuardProviderPeer peer) {
        WireGuardProviderPeerView view = new WireGuardProviderPeerView();
        view.setPublicKey(peer.getPublicKey());
        view.setHasPresharedKey(peer.getPresharedKey() != null && !peer.getPresharedKey().isEmpty());
        view.setEndpoint(peer.getEndpoint());
        view.setPort(peer.getPort());
        view.setPersistentKeepalive(peer.getPersistentKeepalive());
        return view;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    public boolean isHasPresharedKey() {
        return hasPresharedKey;
    }

    public void setHasPresharedKey(boolean hasPresharedKey) {
        this.hasPresharedKey = hasPresharedKey;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public int getPersistentKeepalive() {
        return persistentKeepalive;
    }

    public void setPersistentKeepalive(int persistentKeepalive) {
        this.persistentKeepalive = persistentKeepalive;
    }
}
