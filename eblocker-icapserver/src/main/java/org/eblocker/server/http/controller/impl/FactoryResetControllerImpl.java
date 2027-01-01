package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.common.data.backup.FactoryResetRequest;
import org.eblocker.server.common.data.backup.FactoryResetVerificationResult;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DecryptionFailedException;
import org.eblocker.server.http.backup.FactoryResetVerificationException;
import org.eblocker.server.http.backup.IntegrityCheckFailedException;
import org.eblocker.server.http.backup.PasswordRequiredException;
import org.eblocker.server.http.backup.UnsignedBackupRejectedException;
import org.eblocker.server.http.backup.UnsupportedBackupFormatException;
import org.eblocker.server.http.backup.UnsupportedBackupVersionException;
import org.eblocker.server.http.controller.FactoryResetController;
import org.eblocker.server.http.service.ConfigurationBackupFileService;
import org.eblocker.server.http.service.ConfigurationBackupService;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.SecurityService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.HistoryUsbService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

@Singleton
public class FactoryResetControllerImpl implements FactoryResetController {
    @Inject
    private com.google.inject.Provider<org.eblocker.server.common.data.HistoryStatistics> statistics;

    private static final Logger log = LoggerFactory.getLogger(FactoryResetControllerImpl.class);
    private final DeveloperModeService mode;
    private final SecurityService security;
    private final HistoryUsbService history;
    // The USB helper has one current export. Never authorize a previous attempt.
    private String preparedToken;
    private final ConfigurationBackupService backupService;
    private final ConfigurationBackupFileService backupFileService;

    @Inject
    public FactoryResetControllerImpl(DeveloperModeService mode,
                                      SecurityService security,
                                      HistoryUsbService history,
                                      ConfigurationBackupService backupService,
                                      ConfigurationBackupFileService backupFileService) {
        this.mode = mode;
        this.security = security;
        this.history = history;
        this.backupService = backupService;
        this.backupFileService = backupFileService;
    }

    @Override
    public synchronized FactoryResetVerificationResult verifyFactoryReset(Request request, Response response) throws IOException {
        requireAdmin(request);
        ConfigBackupReference reference = request.getBodyAs(ConfigBackupReference.class);
        if (reference == null || reference.getFileReference() == null || reference.getFileReference().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.factory_reset.error.file_required");
        }
        if (reference.getPassword() == null || reference.getPassword().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        }
        Path localFile = backupFileService.getVerifiedLocalPath(reference.getFileReference());
        try {
            byte[] backup = Files.readAllBytes(localFile);
            FactoryResetVerificationResult result =
                    backupService.verifyConfigurationForFactoryReset(backup, reference.getPassword());
            if (preparedToken != null) {
                backupService.revokeFactoryResetVerificationToken(preparedToken);
                preparedToken = null;
            }
            try {
                history.prepare(reference.getPassword(), backup);
                requireAdmin(request);
                preparedToken = result.getToken();
            } catch (RuntimeException failure) {
                backupService.revokeFactoryResetVerificationToken(result.getToken());
                throw failure;
            }
            log.info("Verified configuration export for factory reset, token expires at {}", result.getExpiresAt());
            return result;
        } catch (PasswordRequiredException e) {
            log.error("Could not verify backup for factory reset due to missing password");
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        } catch (CorruptedBackupException e) {
            log.error("Could not verify corrupted backup for factory reset", e);
            throw new BadRequestException("adminconsole.config_backup.error.corrupted");
        } catch (UnsupportedBackupFormatException e) {
            log.error("Could not process backup with unsupported format", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_format");
        } catch (UnsupportedBackupVersionException e) {
            log.error("Could not verify backup with unsupported version for factory reset", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_version");
        } catch (IntegrityCheckFailedException e) {
            log.error("Could not verify backup due to failed integrity check for factory reset", e);
            throw new BadRequestException("adminconsole.config_backup.error.integrity_failed");
        } catch (UnsignedBackupRejectedException e) {
            log.error("Could not verify unsigned backup for factory reset", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsigned_backup");
        } catch (DecryptionFailedException e) {
            log.error("Could not verify backup due to invalid password for factory reset", e);
            throw new BadRequestException("adminconsole.config_backup.error.invalid_password");
        } catch (FactoryResetVerificationException e) {
            log.warn("Factory reset export verification rejected: {}", e.getErrorKey());
            throw new BadRequestException(e.getErrorKey());
        } catch (NoSuchFileException e) {
            log.warn("Uploaded backup file for factory reset verification no longer exists", e);
            throw new BadRequestException("adminconsole.config_backup.error.upload_failure");
        }
    }

    @Override
    public synchronized void revokeFactoryResetVerification(Request request, Response response) {
        FactoryResetRequest resetRequest = request.getBodyAs(FactoryResetRequest.class);
        if (resetRequest != null && resetRequest.getToken() != null) {
            backupService.revokeFactoryResetVerificationToken(resetRequest.getToken());
            if (resetRequest.getToken().equals(preparedToken)) preparedToken = null;
            log.info("Revoked factory reset verification token");
        }
    }

    @Override
    public synchronized void factoryReset(Request request, Response response) throws IOException {
        requireAdmin(request);
        FactoryResetRequest resetRequest = request.getBodyAs(FactoryResetRequest.class);
        if (resetRequest == null || resetRequest.getToken() == null || !resetRequest.getToken().equals(preparedToken)) {
            throw new BadRequestException(FactoryResetVerificationException.VERIFICATION_REQUIRED);
        }
        try {
            requireConfirmation(resetRequest);
            preparedToken = null;
            backupService.consumeFactoryResetVerificationToken(resetRequest.getToken());
        } catch (FactoryResetVerificationException e) {
            log.warn("Factory reset rejected: {}", e.getErrorKey());
            throw new BadRequestException(e.getErrorKey());
        }
        requireAdmin(request);
        if (statistics != null) {
            try {
                statistics.get().checkpoint();
            } catch (IOException | RuntimeException e) {
                throw new org.eblocker.server.http.web.exception.ConflictException("adminconsole.factory_reset.error.history_failed", e);
            }
        }
        requireAdmin(request);
        history.reset(resetRequest.getPassword());
        log.info("Requested factory reset after USB history export");
    }

    @Override
    public synchronized void restoreHistory(Request request, Response response) {
        requireAdmin(request);
        FactoryResetRequest restore = request.getBodyAs(FactoryResetRequest.class);
        requireConfirmation(restore);
        history.restore(restore.getPassword());
    }

    private void requireAdmin(Request request) {
        if (request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT) != AppContext.ADMINCONSOLE
                || !security.isPasswordRequired() || !mode.isActive()) {
            throw new ForbiddenException("adminconsole.factory_reset.error.admin_required");
        }
    }

    private void requireConfirmation(FactoryResetRequest request) {
        if (request == null || !request.isConfirmed()) {
            throw new BadRequestException("adminconsole.factory_reset.error.confirmation_required");
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new BadRequestException("adminconsole.factory_reset.error.password_required");
        }
    }
}
