package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.common.data.backup.FactoryResetRequest;
import org.eblocker.server.common.data.backup.FactoryResetVerificationResult;
import org.eblocker.server.common.system.ScriptRunner;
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
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

public class FactoryResetControllerImpl implements FactoryResetController {
    private static final Logger log = LoggerFactory.getLogger(FactoryResetControllerImpl.class);
    private final ScriptRunner scriptRunner;
    private final String factoryResetScript;
    private final ConfigurationBackupService backupService;
    private final ConfigurationBackupFileService backupFileService;

    @Inject
    public FactoryResetControllerImpl(ScriptRunner scriptRunner,
                                      @Named("factory.reset.command") String factoryResetScript,
                                      ConfigurationBackupService backupService,
                                      ConfigurationBackupFileService backupFileService) {
        this.scriptRunner = scriptRunner;
        this.factoryResetScript = factoryResetScript;
        this.backupService = backupService;
        this.backupFileService = backupFileService;
    }

    @Override
    public FactoryResetVerificationResult verifyFactoryReset(Request request, Response response) throws IOException {
        ConfigBackupReference reference = request.getBodyAs(ConfigBackupReference.class);
        if (reference == null || reference.getFileReference() == null || reference.getFileReference().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.factory_reset.error.file_required");
        }
        if (reference.getPassword() == null || reference.getPassword().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        }
        Path localFile = backupFileService.getVerifiedLocalPath(reference.getFileReference());
        try (InputStream inputStream = Files.newInputStream(localFile)) {
            FactoryResetVerificationResult result =
                    backupService.verifyConfigurationForFactoryReset(inputStream, reference.getPassword());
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
    public void revokeFactoryResetVerification(Request request, Response response) {
        FactoryResetRequest resetRequest = request.getBodyAs(FactoryResetRequest.class);
        if (resetRequest != null && resetRequest.getToken() != null) {
            backupService.revokeFactoryResetVerificationToken(resetRequest.getToken());
            log.info("Revoked factory reset verification token");
        }
    }

    @Override
    public void factoryReset(Request request, Response response) throws IOException, InterruptedException {
        FactoryResetRequest resetRequest = request.getBodyAs(FactoryResetRequest.class);
        if (resetRequest == null || resetRequest.getToken() == null || resetRequest.getToken().trim().isEmpty()) {
            throw new BadRequestException(FactoryResetVerificationException.VERIFICATION_REQUIRED);
        }
        try {
            backupService.consumeFactoryResetVerificationToken(resetRequest.getToken());
        } catch (FactoryResetVerificationException e) {
            log.warn("Factory reset rejected: {}", e.getErrorKey());
            throw new BadRequestException(e.getErrorKey());
        }
        log.info("Requested factory reset");
        scriptRunner.runScript(factoryResetScript);
        log.info("Completed factory reset" + factoryResetScript);
    }
}
