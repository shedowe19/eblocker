package org.eblocker.server.http.service;

import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.EncryptedData;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
import org.eblocker.server.http.backup.BackupAttributes;
import org.eblocker.server.http.backup.BackupCryptoService;
import org.eblocker.server.http.backup.BackupProvider;
import org.eblocker.server.http.backup.BackupProviderFactory;
import org.eblocker.server.http.backup.BlockersBackupProvider;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DevicesLegacyBackupProvider;
import org.eblocker.server.http.backup.DnsBackupProvider;
import org.eblocker.server.http.backup.GeneralSettingsBackupProvider;
import org.eblocker.server.http.backup.HttpsKeysBackupProvider;
import org.eblocker.server.http.backup.NetworkBackupProvider;
import org.eblocker.server.http.backup.OpenVpnClientBackupProvider;
import org.eblocker.server.http.backup.OpenVpnServerBackupProvider;
import org.eblocker.server.http.backup.RegistrationBackupProvider;
import org.eblocker.server.http.backup.SslExceptionsBackupProvider;
import org.eblocker.server.http.backup.TorConfigBackupProvider;
import org.eblocker.server.http.backup.UnsupportedBackupFormatException;
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationBackupFormatHardeningTest {
    private static final String PASSWORD = "synthetic-format-password";
    private static final int ITERATIONS = 120_000;
    private static final byte[] LEGACY_SALT = {-58, -73, 41, -28, 37, 23, -61, 93, 47, -57, -45, 23, -77, 97, 102, 49};

    private final Map<String, AtomicInteger> verifyCalls = new LinkedHashMap<>();
    private final Map<String, AtomicInteger> importCalls = new LinkedHashMap<>();
    private final AtomicInteger teardownCalls = new AtomicInteger();
    private final Map<String, RuntimeException> verifyFailures = new LinkedHashMap<>();
    private ConfigurationBackupService service;

    @BeforeEach
    void setUp() {
        verifyCalls.clear();
        importCalls.clear();
        teardownCalls.set(0);
        verifyFailures.clear();
        DataSource dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getVersion()).thenReturn("42");
        WireGuardServerService serverTeardown = Mockito.mock(WireGuardServerService.class);
        Mockito.doAnswer(invocation -> {
            teardownCalls.incrementAndGet();
            return null;
        }).when(serverTeardown).wipeForRestore();
        service = new ConfigurationBackupService(dataSource, new RecordingFactory());
        service.setWireGuardRestoreTeardown(serverTeardown);
    }

    @Test
    void classicVersion6WithWireGuardJsonRejectedExplicitlyWithoutPartialImport() throws Exception {
        byte[] classic = createLegacyJar(6, false, List.of(
                new Entry("eblocker-config/appModules.json", "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry("eblocker-config/wireGuard.json",
                        "{\"enabled\":true,\"peers\":[]}".getBytes(StandardCharsets.UTF_8))));
        UnsupportedBackupFormatException inspect = assertThrows(UnsupportedBackupFormatException.class,
                () -> service.inspectBackup(new ByteArrayInputStream(classic)));
        assertTrue(inspect.getMessage().toLowerCase().contains("classic wireguard v6"), inspect.getMessage());
        UnsupportedBackupFormatException verify = assertThrows(UnsupportedBackupFormatException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(classic), PASSWORD, true, true));
        assertTrue(verify.getMessage().toLowerCase().contains("classic wireguard v6"), verify.getMessage());
        UnsupportedBackupFormatException importError = assertThrows(UnsupportedBackupFormatException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(classic), PASSWORD, true, true));
        assertTrue(importError.getMessage().toLowerCase().contains("classic wireguard v6"), importError.getMessage());
        assertNoProviderCallsOrTeardown();
    }

    @Test
    void classicVersion6RejectedWithoutPasswordAsUnsupportedFormatNotPasswordRequired() throws Exception {
        byte[] classic = createLegacyJar(6, true, List.of(
                new Entry("eblocker-config/wireGuard.json", "{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(classic), null));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(classic), null));
        assertNoProviderCallsOrTeardown();
    }

    @Test
    void unknownVersion6FormatWithoutAuthMetadataRejected() throws Exception {
        byte[] archive = createLegacyJar(6, false, List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.inspectBackup(new ByteArrayInputStream(archive)));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD, true, true));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(archive), PASSWORD, true, true));
        assertNoProviderCallsOrTeardown();
    }

    @Test
    void foreignWireGuardJsonInShedoweV6AndV7Rejected() throws Exception {
        List<Entry> entries = List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry("eblocker-config/wireGuard.json", "{}".getBytes(StandardCharsets.UTF_8)));
        byte[] v6 = createSignedV6Archive(entries);
        byte[] v7 = createEncryptedV7Archive(entries);
        for (byte[] archive : List.of(v6, v7)) {
            assertThrows(UnsupportedBackupFormatException.class,
                    () -> service.inspectBackup(new ByteArrayInputStream(archive)));
            assertThrows(UnsupportedBackupFormatException.class,
                    () -> service.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD));
            assertThrows(UnsupportedBackupFormatException.class,
                    () -> service.importConfiguration(new ByteArrayInputStream(archive), PASSWORD));
        }
        assertNoProviderCallsOrTeardown();
    }

    @Test
    void shedoweWireGuardEntryInV6OrV5RejectedWithoutPartialImport() throws Exception {
        byte[] v6 = createSignedV6Archive(List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry(WireGuardBackupProvider.WIREGUARD_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(v6), PASSWORD));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(v6), PASSWORD));
        byte[] v5 = createLegacyJar(5, true, List.of(
                new Entry(WireGuardBackupProvider.WIREGUARD_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(v5), PASSWORD, true, true));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(v5), PASSWORD, true, true));
        assertNoProviderCallsOrTeardown();
    }

    @Test
    void foreignUnknownEntryInV7RejectedAndOrderingIsValidated() throws Exception {
        byte[] extra = createEncryptedV7Archive(List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry("eblocker-config/injected.json", "{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(extra), PASSWORD));
        assertThrows(UnsupportedBackupFormatException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(extra), PASSWORD));

        byte[] outOfOrder = createEncryptedV7Archive(List.of(
                new Entry(UsersBackupProvider.USERS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(CorruptedBackupException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(outOfOrder), PASSWORD));
        assertThrows(CorruptedBackupException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(outOfOrder), PASSWORD));
        assertNoProviderCallsOrTeardown();
    }

    @Test
    void corruptLateEntryRejectedDuringValidationBeforeTeardownOrImport() throws Exception {
        verifyFailures.put(AppModulesBackupProvider.APP_MODULES_ENTRY,
                new CorruptedBackupException("synthetic corrupt entry"));
        byte[] archive = createEncryptedV7Archive(List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry(AppModulesBackupProvider.APP_MODULES_ENTRY, "not-json".getBytes(StandardCharsets.UTF_8))));
        assertThrows(CorruptedBackupException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(archive), PASSWORD));
        assertEquals(1, verifyCalls.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY).get());
        assertEquals(1, verifyCalls.get(AppModulesBackupProvider.APP_MODULES_ENTRY).get());
        assertEquals(0, importCalls.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY).get());
        assertEquals(0, importCalls.get(AppModulesBackupProvider.APP_MODULES_ENTRY).get());
        assertEquals(0, teardownCalls.get());
    }

    @Test
    void validV7ArchiveWithWireGuardEntryPassesAuditAndImportsInOrder() throws Exception {
        byte[] archive = createEncryptedV7Archive(List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry(UsersBackupProvider.USERS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8)),
                new Entry(WireGuardBackupProvider.WIREGUARD_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
        ConfigBackupImportResult verify = service.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(verify.hasWarnings());
        assertEquals(0, teardownCalls.get());
        assertEquals(0, importCalls.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY).get());
        ConfigBackupImportResult imported = service.importConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(imported.hasWarnings());
        assertEquals(1, teardownCalls.get());
        assertEquals(1, importCalls.get(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY).get());
        assertEquals(1, importCalls.get(UsersBackupProvider.USERS_ENTRY).get());
        assertEquals(1, importCalls.get(WireGuardBackupProvider.WIREGUARD_ENTRY).get());
    }

    @Test
    void legacyV1ToV5AndShedoweV6SignedRemainAccepted() throws Exception {
        Mockito.when(Mockito.mock(DataSource.class).getVersion()).thenAnswer(inv -> "42");
        for (int version = 1; version <= 5; version++) {
            byte[] archive = createLegacyJar(version, version >= 4,
                    List.of(new Entry(AppModulesBackupProvider.APP_MODULES_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
            ConfigBackupImportResult result = service.verifyConfiguration(
                    new ByteArrayInputStream(archive), PASSWORD, true, true);
            assertNotNull(result);
            service.importConfiguration(new ByteArrayInputStream(archive), PASSWORD, true, true);
        }
        byte[] v6 = createSignedV6Archive(List.of(
                new Entry(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8))));
        ConfigBackupImportResult v6Result = service.verifyConfiguration(new ByteArrayInputStream(v6), PASSWORD);
        assertFalse(v6Result.hasWarnings());
        service.importConfiguration(new ByteArrayInputStream(v6), PASSWORD);
        assertTrue(teardownCalls.get() >= 6);
    }

    private void assertNoProviderCallsOrTeardown() {
        assertTrue(verifyCalls.values().stream().allMatch(c -> c.get() == 0),
                "verifyConfiguration must not be called for rejected format");
        assertTrue(importCalls.values().stream().allMatch(c -> c.get() == 0),
                "importConfiguration must not be called for rejected format");
        assertEquals(0, teardownCalls.get(), "teardown must not run for rejected format");
    }

    private static final class Entry {
        private final String name;
        private final byte[] content;

        private Entry(String name, byte[] content) {
            this.name = name;
            this.content = content;
        }
    }

    private final class RecordingFactory implements BackupProviderFactory {
        @Override
        public GeneralSettingsBackupProvider createGeneralSettingsBackupProvider(CryptoService cryptoService) {
            return provider(GeneralSettingsBackupProvider.class, GeneralSettingsBackupProvider.GENERAL_ENTRY);
        }

        @Override
        public AppModulesBackupProvider createAppModulesBackupProvider() {
            return provider(AppModulesBackupProvider.class, AppModulesBackupProvider.APP_MODULES_ENTRY);
        }

        @Override
        public DevicesLegacyBackupProvider createDevicesLegacyBackupProvider() {
            return provider(DevicesLegacyBackupProvider.class, DevicesLegacyBackupProvider.DEVICES_ENTRY);
        }

        @Override
        public TorConfigBackupProvider createTorConfigBackupProvider() {
            return provider(TorConfigBackupProvider.class, TorConfigBackupProvider.TOR_ENTRY);
        }

        @Override
        public HttpsKeysBackupProvider createHttpsKeysBackupProvider(CryptoService cryptoService) {
            return provider(HttpsKeysBackupProvider.class, HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY);
        }

        @Override
        public OpenVpnServerBackupProvider createOpenVpnServerBackupProvider(CryptoService cryptoService) {
            return provider(OpenVpnServerBackupProvider.class, OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY);
        }

        @Override
        public OpenVpnClientBackupProvider createOpenVpnClientBackupProvider(CryptoService cryptoService) {
            return provider(OpenVpnClientBackupProvider.class, OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY);
        }

        @Override
        public RegistrationBackupProvider createRegistrationBackupProvider(CryptoService cryptoService) {
            return provider(RegistrationBackupProvider.class, RegistrationBackupProvider.REGISTRATION_ENTRY);
        }

        @Override
        public UsersBackupProvider createUsersBackupProvider() {
            return provider(UsersBackupProvider.class, UsersBackupProvider.USERS_ENTRY);
        }

        @Override
        public BlockersBackupProvider createBlockersBackupProvider(CryptoService cryptoService) {
            return provider(BlockersBackupProvider.class, BlockersBackupProvider.BLOCKERS_ENTRY);
        }

        @Override
        public DnsBackupProvider createDnsBackupProvider() {
            return provider(DnsBackupProvider.class, DnsBackupProvider.DNS_ENTRY);
        }

        @Override
        public NetworkBackupProvider createNetworkBackupProvider() {
            return provider(NetworkBackupProvider.class, NetworkBackupProvider.NETWORK_ENTRY);
        }

        @Override
        public WireGuardBackupProvider createWireGuardBackupProvider(CryptoService cryptoService) {
            return provider(WireGuardBackupProvider.class, WireGuardBackupProvider.WIREGUARD_ENTRY);
        }

        @Override
        public SslExceptionsBackupProvider createSslExceptionsBackupProvider(CryptoService cryptoService) {
            return provider(SslExceptionsBackupProvider.class, SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY);
        }

        private <T extends BackupProvider> T provider(Class<T> type, String entryName) {
            T provider = Mockito.mock(type);
            verifyCalls.computeIfAbsent(entryName, key -> new AtomicInteger());
            importCalls.computeIfAbsent(entryName, key -> new AtomicInteger());
            try {
                Mockito.doAnswer(invocation -> {
                    verifyCalls.get(entryName).incrementAndGet();
                    RuntimeException failure = verifyFailures.get(entryName);
                    if (failure != null) {
                        throw failure;
                    }
                    return null;
                }).when(provider).verifyConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
                Mockito.doAnswer(invocation -> {
                    importCalls.get(entryName).incrementAndGet();
                    return null;
                }).when(provider).importConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            return provider;
        }
    }

    private byte[] createLegacyJar(int version, boolean passwordRequired, List<Entry> entries) throws IOException {
        Manifest manifest = new Manifest();
        new BackupAttributes(version, 42, passwordRequired).addToAttributes(manifest.getMainAttributes());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out, manifest)) {
            for (Entry entry : entries) {
                jar.putNextEntry(new JarEntry(entry.name));
                jar.write(entry.content);
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private byte[] createSignedV6Archive(List<Entry> entries) throws Exception {
        byte[] authSalt = new byte[32];
        Arrays.fill(authSalt, (byte) 9);
        String saltValue = Base64.getEncoder().encodeToString(authSalt);
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        new BackupAttributes(6, 42, true).addToAttributes(attributes);
        attributes.putValue("Backup-Auth-Algorithm", "HmacSHA256");
        attributes.putValue("Backup-Auth-KDF", "PBKDF2WithHmacSHA256");
        attributes.putValue("Backup-Auth-Iterations", String.valueOf(ITERATIONS));
        attributes.putValue("Backup-Auth-Salt", saltValue);
        byte[] authKey = deriveAuthKey(PASSWORD, authSalt, ITERATIONS);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(authKey, "HmacSHA256"));
        String canonical = "eBlocker-Backup-Version=6\n"
                + "Schema-Version=42\n"
                + "Password-Required=true\n"
                + "Backup-Auth-Algorithm=HmacSHA256\n"
                + "Backup-Auth-KDF=PBKDF2WithHmacSHA256\n"
                + "Backup-Auth-Iterations=" + ITERATIONS + "\n"
                + "Backup-Auth-Salt=" + saltValue + "\n";
        mac.update(canonical.getBytes(StandardCharsets.UTF_8));
        for (Entry entry : entries) {
            updateLengthPrefixed(mac, entry.name.getBytes(StandardCharsets.UTF_8));
            updateLengthPrefixed(mac, entry.content);
        }
        attributes.putValue("Backup-Auth-MAC", Base64.getEncoder().encodeToString(mac.doFinal()));
        CryptoService legacyCrypto = CryptoServiceFactory.getInstance()
                .setSaltedPassword(PASSWORD.toCharArray(), LEGACY_SALT).build();
        EncryptedData keyCheck = legacyCrypto.encrypt(
                "eBlocker-Backup-Auth-Key-Check-v1".getBytes(StandardCharsets.UTF_8));
        attributes.putValue("Backup-Auth-Key-Check",
                Base64.getEncoder().encodeToString(keyCheck.getInitializationVector())
                        + ":" + Base64.getEncoder().encodeToString(keyCheck.getCipherText()));
        return writeJar(manifest, entries);
    }

    private byte[] createEncryptedV7Archive(List<Entry> entries) throws Exception {
        byte[] salt = new byte[32];
        Arrays.fill(salt, (byte) 11);
        String saltValue = Base64.getEncoder().encodeToString(salt);
        byte[] master = deriveAuthKey(PASSWORD, salt, ITERATIONS);
        byte[] authKey = hmac(master, "eBlocker-Backup-v7-Auth-Key");
        byte[] encryptionKey = hmac(master, "eBlocker-Backup-v7-Encryption-Key");
        CryptoService crypto = new BackupCryptoService(encryptionKey);

        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        new BackupAttributes(7, 42, true).addToAttributes(attributes);
        attributes.putValue("Backup-Auth-Algorithm", "HmacSHA256");
        attributes.putValue("Backup-Auth-KDF", "PBKDF2WithHmacSHA256");
        attributes.putValue("Backup-Auth-Iterations", String.valueOf(ITERATIONS));
        attributes.putValue("Backup-Auth-Salt", saltValue);
        attributes.putValue("Backup-Encryption-Algorithm", BackupCryptoService.ALGORITHM);
        attributes.putValue("Backup-Encryption-KDF", "PBKDF2WithHmacSHA256");
        attributes.putValue("Backup-Encryption-Iterations", String.valueOf(ITERATIONS));
        attributes.putValue("Backup-Encryption-Salt", saltValue);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(authKey, "HmacSHA256"));
        String canonical = "eBlocker-Backup-Version=7\n"
                + "Schema-Version=42\n"
                + "Password-Required=true\n"
                + "Backup-Auth-Algorithm=HmacSHA256\n"
                + "Backup-Auth-KDF=PBKDF2WithHmacSHA256\n"
                + "Backup-Auth-Iterations=" + ITERATIONS + "\n"
                + "Backup-Auth-Salt=" + saltValue + "\n"
                + "Backup-Encryption-Algorithm=" + BackupCryptoService.ALGORITHM + "\n"
                + "Backup-Encryption-KDF=PBKDF2WithHmacSHA256\n"
                + "Backup-Encryption-Iterations=" + ITERATIONS + "\n"
                + "Backup-Encryption-Salt=" + saltValue + "\n";
        mac.update(canonical.getBytes(StandardCharsets.UTF_8));
        for (Entry entry : entries) {
            updateLengthPrefixed(mac, entry.name.getBytes(StandardCharsets.UTF_8));
            updateLengthPrefixed(mac, entry.content);
        }
        attributes.putValue("Backup-Auth-MAC", Base64.getEncoder().encodeToString(mac.doFinal()));
        EncryptedData keyCheck = crypto.encrypt(
                "eBlocker-Backup-Auth-Key-Check-v1".getBytes(StandardCharsets.UTF_8));
        attributes.putValue("Backup-Auth-Key-Check",
                Base64.getEncoder().encodeToString(keyCheck.getInitializationVector())
                        + ":" + Base64.getEncoder().encodeToString(keyCheck.getCipherText()));
        return writeJar(manifest, entries);
    }

    private byte[] writeJar(Manifest manifest, List<Entry> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out, manifest)) {
            for (Entry entry : entries) {
                jar.putNextEntry(new JarEntry(entry.name));
                jar.write(entry.content);
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] deriveAuthKey(String password, byte[] salt, int iterations) throws Exception {
        PBEKeySpec keySpec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(keySpec).getEncoded();
        } finally {
            keySpec.clearPassword();
        }
    }

    private static byte[] hmac(byte[] key, String label) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
    }

    private static void updateLengthPrefixed(Mac mac, byte[] bytes) {
        mac.update((byte) (bytes.length >>> 24));
        mac.update((byte) (bytes.length >>> 16));
        mac.update((byte) (bytes.length >>> 8));
        mac.update((byte) bytes.length);
        mac.update(bytes);
    }
}
