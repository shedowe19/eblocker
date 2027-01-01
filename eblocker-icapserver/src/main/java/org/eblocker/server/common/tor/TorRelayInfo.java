package org.eblocker.server.common.tor;

/**
 * Subset of {@code GETINFO ns/id/<fingerprint>} used by the Tor read model.
 */
public final class TorRelayInfo {

    private final String nickname;
    private final String fingerprint;
    private final String address;

    public TorRelayInfo(String nickname, String fingerprint, String address) {
        this.nickname = nickname;
        this.fingerprint = fingerprint;
        this.address = address;
    }

    public String getNickname() {
        return nickname;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public String getAddress() {
        return address;
    }
}
