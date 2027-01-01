/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.eblocker.server.common.data.BlockDevice;
import org.eblocker.server.common.data.BlockDevicePartition;
import org.eblocker.server.common.data.backup.ConfigBackupExportResult;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.common.data.events.EventLogger;
import org.eblocker.server.common.data.events.Events;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DecryptionFailedException;
import org.eblocker.server.http.backup.IntegrityCheckFailedException;
import org.eblocker.server.http.backup.PasswordRequiredException;
import org.eblocker.server.http.backup.UnsignedBackupRejectedException;
import org.eblocker.server.http.backup.UnsupportedBackupFormatException;
import org.eblocker.server.http.backup.UnsupportedBackupVersionException;
import org.eblocker.server.http.controller.ConfigurationBackupController;
import org.eblocker.server.http.service.ConfigurationBackupFileService;
import org.eblocker.server.http.service.ConfigurationBackupService;
import org.eblocker.server.http.service.DiskInfoService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import java.nio.file.StandardCopyOption;

public class ConfigurationBackupControllerImpl implements ConfigurationBackupController {
    private static final Logger LOG = LoggerFactory.getLogger(ConfigurationBackupControllerImpl.class);
    private final ConfigurationBackupService backupService;
    private final ConfigurationBackupFileService backupFileService;
    private final DiskInfoService diskInfoService;
    private final EventLogger eventLogger;

    @Inject
    public ConfigurationBackupControllerImpl(ConfigurationBackupService backupService,
                                             ConfigurationBackupFileService backupFileService,
                                             DiskInfoService diskInfoService,
                                             EventLogger eventLogger
                                             ) {
        this.backupService = backupService;
        this.backupFileService = backupFileService;
        this.diskInfoService = diskInfoService;
        this.eventLogger = eventLogger;
    }

    /**
     * Writes a backup of the settings to a temporary file and returns a reference for immediate
     * download to the client.
     * @param request
     * @param response
     * @return
     */
    @Override
    public ConfigBackupExportResult exportConfiguration(Request request, Response response) {
        ConfigBackupReference reference = request.getBodyAs(ConfigBackupReference.class);
        if (reference == null) {
            String message = "ConfigBackupReference is missing from request";
            LOG.error(message);
            throw new BadRequestException(message);
        }
        if (!reference.isPasswordRequired() || isBlank(reference.getPassword())) {
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        }
        try {
            Path tempFile = backupFileService.createTempFile();
            try (OutputStream outputStream = Files.newOutputStream(tempFile)) {
                ConfigBackupExportResult result = backupService.exportConfiguration(outputStream, reference.getPassword());
                LOG.debug("Successfully exported configuration backup to {}", tempFile);
                ConfigBackupReference responseReference =
                        new ConfigBackupReference(tempFile.getFileName().toString(), null, true);
                responseReference.setSigned(true);
                result.setConfigBackupReference(responseReference);
                return result;
            }
        } catch (PasswordRequiredException e) {
            LOG.warn("Could not export configuration backup: password required");
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        } catch (Exception e) {
            LOG.error("Could not export configuration to local file", e);
            throw new EblockerException("adminconsole.config_backup.error.export_failure");
        }
    }

    /**
     * Returns a previously exported configuration backup
     * @param request
     * @param response
     * @return
     */
    @Override
    public ByteBuf downloadConfiguration(Request request, Response response) {
        String fileReference = request.getHeader("configBackupFileReference");
        Path localFile = backupFileService.getVerifiedLocalPath(fileReference);
        String timestampedFilename = backupFileService.getTimestampedFilename(null);
        response.addHeader("Content-Disposition", "attachment; filename=\"" + timestampedFilename + "\"");
        response.setContentType("application/octet-stream");
        try {
            byte[] bytes = Files.readAllBytes(localFile);
            LOG.debug("Read {} bytes of configuration backup from {}", bytes.length, localFile);
            return Unpooled.wrappedBuffer(bytes);
        } catch (Exception e) {
            LOG.error("Could not read exported backup file '{}' from disk", localFile, e);
            throw new EblockerException("adminconsole.config_backup.error.download_failure");
        }
    }

    /**
     * Saves an uploaded configuration backup and returns whether a password is required to recover keys
     * @param request
     * @param response
     * @return
     */
    @Override
    public ConfigBackupReference uploadConfiguration(Request request, Response response) {
        Path tempFile;
        try (InputStream inputStream = request.getBodyAsStream()) {
            tempFile = backupFileService.createTempFile();
            Files.copy(inputStream, tempFile, StandardCopyOption.REPLACE_EXISTING);
            LOG.debug("Wrote uploaded backup file to: {}", tempFile);
        } catch (Exception e) {
            LOG.error("Could not write uploaded backup to disk", e);
            throw new EblockerException("adminconsole.config_backup.error.upload_failure");
        }
        try (InputStream localInputStream = Files.newInputStream(tempFile)) {
            ConfigBackupReference metadata = backupService.inspectBackup(localInputStream);
            if (metadata == null) {
                try (InputStream fallbackInputStream = Files.newInputStream(tempFile)) {
                    boolean passwordRequired = backupService.requiresPassword(fallbackInputStream);
                    boolean signed;
                    try (InputStream signedInputStream = Files.newInputStream(tempFile)) {
                        signed = backupService.isSigned(signedInputStream);
                    }
                    ConfigBackupReference fallback = new ConfigBackupReference(tempFile.getFileName().toString(), null, passwordRequired);
                    fallback.setSigned(signed);
                    return fallback;
                }
            }
            ConfigBackupReference result = new ConfigBackupReference(tempFile.getFileName().toString(), null, metadata.isPasswordRequired());
            result.setSigned(metadata.isSigned());
            return result;
        } catch (PasswordRequiredException e) {
            LOG.error("Could not upload backup due to missing password");
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        } catch (CorruptedBackupException e) {
            LOG.error("Could not upload corrupted backup", e);
            throw new BadRequestException("adminconsole.config_backup.error.corrupted");
        } catch (UnsupportedBackupFormatException e) {
            LOG.error("Could not process backup with unsupported format", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_format");
        } catch (UnsupportedBackupVersionException e) {
            LOG.error("Could not upload backup with unsupported version", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_version");
        } catch (IntegrityCheckFailedException e) {
            LOG.error("Could not upload backup with invalid integrity metadata", e);
            throw new BadRequestException("adminconsole.config_backup.error.integrity_failed");
        } catch (UnsignedBackupRejectedException e) {
            LOG.error("Could not upload unsigned backup", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsigned_backup");
        } catch (DecryptionFailedException e) {
            LOG.error("Could not upload backup due to invalid password", e);
            throw new BadRequestException("adminconsole.config_backup.error.invalid_password");
        } catch (Exception e) {
            LOG.error("Could not inspect uploaded backup", e);
            throw new EblockerException("adminconsole.config_backup.error.upload_failure");
        }
    }

    /**
     * Verifies a previously uploaded configuration backup
     * @param request
     * @param response
     */
    @Override
    public ConfigBackupImportResult verifyConfiguration(Request request, Response response) {
        ConfigBackupReference reference = request.getBodyAs(ConfigBackupReference.class);
        if (reference == null) {
            String message = "ConfigBackupReference is missing from request";
            LOG.error(message);
            throw new BadRequestException(message);
        }
        Path localFile = backupFileService.getVerifiedLocalPath(reference.getFileReference());
        try (InputStream inputStream = Files.newInputStream(localFile)) {
            ConfigBackupImportResult result = backupService.verifyConfiguration(inputStream, reference.getPassword(),
                    reference.isIncludeKeys(), reference.isAllowUnsigned());
            if (result.hasWarnings()) {
                LOG.warn("Verified configuration backup with warnings: {}", result.getWarnings());
            } else {
                LOG.info("Successfully verified configuration backup");
            }
            return result;
        } catch (PasswordRequiredException e) {
            LOG.error("Could not verify backup due to missing password");
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        } catch (CorruptedBackupException e) {
            LOG.error("Could not verify corrupted backup", e);
            throw new BadRequestException("adminconsole.config_backup.error.corrupted");
        } catch (UnsupportedBackupFormatException e) {
            LOG.error("Could not process backup with unsupported format", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_format");
        } catch (UnsupportedBackupVersionException e) {
            LOG.error("Could not verify backup with unsupported version", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_version");
        } catch (IntegrityCheckFailedException e) {
            LOG.error("Could not verify backup due to failed integrity check", e);
            throw new BadRequestException("adminconsole.config_backup.error.integrity_failed");
        } catch (UnsignedBackupRejectedException e) {
            LOG.error("Could not verify unsigned backup", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsigned_backup");
        } catch (DecryptionFailedException e) {
            LOG.error("Could not verify backup due to invalid password", e);
            throw new BadRequestException("adminconsole.config_backup.error.invalid_password");
        } catch (Exception e) {
            LOG.error("Could not verify backup", e);
            throw new EblockerException("adminconsole.config_backup.error.verification_failure");
        }
    }

    /**
     * Imports a previously uploaded configuration backup
     * @param request
     * @param response
     */
    @Override
    public ConfigBackupImportResult importConfiguration(Request request, Response response) {
        ConfigBackupReference reference = request.getBodyAs(ConfigBackupReference.class);
        if (reference == null) {
            String message = "ConfigBackupReference is missing from request";
            LOG.error(message);
            throw new BadRequestException(message);
        }
        Path localFile = backupFileService.getVerifiedLocalPath(reference.getFileReference());
        try (InputStream inputStream = Files.newInputStream(localFile)) {
            ConfigBackupImportResult result = backupService.importConfiguration(inputStream, reference.getPassword(),
                    reference.isIncludeKeys(), reference.isAllowUnsigned());
            if (result.hasWarnings()) {
                LOG.warn("Imported configuration backup with warnings: {}", result.getWarnings());
            } else {
                LOG.info("Successfully imported configuration backup");
            }
            String clientFileName = reference.getClientFileName();
            eventLogger.log(Events.configurationBackupRestored(clientFileName != null ? clientFileName : "unknown file"));
            return result;
        } catch (PasswordRequiredException e) {
            LOG.error("Could not import backup due to missing password");
            throw new BadRequestException("adminconsole.config_backup.error.password_required");
        } catch (CorruptedBackupException e) {
            LOG.error("Could not import corrupted backup", e);
            throw new BadRequestException("adminconsole.config_backup.error.corrupted");
        } catch (UnsupportedBackupFormatException e) {
            LOG.error("Could not process backup with unsupported format", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_format");
        } catch (UnsupportedBackupVersionException e) {
            LOG.error("Could not import backup with unsupported version", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsupported_version");
        } catch (IntegrityCheckFailedException e) {
            LOG.error("Could not import backup due to failed integrity check", e);
            throw new BadRequestException("adminconsole.config_backup.error.integrity_failed");
        } catch (UnsignedBackupRejectedException e) {
            LOG.error("Could not import unsigned backup", e);
            throw new BadRequestException("adminconsole.config_backup.error.unsigned_backup");
        } catch (DecryptionFailedException e) {
            LOG.error("Could not import backup due to invalid password", e);
            throw new BadRequestException("adminconsole.config_backup.error.invalid_password");
        } catch (Exception e) {
            LOG.error("Could not import backup", e);
            throw new EblockerException("adminconsole.config_backup.error.import_failure");
        }
    }

    @Override
    public BlockDevicePartition getMountedPartition(Request request, Response response) {
        try {
            return getPartition();
        } catch (IOException e) {
            LOG.error("Could not search mounted partition", e);
            throw new EblockerException("adminconsole.config_backup.error.disk_error");
        }
    }

    private BlockDevicePartition getPartition() throws IOException {
        BlockDevice mountedPartition = diskInfoService.getMountedPartition();
        if (mountedPartition != null) {
            BlockDevicePartition result = new BlockDevicePartition();
            result.setPath(mountedPartition.getPath());
            result.setFriendlyName(mountedPartition.getFriendlyName());
            result.setAttached(true);
            return result;
        }
        return null;
    }

    @Override
    public BlockDevicePartition moveToExternalDisk(Request request, Response response) {
        ConfigBackupReference reference = request.getBodyAs(ConfigBackupReference.class);
        if (reference == null) {
            String message = "ConfigBackupReference is missing from request";
            LOG.error(message);
            throw new BadRequestException(message);
        }

        BlockDevicePartition partition;
        // partition still mounted?
        try {
            partition = getPartition();
        } catch(IOException e) {
            LOG.error("Could not move backup {} to external disk. Could not get mounted partition.", reference.getFileReference(), e);
            throw new EblockerException("adminconsole.config_backup.error.disk_error");
        }

        if (partition == null) {
            LOG.error("Could not move backup {} to external disk. Partition is not mounted any more.", reference.getFileReference());
            throw new EblockerException("adminconsole.config_backup.error.disk_error");
        }

        try {
            backupFileService.moveToExternalDisk(reference.getFileReference());
        } catch (IOException e) {
            LOG.error("Could not move backup {} to external disk", reference.getFileReference(), e);
            throw new EblockerException("adminconsole.config_backup.error.disk_error");
        }

        try {
            backupFileService.unmountExternalDisk();
        } catch (IOException | InterruptedException e) {
            LOG.error("Could not unmount external disk", e);
            throw new EblockerException("adminconsole.config_backup.error.disk_error");
        }
        return partition;
    }

    @Override
    public BlockDevicePartition getPartitionStatus(Request request, Response response) {
        BlockDevicePartition givenPartition = request.getBodyAs(BlockDevicePartition.class);
        if (givenPartition == null) {
            String message = "BlockDevicePartition is missing from request";
            LOG.error(message);
            throw new BadRequestException(message);
        }
        try {
            BlockDevice attachedPartition = diskInfoService.getPartitionByPath(givenPartition.getPath());
            givenPartition.setAttached(attachedPartition != null);
            return givenPartition;
        } catch (IOException e) {
            LOG.error("Could not get partition status of {}", givenPartition.getPath(), e);
            throw new EblockerException("adminconsole.config_backup.error.disk_error");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
