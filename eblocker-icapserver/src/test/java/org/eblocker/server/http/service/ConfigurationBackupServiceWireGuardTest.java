package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.CryptoService;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.common.data.backup.FactoryResetVerificationResult;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
import org.eblocker.server.http.backup.BackupProvider;
import org.eblocker.server.http.backup.BackupProviderFactory;
import org.eblocker.server.http.backup.BlockersBackupProvider;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DecryptionFailedException;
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
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.eblocker.server.http.backup.WireGuardProviderBackup;
import org.eblocker.server.http.backup.WireGuardServerBackup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigurationBackupServiceWireGuardTest {
    private static final String PASSWORD = "synthetic-wireguard-backup-password";
    private static final String SERVER_PRIVATE_KEY = key("SERVERPRIVATEKEY");
    private static final String SERVER_PUBLIC_KEY = key("SERVERPUBLICKEY");
    private static final String PEER_PRIVATE_KEY = key("PEERPRIVATEKEY");
    private static final String PEER_PUBLIC_KEY = key("PEERPUBLICKEY");
    private static final String PEER_PRESHARED_KEY = key("PEERPRESHAREDKEY");
    private static final String PROVIDER_PRIVATE_KEY = key("PROVIDERPRIVATEKEY");
    private static final String PROVIDER_PUBLIC_KEY = key("PROVIDERPUBLICKEY");
    private static final String PROVIDER_PEER_KEY = key("PROVIDERPEERKEY");
    private static final String PROVIDER_PEER_PSK = key("PROVIDERPEERPSK");
    private static final String ULA = "fd12:3456:789a:1::/64";

    private final Map<String, byte[]> legacyEntries = new LinkedHashMap<>();
    private DataSource dataSource;
    private WireGuardServerService serverService;
    private WireGuardProviderService providerService;
    private DeviceService deviceService;
    private ConfigurationBackupService service;

    @BeforeEach
    void setUp() throws Exception {
        legacyEntries.put(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(AppModulesBackupProvider.APP_MODULES_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(UsersBackupProvider.USERS_ENTRY, "{\"devices\":[],\"users\":[],\"profiles\":[]}"
                .getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(BlockersBackupProvider.BLOCKERS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(TorConfigBackupProvider.TOR_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, "[]".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(RegistrationBackupProvider.REGISTRATION_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(DnsBackupProvider.DNS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(GeneralSettingsBackupProvider.GENERAL_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(NetworkBackupProvider.NETWORK_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY,
                "{\"exactExceptions\":[],\"tempExceptions\":[],\"dismissals\":[],\"auditEntries\":[]}"
                        .getBytes(StandardCharsets.UTF_8));

        dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getVersion()).thenReturn("42");
        serverService = Mockito.mock(WireGuardServerService.class);
        providerService = Mockito.mock(WireGuardProviderService.class);
        deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDevices(false)).thenReturn(List.of());
        Mockito.when(serverService.exportBackupState()).thenReturn(serverBackup());
        Mockito.when(providerService.exportBackupState()).thenReturn(providerBackup());
        service = new ConfigurationBackupService(dataSource, factory(true));
        service.setWireGuardRestoreTeardown(serverService);
        service.setWireGuardProviderRestoreTeardown(providerService);
    }

    @Test
    void v7RoundTripEncryptsSecretsAndRestoresWireGuardAfterTeardown() throws Exception {
        byte[] archive = export(service);

        Map<String, byte[]> entries = readEntries(archive);
        StringBuilder archiveText = new StringBuilder();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            archiveText.append(in.getManifest().getMainAttributes());
        }
        for (byte[] content : entries.values()) {
            archiveText.append(new String(content, StandardCharsets.UTF_8));
        }
        String raw = archiveText.toString();
        assertFalse(raw.contains(PASSWORD));
        for (String secret : List.of(SERVER_PRIVATE_KEY, PEER_PRIVATE_KEY, PEER_PRESHARED_KEY,
                PROVIDER_PRIVATE_KEY, PROVIDER_PEER_PSK)) {
            assertFalse(raw.contains(secret), "v7 archive must not contain plaintext secret " + secret);
        }
        assertTrue(entries.containsKey(WireGuardBackupProvider.WIREGUARD_ENTRY));
        JsonNode wireGuard = new ObjectMapper().readTree(entries.get(WireGuardBackupProvider.WIREGUARD_ENTRY));
        assertEquals(WireGuardBackupProvider.BACKUP_FORMAT, wireGuard.get("format").asText());
        assertNotEquals(SERVER_PRIVATE_KEY, wireGuard.get("server").get("privateKey").asText());
        assertNotEquals(PROVIDER_PRIVATE_KEY,
                wireGuard.get("provider").get("profiles").get(0).get("privateKey").asText());

        // Wrong password is rejected before teardown or restore.
        assertThrows(DecryptionFailedException.class,
                () -> service.verifyConfiguration(new ByteArrayInputStream(archive), "wrong-password"));
        assertThrows(DecryptionFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(archive), "wrong-password"));
        Mockito.verify(serverService, Mockito.never()).wipeForRestore();
        Mockito.verify(providerService, Mockito.never()).wipeForRestore();
        Mockito.verify(serverService, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(providerService, Mockito.never()).restoreBackupState(Mockito.any());

        // No-password/includeKeys=false import: warnings, no restore, teardown still wipes stale state.
        ConfigBackupImportResult verifyNoKeys = service.verifyConfiguration(
                new ByteArrayInputStream(archive), PASSWORD, false, false);
        assertTrue(verifyNoKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_NOT_IMPORTED)));
        assertTrue(verifyNoKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED)));
        Mockito.verify(serverService, Mockito.never()).wipeForRestore();
        ConfigBackupImportResult importNoKeys = service.importConfiguration(
                new ByteArrayInputStream(archive), PASSWORD, false, false);
        assertTrue(importNoKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_NOT_IMPORTED)));
        assertTrue(importNoKeys.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED)));
        Mockito.verify(serverService, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(providerService, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(serverService).wipeForRestore();
        Mockito.verify(providerService).wipeForRestore();

        // Correct password: verify does not mutate, import tears down first then restores decrypted state.
        Mockito.clearInvocations(serverService, providerService);
        ConfigBackupImportResult verifyResult = service.verifyConfiguration(
                new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(verifyResult.hasWarnings());
        Mockito.verify(serverService, Mockito.never()).wipeForRestore();
        Mockito.verify(serverService, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(providerService, Mockito.never()).restoreBackupState(Mockito.any());

        ConfigBackupImportResult importResult = service.importConfiguration(
                new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(importResult.hasWarnings());

        InOrder order = Mockito.inOrder(serverService, providerService);
        order.verify(serverService).wipeForRestore();
        order.verify(providerService).wipeForRestore();
        ArgumentCaptor<WireGuardServerBackup> serverCaptor = ArgumentCaptor.forClass(WireGuardServerBackup.class);
        order.verify(serverService).restoreBackupState(serverCaptor.capture());
        ArgumentCaptor<WireGuardProviderBackup> providerCaptor = ArgumentCaptor.forClass(WireGuardProviderBackup.class);
        order.verify(providerService).restoreBackupState(providerCaptor.capture());

        WireGuardServerBackup restoredServer = serverCaptor.getValue();
        assertEquals("AUS", restoredServer.getMode());
        assertEquals(SERVER_PRIVATE_KEY, restoredServer.getPrivateKey());
        assertEquals(ULA, restoredServer.getUlaPrefix());
        assertEquals(PEER_PRIVATE_KEY, restoredServer.getPeers().get(0).getPrivateKey());
        assertEquals(PEER_PRESHARED_KEY, restoredServer.getPeers().get(0).getPresharedKey());

        WireGuardProviderBackup restoredProvider = providerCaptor.getValue();
        assertEquals(3, restoredProvider.getEnabledProfileId());
        WireGuardProviderProfile restoredProfile = restoredProvider.getProfiles().get(0);
        assertEquals(PROVIDER_PRIVATE_KEY, restoredProfile.getPrivateKey());
        assertEquals(PROVIDER_PEER_PSK, restoredProfile.getPeers().get(0).getPresharedKey());
        assertEquals(List.of("10.20.0.0/16"), restoredProfile.getCustomAllowedIps());
        assertEquals(1380, restoredProfile.getMtu());
    }

    @Test
    void restoreReconcilesTorStrictModeAfterDeviceImport() throws Exception {
        byte[] archive = export(service);
        org.eblocker.server.common.tor.TorStrictModeService strict =
                Mockito.mock(org.eblocker.server.common.tor.TorStrictModeService.class);
        ConfigurationBackupService importer = new ConfigurationBackupService(dataSource, factory(true));
        importer.setTorStrictRestoreTeardown(strict);
        ConfigBackupImportResult result = importer.importConfiguration(
                new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(result.hasWarnings());
        Mockito.verify(strict).reconcileAll("restore");

        // Verification-only pass never triggers the restore reconcile hook.
        Mockito.clearInvocations(strict);
        importer.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        Mockito.verify(strict, Mockito.never()).reconcileAll(Mockito.anyString());
    }

    @Test
    void providerRuntimeStateTransitionsDoNotChangeFactoryResetFingerprint() throws Exception {
        byte[] archive = export(service);
        WireGuardProviderBackup changedRuntime = providerBackup();
        changedRuntime.setRuntimeState("DEGRADED");
        changedRuntime.setActiveProfileId(null);
        Mockito.when(providerService.exportBackupState()).thenReturn(changedRuntime);

        FactoryResetVerificationResult result = service.verifyConfigurationForFactoryReset(
                new ByteArrayInputStream(archive), PASSWORD);

        assertNotNull(result.getToken());
        assertTrue(result.getExpiresAt() > 0);
    }

    @Test
    void olderV7ArchiveWithoutWireGuardEntryStillImportsAndWipesWireGuard() throws Exception {
        ConfigurationBackupService legacyV7 = new ConfigurationBackupService(dataSource, factory(false));
        byte[] archive = export(legacyV7);
        assertFalse(readEntries(archive).containsKey(WireGuardBackupProvider.WIREGUARD_ENTRY));

        ConfigurationBackupService importer = new ConfigurationBackupService(dataSource, factory(true));
        importer.setWireGuardRestoreTeardown(serverService);
        importer.setWireGuardProviderRestoreTeardown(providerService);
        ConfigBackupImportResult result = importer.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(result.hasWarnings());
        importer.importConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        Mockito.verify(serverService).wipeForRestore();
        Mockito.verify(providerService).wipeForRestore();
        Mockito.verify(serverService, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(providerService, Mockito.never()).restoreBackupState(Mockito.any());
    }

    @Test
    void fullServerBackupRoundTripThroughV7Archive() throws Exception {
        WireGuardServerBackup fullServer = serverBackup();
        fullServer.setMode("FULL");
        WireGuardProviderBackup inactiveProvider = new WireGuardProviderBackup();
        inactiveProvider.setProfiles(new ArrayList<>());
        Mockito.when(serverService.exportBackupState()).thenReturn(fullServer);
        Mockito.when(providerService.exportBackupState()).thenReturn(inactiveProvider);
        ConfigurationBackupService exporter = new ConfigurationBackupService(dataSource, factory(true));
        exporter.setWireGuardRestoreTeardown(serverService);
        exporter.setWireGuardProviderRestoreTeardown(providerService);
        byte[] archive = export(exporter);

        ConfigurationBackupService importer = new ConfigurationBackupService(dataSource, factory(true));
        importer.setWireGuardRestoreTeardown(serverService);
        importer.setWireGuardProviderRestoreTeardown(providerService);
        importer.importConfiguration(new ByteArrayInputStream(archive), PASSWORD);

        ArgumentCaptor<WireGuardServerBackup> serverCaptor = ArgumentCaptor.forClass(WireGuardServerBackup.class);
        Mockito.verify(serverService).restoreBackupState(serverCaptor.capture());
        assertEquals("FULL", serverCaptor.getValue().getMode());
        assertEquals(ULA, serverCaptor.getValue().getUlaPrefix());
        assertEquals("fd12:3456:789a:1::5/128",
                serverCaptor.getValue().getPeers().get(0).getAllowedIp6());
        ArgumentCaptor<WireGuardProviderBackup> providerCaptor = ArgumentCaptor.forClass(WireGuardProviderBackup.class);
        Mockito.verify(providerService).restoreBackupState(providerCaptor.capture());
        assertTrue(providerCaptor.getValue().getProfiles().isEmpty());
    }

    @Test
    void corruptedWireGuardEntryRejectedBeforeTeardownOrPartialImport() throws Exception {
        byte[] archive = export(service);
        Map<String, byte[]> entries = readEntries(archive);
        byte[] wireGuardEntry = entries.get(WireGuardBackupProvider.WIREGUARD_ENTRY);
        // Replace the encrypted provider key with invalid JSON structure while keeping the MAC-valid archive impossible;
        // instead build an export where the entry is plaintext-corrupt by tampering the JSON inside a re-encrypted archive is
        // covered by provider tests; here we verify tampering the archive fails integrity before any teardown/import.
        byte[] tampered = rebuildArchive(archive, null, Map.of(
                WireGuardBackupProvider.WIREGUARD_ENTRY,
                "{\"format\":\"bogus\"}".getBytes(StandardCharsets.UTF_8)));
        Mockito.clearInvocations(serverService, providerService);
        assertThrows(org.eblocker.server.http.backup.IntegrityCheckFailedException.class,
                () -> service.importConfiguration(new ByteArrayInputStream(tampered), PASSWORD));
        Mockito.verify(serverService, Mockito.never()).wipeForRestore();
        Mockito.verify(serverService, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(providerService, Mockito.never()).restoreBackupState(Mockito.any());
        assertNotNull(wireGuardEntry);
    }

    private WireGuardServerBackup serverBackup() {
        WireGuardServerBackup backup = new WireGuardServerBackup();
        backup.setMode("AUS");
        backup.setEndpoint(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "vpn.example.test"));
        backup.setPrivateKey(SERVER_PRIVATE_KEY);
        backup.setPublicKey(SERVER_PUBLIC_KEY);
        backup.setUlaPrefix(ULA);
        backup.setPeerIdSequence(6);
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(5);
        peer.setName("Laptop");
        peer.setPrivateKey(PEER_PRIVATE_KEY);
        peer.setPublicKey(PEER_PUBLIC_KEY);
        peer.setPresharedKey(PEER_PRESHARED_KEY);
        peer.setAllowedIp("10.13.13.5/32");
        peer.setAllowedIp6("fd12:3456:789a:1::5/128");
        peer.setAllowLanAccess(true);
        peer.setTunnelMode(WireGuardTunnelMode.LAN_ONLY);
        peer.setCustomAllowedIps(new ArrayList<>());
        backup.setPeers(new ArrayList<>(List.of(peer)));
        return backup;
    }

    private WireGuardProviderBackup providerBackup() {
        WireGuardProviderBackup backup = new WireGuardProviderBackup();
        backup.setEnabledProfileId(3);
        backup.setActiveProfileId(3);
        backup.setRuntimeState("CONNECTED");
        backup.setProfileIdSequence(3);
        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setId(3);
        profile.setName("Work");
        profile.setDescription("Office");
        profile.setEnabled(true);
        profile.setPrivateKey(PROVIDER_PRIVATE_KEY);
        profile.setPublicKey(PROVIDER_PUBLIC_KEY);
        profile.setAddresses(new ArrayList<>(List.of("10.99.0.2/32")));
        profile.setDnsServers(new ArrayList<>(List.of("1.1.1.1")));
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setMtu(1380);
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(new ArrayList<>(List.of("10.20.0.0/16")));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(true);
        profile.setDeviceIds(new LinkedHashSet<>());
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PROVIDER_PEER_KEY);
        peer.setPresharedKey(PROVIDER_PEER_PSK);
        peer.setEndpoint("vpn.example.test");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        profile.setPeers(new ArrayList<>(List.of(peer)));
        backup.setProfiles(new ArrayList<>(List.of(profile)));
        return backup;
    }

    private byte[] export(ConfigurationBackupService target) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        target.exportConfiguration(out, PASSWORD);
        return out.toByteArray();
    }

    private Map<String, byte[]> readEntries(byte[] archive) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            assertNotNull(in.getManifest());
            JarEntry entry;
            while ((entry = in.getNextJarEntry()) != null) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }

    private byte[] rebuildArchive(byte[] original, java.util.function.Consumer<java.util.jar.Manifest> manifestMutator,
                                  Map<String, byte[]> replacements) throws IOException {
        java.util.jar.Manifest manifest;
        List<String> names = new ArrayList<>();
        List<byte[]> contents = new ArrayList<>();
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(original))) {
            manifest = new java.util.jar.Manifest(jarStream.getManifest());
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                names.add(entry.getName());
                contents.add(jarStream.readAllBytes());
            }
        }
        if (manifestMutator != null) {
            manifestMutator.accept(manifest);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out, manifest)) {
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                byte[] content = replacements != null && replacements.containsKey(name)
                        ? replacements.get(name) : contents.get(i);
                jar.putNextEntry(new JarEntry(name));
                jar.write(content);
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private BackupProviderFactory factory(boolean includeRealWireGuardProvider) {
        return new BackupProviderFactory() {
            @Override
            public GeneralSettingsBackupProvider createGeneralSettingsBackupProvider(CryptoService cryptoService) {
                return mockProvider(GeneralSettingsBackupProvider.class, GeneralSettingsBackupProvider.GENERAL_ENTRY);
            }

            @Override
            public AppModulesBackupProvider createAppModulesBackupProvider() {
                return mockProvider(AppModulesBackupProvider.class, AppModulesBackupProvider.APP_MODULES_ENTRY);
            }

            @Override
            public DevicesLegacyBackupProvider createDevicesLegacyBackupProvider() {
                return mockProvider(DevicesLegacyBackupProvider.class, DevicesLegacyBackupProvider.DEVICES_ENTRY);
            }

            @Override
            public TorConfigBackupProvider createTorConfigBackupProvider() {
                return mockProvider(TorConfigBackupProvider.class, TorConfigBackupProvider.TOR_ENTRY);
            }

            @Override
            public HttpsKeysBackupProvider createHttpsKeysBackupProvider(CryptoService cryptoService) {
                return mockProvider(HttpsKeysBackupProvider.class, HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY);
            }

            @Override
            public OpenVpnServerBackupProvider createOpenVpnServerBackupProvider(CryptoService cryptoService) {
                return mockProvider(OpenVpnServerBackupProvider.class, OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY);
            }

            @Override
            public OpenVpnClientBackupProvider createOpenVpnClientBackupProvider(CryptoService cryptoService) {
                return mockProvider(OpenVpnClientBackupProvider.class, OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY);
            }

            @Override
            public RegistrationBackupProvider createRegistrationBackupProvider(CryptoService cryptoService) {
                return mockProvider(RegistrationBackupProvider.class, RegistrationBackupProvider.REGISTRATION_ENTRY);
            }

            @Override
            public UsersBackupProvider createUsersBackupProvider() {
                return mockProvider(UsersBackupProvider.class, UsersBackupProvider.USERS_ENTRY);
            }

            @Override
            public BlockersBackupProvider createBlockersBackupProvider(CryptoService cryptoService) {
                return mockProvider(BlockersBackupProvider.class, BlockersBackupProvider.BLOCKERS_ENTRY);
            }

            @Override
            public DnsBackupProvider createDnsBackupProvider() {
                return mockProvider(DnsBackupProvider.class, DnsBackupProvider.DNS_ENTRY);
            }

            @Override
            public NetworkBackupProvider createNetworkBackupProvider() {
                return mockProvider(NetworkBackupProvider.class, NetworkBackupProvider.NETWORK_ENTRY);
            }

            @Override
            public WireGuardBackupProvider createWireGuardBackupProvider(CryptoService cryptoService) {
                if (!includeRealWireGuardProvider) {
                    return mockProvider(WireGuardBackupProvider.class, WireGuardBackupProvider.WIREGUARD_ENTRY);
                }
                return new WireGuardBackupProvider(serverService, providerService, deviceService, cryptoService);
            }

            @Override
            public SslExceptionsBackupProvider createSslExceptionsBackupProvider(CryptoService cryptoService) {
                if (!includeRealWireGuardProvider) {
                    return mockOmitProvider(SslExceptionsBackupProvider.class);
                }
                return mockProvider(SslExceptionsBackupProvider.class, SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private <T extends BackupProvider> T mockOmitProvider(Class<T> type) {
        T provider = Mockito.mock(type);
        try {
            Mockito.doAnswer(invocation -> null).when(provider).exportConfiguration(Mockito.any(JarOutputStream.class));
            Mockito.doAnswer(invocation -> null)
                    .when(provider).verifyConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
            Mockito.doAnswer(invocation -> null)
                    .when(provider).importConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return provider;
    }

    @SuppressWarnings("unchecked")
    private <T extends BackupProvider> T mockProvider(Class<T> type, String entryName) {
        T provider = Mockito.mock(type);
        try {
            Mockito.doAnswer(invocation -> {
                JarOutputStream out = invocation.getArgument(0);
                byte[] content = legacyEntries.get(entryName);
                if (entryName.equals(WireGuardBackupProvider.WIREGUARD_ENTRY)) {
                    // If configured to omit (legacy v7 archive), write nothing.
                    return null;
                }
                JarEntry entry = new JarEntry(entryName);
                out.putNextEntry(entry);
                out.write(content);
                out.closeEntry();
                return null;
            }).when(provider).exportConfiguration(Mockito.any(JarOutputStream.class));
            Mockito.doAnswer(invocation -> {
                consumeExpectedEntryIfPresent(invocation.getArgument(0), entryName);
                return null;
            }).when(provider).verifyConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
            Mockito.doAnswer(invocation -> {
                consumeExpectedEntryIfPresent(invocation.getArgument(0), entryName);
                return null;
            }).when(provider).importConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return provider;
    }

    private void consumeExpectedEntryIfPresent(JarInputStream input, String entryName) throws IOException {
        JarEntry entry = input.getNextJarEntry();
        if (entry == null && SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY.equals(entryName)) {
            return;
        }
        if (entry == null || !entryName.equals(entry.getName())) {
            throw new CorruptedBackupException("Expected " + entryName + " but got "
                    + (entry == null ? "null" : entry.getName()));
        }
        input.readAllBytes();
    }

    private static String key(String prefix) {
        return prefix + "A".repeat(43 - prefix.length()) + "=";
    }
}
