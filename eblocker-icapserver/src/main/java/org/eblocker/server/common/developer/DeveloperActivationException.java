package org.eblocker.server.common.developer;

public class DeveloperActivationException extends RuntimeException {

    private final DeveloperActivationError error;

    public DeveloperActivationException(DeveloperActivationError error) {
        this(error, error == null ? null : error.name(), null);
    }

    public DeveloperActivationException(DeveloperActivationError error, String message) {
        this(error, message, null);
    }

    public DeveloperActivationException(DeveloperActivationError error, String message, Throwable cause) {
        super(message, cause);
        this.error = error;
    }

    public DeveloperActivationError getError() {
        return error;
    }
}
