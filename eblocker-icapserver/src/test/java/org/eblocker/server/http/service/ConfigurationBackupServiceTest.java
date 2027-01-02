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
package org.eblocker.server.http.service;

import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.EncryptedData;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
import org.eblocker.server.http.backup.BackupAttributes;
import org.eblocker.server.http.backup.BackupCryptoService;
import org.eblocker.server.http.backup.BackupProviderFactory;
import org.eblocker.server.http.backup.BlockersBackupProvider;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DecryptionFailedException;
import org.eblocker.server.http.backup.DevicesLegacyBackupProvider;
import org.eblocker.server.http.backup.DnsBackupProvider;
import org.eblocker.server.http.backup.GeneralSettingsBackupProvider;
import org.eblocker.server.http.backup.HttpsKeysBackupProvider;
import org.eblocker.server.http.backup.IntegrityCheckFailedException;
import org.eblocker.server.http.backup.NetworkBackupProvider;
import org.eblocker.server.http.backup.OpenVpnClientBackupProvider;
import org.eblocker.server.http.backup.OpenVpnServerBackupProvider;
import org.eblocker.server.http.backup.PasswordRequiredException;
import org.eblocker.server.http.backup.RegistrationBackupProvider;
import org.eblocker.server.http.backup.SslExceptionsBackupProvider;
import org.eblocker.server.http.backup.TorConfigBackupProvider;
import org.eblocker.server.http.backup.UnsignedBackupRejectedException;
import org.eblocker.server.http.backup.UnsupportedBackupVersionException;
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

public class ConfigurationBackupServiceTest {
    private DataSource dataSource;
    private ConfigurationBackupService service;
    private GeneralSettingsBackupProvider generalSettingsBP;
    private AppModulesBackupProvider appModulesBP;
    private DevicesLegacyBackupProvider devicesLegacyBP;
    private TorConfigBackupProvider torConfigBP;
    private HttpsKeysBackupProvider httpsKeysBP;
    private OpenVpnServerBackupProvider openVpnServerBP;
    private OpenVpnClientBackupProvider openVpnClientBP;
    private RegistrationBackupProvider registrationBP;
    private UsersBackupProvider usersBP;
    private BlockersBackupProvider blockersBP;
    private DnsBackupProvider dnsBP;
    private NetworkBackupProvider networkBP;
    private WireGuardBackupProvider wireGuardBP;
    private SslExceptionsBackupProvider sslExceptionsBP;

    private final List<CryptoService> providerCryptoCalls = new ArrayList<>();

    private static final String password = "top secret!";
    private static final String PLAINTEXT_ENTRY = "eblocker-config/users.json";
    private static final byte[] PLAINTEXT_CONTENT = "{\"device\":\"original\"}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] LEGACY_SALT = {-58, -73, 41, -28, 37, 23, -61, 93, 47, -57, -45, 23, -77, 97, 102, 49};

    @BeforeEach
    public void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        generalSettingsBP = Mockito.mock(GeneralSettingsBackupProvider.class);
        appModulesBP = Mockito.mock(AppModulesBackupProvider.class);
        devicesLegacyBP = Mockito.mock(DevicesLegacyBackupProvider.class);
        torConfigBP = Mockito.mock(TorConfigBackupProvider.class);
        httpsKeysBP = Mockito.mock(HttpsKeysBackupProvider.class);
        openVpnServerBP = Mockito.mock(OpenVpnServerBackupProvider.class);
        openVpnClientBP = Mockito.mock(OpenVpnClientBackupProvider.class);
        registrationBP = Mockito.mock(RegistrationBackupProvider.class);
        usersBP = Mockito.mock(UsersBackupProvider.class);
        blockersBP = Mockito.mock(BlockersBackupProvider.class);
        dnsBP = Mockito.mock(DnsBackupProvider.class);
        networkBP = Mockito.mock(NetworkBackupProvider.class);
        wireGuardBP = Mockito.mock(WireGuardBackupProvider.class);
        sslExceptionsBP = Mockito.mock(SslExceptionsBackupProvider.class);
        providerCryptoCalls.clear();

        BackupProviderFactory providerFactory = new BackupProviderFactory() {
            @Override
            public GeneralSettingsBackupProvider createGeneralSettingsBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return generalSettingsBP;
            }

            @Override
            public AppModulesBackupProvider createAppModulesBackupProvider() {
                return appModulesBP;
            }

            @Override
            public DevicesLegacyBackupProvider createDevicesLegacyBackupProvider() {
                return devicesLegacyBP;
            }

            @Override
            public TorConfigBackupProvider createTorConfigBackupProvider() {
                return torConfigBP;
            }

            @Override
            public HttpsKeysBackupProvider createHttpsKeysBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return httpsKeysBP;
            }

            @Override
            public OpenVpnServerBackupProvider createOpenVpnServerBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return openVpnServerBP;
            }

            @Override
            public OpenVpnClientBackupProvider createOpenVpnClientBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return openVpnClientBP;
            }

            @Override
            public RegistrationBackupProvider createRegistrationBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return registrationBP;
            }

            @Override
            public UsersBackupProvider createUsersBackupProvider() {
                return usersBP;
            }

            @Override
            public BlockersBackupProvider createBlockersBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return blockersBP;
            }

            @Override
            public DnsBackupProvider createDnsBackupProvider() {
                return dnsBP;
            }

            @Override
            public NetworkBackupProvider createNetworkBackupProvider() {
                return networkBP;
            }

            @Override
            public WireGuardBackupProvider createWireGuardBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return wireGuardBP;
            }

            @Override
            public SslExceptionsBackupProvider createSslExceptionsBackupProvider(CryptoService cryptoService) {
                providerCryptoCalls.add(cryptoService);
                return sslExceptionsBP;
            }
        };
        service = new ConfigurationBackupService(dataSource, providerFactory);
        Mockito.when(dataSource.getVersion()).thenReturn("42");
    }

    @Test
    public void testExportImport() throws IOException {
        exportImport(service);
    }

    @Test
    public void testImportInvokesWireGuardRestoreTeardownHookButVerifyDoesNot() throws IOException {
        WireGuardServerService wireGuardServerService = Mockito.mock(WireGuardServerService.class);
        java.util.concurrent.atomic.AtomicInteger teardownCalls = new java.util.concurrent.atomic.AtomicInteger();
        Mockito.doAnswer(invocation -> {
            teardownCalls.incrementAndGet();
            return null;
        }).when(wireGuardServerService).wipeForRestore();
        service.setWireGuardRestoreTeardown(wireGuardServerService);

        byte[] backup = exportBackup(password);
        service.verifyConfiguration(new ByteArrayInputStream(backup), password);
        assertEquals(0, teardownCalls.get());

        service.importConfiguration(new ByteArrayInputStream(backup), password);
        assertEquals(1, teardownCalls.get());
        Mockito.verify(wireGuardServerService).wipeForRestore();
    }

    @Test
    public void testImportPropagatesSessionInvalidationFromProvider() throws IOException {
        Mockito.when(generalSettingsBP.isSessionInvalidated()).thenReturn(true);
        byte[] backup = exportBackup(password);
        ConfigBackupImportResult result = service.importConfiguration(new ByteArrayInputStream(backup), password);
        assertTrue(result.isSessionInvalidated());

        Mockito.when(generalSettingsBP.isSessionInvalidated()).thenReturn(false);
        ConfigBackupImportResult noInvalidation = service.importConfiguration(new ByteArrayInputStream(backup), password);
        assertFalse(noInvalidation.isSessionInvalidated());

        ConfigBackupImportResult verifyResult = service.verifyConfiguration(new ByteArrayInputStream(backup), password);
        assertFalse(verifyResult.isSessionInvalidated());
    }

    @Test
    public void testUnsupportedVersion() throws IOException {
        Manifest manifest = new Manifest();
        BackupAttributes attribs = new BackupAttributes(-666, 42, false);
        attribs.addToAttributes(manifest.getMainAttributes());
        byte[] backup = createJar(manifest);
        ByteArrayInputStream inputStream = new ByteArrayInputStream(backup);
        assertThrows(UnsupportedBackupVersionException.class, () -> service.importConfiguration(inputStream, null));
    }

    @Test
    public void testMissingManifest() throws IOException {
        byte[] backup = createJar(null);
        ByteArrayInputStream inputStream = new ByteArrayInputStream(backup);
        assertThrows(CorruptedBackupException.class, () -> service.importConfiguration(inputStream, null));
    }

    @Test
    public void testRequiresPassword() throws IOException {
        byte[] signedBackup = exportBackup(password);
        ConfigBackupReference signedReference = service.inspectBackup(new ByteArrayInputStream(signedBackup));
        assertTrue(signedReference.isPasswordRequired());
        assertTrue(signedReference.isSigned());
        assertTrue(service.requiresPassword(new ByteArrayInputStream(signedBackup)));

        // Legacy backups report the manifest flag and are not signed:
        Manifest legacyManifestFalse = new Manifest();
        new BackupAttributes(5, 42, false).addToAttributes(legacyManifestFalse.getMainAttributes());
        byte[] legacyFalse = createJar(legacyManifestFalse);
        ConfigBackupReference legacyFalseReference = service.inspectBackup(new ByteArrayInputStream(legacyFalse));
        assertFalse(legacyFalseReference.isPasswordRequired());
        assertFalse(legacyFalseReference.isSigned());
        assertFalse(service.requiresPassword(new ByteArrayInputStream(legacyFalse)));

        Manifest legacyManifestTrue = new Manifest();
        new BackupAttributes(5, 42, true).addToAttributes(legacyManifestTrue.getMainAttributes());
        byte[] legacyTrue = createJar(legacyManifestTrue);
        assertTrue(service.requiresPassword(new ByteArrayInputStream(legacyTrue)));
        assertFalse(service.inspectBackup(new ByteArrayInputStream(legacyTrue)).isSigned());
    }

    @Test
    public void testExportRequiresNonBlankPassword() {
        assertThrows(PasswordRequiredException.class,
                () -> service.exportConfiguration(new ByteArrayOutputStream(), null));
        assertThrows(PasswordRequiredException.class,
                () -> service.exportConfiguration(new ByteArrayOutputStream(), ""));
        assertThrows(PasswordRequiredException.class,
                () -> service.exportConfiguration(new ByteArrayOutputStream(), "   "));
    }

    @Test
    public void testSignedArchiveMetadata() throws IOException {
        byte[] backup = exportBackup(password);
        Manifest manifest;
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(backup))) {
            manifest = jarStream.getManifest();
        }
        assertNotNull(manifest);
        assertEquals("7", manifest.getMainAttributes().getValue("eBlocker-Backup-Version"));
        assertEquals("42", manifest.getMainAttributes().getValue("Schema-Version"));
        assertEquals("true", manifest.getMainAttributes().getValue("Password-Required"));
        assertEquals("HmacSHA256", manifest.getMainAttributes().getValue("Backup-Auth-Algorithm"));
        assertEquals("PBKDF2WithHmacSHA256", manifest.getMainAttributes().getValue("Backup-Auth-KDF"));
        int iterations = Integer.parseInt(manifest.getMainAttributes().getValue("Backup-Auth-Iterations"));
        assertTrue(iterations >= 120_000);
        byte[] authSalt = Base64.getDecoder().decode(manifest.getMainAttributes().getValue("Backup-Auth-Salt"));
        assertTrue(authSalt.length >= 16);
        byte[] mac = Base64.getDecoder().decode(manifest.getMainAttributes().getValue("Backup-Auth-MAC"));
        assertEquals(32, mac.length);
        assertEquals("AES-256-GCM", manifest.getMainAttributes().getValue("Backup-Encryption-Algorithm"));
        assertEquals("PBKDF2WithHmacSHA256", manifest.getMainAttributes().getValue("Backup-Encryption-KDF"));
        assertEquals(String.valueOf(iterations), manifest.getMainAttributes().getValue("Backup-Encryption-Iterations"));
        assertEquals(manifest.getMainAttributes().getValue("Backup-Auth-Salt"),
                manifest.getMainAttributes().getValue("Backup-Encryption-Salt"));
        String manifestText = manifest.getMainAttributes().toString();
        assertFalse(manifestText.contains(password));
    }

    @Test
    public void testSignedArchiveTwoExportsUseRandomSalt() throws IOException {
        byte[] first = exportBackup(password);
        byte[] second = exportBackup(password);
        assertNotEquals(extractManifest(first).getMainAttributes().getValue("Backup-Auth-Salt"),
                extractManifest(second).getMainAttributes().getValue("Backup-Auth-Salt"));
        assertNotEquals(extractManifest(first).getMainAttributes().getValue("Backup-Encryption-Salt"),
                extractManifest(second).getMainAttributes().getValue("Backup-Encryption-Salt"));
    }

    @Test
    public void testSignedArchiveRequiresPasswordOnVerifyAndImport() throws IOException {
        byte[] signedBackup = exportBackup(password);
        assertThrows(PasswordRequiredException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(signedBackup), null));
        assertThrows(PasswordRequiredException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(signedBackup), ""));
        assertThrows(PasswordRequiredException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(signedBackup), "  "));
        assertThrows(PasswordRequiredException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(signedBackup), null));
        assertThrows(PasswordRequiredException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(signedBackup), ""));
    }

    @Test
    public void testWrongPasswordRejectedAsInvalidPassword() throws IOException {
        byte[] signedBackup = exportBackup(password);
        assertThrows(DecryptionFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(signedBackup), "wrong password"));
        assertThrows(DecryptionFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(signedBackup), "wrong password"));
        assertThrows(DecryptionFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(signedBackup), "wrong password", false, false));
        assertThrows(DecryptionFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(signedBackup), "wrong password", false, false));
    }

    @Test
    public void testTamperedPlaintextEntryRejectedBeforeProviderCalls() throws IOException {
        Mockito.doAnswer(invocation -> {
            JarOutputStream outputStream = invocation.getArgument(0);
            JarEntry entry = new JarEntry(PLAINTEXT_ENTRY);
            outputStream.putNextEntry(entry);
            outputStream.write(PLAINTEXT_CONTENT);
            outputStream.closeEntry();
            return null;
        }).when(usersBP).exportConfiguration(Mockito.any());
        byte[] signedBackup = exportBackup(password);
        byte[] tampered = rebuildArchive(signedBackup, null,
                Map.of(PLAINTEXT_ENTRY, "{\"device\":\"tampered\"}".getBytes(StandardCharsets.UTF_8)));
        assertNotEquals(0, signedBackup.length);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(tampered), password));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(tampered), password));
        Mockito.verify(usersBP, Mockito.never()).verifyConfiguration(Mockito.any(), Mockito.anyInt());
        Mockito.verify(usersBP, Mockito.never()).importConfiguration(Mockito.any(), Mockito.anyInt());
        Mockito.verify(httpsKeysBP, Mockito.never()).importConfiguration(Mockito.any(), Mockito.anyInt());
    }

    @Test
    public void testManifestTamperingRejected() throws IOException {
        byte[] signedBackup = exportBackup(password);

        byte[] changedSchema = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Schema-Version", "43"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedSchema), password));

        byte[] changedPasswordRequired = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Password-Required", "false"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedPasswordRequired), password));

        byte[] changedMac = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Auth-MAC",
                        Base64.getEncoder().encodeToString(new byte[32])), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedMac), password));

        byte[] changedSalt = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Auth-Salt",
                        Base64.getEncoder().encodeToString(new byte[32])), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedSalt), password));

        byte[] changedEncryptionAlgorithm = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Encryption-Algorithm", "AES-128-CBC"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedEncryptionAlgorithm), password));

        byte[] changedEncryptionSalt = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Encryption-Salt",
                        Base64.getEncoder().encodeToString(new byte[32])), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedEncryptionSalt), password));

        byte[] changedEncryptionIterations = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Encryption-Iterations", "120001"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedEncryptionIterations), password));

        byte[] downgradedTo5 = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("eBlocker-Backup-Version", "5"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(downgradedTo5), password));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(downgradedTo5), password, true, true));

        byte[] downgradedTo6 = rebuildArchive(signedBackup,
                manifest -> manifest.getMainAttributes().putValue("eBlocker-Backup-Version", "6"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(downgradedTo6), password));
    }

    @Test
    public void testVersion7WithoutEncryptionMetadataRejected() throws IOException {
        byte[] signedBackup = exportBackup(password);
        byte[] missingEncryptionMetadata = rebuildArchive(signedBackup, manifest -> {
            Attributes attributes = manifest.getMainAttributes();
            attributes.remove(new Attributes.Name("Backup-Encryption-Algorithm"));
            attributes.remove(new Attributes.Name("Backup-Encryption-KDF"));
            attributes.remove(new Attributes.Name("Backup-Encryption-Iterations"));
            attributes.remove(new Attributes.Name("Backup-Encryption-Salt"));
        }, null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(missingEncryptionMetadata), password));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(missingEncryptionMetadata), password));

        byte[] missingAlgorithm = rebuildArchive(signedBackup, manifest ->
                manifest.getMainAttributes().remove(new Attributes.Name("Backup-Encryption-Algorithm")), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(missingAlgorithm), password));
    }

    @Test
    public void testVersion6BackupAcceptedAndUsesLegacyCryptoService() throws Exception {
        byte[] caBytes = "legacy CA bytes".getBytes(StandardCharsets.UTF_8);
        CryptoService legacyCryptoService = CryptoServiceFactory.getInstance()
                .setSaltedPassword(password.toCharArray(), LEGACY_SALT).build();
        EncryptedData encryptedCa = legacyCryptoService.encrypt(caBytes);
        String entryJson = "{\"encryptedCA\":{\"u\":\""
                + Base64.getEncoder().encodeToString(encryptedCa.getInitializationVector())
                + "\",\"v\":\""
                + Base64.getEncoder().encodeToString(encryptedCa.getCipherText())
                + "\"},\"httpsEnabledState\":true}";
        byte[] entryContent = entryJson.getBytes(StandardCharsets.UTF_8);
        byte[] v6Backup = createVersion6Backup(password, entryContent);

        Mockito.doAnswer(invocation -> {
            JarInputStream jarStream = invocation.getArgument(0);
            JarEntry entry = jarStream.getNextJarEntry();
            assertNotNull(entry);
            assertEquals(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, entry.getName());
            assertArrayEquals(entryContent, jarStream.readAllBytes());
            return null;
        }).when(httpsKeysBP).verifyConfiguration(Mockito.any(), Mockito.anyInt());
        Mockito.doAnswer(invocation -> {
            JarInputStream jarStream = invocation.getArgument(0);
            JarEntry entry = jarStream.getNextJarEntry();
            assertNotNull(entry);
            assertEquals(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, entry.getName());
            assertArrayEquals(entryContent, jarStream.readAllBytes());
            return null;
        }).when(httpsKeysBP).importConfiguration(Mockito.any(), Mockito.anyInt());

        ConfigBackupReference reference = service.inspectBackup(new ByteArrayInputStream(v6Backup));
        assertTrue(reference.isSigned());
        assertTrue(reference.isPasswordRequired());

        providerCryptoCalls.clear();
        ConfigBackupImportResult verifyResult = service.verifyConfiguration(
                new ByteArrayInputStream(v6Backup), password);
        assertFalse(verifyResult.hasWarnings());
        CryptoService verifyCrypto = providerCryptoCalls.stream()
                .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
        assertFalse(verifyCrypto instanceof BackupCryptoService);
        assertArrayEquals(caBytes, verifyCrypto.decrypt(encryptedCa));

        providerCryptoCalls.clear();
        service.importConfiguration(new ByteArrayInputStream(v6Backup), password);
        CryptoService importCrypto = providerCryptoCalls.stream()
                .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
        assertFalse(importCrypto instanceof BackupCryptoService);
        assertArrayEquals(caBytes, importCrypto.decrypt(encryptedCa));
        Mockito.verify(httpsKeysBP).importConfiguration(Mockito.any(), Mockito.anyInt());
    }

    @Test
    public void testVersion6BackupWithEncryptionMetadataRejected() throws Exception {
        byte[] v6Backup = createVersion6Backup(password, PLAINTEXT_CONTENT);
        byte[] withEncryptionMetadata = rebuildArchive(v6Backup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Encryption-Algorithm", "AES-256-GCM"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(withEncryptionMetadata), password));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(withEncryptionMetadata), password));
    }

    @Test
    public void testVersion6BackupStillRequiresValidPassword() throws Exception {
        byte[] v6Backup = createVersion6Backup(password, PLAINTEXT_CONTENT);
        assertThrows(DecryptionFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(v6Backup), "wrong password"));
        assertThrows(DecryptionFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(v6Backup), "wrong password"));
        assertThrows(PasswordRequiredException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(v6Backup), null));
    }

    @Test
    public void testLegacyUnsignedRejectedByDefault() throws IOException {
        byte[] legacy = createLegacyJar(5, true, null, null);
        assertThrows(UnsignedBackupRejectedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(legacy), password));
        assertThrows(UnsignedBackupRejectedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(legacy), password));
        assertThrows(UnsignedBackupRejectedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(legacy), password, true, false));
    }

    @Test
    public void testLegacyVersions1To5AcceptedWithAllowUnsigned() throws IOException {
        for (int version = 1; version <= 5; version++) {
            final int v = version;
            byte[] legacy = createLegacyJar(v, v >= 4, null, null);
            ConfigBackupReference reference = service.inspectBackup(new ByteArrayInputStream(legacy));
            assertFalse(reference.isSigned());
            assertEquals(v >= 4, reference.isPasswordRequired());
            assertThrows(UnsignedBackupRejectedException.class,
                    () -> service.verifyConfiguration(new ByteArrayInputStream(legacy), password));
            assertDoesNotThrow(() -> service.verifyConfiguration(
                    new ByteArrayInputStream(legacy), password, true, true));
            assertDoesNotThrow(() -> service.importConfiguration(
                    new ByteArrayInputStream(legacy), password, true, true));
        }
    }

    @Test
    public void testLegacyUnsignedAllowedWithFlagPreservesWarningsAndSemantics() throws Exception {
        List<BackupWarning> warnings = List.of(new BackupWarning(BackupWarning.Id.NO_PASSWORD_HTTPS_CA_NOT_IMPORTED));
        Mockito.when(httpsKeysBP.getWarnings()).thenReturn(warnings);
        byte[] legacy = createLegacyJar(5, true, PLAINTEXT_ENTRY, PLAINTEXT_CONTENT);

        providerCryptoCalls.clear();
        ConfigBackupImportResult verifyResult = service.verifyConfiguration(
                new ByteArrayInputStream(legacy), null, true, true);
        assertEquals(warnings, verifyResult.getWarnings());
        assertTrue(providerCryptoCalls.stream().allMatch(java.util.Objects::isNull));

        providerCryptoCalls.clear();
        ConfigBackupImportResult importResult = service.importConfiguration(
                new ByteArrayInputStream(legacy), password, true, true);
        assertEquals(warnings, importResult.getWarnings());
        assertTrue(providerCryptoCalls.stream().anyMatch(java.util.Objects::nonNull));
        CryptoService passedLegacyCrypto = providerCryptoCalls.stream()
                .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
        CryptoService expectedLegacyCrypto = CryptoServiceFactory.getInstance()
                .setSaltedPassword(password.toCharArray(), LEGACY_SALT).build();
        EncryptedData legacyEncrypted = expectedLegacyCrypto.encrypt("legacy data".getBytes(StandardCharsets.UTF_8));
        assertArrayEquals("legacy data".getBytes(StandardCharsets.UTF_8), passedLegacyCrypto.decrypt(legacyEncrypted));

        providerCryptoCalls.clear();
        service.importConfiguration(new ByteArrayInputStream(legacy), password, false, true);
        assertTrue(providerCryptoCalls.stream().allMatch(java.util.Objects::isNull));
        Mockito.verify(httpsKeysBP, Mockito.times(2)).importConfiguration(Mockito.any(), Mockito.anyInt());
    }

    @Test
    public void testIncludeKeysFalseStillVerifiesMacButPassesNoCryptoService() throws IOException {
        Mockito.doAnswer(invocation -> {
            JarOutputStream outputStream = invocation.getArgument(0);
            JarEntry entry = new JarEntry(PLAINTEXT_ENTRY);
            outputStream.putNextEntry(entry);
            outputStream.write(PLAINTEXT_CONTENT);
            outputStream.closeEntry();
            return null;
        }).when(usersBP).exportConfiguration(Mockito.any());
        byte[] signedBackup = exportBackup(password);

        providerCryptoCalls.clear();
        service.importConfiguration(new ByteArrayInputStream(signedBackup), password, false, false);
        assertTrue(providerCryptoCalls.stream().allMatch(java.util.Objects::isNull));
        Mockito.verify(usersBP).importConfiguration(Mockito.any(), Mockito.anyInt());

        byte[] tampered = rebuildArchive(signedBackup, null,
                Map.of(PLAINTEXT_ENTRY, "{\"device\":\"tampered\"}".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(tampered), password, false, false));

        providerCryptoCalls.clear();
        service.verifyConfiguration(new ByteArrayInputStream(signedBackup), password, true, false);
        assertTrue(providerCryptoCalls.stream().anyMatch(java.util.Objects::nonNull));
    }

    @Test
    public void testCorruptedTruncatedAndGarbageArchives() throws IOException {
        byte[] signedBackup = exportBackup(password);
        byte[] truncated = java.util.Arrays.copyOf(signedBackup, signedBackup.length / 2);
        assertThrows(CorruptedBackupException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(truncated), password));
        assertThrows(CorruptedBackupException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(truncated), password));
        assertThrows(CorruptedBackupException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(new byte[0]), password));
        assertThrows(CorruptedBackupException.class,
                () -> service.verifyConfiguration(
                        new ByteArrayInputStream("not a backup archive".getBytes(StandardCharsets.UTF_8)), password));
        assertThrows(CorruptedBackupException.class,
                () -> service.requiresPassword(
                        new ByteArrayInputStream("not a backup archive".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    public void testWarnings() throws IOException {
        final List<BackupWarning> warnings = List.of(new BackupWarning(BackupWarning.Id.UPNP_PORT_FORWARDING_FAILURE));
        Mockito.when(openVpnServerBP.getWarnings()).thenReturn(warnings);
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        service.exportConfiguration(outputStream, password);
        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        ConfigBackupImportResult result = service.importConfiguration(inputStream, password);
        assertTrue(result.hasWarnings());
        assertEquals(warnings, result.getWarnings());
    }

    /**
     * Export data from the service to an in-memory Jar file
     * and import it again
     */
    private void exportImport(ConfigurationBackupService service) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        service.exportConfiguration(outputStream, password);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        service.importConfiguration(inputStream, password);
    }

    private byte[] exportBackup(String exportPassword) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        service.exportConfiguration(outputStream, exportPassword);
        return outputStream.toByteArray();
    }

    private Manifest extractManifest(byte[] backup) throws IOException {
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(backup))) {
            Manifest manifest = jarStream.getManifest();
            assertNotNull(manifest);
            return manifest;
        }
    }

    private byte[] createJar(Manifest manifest) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        JarOutputStream jarStream;
        if (manifest == null) {
            jarStream = new JarOutputStream(outputStream);
        } else {
            jarStream = new JarOutputStream(outputStream, manifest);
        }
        jarStream.close();
        return outputStream.toByteArray();
    }

    private byte[] createLegacyJar(int version, boolean passwordRequired, String entryName, byte[] content) throws IOException {
        Manifest manifest = new Manifest();
        new BackupAttributes(version, 42, passwordRequired).addToAttributes(manifest.getMainAttributes());
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(outputStream, manifest)) {
            if (entryName != null) {
                JarEntry entry = new JarEntry(entryName);
                jarStream.putNextEntry(entry);
                jarStream.write(content != null ? content : new byte[0]);
                jarStream.closeEntry();
            }
        }
        return outputStream.toByteArray();
    }

    private byte[] createVersion6Backup(String backupPassword, byte[] entryContent) throws Exception {
        byte[] authSalt = new byte[32];
        Arrays.fill(authSalt, (byte) 7);
        int iterations = 120_000;
        String saltValue = Base64.getEncoder().encodeToString(authSalt);
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        new BackupAttributes(6, 42, true).addToAttributes(attributes);
        attributes.putValue("Backup-Auth-Algorithm", "HmacSHA256");
        attributes.putValue("Backup-Auth-KDF", "PBKDF2WithHmacSHA256");
        attributes.putValue("Backup-Auth-Iterations", String.valueOf(iterations));
        attributes.putValue("Backup-Auth-Salt", saltValue);

        PBEKeySpec keySpec = new PBEKeySpec(backupPassword.toCharArray(), authSalt, iterations, 256);
        byte[] authKey;
        try {
            authKey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(keySpec).getEncoded();
        } finally {
            keySpec.clearPassword();
        }
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(authKey, "HmacSHA256"));
        String canonical = "eBlocker-Backup-Version=6\n"
                + "Schema-Version=42\n"
                + "Password-Required=true\n"
                + "Backup-Auth-Algorithm=HmacSHA256\n"
                + "Backup-Auth-KDF=PBKDF2WithHmacSHA256\n"
                + "Backup-Auth-Iterations=" + iterations + "\n"
                + "Backup-Auth-Salt=" + saltValue + "\n";
        mac.update(canonical.getBytes(StandardCharsets.UTF_8));
        updateLengthPrefixed(mac, HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY.getBytes(StandardCharsets.UTF_8));
        updateLengthPrefixed(mac, entryContent);
        attributes.putValue("Backup-Auth-MAC", Base64.getEncoder().encodeToString(mac.doFinal()));

        CryptoService legacyCryptoService = CryptoServiceFactory.getInstance()
                .setSaltedPassword(backupPassword.toCharArray(), LEGACY_SALT).build();
        EncryptedData keyCheck = legacyCryptoService.encrypt(
                "eBlocker-Backup-Auth-Key-Check-v1".getBytes(StandardCharsets.UTF_8));
        attributes.putValue("Backup-Auth-Key-Check",
                Base64.getEncoder().encodeToString(keyCheck.getInitializationVector())
                        + ":" + Base64.getEncoder().encodeToString(keyCheck.getCipherText()));

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(outputStream, manifest)) {
            JarEntry entry = new JarEntry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY);
            jarStream.putNextEntry(entry);
            jarStream.write(entryContent);
            jarStream.closeEntry();
        }
        return outputStream.toByteArray();
    }

    private static void updateLengthPrefixed(Mac mac, byte[] bytes) {
        mac.update((byte) (bytes.length >>> 24));
        mac.update((byte) (bytes.length >>> 16));
        mac.update((byte) (bytes.length >>> 8));
        mac.update((byte) bytes.length);
        mac.update(bytes);
    }

    private byte[] rebuildArchive(byte[] original, java.util.function.Consumer<Manifest> manifestMutator,
                                  Map<String, byte[]> replacements) throws IOException {
        Manifest manifest;
        List<String> names = new ArrayList<>();
        List<byte[]> contents = new ArrayList<>();
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(original))) {
            Manifest originalManifest = jarStream.getManifest();
            assertNotNull(originalManifest);
            manifest = new Manifest(originalManifest);
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                names.add(entry.getName());
                contents.add(jarStream.readAllBytes());
            }
        }
        if (manifestMutator != null) {
            manifestMutator.accept(manifest);
        }
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(outputStream, manifest)) {
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                byte[] content = replacements != null && replacements.containsKey(name)
                        ? replacements.get(name) : contents.get(i);
                JarEntry entry = new JarEntry(name);
                jarStream.putNextEntry(entry);
                jarStream.write(content);
                jarStream.closeEntry();
            }
        }
        return outputStream.toByteArray();
    }
}
