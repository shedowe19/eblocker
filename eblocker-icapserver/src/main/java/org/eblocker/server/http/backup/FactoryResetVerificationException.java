package org.eblocker.server.http.backup;

/**
 * A factory reset backup verification or reset proof check failed.
 * The error key is translated by the REST controller into a BadRequestException.
 */
public class FactoryResetVerificationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public static final String EXPORT_REQUIRED = "adminconsole.factory_reset.error.export_required";
    public static final String EXPORT_INCOMPLETE = "adminconsole.factory_reset.error.export_incomplete";
    public static final String MISSING_COMPONENTS = "adminconsole.factory_reset.error.missing_components";
    public static final String EXPORT_MISMATCH = "adminconsole.factory_reset.error.export_mismatch";
    public static final String CONFIGURATION_CHANGED = "adminconsole.factory_reset.error.configuration_changed";
    public static final String VERIFICATION_REQUIRED = "adminconsole.factory_reset.error.verification_required";
    public static final String VERIFICATION_EXPIRED = "adminconsole.factory_reset.error.verification_expired";

    private final String errorKey;

    public FactoryResetVerificationException(String errorKey) {
        super(errorKey);
        this.errorKey = errorKey;
    }

    public String getErrorKey() {
        return errorKey;
    }
}
