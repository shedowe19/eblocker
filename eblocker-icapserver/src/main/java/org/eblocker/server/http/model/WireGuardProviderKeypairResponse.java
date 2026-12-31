package org.eblocker.server.http.model;

/**
 * Response of the explicit keypair rotation action. Returns only the new
 * public key; the private key is persisted encrypted and never echoed.
 */
public class WireGuardProviderKeypairResponse {

    private int profileId;
    private String publicKey;

    public WireGuardProviderKeypairResponse() {
    }

    public WireGuardProviderKeypairResponse(int profileId, String publicKey) {
        this.profileId = profileId;
        this.publicKey = publicKey;
    }

    public int getProfileId() {
        return profileId;
    }

    public void setProfileId(int profileId) {
        this.profileId = profileId;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }
}
