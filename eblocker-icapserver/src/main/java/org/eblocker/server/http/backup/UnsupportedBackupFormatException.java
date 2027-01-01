package org.eblocker.server.http.backup;

import org.eblocker.server.common.exceptions.EblockerException;

/**
 * Thrown when a backup archive uses a format that is not supported by this
 * eBlockerOS version, for example the legacy eBlocker fork format
 * (version 6 with {@code wireGuard.json}) or an archive containing foreign
 * WireGuard entries. Rejection happens before any provider runs so no
 * partial import can occur.
 */
public class UnsupportedBackupFormatException extends EblockerException {
    private static final long serialVersionUID = 1L;

    public UnsupportedBackupFormatException(String message) {
        super(message);
    }
}
