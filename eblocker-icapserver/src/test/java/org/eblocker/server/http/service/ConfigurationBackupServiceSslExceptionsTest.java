package org.eblocker.server.http.service;

import org.eblocker.crypto.CryptoService;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntity;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidReloadingService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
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
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.eblocker.server.http.model.SslExactExceptionRequest;
import org.eblocker.server.http.model.SslTempExceptionRequest;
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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationBackupServiceSslExceptionsTest {
    private static final String PASSWORD = "synthetic-config-backup-password";
    private static final Instant BASE = Instant.ofEpochSecond(1_700_000_000L);

    @TempDir
    Path tempDir;

    private final Map<String, byte[]> legacyEntries = new LinkedHashMap<>();
    private Env source;
    private Env target;

    @BeforeEach
    void setUp() throws Exception {
        legacyEntries.put(HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(AppModulesBackupProvider.APP_MODULES_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(UsersBackupProvider.USERS_ENTRY,
                "{\"devices\":[],\"users\":[],\"profiles\":[]}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(BlockersBackupProvider.BLOCKERS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(TorConfigBackupProvider.TOR_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, "[]".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(RegistrationBackupProvider.REGISTRATION_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(DnsBackupProvider.DNS_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(GeneralSettingsBackupProvider.GENERAL_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(NetworkBackupProvider.NETWORK_ENTRY, "{}".getBytes(StandardCharsets.UTF_8));
        legacyEntries.put(WireGuardBackupProvider.WIREGUARD_ENTRY,
                ("{\"format\":\"shedowe-wireguard-backup-v1\",\"server\":{\"mode\":\"AUS\",\"peers\":[]},"
                        + "\"provider\":{\"profiles\":[]}}").getBytes(StandardCharsets.UTF_8));
        source = newEnv("config-source");
        target = newEnv("config-target");
    }

    @Test
    void v7ExportListsSslExceptionsEntryLastAndCompletesFactoryResetVerification() throws Exception {
        SslExactExceptionRequest request = new SslExactExceptionRequest();
        request.setHost("complete.example.com");
        source.service.createExact(request, "admin");
        ConfigurationBackupService service = new ConfigurationBackupService(dataSource(), factory(source, true));
        byte[] archive = export(service);
        List<String> names = entryNames(archive);
        assertEquals(13, names.size());
        assertEquals(WireGuardBackupProvider.WIREGUARD_ENTRY, names.get(names.size() - 2));
        assertEquals(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY, names.get(names.size() - 1));
        assertNotNull(service.verifyConfigurationForFactoryReset(new ByteArrayInputStream(archive), PASSWORD).getToken());
    }

    @Test
    void v7RoundTripRestoresHttpsExceptionsThroughConfigurationBackupService() throws Exception {
        SslExactExceptionRequest exact = new SslExactExceptionRequest();
        exact.setHost("roundtrip.example.com");
        exact.setLabel("Roundtrip");
        source.service.createExact(exact, "admin");
        SslTempExceptionRequest temp = new SslTempExceptionRequest();
        temp.setHost("temp-roundtrip.example.com");
        temp.setDeviceIds(List.of("device:laptop"));
        source.service.createTemporary(temp, "admin");
        source.service.dismissSuggestion("roundtrip.example.com", "admin");
        ConfigurationBackupService exporter = new ConfigurationBackupService(dataSource(), factory(source, true));
        byte[] archive = export(exporter);

        SslExactExceptionRequest old = new SslExactExceptionRequest();
        old.setHost("old.example.com");
        target.service.createExact(old, "admin");
        Mockito.clearInvocations(target.squidReloadingService);
        ConfigurationBackupService importer = new ConfigurationBackupService(dataSource(), factory(target, true));
        ConfigBackupImportResult verify = importer.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(verify.hasWarnings());
        assertEquals(List.of("old.example.com"),
                target.service.getExactExceptionsForBackup().stream().map(SslExactException::getHost)
                        .collect(java.util.stream.Collectors.toList()));
        ConfigBackupImportResult imported = importer.importConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(imported.hasWarnings());
        List<SslExactException> exacts = target.service.getExactExceptionsForBackup();
        assertEquals(1, exacts.size());
        assertEquals("roundtrip.example.com", exacts.get(0).getHost());
        assertEquals("Roundtrip", exacts.get(0).getLabel());
        assertEquals(1, target.service.getTempExceptionsForBackup().size());
        assertEquals(1, target.service.getDismissalsForBackup().size());
        assertEquals(3, target.service.getAuditEntriesForBackup().size());
        assertTrue(Files.readString(target.exactHostPath).contains("^roundtrip\\.example\\.com$"));
        Mockito.verify(target.squidReloadingService, Mockito.atLeastOnce()).tellSquidToReloadConfig();
    }

    @Test
    void freshValidStateWithManyInactiveHostsAndMissingDevicePassesFactoryResetVerification() throws Exception {
        for (int i = 0; i < 65; i++) {
            SslTempExceptionRequest inactive = new SslTempExceptionRequest();
            inactive.setHost("inactive-" + i + ".example.com");
            inactive.setDurationMinutes(10);
            String id = source.service.createTemporary(inactive, "admin").getException().getId();
            source.service.revokeTemporary(id, "admin");
        }
        SslTempExceptionRequest deviceTemp = new SslTempExceptionRequest();
        deviceTemp.setHost("device-temp.example.com");
        deviceTemp.setDeviceIds(List.of("device:laptop"));
        source.service.createTemporary(deviceTemp, "admin");
        Mockito.when(source.deviceService.getDeviceById("device:laptop")).thenReturn(null);

        ConfigurationBackupService service = new ConfigurationBackupService(dataSource(), factory(source, true));
        byte[] archive = export(service);
        assertEquals(13, entryNames(archive).size());
        ConfigBackupImportResult verify = service.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(verify.hasWarnings());
        assertNotNull(service.verifyConfigurationForFactoryReset(
                new ByteArrayInputStream(archive), PASSWORD).getToken());
    }

    @Test
    void oversizedAuditIdAndTargetIdAreDroppedWithoutThrowingThroughService() {
        SslExactExceptionRequest existing = new SslExactExceptionRequest();
        existing.setHost("existing.example.com");
        target.service.createExact(existing, "admin");
        int auditBeforeVerify = target.service.getAuditEntriesForBackup().size();

        List<SslExceptionAuditEntry> auditInput = new ArrayList<>();
        auditInput.add(auditEntry("audit-valid-before", "EXACT_CREATE", "exact-valid-before",
                "before.example.com"));
        auditInput.add(auditEntry("i".repeat(SslExceptionService.MAX_ID_LENGTH + 1), "EXACT_CREATE",
                "exact-overlong-id", "overlong-id.example.com"));
        auditInput.add(auditEntry("audit-overlong-target", "EXACT_CREATE", "t".repeat(301),
                "overlong-target.example.com"));
        auditInput.add(auditEntry("audit-strict-target", "EXACT_CREATE",
                "x".repeat(SslExceptionService.MAX_ID_LENGTH + 1), "strict-target.example.com"));
        SslExceptionAuditEntry longActor = auditEntry("audit-long-actor", "EXACT_CREATE",
                "exact-long-actor", "long-actor.example.com");
        longActor.setActorRef("a".repeat(SslExceptionService.MAX_TEXT_LENGTH + 1));
        auditInput.add(longActor);
        auditInput.add(auditEntry("audit-valid-after", "EXACT_CREATE", "exact-valid-after",
                "after.example.com"));

        int droppedOnVerify = target.service.validateBackupRestore(List.of(), List.of(), List.of(), auditInput);
        assertEquals(4, droppedOnVerify);
        assertEquals(auditBeforeVerify, target.service.getAuditEntriesForBackup().size());
        assertEquals(List.of("existing.example.com"), target.service.getExactExceptionsForBackup().stream()
                .map(SslExactException::getHost).collect(java.util.stream.Collectors.toList()));

        SslExactException restored = new SslExactException();
        restored.setId("exact-valid");
        restored.setHost("valid.example.com");
        restored.setCreatedAt(BASE);
        restored.setEnabled(true);
        int droppedOnRestore = target.service.restoreBackupState(
                List.of(restored), List.of(), List.of(), auditInput);
        assertEquals(4, droppedOnRestore);
        assertEquals(List.of("valid.example.com"), target.service.getExactExceptionsForBackup().stream()
                .map(SslExactException::getHost).collect(java.util.stream.Collectors.toList()));
        List<SslExceptionAuditEntry> restoredAudit = target.service.getAuditEntriesForBackup();
        assertEquals(2, restoredAudit.size());
        assertTrue(restoredAudit.stream().anyMatch(e -> "audit-valid-before".equals(e.getId())));
        assertTrue(restoredAudit.stream().anyMatch(e -> "audit-valid-after".equals(e.getId())));
    }

    @Test
    void v7VerifyAndImportDropOversizedAuditIdsWithPartialWarning() throws Exception {
        SslExactExceptionRequest valid = new SslExactExceptionRequest();
        valid.setHost("valid.example.com");
        source.service.createExact(valid, "admin");
        SslExceptionAuditEntity auditEntity =
                (SslExceptionAuditEntity) source.store.get(SslExceptionAuditEntity.class);
        List<SslExceptionAuditEntry> entries = new ArrayList<>(auditEntity.getEntries());
        entries.add(auditEntry("i".repeat(SslExceptionService.MAX_ID_LENGTH + 1), "EXACT_CREATE",
                "exact-overlong-id", "overlong-id.example.com"));
        entries.add(auditEntry("audit-overlong-target", "EXACT_CREATE", "t".repeat(301),
                "overlong-target.example.com"));
        entries.add(auditEntry("audit-strict-target", "EXACT_CREATE",
                "x".repeat(SslExceptionService.MAX_ID_LENGTH + 1), "strict-target.example.com"));
        SslExceptionAuditEntry longActor = auditEntry("audit-long-actor", "EXACT_CREATE",
                "exact-long-actor", "long-actor.example.com");
        longActor.setActorRef("a".repeat(SslExceptionService.MAX_TEXT_LENGTH + 1));
        entries.add(longActor);
        entries.add(auditEntry("audit-valid-after", "EXACT_CREATE", "exact-valid-after",
                "after.example.com"));
        auditEntity.setEntries(entries);
        ConfigurationBackupService exporter = new ConfigurationBackupService(dataSource(), factory(source, true));
        byte[] archive = export(exporter);

        SslExactExceptionRequest old = new SslExactExceptionRequest();
        old.setHost("old.example.com");
        target.service.createExact(old, "admin");
        int targetAuditBefore = target.service.getAuditEntriesForBackup().size();

        ConfigurationBackupService verifier = new ConfigurationBackupService(dataSource(), factory(target, true));
        ConfigBackupImportResult verify = verifier.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertTrue(verify.hasWarnings());
        assertTrue(verify.getWarnings().stream()
                .anyMatch(w -> w.getId() == BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED));
        assertEquals(List.of("old.example.com"), target.service.getExactExceptionsForBackup().stream()
                .map(SslExactException::getHost).collect(java.util.stream.Collectors.toList()));
        assertEquals(targetAuditBefore, target.service.getAuditEntriesForBackup().size());

        ConfigurationBackupService importer = new ConfigurationBackupService(dataSource(), factory(target, true));
        ConfigBackupImportResult imported = importer.importConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertTrue(imported.hasWarnings());
        assertTrue(imported.getWarnings().stream()
                .anyMatch(w -> w.getId() == BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED));
        assertEquals(List.of("valid.example.com"), target.service.getExactExceptionsForBackup().stream()
                .map(SslExactException::getHost).collect(java.util.stream.Collectors.toList()));
        List<SslExceptionAuditEntry> restoredAudit = target.service.getAuditEntriesForBackup();
        assertEquals(2, restoredAudit.size());
        assertTrue(restoredAudit.stream().anyMatch(e -> "valid.example.com".equals(e.getHost())));
        assertTrue(restoredAudit.stream().anyMatch(e -> "after.example.com".equals(e.getHost())));
        assertTrue(restoredAudit.stream().noneMatch(e -> e.getId().length() > SslExceptionService.MAX_ID_LENGTH));
        assertTrue(restoredAudit.stream().allMatch(e -> e.getTargetId().length() <= SslExceptionService.MAX_ID_LENGTH));
    }

    @Test
    void olderV7ArchiveWithoutSslExceptionsEntryLeavesExistingStateUntouched() throws Exception {
        ConfigurationBackupService legacyExporter = new ConfigurationBackupService(dataSource(), factory(source, false));
        byte[] archive = export(legacyExporter);
        assertFalse(entryNames(archive).contains(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY));
        assertEquals(12, entryNames(archive).size());

        SslExactExceptionRequest keep = new SslExactExceptionRequest();
        keep.setHost("keep.example.com");
        target.service.createExact(keep, "admin");
        Mockito.clearInvocations(target.squidReloadingService);
        ConfigurationBackupService importer = new ConfigurationBackupService(dataSource(), factory(target, true));
        ConfigBackupImportResult verify = importer.verifyConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(verify.hasWarnings());
        ConfigBackupImportResult imported = importer.importConfiguration(new ByteArrayInputStream(archive), PASSWORD);
        assertFalse(imported.hasWarnings());
        assertEquals(List.of("keep.example.com"),
                target.service.getExactExceptionsForBackup().stream().map(SslExactException::getHost)
                        .collect(java.util.stream.Collectors.toList()));
        Mockito.verify(target.squidReloadingService, Mockito.never()).tellSquidToReloadConfig();
    }

    private SslExceptionAuditEntry auditEntry(String id, String action, String targetId, String host) {
        SslExceptionAuditEntry entry = new SslExceptionAuditEntry();
        entry.setId(id);
        entry.setAction(action);
        entry.setTargetId(targetId);
        entry.setHost(host);
        entry.setDeviceIds(new ArrayList<>());
        entry.setCreatedAt(BASE);
        entry.setActorRef("admin");
        entry.setExpiresAt(BASE.plus(Duration.ofHours(24)));
        return entry;
    }

    private DataSource dataSource() {
        DataSource dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getVersion()).thenReturn("42");
        return dataSource;
    }

    private byte[] export(ConfigurationBackupService service) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.exportConfiguration(out, PASSWORD);
        return out.toByteArray();
    }

    private List<String> entryNames(byte[] archive) throws IOException {
        List<String> names = new ArrayList<>();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            JarEntry entry;
            while ((entry = in.getNextJarEntry()) != null) {
                names.add(entry.getName());
                in.readAllBytes();
            }
        }
        return names;
    }

    private BackupProviderFactory factory(Env env, boolean includeRealSslExceptionsProvider) {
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
                return mockProvider(WireGuardBackupProvider.class, WireGuardBackupProvider.WIREGUARD_ENTRY);
            }

            @Override
            public SslExceptionsBackupProvider createSslExceptionsBackupProvider(CryptoService cryptoService) {
                if (!includeRealSslExceptionsProvider) {
                    return mockOmitProvider(SslExceptionsBackupProvider.class,
                            SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY);
                }
                return new SslExceptionsBackupProvider(env.service, cryptoService);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private <T extends BackupProvider> T mockProvider(Class<T> type, String entryName) {
        T provider = Mockito.mock(type);
        try {
            Mockito.doAnswer(invocation -> {
                JarOutputStream out = invocation.getArgument(0);
                byte[] content = legacyEntries.get(entryName);
                JarEntry entry = new JarEntry(entryName);
                out.putNextEntry(entry);
                out.write(content == null ? "{}".getBytes(StandardCharsets.UTF_8) : content);
                out.closeEntry();
                return null;
            }).when(provider).exportConfiguration(Mockito.any(JarOutputStream.class));
            Mockito.doAnswer(invocation -> {
                consumeExpectedEntry(invocation.getArgument(0), entryName);
                return null;
            }).when(provider).verifyConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
            Mockito.doAnswer(invocation -> {
                consumeExpectedEntry(invocation.getArgument(0), entryName);
                return null;
            }).when(provider).importConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return provider;
    }

    @SuppressWarnings("unchecked")
    private <T extends BackupProvider> T mockOmitProvider(Class<T> type, String entryName) {
        T provider = Mockito.mock(type);
        try {
            Mockito.doAnswer(invocation -> null).when(provider).exportConfiguration(Mockito.any(JarOutputStream.class));
            Mockito.doAnswer(invocation -> {
                JarInputStream input = invocation.getArgument(0);
                JarEntry entry = input.getNextJarEntry();
                if (entry != null) {
                    throw new CorruptedBackupException("Expected omitted entry but got " + entry.getName());
                }
                return null;
            }).when(provider).verifyConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
            Mockito.doAnswer(invocation -> {
                JarInputStream input = invocation.getArgument(0);
                JarEntry entry = input.getNextJarEntry();
                if (entry != null) {
                    throw new CorruptedBackupException("Expected omitted entry but got " + entry.getName());
                }
                return null;
            }).when(provider).importConfiguration(Mockito.any(JarInputStream.class), Mockito.anyInt());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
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

    private Env newEnv(String name) throws IOException {
        Env env = new Env();
        Path dir = tempDir.resolve(name);
        Files.createDirectories(dir);
        env.exactHostPath = dir.resolve("sslexactexceptions");
        env.exactIpPath = dir.resolve("sslexactips");
        env.tempAclDir = dir.resolve("ssl-temp-exceptions");
        env.store = new HashMap<>();
        env.dataSource = Mockito.mock(DataSource.class);
        Mockito.when(env.dataSource.get(Mockito.any(Class.class)))
                .thenAnswer(inv -> env.store.get(inv.getArgument(0)));
        Mockito.when(env.dataSource.save((Object) Mockito.any())).thenAnswer(inv -> {
            Object entity = inv.getArgument(0);
            env.store.put(entity.getClass(), entity);
            return entity;
        });
        env.deviceService = Mockito.mock(DeviceService.class);
        Device laptop = device("device:laptop");
        Mockito.when(env.deviceService.getDeviceById("device:laptop")).thenReturn(laptop);
        Mockito.when(env.deviceService.getDevices(false)).thenReturn(List.of(laptop));
        env.squidWarningService = Mockito.mock(SquidWarningService.class);
        env.squidReloadingService = Mockito.mock(SquidReloadingService.class);
        env.centralDomainRuleService = Mockito.mock(CentralDomainRuleService.class);
        env.sslService = Mockito.mock(SslService.class);
        Mockito.when(env.sslService.isSslEnabled()).thenReturn(true);
        env.executorService = Mockito.mock(ScheduledExecutorService.class);
        Mockito.when(env.executorService.scheduleWithFixedDelay(Mockito.any(Runnable.class), Mockito.anyLong(),
                Mockito.anyLong(), Mockito.any(TimeUnit.class))).thenReturn(Mockito.mock(ScheduledFuture.class));
        env.clock = new TestClock(BASE, ZoneOffset.UTC);
        env.service = new SslExceptionService(env.dataSource, env.deviceService, env.squidWarningService,
                env.squidReloadingService, env.centralDomainRuleService, env.sslService, env.clock,
                env.executorService, env.exactHostPath.toString(), env.exactIpPath.toString(),
                env.tempAclDir.toString());
        return env;
    }

    private Device device(String id) {
        Device device = new Device();
        device.setId(id);
        device.setName(id);
        device.setEnabled(true);
        device.setSslEnabled(true);
        List<IpAddress> addresses = new ArrayList<>();
        addresses.add(Ip4Address.parse("192.168.1.50"));
        device.setIpAddresses(addresses);
        return device;
    }

    private static final class Env {
        private Map<Class<?>, Object> store;
        private DataSource dataSource;
        private DeviceService deviceService;
        private SquidWarningService squidWarningService;
        private SquidReloadingService squidReloadingService;
        private CentralDomainRuleService centralDomainRuleService;
        private SslService sslService;
        private ScheduledExecutorService executorService;
        private TestClock clock;
        private Path exactHostPath;
        private Path exactIpPath;
        private Path tempAclDir;
        private SslExceptionService service;
    }
}
