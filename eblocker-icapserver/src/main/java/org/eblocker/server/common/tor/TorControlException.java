package org.eblocker.server.common.tor;

import java.io.IOException;

/**
 * Control-port transport/protocol failure with a stable, secret-free error
 * key (never the raw command, cookie or credential data).
 */
public class TorControlException extends IOException {

    private final String errorKey;

    public TorControlException(String errorKey) {
        super(errorKey);
        this.errorKey = errorKey;
    }

    public TorControlException(String errorKey, Throwable cause) {
        super(errorKey, cause);
        this.errorKey = errorKey;
    }

    public String getErrorKey() {
        return errorKey;
    }
}
