package org.eblocker.server.common.developer;

public class DeveloperTokenException extends RuntimeException {

    public DeveloperTokenException(String message) {
        super(message);
    }

    public DeveloperTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
