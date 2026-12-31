package org.eblocker.server.http.service;

import org.eblocker.server.http.model.WireGuardProviderErrorResponse;

/**
 * Provider conflict carrying an HTTP status (409 for state/device conflicts,
 * 400 for invalid requests) and a structured, secret-free error body.
 */
public class WireGuardProviderConflictException extends RuntimeException {

    private final int httpStatus;
    private final WireGuardProviderErrorResponse response;

    public WireGuardProviderConflictException(int httpStatus, WireGuardProviderErrorResponse response) {
        super(response == null ? "WireGuard provider conflict" : response.getError());
        this.httpStatus = httpStatus;
        this.response = response;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public WireGuardProviderErrorResponse getResponse() {
        return response;
    }
}
