package org.eblocker.server.http.service;

import org.eblocker.crypto.CryptoService;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.backup.ConfigBackupExportResult;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.common.data.backup.FactoryResetRequest;
import org.eblocker.server.common.data.backup.FactoryResetVerificationResult;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.SecurityService;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
import org.eblocker.server.http.backup.BackupProvider;
import org.eblocker.server.http.backup.BackupProviderFactory;
import org.eblocker.server.http.backup.BlockersBackupProvider;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DnsBackupProvider;
import org.eblocker.server.http.backup.FactoryResetVerificationException;
import org.eblocker.server.http.backup.GeneralSettingsBackupProvider;
import org.eblocker.server.http.backup.HttpsKeysBackupProvider;
import org.eblocker.server.http.backup.NetworkBackupProvider;
import org.eblocker.server.http.backup.OpenVpnClientBackupProvider;
import org.eblocker.server.http.backup.OpenVpnServerBackupProvider;
import org.eblocker.server.http.backup.RegistrationBackupProvider;
import org.eblocker.server.http.backup.SslExceptionsBackupProvider;
import org.eblocker.server.http.backup.TorConfigBackupProvider;
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.eblocker.server.http.controller.impl.FactoryResetControllerImpl;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConfigurationBackupFactoryResetTest {
    private static final String PASSWORD = "synthetic-test-password";

    @TempDir
    Path tmpDir;

    private final Map<String, byte[]> entries = new LinkedHashMap<>();
    private ConfigurationBackupService service;
    private FactoryResetControllerImpl controller;
    private HistoryUsbService history;
    private SecurityService security;
    private DeveloperModeService mode;
    private ConfigurationBackupFileService fileService;
    private Request request;
    private Response response;
    private final java.util.List<CryptoService> createdWithCrypto = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        entries.put(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{\"httpsEnabledState\":true}".getBytes(StandardCharsets.UTF_8));
        entries.put(AppModulesBackupProvider.APP_MODULES_ENTRY, "{\"modules\":[]}".getBytes(StandardCharsets.UTF_8));
        entries.put(UsersBackupProvider.USERS_ENTRY, "{\"devices\":[]}".getBytes(StandardCharsets.UTF_8));
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY, "{\"blockers\":[]}".getBytes(StandardCharsets.UTF_8));
        entries.put(TorConfigBackupProvider.TOR_ENTRY, "{\"countries\":[]}".getBytes(StandardCharsets.UTF_8));
        entries.put(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, "{\"enabled\":false}".getBytes(StandardCharsets.UTF_8));
        entries.put(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, "[]".getBytes(StandardCharsets.UTF_8));
        entries.put(RegistrationBackupProvider.REGISTRATION_ENTRY, "{\"registrationState\":\"NEW\"}".getBytes(StandardCharsets.UTF_8));
        entries.put(DnsBackupProvider.DNS_ENTRY, "{\"dns\":[]}".getBytes(StandardCharsets.UTF_8));
        entries.put(GeneralSettingsBackupProvider.GENERAL_ENTRY, "{\"autoEnableNewDevices\":false}".getBytes(StandardCharsets.UTF_8));
        entries.put(NetworkBackupProvider.NETWORK_ENTRY, "{\"automatic\":true}".getBytes(StandardCharsets.UTF_8));
        entries.put(WireGuardBackupProvider.WIREGUARD_ENTRY,
                "{\"format\":\"shedowe-wireguard-backup-v1\",\"server\":{\"mode\":\"AUS\",\"peers\":[]},\"provider\":{\"profiles\":[]}}"
                        .getBytes(StandardCharsets.UTF_8));
        entries.put(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY,
                ("{\"format\":\"shedowe-ssl-exceptions-backup-v1\",\"schemaVersion\":1,"
                        + "\"exactExceptions\":[],\"tempExceptions\":[],\"dismissals\":[],\"auditEntries\":[]}")
                        .getBytes(StandardCharsets.UTF_8));

        DataSource dataSource = Mockito.mock(DataSource.class);
        when(dataSource.getVersion()).thenReturn("42");
        service = new ConfigurationBackupService(dataSource, createProviderFactory());
        history = Mockito.mock(HistoryUsbService.class);
        security = Mockito.mock(SecurityService.class);
        mode = Mockito.mock(DeveloperModeService.class);
        when(mode.isActive()).thenReturn(true);
        when(security.isPasswordRequired()).thenReturn(true);
        fileService = Mockito.mock(ConfigurationBackupFileService.class);
        controller = new FactoryResetControllerImpl(mode, security, history, service, fileService);
        request = Mockito.mock(Request.class);
        when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(AppContext.ADMINCONSOLE);
        response = Mockito.mock(Response.class);
    }

    @Test
    void freshCompleteExportWithCorrectPasswordAllowsReset() throws Exception {
        byte[] archive = export();
        Path file = writeUpload(archive);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        ConfigBackupReference reference = new ConfigBackupReference("upload-1", PASSWORD, true);
        when(request.getBodyAs(ConfigBackupReference.class)).thenReturn(reference);

        createdWithCrypto.clear();
        FactoryResetVerificationResult result = controller.verifyFactoryReset(request, response);
        assertNotNull(result.getToken());
        assertFalse(createdWithCrypto.isEmpty());
        assertTrue(createdWithCrypto.stream().allMatch(java.util.Objects::nonNull),
                "Factory reset verification must decrypt all stored keys (includeKeys=true)");

        FactoryResetRequest resetRequest = new FactoryResetRequest();
        resetRequest.setToken(result.getToken());
        resetRequest.setConfirmed(true);
        resetRequest.setPassword(PASSWORD);
        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(resetRequest);
        controller.factoryReset(request, response);
        verify(history).prepare(PASSWORD, archive);
        verify(history).reset(PASSWORD);

        // One-time proof cannot be reused:
        BadRequestException reused = assertThrows(BadRequestException.class,
                () -> controller.factoryReset(request, response));
        assertEquals(FactoryResetVerificationException.VERIFICATION_REQUIRED, reused.getMessage());
    }

    @Test
    void requiresDeveloperModePasswordAndAdminContext() {
        when(mode.isActive()).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> controller.verifyFactoryReset(request, response));
        when(mode.isActive()).thenReturn(true);
        when(security.isPasswordRequired()).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> controller.factoryReset(request, response));
        when(security.isPasswordRequired()).thenReturn(true);
        when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(null);
        assertThrows(ForbiddenException.class, () -> controller.restoreHistory(request, response));
        Mockito.verifyNoInteractions(history);
    }

    @Test
    void failedExportInvalidatesEarlierResetAndDoesNotAllowReset() throws Exception {
        Path file = writeUpload(export());
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class)).thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));
        FactoryResetRequest reset = new FactoryResetRequest();
        reset.setToken(controller.verifyFactoryReset(request, response).getToken());
        reset.setConfirmed(true);
        reset.setPassword(PASSWORD);
        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(reset);
        Mockito.doThrow(new ConflictException()).when(history).prepare(any(), any());
        assertThrows(ConflictException.class, () -> controller.verifyFactoryReset(request, response));
        assertThrows(BadRequestException.class, () -> controller.factoryReset(request, response));
        verify(history, never()).reset(any());
    }

    @Test
    void resetNeedsConfirmationAndPasswordAndConsumesTokenEvenIfHelperFails() throws Exception {
        Path file = writeUpload(export());
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class)).thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));
        FactoryResetRequest reset = new FactoryResetRequest();
        reset.setToken(controller.verifyFactoryReset(request, response).getToken());
        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(reset);
        assertThrows(BadRequestException.class, () -> controller.factoryReset(request, response));
        reset.setConfirmed(true);
        assertThrows(BadRequestException.class, () -> controller.factoryReset(request, response));
        reset.setPassword(PASSWORD);
        when(mode.isActive()).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> controller.factoryReset(request, response));
        when(mode.isActive()).thenReturn(true);
        Mockito.doThrow(new ConflictException()).when(history).reset(PASSWORD);
        assertThrows(ConflictException.class, () -> controller.factoryReset(request, response));
        assertThrows(BadRequestException.class, () -> controller.factoryReset(request, response));
        verify(history).reset(PASSWORD);
    }

    @Test
    void restoreIsAnExplicitSeparateOperation() {
        FactoryResetRequest restore = new FactoryResetRequest();
        restore.setPassword(PASSWORD);
        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(restore);
        assertThrows(BadRequestException.class, () -> controller.restoreHistory(request, response));
        restore.setConfirmed(true);
        controller.restoreHistory(request, response);
        verify(history).restore(PASSWORD);
        Mockito.verifyNoMoreInteractions(history);
    }

    @Test
    void wrongPasswordBlocksReset() throws Exception {
        byte[] archive = export();
        Path file = writeUpload(archive);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", "wrong-password", true));

        BadRequestException error = assertThrows(BadRequestException.class,
                () -> controller.verifyFactoryReset(request, response));
        assertEquals("adminconsole.config_backup.error.invalid_password", error.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void missingPasswordOrAbortedUploadBlocksReset() throws Exception {
        byte[] archive = export();
        Path file = writeUpload(archive);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);

        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", " ", true));
        BadRequestException missingPassword = assertThrows(BadRequestException.class,
                () -> controller.verifyFactoryReset(request, response));
        assertEquals("adminconsole.config_backup.error.password_required", missingPassword.getMessage());

        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference(null, PASSWORD, true));
        BadRequestException aborted = assertThrows(BadRequestException.class,
                () -> controller.verifyFactoryReset(request, response));
        assertEquals("adminconsole.factory_reset.error.file_required", aborted.getMessage());

        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(null);
        BadRequestException noProof = assertThrows(BadRequestException.class,
                () -> controller.factoryReset(request, response));
        assertEquals(FactoryResetVerificationException.VERIFICATION_REQUIRED, noProof.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void exportRequiredBeforeFirstExport() {
        byte[] anyArchive = new byte[0];
        assertThrows(FactoryResetVerificationException.class,
                () -> service.verifyConfigurationForFactoryReset(new ByteArrayInputStream(anyArchive), PASSWORD));
    }

    @Test
    void missingComponentInArchiveBlocksReset() throws Exception {
        byte[] archive = export();
        byte[] missingEntry = removeEntry(archive, NetworkBackupProvider.NETWORK_ENTRY);
        Path file = writeUpload(missingEntry);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));

        BadRequestException error = assertThrows(BadRequestException.class,
                () -> controller.verifyFactoryReset(request, response));
        assertEquals(FactoryResetVerificationException.MISSING_COMPONENTS, error.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void olderOrForeignExportBlocksReset() throws Exception {
        byte[] firstExport = export();
        export(); // newer export exists; firstExport is now stale
        Path file = writeUpload(firstExport);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));

        BadRequestException error = assertThrows(BadRequestException.class,
                () -> controller.verifyFactoryReset(request, response));
        assertEquals(FactoryResetVerificationException.EXPORT_MISMATCH, error.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void configurationChangedAfterExportBlocksReset() throws Exception {
        byte[] archive = export();
        entries.put(UsersBackupProvider.USERS_ENTRY, "{\"devices\":[{\"name\":\"changed\"}]}".getBytes(StandardCharsets.UTF_8));
        Path file = writeUpload(archive);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));

        BadRequestException error = assertThrows(BadRequestException.class,
                () -> controller.verifyFactoryReset(request, response));
        assertEquals(FactoryResetVerificationException.CONFIGURATION_CHANGED, error.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void configurationChangedAfterVerificationBlocksReset() throws Exception {
        byte[] archive = export();
        Path file = writeUpload(archive);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));
        FactoryResetVerificationResult result = controller.verifyFactoryReset(request, response);

        entries.put(NetworkBackupProvider.NETWORK_ENTRY, "{\"automatic\":false}".getBytes(StandardCharsets.UTF_8));
        FactoryResetRequest resetRequest = new FactoryResetRequest();
        resetRequest.setToken(result.getToken());
        resetRequest.setConfirmed(true);
        resetRequest.setPassword(PASSWORD);
        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(resetRequest);

        BadRequestException error = assertThrows(BadRequestException.class,
                () -> controller.factoryReset(request, response));
        assertEquals(FactoryResetVerificationException.CONFIGURATION_CHANGED, error.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void exportWithWarningsIsNotCompleteForReset() throws Exception {
        DataSource dataSource = Mockito.mock(DataSource.class);
        when(dataSource.getVersion()).thenReturn("42");
        Map<String, byte[]> warningEntries = new LinkedHashMap<>(entries);
        GeneralSettingsBackupProvider warningProvider = mockProvider(GeneralSettingsBackupProvider.class,
                GeneralSettingsBackupProvider.GENERAL_ENTRY, warningEntries);
        when(warningProvider.getWarnings()).thenReturn(
                List.of(new BackupWarning(BackupWarning.Id.LICENSE_CRYPTO_FAILURE)));
        ConfigurationBackupService warningService = new ConfigurationBackupService(dataSource,
                createProviderFactoryWithGeneral(warningEntries, warningProvider));
        byte[] archive = export(warningService);
        FactoryResetVerificationException error = assertThrows(FactoryResetVerificationException.class,
                () -> warningService.verifyConfigurationForFactoryReset(new ByteArrayInputStream(archive), PASSWORD));
        assertEquals(FactoryResetVerificationException.EXPORT_INCOMPLETE, error.getErrorKey());
    }

    @Test
    void localEntitlementNoticeDoesNotBlockAnOtherwiseCompleteExport() throws Exception {
        DataSource dataSource = Mockito.mock(DataSource.class);
        when(dataSource.getVersion()).thenReturn("42");
        GeneralSettingsBackupProvider provider = mockProvider(GeneralSettingsBackupProvider.class,
                GeneralSettingsBackupProvider.GENERAL_ENTRY, entries);
        when(provider.getWarnings()).thenReturn(List.of(new BackupWarning(
                BackupWarning.Id.LICENSE_LOCAL_ONLY_NOT_BACKED_UP)), List.of());
        ConfigurationBackupService local = new ConfigurationBackupService(dataSource,
                createProviderFactoryWithGeneral(entries, provider));
        byte[] archive = export(local);
        local.consumeFactoryResetVerificationToken(local.verifyConfigurationForFactoryReset(archive, PASSWORD).getToken());
    }

    @Test
    void revokedVerificationTokenCannotBeUsedForReset() throws Exception {
        byte[] archive = export();
        Path file = writeUpload(archive);
        when(fileService.getVerifiedLocalPath("upload-1")).thenReturn(file);
        when(request.getBodyAs(ConfigBackupReference.class))
                .thenReturn(new ConfigBackupReference("upload-1", PASSWORD, true));
        FactoryResetVerificationResult result = controller.verifyFactoryReset(request, response);

        FactoryResetRequest cancelRequest = new FactoryResetRequest();
        cancelRequest.setToken(result.getToken());
        when(request.getBodyAs(FactoryResetRequest.class)).thenReturn(cancelRequest);
        controller.revokeFactoryResetVerification(request, response);

        BadRequestException error = assertThrows(BadRequestException.class,
                () -> controller.factoryReset(request, response));
        assertEquals(FactoryResetVerificationException.VERIFICATION_REQUIRED, error.getMessage());
        verify(history, never()).reset(any());
    }

    @Test
    void blockerRefreshIsMetadataButRuleChangesBlockReset() throws Exception {
        String template = "{\"blockers\":[{\"lastUpdate\":%d,\"enabled\":%s}]}";
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY, template.formatted(1, true).getBytes(StandardCharsets.UTF_8));
        byte[] archive = export();
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY, template.formatted(2, true).getBytes(StandardCharsets.UTF_8));
        String token = service.verifyConfigurationForFactoryReset(archive, PASSWORD).getToken();
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY, template.formatted(2, false).getBytes(StandardCharsets.UTF_8));
        FactoryResetVerificationException error = assertThrows(FactoryResetVerificationException.class,
                () -> service.consumeFactoryResetVerificationToken(token));
        assertEquals(FactoryResetVerificationException.CONFIGURATION_CHANGED, error.getErrorKey());
    }

    @Test
    void blockerRuntimeRefreshStatusIsMetadataButRuleAndEnabledChangesBlockReset() throws Exception {
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("READY", 100, true, "ads.example").getBytes(StandardCharsets.UTF_8));
        byte[] archive = export();

        // Refresh starts: READY -> UPDATE. The exported archive is still the current configuration.
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("UPDATE", 101, true, "ads.example").getBytes(StandardCharsets.UTF_8));
        String tokenDuringRefresh = service.verifyConfigurationForFactoryReset(archive, PASSWORD).getToken();

        // Refresh fails: UPDATE -> UPDATE_FAILED. Consuming the proof must still succeed.
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("UPDATE_FAILED", 102, true, "ads.example").getBytes(StandardCharsets.UTF_8));
        service.consumeFactoryResetVerificationToken(tokenDuringRefresh);

        // A later successful refresh (READY with new timestamp) must not block either.
        String tokenAfterFailedRefresh = service.verifyConfigurationForFactoryReset(archive, PASSWORD).getToken();
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("READY", 103, true, "ads.example").getBytes(StandardCharsets.UTF_8));
        service.consumeFactoryResetVerificationToken(tokenAfterFailedRefresh);

        // Real blocker content changes still block the reset.
        String tokenBeforeRuleChange = service.verifyConfigurationForFactoryReset(archive, PASSWORD).getToken();
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("READY", 104, true, "changed.example").getBytes(StandardCharsets.UTF_8));
        FactoryResetVerificationException ruleError = assertThrows(FactoryResetVerificationException.class,
                () -> service.consumeFactoryResetVerificationToken(tokenBeforeRuleChange));
        assertEquals(FactoryResetVerificationException.CONFIGURATION_CHANGED, ruleError.getErrorKey());

        // Restore the exported rule content, then change enabled: still blocks.
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("READY", 105, true, "ads.example").getBytes(StandardCharsets.UTF_8));
        String tokenBeforeDisable = service.verifyConfigurationForFactoryReset(archive, PASSWORD).getToken();
        entries.put(BlockersBackupProvider.BLOCKERS_ENTRY,
                blockerBackup("READY", 106, false, "ads.example").getBytes(StandardCharsets.UTF_8));
        FactoryResetVerificationException enabledError = assertThrows(FactoryResetVerificationException.class,
                () -> service.consumeFactoryResetVerificationToken(tokenBeforeDisable));
        assertEquals(FactoryResetVerificationException.CONFIGURATION_CHANGED, enabledError.getErrorKey());
    }

    private String blockerBackup(String updateStatus, long lastUpdate, boolean enabled, String content) {
        return "{\"blockers\":[{\"id\":1,\"name\":{\"en\":\"Ads\",\"de\":\"Ads\"},"
                + "\"description\":{\"en\":\"Ads\",\"de\":\"Ads\"},\"type\":\"DOMAIN\","
                + "\"category\":\"ADS\",\"lastUpdate\":" + lastUpdate + ",\"providedByEblocker\":false,"
                + "\"url\":\"https://lists.example/ads\",\"content\":\"" + content + "\","
                + "\"format\":\"DOMAINS\",\"error\":null,\"updateInterval\":\"DAYS\","
                + "\"updateStatus\":\"" + updateStatus + "\",\"enabled\":" + enabled + ","
                + "\"filterType\":\"blacklist\"}],\"elementHidingRules\":\"##.ad\","
                + "\"elementHidingEnabled\":true,\"typeIds\":{\"1\":\"ADS\"},"
                + "\"captivePortalRedirectorState\":false,\"dntHeaderState\":false,"
                + "\"httpReferrerRemovingState\":false,\"webRtcBlockingState\":false,"
                + "\"compressionMode\":\"GZIP\",\"httpsShieldMode\":\"OFF\","
                + "\"httpsShieldMediaAdblockEnabled\":false,"
                + "\"httpsShieldDownloadProtectionMode\":\"OFF\","
                + "\"httpsShieldVirusTotalApiKey\":null}";
    }

    private byte[] export() throws IOException {
        return export(service);
    }

    private byte[] export(ConfigurationBackupService target) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ConfigBackupExportResult result = target.exportConfiguration(out, PASSWORD);
        if (target == service) {
            assertFalse(result.hasWarnings());
        } else {
            assertTrue(result.hasWarnings());
        }
        return out.toByteArray();
    }

    private Path writeUpload(byte[] archive) throws IOException {
        Path file = Files.createTempFile(tmpDir, "eblocker-config", ".eblcfg");
        Files.write(file, archive);
        return file;
    }

    private BackupProviderFactory createProviderFactory() throws Exception {
        Map<String, BackupProvider> providers = new LinkedHashMap<>();
        providers.put(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, mockProvider(HttpsKeysBackupProvider.class, HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, entries));
        providers.put(AppModulesBackupProvider.APP_MODULES_ENTRY, mockProvider(AppModulesBackupProvider.class, AppModulesBackupProvider.APP_MODULES_ENTRY, entries));
        providers.put(UsersBackupProvider.USERS_ENTRY, mockProvider(UsersBackupProvider.class, UsersBackupProvider.USERS_ENTRY, entries));
        providers.put(BlockersBackupProvider.BLOCKERS_ENTRY, mockProvider(BlockersBackupProvider.class, BlockersBackupProvider.BLOCKERS_ENTRY, entries));
        providers.put(TorConfigBackupProvider.TOR_ENTRY, mockProvider(TorConfigBackupProvider.class, TorConfigBackupProvider.TOR_ENTRY, entries));
        providers.put(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, mockProvider(OpenVpnServerBackupProvider.class, OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, entries));
        providers.put(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, mockProvider(OpenVpnClientBackupProvider.class, OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, entries));
        providers.put(RegistrationBackupProvider.REGISTRATION_ENTRY, mockProvider(RegistrationBackupProvider.class, RegistrationBackupProvider.REGISTRATION_ENTRY, entries));
        providers.put(DnsBackupProvider.DNS_ENTRY, mockProvider(DnsBackupProvider.class, DnsBackupProvider.DNS_ENTRY, entries));
        providers.put(GeneralSettingsBackupProvider.GENERAL_ENTRY, mockProvider(GeneralSettingsBackupProvider.class, GeneralSettingsBackupProvider.GENERAL_ENTRY, entries));
        providers.put(NetworkBackupProvider.NETWORK_ENTRY, mockProvider(NetworkBackupProvider.class, NetworkBackupProvider.NETWORK_ENTRY, entries));
        providers.put(WireGuardBackupProvider.WIREGUARD_ENTRY, mockProvider(WireGuardBackupProvider.class, WireGuardBackupProvider.WIREGUARD_ENTRY, entries));
        providers.put(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY, mockProvider(SslExceptionsBackupProvider.class, SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY, entries));
        return factoryFrom(providers);
    }

    private BackupProviderFactory createProviderFactoryWithGeneral(Map<String, byte[]> entryMap,
                                                                   GeneralSettingsBackupProvider generalProvider) throws Exception {
        Map<String, BackupProvider> providers = new LinkedHashMap<>();
        providers.put(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, mockProvider(HttpsKeysBackupProvider.class, HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, entryMap));
        providers.put(AppModulesBackupProvider.APP_MODULES_ENTRY, mockProvider(AppModulesBackupProvider.class, AppModulesBackupProvider.APP_MODULES_ENTRY, entryMap));
        providers.put(UsersBackupProvider.USERS_ENTRY, mockProvider(UsersBackupProvider.class, UsersBackupProvider.USERS_ENTRY, entryMap));
        providers.put(BlockersBackupProvider.BLOCKERS_ENTRY, mockProvider(BlockersBackupProvider.class, BlockersBackupProvider.BLOCKERS_ENTRY, entryMap));
        providers.put(TorConfigBackupProvider.TOR_ENTRY, mockProvider(TorConfigBackupProvider.class, TorConfigBackupProvider.TOR_ENTRY, entryMap));
        providers.put(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, mockProvider(OpenVpnServerBackupProvider.class, OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, entryMap));
        providers.put(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, mockProvider(OpenVpnClientBackupProvider.class, OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, entryMap));
        providers.put(RegistrationBackupProvider.REGISTRATION_ENTRY, mockProvider(RegistrationBackupProvider.class, RegistrationBackupProvider.REGISTRATION_ENTRY, entryMap));
        providers.put(DnsBackupProvider.DNS_ENTRY, mockProvider(DnsBackupProvider.class, DnsBackupProvider.DNS_ENTRY, entryMap));
        providers.put(GeneralSettingsBackupProvider.GENERAL_ENTRY, generalProvider);
        providers.put(NetworkBackupProvider.NETWORK_ENTRY, mockProvider(NetworkBackupProvider.class, NetworkBackupProvider.NETWORK_ENTRY, entryMap));
        providers.put(WireGuardBackupProvider.WIREGUARD_ENTRY, mockProvider(WireGuardBackupProvider.class, WireGuardBackupProvider.WIREGUARD_ENTRY, entryMap));
        providers.put(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY, mockProvider(SslExceptionsBackupProvider.class, SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY, entryMap));
        return factoryFrom(providers);
    }

    private BackupProviderFactory factoryFrom(Map<String, BackupProvider> providers) {
        return new BackupProviderFactory() {
            @Override
            public GeneralSettingsBackupProvider createGeneralSettingsBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (GeneralSettingsBackupProvider) providers.get(GeneralSettingsBackupProvider.GENERAL_ENTRY);
            }

            @Override
            public AppModulesBackupProvider createAppModulesBackupProvider() {
                return (AppModulesBackupProvider) providers.get(AppModulesBackupProvider.APP_MODULES_ENTRY);
            }

            @Override
            public org.eblocker.server.http.backup.DevicesLegacyBackupProvider createDevicesLegacyBackupProvider() {
                return Mockito.mock(org.eblocker.server.http.backup.DevicesLegacyBackupProvider.class);
            }

            @Override
            public TorConfigBackupProvider createTorConfigBackupProvider() {
                return (TorConfigBackupProvider) providers.get(TorConfigBackupProvider.TOR_ENTRY);
            }

            @Override
            public HttpsKeysBackupProvider createHttpsKeysBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (HttpsKeysBackupProvider) providers.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY);
            }

            @Override
            public OpenVpnServerBackupProvider createOpenVpnServerBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (OpenVpnServerBackupProvider) providers.get(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY);
            }

            @Override
            public OpenVpnClientBackupProvider createOpenVpnClientBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (OpenVpnClientBackupProvider) providers.get(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY);
            }

            @Override
            public RegistrationBackupProvider createRegistrationBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (RegistrationBackupProvider) providers.get(RegistrationBackupProvider.REGISTRATION_ENTRY);
            }

            @Override
            public UsersBackupProvider createUsersBackupProvider() {
                return (UsersBackupProvider) providers.get(UsersBackupProvider.USERS_ENTRY);
            }

            @Override
            public BlockersBackupProvider createBlockersBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (BlockersBackupProvider) providers.get(BlockersBackupProvider.BLOCKERS_ENTRY);
            }

            @Override
            public DnsBackupProvider createDnsBackupProvider() {
                return (DnsBackupProvider) providers.get(DnsBackupProvider.DNS_ENTRY);
            }

            @Override
            public NetworkBackupProvider createNetworkBackupProvider() {
                return (NetworkBackupProvider) providers.get(NetworkBackupProvider.NETWORK_ENTRY);
            }

            @Override
            public WireGuardBackupProvider createWireGuardBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (WireGuardBackupProvider) providers.get(WireGuardBackupProvider.WIREGUARD_ENTRY);
            }

            @Override
            public SslExceptionsBackupProvider createSslExceptionsBackupProvider(CryptoService cryptoService) {
                createdWithCrypto.add(cryptoService);
                return (SslExceptionsBackupProvider) providers.get(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private <T extends BackupProvider> T mockProvider(Class<T> type, String entryName, Map<String, byte[]> source) throws Exception {
        T provider = Mockito.mock(type);
        Mockito.doAnswer(invocation -> {
            JarOutputStream out = invocation.getArgument(0);
            byte[] content = source.get(entryName);
            JarEntry entry = new JarEntry(entryName);
            out.putNextEntry(entry);
            out.write(content);
            out.closeEntry();
            return null;
        }).when(provider).exportConfiguration(any(JarOutputStream.class));
        Mockito.doAnswer(invocation -> {
            consumeExpectedEntry(invocation.getArgument(0), entryName);
            return null;
        }).when(provider).verifyConfiguration(any(JarInputStream.class), anyInt());
        Mockito.doAnswer(invocation -> {
            consumeExpectedEntry(invocation.getArgument(0), entryName);
            return null;
        }).when(provider).importConfiguration(any(JarInputStream.class), anyInt());
        return provider;
    }

    private void consumeExpectedEntry(JarInputStream input, String entryName) throws IOException {
        JarEntry entry = input.getNextJarEntry();
        if (entry == null || !entryName.equals(entry.getName())) {
            throw new CorruptedBackupException("Expected " + entryName + " but got "
                    + (entry == null ? "null" : entry.getName()));
        }
        input.readAllBytes();
    }

    private byte[] removeEntry(byte[] archive, String entryToRemove) throws IOException {
        Manifest manifest;
        Map<String, byte[]> parsed = new LinkedHashMap<>();
        try (JarInputStream input = new JarInputStream(new ByteArrayInputStream(archive))) {
            manifest = input.getManifest();
            JarEntry entry;
            while ((entry = input.getNextJarEntry()) != null) {
                parsed.put(entry.getName(), input.readAllBytes());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jarOut = new JarOutputStream(out, manifest)) {
            for (Map.Entry<String, byte[]> entry : parsed.entrySet()) {
                if (entryToRemove.equals(entry.getKey())) {
                    continue;
                }
                jarOut.putNextEntry(new JarEntry(entry.getKey()));
                jarOut.write(entry.getValue());
                jarOut.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
