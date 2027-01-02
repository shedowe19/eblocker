package org.eblocker.server.http.backup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.EncryptedData;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.data.ssl.SslSuggestionDismissal;
import org.eblocker.server.common.data.ssl.SslTempException;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidReloadingService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.model.SslExactExceptionRequest;
import org.eblocker.server.http.model.SslExactExceptionResult;
import org.eblocker.server.http.model.SslTempExceptionRequest;
import org.eblocker.server.http.model.SslTempExceptionResult;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.SslExceptionService;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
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
import java.util.Comparator;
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
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SslExceptionsBackupProviderTest extends BackupProviderTestBase {
    private static final String PASSWORD = "synthetic-ssl-exceptions-password";
    private static final Instant BASE = Instant.ofEpochSecond(1_700_000_000L);

    @TempDir
    Path tempDir;

    private SslExceptionsBackupProvider provider;
    private CryptoService cryptoService;

    @BeforeEach
    void setUp() throws Exception {
        cryptoService = createCryptoService(PASSWORD);
        provider = new SslExceptionsBackupProvider(null, cryptoService);
    }

    @Test
    void roundTripPreservesAllStoresEncryptsHostsRegeneratesArtifactsAndKeepsUndo() throws Exception {
        Env source = newEnv("source", BASE);
        SslExactExceptionRequest exactRequest = new SslExactExceptionRequest();
        exactRequest.setHost("exact-a.example.com");
        exactRequest.setLabel("Bank");
        source.service.createExact(exactRequest, "admin-secret-ref");
        SslExactExceptionRequest ipRequest = new SslExactExceptionRequest();
        ipRequest.setHost("203.0.113.7");
        ipRequest.setLabel("IP Service");
        source.service.createExact(ipRequest, "admin-secret-ref");
        SslExactExceptionRequest deletedRequest = new SslExactExceptionRequest();
        deletedRequest.setHost("deleted.example.com");
        SslExactExceptionResult deleted = source.service.createExact(deletedRequest, "admin-secret-ref");
        source.service.deleteExact(deleted.getException().getId(), "admin-secret-ref");

        SslTempExceptionRequest allRequest = tempRequest("temp-all.example.com");
        allRequest.setDurationMinutes(15);
        source.service.createTemporary(allRequest, "admin-secret-ref");
        SslTempExceptionRequest devRequest = tempRequest("temp-dev.example.com", "device:laptop");
        devRequest.setDurationMinutes(5);
        source.service.createTemporary(devRequest, "admin-secret-ref");
        SslTempExceptionRequest revokedRequest = tempRequest("temp-revoked.example.com", "device:phone");
        revokedRequest.setDurationMinutes(10);
        SslTempExceptionResult revoked = source.service.createTemporary(revokedRequest, "admin-secret-ref");
        source.service.revokeTemporary(revoked.getException().getId(), "admin-secret-ref");
        source.service.dismissSuggestion("dismiss.example.com", "admin-secret-ref");
        source.service.dismissSuggestion("module:7", "admin-secret-ref");

        SslExceptionsBackupProvider sourceProvider = new SslExceptionsBackupProvider(source.service, cryptoService);
        byte[] archive = exportBackup(sourceProvider);
        Map<String, byte[]> entries = readEntries(archive);
        assertEquals(1, entries.size());
        assertTrue(entries.containsKey(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY));
        String raw = new String(entries.get(SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY),
                StandardCharsets.UTF_8);
        JsonNode root = new ObjectMapper().readTree(raw);
        assertEquals(SslExceptionsBackup.BACKUP_FORMAT, root.get("format").asText());
        assertEquals(SslExceptionsBackup.SCHEMA_VERSION, root.get("schemaVersion").asInt());
        for (String host : List.of("exact-a.example.com", "203.0.113.7", "deleted.example.com",
                "temp-all.example.com", "temp-dev.example.com", "temp-revoked.example.com", "dismiss.example.com")) {
            assertFalse(raw.contains(host), "Host must be encrypted in archive: " + host);
        }
        assertFalse(raw.contains("Bank"));
        assertFalse(raw.contains("device:laptop"));
        assertFalse(raw.contains("device:phone"));
        assertFalse(raw.contains("admin-secret-ref"));
        assertFalse(raw.contains("ssl_tmp_host"));
        assertFalse(raw.contains("sslexactexceptions"));

        Env target = newEnv("target", BASE);
        SslExactExceptionRequest oldExact = new SslExactExceptionRequest();
        oldExact.setHost("old.example.com");
        target.service.createExact(oldExact, "admin");
        SslTempExceptionRequest oldTemp = tempRequest("old-temp.example.com");
        target.service.createTemporary(oldTemp, "admin");
        target.service.dismissSuggestion("old-dismiss.example.com", "admin");
        Mockito.clearInvocations(target.squidReloadingService);

        SslExceptionsBackupProvider targetProvider = new SslExceptionsBackupProvider(target.service, cryptoService);
        verifyBackup(archive, targetProvider);
        assertTrue(targetProvider.getWarnings().isEmpty());
        assertEquals(List.of("old.example.com"),
                target.service.getExactExceptionsForBackup().stream().map(SslExactException::getHost)
                        .collect(Collectors.toList()));
        Mockito.verify(target.squidReloadingService, Mockito.never()).tellSquidToReloadConfig();

        importBackup(archive, targetProvider);
        assertTrue(targetProvider.getWarnings().isEmpty());

        List<SslExactException> exact = target.service.getExactExceptionsForBackup();
        assertEquals(2, exact.size());
        Map<String, SslExactException> exactByHost = exact.stream()
                .collect(Collectors.toMap(SslExactException::getHost, e -> e));
        assertEquals("Bank", exactByHost.get("exact-a.example.com").getLabel());
        assertEquals("admin-secret-ref", exactByHost.get("exact-a.example.com").getCreatedBy());
        assertTrue(exactByHost.get("203.0.113.7").isEnabled());
        assertFalse(exactByHost.containsKey("old.example.com"));

        List<SslTempException> temp = target.service.getTempExceptionsForBackup();
        assertEquals(3, temp.size());
        Map<String, SslTempException> tempByHost = temp.stream()
                .collect(Collectors.toMap(SslTempException::getHost, e -> e));
        assertEquals(SslTempException.Scope.ALL_DEVICES, tempByHost.get("temp-all.example.com").getScope());
        assertEquals(SslTempException.State.ACTIVE, tempByHost.get("temp-all.example.com").getState());
        assertEquals(SslTempException.Scope.DEVICES, tempByHost.get("temp-dev.example.com").getScope());
        assertEquals(List.of("device:laptop"), tempByHost.get("temp-dev.example.com").getDeviceIds());
        assertEquals(SslTempException.State.REVOKED, tempByHost.get("temp-revoked.example.com").getState());
        assertNotNull(tempByHost.get("temp-revoked.example.com").getRevokedAt());
        assertNotNull(tempByHost.get("temp-revoked.example.com").getCreatedAt());
        assertNotNull(tempByHost.get("temp-revoked.example.com").getExpiresAt());
        assertFalse(tempByHost.containsKey("old-temp.example.com"));

        List<SslSuggestionDismissal> dismissals = target.service.getDismissalsForBackup();
        assertEquals(2, dismissals.size());
        assertTrue(dismissals.stream().anyMatch(d -> "dismiss.example.com".equals(d.getKey())));
        assertTrue(dismissals.stream().anyMatch(d -> "module:7".equals(d.getKey())));
        assertFalse(dismissals.stream().anyMatch(d -> "old-dismiss.example.com".equals(d.getKey())));

        List<SslExceptionAuditEntry> audit = target.service.getAuditEntriesForBackup();
        assertEquals(10, audit.size());
        Map<String, SslExceptionAuditEntry> auditById = audit.stream()
                .collect(Collectors.toMap(SslExceptionAuditEntry::getId, e -> e));
        for (SslExceptionAuditEntry sourceEntry : source.service.getAuditEntriesForBackup()) {
            SslExceptionAuditEntry restored = auditById.get(sourceEntry.getId());
            assertNotNull(restored, sourceEntry.getId());
            assertEquals(sourceEntry.getAction(), restored.getAction());
            assertEquals(sourceEntry.getTargetId(), restored.getTargetId());
            assertEquals(sourceEntry.getHost(), restored.getHost());
            assertEquals(sourceEntry.getDeviceIds(), restored.getDeviceIds());
            assertEquals(sourceEntry.getCreatedAt(), restored.getCreatedAt());
            assertEquals(sourceEntry.getExpiresAt(), restored.getExpiresAt());
            assertEquals(sourceEntry.isUndone(), restored.isUndone());
            assertEquals(sourceEntry.getBefore() == null, restored.getBefore() == null);
        }
        SslExceptionAuditEntry revokeAudit = audit.stream()
                .filter(a -> SslExceptionService.ACTION_TEMP_REVOKE.equals(a.getAction()))
                .findFirst().orElseThrow();
        assertEquals("temp-revoked.example.com", revokeAudit.getBefore().get("host"));
        assertTrue(Files.readString(target.exactHostPath).contains("^exact-a\\.example\\.com$"));
        assertFalse(Files.readString(target.exactHostPath).contains("old\\.example\\.com"));
        assertTrue(Files.readString(target.exactIpPath).contains("203.0.113.7"));
        String tempInclude = Files.readString(target.tempAclDir.resolve("ssl-temp-exceptions.conf"));
        assertTrue(tempInclude.contains("ssl_tmp_host_1"));
        assertTrue(tempInclude.contains("ssl_tmp_host_2"));
        assertFalse(tempInclude.contains("ssl_tmp_host_3"));
        Mockito.verify(target.squidReloadingService, Mockito.atLeastOnce()).tellSquidToReloadConfig();

        String signatureAfterFirst = stateSignature(target.service);
        SslExceptionsBackupProvider repeatedProvider = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, repeatedProvider);
        assertTrue(repeatedProvider.getWarnings().isEmpty());
        assertEquals(signatureAfterFirst, stateSignature(target.service));

        // Restored audit still allows undo using the encrypted before snapshot.
        SslExceptionAuditEntry exactDeleteAudit = audit.stream()
                .filter(a -> SslExceptionService.ACTION_EXACT_DELETE.equals(a.getAction()))
                .findFirst().orElseThrow();
        target.service.undo(exactDeleteAudit.getId(), "admin");
        assertTrue(target.service.getExactExceptionsForBackup().stream()
                .anyMatch(e -> "deleted.example.com".equals(e.getHost())));
        target.service.undo(revokeAudit.getId(), "admin");
        assertEquals(SslTempException.State.ACTIVE, target.service.getTempExceptionsForBackup().stream()
                .filter(e -> "temp-revoked.example.com".equals(e.getHost())).findFirst().orElseThrow().getState());

        // Undo window is preserved: after 24h the remaining audit entry reports UNDO_CONFLICT.
        SslExceptionAuditEntry createAudit = audit.stream()
                .filter(a -> SslExceptionService.ACTION_EXACT_CREATE.equals(a.getAction()))
                .findFirst().orElseThrow();
        target.clock.setInstant(BASE.plus(Duration.ofHours(25)));
        ConflictException expired = assertThrows(ConflictException.class,
                () -> target.service.undo(createAudit.getId(), "admin"));
        assertEquals("UNDO_CONFLICT", expired.getMessage());
    }

    @Test
    void restoreCleansExpiredTempExceptionsAndArtifacts() throws Exception {
        Env source = newEnv("expired-source", BASE);
        SslTempExceptionRequest request = tempRequest("expired.example.com", "device:laptop");
        request.setDurationMinutes(5);
        source.service.createTemporary(request, "admin");
        SslExceptionsBackupProvider sourceProvider = new SslExceptionsBackupProvider(source.service, cryptoService);
        byte[] archive = exportBackup(sourceProvider);

        Env target = newEnv("expired-target", BASE.plus(Duration.ofMinutes(6)));
        SslExceptionsBackupProvider targetProvider = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, targetProvider);
        assertTrue(targetProvider.getWarnings().isEmpty());
        assertTrue(target.service.getOverview().getTempExceptions().isEmpty());
        List<SslTempException> stored = target.service.getTempExceptionsForBackup();
        assertEquals(1, stored.size());
        assertEquals(SslTempException.State.EXPIRED, stored.get(0).getState());
        String include = Files.readString(target.tempAclDir.resolve("ssl-temp-exceptions.conf"));
        assertFalse(include.contains("ssl_tmp_host"));
        Mockito.verify(target.squidReloadingService, Mockito.atLeastOnce()).tellSquidToReloadConfig();

        Env staleTarget = newEnv("stale-target", BASE.plus(Duration.ofHours(25)));
        SslExceptionsBackupProvider staleProvider = new SslExceptionsBackupProvider(staleTarget.service, cryptoService);
        importBackup(archive, staleProvider);
        assertTrue(staleProvider.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        assertTrue(staleTarget.service.getTempExceptionsForBackup().isEmpty());
        assertTrue(staleTarget.service.getOverview().getTempExceptions().isEmpty());
    }

    @Test
    void restoreClampsActiveCapsDurationsAndDropsInvalidEntriesWithWarning() throws Exception {
        Env target = newEnv("caps-target", BASE);
        SslExceptionsBackup backup = new SslExceptionsBackup();
        SslExceptionsBackup.ExactExceptionBackup invalidExact = exactDto("exact-bad", "https://bad.example.com", null);
        SslExceptionsBackup.ExactExceptionBackup validExact = exactDto("exact-ok", "valid.example.com", "Valid");
        SslExceptionsBackup.ExactExceptionBackup duplicateExact = exactDto("exact-dup", "valid.example.com", null);
        SslExceptionsBackup.ExactExceptionBackup longLabel = exactDto("exact-long", "long.example.com", "x".repeat(61));
        backup.setExactExceptions(List.of(invalidExact, validExact, duplicateExact, longLabel));

        List<SslExceptionsBackup.TempExceptionBackup> tempBackups = new ArrayList<>();
        Instant clampCreated = BASE.minus(Duration.ofMinutes(1));
        SslExceptionsBackup.TempExceptionBackup clamp = tempDto("tmp-clamp", "clamp.example.com",
                SslTempException.Scope.ALL_DEVICES, List.of(), clampCreated,
                clampCreated.plus(Duration.ofMinutes(999)), SslTempException.State.ACTIVE);
        tempBackups.add(clamp);
        for (int i = 0; i < 25; i++) {
            Instant created = BASE.minus(Duration.ofSeconds(30)).plusSeconds(i);
            tempBackups.add(tempDto("tmp-cap-" + i, "cap-" + i + ".example.com",
                    SslTempException.Scope.ALL_DEVICES, List.of(),
                    created, created.plus(Duration.ofMinutes(10)),
                    SslTempException.State.ACTIVE));
        }
        Instant dupCreated = BASE.minus(Duration.ofSeconds(1));
        tempBackups.add(tempDto("tmp-dup", "cap-0.example.com", SslTempException.Scope.ALL_DEVICES,
                List.of(), dupCreated, dupCreated.plus(Duration.ofMinutes(10)),
                SslTempException.State.ACTIVE));
        tempBackups.add(tempDto("tmp-ip", "203.0.113.9", SslTempException.Scope.ALL_DEVICES, List.of(),
                BASE, BASE.plus(Duration.ofMinutes(10)), SslTempException.State.ACTIVE));
        tempBackups.add(tempDto("tmp-invalid-device", "invalid-device.example.com",
                SslTempException.Scope.DEVICES, List.of("", "   "),
                BASE.minus(Duration.ofMinutes(2)), BASE.minus(Duration.ofMinutes(2)).plus(Duration.ofMinutes(10)),
                SslTempException.State.ACTIVE));
        SslExceptionsBackup.TempExceptionBackup badScope = tempDto("tmp-bad-scope", "bad-scope.example.com",
                SslTempException.Scope.ALL_DEVICES, List.of(), BASE, BASE.plus(Duration.ofMinutes(10)),
                SslTempException.State.ACTIVE);
        badScope.setScope("BOGUS");
        tempBackups.add(badScope);
        SslExceptionsBackup.TempExceptionBackup badState = tempDto("tmp-bad-state", "bad-state.example.com",
                SslTempException.Scope.ALL_DEVICES, List.of(), BASE, BASE.plus(Duration.ofMinutes(10)),
                SslTempException.State.ACTIVE);
        badState.setState("BROKEN");
        tempBackups.add(badState);
        backup.setTempExceptions(tempBackups);

        SslExceptionsBackup.DismissalBackup badDismissal = new SslExceptionsBackup.DismissalBackup();
        badDismissal.setKey("not a host");
        badDismissal.setDismissedAt(BASE);
        SslExceptionsBackup.DismissalBackup goodDismissal = new SslExceptionsBackup.DismissalBackup();
        goodDismissal.setKey("keep.example.com");
        goodDismissal.setDismissedAt(BASE);
        backup.setDismissals(List.of(badDismissal, goodDismissal));

        byte[] archive = archiveWith(backup, cryptoService);
        SslExceptionsBackupProvider targetProvider = new SslExceptionsBackupProvider(target.service, cryptoService);
        verifyBackup(archive, targetProvider);
        assertTrue(targetProvider.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        assertTrue(target.service.getExactExceptionsForBackup().isEmpty());

        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));

        List<SslExactException> exact = target.service.getExactExceptionsForBackup();
        assertEquals(1, exact.size());
        assertEquals("valid.example.com", exact.get(0).getHost());
        assertEquals("Valid", exact.get(0).getLabel());

        List<SslTempException> temp = target.service.getTempExceptionsForBackup();
        List<SslTempException> active = temp.stream()
                .filter(e -> e.getState() == SslTempException.State.ACTIVE)
                .collect(Collectors.toList());
        assertEquals(SslExceptionService.MAX_ACTIVE_TEMP, active.size());
        SslTempException clampRestored = active.stream()
                .filter(e -> "clamp.example.com".equals(e.getHost())).findFirst().orElseThrow();
        assertEquals(Duration.ofMinutes(SslExceptionService.MAX_DURATION_MINUTES),
                Duration.between(clampRestored.getCreatedAt(), clampRestored.getExpiresAt()));
        assertTrue(active.stream().noneMatch(e -> "cap-24.example.com".equals(e.getHost())));
        assertTrue(temp.stream().noneMatch(e -> "bad-scope.example.com".equals(e.getHost())));
        assertTrue(temp.stream().noneMatch(e -> "bad-state.example.com".equals(e.getHost())));
        assertTrue(temp.stream().noneMatch(e -> "invalid-device.example.com".equals(e.getHost())));
        assertTrue(temp.stream().noneMatch(e -> "203.0.113.9".equals(e.getHost())));

        List<SslSuggestionDismissal> dismissals = target.service.getDismissalsForBackup();
        assertEquals(1, dismissals.size());
        assertEquals("keep.example.com", dismissals.get(0).getKey());
    }

    @Test
    void restoreEnforcesInactiveRetentionButNotHostCapOnInactiveEntries() throws Exception {
        Env target = newEnv("retention-target", BASE);
        SslExceptionsBackup retention = new SslExceptionsBackup();
        List<SslExceptionsBackup.TempExceptionBackup> manySameHost = new ArrayList<>();
        for (int i = 0; i < 105; i++) {
            manySameHost.add(inactiveDto("tmp-retain-" + i, "retain.example.com", BASE.minusSeconds(i)));
        }
        retention.setTempExceptions(manySameHost);
        byte[] retentionArchive = archiveWith(retention, cryptoService);
        SslExceptionsBackupProvider retentionImporter = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(retentionArchive, retentionImporter);
        assertTrue(retentionImporter.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        List<SslTempException> retained = target.service.getTempExceptionsForBackup();
        assertEquals(SslExceptionService.MAX_INACTIVE_TEMP, retained.size());
        assertTrue(retained.stream().anyMatch(e -> "tmp-retain-99".equals(e.getId())));
        assertTrue(retained.stream().noneMatch(e -> "tmp-retain-100".equals(e.getId()) ||
                "tmp-retain-104".equals(e.getId())));

        Env hostTarget = newEnv("host-target", BASE);
        SslExceptionsBackup inactiveHosts = new SslExceptionsBackup();
        List<SslExceptionsBackup.TempExceptionBackup> manyHosts = new ArrayList<>();
        for (int i = 0; i < 70; i++) {
            manyHosts.add(inactiveDto("tmp-host-" + i, "host-" + i + ".example.com", BASE.minusSeconds(i)));
        }
        inactiveHosts.setTempExceptions(manyHosts);
        byte[] hostArchive = archiveWith(inactiveHosts, cryptoService);
        SslExceptionsBackupProvider hostImporter = new SslExceptionsBackupProvider(hostTarget.service, cryptoService);
        importBackup(hostArchive, hostImporter);
        assertTrue(hostImporter.getWarnings().isEmpty());
        List<SslTempException> hosts = hostTarget.service.getTempExceptionsForBackup();
        assertEquals(70, hosts.size());
        assertEquals(70, hosts.stream().map(SslTempException::getHost).distinct().count());
    }

    @Test
    void restoreKeepsLastFiftyAuditEntriesAndDropsForeignEntriesWithWarning() throws Exception {
        Env target = newEnv("audit-target", BASE);
        SslExceptionsBackup backup = new SslExceptionsBackup();
        SslExceptionAuditEntry oldEntry = auditEntity("audit-old", "EXACT_CREATE", "exact-old", "old.example.com",
                BASE.minus(Duration.ofHours(25)), BASE.minus(Duration.ofHours(1)));
        List<SslExceptionsBackup.AuditEntryBackup> entries = new ArrayList<>();
        entries.add(auditDto(oldEntry));
        for (int i = 0; i < 49; i++) {
            Instant created = BASE.minus(Duration.ofMinutes(2)).plusSeconds(i);
            entries.add(auditDto(auditEntity("audit-a-" + i, "EXACT_CREATE", "exact-a-" + i,
                    "a" + i + ".example.com", created, created.plus(Duration.ofHours(24)))));
        }
        SslExceptionsBackup.AuditEntryBackup foreign = auditDto(auditEntity("audit-foreign", "FOREIGN_ACTION",
                "x", "foreign.example.com", BASE, BASE.plus(Duration.ofHours(24))));
        entries.add(foreign);
        SslExceptionsBackup.AuditEntryBackup invalidHost = new SslExceptionsBackup.AuditEntryBackup();
        invalidHost.setId("audit-bad-host");
        invalidHost.setAction("EXACT_CREATE");
        invalidHost.setTargetId("exact-bad");
        invalidHost.setHost("https://bad.example.com");
        invalidHost.setCreatedAt(BASE);
        invalidHost.setExpiresAt(BASE.plus(Duration.ofHours(24)));
        entries.add(invalidHost);
        backup.setAuditEntries(entries);
        byte[] archive = archiveWith(backup, cryptoService);
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        List<SslExceptionAuditEntry> audit = target.service.getAuditEntriesForBackup();
        assertEquals(50, audit.size());
        assertTrue(audit.stream().anyMatch(e -> "audit-old".equals(e.getId())));
        assertTrue(audit.stream().noneMatch(e -> "audit-foreign".equals(e.getId())));
        assertTrue(audit.stream().noneMatch(e -> "audit-bad-host".equals(e.getId())));
        ConflictException expired = assertThrows(ConflictException.class,
                () -> target.service.undo("audit-old", "admin"));
        assertEquals("UNDO_CONFLICT", expired.getMessage());

        Env newerTarget = newEnv("audit-newer-target", BASE);
        SslExceptionsBackup newer = new SslExceptionsBackup();
        List<SslExceptionsBackup.AuditEntryBackup> sixty = new ArrayList<>();
        sixty.add(auditDto(oldEntry));
        for (int i = 0; i < 60; i++) {
            Instant created = BASE.minus(Duration.ofMinutes(2)).plusSeconds(i + 1);
            sixty.add(auditDto(auditEntity("audit-n-" + i, "EXACT_CREATE", "exact-n-" + i,
                    "n" + i + ".example.com", created, created.plus(Duration.ofHours(24)))));
        }
        newer.setAuditEntries(sixty);
        SslExceptionsBackupProvider newerImporter = new SslExceptionsBackupProvider(newerTarget.service, cryptoService);
        importBackup(archiveWith(newer, cryptoService), newerImporter);
        List<SslExceptionAuditEntry> newest = newerTarget.service.getAuditEntriesForBackup();
        assertEquals(SslExceptionService.MAX_AUDIT_ENTRIES, newest.size());
        assertTrue(newest.stream().noneMatch(e -> "audit-old".equals(e.getId())));
        assertTrue(newest.stream().anyMatch(e -> "audit-n-59".equals(e.getId())));
        assertTrue(newest.stream().noneMatch(e -> "audit-n-0".equals(e.getId())));
    }

    @Test
    void noPasswordImportWarnsAndLeavesExistingStateUntouched() throws Exception {
        Env source = newEnv("nopw-source", BASE);
        SslExactExceptionRequest request = new SslExactExceptionRequest();
        request.setHost("existing.example.com");
        source.service.createExact(request, "admin");
        byte[] archive = exportBackup(new SslExceptionsBackupProvider(source.service, cryptoService));

        Env target = newEnv("nopw-target", BASE);
        SslExactExceptionRequest targetRequest = new SslExactExceptionRequest();
        targetRequest.setHost("keep-me.example.com");
        target.service.createExact(targetRequest, "admin");
        Mockito.clearInvocations(target.squidReloadingService);
        SslExceptionsBackupProvider noPassword = new SslExceptionsBackupProvider(target.service, null);
        verifyBackup(archive, noPassword);
        assertEquals(List.of(new BackupWarning(BackupWarning.Id.NO_PASSWORD_SSL_EXCEPTIONS_NOT_IMPORTED)),
                noPassword.getWarnings());
        SslExceptionsBackupProvider noPasswordImport = new SslExceptionsBackupProvider(target.service, null);
        importBackup(archive, noPasswordImport);
        assertEquals(List.of(new BackupWarning(BackupWarning.Id.NO_PASSWORD_SSL_EXCEPTIONS_NOT_IMPORTED)),
                noPasswordImport.getWarnings());
        assertEquals(List.of("keep-me.example.com"),
                target.service.getExactExceptionsForBackup().stream().map(SslExactException::getHost)
                        .collect(Collectors.toList()));
        Mockito.verify(target.squidReloadingService, Mockito.never()).tellSquidToReloadConfig();

        assertThrows(EncryptionUnavailableException.class,
                () -> exportBackup(new SslExceptionsBackupProvider(source.service, null)));
    }

    @Test
    void wrongPasswordFailsWithoutMutatingTarget() throws Exception {
        Env source = newEnv("wrongpw-source", BASE);
        SslExactExceptionRequest request = new SslExactExceptionRequest();
        request.setHost("private-host.example.com");
        source.service.createExact(request, "admin");
        byte[] archive = exportBackup(new SslExceptionsBackupProvider(source.service, cryptoService));

        Env target = newEnv("wrongpw-target", BASE);
        SslExceptionsBackupProvider wrong = new SslExceptionsBackupProvider(target.service,
                createCryptoService("wrong-password"));
        assertThrows(EblockerException.class, () -> importBackup(archive, wrong));
        assertTrue(target.service.getExactExceptionsForBackup().isEmpty());
        Mockito.verify(target.squidReloadingService, Mockito.never()).tellSquidToReloadConfig();

        CryptoService failingCrypto = Mockito.mock(CryptoService.class);
        Mockito.when(failingCrypto.decrypt(Mockito.any(EncryptedData.class)))
                .thenThrow(new CryptoException("synthetic decryption failure"));
        SslExceptionsBackupProvider cryptoFailure = new SslExceptionsBackupProvider(target.service, failingCrypto);
        assertThrows(DecryptionFailedException.class, () -> importBackup(archive, cryptoFailure));
        assertTrue(target.service.getExactExceptionsForBackup().isEmpty());
        Mockito.verify(target.squidReloadingService, Mockito.never()).tellSquidToReloadConfig();
    }

    @Test
    void olderArchiveWithoutEntryLeavesExistingStateUntouched() throws Exception {
        Env target = newEnv("noentry-target", BASE);
        SslExactExceptionRequest request = new SslExactExceptionRequest();
        request.setHost("untouched.example.com");
        target.service.createExact(request, "admin");
        SslTempExceptionRequest temp = tempRequest("untouched-temp.example.com");
        target.service.createTemporary(temp, "admin");
        Mockito.clearInvocations(target.squidReloadingService);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new JarEntry("eblocker-config/network.json"));
            jar.write("{}".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        byte[] archive = out.toByteArray();
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            in.getNextJarEntry();
            in.readAllBytes();
            importer.verifyConfiguration(in, 42);
            importer.importConfiguration(in, 42);
        }
        assertTrue(importer.getWarnings().isEmpty());
        assertEquals(List.of("untouched.example.com"),
                target.service.getExactExceptionsForBackup().stream().map(SslExactException::getHost)
                        .collect(Collectors.toList()));
        assertEquals(1, target.service.getTempExceptionsForBackup().size());
        Mockito.verify(target.squidReloadingService, Mockito.never()).tellSquidToReloadConfig();

        SslExceptionsBackup legacyDefaults = new SslExceptionsBackup();
        legacyDefaults.setFormat(null);
        legacyDefaults.setSchemaVersion(null);
        legacyDefaults.setExactExceptions(null);
        legacyDefaults.setTempExceptions(null);
        legacyDefaults.setDismissals(null);
        legacyDefaults.setAuditEntries(null);
        byte[] defaultsArchive = archiveWith(legacyDefaults, cryptoService);
        SslExceptionsBackupProvider defaultsImporter = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(defaultsArchive, defaultsImporter);
        assertTrue(defaultsImporter.getWarnings().isEmpty());
        assertTrue(target.service.getExactExceptionsForBackup().isEmpty());
        assertTrue(target.service.getTempExceptionsForBackup().isEmpty());
    }

    @Test
    void unknownFormatIsRejectedBeforeMutation() throws Exception {
        Env target = newEnv("format-target", BASE);
        SslExactExceptionRequest request = new SslExactExceptionRequest();
        request.setHost("keep.example.com");
        target.service.createExact(request, "admin");
        SslExceptionsBackup backup = new SslExceptionsBackup();
        backup.setFormat("other-format");
        byte[] archive = archiveWith(backup, cryptoService);
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        assertThrows(UnsupportedBackupFormatException.class, () -> verifyBackup(archive, importer));
        assertThrows(UnsupportedBackupFormatException.class, () -> importBackup(archive, importer));
        assertEquals(1, target.service.getExactExceptionsForBackup().size());
    }

    @Test
    void futureTimestampsCannotExtendTempLifetimeOrUndoWindow() throws Exception {
        Env target = newEnv("future-target", BASE);
        SslExceptionsBackup backup = new SslExceptionsBackup();
        SslExceptionsBackup.ExactExceptionBackup oldExact = exactDto("exact-old", "old-target.example.com", null);
        oldExact.setCreatedAt(BASE.minus(Duration.ofHours(25)));
        backup.setExactExceptions(List.of(oldExact));

        List<SslExceptionsBackup.TempExceptionBackup> temps = new ArrayList<>();
        Instant farFuture = BASE.plus(Duration.ofDays(365));
        temps.add(tempDto("tmp-future", "future.example.com", SslTempException.Scope.ALL_DEVICES, List.of(),
                farFuture, farFuture.plus(Duration.ofMinutes(60)), SslTempException.State.ACTIVE));
        temps.add(tempDto("tmp-future-expiry", "future-expiry.example.com", SslTempException.Scope.ALL_DEVICES,
                List.of(), null, farFuture, SslTempException.State.ACTIVE));
        temps.add(tempDto("tmp-old-active", "old-active.example.com", SslTempException.Scope.ALL_DEVICES,
                List.of(), BASE.minus(Duration.ofDays(2)), farFuture, SslTempException.State.ACTIVE));
        SslExceptionsBackup.TempExceptionBackup revokedFuture = tempDto("tmp-revoked-future",
                "revoked-future.example.com", SslTempException.Scope.ALL_DEVICES, List.of(),
                BASE.minus(Duration.ofMinutes(10)), BASE.plus(Duration.ofMinutes(10)),
                SslTempException.State.REVOKED);
        revokedFuture.setRevokedAt(farFuture);
        temps.add(revokedFuture);
        backup.setTempExceptions(temps);

        SslExceptionsBackup.AuditEntryBackup forgedAudit = new SslExceptionsBackup.AuditEntryBackup();
        forgedAudit.setId("audit-old-forged");
        forgedAudit.setAction(SslExceptionService.ACTION_EXACT_CREATE);
        forgedAudit.setTargetId("exact-old");
        forgedAudit.setHost("old-target.example.com");
        forgedAudit.setCreatedAt(BASE.minus(Duration.ofHours(25)));
        forgedAudit.setExpiresAt(farFuture);
        backup.setAuditEntries(List.of(forgedAudit));

        byte[] archive = archiveWith(backup, cryptoService);
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));

        List<SslTempException> temp = target.service.getTempExceptionsForBackup();
        Map<String, SslTempException> byHost = temp.stream()
                .collect(Collectors.toMap(SslTempException::getHost, e -> e));
        assertFalse(byHost.containsKey("old-active.example.com"));
        SslTempException future = byHost.get("future.example.com");
        assertNotNull(future);
        assertEquals(SslTempException.State.ACTIVE, future.getState());
        assertFalse(future.getCreatedAt().isAfter(BASE));
        assertFalse(future.getExpiresAt().isAfter(BASE.plus(Duration.ofMinutes(60))));
        SslTempException futureExpiry = byHost.get("future-expiry.example.com");
        assertNotNull(futureExpiry);
        assertEquals(SslTempException.State.ACTIVE, futureExpiry.getState());
        assertFalse(futureExpiry.getExpiresAt().isAfter(BASE.plus(Duration.ofMinutes(60))));
        SslTempException revoked = byHost.get("revoked-future.example.com");
        assertNotNull(revoked);
        assertEquals(SslTempException.State.REVOKED, revoked.getState());
        assertFalse(revoked.getRevokedAt().isAfter(BASE));

        List<SslExceptionAuditEntry> audit = target.service.getAuditEntriesForBackup();
        assertEquals(1, audit.size());
        assertFalse(audit.get(0).getExpiresAt().isAfter(
                audit.get(0).getCreatedAt().plus(SslExceptionService.UNDO_WINDOW)));
        ConflictException undo = assertThrows(ConflictException.class,
                () -> target.service.undo("audit-old-forged", "admin"));
        assertEquals("UNDO_CONFLICT", undo.getMessage());
        assertEquals(1, target.service.getExactExceptionsForBackup().size());
    }

    @Test
    void freshLiveStatesRoundTripWithoutPartialWarning() throws Exception {
        Env source = newEnv("valid-live-source", BASE);
        for (int i = 0; i < 65; i++) {
            SslTempExceptionRequest request = tempRequest("inactive-" + i + ".example.com");
            request.setDurationMinutes(10);
            SslTempExceptionResult created = source.service.createTemporary(request, "admin");
            source.service.revokeTemporary(created.getException().getId(), "admin");
        }
        for (int i = 0; i < SslExceptionService.MAX_ACTIVE_TEMP; i++) {
            SslTempExceptionRequest active = tempRequest("active-" + i + ".example.com");
            active.setDurationMinutes(30);
            source.service.createTemporary(active, "admin");
        }
        byte[] archive = exportBackup(new SslExceptionsBackupProvider(source.service, cryptoService));
        Env target = newEnv("valid-live-target", BASE);
        SslExceptionsBackupProvider verifier = new SslExceptionsBackupProvider(target.service, cryptoService);
        verifyBackup(archive, verifier);
        assertTrue(verifier.getWarnings().isEmpty());
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().isEmpty());
        List<SslTempException> restored = target.service.getTempExceptionsForBackup();
        assertEquals(SslExceptionService.MAX_ACTIVE_TEMP + 65, restored.size());
        assertEquals(SslExceptionService.MAX_ACTIVE_TEMP + 65,
                restored.stream().map(SslTempException::getHost).distinct().count());

        Env missingDeviceSource = newEnv("missing-device-source", BASE);
        SslTempExceptionRequest deviceTemp = tempRequest("missing-device.example.com", "device:laptop");
        missingDeviceSource.service.createTemporary(deviceTemp, "admin");
        Mockito.when(missingDeviceSource.deviceService.getDeviceById("device:laptop")).thenReturn(null);
        byte[] missingArchive = exportBackup(
                new SslExceptionsBackupProvider(missingDeviceSource.service, cryptoService));
        Env missingDeviceTarget = newEnv("missing-device-target", BASE);
        SslExceptionsBackupProvider missingVerifier =
                new SslExceptionsBackupProvider(missingDeviceTarget.service, cryptoService);
        verifyBackup(missingArchive, missingVerifier);
        assertTrue(missingVerifier.getWarnings().isEmpty());
        SslExceptionsBackupProvider missingImporter =
                new SslExceptionsBackupProvider(missingDeviceTarget.service, cryptoService);
        importBackup(missingArchive, missingImporter);
        assertTrue(missingImporter.getWarnings().isEmpty());
        List<SslTempException> missingRestored = missingDeviceTarget.service.getTempExceptionsForBackup();
        assertEquals(1, missingRestored.size());
        assertEquals("missing-device.example.com", missingRestored.get(0).getHost());
        assertEquals(List.of("device:laptop"), missingRestored.get(0).getDeviceIds());
    }

    @Test
    void malformedBeforeScalarTypesAreDroppedWithWarningAndUndoNeverThrowsClassCast() throws Exception {
        Env target = newEnv("before-target", BASE);
        SslExceptionsBackup backup = new SslExceptionsBackup();
        List<SslExceptionsBackup.AuditEntryBackup> entries = new ArrayList<>();

        Map<String, Object> badId = new LinkedHashMap<>();
        badId.put("id", 123);
        badId.put("host", "bad-id.example.com");
        badId.put("enabled", true);
        entries.add(auditDtoWithBefore("audit-bad-id", "EXACT_DELETE", "exact-bad-id", "bad-id.example.com", badId));

        Map<String, Object> longLabel = new LinkedHashMap<>();
        longLabel.put("id", "exact-bad-label");
        longLabel.put("host", "bad-label.example.com");
        longLabel.put("enabled", true);
        longLabel.put("label", "x".repeat(61));
        entries.add(auditDtoWithBefore("audit-bad-label", "EXACT_DELETE", "exact-bad-label",
                "bad-label.example.com", longLabel));

        Map<String, Object> mismatchedId = new LinkedHashMap<>();
        mismatchedId.put("id", "other-id");
        mismatchedId.put("host", "bad-mismatch.example.com");
        mismatchedId.put("enabled", true);
        entries.add(auditDtoWithBefore("audit-bad-mismatch", "EXACT_DELETE", "exact-bad-mismatch",
                "bad-mismatch.example.com", mismatchedId));

        Map<String, Object> badDismissAt = new LinkedHashMap<>();
        badDismissAt.put("key", "dismiss.example.com");
        badDismissAt.put("dismissedAt", "not-a-timestamp");
        SslExceptionsBackup.AuditEntryBackup dismiss = auditDtoWithBefore("audit-bad-dismiss", "UNDISMISS",
                "dismiss.example.com", "dismiss.example.com", badDismissAt);
        entries.add(dismiss);
        backup.setAuditEntries(entries);

        byte[] archive = archiveWith(backup, cryptoService);
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        assertTrue(target.service.getAuditEntriesForBackup().isEmpty());
        assertThrows(NotFoundException.class, () -> target.service.undo("audit-bad-id", "admin"));
        assertTrue(target.service.getExactExceptionsForBackup().isEmpty());
    }

    @Test
    void oversizedAuditIdAndTargetIdAreDroppedWithWarningOnVerifyAndImport() throws Exception {
        Env target = newEnv("audit-bounds-target", BASE);
        SslExactExceptionRequest existing = new SslExactExceptionRequest();
        existing.setHost("existing.example.com");
        target.service.createExact(existing, "admin");
        String stateBeforeVerify = stateSignature(target.service);

        Instant created = BASE.minus(Duration.ofMinutes(5));
        Instant expires = created.plus(Duration.ofHours(24));
        SslExceptionsBackup backup = new SslExceptionsBackup();
        backup.setExactExceptions(List.of(exactDto("exact-valid", "valid.example.com", null)));
        List<SslExceptionsBackup.AuditEntryBackup> entries = new ArrayList<>();
        entries.add(auditDto(auditEntity("audit-valid-before", "EXACT_CREATE", "exact-valid-before",
                "before.example.com", created, expires)));
        entries.add(auditDto(auditEntity("i".repeat(SslExceptionService.MAX_ID_LENGTH + 1),
                "EXACT_CREATE", "exact-overlong-id", "overlong-id.example.com", created, expires)));
        entries.add(auditDto(auditEntity("audit-overlong-target", "EXACT_CREATE", "t".repeat(301),
                "overlong-target.example.com", created, expires)));
        SslExceptionAuditEntry longActor = auditEntity("audit-long-actor", "EXACT_CREATE",
                "exact-long-actor", "long-actor.example.com", created, expires);
        longActor.setActorRef("a".repeat(SslExceptionService.MAX_TEXT_LENGTH + 1));
        entries.add(auditDto(longActor));
        entries.add(auditDto(auditEntity("audit-strict-target", "EXACT_CREATE",
                "x".repeat(SslExceptionService.MAX_ID_LENGTH + 1), "strict-target.example.com", created, expires)));
        entries.add(auditDto(auditEntity("audit-overlong-target", "EXACT_CREATE",
                "exact-replacement", "replacement.example.com", created, expires)));
        entries.add(auditDto(auditEntity("b".repeat(SslExceptionService.MAX_ID_LENGTH), "EXACT_CREATE",
                "e".repeat(SslExceptionService.MAX_ID_LENGTH), "boundary.example.com", created, expires)));
        entries.add(auditDto(auditEntity("audit-valid-after", "EXACT_CREATE", "exact-valid-after",
                "after.example.com", created, expires)));
        backup.setAuditEntries(entries);
        byte[] archive = archiveWith(backup, cryptoService);

        SslExceptionsBackupProvider verifier = new SslExceptionsBackupProvider(target.service, cryptoService);
        verifyBackup(archive, verifier);
        assertTrue(verifier.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        assertEquals(stateBeforeVerify, stateSignature(target.service));

        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        List<SslExactException> exact = target.service.getExactExceptionsForBackup();
        assertEquals(1, exact.size());
        assertEquals("valid.example.com", exact.get(0).getHost());
        List<SslExceptionAuditEntry> audit = target.service.getAuditEntriesForBackup();
        assertEquals(4, audit.size());
        List<String> ids = audit.stream().map(SslExceptionAuditEntry::getId).collect(Collectors.toList());
        assertTrue(ids.contains("audit-valid-before"));
        assertTrue(ids.contains("audit-overlong-target"));
        assertTrue(ids.contains("audit-valid-after"));
        assertTrue(ids.contains("b".repeat(SslExceptionService.MAX_ID_LENGTH)));
        assertTrue(ids.stream().noneMatch(id -> id.length() > SslExceptionService.MAX_ID_LENGTH));
        assertTrue(audit.stream().allMatch(e -> e.getTargetId().length() <= 300));
        SslExceptionAuditEntry replacement = audit.stream()
                .filter(e -> "audit-overlong-target".equals(e.getId())).findFirst().orElseThrow();
        assertEquals("exact-replacement", replacement.getTargetId());
        assertEquals("replacement.example.com", replacement.getHost());
        assertTrue(audit.stream().noneMatch(e -> "overlong-id.example.com".equals(e.getHost())));
        assertTrue(audit.stream().noneMatch(e -> "overlong-target.example.com".equals(e.getHost())));
        assertTrue(audit.stream().noneMatch(e -> "long-actor.example.com".equals(e.getHost())));
        assertTrue(audit.stream().noneMatch(e -> "strict-target.example.com".equals(e.getHost())));
        assertTrue(audit.stream().noneMatch(e -> e.getActorRef() != null
                && e.getActorRef().length() > SslExceptionService.MAX_TEXT_LENGTH));
    }

    @Test
    void boundedCollectionsAndTextLengthsAreEnforcedWithWarning() throws Exception {
        Env target = newEnv("bounds-target", BASE);
        SslExceptionsBackup backup = new SslExceptionsBackup();
        List<SslExceptionsBackup.ExactExceptionBackup> exact = new ArrayList<>();
        for (int i = 0; i < SslExceptionService.MAX_EXACT_EXCEPTIONS + 3; i++) {
            exact.add(exactDto("exact-" + i, "exact" + i + ".example.com", null));
        }
        SslExceptionsBackup.ExactExceptionBackup longId = exactDto("x".repeat(SslExceptionService.MAX_ID_LENGTH + 1),
                "long-id.example.com", null);
        SslExceptionsBackup.ExactExceptionBackup longCreatedBy = exactDto("exact-creator", "creator.example.com", null);
        longCreatedBy.setCreatedBy("c".repeat(SslExceptionService.MAX_TEXT_LENGTH + 1));
        SslExceptionsBackup.ExactExceptionBackup longInput = exactDto("exact-label", "label.example.com",
                "l".repeat(SslExceptionService.MAX_LABEL_LENGTH + 1));
        exact.add(longId);
        exact.add(longCreatedBy);
        exact.add(longInput);
        backup.setExactExceptions(exact);

        List<SslExceptionsBackup.DismissalBackup> dismissals = new ArrayList<>();
        for (int i = 0; i < SslExceptionService.MAX_DISMISSALS + 3; i++) {
            SslExceptionsBackup.DismissalBackup dismissal = new SslExceptionsBackup.DismissalBackup();
            dismissal.setKey("dismiss" + i + ".example.com");
            dismissal.setDismissedAt(BASE);
            dismissals.add(dismissal);
        }
        backup.setDismissals(dismissals);

        SslExceptionsBackup.TempExceptionBackup longSource = tempDto("tmp-long-source", "source.example.com",
                SslTempException.Scope.ALL_DEVICES, List.of(), BASE.minus(Duration.ofMinutes(1)),
                BASE.plus(Duration.ofMinutes(5)), SslTempException.State.ACTIVE);
        longSource.setSource("s".repeat(SslExceptionService.MAX_TEXT_LENGTH + 1));
        SslExceptionsBackup.TempExceptionBackup filteredDevice = tempDto("tmp-filtered-device",
                "filtered.example.com", SslTempException.Scope.DEVICES,
                List.of("device:laptop", "d".repeat(SslExceptionService.MAX_ID_LENGTH + 1)),
                BASE.minus(Duration.ofMinutes(1)), BASE.plus(Duration.ofMinutes(5)), SslTempException.State.ACTIVE);
        backup.setTempExceptions(List.of(longSource, filteredDevice));

        byte[] archive = archiveWith(backup, cryptoService);
        SslExceptionsBackupProvider importer = new SslExceptionsBackupProvider(target.service, cryptoService);
        importBackup(archive, importer);
        assertTrue(importer.getWarnings().contains(
                new BackupWarning(BackupWarning.Id.SSL_EXCEPTIONS_PARTIALLY_IMPORTED)));
        assertEquals(SslExceptionService.MAX_EXACT_EXCEPTIONS, target.service.getExactExceptionsForBackup().size());
        assertEquals(SslExceptionService.MAX_DISMISSALS, target.service.getDismissalsForBackup().size());
        List<SslTempException> temp = target.service.getTempExceptionsForBackup();
        assertEquals(1, temp.size());
        assertEquals("filtered.example.com", temp.get(0).getHost());
        assertEquals(List.of("device:laptop"), temp.get(0).getDeviceIds());
    }

    @Test
    void unsupportedFutureOrInvalidSchemaVersionIsRejectedBeforeMutation() throws Exception {
        Env target = newEnv("schema-target", BASE);
        SslExactExceptionRequest keep = new SslExactExceptionRequest();
        keep.setHost("keep.example.com");
        target.service.createExact(keep, "admin");
        SslExceptionsBackup future = new SslExceptionsBackup();
        future.setSchemaVersion(SslExceptionsBackup.SCHEMA_VERSION + 1);
        byte[] futureArchive = archiveWith(future, cryptoService);
        SslExceptionsBackupProvider futureImporter = new SslExceptionsBackupProvider(target.service, cryptoService);
        assertThrows(UnsupportedBackupFormatException.class, () -> verifyBackup(futureArchive, futureImporter));
        assertThrows(UnsupportedBackupFormatException.class, () -> importBackup(futureArchive, futureImporter));

        SslExceptionsBackup negative = new SslExceptionsBackup();
        negative.setSchemaVersion(-1);
        byte[] negativeArchive = archiveWith(negative, cryptoService);
        SslExceptionsBackupProvider negativeImporter = new SslExceptionsBackupProvider(target.service, cryptoService);
        assertThrows(CorruptedBackupException.class, () -> importBackup(negativeArchive, negativeImporter));
        assertEquals(List.of("keep.example.com"),
                target.service.getExactExceptionsForBackup().stream().map(SslExactException::getHost)
                        .collect(Collectors.toList()));
    }

    private SslExceptionsBackup.AuditEntryBackup auditDtoWithBefore(String id, String action, String targetId,
                                                                     String host, Map<String, Object> before) {
        SslExceptionsBackup.AuditEntryBackup dto = new SslExceptionsBackup.AuditEntryBackup();
        dto.setId(id);
        dto.setAction(action);
        dto.setTargetId(targetId);
        dto.setHost(host);
        dto.setCreatedAt(BASE.minus(Duration.ofMinutes(1)));
        dto.setExpiresAt(BASE.plus(Duration.ofHours(23)));
        dto.setBefore(before);
        return dto;
    }

    private Env newEnv(String name, Instant start) throws IOException {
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
        Device laptop = device("device:laptop", "Laptop");
        Device phone = device("device:phone", "Phone");
        Mockito.when(env.deviceService.getDeviceById("device:laptop")).thenReturn(laptop);
        Mockito.when(env.deviceService.getDeviceById("device:phone")).thenReturn(phone);
        Mockito.when(env.deviceService.getDevices(false)).thenReturn(List.of(laptop, phone));
        env.squidWarningService = Mockito.mock(SquidWarningService.class);
        env.squidReloadingService = Mockito.mock(SquidReloadingService.class);
        env.centralDomainRuleService = Mockito.mock(CentralDomainRuleService.class);
        env.sslService = Mockito.mock(SslService.class);
        Mockito.when(env.sslService.isSslEnabled()).thenReturn(true);
        env.executorService = Mockito.mock(ScheduledExecutorService.class);
        Mockito.when(env.executorService.scheduleWithFixedDelay(Mockito.any(Runnable.class), Mockito.anyLong(),
                Mockito.anyLong(), Mockito.any(TimeUnit.class))).thenReturn(Mockito.mock(ScheduledFuture.class));
        env.clock = new TestClock(start, ZoneOffset.UTC);
        env.service = new SslExceptionService(env.dataSource, env.deviceService, env.squidWarningService,
                env.squidReloadingService, env.centralDomainRuleService, env.sslService, env.clock,
                env.executorService, env.exactHostPath.toString(), env.exactIpPath.toString(),
                env.tempAclDir.toString());
        return env;
    }

    private Device device(String id, String name) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        device.setEnabled(true);
        device.setSslEnabled(true);
        device.setSslRecordErrorsEnabled(true);
        List<IpAddress> addresses = new ArrayList<>();
        addresses.add(Ip4Address.parse("192.168.1.50"));
        device.setIpAddresses(addresses);
        return device;
    }

    private SslTempExceptionRequest tempRequest(String host, String... deviceIds) {
        SslTempExceptionRequest request = new SslTempExceptionRequest();
        request.setHost(host);
        if (deviceIds.length > 0) {
            request.setDeviceIds(List.of(deviceIds));
        }
        return request;
    }

    private SslExceptionsBackup.ExactExceptionBackup exactDto(String id, String host, String label) {
        SslExceptionsBackup.ExactExceptionBackup dto = new SslExceptionsBackup.ExactExceptionBackup();
        dto.setId(id);
        dto.setHost(host);
        dto.setLabel(label);
        dto.setCreatedAt(BASE);
        dto.setEnabled(true);
        return dto;
    }

    private SslExceptionsBackup.TempExceptionBackup tempDto(String id, String host, SslTempException.Scope scope,
                                                             List<String> deviceIds, Instant createdAt,
                                                             Instant expiresAt, SslTempException.State state) {
        SslExceptionsBackup.TempExceptionBackup dto = new SslExceptionsBackup.TempExceptionBackup();
        dto.setId(id);
        dto.setHost(host);
        dto.setScope(scope == null ? null : scope.name());
        dto.setDeviceIds(deviceIds);
        dto.setCreatedAt(createdAt);
        dto.setExpiresAt(expiresAt);
        dto.setState(state == null ? null : state.name());
        return dto;
    }

    private SslExceptionsBackup.TempExceptionBackup inactiveDto(String id, String host, Instant revokedAt) {
        SslExceptionsBackup.TempExceptionBackup dto = tempDto(id, host, SslTempException.Scope.ALL_DEVICES,
                List.of(), BASE.minus(Duration.ofHours(2)), BASE.minus(Duration.ofHours(2)).plus(Duration.ofMinutes(10)),
                SslTempException.State.REVOKED);
        dto.setRevokedAt(revokedAt);
        return dto;
    }

    private SslExceptionAuditEntry auditEntity(String id, String action, String targetId, String host,
                                               Instant createdAt, Instant expiresAt) {
        SslExceptionAuditEntry entry = new SslExceptionAuditEntry();
        entry.setId(id);
        entry.setAction(action);
        entry.setTargetId(targetId);
        entry.setHost(host);
        entry.setDeviceIds(new ArrayList<>());
        entry.setCreatedAt(createdAt);
        entry.setActorRef("admin");
        entry.setExpiresAt(expiresAt);
        return entry;
    }

    private SslExceptionsBackup.AuditEntryBackup auditDto(SslExceptionAuditEntry entry) {
        SslExceptionsBackup.AuditEntryBackup dto = new SslExceptionsBackup.AuditEntryBackup();
        dto.setId(entry.getId());
        dto.setAction(entry.getAction());
        dto.setTargetId(entry.getTargetId());
        dto.setHost(entry.getHost());
        dto.setDeviceIds(entry.getDeviceIds());
        dto.setCreatedAt(entry.getCreatedAt());
        dto.setActorRef(entry.getActorRef());
        dto.setBefore(entry.getBefore());
        dto.setUndone(entry.isUndone());
        dto.setUndoneAt(entry.getUndoneAt());
        dto.setExpiresAt(entry.getExpiresAt());
        return dto;
    }

    private byte[] archiveWith(SslExceptionsBackup backup, CryptoService crypto) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            BackupProvider.writeNextEntry(jar, SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY,
                    new BackupSerializer(crypto).objectMapper.writeValueAsBytes(backup));
        }
        return out.toByteArray();
    }

    private Map<String, byte[]> readEntries(byte[] archive) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            JarEntry entry;
            while ((entry = in.getNextJarEntry()) != null) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }

    private String stateSignature(SslExceptionService service) {
        StringBuilder sb = new StringBuilder();
        List<SslExactException> exact = new ArrayList<>(service.getExactExceptionsForBackup());
        exact.sort(Comparator.comparing(SslExactException::getId, Comparator.nullsFirst(String::compareTo)));
        for (SslExactException e : exact) {
            sb.append("E|").append(e.getId()).append('|').append(e.getHost()).append('|')
                    .append(e.getLabel()).append('|').append(e.getCreatedAt()).append('|')
                    .append(e.isEnabled()).append('|').append(e.getAuditId()).append('|')
                    .append(e.getCreatedBy()).append('\n');
        }
        List<SslTempException> temp = new ArrayList<>(service.getTempExceptionsForBackup());
        temp.sort(Comparator.comparing(SslTempException::getId, Comparator.nullsFirst(String::compareTo)));
        for (SslTempException e : temp) {
            sb.append("T|").append(e.getId()).append('|').append(e.getHost()).append('|')
                    .append(e.getScope()).append('|').append(e.getDeviceIds()).append('|')
                    .append(e.getCreatedAt()).append('|').append(e.getExpiresAt()).append('|')
                    .append(e.getState()).append('|').append(e.getRevokedAt()).append('|')
                    .append(e.getAuditId()).append('\n');
        }
        List<SslSuggestionDismissal> dismissals = new ArrayList<>(service.getDismissalsForBackup());
        dismissals.sort(Comparator.comparing(SslSuggestionDismissal::getKey, Comparator.nullsFirst(String::compareTo)));
        for (SslSuggestionDismissal d : dismissals) {
            sb.append("D|").append(d.getKey()).append('|').append(d.getDismissedAt()).append('\n');
        }
        List<SslExceptionAuditEntry> audit = new ArrayList<>(service.getAuditEntriesForBackup());
        audit.sort(Comparator.comparing(SslExceptionAuditEntry::getId, Comparator.nullsFirst(String::compareTo)));
        for (SslExceptionAuditEntry a : audit) {
            sb.append("A|").append(a.getId()).append('|').append(a.getAction()).append('|')
                    .append(a.getTargetId()).append('|').append(a.getHost()).append('|')
                    .append(a.getDeviceIds()).append('|').append(a.getCreatedAt()).append('|')
                    .append(a.getExpiresAt()).append('|').append(a.isUndone()).append('|')
                    .append(a.getBefore()).append('\n');
        }
        return sb.toString();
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
