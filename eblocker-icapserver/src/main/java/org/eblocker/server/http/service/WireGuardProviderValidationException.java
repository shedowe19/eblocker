package org.eblocker.server.http.service;

import org.eblocker.server.http.model.WireGuardProviderFieldError;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Thrown when a provider profile JSON body or model fails validation. Carries
 * field/line errors only, never raw input or secret values.
 */
public class WireGuardProviderValidationException extends RuntimeException {

    private final List<WireGuardProviderFieldError> errors;

    public WireGuardProviderValidationException(List<WireGuardProviderFieldError> errors) {
        super("WireGuard provider profile is invalid.");
        this.errors = errors == null ? Collections.emptyList() : new ArrayList<>(errors);
    }

    public List<WireGuardProviderFieldError> getErrors() {
        return Collections.unmodifiableList(errors);
    }
}
