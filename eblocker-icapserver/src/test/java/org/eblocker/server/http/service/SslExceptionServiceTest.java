package org.eblocker.server.http.service;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntity;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.data.ssl.SslExactExceptionsEntity;
import org.eblocker.server.common.data.ssl.SslTempException;
import org.eblocker.server.common.data.ssl.SslTempExceptionsEntity;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidReloadingService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.model.SslExceptionPreviewRequest;
import org.eblocker.server.http.model.SslExceptionPreviewView;
import org.eblocker.server.http.model.SslExceptionsOverview;
import org.eblocker.server.http.model.SslExactExceptionRequest;
import org.eblocker.server.http.model.SslExactExceptionResult;
import org.eblocker.server.http.model.SslTempExceptionRequest;
import org.eblocker.server.http.model.SslTempExceptionResult;
import org.eblocker.server.http.model.SslUndoResponse;
import org.eblocker.server.http.ssl.SslExceptionHostValidator;
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class SslExceptionServiceTest {

    @TempDir
    Path tempDir;

    private Map<Class<?>, Object> store;
    private DataSource dataSource;
    private DeviceService deviceService;
    private SquidWarningService squidWarningService;
    private SquidReloadingService squidReloadingService;
    private CentralDomainRuleService centralDomainRuleService;
    private SslService sslService;
    private ScheduledExecutorService executorService;
    private TestClock clock;
    private Consumer<Boolean> recordingListener;
    private DeviceService.DeviceChangeListener deviceListener;
    private Runnable scheduledSweepTask;
    private ScheduledFuture<?> scheduledFuture;
    private Path exactHostPath;
    private Path exactIpPath;
    private Path tempAclDir;
    private SslExceptionService service;
    private Device laptop;
    private Device phone;

    @BeforeEach
    void setUp() throws Exception {
        store = new HashMap<>();
        dataSource = Mockito.mock(DataSource.class);
        when(dataSource.get(any(Class.class))).thenAnswer(inv -> store.get(inv.getArgument(0)));
        Mockito.when(dataSource.save((Object) Mockito.any())).thenAnswer(inv -> {
            Object entity = inv.getArgument(0);
            store.put(entity.getClass(), entity);
            return entity;
        });
        deviceService = Mockito.mock(DeviceService.class);
        Mockito.doAnswer(inv -> {
            deviceListener = inv.getArgument(0);
            return null;
        }).when(deviceService).addListener(any());
        laptop = device("device:laptop", "Laptop", "192.168.1.50", "fd00::50");
        phone = device("device:phone", "Phone", "192.168.1.51", null);
        when(deviceService.getDeviceById("device:laptop")).thenReturn(laptop);
        when(deviceService.getDeviceById("device:phone")).thenReturn(phone);
        when(deviceService.getDevices(false)).thenReturn(List.of(laptop, phone));

        squidWarningService = Mockito.mock(SquidWarningService.class);
        Mockito.doAnswer(inv -> {
            recordingListener = inv.getArgument(0);
            return null;
        }).when(squidWarningService).addRecordingStateListener(any());
        squidReloadingService = Mockito.mock(SquidReloadingService.class);
        centralDomainRuleService = Mockito.mock(CentralDomainRuleService.class);
        sslService = Mockito.mock(SslService.class);
        when(sslService.isSslEnabled()).thenReturn(true);
        executorService = Mockito.mock(ScheduledExecutorService.class);
        scheduledFuture = Mockito.mock(ScheduledFuture.class);
        when(executorService.scheduleWithFixedDelay(any(Runnable.class), Mockito.anyLong(), Mockito.anyLong(),
                Mockito.any(TimeUnit.class))).thenAnswer(inv -> {
                    scheduledSweepTask = inv.getArgument(0);
                    return scheduledFuture;
                });
        clock = new TestClock(Instant.ofEpochSecond(1_700_000_000L), ZoneOffset.UTC);

        exactHostPath = tempDir.resolve("sslexactexceptions");
        exactIpPath = tempDir.resolve("sslexactips");
        tempAclDir = tempDir.resolve("ssl-temp-exceptions");
        service = newService();
    }

    private SslExceptionService newService() {
        return new SslExceptionService(dataSource, deviceService, squidWarningService, squidReloadingService,
                centralDomainRuleService, sslService, clock, executorService,
                exactHostPath.toString(), exactIpPath.toString(), tempAclDir.toString());
    }

    private Device device(String id, String name, String ipv4, String ipv6) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        device.setEnabled(true);
        device.setSslEnabled(true);
        device.setSslRecordErrorsEnabled(true);
        List<org.eblocker.server.common.data.IpAddress> addresses = new ArrayList<>();
        if (ipv4 != null) {
            addresses.add(Ip4Address.parse(ipv4));
        }
        if (ipv6 != null) {
            addresses.add(Ip6Address.parse(ipv6));
        }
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

    @Test
    void hostValidationNormalizesIdnAndRejectsUnsafeInputs() {
        assertEquals("api.example.com", SslExceptionHostValidator.normalize("  API.Example.COM ", false).host());
        assertEquals("xn--bcher-kva.example",
                SslExceptionHostValidator.normalize("BÜCHER.example", false).host());
        SslExceptionHostValidator.NormalizedHost ip =
                SslExceptionHostValidator.normalize("203.0.113.7", true);
        assertEquals("IP", ip.kind());
        assertEquals("203.0.113.7", ip.host());
        for (String bad : List.of("", " ", "https://api.example.com", "api.example.com/path",
                "api.example.com?x=1", "api.example.com#frag", "user@api.example.com",
                "api.example.com:443", "*.example.com", ".example.com", "a..b.example",
                "bad_label.example", "localhost", "192.168.1.1/24", "203.0.113.0/24")) {
            assertThrows(BadRequestException.class,
                    () -> SslExceptionHostValidator.normalize(bad, true), bad);
        }
        assertThrows(BadRequestException.class,
                () -> SslExceptionHostValidator.normalize("203.0.113.7", false));
        assertThrows(BadRequestException.class,
                () -> SslExceptionHostValidator.normalize("a".repeat(64) + ".example", false));
        assertEquals("^api\\.example-app\\.com$",
                SslExceptionHostValidator.exactHostRegex("api.example-app.com"));
    }

    @Test
    void createsTemporaryExceptionWithClampedDurationAndDedupes() throws Exception {
        SslTempExceptionRequest request = tempRequest("API.Example-App.com", "device:laptop");
        request.setDurationMinutes(0);
        SslTempExceptionResult result = service.createTemporary(request, "admin");
        assertEquals("active", result.getException().getState().name().toLowerCase());
        assertEquals("api.example-app.com", result.getException().getHost());
        assertEquals(SslTempException.Scope.DEVICES, result.getException().getScope());
        assertEquals(List.of("device:laptop"), result.getException().getDeviceIds());
        assertEquals(1, Duration.between(result.getException().getCreatedAt(), result.getException().getExpiresAt()).toMinutes());
        assertNotNull(result.getAuditId());
        assertTrue(result.getEffect().contains("api.example-app.com"));
        assertEquals(1, service.getOverview().getTempExceptions().size());

        SslTempExceptionRequest duplicate = tempRequest("api.example-app.com", "device:laptop");
        duplicate.setDurationMinutes(30);
        SslTempExceptionResult second = service.createTemporary(duplicate, "admin");
        assertEquals(result.getException().getId(), second.getException().getId());
        assertEquals(result.getAuditId(), second.getAuditId());
        assertEquals(1, service.getOverview().getTempExceptions().size());

        SslTempExceptionRequest clampHigh = tempRequest("other.example.com");
        clampHigh.setDurationMinutes(999);
        SslTempExceptionResult high = service.createTemporary(clampHigh, "admin");
        assertEquals(SslTempException.Scope.ALL_DEVICES, high.getException().getScope());
        assertTrue(high.getException().getDeviceIds().isEmpty());
        assertEquals(60, Duration.between(high.getException().getCreatedAt(), high.getException().getExpiresAt()).toMinutes());
        SslTempExceptionRequest defaultDuration = tempRequest("third.example.com");
        SslTempExceptionResult defaults = service.createTemporary(defaultDuration, "admin");
        assertEquals(10, Duration.between(defaults.getException().getCreatedAt(), defaults.getException().getExpiresAt()).toMinutes());
    }

    @Test
    void revokingAlreadyRevokedTemporaryIsIdempotentAndUnknownIs404() {
        SslTempExceptionResult created = service.createTemporary(
                tempRequest("idempotent.example.com", "device:laptop"), "admin");
        String id = created.getException().getId();
        SslTempException first = service.revokeTemporary(id, "admin");
        assertEquals(SslTempException.State.REVOKED, first.getState());
        SslTempException second = service.revokeTemporary(id, "admin");
        assertEquals(first.getId(), second.getId());
        assertEquals(first.getRevokedAt(), second.getRevokedAt());
        assertThrows(NotFoundException.class, () -> service.revokeTemporary("tmp-404", "admin"));
    }

    @Test
    void validatesDevicesAndRejectsUnknownOrEmptyDeviceLists() {
        SslTempExceptionRequest unknown = tempRequest("api.example.com", "device:missing");
        assertThrows(BadRequestException.class, () -> service.createTemporary(unknown, "admin"));
        SslTempExceptionRequest empty = tempRequest("api.example.com");
        empty.setDeviceIds(List.of());
        assertThrows(BadRequestException.class, () -> service.createTemporary(empty, "admin"));
        SslTempExceptionRequest ip = tempRequest("203.0.113.7");
        assertThrows(BadRequestException.class, () -> service.createTemporary(ip, "admin"));
    }

    @Test
    void exactExceptionsAreIdempotentAndGenerateAnchoredAclsAndIpDst() throws Exception {
        SslExactExceptionRequest hostRequest = new SslExactExceptionRequest();
        hostRequest.setHost("API.Example-App.com");
        hostRequest.setLabel("Example App");
        SslExactExceptionResult first = service.createExact(hostRequest, "admin");
        assertEquals("api.example-app.com", first.getException().getHost());
        assertEquals("Example App", first.getException().getLabel());
        assertNotNull(first.getAuditId());
        SslExactExceptionResult second = service.createExact(hostRequest, "admin");
        assertEquals(first.getException().getId(), second.getException().getId());
        assertEquals(first.getAuditId(), second.getAuditId());
        assertEquals(1, service.getOverview().getExactExceptions().size());

        SslExactExceptionRequest ipRequest = new SslExactExceptionRequest();
        ipRequest.setHost("203.0.113.7");
        SslExactExceptionResult ip = service.createExact(ipRequest, "admin");
        assertEquals("203.0.113.7", ip.getException().getHost());

        List<String> regexLines = Files.readAllLines(exactHostPath, StandardCharsets.UTF_8);
        assertEquals(List.of("^api\\.example-app\\.com$"), regexLines);
        assertFalse(Files.readString(exactHostPath).contains(".api.example-app.com"));
        assertEquals(List.of("203.0.113.7"), Files.readAllLines(exactIpPath, StandardCharsets.UTF_8));

        SslExactException removed = service.deleteExact(first.getException().getId(), "admin");
        assertEquals("api.example-app.com", removed.getHost());
        assertEquals("", Files.readString(exactHostPath));
        assertEquals(List.of("203.0.113.7"), Files.readAllLines(exactIpPath, StandardCharsets.UTF_8));
        assertThrows(NotFoundException.class, () -> service.deleteExact("exact-404", "admin"));
    }

    @Test
    void temporaryAclsContainAnchoredHostAndPerDeviceSourceFilesAndRefreshOnDeviceChange() throws Exception {
        SslTempExceptionRequest all = tempRequest("all.example.com");
        service.createTemporary(all, "admin");
        SslTempExceptionRequest perDevice = tempRequest("dev.example.com", "device:laptop");
        SslTempExceptionResult perDeviceResult = service.createTemporary(perDevice, "admin");

        String include = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"), StandardCharsets.UTF_8);
        assertTrue(include.contains("acl ssl_tmp_host_1 ssl::server_name_regex \"/etc/squid/ssl-tmp-host-1\""), include);
        assertTrue(include.contains("ssl_bump splice ssl_tmp_host_1 !parentalcontrolfilter"), include);
        assertTrue(include.contains("ssl_bump splice ssl_tmp_host_1 parentalcontrolfilter !domainblacklist"), include);
        assertTrue(include.contains("acl ssl_tmp_host_2 ssl::server_name_regex \"/etc/squid/ssl-tmp-host-2\""), include);
        assertTrue(include.contains("acl ssl_tmp_dev_2 src \"/etc/squid/ssl-tmp-dev-2\""), include);
        assertTrue(include.contains("ssl_bump splice ssl_tmp_host_2 ssl_tmp_dev_2 !parentalcontrolfilter"), include);
        assertTrue(include.contains("ssl_bump splice ssl_tmp_host_2 ssl_tmp_dev_2 parentalcontrolfilter !domainblacklist"), include);
        assertEquals("^all\\.example\\.com$\n", Files.readString(tempAclDir.resolve("ssl-tmp-host-1")));
        assertEquals("^dev\\.example\\.com$\n", Files.readString(tempAclDir.resolve("ssl-tmp-host-2")));
        assertEquals(List.of("192.168.1.50", "fd00::50"),
                Files.readAllLines(tempAclDir.resolve("ssl-tmp-dev-2"), StandardCharsets.UTF_8));
        assertFalse(Files.readString(tempAclDir.resolve("ssl-tmp-host-2")).startsWith("."));

        // Device change refreshes per-device source file.
        laptop.setIpAddresses(List.of(Ip4Address.parse("192.168.1.60"), Ip6Address.parse("fd00::60")));
        deviceListener.onChange(laptop);
        assertEquals(List.of("192.168.1.60", "fd00::60"),
                Files.readAllLines(tempAclDir.resolve("ssl-tmp-dev-2"), StandardCharsets.UTF_8));
        Mockito.verify(squidReloadingService, Mockito.atLeast(2)).tellSquidToReloadConfig();

        // Revoke removes the entry from generated ACLs atomically and leaves no stale files.
        service.revokeTemporary(perDeviceResult.getException().getId(), "admin");
        String afterRevoke = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"), StandardCharsets.UTF_8);
        assertFalse(afterRevoke.contains("ssl_tmp_host_2"));
        assertTrue(afterRevoke.contains("ssl_tmp_host_1"));
        assertEquals("^all\\.example\\.com$\n", Files.readString(tempAclDir.resolve("ssl-tmp-host-1")));
        assertFalse(Files.exists(tempAclDir.resolve("ssl-tmp-dev-2")));
        assertFalse(Files.exists(tempAclDir.resolve("ssl-tmp-host-2")));
        try (var files = Files.list(tempAclDir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().contains(".tmp")));
        }
    }

    @Test
    void expirySweepAndStartupPurgeRemoveExpiredTemps() {
        SslTempExceptionRequest request = tempRequest("expire.example.com", "device:laptop");
        request.setDurationMinutes(5);
        SslTempExceptionResult created = service.createTemporary(request, "admin");
        assertEquals(1, service.getOverview().getTempExceptions().size());

        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 6 * 60L));
        assertEquals(0, service.getOverview().getTempExceptions().size());
        String include;
        try {
            include = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        assertFalse(include.contains("expire.example.com"));
        assertTrue(Files.exists(exactHostPath));

        // Revoking an expired exception returns 410 GONE.
        ServiceException gone = assertThrows(ServiceException.class,
                () -> service.revokeTemporary(created.getException().getId(), "admin"));
        assertEquals(HttpResponseStatus.GONE, gone.getHttpStatus());

        // Startup sweep persists EXPIRED for pre-existing active entries.
        SslTempException stale = new SslTempException();
        stale.setId("tmp-99");
        stale.setHost("stale.example.com");
        stale.setScope(SslTempException.Scope.ALL_DEVICES);
        stale.setCreatedAt(clock.instant().minus(Duration.ofHours(2)));
        stale.setExpiresAt(clock.instant().minus(Duration.ofHours(1)));
        stale.setState(SslTempException.State.ACTIVE);
        store.put(SslTempExceptionsEntity.class, new SslTempExceptionsEntity(List.of(stale)));
        SslExceptionService restarted = newService();
        restarted.init();
        SslTempExceptionsEntity persisted = (SslTempExceptionsEntity) store.get(SslTempExceptionsEntity.class);
        assertEquals(SslTempException.State.EXPIRED, persisted.getExceptions().get(0).getState());
        assertFalse(containsFile(restarted == null ? null : tempAclDir, "stale.example.com"));
    }

    private boolean containsFile(Path dir, String needle) {
        if (dir == null) {
            return false;
        }
        try (var files = Files.list(dir)) {
            return files.filter(Files::isRegularFile).anyMatch(p -> {
                try {
                    return Files.readString(p).contains(needle);
                } catch (Exception e) {
                    return false;
                }
            });
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void capsActiveTemporaryExceptionsAtTwenty() {
        for (int i = 0; i < SslExceptionService.MAX_ACTIVE_TEMP; i++) {
            service.createTemporary(tempRequest("host" + i + ".example.com"), "admin");
        }
        ConflictException conflict = assertThrows(ConflictException.class,
                () -> service.createTemporary(tempRequest("too-many.example.com"), "admin"));
        assertEquals("TEMP_EXCEPTION_LIMIT", conflict.getMessage());
    }

    @Test
    void undoRevertsUnchangedMutationsAndConflictsOnChangedState() {
        SslExactExceptionRequest exactRequest = new SslExactExceptionRequest();
        exactRequest.setHost("exact.example.com");
        SslExactExceptionResult exact = service.createExact(exactRequest, "admin");
        SslUndoResponse undoCreate = service.undo(exact.getAuditId(), "admin");
        assertTrue(undoCreate.isUndone());
        assertTrue(service.getOverview().getExactExceptions().isEmpty());
        ConflictException conflict = assertThrows(ConflictException.class,
                () -> service.undo(exact.getAuditId(), "admin"));
        assertEquals("UNDO_CONFLICT", conflict.getMessage());

        // Undo exact delete restores if host is still free; conflicts after recreation.
        SslExactExceptionResult again = service.createExact(exactRequest, "admin");
        SslExactException removed = service.deleteExact(again.getException().getId(), "admin");
        SslExceptionAuditEntry deleteAudit = findAudit("EXACT_DELETE");
        assertNotNull(deleteAudit);
        service.undo(deleteAudit.getId(), "admin");
        assertEquals(1, service.getOverview().getExactExceptions().size());

        // Temp create undo revokes; temp revoke undo restores active if not expired.
        SslTempExceptionResult temp = service.createTemporary(tempRequest("temp.example.com", "device:laptop"), "admin");
        service.undo(temp.getAuditId(), "admin");
        assertNotNull(service.createTemporary(tempRequest("temp.example.com", "device:laptop"), "admin"));
        SslExceptionAuditEntry tempCreateAudit = findAudit("TEMP_CREATE");
        // recreate may have created new audit; choose latest temp create audit
        SslTempExceptionResult temp2 = service.createTemporary(tempRequest("temp2.example.com", "device:laptop"), "admin");
        service.revokeTemporary(temp2.getException().getId(), "admin");
        SslExceptionAuditEntry tempRevokeAudit = findAudit("TEMP_REVOKE");
        assertNotNull(tempRevokeAudit);
        service.undo(tempRevokeAudit.getId(), "admin");
        assertTrue(service.getOverview().getTempExceptions().stream()
                .anyMatch(e -> "temp2.example.com".equals(e.getHost())));

        // Changed state conflict: revoke then try undo create.
        SslTempExceptionResult temp3 = service.createTemporary(tempRequest("temp3.example.com", "device:laptop"), "admin");
        service.revokeTemporary(temp3.getException().getId(), "admin");
        ConflictException changed = assertThrows(ConflictException.class,
                () -> service.undo(temp3.getAuditId(), "admin"));
        assertEquals("UNDO_CONFLICT", changed.getMessage());
        assertThrows(NotFoundException.class, () -> service.undo("audit-404", "admin"));
    }

    private SslExceptionAuditEntry findAudit(String action) {
        SslExceptionAuditEntity entity = (SslExceptionAuditEntity) store.get(SslExceptionAuditEntity.class);
        if (entity == null) {
            return null;
        }
        SslExceptionAuditEntry result = null;
        for (SslExceptionAuditEntry entry : entity.getEntries()) {
            if (action.equals(entry.getAction())) {
                result = entry;
            }
        }
        return result;
    }

    @Test
    void recordingOffRevokesActiveTempsWithAuditAndClearErrorsLeavesExceptions() {
        SslTempExceptionResult result = service.createTemporary(tempRequest("rec.example.com", "device:laptop"), "admin");
        assertNotNull(recordingListener);
        recordingListener.accept(false);
        SslExceptionsOverview overview = service.getOverview();
        assertTrue(overview.getTempExceptions().isEmpty());
        SslTempExceptionsEntity persisted = (SslTempExceptionsEntity) store.get(SslTempExceptionsEntity.class);
        assertEquals(SslTempException.State.REVOKED, persisted.getExceptions().get(0).getState());
        SslExceptionAuditEntry audit = findAudit("RECORDING_DISABLED");
        assertNotNull(audit);
        assertEquals(result.getException().getId(), audit.getTargetId());
        assertTrue(service.getOverview().getExactExceptions().isEmpty());
        assertFalse(findAllAudit().isEmpty());
    }

    private List<SslExceptionAuditEntry> findAllAudit() {
        SslExceptionAuditEntity entity = (SslExceptionAuditEntity) store.get(SslExceptionAuditEntity.class);
        return entity == null ? List.of() : entity.getEntries();
    }

    @Test
    void dismissalsHideUntilNewerOccurrenceAndUndismissWorks() {
        service.dismissSuggestion("API.Example.com", "admin");
        assertTrue(service.isDismissed("api.example.com", clock.instant().minusSeconds(10)));
        assertFalse(service.isDismissed("api.example.com", clock.instant().plusSeconds(10)));
        service.dismissSuggestion("module:12", "admin");
        assertTrue(service.isDismissed("module:12", clock.instant()));
        service.undismissSuggestion("api.example.com", "admin");
        assertFalse(service.isDismissed("api.example.com", clock.instant()));
        assertThrows(BadRequestException.class, () -> service.dismissSuggestion(" ", "admin"));
        assertThrows(BadRequestException.class, () -> service.dismissSuggestion("module:abc", "admin"));
    }

    @Test
    void previewWarnsOnMissingDeviceIpAndDelegatesDnsPreview() {
        Device noIp = device("device:noip", "NoIP", null, null);
        when(deviceService.getDeviceById("device:noip")).thenReturn(noIp);
        SslExceptionPreviewRequest temp = new SslExceptionPreviewRequest();
        temp.setAction("TEMP");
        temp.setHost("preview.example.com");
        temp.setDeviceIds(List.of("device:noip"));
        SslExceptionPreviewView tempView = service.preview(temp);
        assertTrue(tempView.getWarnings().contains("DEVICE_NO_IP:device:noip"), tempView.getWarnings().toString());
        assertEquals(1, tempView.getAffectedDevices().size());

        when(sslService.isSslEnabled()).thenReturn(false);
        SslExceptionPreviewRequest exact = new SslExceptionPreviewRequest();
        exact.setAction("EXACT");
        exact.setHost("exact-preview.example.com");
        SslExceptionPreviewView exactView = service.preview(exact);
        assertTrue(exactView.getWarnings().contains("HTTPS_INSPECTION_DISABLED"));

        CentralDomainRulePreview dnsPreview = new CentralDomainRulePreview();
        dnsPreview.setDomain("dns.example.com");
        dnsPreview.setAction(CentralDomainRule.Action.ALLOW);
        dnsPreview.setRequiresConfirmation(true);
        CentralDomainRulePreview.AffectedDevice affected = new CentralDomainRulePreview.AffectedDevice();
        affected.setId("device:laptop");
        affected.setName("Laptop");
        dnsPreview.setAffectedDevices(List.of(affected));
        CentralDomainRulePreview.Conflict dnsConflict = new CentralDomainRulePreview.Conflict();
        dnsConflict.setType(CentralDomainRulePreview.Conflict.Type.SAME_ACTION_OVERLAP);
        dnsPreview.setConflicts(List.of(dnsConflict));
        when(centralDomainRuleService.preview(any(CentralDomainRuleRequest.class))).thenReturn(dnsPreview);
        SslExceptionPreviewRequest dns = new SslExceptionPreviewRequest();
        dns.setAction("DNS_ALLOW");
        dns.setHost("dns.example.com");
        dns.setDeviceIds(List.of("device:laptop"));
        SslExceptionPreviewView dnsView = service.preview(dns);
        ArgumentCaptor<CentralDomainRuleRequest> requestCaptor = ArgumentCaptor.forClass(CentralDomainRuleRequest.class);
        Mockito.verify(centralDomainRuleService).preview(requestCaptor.capture());
        assertEquals(CentralDomainRule.Action.ALLOW, requestCaptor.getValue().getAction());
        assertEquals(false, requestCaptor.getValue().isIncludeSubdomains());
        assertEquals(CentralDomainRule.Scope.DEVICE, requestCaptor.getValue().getScope());
        assertEquals("device:laptop", requestCaptor.getValue().getDeviceId());
        assertEquals(1, dnsView.getConflicts().size());
        assertTrue(dnsView.isRequiresConfirmation());
        assertTrue(dnsView.getWarnings().contains("HTTPS_TLS_INSPECTION_UNCHANGED"));
        assertEquals(1, dnsView.getAffectedDevices().size());
    }

    @Test
    void persistsStoresAcrossRestartAndBoundsAuditToLastFiftyWithinUndoWindow() {
        SslExactExceptionRequest exactRequest = new SslExactExceptionRequest();
        exactRequest.setHost("restart.example.com");
        exactRequest.setLabel("Restart");
        service.createExact(exactRequest, "admin");
        service.createTemporary(tempRequest("restart-temp.example.com", "device:laptop"), "admin");
        service.dismissSuggestion("restart.example.com", "admin");

        SslExceptionService restarted = newService();
        SslExceptionsOverview overview = restarted.getOverview();
        assertEquals(1, overview.getExactExceptions().size());
        assertEquals("restart.example.com", overview.getExactExceptions().get(0).getHost());
        assertEquals("Restart", overview.getExactExceptions().get(0).getLabel());
        assertEquals(1, overview.getTempExceptions().size());
        assertTrue(restarted.isDismissed("restart.example.com", clock.instant()));

        for (int i = 0; i < 55; i++) {
            restarted.dismissSuggestion("bulk" + i + ".example.com", "admin");
        }
        SslExceptionAuditEntity entity = (SslExceptionAuditEntity) store.get(SslExceptionAuditEntity.class);
        assertTrue(entity.getEntries().size() <= SslExceptionService.MAX_AUDIT_ENTRIES);
        assertEquals(SslExceptionService.MAX_AUDIT_ENTRIES, entity.getEntries().size());
        String oldestId = entity.getEntries().get(0).getId();
        clock.setInstant(clock.instant().plus(Duration.ofHours(25)));
        ConflictException expiredUndo = assertThrows(ConflictException.class,
                () -> restarted.undo(oldestId, "admin"));
        assertEquals("UNDO_CONFLICT", expiredUndo.getMessage());
    }

    @Test
    void labelAndPreviewActionValidationAndLegacySubdomainWarning() {
        SslExactExceptionRequest longLabel = new SslExactExceptionRequest();
        longLabel.setHost("label.example.com");
        longLabel.setLabel("x".repeat(61));
        assertThrows(BadRequestException.class, () -> service.createExact(longLabel, "admin"));

        SslExceptionPreviewRequest badAction = new SslExceptionPreviewRequest();
        badAction.setAction("DELETE_ALL");
        badAction.setHost("bad.example.com");
        assertThrows(BadRequestException.class, () -> service.preview(badAction));

        AppModuleService appModuleService = Mockito.mock(AppModuleService.class);
        AppWhitelistModule legacy = new AppWhitelistModule(12, "Legacy App", null,
                List.of("example.com"), List.of(), List.of(), null, null, true, null, null, null, null, false);
        when(appModuleService.getAll()).thenReturn(List.of(legacy));
        service.setAppModuleService(appModuleService);
        SslExceptionPreviewRequest request = new SslExceptionPreviewRequest();
        request.setAction("TEMP");
        request.setHost("api.example.com");
        SslExceptionPreviewView view = service.preview(request);
        assertTrue(view.getWarnings().contains("LEGACY_SUBDOMAIN_RULE"), view.getWarnings().toString());
    }

    @Test
    void expiryObservedByRevokeCleansAclAndTriggersReload() throws Exception {
        SslTempExceptionRequest request = tempRequest("revoke-expire.example.com", "device:laptop");
        request.setDurationMinutes(5);
        SslTempExceptionResult created = service.createTemporary(request, "admin");
        assertTrue(Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf")).contains("ssl_tmp_host_1"));
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 6 * 60L));
        Mockito.clearInvocations(squidReloadingService);

        ServiceException gone = assertThrows(ServiceException.class,
                () -> service.revokeTemporary(created.getException().getId(), "admin"));
        assertEquals(HttpResponseStatus.GONE, gone.getHttpStatus());
        String include = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"));
        assertFalse(include.contains("ssl_tmp_host_1"), include);
        assertFalse(Files.exists(tempAclDir.resolve("ssl-tmp-host-1")));
        Mockito.verify(squidReloadingService, Mockito.atLeastOnce()).tellSquidToReloadConfig();
    }

    @Test
    void expiryObservedBySuggestionLookupCleansAclAndTriggersReload() throws Exception {
        SslTempExceptionRequest request = tempRequest("lookup-expire.example.com", "device:laptop");
        request.setDurationMinutes(5);
        service.createTemporary(request, "admin");
        assertTrue(Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf")).contains("ssl_tmp_host_1"));
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 6 * 60L));
        Mockito.clearInvocations(squidReloadingService);

        assertNull(service.getActiveTestForHost("lookup-expire.example.com"));
        String include = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"));
        assertFalse(include.contains("ssl_tmp_host_1"), include);
        assertFalse(Files.exists(tempAclDir.resolve("ssl-tmp-host-1")));
    }

    @Test
    void schedulerOnlyExpiryCleansAclAndPrunesInactivePersisted() throws Exception {
        SslTempExceptionRequest request = tempRequest("scheduler-expire.example.com", "device:laptop");
        request.setDurationMinutes(5);
        service.createTemporary(request, "admin");
        service.init();
        assertNotNull(scheduledSweepTask);
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 6 * 60L));
        Mockito.clearInvocations(squidReloadingService);

        scheduledSweepTask.run();
        String include = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"));
        assertFalse(include.contains("ssl_tmp_host_1"), include);
        SslTempExceptionsEntity persisted = (SslTempExceptionsEntity) store.get(SslTempExceptionsEntity.class);
        assertEquals(SslTempException.State.EXPIRED, persisted.getExceptions().get(0).getState());

        // Scheduler prune removes old EXPIRED/REVOKED entries (by expiresAt/revokedAt) and persists the pruned list.
        SslTempException oldExpired = new SslTempException();
        oldExpired.setId("tmp-90");
        oldExpired.setHost("old-expired.example.com");
        oldExpired.setState(SslTempException.State.EXPIRED);
        oldExpired.setCreatedAt(clock.instant().minus(Duration.ofHours(30)));
        oldExpired.setExpiresAt(clock.instant().minus(Duration.ofHours(29)));
        SslTempException oldRevoked = new SslTempException();
        oldRevoked.setId("tmp-91");
        oldRevoked.setHost("old-revoked.example.com");
        oldRevoked.setState(SslTempException.State.REVOKED);
        oldRevoked.setCreatedAt(clock.instant().minus(Duration.ofHours(30)));
        oldRevoked.setExpiresAt(clock.instant().minus(Duration.ofHours(20)));
        oldRevoked.setRevokedAt(clock.instant().minus(Duration.ofHours(25)));
        SslTempException recent = new SslTempException();
        recent.setId("tmp-92");
        recent.setHost("recent.example.com");
        recent.setState(SslTempException.State.REVOKED);
        recent.setCreatedAt(clock.instant().minus(Duration.ofHours(2)));
        recent.setExpiresAt(clock.instant().minus(Duration.ofHours(1)));
        recent.setRevokedAt(clock.instant().minus(Duration.ofHours(1)));
        store.put(SslTempExceptionsEntity.class, new SslTempExceptionsEntity(List.of(oldExpired, oldRevoked, recent)));
        scheduledSweepTask.run();
        SslTempExceptionsEntity pruned = (SslTempExceptionsEntity) store.get(SslTempExceptionsEntity.class);
        List<String> remainingIds = pruned.getExceptions().stream().map(SslTempException::getId)
                .collect(Collectors.toList());
        assertFalse(remainingIds.contains("tmp-90"), remainingIds.toString());
        assertFalse(remainingIds.contains("tmp-91"), remainingIds.toString());
        assertTrue(remainingIds.contains("tmp-92"), remainingIds.toString());
    }

    @Test
    void artifactWriteFailureRollsBackMutationsAndRetrySucceeds() throws Exception {
        SslTempExceptionResult first = service.createTemporary(tempRequest("rollback-one.example.com", "device:laptop"), "admin");
        assertTrue(Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf")).contains("ssl_tmp_host_1"));
        int auditBefore = findAllAudit().size();

        service.setArtifactFileWriter((path, content) -> {
            throw new java.io.IOException("injected artifact failure");
        });
        ServiceException createFailure = assertThrows(ServiceException.class,
                () -> service.createTemporary(tempRequest("rollback-two.example.com", "device:laptop"), "admin"));
        assertEquals(HttpResponseStatus.INTERNAL_SERVER_ERROR, createFailure.getHttpStatus());
        assertEquals("SSL_EXCEPTION_ARTIFACT_FAILED", createFailure.getMessage());
        assertEquals(1, service.getOverview().getTempExceptions().size());
        assertEquals("rollback-one.example.com", service.getOverview().getTempExceptions().get(0).getHost());
        assertEquals(auditBefore, findAllAudit().size());
        String includeAfterCreateFailure = Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf"));
        assertTrue(includeAfterCreateFailure.contains("ssl_tmp_host_1"));
        assertFalse(includeAfterCreateFailure.contains("ssl_tmp_host_2"));

        // Restore writer and let next scheduled sweep retry any dirty artifacts.
        service.setArtifactFileWriter(null);
        scheduledSweepTask = null;
        service.init();
        scheduledSweepTask.run();

        // Revocation artifact failure must roll back REVOKED state/audit and keep old ACL coherent.
        service.setArtifactFileWriter((path, content) -> {
            throw new java.io.IOException("injected artifact failure");
        });
        ServiceException revokeFailure = assertThrows(ServiceException.class,
                () -> service.revokeTemporary(first.getException().getId(), "admin"));
        assertEquals(HttpResponseStatus.INTERNAL_SERVER_ERROR, revokeFailure.getHttpStatus());
        assertEquals(1, service.getOverview().getTempExceptions().size());
        assertEquals(SslTempException.State.ACTIVE, service.getOverview().getTempExceptions().get(0).getState());
        assertEquals(auditBefore, findAllAudit().size());
        assertTrue(Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf")).contains("ssl_tmp_host_1"));

        service.setArtifactFileWriter(null);
        SslTempException revoked = service.revokeTemporary(first.getException().getId(), "admin");
        assertEquals(SslTempException.State.REVOKED, revoked.getState());
        assertFalse(Files.readString(tempAclDir.resolve("ssl-temp-exceptions.conf")).contains("ssl_tmp_host_1"));
        assertEquals(0, service.getOverview().getTempExceptions().size());
    }

    @Test
    void restoreRollsBackStoresAndArtifactsOnWriterFailure() throws Exception {
        SslExactExceptionRequest existingRequest = new SslExactExceptionRequest();
        existingRequest.setHost("existing.example.com");
        service.createExact(existingRequest, "admin");
        String beforeHostArtifact = Files.readString(exactHostPath);

        SslExactException restored = new SslExactException();
        restored.setId("exact-restored");
        restored.setHost("restored.example.com");
        restored.setCreatedAt(clock.instant());
        restored.setEnabled(true);
        List<SslExactException> restoredExact = new ArrayList<>();
        restoredExact.add(restored);
        service.setArtifactFileWriter((path, content) -> {
            throw new java.io.IOException("injected restore artifact failure");
        });
        ServiceException failure = assertThrows(ServiceException.class,
                () -> service.restoreBackupState(restoredExact, List.of(), List.of(), List.of()));
        assertEquals(HttpResponseStatus.INTERNAL_SERVER_ERROR, failure.getHttpStatus());
        assertEquals("SSL_EXCEPTION_ARTIFACT_FAILED", failure.getMessage());
        assertEquals(1, service.getExactExceptionsForBackup().size());
        assertEquals("existing.example.com", service.getExactExceptionsForBackup().get(0).getHost());
        assertEquals(beforeHostArtifact, Files.readString(exactHostPath));

        service.setArtifactFileWriter(null);
        service.restoreBackupState(restoredExact, List.of(), List.of(), List.of());
        assertEquals("restored.example.com", service.getExactExceptionsForBackup().get(0).getHost());
        assertTrue(Files.readString(exactHostPath).contains("^restored\\.example\\.com$"));
    }

    @Test
    void restoreRollsBackAllStoresAndArtifactsWhenDataSourceSaveFails() throws Exception {
        SslExactExceptionRequest exactRequest = new SslExactExceptionRequest();
        exactRequest.setHost("existing-exact.example.com");
        service.createExact(exactRequest, "admin");
        service.createTemporary(tempRequest("existing-temp.example.com"), "admin");
        service.dismissSuggestion("existing-dismiss.example.com", "admin");
        int auditBefore = findAllAudit().size();
        String hostArtifactBefore = Files.readString(exactHostPath);

        SslExactException restoredExact = new SslExactException();
        restoredExact.setId("exact-restored");
        restoredExact.setHost("restored-save-failure.example.com");
        restoredExact.setCreatedAt(clock.instant());
        restoredExact.setEnabled(true);
        List<SslExactException> restoredExactList = new ArrayList<>();
        restoredExactList.add(restoredExact);
        int[] saveCalls = {0};
        Mockito.doAnswer(inv -> {
            if (saveCalls[0]++ == 1) {
                throw new RuntimeException("injected DataSource save failure");
            }
            Object entity = inv.getArgument(0);
            store.put(entity.getClass(), entity);
            return entity;
        }).when(dataSource).save((Object) Mockito.any());
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.restoreBackupState(restoredExactList, List.of(), List.of(), List.of()));
        assertEquals("injected DataSource save failure", failure.getMessage());
        assertEquals(1, service.getExactExceptionsForBackup().size());
        assertEquals("existing-exact.example.com", service.getExactExceptionsForBackup().get(0).getHost());
        assertEquals(1, service.getTempExceptionsForBackup().size());
        assertEquals("existing-temp.example.com", service.getTempExceptionsForBackup().get(0).getHost());
        assertEquals(1, service.getDismissalsForBackup().size());
        assertEquals("existing-dismiss.example.com", service.getDismissalsForBackup().get(0).getKey());
        assertEquals(auditBefore, findAllAudit().size());
        assertEquals(hostArtifactBefore, Files.readString(exactHostPath));
    }

    @Test
    void exactIdReuseDoesNotRemoveNewExceptionOnOldAuditUndo() {
        SslExactExceptionRequest firstRequest = new SslExactExceptionRequest();
        firstRequest.setHost("a.example.com");
        SslExactExceptionResult first = service.createExact(firstRequest, "admin");
        assertEquals("exact-1", first.getException().getId());
        service.deleteExact(first.getException().getId(), "admin");

        SslExactExceptionRequest secondRequest = new SslExactExceptionRequest();
        secondRequest.setHost("b.example.com");
        SslExactExceptionResult second = service.createExact(secondRequest, "admin");
        assertEquals("exact-2", second.getException().getId());
        assertNotEquals(first.getException().getId(), second.getException().getId());

        ConflictException oldUndo = assertThrows(ConflictException.class,
                () -> service.undo(first.getAuditId(), "admin"));
        assertEquals("UNDO_CONFLICT", oldUndo.getMessage());
        assertEquals(1, service.getOverview().getExactExceptions().size());
        assertEquals("b.example.com", service.getOverview().getExactExceptions().get(0).getHost());

        SslTempExceptionResult temp1 = service.createTemporary(tempRequest("t1.example.com"), "admin");
        service.revokeTemporary(temp1.getException().getId(), "admin");
        SslTempExceptionResult temp2 = service.createTemporary(tempRequest("t2.example.com"), "admin");
        assertNotEquals(temp1.getException().getId(), temp2.getException().getId());
        assertEquals("tmp-2", temp2.getException().getId());
    }

    @Test
    void undoTempRevokeConflictsWithNewDuplicateActiveAndUndoDismissConflictsWithNewerDismissal() {
        SslTempExceptionResult temp = service.createTemporary(tempRequest("dup.example.com", "device:laptop"), "admin");
        service.revokeTemporary(temp.getException().getId(), "admin");
        SslExceptionAuditEntry revokeAudit = findAudit("TEMP_REVOKE");
        assertNotNull(revokeAudit);
        SslTempExceptionResult replacement = service.createTemporary(tempRequest("dup.example.com", "device:laptop"), "admin");
        assertNotEquals(temp.getException().getId(), replacement.getException().getId());
        ConflictException duplicateUndo = assertThrows(ConflictException.class,
                () -> service.undo(revokeAudit.getId(), "admin"));
        assertEquals("UNDO_CONFLICT", duplicateUndo.getMessage());
        assertEquals(1, service.getOverview().getTempExceptions().size());
        assertEquals(replacement.getException().getId(), service.getOverview().getTempExceptions().get(0).getId());

        service.dismissSuggestion("dismiss.example.com", "admin");
        SslExceptionAuditEntry firstDismiss = findAudit("DISMISS");
        assertNotNull(firstDismiss);
        clock.setInstant(clock.instant().plusSeconds(5));
        service.dismissSuggestion("dismiss.example.com", "admin");
        ConflictException dismissUndo = assertThrows(ConflictException.class,
                () -> service.undo(firstDismiss.getId(), "admin"));
        assertEquals("UNDO_CONFLICT", dismissUndo.getMessage());
        assertTrue(service.isDismissed("dismiss.example.com", clock.instant()));
    }

    @Test
    void templatePlacesExactSplicesAfterWhitelistAndBeforeBumpAndInclude() throws Exception {
        Path template = Path.of("").toAbsolutePath().resolve("src/main/package/conf/squid.ssl.template");
        if (!Files.exists(template)) {
            template = Path.of("eblocker-icapserver/src/main/package/conf/squid.ssl.template");
        }
        String content = Files.readString(template, StandardCharsets.UTF_8);
        assertTrue(content.contains("acl sslexactexceptions ssl::server_name_regex \"/etc/squid/sslexactexceptions\""));
        assertTrue(content.contains("acl sslexactips dst \"/etc/squid/sslexactips\""));
        assertTrue(content.contains("ssl_bump splice sslexactexceptions !parentalcontrolfilter"));
        assertTrue(content.contains("ssl_bump splice sslexactexceptions parentalcontrolfilter !domainblacklist"));
        assertTrue(content.contains("ssl_bump splice sslexactips !parentalcontrolfilter"));
        assertTrue(content.contains("ssl_bump splice sslexactips parentalcontrolfilter !domainblacklist"));
        int whitelist = content.indexOf("ssl_bump splice sslwhitelist parentalcontrolfilter !domainblacklist");
        int exact = content.indexOf("ssl_bump splice sslexactexceptions !parentalcontrolfilter");
        int include = content.indexOf("include /etc/squid/ssl-temp-exceptions.conf");
        int bump = content.indexOf("ssl_bump bump");
        assertTrue(whitelist >= 0 && exact > whitelist, content);
        assertTrue(include > exact && include < bump, content);
        assertTrue(content.lastIndexOf("ssl_bump bump") == bump, content);
    }
}
