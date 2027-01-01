package org.eblocker.server.http.backup;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Backup payload of the outgoing WireGuard provider (v7 encrypted backup).
 * Profile private keys and peer preshared keys are encrypted with the backup
 * password through their {@code @JsonEncrypt} annotations. Runtime files
 * (wg1.conf, ip rules/routes) are intentionally never backed up.
 */
public class WireGuardProviderBackup {
    private List<WireGuardProviderProfile> profiles = new ArrayList<>();
    private Integer enabledProfileId;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer activeProfileId;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String runtimeState;
    private int profileIdSequence;

    public List<WireGuardProviderProfile> getProfiles() {
        return profiles == null ? new ArrayList<>() : profiles;
    }

    public void setProfiles(List<WireGuardProviderProfile> profiles) {
        this.profiles = profiles == null ? new ArrayList<>() : profiles;
    }

    @Nullable
    public Integer getEnabledProfileId() {
        return enabledProfileId;
    }

    public void setEnabledProfileId(@Nullable Integer enabledProfileId) {
        this.enabledProfileId = enabledProfileId;
    }

    @Nullable
    public Integer getActiveProfileId() {
        return activeProfileId;
    }

    public void setActiveProfileId(@Nullable Integer activeProfileId) {
        this.activeProfileId = activeProfileId;
    }

    @Nullable
    public String getRuntimeState() {
        return runtimeState;
    }

    public void setRuntimeState(@Nullable String runtimeState) {
        this.runtimeState = runtimeState;
    }

    public int getProfileIdSequence() {
        return profileIdSequence;
    }

    public void setProfileIdSequence(int profileIdSequence) {
        this.profileIdSequence = profileIdSequence;
    }
}
