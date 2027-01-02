package org.eblocker.server.http.backup;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.google.inject.assistedinject.Assisted;
import com.google.inject.assistedinject.AssistedInject;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.CryptoService;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.data.ssl.SslSuggestionDismissal;
import org.eblocker.server.common.data.ssl.SslTempException;
import org.eblocker.server.http.service.SslExceptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

/**
 * Backs up and restores the HTTPS suggested-exception stores (exact
 * exceptions, temporary test exceptions, suggestion dismissals and the bounded
 * audit log) in v7 encrypted backups. Hosts and other personal references are
 * encrypted with the backup password through {@code @JsonEncrypt}; Squid ACL
 * artifacts and secrets are never exported.
 */
public class SslExceptionsBackupProvider extends BackupProvider {
    private static final Logger LOG = LoggerFactory.getLogger(SslExceptionsBackupProvider.class);
    public static final String SSL_EXCEPTIONS_ENTRY = "eblocker-config/sslExceptions.json";

    private final SslExceptionService sslExceptionService;

    @AssistedInject
    public SslExceptionsBackupProvider(SslExceptionService sslExceptionService,
                                       @Assisted @Nullable CryptoService cryptoService) {
        super(cryptoService);
        this.sslExceptionService = sslExceptionService;
    }

    @Override
    public void exportConfiguration(JarOutputStream outputStream) throws IOException {
        if (!canEncrypt()) {
            LOG.error("Cannot encrypt HTTPS exceptions backup");
            throw new EncryptionUnavailableException("Cannot encrypt HTTPS exceptions backup");
        }
        SslExceptionsBackup backup = new SslExceptionsBackup();
        backup.setFormat(SslExceptionsBackup.BACKUP_FORMAT);
        backup.setSchemaVersion(SslExceptionsBackup.SCHEMA_VERSION);
        if (sslExceptionService != null) {
            List<SslExactException> exactSource = sslExceptionService.getExactExceptionsForBackup();
            List<SslExceptionsBackup.ExactExceptionBackup> exact = new ArrayList<>();
            if (exactSource != null) {
                for (SslExactException exception : exactSource) {
                    if (exception != null) {
                        exact.add(toBackup(exception));
                    }
                }
            }
            backup.setExactExceptions(exact);
            List<SslTempException> tempSource = sslExceptionService.getTempExceptionsForBackup();
            List<SslExceptionsBackup.TempExceptionBackup> temp = new ArrayList<>();
            if (tempSource != null) {
                for (SslTempException exception : tempSource) {
                    if (exception != null) {
                        temp.add(toBackup(exception));
                    }
                }
            }
            backup.setTempExceptions(temp);
            List<SslSuggestionDismissal> dismissalSource = sslExceptionService.getDismissalsForBackup();
            List<SslExceptionsBackup.DismissalBackup> dismissals = new ArrayList<>();
            if (dismissalSource != null) {
                for (SslSuggestionDismissal dismissal : dismissalSource) {
                    if (dismissal != null) {
                        dismissals.add(toBackup(dismissal));
                    }
                }
            }
            backup.setDismissals(dismissals);
            List<SslExceptionAuditEntry> auditSource = sslExceptionService.getAuditEntriesForBackup();
            List<SslExceptionsBackup.AuditEntryBackup> audit = new ArrayList<>();
            if (auditSource != null) {
                for (SslExceptionAuditEntry entry : auditSource) {
                    if (entry != null) {
                        audit.add(toBackup(entry));
                    }
                }
            }
            backup.setAuditEntries(audit);
        }
        writeNextEntry(outputStream, SSL_EXCEPTIONS_ENTRY, objectMapper.writeValueAsBytes(backup));
    }

    @Override
    public void importConfiguration(JarInputStream inputStream, int schemaVersion) throws IOException {
        importConfiguration(inputStream, schemaVersion, false);
    }

    @Override
    public void verifyConfiguration(JarInputStream inputStream, int schemaVersion) throws IOException {
        importConfiguration(inputStream, schemaVersion, true);
    }

    private void importConfiguration(JarInputStream inputStream, int schemaVersion, boolean dryRun) throws IOException {
        JarEntry entry = inputStream.getNextJarEntry();
        if (entry == null) {
            // Older v7 backups without this entry: leave existing HTTPS exceptions untouched.
            return;
        }
        if (!SSL_EXCEPTIONS_ENTRY.equals(entry.getName())) {
            throw new CorruptedBackupException("Expected entry " + SSL_EXCEPTIONS_ENTRY + ", got " + entry.getName());
        }
        if (entry.isDirectory()) {
            throw new CorruptedBackupException("Entry " + SSL_EXCEPTIONS_ENTRY + " is a directory.");
        }
        if (!canDecrypt()) {
            inputStream.readAllBytes();
            addWarning(new BackupWarning(BackupWarning.Id.NO_PASSWORD_SSL_EXCEPTIONS_NOT_IMPORTED));
            return;
        }
        SslExceptionsBackup backup;
        try {
            backup = objectMapper.readValue(inputStream, SslExceptionsBackup.class);
        } catch (JsonProcessingException e) {
            if (isCausedByCryptoException(e)) {
                throw new DecryptionFailedException("Could not decrypt HTTPS exceptions backup");
            }
            throw e;
        }
        if (backup == null) {
            throw new CorruptedBackupException("Deserialized HTTPS exceptions backup object is null");
        }
        validateFormat(backup);
        if (sslExceptionService == null) {
            return;
        }
        Snapshot snapshot = toSnapshot(backup);
        int dropped;
        if (dryRun) {
            dropped = snapshot.invalidEntries + sslExceptionService.validateBackupRestore(
                    snapshot.exact, snapshot.temp, snapshot.dismissals, snapshot.audit);
        } else {
            dropped = snapshot.invalidEntries + sslExceptionService.restoreBackupState(
                    snapshot.exact, snapshot.temp, snapshot.dismissals, snapshot.audit);
        }
        if (dropped > 0) {
            addWarning(new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED));
        }
    }

    private void validateFormat(SslExceptionsBackup backup) {
        String format = backup.getFormat();
        if (format != null && !format.trim().isEmpty()
                && !SslExceptionsBackup.BACKUP_FORMAT.equals(format.trim())) {
            throw new UnsupportedBackupFormatException("Unsupported HTTPS exceptions backup entry format");
        }
        Integer version = backup.getSchemaVersion();
        if (version != null && version < 1) {
            backup.setSchemaVersion(SslExceptionsBackup.SCHEMA_VERSION);
        }
    }

    private SslExceptionsBackup.ExactExceptionBackup toBackup(SslExactException exception) {
        SslExceptionsBackup.ExactExceptionBackup backup = new SslExceptionsBackup.ExactExceptionBackup();
        backup.setId(exception.getId());
        backup.setHost(exception.getHost());
        backup.setLabel(exception.getLabel());
        backup.setCreatedBy(exception.getCreatedBy());
        backup.setCreatedAt(exception.getCreatedAt());
        backup.setEnabled(exception.isEnabled());
        backup.setAuditId(exception.getAuditId());
        return backup;
    }

    private SslExceptionsBackup.TempExceptionBackup toBackup(SslTempException exception) {
        SslExceptionsBackup.TempExceptionBackup backup = new SslExceptionsBackup.TempExceptionBackup();
        backup.setId(exception.getId());
        backup.setHost(exception.getHost());
        backup.setScope(exception.getScope() == null ? null : exception.getScope().name());
        backup.setDeviceIds(new ArrayList<>(exception.getDeviceIds()));
        backup.setCreatedAt(exception.getCreatedAt());
        backup.setExpiresAt(exception.getExpiresAt());
        backup.setState(exception.getState() == null ? null : exception.getState().name());
        backup.setSource(exception.getSource());
        backup.setCreatedBy(exception.getCreatedBy());
        backup.setRevokedAt(exception.getRevokedAt());
        backup.setAuditId(exception.getAuditId());
        return backup;
    }

    private SslExceptionsBackup.DismissalBackup toBackup(SslSuggestionDismissal dismissal) {
        SslExceptionsBackup.DismissalBackup backup = new SslExceptionsBackup.DismissalBackup();
        backup.setKey(dismissal.getKey());
        backup.setDismissedAt(dismissal.getDismissedAt());
        return backup;
    }

    private SslExceptionsBackup.AuditEntryBackup toBackup(SslExceptionAuditEntry entry) {
        SslExceptionsBackup.AuditEntryBackup backup = new SslExceptionsBackup.AuditEntryBackup();
        backup.setId(entry.getId());
        backup.setAction(entry.getAction());
        backup.setTargetId(entry.getTargetId());
        backup.setHost(entry.getHost());
        backup.setDeviceIds(new ArrayList<>(entry.getDeviceIds()));
        backup.setCreatedAt(entry.getCreatedAt());
        backup.setActorRef(entry.getActorRef());
        backup.setBefore(entry.getBefore() == null ? null : new LinkedHashMap<>(entry.getBefore()));
        backup.setUndone(entry.isUndone());
        backup.setUndoneAt(entry.getUndoneAt());
        backup.setExpiresAt(entry.getExpiresAt());
        return backup;
    }

    private Snapshot toSnapshot(SslExceptionsBackup backup) {
        Snapshot snapshot = new Snapshot();
        for (SslExceptionsBackup.ExactExceptionBackup source : backup.getExactExceptions()) {
            if (source == null) {
                snapshot.invalidEntries++;
                continue;
            }
            SslExactException exception = new SslExactException();
            exception.setId(source.getId());
            exception.setHost(source.getHost());
            exception.setLabel(source.getLabel());
            exception.setCreatedBy(source.getCreatedBy());
            exception.setCreatedAt(source.getCreatedAt());
            exception.setEnabled(source.isEnabled());
            exception.setAuditId(source.getAuditId());
            snapshot.exact.add(exception);
        }
        for (SslExceptionsBackup.TempExceptionBackup source : backup.getTempExceptions()) {
            if (source == null) {
                snapshot.invalidEntries++;
                continue;
            }
            SslTempException exception = new SslTempException();
            exception.setId(source.getId());
            exception.setHost(source.getHost());
            try {
                exception.setScope(parseScope(source.getScope()));
                exception.setState(parseState(source.getState()));
            } catch (IllegalArgumentException e) {
                snapshot.invalidEntries++;
                continue;
            }
            exception.setDeviceIds(source.getDeviceIds());
            exception.setCreatedAt(source.getCreatedAt());
            exception.setExpiresAt(source.getExpiresAt());
            exception.setSource(source.getSource());
            exception.setCreatedBy(source.getCreatedBy());
            exception.setRevokedAt(source.getRevokedAt());
            exception.setAuditId(source.getAuditId());
            snapshot.temp.add(exception);
        }
        for (SslExceptionsBackup.DismissalBackup source : backup.getDismissals()) {
            if (source == null) {
                snapshot.invalidEntries++;
                continue;
            }
            snapshot.dismissals.add(new SslSuggestionDismissal(source.getKey(), source.getDismissedAt()));
        }
        for (SslExceptionsBackup.AuditEntryBackup source : backup.getAuditEntries()) {
            if (source == null) {
                snapshot.invalidEntries++;
                continue;
            }
            SslExceptionAuditEntry entry = new SslExceptionAuditEntry();
            entry.setId(source.getId());
            entry.setAction(source.getAction());
            entry.setTargetId(source.getTargetId());
            entry.setHost(source.getHost());
            entry.setDeviceIds(source.getDeviceIds());
            entry.setCreatedAt(source.getCreatedAt());
            entry.setActorRef(source.getActorRef());
            Map<String, Object> before = source.getBefore();
            entry.setBefore(before == null ? null : new LinkedHashMap<>(before));
            entry.setUndone(source.isUndone());
            entry.setUndoneAt(source.getUndoneAt());
            entry.setExpiresAt(source.getExpiresAt());
            snapshot.audit.add(entry);
        }
        return snapshot;
    }

    private SslTempException.Scope parseScope(String value) {
        if (value == null || value.trim().isEmpty()) {
            return SslTempException.Scope.ALL_DEVICES;
        }
        return SslTempException.Scope.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private SslTempException.State parseState(String value) {
        if (value == null || value.trim().isEmpty()) {
            return SslTempException.State.ACTIVE;
        }
        return SslTempException.State.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private boolean isCausedByCryptoException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof CryptoException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static final class Snapshot {
        private final List<SslExactException> exact = new ArrayList<>();
        private final List<SslTempException> temp = new ArrayList<>();
        private final List<SslSuggestionDismissal> dismissals = new ArrayList<>();
        private final List<SslExceptionAuditEntry> audit = new ArrayList<>();
        private int invalidEntries;
    }
}
