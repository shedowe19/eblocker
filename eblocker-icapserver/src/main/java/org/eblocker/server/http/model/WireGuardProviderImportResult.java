package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Result of parsing/validating a pasted wg-quick configuration. The preview
 * is always secret-free. When {@code commit=true} was requested and the input
 * is valid, {@code profile} contains the persisted secret-free profile view.
 */
public class WireGuardProviderImportResult {

    private boolean valid;
    private boolean committed;
    private List<WireGuardProviderFieldError> errors = new ArrayList<>();
    private List<WireGuardProviderImportWarning> warnings = new ArrayList<>();
    private WireGuardProviderProfileView preview;
    private WireGuardProviderProfileView profile;

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public boolean isCommitted() {
        return committed;
    }

    public void setCommitted(boolean committed) {
        this.committed = committed;
    }

    public List<WireGuardProviderFieldError> getErrors() {
        return errors == null ? new ArrayList<>() : new ArrayList<>(errors);
    }

    public void setErrors(List<WireGuardProviderFieldError> errors) {
        this.errors = errors == null ? new ArrayList<>() : new ArrayList<>(errors);
    }

    public List<WireGuardProviderImportWarning> getWarnings() {
        return warnings == null ? new ArrayList<>() : new ArrayList<>(warnings);
    }

    public void setWarnings(List<WireGuardProviderImportWarning> warnings) {
        this.warnings = warnings == null ? new ArrayList<>() : new ArrayList<>(warnings);
    }

    public WireGuardProviderProfileView getPreview() {
        return preview;
    }

    public void setPreview(WireGuardProviderProfileView preview) {
        this.preview = preview;
    }

    public WireGuardProviderProfileView getProfile() {
        return profile;
    }

    public void setProfile(WireGuardProviderProfileView profile) {
        this.profile = profile;
    }
}
