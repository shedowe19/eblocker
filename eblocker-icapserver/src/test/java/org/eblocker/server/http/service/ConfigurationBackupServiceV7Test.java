/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.EncryptedData;
import org.eblocker.registration.ProductInfo;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.DeviceFactory;
import org.eblocker.server.common.data.LocaleSettings;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.common.data.openvpn.OpenVpnProfile;
import org.eblocker.server.common.data.openvpn.OpenVpnServerCaKeys;
import org.eblocker.server.common.data.openvpn.OpenVpnServerDeviceKeys;
import org.eblocker.server.common.data.openvpn.VpnLoginCredentials;
import org.eblocker.server.common.openvpn.OpenVpnProfileFiles;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.configuration.OpenVpnConfiguration;
import org.eblocker.server.common.openvpn.server.OpenVpnCa;
import org.eblocker.server.common.openvpn.server.VpnServerStatus;
import org.eblocker.server.common.registration.DeviceRegistrationExport;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.util.FileUtils;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
import org.eblocker.server.http.backup.BackupAttributes;
import org.eblocker.server.http.backup.BackupProvider;
import org.eblocker.server.http.backup.BackupProviderFactory;
import org.eblocker.server.http.backup.BlockersBackupProvider;
import org.eblocker.server.http.backup.DecryptionFailedException;
import org.eblocker.server.http.backup.DevicesLegacyBackupProvider;
import org.eblocker.server.http.backup.DnsBackupProvider;
import org.eblocker.server.http.backup.GeneralSettingsBackupProvider;
import org.eblocker.server.http.backup.HttpsKeysBackupProvider;
import org.eblocker.server.http.backup.IntegrityCheckFailedException;
import org.eblocker.server.http.backup.NetworkBackupProvider;
import org.eblocker.server.http.backup.OpenVpnClientBackupProvider;
import org.eblocker.server.http.backup.OpenVpnServerBackupProvider;
import org.eblocker.server.http.backup.RegistrationBackupProvider;
import org.eblocker.server.http.backup.SslExceptionsBackupProvider;
import org.eblocker.server.http.backup.TorConfigBackupProvider;
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.eblocker.server.http.security.TokenRevocationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationBackupServiceV7Test {
    private static final String PASSWORD = "correct horse battery staple";
    private static final byte[] LEGACY_SALT = {-58, -73, 41, -28, 37, 23, -61, 93, 47, -57, -45, 23, -77, 97, 102, 49};
    private static final byte[] HTTPS_CA = "V7_HTTPS_CA_PRIVATE_MATERIAL".getBytes(StandardCharsets.UTF_8);
    private static final byte[] HTTPS_RENEWAL_CA = "V7_HTTPS_RENEWAL_CA_PRIVATE_MATERIAL".getBytes(StandardCharsets.UTF_8);
    private static final String OPENVPN_SERVER_SHARED_SECRET = "V7_OPENVPN_SERVER_SHARED_SECRET";
    private static final String OPENVPN_SERVER_CA_KEY = "V7_OPENVPN_SERVER_CA_KEY";
    private static final String OPENVPN_SERVER_KEY = "V7_OPENVPN_SERVER_KEY";
    private static final String OPENVPN_DEVICE_KEY = "V7_OPENVPN_DEVICE_KEY";
    private static final String OPENVPN_CLIENT_PASSWORD = "V7_OPENVPN_CLIENT_PASSWORD";
    private static final String OPENVPN_CLIENT_KEY = "V7_OPENVPN_CLIENT_KEY";
    private static final String OPENVPN_CLIENT_SOURCE_CONFIG_SECRET = "V7_OPENVPN_CLIENT_SOURCE_CONFIG_SECRET";
    private static final String OPENVPN_CLIENT_SOURCE_CONFIG =
            "client\nremote v7.example 1194\n<ca>" + OPENVPN_CLIENT_SOURCE_CONFIG_SECRET + "</ca>";
    private static final String OPENVPN_CLIENT_PASSWORD_TWO = "V7_OPENVPN_CLIENT_PASSWORD_TWO";
    private static final String OPENVPN_CLIENT_KEY_TWO = "V7_OPENVPN_CLIENT_KEY_TWO";
    private static final String OPENVPN_CLIENT_SOURCE_CONFIG_SECRET_TWO = "V7_OPENVPN_CLIENT_SOURCE_CONFIG_SECRET_TWO";
    private static final String OPENVPN_CLIENT_SOURCE_CONFIG_TWO =
            "client\nremote v7-two.example 1194\n<ca>" + OPENVPN_CLIENT_SOURCE_CONFIG_SECRET_TWO + "</ca>";
    private static final char[] REGISTRATION_KEYSTORE_PASSWORD = "V7_REGISTRATION_KEYSTORE_PASSWORD".toCharArray();
    private static final byte[] CONSOLE_PASSWORD_HASH = "V7_CONSOLE_PASSWORD_HASH".getBytes(StandardCharsets.UTF_8);
    private static final LocaleSettings LOCALE = new LocaleSettings("English (United States)", "US", "en", "America/New_York", false);
    private static final ProductInfo PRODUCT_INFO = new ProductInfo("MYPROD", "My product", new String[]{"BLA"});

    private final List<Path> tempDirectories = new ArrayList<>();
    private final AtomicReference<TestEnvironment> currentEnvironment = new AtomicReference<>();
    private ConfigurationBackupService service;
    private TestEnvironment source;
    private TestEnvironment target;

    @BeforeEach
    void setUp() throws Exception {
        source = new TestEnvironment(true);
        target = new TestEnvironment(false);
        DataSource serviceDataSource = Mockito.mock(DataSource.class);
        Mockito.when(serviceDataSource.getVersion()).thenReturn("42");
        BackupProviderFactory factory = new BackupProviderFactory() {
            @Override
            public GeneralSettingsBackupProvider createGeneralSettingsBackupProvider(CryptoService cryptoService) {
                TestEnvironment env = currentEnvironment.get();
                return new GeneralSettingsBackupProvider(env.deviceScanningService, env.deviceFactory,
                        env.squidWarningService, env.settingsService, env.dataSource, env.productInfoService,
                        env.tokenRevocationService, cryptoService);
            }

            @Override
            public AppModulesBackupProvider createAppModulesBackupProvider() {
                return Mockito.mock(AppModulesBackupProvider.class);
            }

            @Override
            public DevicesLegacyBackupProvider createDevicesLegacyBackupProvider() {
                return Mockito.mock(DevicesLegacyBackupProvider.class);
            }

            @Override
            public TorConfigBackupProvider createTorConfigBackupProvider() {
                return Mockito.mock(TorConfigBackupProvider.class);
            }

            @Override
            public HttpsKeysBackupProvider createHttpsKeysBackupProvider(CryptoService cryptoService) {
                return new HttpsKeysBackupProvider(currentEnvironment.get().sslService, cryptoService);
            }

            @Override
            public OpenVpnServerBackupProvider createOpenVpnServerBackupProvider(CryptoService cryptoService) {
                TestEnvironment env = currentEnvironment.get();
                return new OpenVpnServerBackupProvider(env.openVpnServerService, env.openVpnCa,
                        env.openVpnServerPath.toString(), env.openVpnCaPath.toString(), cryptoService);
            }

            @Override
            public OpenVpnClientBackupProvider createOpenVpnClientBackupProvider(CryptoService cryptoService) {
                TestEnvironment env = currentEnvironment.get();
                return new OpenVpnClientBackupProvider(env.openVpnService, env.openVpnProfileFiles,
                        env.deviceService, cryptoService);
            }

            @Override
            public RegistrationBackupProvider createRegistrationBackupProvider(CryptoService cryptoService) {
                return new RegistrationBackupProvider(currentEnvironment.get().registrationProperties, cryptoService);
            }

            @Override
            public UsersBackupProvider createUsersBackupProvider() {
                return Mockito.mock(UsersBackupProvider.class);
            }

            @Override
            public BlockersBackupProvider createBlockersBackupProvider(CryptoService cryptoService) {
                return Mockito.mock(BlockersBackupProvider.class);
            }

            @Override
            public DnsBackupProvider createDnsBackupProvider() {
                return Mockito.mock(DnsBackupProvider.class);
            }

            @Override
            public NetworkBackupProvider createNetworkBackupProvider() {
                return Mockito.mock(NetworkBackupProvider.class);
            }

            @Override
            public WireGuardBackupProvider createWireGuardBackupProvider(CryptoService cryptoService) {
                return Mockito.mock(WireGuardBackupProvider.class);
            }

            @Override
            public SslExceptionsBackupProvider createSslExceptionsBackupProvider(CryptoService cryptoService) {
                return Mockito.mock(SslExceptionsBackupProvider.class);
            }
        };
        service = new ConfigurationBackupService(serviceDataSource, factory);
    }

    @AfterEach
    void tearDown() throws IOException {
        for (Path directory : tempDirectories) {
            FileUtils.deleteDirectory(directory);
        }
        tempDirectories.clear();
    }

    @Test
    void testV7FullRoundTripEncryptsAndRestoresAllProviders() throws Exception {
        currentEnvironment.set(source);
        byte[] backup1 = exportBackup();
        byte[] backup2 = exportBackup();

        assertNotEquals(extractManifest(backup1).getMainAttributes().getValue("Backup-Auth-Salt"),
                extractManifest(backup2).getMainAttributes().getValue("Backup-Auth-Salt"));
        assertFalse(Arrays.equals(backup1, backup2));

        Map<String, byte[]> entries = readEntries(backup1);
        Map<String, byte[]> entries2 = readEntries(backup2);
        assertTrue(entries.containsKey(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY));
        assertTrue(entries.containsKey(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY));
        assertTrue(entries.containsKey(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY));
        assertTrue(entries.containsKey(RegistrationBackupProvider.REGISTRATION_ENTRY));
        assertTrue(entries.containsKey(GeneralSettingsBackupProvider.GENERAL_ENTRY));

        // Random IVs and ciphertexts for the same plaintext:
        ObjectMapper mapper = new ObjectMapper();
        JsonNode https1 = mapper.readTree(entries.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY));
        JsonNode https2 = mapper.readTree(entries2.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY));
        String iv1 = https1.get("encryptedCA").get("u").asText();
        String iv2 = https2.get("encryptedCA").get("u").asText();
        assertNotEquals(iv1, iv2);
        assertNotEquals(https1.get("encryptedCA").get("v").asText(), https2.get("encryptedCA").get("v").asText());

        // No plaintext secrets in the manifest or any archive entry:
        String manifestAndEntries = extractManifest(backup1).getMainAttributes().toString();
        for (byte[] content : entries.values()) {
            manifestAndEntries += new String(content, StandardCharsets.UTF_8);
        }
        for (String secret : List.of(
                "V7_HTTPS_CA_PRIVATE_MATERIAL",
                "V7_HTTPS_RENEWAL_CA_PRIVATE_MATERIAL",
                OPENVPN_SERVER_SHARED_SECRET,
                OPENVPN_SERVER_CA_KEY,
                OPENVPN_SERVER_KEY,
                OPENVPN_DEVICE_KEY,
                OPENVPN_CLIENT_PASSWORD,
                OPENVPN_CLIENT_KEY,
                OPENVPN_CLIENT_SOURCE_CONFIG_SECRET,
                "V7_REGISTRATION_KEYSTORE_PASSWORD",
                "V7_CONSOLE_PASSWORD_HASH")) {
            assertFalse(manifestAndEntries.contains(secret), "Archive must not contain plaintext secret " + secret);
        }
        assertFalse(manifestAndEntries.contains(PASSWORD));

        String httpsJson = new String(entries.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY), StandardCharsets.UTF_8);
        assertTrue(httpsJson.contains("\"encryptedCA\""));
        String serverJson = new String(entries.get(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY), StandardCharsets.UTF_8);
        assertTrue(serverJson.contains("\"sharedSecret\""));
        assertTrue(serverJson.contains("\"caKey\":\""));
        String clientsJson = new String(entries.get(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY), StandardCharsets.UTF_8);
        assertTrue(clientsJson.contains("\"password\":\""));
        assertTrue(clientsJson.contains("\"configuration\":\""));
        assertFalse(clientsJson.contains("\"sourceConfig\""));
        assertFalse(clientsJson.contains("\"inlinedContentByName\""));
        String registrationJson = new String(entries.get(RegistrationBackupProvider.REGISTRATION_ENTRY), StandardCharsets.UTF_8);
        assertTrue(registrationJson.contains("\"keyStorePassword\":\""));
        String generalJson = new String(entries.get(GeneralSettingsBackupProvider.GENERAL_ENTRY), StandardCharsets.UTF_8);
        assertTrue(generalJson.contains("\"consolePasswordHash\":\""));

        // Verification with the right password succeeds and does not mutate anything:
        currentEnvironment.set(target);
        ConfigBackupImportResult verifyResult = service.verifyConfiguration(new ByteArrayInputStream(backup1), PASSWORD);
        assertFalse(verifyResult.hasWarnings());
        assertNoTargetMutations();

        // Wrong password is rejected as invalid password, also with includeKeys=false:
        assertThrows(DecryptionFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(backup1), "wrong password"));
        assertThrows(DecryptionFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(backup1), "wrong password"));
        assertThrows(DecryptionFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(backup1), "wrong password", false, false));
        assertThrows(DecryptionFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(backup1), "wrong password", false, false));
        assertNoTargetMutations();

        // includeKeys=false verifies MAC and password but does not restore any keys:
        ConfigBackupImportResult verifyWithoutKeys = service.verifyConfiguration(
                new ByteArrayInputStream(backup1), PASSWORD, false, false);
        assertTrue(verifyWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_HTTPS_CA_NOT_IMPORTED)));
        assertTrue(verifyWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_SERVER_NOT_IMPORTED)));
        assertTrue(verifyWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED)));
        assertTrue(verifyWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_REGISTRATION_NOT_IMPORTED)));
        assertTrue(verifyWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_CONSOLE_PASSWORD_NOT_IMPORTED)));
        assertNoTargetMutations();

        ConfigBackupImportResult importWithoutKeys = service.importConfiguration(
                new ByteArrayInputStream(backup1), PASSWORD, false, false);
        assertTrue(importWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_HTTPS_CA_NOT_IMPORTED)));
        assertTrue(importWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_SERVER_NOT_IMPORTED)));
        assertTrue(importWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED)));
        assertTrue(importWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_REGISTRATION_NOT_IMPORTED)));
        assertTrue(importWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_CONSOLE_PASSWORD_NOT_IMPORTED)));
        assertKeysNotRestored();

        // Import with the right password restores every encrypted provider:
        service.importConfiguration(new ByteArrayInputStream(backup1), PASSWORD);

        Mockito.verify(target.sslService).importCas(HTTPS_CA, HTTPS_RENEWAL_CA);
        Mockito.verify(target.sslService).enableSsl();

        ArgumentCaptor<OpenVpnServerCaKeys> serverKeysCaptor = ArgumentCaptor.forClass(OpenVpnServerCaKeys.class);
        Mockito.verify(target.openVpnCa).importCertificatesAndKeys(serverKeysCaptor.capture());
        OpenVpnServerCaKeys restoredServerKeys = serverKeysCaptor.getValue();
        assertEquals(OPENVPN_SERVER_CA_KEY, restoredServerKeys.getCaKey());
        assertEquals(OPENVPN_SERVER_KEY, restoredServerKeys.getServerKey());
        assertEquals(1, restoredServerKeys.getDeviceKeys().size());
        assertEquals(OPENVPN_DEVICE_KEY, restoredServerKeys.getDeviceKeys().get(0).getClientKey());
        assertEquals(OPENVPN_SERVER_SHARED_SECRET,
                Files.readString(target.openVpnCaPath.resolve("ta.key"), StandardCharsets.US_ASCII));

        ArgumentCaptor<OpenVpnProfile> profileCaptor = ArgumentCaptor.forClass(OpenVpnProfile.class);
        Mockito.verify(target.openVpnService, Mockito.atLeastOnce()).saveProfile(profileCaptor.capture());
        OpenVpnProfile restoredProfile = profileCaptor.getAllValues().stream()
                .filter(profile -> "V7 VPN".equals(profile.getName()))
                .findFirst().orElseThrow();
        assertEquals(42, restoredProfile.getId());
        assertEquals(OPENVPN_CLIENT_PASSWORD, restoredProfile.getLoginCredentials().getPassword());
        Mockito.verify(target.openVpnService).setProfileClientConfig(42, OPENVPN_CLIENT_SOURCE_CONFIG);
        ArgumentCaptor<byte[]> optionContentCaptor = ArgumentCaptor.forClass(byte[].class);
        Mockito.verify(target.openVpnService).setProfileClientConfigOptionFile(
                Mockito.eq(42), Mockito.eq("key"), optionContentCaptor.capture());
        assertArrayEquals(OPENVPN_CLIENT_KEY.getBytes(StandardCharsets.UTF_8), optionContentCaptor.getValue());

        ArgumentCaptor<DeviceRegistrationExport> registrationCaptor = ArgumentCaptor.forClass(DeviceRegistrationExport.class);
        Mockito.verify(target.registrationProperties).importRegistration(registrationCaptor.capture());
        assertArrayEquals(REGISTRATION_KEYSTORE_PASSWORD, registrationCaptor.getValue().getKeyStorePassword());

        Mockito.verify(target.dataSource).setPasswordHash(CONSOLE_PASSWORD_HASH);
        Mockito.verify(target.dataSource, Mockito.never()).deletePasswordHash();
        Mockito.verify(target.tokenRevocationService).revokeAll();
    }

    @Test
    void testV7MultiProfileOpenVpnClientBackupEncryptedAndRestored() throws Exception {
        source.addSecondVpnProfile();
        currentEnvironment.set(source);
        byte[] backup = exportBackup();

        Map<String, byte[]> entries = readEntries(backup);
        byte[] clientsEntry = entries.get(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY);
        assertNotNull(clientsEntry);
        String clientsJson = new String(clientsEntry, StandardCharsets.UTF_8);
        for (String secret : List.of(
                OPENVPN_CLIENT_PASSWORD,
                OPENVPN_CLIENT_PASSWORD_TWO,
                OPENVPN_CLIENT_KEY,
                OPENVPN_CLIENT_KEY_TWO,
                OPENVPN_CLIENT_SOURCE_CONFIG_SECRET,
                OPENVPN_CLIENT_SOURCE_CONFIG_SECRET_TWO)) {
            assertFalse(clientsJson.contains(secret),
                    "OpenVPN client entry must not contain plaintext secret " + secret);
        }
        assertFalse(clientsJson.contains("\"sourceConfig\""));
        assertFalse(clientsJson.contains("\"inlinedContentByName\""));
        assertFalse(clientsJson.contains("\"userOptions\""));
        JsonNode backups = new ObjectMapper().readTree(clientsEntry);
        assertEquals(2, backups.size());
        assertEquals(2, clientsJson.split("\"configuration\":\"", -1).length - 1);
        for (JsonNode backupNode : backups) {
            JsonNode configuration = backupNode.get("configuration");
            assertNotNull(configuration);
            assertTrue(configuration.isTextual(), "Every profile configuration must be encrypted");
        }
        assertNotEquals(backups.get(0).get("configuration").asText(),
                backups.get(1).get("configuration").asText());

        // includeKeys=false verifies the archive but restores neither profile.
        currentEnvironment.set(target);
        ConfigBackupImportResult verifyWithoutKeys = service.verifyConfiguration(
                new ByteArrayInputStream(backup), PASSWORD, false, false);
        assertTrue(verifyWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED)));
        assertNoTargetMutations();

        ConfigBackupImportResult importWithoutKeys = service.importConfiguration(
                new ByteArrayInputStream(backup), PASSWORD, false, false);
        assertTrue(importWithoutKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED)));
        assertKeysNotRestored();

        // Import with the password restores both profiles and their configurations.
        AtomicInteger nextId = new AtomicInteger(42);
        Mockito.when(target.openVpnService.saveProfile(Mockito.any())).thenAnswer(invocation -> {
            OpenVpnProfile profile = invocation.getArgument(0);
            if (profile.getId() == null) {
                profile.setId(nextId.getAndIncrement());
            }
            return profile;
        });
        service.importConfiguration(new ByteArrayInputStream(backup), PASSWORD);

        Mockito.verify(target.openVpnService).setProfileClientConfig(42, OPENVPN_CLIENT_SOURCE_CONFIG);
        Mockito.verify(target.openVpnService).setProfileClientConfig(43, OPENVPN_CLIENT_SOURCE_CONFIG_TWO);
        ArgumentCaptor<byte[]> firstKeyCaptor = ArgumentCaptor.forClass(byte[].class);
        Mockito.verify(target.openVpnService).setProfileClientConfigOptionFile(
                Mockito.eq(42), Mockito.eq("key"), firstKeyCaptor.capture());
        assertArrayEquals(OPENVPN_CLIENT_KEY.getBytes(StandardCharsets.UTF_8), firstKeyCaptor.getValue());
        ArgumentCaptor<byte[]> secondKeyCaptor = ArgumentCaptor.forClass(byte[].class);
        Mockito.verify(target.openVpnService).setProfileClientConfigOptionFile(
                Mockito.eq(43), Mockito.eq("ca"), secondKeyCaptor.capture());
        assertArrayEquals(OPENVPN_CLIENT_KEY_TWO.getBytes(StandardCharsets.UTF_8), secondKeyCaptor.getValue());

        ArgumentCaptor<OpenVpnProfile> profileCaptor = ArgumentCaptor.forClass(OpenVpnProfile.class);
        Mockito.verify(target.openVpnService, Mockito.atLeast(2)).saveProfile(profileCaptor.capture());
        Map<String, OpenVpnProfile> restoredByName = new HashMap<>();
        for (OpenVpnProfile profile : profileCaptor.getAllValues()) {
            if (profile.getName() != null) {
                restoredByName.put(profile.getName(), profile);
            }
        }
        assertEquals(OPENVPN_CLIENT_PASSWORD, restoredByName.get("V7 VPN").getLoginCredentials().getPassword());
        assertEquals(OPENVPN_CLIENT_PASSWORD_TWO,
                restoredByName.get("V7 VPN Two").getLoginCredentials().getPassword());
    }

    @Test
    void testV7TamperedPayloadRejectedBeforeProviderCalls() throws Exception {
        currentEnvironment.set(source);
        byte[] backup = exportBackup();
        Map<String, byte[]> entries = readEntries(backup);
        byte[] original = entries.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY);
        byte[] tamperedContent = new String(original, StandardCharsets.UTF_8)
                .replace("\"httpsEnabledState\":true", "\"httpsEnabledState\":false")
                .getBytes(StandardCharsets.UTF_8);
        assertFalse(Arrays.equals(original, tamperedContent));
        byte[] tampered = rebuildArchive(backup, null,
                Map.of(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, tamperedContent));

        currentEnvironment.set(target);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(tampered), PASSWORD));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(tampered), PASSWORD));
        assertNoTargetMutations();

        byte[] changedEncryptionMetadata = rebuildArchive(backup,
                manifest -> manifest.getMainAttributes().putValue("Backup-Encryption-KDF", "PBKDF2WithHmacSHA1"), null);
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(changedEncryptionMetadata), PASSWORD));
        assertThrows(IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(changedEncryptionMetadata), PASSWORD));
        assertNoTargetMutations();
    }

    @Test
    void testVersion6ArchiveWithLegacyCryptoServiceAcceptedAndImported() throws Exception {
        currentEnvironment.set(source);
        CryptoService legacyCrypto = CryptoServiceFactory.getInstance()
                .setSaltedPassword(PASSWORD.toCharArray(), LEGACY_SALT).build();
        List<TestArchiveEntry> entries = exportLegacyProviderEntries(legacyCrypto);
        byte[] v6Backup = createSignedV6Archive(legacyCrypto, entries);

        ConfigBackupReference reference = service.inspectBackup(new ByteArrayInputStream(v6Backup));
        assertTrue(reference.isSigned());
        assertTrue(reference.isPasswordRequired());

        currentEnvironment.set(target);
        ConfigBackupImportResult verifyResult = service.verifyConfiguration(
                new ByteArrayInputStream(v6Backup), PASSWORD);
        assertFalse(verifyResult.hasWarnings());
        assertNoTargetMutations();

        service.importConfiguration(new ByteArrayInputStream(v6Backup), PASSWORD);
        Mockito.verify(target.sslService).importCas(HTTPS_CA, HTTPS_RENEWAL_CA);
        ArgumentCaptor<OpenVpnServerCaKeys> serverKeysCaptor = ArgumentCaptor.forClass(OpenVpnServerCaKeys.class);
        Mockito.verify(target.openVpnCa).importCertificatesAndKeys(serverKeysCaptor.capture());
        assertEquals(OPENVPN_SERVER_CA_KEY, serverKeysCaptor.getValue().getCaKey());
        assertEquals(OPENVPN_SERVER_SHARED_SECRET,
                Files.readString(target.openVpnCaPath.resolve("ta.key"), StandardCharsets.US_ASCII));
        ArgumentCaptor<OpenVpnProfile> profileCaptor = ArgumentCaptor.forClass(OpenVpnProfile.class);
        Mockito.verify(target.openVpnService, Mockito.atLeastOnce()).saveProfile(profileCaptor.capture());
        OpenVpnProfile restoredProfile = profileCaptor.getAllValues().stream()
                .filter(profile -> "V7 VPN".equals(profile.getName()))
                .findFirst().orElseThrow();
        assertEquals(OPENVPN_CLIENT_PASSWORD, restoredProfile.getLoginCredentials().getPassword());
        Mockito.verify(target.openVpnService).setProfileClientConfig(42, OPENVPN_CLIENT_SOURCE_CONFIG);
        ArgumentCaptor<DeviceRegistrationExport> registrationCaptor = ArgumentCaptor.forClass(DeviceRegistrationExport.class);
        Mockito.verify(target.registrationProperties).importRegistration(registrationCaptor.capture());
        assertArrayEquals(REGISTRATION_KEYSTORE_PASSWORD, registrationCaptor.getValue().getKeyStorePassword());
        Mockito.verify(target.dataSource).setPasswordHash(CONSOLE_PASSWORD_HASH);
        Mockito.verify(target.tokenRevocationService).revokeAll();
    }

    @Test
    void testVersion6ArchiveWithLegacyPlaintextOpenVpnConfigurationAcceptedAndImported() throws Exception {
        currentEnvironment.set(source);
        CryptoService legacyCrypto = CryptoServiceFactory.getInstance()
                .setSaltedPassword(PASSWORD.toCharArray(), LEGACY_SALT).build();
        List<TestArchiveEntry> entries = exportLegacyProviderEntries(legacyCrypto);
        List<TestArchiveEntry> legacyEntries = new ArrayList<>();
        for (TestArchiveEntry entry : entries) {
            if (OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY.equals(entry.name)) {
                byte[] legacyEntry = replaceConfigurationWithLegacyPlaintext(entry.content);
                assertTrue(new String(legacyEntry, StandardCharsets.UTF_8).contains(OPENVPN_CLIENT_SOURCE_CONFIG_SECRET));
                legacyEntries.add(new TestArchiveEntry(entry.name, legacyEntry));
            } else {
                legacyEntries.add(entry);
            }
        }
        byte[] v6Backup = createSignedV6Archive(legacyCrypto, legacyEntries);

        currentEnvironment.set(target);
        ConfigBackupImportResult verifyResult = service.verifyConfiguration(
                new ByteArrayInputStream(v6Backup), PASSWORD);
        assertFalse(verifyResult.hasWarnings());
        assertNoTargetMutations();

        service.importConfiguration(new ByteArrayInputStream(v6Backup), PASSWORD);
        ArgumentCaptor<OpenVpnProfile> profileCaptor = ArgumentCaptor.forClass(OpenVpnProfile.class);
        Mockito.verify(target.openVpnService, Mockito.atLeastOnce()).saveProfile(profileCaptor.capture());
        OpenVpnProfile restoredProfile = profileCaptor.getAllValues().stream()
                .filter(profile -> "V7 VPN".equals(profile.getName()))
                .findFirst().orElseThrow();
        assertEquals(OPENVPN_CLIENT_PASSWORD, restoredProfile.getLoginCredentials().getPassword());
        Mockito.verify(target.openVpnService).setProfileClientConfig(42, OPENVPN_CLIENT_SOURCE_CONFIG);
        ArgumentCaptor<byte[]> optionContentCaptor = ArgumentCaptor.forClass(byte[].class);
        Mockito.verify(target.openVpnService).setProfileClientConfigOptionFile(
                Mockito.eq(42), Mockito.eq("key"), optionContentCaptor.capture());
        assertArrayEquals(OPENVPN_CLIENT_KEY.getBytes(StandardCharsets.UTF_8), optionContentCaptor.getValue());
    }

    private byte[] exportBackup() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        service.exportConfiguration(outputStream, PASSWORD);
        return outputStream.toByteArray();
    }

    private List<TestArchiveEntry> exportLegacyProviderEntries(CryptoService legacyCrypto) throws IOException {
        ByteArrayOutputStream intermediate = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(intermediate)) {
            new HttpsKeysBackupProvider(source.sslService, legacyCrypto).exportConfiguration(jarStream);
            new OpenVpnServerBackupProvider(source.openVpnServerService, source.openVpnCa,
                    source.openVpnServerPath.toString(), source.openVpnCaPath.toString(), legacyCrypto)
                    .exportConfiguration(jarStream);
            new OpenVpnClientBackupProvider(source.openVpnService, source.openVpnProfileFiles,
                    source.deviceService, legacyCrypto).exportConfiguration(jarStream);
            new RegistrationBackupProvider(source.registrationProperties, legacyCrypto)
                    .exportConfiguration(jarStream);
            new GeneralSettingsBackupProvider(source.deviceScanningService, source.deviceFactory,
                    source.squidWarningService, source.settingsService, source.dataSource,
                    source.productInfoService, source.tokenRevocationService, legacyCrypto)
                    .exportConfiguration(jarStream);
        }
        return readRawEntries(intermediate.toByteArray());
    }

    private byte[] replaceConfigurationWithLegacyPlaintext(byte[] encryptedEntry) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        com.fasterxml.jackson.databind.node.ArrayNode backups =
                (com.fasterxml.jackson.databind.node.ArrayNode) mapper.readTree(encryptedEntry);
        ObjectMapper plainMapper = new ObjectMapper();
        plainMapper.setVisibility(com.fasterxml.jackson.annotation.PropertyAccessor.FIELD,
                com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.ANY);
        plainMapper.setVisibility(com.fasterxml.jackson.annotation.PropertyAccessor.GETTER,
                com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.NONE);
        plainMapper.setVisibility(com.fasterxml.jackson.annotation.PropertyAccessor.SETTER,
                com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.NONE);
        plainMapper.setVisibility(com.fasterxml.jackson.annotation.PropertyAccessor.IS_GETTER,
                com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.NONE);
        JsonNode plainConfiguration = plainMapper.valueToTree(
                source.openVpnService.getProfileClientConfig(23));
        for (JsonNode backup : backups) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) backup).set("configuration", plainConfiguration);
        }
        return mapper.writeValueAsBytes(backups);
    }

    private void assertNoTargetMutations() throws Exception {
        Mockito.verify(target.sslService, Mockito.never()).importCas(Mockito.any(), Mockito.any());
        Mockito.verify(target.sslService, Mockito.never()).enableSsl();
        Mockito.verify(target.sslService, Mockito.never()).disableSsl();
        Mockito.verify(target.openVpnCa, Mockito.never()).importCertificatesAndKeys(Mockito.any());
        Mockito.verify(target.openVpnService, Mockito.never()).saveProfile(Mockito.any());
        Mockito.verify(target.openVpnService, Mockito.never())
                .setProfileClientConfig(Mockito.anyInt(), Mockito.anyString());
        Mockito.verify(target.openVpnService, Mockito.never())
                .setProfileClientConfigOptionFile(Mockito.anyInt(), Mockito.anyString(), Mockito.any());
        Mockito.verify(target.registrationProperties, Mockito.never()).importRegistration(Mockito.any());
        Mockito.verify(target.dataSource, Mockito.never()).setPasswordHash(Mockito.any());
        Mockito.verify(target.dataSource, Mockito.never()).deletePasswordHash();
        Mockito.verify(target.tokenRevocationService, Mockito.never()).revokeAll();
    }

    private void assertKeysNotRestored() throws Exception {
        Mockito.verify(target.sslService, Mockito.never()).importCas(Mockito.any(), Mockito.any());
        Mockito.verify(target.openVpnCa, Mockito.never()).importCertificatesAndKeys(Mockito.any());
        Mockito.verify(target.openVpnService, Mockito.never()).saveProfile(Mockito.any());
        Mockito.verify(target.registrationProperties, Mockito.never()).importRegistration(Mockito.any());
        Mockito.verify(target.dataSource, Mockito.never()).setPasswordHash(Mockito.any());
        Mockito.verify(target.dataSource, Mockito.never()).deletePasswordHash();
        Mockito.verify(target.tokenRevocationService, Mockito.never()).revokeAll();
    }

    private Manifest extractManifest(byte[] backup) throws IOException {
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(backup))) {
            Manifest manifest = jarStream.getManifest();
            assertNotNull(manifest);
            return manifest;
        }
    }

    private Map<String, byte[]> readEntries(byte[] backup) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(backup))) {
            assertNotNull(jarStream.getManifest());
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                entries.put(entry.getName(), jarStream.readAllBytes());
            }
        }
        return entries;
    }

    private List<TestArchiveEntry> readRawEntries(byte[] archive) throws IOException {
        List<TestArchiveEntry> entries = new ArrayList<>();
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(archive))) {
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                entries.add(new TestArchiveEntry(entry.getName(), jarStream.readAllBytes()));
            }
        }
        return entries;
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

    private byte[] createSignedV6Archive(CryptoService legacyCrypto, List<TestArchiveEntry> entries) throws Exception {
        byte[] authSalt = new byte[32];
        Arrays.fill(authSalt, (byte) 9);
        int iterations = 120_000;
        String saltValue = Base64.getEncoder().encodeToString(authSalt);

        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        new BackupAttributes(6, 42, true).addToAttributes(attributes);
        attributes.putValue("Backup-Auth-Algorithm", "HmacSHA256");
        attributes.putValue("Backup-Auth-KDF", "PBKDF2WithHmacSHA256");
        attributes.putValue("Backup-Auth-Iterations", String.valueOf(iterations));
        attributes.putValue("Backup-Auth-Salt", saltValue);

        PBEKeySpec keySpec = new PBEKeySpec(PASSWORD.toCharArray(), authSalt, iterations, 256);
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
        for (TestArchiveEntry entry : entries) {
            updateLengthPrefixed(mac, entry.name.getBytes(StandardCharsets.UTF_8));
            updateLengthPrefixed(mac, entry.content);
        }
        attributes.putValue("Backup-Auth-MAC", Base64.getEncoder().encodeToString(mac.doFinal()));

        EncryptedData keyCheck = legacyCrypto.encrypt(
                "eBlocker-Backup-Auth-Key-Check-v1".getBytes(StandardCharsets.UTF_8));
        attributes.putValue("Backup-Auth-Key-Check",
                Base64.getEncoder().encodeToString(keyCheck.getInitializationVector())
                        + ":" + Base64.getEncoder().encodeToString(keyCheck.getCipherText()));

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(outputStream, manifest)) {
            for (TestArchiveEntry entry : entries) {
                JarEntry jarEntry = new JarEntry(entry.name);
                jarStream.putNextEntry(jarEntry);
                jarStream.write(entry.content);
                jarStream.closeEntry();
            }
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

    private Path createTempDirectory(String prefix) throws IOException {
        Path directory = Files.createTempDirectory(prefix);
        tempDirectories.add(directory);
        return directory;
    }

    private class TestEnvironment {
        final DataSource dataSource = Mockito.mock(DataSource.class);
        final SslService sslService = Mockito.mock(SslService.class);
        final OpenVpnServerService openVpnServerService = Mockito.mock(OpenVpnServerService.class);
        final OpenVpnCa openVpnCa = Mockito.mock(OpenVpnCa.class);
        final OpenVpnService openVpnService = Mockito.mock(OpenVpnService.class);
        final DeviceService deviceService = Mockito.mock(DeviceService.class);
        final DeviceRegistrationProperties registrationProperties = Mockito.mock(DeviceRegistrationProperties.class);
        final DeviceScanningService deviceScanningService = Mockito.mock(DeviceScanningService.class);
        final DeviceFactory deviceFactory = Mockito.mock(DeviceFactory.class);
        final SquidWarningService squidWarningService = Mockito.mock(SquidWarningService.class);
        final SettingsService settingsService = Mockito.mock(SettingsService.class);
        final ProductInfoService productInfoService = Mockito.mock(ProductInfoService.class);
        final TokenRevocationService tokenRevocationService = Mockito.mock(TokenRevocationService.class);
        final Path openVpnServerPath;
        final Path openVpnCaPath;
        final Path openVpnProfilesPath;
        final OpenVpnProfileFiles openVpnProfileFiles;
        OpenVpnProfile primaryVpnProfile;

        TestEnvironment(boolean exportSource) throws Exception {
            openVpnServerPath = createTempDirectory("v7-openvpn-server");
            openVpnCaPath = createTempDirectory("v7-openvpn-ca");
            openVpnProfilesPath = createTempDirectory("v7-openvpn-profiles");
            openVpnProfileFiles = new OpenVpnProfileFiles(openVpnProfilesPath.toString(), new ObjectMapper());

            if (exportSource) {
                setUpAsSource();
            } else {
                setUpAsTarget();
            }
        }

        private void setUpAsSource() throws Exception {
            Mockito.when(sslService.exportCa()).thenReturn(HTTPS_CA);
            Mockito.when(sslService.exportRenewalCa()).thenReturn(HTTPS_RENEWAL_CA);
            Mockito.when(sslService.isSslEnabled()).thenReturn(true);

            VpnServerStatus status = new VpnServerStatus();
            status.setFirstStart(false);
            status.setRunning(false);
            Mockito.when(openVpnServerService.getOpenVpnServerStatus()).thenReturn(status);
            Mockito.when(openVpnServerService.isOpenVpnServerEnabled()).thenReturn(true);
            OpenVpnServerCaKeys keys = new OpenVpnServerCaKeys();
            keys.setCaCert("V7_CA_CERT");
            keys.setCaKey(OPENVPN_SERVER_CA_KEY);
            keys.setCrl("V7_CRL");
            keys.setServerCert("V7_SERVER_CERT");
            keys.setServerKey(OPENVPN_SERVER_KEY);
            OpenVpnServerDeviceKeys deviceKeys = new OpenVpnServerDeviceKeys();
            deviceKeys.setDeviceId("device:1");
            deviceKeys.setClientCert("V7_DEVICE_CERT");
            deviceKeys.setClientKey(OPENVPN_DEVICE_KEY);
            keys.setDeviceKeys(List.of(deviceKeys));
            Mockito.when(openVpnCa.exportCertificatesAndKeys()).thenReturn(keys);
            Files.writeString(openVpnServerPath.resolve("ta.key"), OPENVPN_SERVER_SHARED_SECRET,
                    StandardCharsets.US_ASCII);

            OpenVpnProfile profile = new OpenVpnProfile(23, "V7 VPN");
            VpnLoginCredentials credentials = new VpnLoginCredentials();
            credentials.setUsername("v7user");
            credentials.setPassword(OPENVPN_CLIENT_PASSWORD);
            profile.setLoginCredentials(credentials);
            OpenVpnConfiguration configuration = new OpenVpnConfiguration();
            configuration.setSourceConfig(OPENVPN_CLIENT_SOURCE_CONFIG);
            Map<String, String> inlined = new HashMap<>();
            inlined.put("key", null);
            configuration.setInlinedContentByName(inlined);
            openVpnProfileFiles.createProfileDirectory(23);
            openVpnProfileFiles.writeConfigOptionFile(23, "key",
                    OPENVPN_CLIENT_KEY.getBytes(StandardCharsets.UTF_8));
            primaryVpnProfile = profile;
            Mockito.when(openVpnService.getVpnProfiles()).thenReturn(List.of(profile));
            Mockito.when(openVpnService.getOpenVpnProfileById(23)).thenReturn(profile);
            Mockito.when(openVpnService.getProfileClientConfig(23)).thenReturn(configuration);
            Mockito.when(deviceService.getDevices(true)).thenReturn(List.of());

            DeviceRegistrationExport registration = new DeviceRegistrationExport();
            registration.setKeyStorePassword(REGISTRATION_KEYSTORE_PASSWORD.clone());
            registration.setDeviceName("v7-device");
            Mockito.when(registrationProperties.exportRegistration()).thenReturn(registration);

            Mockito.when(dataSource.getPasswordHash()).thenReturn(CONSOLE_PASSWORD_HASH);
            Mockito.when(deviceScanningService.getScanningInterval()).thenReturn(900L);
            Mockito.when(deviceFactory.isAutoEnableNewDevices()).thenReturn(true);
            Mockito.when(squidWarningService.isEnabled()).thenReturn(true);
            Mockito.when(settingsService.getLocaleSettings()).thenReturn(LOCALE);
            Mockito.when(productInfoService.get()).thenReturn(PRODUCT_INFO);
        }

        void addSecondVpnProfile() throws IOException {
            OpenVpnProfile profile = new OpenVpnProfile(24, "V7 VPN Two");
            VpnLoginCredentials credentials = new VpnLoginCredentials();
            credentials.setUsername("v7user2");
            credentials.setPassword(OPENVPN_CLIENT_PASSWORD_TWO);
            profile.setLoginCredentials(credentials);
            OpenVpnConfiguration configuration = new OpenVpnConfiguration();
            configuration.setSourceConfig(OPENVPN_CLIENT_SOURCE_CONFIG_TWO);
            Map<String, String> inlined = new HashMap<>();
            inlined.put("ca", null);
            configuration.setInlinedContentByName(inlined);
            openVpnProfileFiles.createProfileDirectory(24);
            openVpnProfileFiles.writeConfigOptionFile(24, "ca",
                    OPENVPN_CLIENT_KEY_TWO.getBytes(StandardCharsets.UTF_8));
            primaryVpnProfile = primaryVpnProfile != null ? primaryVpnProfile : new OpenVpnProfile(23, "V7 VPN");
            Mockito.when(openVpnService.getVpnProfiles()).thenReturn(List.of(primaryVpnProfile, profile));
            Mockito.when(openVpnService.getOpenVpnProfileById(24)).thenReturn(profile);
            Mockito.when(openVpnService.getProfileClientConfig(24)).thenReturn(configuration);
        }

        private void setUpAsTarget() throws Exception {
            Mockito.when(openVpnService.getVpnProfiles()).thenReturn(List.of());
            Mockito.when(openVpnService.saveProfile(Mockito.any()))
                    .thenAnswer(invocation -> new OpenVpnProfile(42, "restored"));
        }
    }

    private static class TestArchiveEntry {
        final String name;
        final byte[] content;

        TestArchiveEntry(String name, byte[] content) {
            this.name = name;
            this.content = content;
        }
    }
}
