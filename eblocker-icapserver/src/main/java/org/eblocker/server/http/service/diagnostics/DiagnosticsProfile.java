package org.eblocker.server.http.service.diagnostics;

import java.util.Locale;

public enum DiagnosticsProfile {
    SHORT(DiagnosticsScope.MINIMAL, AnonymizationMode.AGGREGATE, true, "Kurzbericht (Short report)"),
    SUPPORT(DiagnosticsScope.EXTENDED, AnonymizationMode.PSEUDONYMIZE, false, "Support"),
    DETAIL(DiagnosticsScope.FULL, AnonymizationMode.NONE, false, "Lokale Detailanalyse (Local detail analysis)");

    private final DiagnosticsScope scope;
    private final AnonymizationMode anonymization;
    private final boolean defaultProfile;
    private final String displayName;

    DiagnosticsProfile(DiagnosticsScope scope, AnonymizationMode anonymization, boolean defaultProfile, String displayName) {
        this.scope = scope;
        this.anonymization = anonymization;
        this.defaultProfile = defaultProfile;
        this.displayName = displayName;
    }

    public DiagnosticsScope getScope() {
        return scope;
    }

    public AnonymizationMode getAnonymization() {
        return anonymization;
    }

    public boolean isDefaultProfile() {
        return defaultProfile;
    }

    public String getDisplayName() {
        return displayName;
    }

    /**
     * Secret exclusions are mandatory in every profile, including DETAIL.
     */
    public boolean isSecretGuardEnabled() {
        return true;
    }

    public static DiagnosticsProfile getDefault() {
        return SHORT;
    }

    public static DiagnosticsProfile parseOrNull(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return null;
        }
        for (DiagnosticsProfile profile : values()) {
            if (profile.name().equals(normalized)) {
                return profile;
            }
        }
        return null;
    }
}
