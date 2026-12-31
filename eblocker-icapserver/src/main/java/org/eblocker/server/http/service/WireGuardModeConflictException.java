package org.eblocker.server.http.service;

import org.eblocker.server.http.model.WireGuardPreflightReport;

/**
 * Signals a 409 WireGuard mode transition rejection with the preflight
 * report/check results that caused it (hard failure, confirmation required,
 * OpenVPN conflict or unsupported Phase 1 mode).
 */
public class WireGuardModeConflictException extends RuntimeException {

    private final String code;
    private final WireGuardPreflightReport report;

    public WireGuardModeConflictException(String code, WireGuardPreflightReport report) {
        super(code);
        this.code = code;
        this.report = report;
    }

    public String getCode() {
        return code;
    }

    public WireGuardPreflightReport getReport() {
        return report;
    }
}
