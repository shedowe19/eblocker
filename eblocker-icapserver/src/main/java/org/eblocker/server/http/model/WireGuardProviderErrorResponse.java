package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Structured error body for provider 400/409 responses. Carries a stable
 * {@code error} key, an i18n {@code messageKey} and optional field errors,
 * device conflicts or preflight details. No secret or raw exception text.
 */
public class WireGuardProviderErrorResponse {

    private String error;
    private String messageKey;
    private Integer profileId;
    private String reason;
    private List<WireGuardProviderFieldError> errors = new ArrayList<>();
    private List<WireGuardProviderDeviceConflict> conflicts = new ArrayList<>();
    private WireGuardProviderPreflightReport preflight;

    public WireGuardProviderErrorResponse() {
    }

    public WireGuardProviderErrorResponse(String error, String messageKey) {
        this.error = error;
        this.messageKey = messageKey;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public void setMessageKey(String messageKey) {
        this.messageKey = messageKey;
    }

    public Integer getProfileId() {
        return profileId;
    }

    public void setProfileId(Integer profileId) {
        this.profileId = profileId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public List<WireGuardProviderFieldError> getErrors() {
        return errors == null ? new ArrayList<>() : new ArrayList<>(errors);
    }

    public void setErrors(List<WireGuardProviderFieldError> errors) {
        this.errors = errors == null ? new ArrayList<>() : new ArrayList<>(errors);
    }

    public List<WireGuardProviderDeviceConflict> getConflicts() {
        return conflicts == null ? new ArrayList<>() : new ArrayList<>(conflicts);
    }

    public void setConflicts(List<WireGuardProviderDeviceConflict> conflicts) {
        this.conflicts = conflicts == null ? new ArrayList<>() : new ArrayList<>(conflicts);
    }

    public WireGuardProviderPreflightReport getPreflight() {
        return preflight;
    }

    public void setPreflight(WireGuardProviderPreflightReport preflight) {
        this.preflight = preflight;
    }
}
