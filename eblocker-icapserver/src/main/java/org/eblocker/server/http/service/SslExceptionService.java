package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntity;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.data.ssl.SslExactExceptionsEntity;
import org.eblocker.server.common.data.ssl.SslSuggestionDismissal;
import org.eblocker.server.common.data.ssl.SslSuggestionDismissalsEntity;
import org.eblocker.server.common.data.ssl.SslTempException;
import org.eblocker.server.common.data.ssl.SslTempExceptionsEntity;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidReloadingService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.http.model.SslExceptionPreviewRequest;
import org.eblocker.server.http.model.SslExceptionPreviewView;
import org.eblocker.server.http.model.SslExceptionsOverview;
import org.eblocker.server.http.model.SslExactExceptionRequest;
import org.eblocker.server.http.model.SslExactExceptionResult;
import org.eblocker.server.http.model.SslTempExceptionRequest;
import org.eblocker.server.http.model.SslTempExceptionResult;
import org.eblocker.server.http.model.SslUndoResponse;
import org.eblocker.server.http.ssl.SslActiveTest;
import org.eblocker.server.http.ssl.SslExceptionHostValidator;
import org.eblocker.server.http.ssl.SslExistingRule;
import org.eblocker.server.http.ssl.SslSuggestionDevice;
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Singleton
@SubSystemService(value = SubSystem.BACKGROUND_TASKS)
public class SslExceptionService {
    private static final Logger LOG = LoggerFactory.getLogger(SslExceptionService.class);

    public static final int MAX_ACTIVE_TEMP = 20;
    public static final int MAX_TEMP_HOSTS = 64;
    public static final int MAX_INACTIVE_TEMP = 100;
    public static final int MAX_EXACT_EXCEPTIONS = 1000;
    public static final int MAX_DISMISSALS = 1000;
    public static final int MAX_DEVICE_IDS = 256;
    public static final int MAX_AUDIT_ENTRIES = 50;
    public static final int MAX_LABEL_LENGTH = 60;
    public static final int MAX_ID_LENGTH = 128;
    public static final int MAX_TEXT_LENGTH = 200;
    private static final int MAX_TARGET_ID_LENGTH = 300;
    public static final int DEFAULT_DURATION_MINUTES = 10;
    public static final int MIN_DURATION_MINUTES = 1;
    public static final int MAX_DURATION_MINUTES = 60;
    public static final int WINDOW_DAYS = 7;
    public static final Duration UNDO_WINDOW = Duration.ofHours(24);
    public static final long EXPIRY_SWEEP_INTERVAL_SECONDS = 10;

    public static final String ACTION_TEMP_CREATE = "TEMP_CREATE";
    public static final String ACTION_TEMP_REVOKE = "TEMP_REVOKE";
    public static final String ACTION_EXACT_CREATE = "EXACT_CREATE";
    public static final String ACTION_EXACT_DELETE = "EXACT_DELETE";
    public static final String ACTION_DISMISS = "DISMISS";
    public static final String ACTION_UNDISMISS = "UNDISMISS";
    public static final String ACTION_RECORDING_DISABLED = "RECORDING_DISABLED";

    private static final Set<String> AUDIT_ACTIONS = Set.of(
            ACTION_TEMP_CREATE, ACTION_TEMP_REVOKE, ACTION_EXACT_CREATE, ACTION_EXACT_DELETE,
            ACTION_DISMISS, ACTION_UNDISMISS, ACTION_RECORDING_DISABLED);
    private static final Set<String> AUDIT_SNAPSHOT_KEYS = Set.of(
            "id", "host", "label", "createdBy", "createdAt", "enabled", "auditId",
            "scope", "deviceIds", "expiresAt", "state", "source", "revokedAt",
            "key", "dismissedAt");

    static final String INSTALLED_SQUID_DIR = "/etc/squid";
    private static final String TEMP_INCLUDE_NAME = "ssl-temp-exceptions.conf";

    private final DataSource dataSource;
    private final DeviceService deviceService;
    private final SquidWarningService squidWarningService;
    private final SquidReloadingService squidReloadingService;
    private final CentralDomainRuleService centralDomainRuleService;
    private final SslService sslService;
    private final Clock clock;
    private final ScheduledExecutorService executorService;
    private final Path exactHostAclPath;
    private final Path exactIpAclPath;
    private final Path tempDirectoryPath;

    private final Object lock = new Object();
    private ScheduledFuture<?> sweepTask;
    private AppModuleService appModuleService;
    private volatile boolean artifactRetryRequired;
    private ArtifactFileWriter artifactFileWriter = this::writeAtomic;

    @FunctionalInterface
    interface ArtifactFileWriter {
        boolean write(Path path, String content) throws IOException;
    }

    @Inject
    public SslExceptionService(DataSource dataSource,
                               DeviceService deviceService,
                               SquidWarningService squidWarningService,
                               SquidReloadingService squidReloadingService,
                               CentralDomainRuleService centralDomainRuleService,
                               SslService sslService,
                               Clock clock,
                               @Named("lowPrioScheduledExecutor") ScheduledExecutorService executorService,
                               @Named("squid.ssl.exceptions.exact.acl.file.path") String exactHostAclPath,
                               @Named("squid.ssl.exceptions.ip.acl.file.path") String exactIpAclPath,
                               @Named("squid.ssl.exceptions.temp.directory.path") String tempDirectoryPath) {
        this.dataSource = dataSource;
        this.deviceService = deviceService;
        this.squidWarningService = squidWarningService;
        this.squidReloadingService = squidReloadingService;
        this.centralDomainRuleService = centralDomainRuleService;
        this.sslService = sslService;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.executorService = executorService;
        this.exactHostAclPath = Paths.get(exactHostAclPath);
        this.exactIpAclPath = Paths.get(exactIpAclPath);
        this.tempDirectoryPath = Paths.get(tempDirectoryPath);
        ensureArtifactFilesExist();
        if (deviceService != null) {
            deviceService.addListener(new DeviceService.DeviceChangeListener() {
                @Override
                public void onChange(Device device) {
                    refreshDeviceArtifacts();
                }

                @Override
                public void onDelete(Device device) {
                    refreshDeviceArtifacts();
                }

                @Override
                public void onReset(Device device) {
                    refreshDeviceArtifacts();
                }
            });
        }
        if (squidWarningService != null) {
            squidWarningService.addRecordingStateListener(enabled -> {
                if (!Boolean.TRUE.equals(enabled)) {
                    revokeActiveTempForRecordingDisabled();
                }
            });
        }
    }

    @Inject(optional = true)
    public void setAppModuleService(AppModuleService appModuleService) {
        this.appModuleService = appModuleService;
    }

    void setArtifactFileWriter(ArtifactFileWriter artifactFileWriter) {
        this.artifactFileWriter = artifactFileWriter != null ? artifactFileWriter : this::writeAtomic;
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            if (sweepTask != null) {
                return;
            }
            try {
                sweepExpiredLocked();
                regenerateAndReloadLocked();
            } catch (RuntimeException e) {
                artifactRetryRequired = true;
                LOG.error("Could not initialize SSL exception ACL artifacts: {}", e.getMessage());
            }
            if (executorService != null) {
                sweepTask = executorService.scheduleWithFixedDelay(this::sweepScheduled,
                        EXPIRY_SWEEP_INTERVAL_SECONDS, EXPIRY_SWEEP_INTERVAL_SECONDS, TimeUnit.SECONDS);
            }
        }
    }

    private void sweepScheduled() {
        synchronized (lock) {
            try {
                boolean expired = sweepExpiredLocked();
                boolean pruned = pruneInactiveTempLocked();
                if (expired || artifactRetryRequired) {
                    regenerateAndReloadLocked();
                }
            } catch (RuntimeException e) {
                artifactRetryRequired = true;
                LOG.error("Scheduled SSL exception sweep/artifact refresh failed: {}", e.getMessage());
            }
        }
    }

    private void refreshDeviceArtifacts() {
        synchronized (lock) {
            try {
                if (regenerateAclArtifactsLocked() && squidReloadingService != null) {
                    squidReloadingService.tellSquidToReloadConfig();
                }
            } catch (RuntimeException e) {
                LOG.error("Could not refresh SSL exception ACL artifacts after device change: {}", e.getMessage());
            }
        }
    }

    public SslExceptionsOverview getOverview() {
        synchronized (lock) {
            sweepExpiredAndSyncLocked();
            SslExceptionsOverview overview = new SslExceptionsOverview();
            overview.setTempExceptions(activeTemp(loadTempLocked()));
            List<SslExactException> exact = loadExactLocked().stream()
                    .filter(e -> e != null && e.isEnabled())
                    .sorted(Comparator.comparing(SslExactException::getHost, Comparator.nullsLast(String::compareTo)))
                    .collect(Collectors.toList());
            overview.setExactExceptions(exact);
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            List<SslExceptionAuditEntry> recent = new ArrayList<>(audit);
            recent.sort(Comparator.comparing(SslExceptionAuditEntry::getCreatedAt,
                    Comparator.nullsLast(Comparator.reverseOrder())));
            overview.setAudit(recent);
            overview.setDismissals(loadDismissalsLocked());
            return overview;
        }
    }

    public SslTempExceptionResult createTemporary(SslTempExceptionRequest request, String actorRef) {
        if (request == null) {
            throw new BadRequestException("REQUEST_REQUIRED");
        }
        SslExceptionHostValidator.NormalizedHost normalized =
                SslExceptionHostValidator.normalize(request.getHost(), false);
        int duration = clampDuration(request.getDurationMinutes());
        List<String> deviceIds = validateDevices(request.getDeviceIds(), true);
        SslTempException.Scope scope = deviceIds == null
                ? SslTempException.Scope.ALL_DEVICES : SslTempException.Scope.DEVICES;
        List<String> effectiveDeviceIds = scope == SslTempException.Scope.DEVICES ? deviceIds : new ArrayList<>();
        synchronized (lock) {
            sweepExpiredAndSyncLocked();
            List<SslTempException> temp = loadTempLocked();
            Instant now = clock.instant();
            for (SslTempException existing : activeTemp(temp)) {
                if (Objects.equals(existing.getHost(), normalized.host())
                        && existing.getScope() == scope
                        && Objects.equals(sorted(existing.getDeviceIds()), sorted(effectiveDeviceIds))) {
                    return new SslTempExceptionResult(existing.copy(), existing.getAuditId(),
                            tempEffect(existing.getHost(), existing.getScope(), existing.getDeviceIds(), durationFrom(existing)));
                }
            }
            List<SslTempException> active = activeTemp(temp);
            if (active.size() >= MAX_ACTIVE_TEMP) {
                throw new ConflictException("TEMP_EXCEPTION_LIMIT");
            }
            long distinctHosts = active.stream().map(SslTempException::getHost).filter(Objects::nonNull).distinct().count();
            boolean newHost = active.stream().noneMatch(e -> Objects.equals(e.getHost(), normalized.host()));
            if (newHost && distinctHosts >= MAX_TEMP_HOSTS) {
                throw new ConflictException("TEMP_HOST_LIMIT");
            }
            String source = request.getSource() == null || request.getSource().isBlank()
                    ? "ADMINCONSOLE" : request.getSource().trim();
            if (source.length() > MAX_TEXT_LENGTH) {
                throw new BadRequestException("SOURCE_TOO_LONG");
            }
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            StoreSnapshot before = snapshotStoresLocked();
            String auditId = nextId("audit", auditIds(audit));
            SslTempException exception = new SslTempException();
            exception.setId(nextId("tmp", idsWithAudit(tempIds(temp), audit)));
            exception.setHost(normalized.host());
            exception.setScope(scope);
            exception.setDeviceIds(effectiveDeviceIds);
            exception.setCreatedAt(now);
            exception.setExpiresAt(now.plus(Duration.ofMinutes(duration)));
            exception.setState(SslTempException.State.ACTIVE);
            exception.setSource(source);
            exception.setCreatedBy(boundText(actorRef));
            exception.setAuditId(auditId);
            audit.add(newAuditEntry(auditId, ACTION_TEMP_CREATE, exception.getId(), exception.getHost(),
                    exception.getDeviceIds(), actorRef, null, now));
            temp.add(exception);
            pruneInactiveTempList(temp);
            saveTempLocked(temp);
            saveAuditLocked(audit);
            syncArtifactsOrRollbackLocked(before);
            return new SslTempExceptionResult(exception.copy(), auditId,
                    tempEffect(exception.getHost(), exception.getScope(), exception.getDeviceIds(), duration));
        }
    }

    public SslTempException revokeTemporary(String id, String actorRef) {
        String tempId = requireId(id, "TEMP_ID_REQUIRED");
        synchronized (lock) {
            sweepExpiredAndSyncLocked();
            List<SslTempException> temp = loadTempLocked();
            SslTempException exception = findTemp(temp, tempId);
            if (exception == null) {
                throw new NotFoundException("TEMP_EXCEPTION_NOT_FOUND");
            }
            if (exception.getState() == SslTempException.State.EXPIRED) {
                throw new ServiceException(HttpResponseStatus.GONE, "TEMP_EXCEPTION_EXPIRED");
            }
            if (exception.getState() == SslTempException.State.REVOKED) {
                return exception.copy();
            }
            StoreSnapshot storesBefore = snapshotStoresLocked();
            Map<String, Object> before = snapshotTemp(exception);
            exception.setState(SslTempException.State.REVOKED);
            exception.setRevokedAt(clock.instant());
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            String auditId = nextId("audit", auditIds(audit));
            audit.add(newAuditEntry(auditId, ACTION_TEMP_REVOKE, exception.getId(), exception.getHost(),
                    exception.getDeviceIds(), actorRef, before, clock.instant()));
            saveTempLocked(temp);
            saveAuditLocked(audit);
            syncArtifactsOrRollbackLocked(storesBefore);
            return exception.copy();
        }
    }

    public SslExactExceptionResult createExact(SslExactExceptionRequest request, String actorRef) {
        if (request == null) {
            throw new BadRequestException("REQUEST_REQUIRED");
        }
        SslExceptionHostValidator.NormalizedHost normalized =
                SslExceptionHostValidator.normalize(request.getHost(), true);
        String label = normalizeLabel(request.getLabel());
        synchronized (lock) {
            List<SslExactException> exact = loadExactLocked();
            for (SslExactException existing : exact) {
                if (existing != null && existing.isEnabled() && Objects.equals(existing.getHost(), normalized.host())) {
                    return new SslExactExceptionResult(existing.copy(), existing.getAuditId());
                }
            }
            if (exact.size() >= MAX_EXACT_EXCEPTIONS) {
                throw new ConflictException("EXACT_EXCEPTION_LIMIT");
            }
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            StoreSnapshot storesBefore = snapshotStoresLocked();
            String auditId = nextId("audit", auditIds(audit));
            SslExactException exception = new SslExactException();
            exception.setId(nextId("exact", idsWithAudit(exactIds(exact), audit)));
            exception.setHost(normalized.host());
            exception.setLabel(label);
            exception.setCreatedBy(boundText(actorRef));
            exception.setCreatedAt(clock.instant());
            exception.setEnabled(true);
            exception.setAuditId(auditId);
            audit.add(newAuditEntry(auditId, ACTION_EXACT_CREATE, exception.getId(), exception.getHost(),
                    List.of(), actorRef, null, clock.instant()));
            exact.add(exception);
            saveExactLocked(exact);
            saveAuditLocked(audit);
            syncArtifactsOrRollbackLocked(storesBefore);
            return new SslExactExceptionResult(exception.copy(), auditId);
        }
    }

    public SslExactException deleteExact(String id, String actorRef) {
        String exactId = requireId(id, "EXACT_ID_REQUIRED");
        synchronized (lock) {
            List<SslExactException> exact = loadExactLocked();
            SslExactException existing = findExact(exact, exactId);
            if (existing == null) {
                throw new NotFoundException("EXACT_EXCEPTION_NOT_FOUND");
            }
            StoreSnapshot storesBefore = snapshotStoresLocked();
            Map<String, Object> before = snapshotExact(existing);
            exact.remove(existing);
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            String auditId = nextId("audit", auditIds(audit));
            audit.add(newAuditEntry(auditId, ACTION_EXACT_DELETE, existing.getId(), existing.getHost(),
                    List.of(), actorRef, before, clock.instant()));
            saveExactLocked(exact);
            saveAuditLocked(audit);
            syncArtifactsOrRollbackLocked(storesBefore);
            return existing.copy();
        }
    }

    public void dismissSuggestion(String key, String actorRef) {
        String normalizedKey = normalizeSuggestionKey(key);
        synchronized (lock) {
            List<SslSuggestionDismissal> dismissals = loadDismissalsLocked();
            SslSuggestionDismissal existing = findDismissal(dismissals, normalizedKey);
            if (existing == null && dismissals.size() >= MAX_DISMISSALS) {
                throw new ConflictException("DISMISSAL_LIMIT");
            }
            Map<String, Object> before = existing == null ? null : snapshotDismissal(existing);
            Instant now = clock.instant();
            if (existing == null) {
                dismissals.add(new SslSuggestionDismissal(normalizedKey, now));
            } else {
                existing.setDismissedAt(now);
            }
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            String auditId = nextId("audit", auditIds(audit));
            audit.add(newAuditEntry(auditId, ACTION_DISMISS, normalizedKey,
                    normalizedKey.startsWith("module:") ? null : normalizedKey,
                    List.of(), actorRef, before, now));
            saveDismissalsLocked(dismissals);
            saveAuditLocked(audit);
        }
    }

    public void undismissSuggestion(String key, String actorRef) {
        String normalizedKey = normalizeSuggestionKey(key);
        synchronized (lock) {
            List<SslSuggestionDismissal> dismissals = loadDismissalsLocked();
            SslSuggestionDismissal existing = findDismissal(dismissals, normalizedKey);
            if (existing == null) {
                return;
            }
            Map<String, Object> before = snapshotDismissal(existing);
            dismissals.remove(existing);
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            String auditId = nextId("audit", auditIds(audit));
            audit.add(newAuditEntry(auditId, ACTION_UNDISMISS, normalizedKey,
                    normalizedKey.startsWith("module:") ? null : normalizedKey,
                    List.of(), actorRef, before, clock.instant()));
            saveDismissalsLocked(dismissals);
            saveAuditLocked(audit);
        }
    }

    public SslUndoResponse undo(String auditId, String actorRef) {
        String id = requireId(auditId, "AUDIT_ID_REQUIRED");
        synchronized (lock) {
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            SslExceptionAuditEntry entry = audit.stream()
                    .filter(e -> e != null && id.equals(e.getId()))
                    .findFirst().orElse(null);
            if (entry == null) {
                throw new NotFoundException("AUDIT_NOT_FOUND");
            }
            Instant now = clock.instant();
            if (entry.isUndone() || (entry.getExpiresAt() != null && !now.isBefore(entry.getExpiresAt()))) {
                throw new ConflictException("UNDO_CONFLICT");
            }
            StoreSnapshot storesBefore = snapshotStoresLocked();
            boolean changedArtifacts = false;
            switch (entry.getAction() == null ? "" : entry.getAction()) {
                case ACTION_TEMP_CREATE -> changedArtifacts = undoTempCreate(entry, now);
                case ACTION_TEMP_REVOKE -> changedArtifacts = undoTempRevoke(entry, now);
                case ACTION_EXACT_CREATE -> changedArtifacts = undoExactCreate(entry);
                case ACTION_EXACT_DELETE -> changedArtifacts = undoExactDelete(entry);
                case ACTION_DISMISS -> undoDismiss(entry, false);
                case ACTION_UNDISMISS -> undoDismiss(entry, true);
                default -> throw new ConflictException("UNDO_CONFLICT");
            }
            entry.setUndone(true);
            entry.setUndoneAt(now);
            saveAuditLocked(audit);
            if (changedArtifacts) {
                syncArtifactsOrRollbackLocked(storesBefore);
            }
            return new SslUndoResponse(entry.getId(), entry.getAction(), entry.getTargetId(), true);
        }
    }

    private boolean undoTempCreate(SslExceptionAuditEntry entry, Instant now) {
        List<SslTempException> temp = loadTempLocked();
        SslTempException exception = findTemp(temp, entry.getTargetId());
        if (exception == null || exception.getState() != SslTempException.State.ACTIVE
                || !Objects.equals(exception.getAuditId(), entry.getId())
                || !Objects.equals(exception.getHost(), entry.getHost())) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        exception.setState(SslTempException.State.REVOKED);
        exception.setRevokedAt(now);
        saveTempLocked(temp);
        return true;
    }

    private boolean undoTempRevoke(SslExceptionAuditEntry entry, Instant now) {
        List<SslTempException> temp = loadTempLocked();
        SslTempException exception = findTemp(temp, entry.getTargetId());
        if (exception == null || exception.getState() != SslTempException.State.REVOKED
                || !Objects.equals(exception.getHost(), entry.getHost())) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        if (exception.getExpiresAt() != null && !now.isBefore(exception.getExpiresAt())) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        List<SslTempException> active = activeTemp(temp);
        boolean duplicateActive = active.stream().anyMatch(activeEntry -> activeEntry != exception
                && Objects.equals(activeEntry.getHost(), exception.getHost())
                && activeEntry.getScope() == exception.getScope()
                && Objects.equals(sorted(activeEntry.getDeviceIds()), sorted(exception.getDeviceIds())));
        if (duplicateActive || active.size() >= MAX_ACTIVE_TEMP) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        long distinctHosts = active.stream().map(SslTempException::getHost).filter(Objects::nonNull).distinct().count();
        boolean hostExists = active.stream().anyMatch(e -> Objects.equals(e.getHost(), exception.getHost()));
        if (!hostExists && distinctHosts >= MAX_TEMP_HOSTS) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        exception.setState(SslTempException.State.ACTIVE);
        exception.setRevokedAt(null);
        saveTempLocked(temp);
        return true;
    }

    private boolean undoExactCreate(SslExceptionAuditEntry entry) {
        List<SslExactException> exact = loadExactLocked();
        SslExactException exception = findExact(exact, entry.getTargetId());
        if (exception == null || !exception.isEnabled()
                || !Objects.equals(exception.getAuditId(), entry.getId())
                || !Objects.equals(exception.getHost(), entry.getHost())) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        exact.remove(exception);
        saveExactLocked(exact);
        return true;
    }

    private boolean undoExactDelete(SslExceptionAuditEntry entry) {
        List<SslExactException> exact = loadExactLocked();
        if (findExact(exact, entry.getTargetId()) != null) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        SslExactException restored = exactFromSnapshot(entry.getBefore());
        if (restored == null) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        boolean hostTaken = exact.stream().anyMatch(e -> e != null && e.isEnabled()
                && Objects.equals(e.getHost(), restored.getHost()));
        if (hostTaken) {
            throw new ConflictException("UNDO_CONFLICT");
        }
        exact.add(restored);
        saveExactLocked(exact);
        return true;
    }

    private void undoDismiss(SslExceptionAuditEntry entry, boolean restore) {
        List<SslSuggestionDismissal> dismissals = loadDismissalsLocked();
        SslSuggestionDismissal existing = findDismissal(dismissals, entry.getTargetId());
        if (restore) {
            if (existing != null) {
                throw new ConflictException("UNDO_CONFLICT");
            }
            SslSuggestionDismissal restored = dismissalFromSnapshot(entry.getBefore());
            if (restored == null || !Objects.equals(restored.getKey(), entry.getTargetId())) {
                throw new ConflictException("UNDO_CONFLICT");
            }
            dismissals.add(restored);
        } else {
            if (existing == null || entry.getCreatedAt() == null
                    || !entry.getCreatedAt().equals(existing.getDismissedAt())) {
                throw new ConflictException("UNDO_CONFLICT");
            }
            dismissals.remove(existing);
        }
        saveDismissalsLocked(dismissals);
    }

    public SslExceptionPreviewView preview(SslExceptionPreviewRequest request) {
        if (request == null) {
            throw new BadRequestException("REQUEST_REQUIRED");
        }
        if (request.getAction() == null || request.getAction().isBlank()) {
            throw new BadRequestException("ACTION_REQUIRED");
        }
        String action = request.getAction().trim().toUpperCase(Locale.ROOT);
        return switch (action) {
            case "TEMP" -> previewTemp(request);
            case "EXACT" -> previewExact(request);
            case "DNS_ALLOW" -> previewDnsAllow(request);
            default -> throw new BadRequestException("INVALID_ACTION");
        };
    }

    private SslExceptionPreviewView previewTemp(SslExceptionPreviewRequest request) {
        SslExceptionHostValidator.NormalizedHost normalized =
                SslExceptionHostValidator.normalize(request.getHost(), false);
        int duration = clampDuration(request.getDurationMinutes());
        List<String> requestedDevices = validateDevices(request.getDeviceIds(), false);
        List<SslTempException.Scope> scope = new ArrayList<>();
        List<String> effectiveIds = new ArrayList<>();
        if (requestedDevices == null) {
            scope.add(SslTempException.Scope.ALL_DEVICES);
            effectiveIds.addAll(allDeviceIds());
        } else {
            scope.add(SslTempException.Scope.DEVICES);
            effectiveIds.addAll(requestedDevices);
        }
        SslExceptionPreviewView view = new SslExceptionPreviewView();
        view.setEffect(tempEffect(normalized.host(), scope.get(0), effectiveIds, duration));
        view.setAffectedDevices(suggestionDevices(effectiveIds));
        List<String> warnings = new ArrayList<>();
        if (sslService != null && !sslService.isSslEnabled()) {
            warnings.add("HTTPS_INSPECTION_DISABLED");
        }
        if (scope.get(0) == SslTempException.Scope.DEVICES) {
            for (String deviceId : effectiveIds) {
                if (deviceAddresses(deviceId).isEmpty()) {
                    warnings.add("DEVICE_NO_IP:" + deviceId);
                }
            }
        }
        if (hasLegacySubdomainCoverage(normalized.host())) {
            warnings.add("LEGACY_SUBDOMAIN_RULE");
        }
        synchronized (lock) {
            List<SslTempException> temp = loadTempLocked();
            for (SslTempException existing : activeTemp(temp)) {
                if (Objects.equals(existing.getHost(), normalized.host())) {
                    Map<String, Object> conflict = new LinkedHashMap<>();
                    conflict.put("type", "EXISTING_TEMP");
                    conflict.put("id", existing.getId());
                    view.getConflicts().add(conflict);
                }
            }
        }
        view.setWarnings(warnings);
        return view;
    }

    private SslExceptionPreviewView previewExact(SslExceptionPreviewRequest request) {
        SslExceptionHostValidator.NormalizedHost normalized =
                SslExceptionHostValidator.normalize(request.getHost(), true);
        SslExceptionPreviewView view = new SslExceptionPreviewView();
        List<String> deviceIds = request.getDeviceIds() == null
                ? allDeviceIds() : validateDevices(request.getDeviceIds(), false);
        if (deviceIds == null) {
            deviceIds = allDeviceIds();
        }
        view.setEffect("TLS inspection disabled permanently for exact host " + normalized.host()
                + " on all devices; DNS/parental/malware filtering stays active; no subdomains.");
        view.setAffectedDevices(suggestionDevices(deviceIds));
        List<String> warnings = new ArrayList<>();
        if (sslService != null && !sslService.isSslEnabled()) {
            warnings.add("HTTPS_INSPECTION_DISABLED");
        }
        if (hasLegacySubdomainCoverage(normalized.host())) {
            warnings.add("LEGACY_SUBDOMAIN_RULE");
        }
        view.setWarnings(warnings);
        synchronized (lock) {
            for (SslExactException existing : loadExactLocked()) {
                if (existing != null && existing.isEnabled() && Objects.equals(existing.getHost(), normalized.host())) {
                    Map<String, Object> conflict = new LinkedHashMap<>();
                    conflict.put("type", "EXISTING_EXACT");
                    conflict.put("id", existing.getId());
                    view.getConflicts().add(conflict);
                }
            }
        }
        return view;
    }

    private SslExceptionPreviewView previewDnsAllow(SslExceptionPreviewRequest request) {
        SslExceptionHostValidator.NormalizedHost normalized =
                SslExceptionHostValidator.normalize(request.getHost(), false);
        List<String> deviceIds = validateDevices(request.getDeviceIds(), false);
        if (deviceIds == null || deviceIds.isEmpty()) {
            deviceIds = allDeviceIds();
        }
        SslExceptionPreviewView view = new SslExceptionPreviewView();
        view.setEffect("DNS allow rule for " + normalized.host()
                + " (no subdomains); TLS inspection stays active.");
        Set<String> affectedIds = new LinkedHashSet<>();
        List<Object> conflicts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean blocked = false;
        boolean requiresConfirmation = false;
        for (String deviceId : deviceIds) {
            CentralDomainRuleRequest ruleRequest = new CentralDomainRuleRequest();
            ruleRequest.setDomain(normalized.host());
            ruleRequest.setAction(CentralDomainRule.Action.ALLOW);
            ruleRequest.setIncludeSubdomains(false);
            ruleRequest.setScope(CentralDomainRule.Scope.DEVICE);
            ruleRequest.setDeviceId(deviceId);
            CentralDomainRulePreview preview = centralDomainRuleService.preview(ruleRequest);
            if (preview != null) {
                blocked |= preview.isBlocked();
                requiresConfirmation |= preview.isRequiresConfirmation();
                if (preview.getAffectedDevices() != null) {
                    for (CentralDomainRulePreview.AffectedDevice device : preview.getAffectedDevices()) {
                        if (device != null && device.getId() != null) {
                            affectedIds.add(device.getId());
                        }
                    }
                }
                if (preview.getConflicts() != null) {
                    conflicts.addAll(preview.getConflicts());
                }
                if (preview.getProtectionRequirements() != null) {
                    for (CentralDomainRulePreview.ProtectionRequirement req : preview.getProtectionRequirements()) {
                        if (req != null && req.getCode() != null && !"CENTRAL_OVERRIDES_LOCAL".equals(req.getCode())
                                && !"MALWARE_PARENTAL_UNCHANGED".equals(req.getCode())) {
                            warnings.add(req.getCode());
                        }
                    }
                }
            }
        }
        warnings.add("HTTPS_TLS_INSPECTION_UNCHANGED");
        view.setAffectedDevices(suggestionDevices(new ArrayList<>(affectedIds)));
        view.setWarnings(warnings);
        view.setConflicts(conflicts);
        view.setBlocked(blocked);
        view.setRequiresConfirmation(requiresConfirmation);
        return view;
    }

    public SslActiveTest getActiveTestForHost(String host) {
        if (host == null) {
            return null;
        }
        synchronized (lock) {
            sweepExpiredAndSyncLocked();
            for (SslTempException exception : activeTemp(loadTempLocked())) {
                if (Objects.equals(exception.getHost(), host)) {
                    return new SslActiveTest(exception);
                }
            }
        }
        return null;
    }

    public List<SslExactException> getEnabledExactExceptions() {
        synchronized (lock) {
            return loadExactLocked().stream()
                    .filter(e -> e != null && e.isEnabled())
                    .map(SslExactException::copy)
                    .collect(Collectors.toList());
        }
    }

    public List<SslExactException> getExactExceptionsForBackup() {
        synchronized (lock) {
            return loadExactLocked();
        }
    }

    public List<SslTempException> getTempExceptionsForBackup() {
        synchronized (lock) {
            return loadTempLocked();
        }
    }

    public List<SslSuggestionDismissal> getDismissalsForBackup() {
        synchronized (lock) {
            return loadDismissalsLocked();
        }
    }

    public List<SslExceptionAuditEntry> getAuditEntriesForBackup() {
        synchronized (lock) {
            return loadAuditLocked();
        }
    }

    /**
     * Consistent single-lock snapshot for v7 export. Stale inactive temp
     * entries beyond the 24 h/100 retention window are omitted (as the normal
     * retention sweep would remove them) and exact/dismissal/audit lists are
     * bounded so a fresh valid export always validates without partial-import
     * warnings on restore.
     */
    public BackupSnapshot getBackupSnapshot() {
        synchronized (lock) {
            Instant now = clock.instant();
            List<SslExactException> exact = loadExactLocked();
            if (exact.size() > MAX_EXACT_EXCEPTIONS) {
                exact = new ArrayList<>(exact.subList(0, MAX_EXACT_EXCEPTIONS));
            }
            List<SslTempException> temp = loadTempLocked();
            List<SslTempException> active = new ArrayList<>();
            List<SslTempException> inactive = new ArrayList<>();
            Instant cutoff = now.minus(UNDO_WINDOW);
            for (SslTempException entry : temp) {
                if (entry == null) {
                    continue;
                }
                if (entry.getState() == SslTempException.State.ACTIVE) {
                    active.add(entry);
                } else {
                    Instant stamp = inactiveTimestamp(entry);
                    if (stamp != null && stamp.isBefore(cutoff)) {
                        continue;
                    }
                    inactive.add(entry);
                }
            }
            inactive.sort(Comparator
                    .comparing(SslExceptionService::inactiveTimestamp, Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(SslTempException::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(SslTempException::getId, Comparator.nullsFirst(String::compareTo)));
            while (inactive.size() > MAX_INACTIVE_TEMP) {
                inactive.remove(0);
            }
            List<SslTempException> exportedTemp = new ArrayList<>(active);
            exportedTemp.addAll(inactive);
            List<SslSuggestionDismissal> dismissals = loadDismissalsLocked();
            if (dismissals.size() > MAX_DISMISSALS) {
                dismissals = new ArrayList<>(dismissals.subList(0, MAX_DISMISSALS));
            }
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            audit.sort(Comparator
                    .comparing(SslExceptionAuditEntry::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(SslExceptionAuditEntry::getId, Comparator.nullsLast(String::compareTo)));
            while (audit.size() > MAX_AUDIT_ENTRIES) {
                audit.remove(0);
            }
            return new BackupSnapshot(exact, exportedTemp, dismissals, audit);
        }
    }

    public static final class BackupSnapshot {
        private final List<SslExactException> exactExceptions;
        private final List<SslTempException> tempExceptions;
        private final List<SslSuggestionDismissal> dismissals;
        private final List<SslExceptionAuditEntry> auditEntries;

        private BackupSnapshot(List<SslExactException> exactExceptions,
                               List<SslTempException> tempExceptions,
                               List<SslSuggestionDismissal> dismissals,
                               List<SslExceptionAuditEntry> auditEntries) {
            this.exactExceptions = exactExceptions == null ? new ArrayList<>() : exactExceptions;
            this.tempExceptions = tempExceptions == null ? new ArrayList<>() : tempExceptions;
            this.dismissals = dismissals == null ? new ArrayList<>() : dismissals;
            this.auditEntries = auditEntries == null ? new ArrayList<>() : auditEntries;
        }

        public List<SslExactException> getExactExceptions() {
            return exactExceptions;
        }

        public List<SslTempException> getTempExceptions() {
            return tempExceptions;
        }

        public List<SslSuggestionDismissal> getDismissals() {
            return dismissals;
        }

        public List<SslExceptionAuditEntry> getAuditEntries() {
            return auditEntries;
        }
    }

    /**
     * Validates and normalizes a restored backup snapshot without modifying
     * the stores. Returns the number of invalid/over-cap/filtered entries that
     * would be dropped on restore.
     */
    public int validateBackupRestore(List<SslExactException> exactExceptions,
                                     List<SslTempException> tempExceptions,
                                     List<SslSuggestionDismissal> dismissals,
                                     List<SslExceptionAuditEntry> auditEntries) {
        synchronized (lock) {
            return normalizeBackupStateLocked(exactExceptions, tempExceptions, dismissals, auditEntries).dropped;
        }
    }

    /**
     * Replaces the HTTPS exception stores with the validated backup snapshot,
     * regenerates the Squid exact/temp ACL artifacts and triggers a reload.
     * All four store saves and artifact updates are rolled back together on
     * failure. Returns the number of dropped/filtered entries.
     */
    public int restoreBackupState(List<SslExactException> exactExceptions,
                                  List<SslTempException> tempExceptions,
                                  List<SslSuggestionDismissal> dismissals,
                                  List<SslExceptionAuditEntry> auditEntries) {
        synchronized (lock) {
            NormalizedBackupState normalized = normalizeBackupStateLocked(
                    exactExceptions, tempExceptions, dismissals, auditEntries);
            StoreSnapshot before = snapshotStoresLocked();
            try {
                saveExactLocked(normalized.exact);
                saveTempLocked(normalized.temp);
                saveDismissalsLocked(normalized.dismissals);
                saveAuditLocked(normalized.audit);
                regenerateAclArtifactsLocked();
                if (squidReloadingService != null) {
                    squidReloadingService.tellSquidToReloadConfig();
                }
            } catch (RuntimeException e) {
                try {
                    restoreStoresLocked(before);
                } catch (RuntimeException restoreStoreError) {
                    artifactRetryRequired = true;
                    LOG.error("Could not restore SSL exception stores after backup rollback: {}",
                            restoreStoreError.getMessage());
                }
                try {
                    regenerateAclArtifactsLocked();
                } catch (RuntimeException restoreError) {
                    artifactRetryRequired = true;
                    LOG.error("Could not restore SSL exception ACL artifacts after backup rollback: {}",
                            restoreError.getMessage());
                }
                throw e;
            }
            return normalized.dropped;
        }
    }

    private NormalizedBackupState normalizeBackupStateLocked(List<SslExactException> exactInput,
                                                              List<SslTempException> tempInput,
                                                              List<SslSuggestionDismissal> dismissalInput,
                                                              List<SslExceptionAuditEntry> auditInput) {
        Instant now = clock.instant();
        NormalizedBackupState result = new NormalizedBackupState();
        Set<String> reservedIds = new HashSet<>();
        if (auditInput != null) {
            for (SslExceptionAuditEntry entry : auditInput) {
                if (entry != null && entry.getTargetId() != null && !entry.getTargetId().trim().isEmpty()) {
                    String targetId = entry.getTargetId().trim();
                    if (targetId.length() <= MAX_TARGET_ID_LENGTH) {
                        reservedIds.add(targetId);
                    }
                }
            }
        }

        List<SslExactException> exact = new ArrayList<>();
        Set<String> exactIds = new HashSet<>();
        Set<String> exactHosts = new HashSet<>();
        if (exactInput != null) {
            for (SslExactException raw : exactInput) {
                if (raw == null) {
                    result.dropped++;
                    continue;
                }
                try {
                    SslExceptionHostValidator.NormalizedHost normalized =
                            SslExceptionHostValidator.normalize(raw.getHost(), true);
                    String label = trimToNull(raw.getLabel());
                    if (label != null && label.length() > MAX_LABEL_LENGTH) {
                        throw new BadRequestException("LABEL_TOO_LONG");
                    }
                    String id = boundedNullable(raw.getId(), MAX_ID_LENGTH);
                    if (id == null) {
                        id = nextId("exact", reservedIds);
                    }
                    if (!exactIds.add(id)) {
                        result.dropped++;
                        continue;
                    }
                    if (raw.isEnabled() && !exactHosts.add(normalized.host())) {
                        exactIds.remove(id);
                        result.dropped++;
                        continue;
                    }
                    if (exact.size() >= MAX_EXACT_EXCEPTIONS) {
                        exactIds.remove(id);
                        result.dropped++;
                        continue;
                    }
                    String createdBy = boundedNullable(raw.getCreatedBy(), MAX_TEXT_LENGTH);
                    String auditId = boundedNullable(raw.getAuditId(), MAX_ID_LENGTH);
                    boolean adjusted = false;
                    Instant createdAt = raw.getCreatedAt();
                    if (createdAt == null) {
                        createdAt = now;
                        adjusted = true;
                    } else if (createdAt.isAfter(now)) {
                        createdAt = now;
                        adjusted = true;
                    }
                    if (adjusted) {
                        result.dropped++;
                    }
                    reservedIds.add(id);
                    SslExactException copy = new SslExactException();
                    copy.setId(id);
                    copy.setHost(normalized.host());
                    copy.setLabel(label);
                    copy.setCreatedBy(createdBy);
                    copy.setCreatedAt(createdAt);
                    copy.setEnabled(raw.isEnabled());
                    copy.setAuditId(auditId);
                    exact.add(copy);
                } catch (RuntimeException e) {
                    result.dropped++;
                    LOG.warn("Skipping invalid HTTPS exact exception entry during backup restore");
                }
            }
        }

        List<SslTempException> activeCandidates = new ArrayList<>();
        List<SslTempException> inactiveCandidates = new ArrayList<>();
        Set<String> tempIds = new HashSet<>();
        if (tempInput != null) {
            for (SslTempException raw : tempInput) {
                if (raw == null) {
                    result.dropped++;
                    continue;
                }
                try {
                    SslExceptionHostValidator.NormalizedHost normalized =
                            SslExceptionHostValidator.normalize(raw.getHost(), false);
                    SslTempException.Scope scope = raw.getScope() == null
                            ? SslTempException.Scope.ALL_DEVICES : raw.getScope();
                    SslTempException.State state = raw.getState() == null
                            ? SslTempException.State.ACTIVE : raw.getState();
                    List<String> deviceIds;
                    if (scope == SslTempException.Scope.ALL_DEVICES) {
                        deviceIds = new ArrayList<>();
                        if (!raw.getDeviceIds().isEmpty()) {
                            result.dropped++;
                        }
                    } else {
                        int[] invalidDevices = new int[1];
                        deviceIds = normalizeDeviceIds(raw.getDeviceIds(), invalidDevices);
                        if (invalidDevices[0] > 0) {
                            result.dropped += invalidDevices[0];
                        }
                        if (deviceIds.isEmpty()) {
                            result.dropped++;
                            continue;
                        }
                    }
                    String id = boundedNullable(raw.getId(), MAX_ID_LENGTH);
                    if (id == null) {
                        id = nextId("tmp", reservedIds);
                    }
                    if (!tempIds.add(id)) {
                        result.dropped++;
                        continue;
                    }
                    String source = boundedNullable(raw.getSource(), MAX_TEXT_LENGTH);
                    String createdBy = boundedNullable(raw.getCreatedBy(), MAX_TEXT_LENGTH);
                    String auditId = boundedNullable(raw.getAuditId(), MAX_ID_LENGTH);

                    boolean adjusted = false;
                    Instant createdAt = raw.getCreatedAt();
                    Instant expiresAt = raw.getExpiresAt();
                    Instant revokedAt = raw.getRevokedAt();
                    if (createdAt == null) {
                        createdAt = now;
                        adjusted = true;
                    } else if (createdAt.isAfter(now)) {
                        createdAt = now;
                        adjusted = true;
                    }
                    if (expiresAt == null) {
                        expiresAt = createdAt.plus(Duration.ofMinutes(DEFAULT_DURATION_MINUTES));
                        adjusted = true;
                    }
                    Duration duration = Duration.between(createdAt, expiresAt);
                    if (duration.compareTo(Duration.ofMinutes(MIN_DURATION_MINUTES)) < 0) {
                        expiresAt = createdAt.plus(Duration.ofMinutes(MIN_DURATION_MINUTES));
                        adjusted = true;
                    } else if (duration.compareTo(Duration.ofMinutes(MAX_DURATION_MINUTES)) > 0) {
                        expiresAt = createdAt.plus(Duration.ofMinutes(MAX_DURATION_MINUTES));
                        adjusted = true;
                    }
                    // ACTIVE: createdAt <= now, so expiresAt <= createdAt + 60 min <= now + 60 min.
                    if (state == SslTempException.State.EXPIRED && expiresAt.isAfter(now)) {
                        expiresAt = now;
                        adjusted = true;
                    }
                    if (revokedAt != null && revokedAt.isAfter(now)) {
                        revokedAt = now;
                        adjusted = true;
                    }
                    if (state == SslTempException.State.REVOKED && revokedAt == null) {
                        revokedAt = expiresAt.isBefore(now) ? expiresAt : now;
                        adjusted = true;
                    }
                    if (adjusted) {
                        result.dropped++;
                    }
                    if (state == SslTempException.State.ACTIVE && !expiresAt.isAfter(now)) {
                        state = SslTempException.State.EXPIRED;
                    }
                    reservedIds.add(id);
                    SslTempException copy = new SslTempException();
                    copy.setId(id);
                    copy.setHost(normalized.host());
                    copy.setScope(scope);
                    copy.setDeviceIds(new ArrayList<>(deviceIds));
                    copy.setCreatedAt(createdAt);
                    copy.setExpiresAt(expiresAt);
                    copy.setState(state);
                    copy.setSource(source);
                    copy.setCreatedBy(createdBy);
                    copy.setRevokedAt(revokedAt);
                    copy.setAuditId(auditId);
                    if (state == SslTempException.State.ACTIVE) {
                        activeCandidates.add(copy);
                    } else {
                        inactiveCandidates.add(copy);
                    }
                } catch (RuntimeException e) {
                    result.dropped++;
                    LOG.warn("Skipping invalid HTTPS temporary exception entry during backup restore");
                }
            }
        }

        activeCandidates.sort(Comparator
                .comparing(SslTempException::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(SslTempException::getId, Comparator.nullsLast(String::compareTo)));
        List<SslTempException> keptActive = new ArrayList<>();
        Set<String> activeKeys = new HashSet<>();
        Set<String> activeHosts = new HashSet<>();
        for (SslTempException candidate : activeCandidates) {
            if (!activeKeys.add(tempDedupeKey(candidate))) {
                result.dropped++;
                continue;
            }
            if (keptActive.size() >= MAX_ACTIVE_TEMP) {
                result.dropped++;
                continue;
            }
            if (!activeHosts.contains(candidate.getHost()) && activeHosts.size() >= MAX_TEMP_HOSTS) {
                result.dropped++;
                continue;
            }
            activeHosts.add(candidate.getHost());
            keptActive.add(candidate);
        }

        inactiveCandidates.sort(Comparator
                .comparing(SslExceptionService::inactiveTimestamp, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(SslTempException::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(SslTempException::getId, Comparator.nullsLast(String::compareTo)));
        Instant cutoff = now.minus(UNDO_WINDOW);
        List<SslTempException> retainedInactive = new ArrayList<>();
        for (SslTempException candidate : inactiveCandidates) {
            Instant stamp = inactiveTimestamp(candidate);
            if (stamp != null && stamp.isBefore(cutoff)) {
                result.dropped++;
            } else {
                retainedInactive.add(candidate);
            }
        }
        while (retainedInactive.size() > MAX_INACTIVE_TEMP) {
            retainedInactive.remove(0);
            result.dropped++;
        }

        Map<String, SslSuggestionDismissal> dismissalsByKey = new LinkedHashMap<>();
        if (dismissalInput != null) {
            for (SslSuggestionDismissal raw : dismissalInput) {
                if (raw == null) {
                    result.dropped++;
                    continue;
                }
                try {
                    String key = normalizeSuggestionKey(raw.getKey());
                    if (key.length() > MAX_TARGET_ID_LENGTH) {
                        throw new BadRequestException("KEY_TOO_LONG");
                    }
                    boolean adjusted = false;
                    Instant dismissedAt = raw.getDismissedAt();
                    if (dismissedAt == null) {
                        dismissedAt = now;
                        adjusted = true;
                    } else if (dismissedAt.isAfter(now)) {
                        dismissedAt = now;
                        adjusted = true;
                    }
                    SslSuggestionDismissal existing = dismissalsByKey.get(key);
                    if (existing == null) {
                        if (dismissalsByKey.size() >= MAX_DISMISSALS) {
                            result.dropped++;
                            continue;
                        }
                        dismissalsByKey.put(key, new SslSuggestionDismissal(key, dismissedAt));
                        if (adjusted) {
                            result.dropped++;
                        }
                    } else if (dismissedAt.isAfter(existing.getDismissedAt())) {
                        dismissalsByKey.put(key, new SslSuggestionDismissal(key, dismissedAt));
                        if (adjusted) {
                            result.dropped++;
                        }
                    } else if (!dismissedAt.equals(existing.getDismissedAt())) {
                        result.dropped++;
                    }
                } catch (RuntimeException e) {
                    result.dropped++;
                    LOG.warn("Skipping invalid HTTPS suggestion dismissal during backup restore");
                }
            }
        }
        List<SslSuggestionDismissal> dismissals = new ArrayList<>(dismissalsByKey.values());
        dismissals.sort(Comparator.comparing(SslSuggestionDismissal::getKey, Comparator.nullsLast(String::compareTo)));

        List<SslExceptionAuditEntry> audit = new ArrayList<>();
        Set<String> auditIds = new HashSet<>();
        if (auditInput != null) {
            for (SslExceptionAuditEntry raw : auditInput) {
                if (raw == null) {
                    result.dropped++;
                    continue;
                }
                String action = trimToNull(raw.getAction());
                if (action == null || !AUDIT_ACTIONS.contains(action)) {
                    result.dropped++;
                    continue;
                }
                String id;
                try {
                    id = boundedNullable(raw.getId(), MAX_ID_LENGTH);
                } catch (RuntimeException e) {
                    result.dropped++;
                    continue;
                }
                if (id == null || !auditIds.add(id)) {
                    result.dropped++;
                    continue;
                }
                String targetId;
                try {
                    targetId = boundedNullable(raw.getTargetId(), MAX_TARGET_ID_LENGTH);
                } catch (RuntimeException e) {
                    auditIds.remove(id);
                    result.dropped++;
                    continue;
                }
                if (targetId == null) {
                    auditIds.remove(id);
                    result.dropped++;
                    continue;
                }
                boolean dismissAction = ACTION_DISMISS.equals(action) || ACTION_UNDISMISS.equals(action);
                if (dismissAction) {
                    try {
                        targetId = normalizeSuggestionKey(targetId);
                        if (targetId.length() > MAX_TARGET_ID_LENGTH) {
                            throw new BadRequestException("KEY_TOO_LONG");
                        }
                    } catch (RuntimeException e) {
                        auditIds.remove(id);
                        result.dropped++;
                        continue;
                    }
                } else if (targetId.length() > MAX_ID_LENGTH) {
                    auditIds.remove(id);
                    result.dropped++;
                    continue;
                }
                boolean moduleKey = dismissAction && targetId.startsWith("module:");
                String host = null;
                try {
                    if (!dismissAction) {
                        boolean allowIp = ACTION_EXACT_CREATE.equals(action) || ACTION_EXACT_DELETE.equals(action);
                        host = SslExceptionHostValidator.normalize(raw.getHost(), allowIp).host();
                    } else if (!moduleKey) {
                        host = targetId;
                    }
                } catch (RuntimeException e) {
                    auditIds.remove(id);
                    result.dropped++;
                    continue;
                }
                String actorRef;
                try {
                    actorRef = boundedNullable(raw.getActorRef(), MAX_TEXT_LENGTH);
                } catch (RuntimeException e) {
                    auditIds.remove(id);
                    result.dropped++;
                    continue;
                }
                int[] invalidDevices = new int[1];
                List<String> deviceIds = normalizeDeviceIds(raw.getDeviceIds(), invalidDevices);
                if (invalidDevices[0] > 0) {
                    result.dropped += invalidDevices[0];
                }
                Map<String, Object> before = sanitizeAuditBefore(
                        raw.getBefore(), action, targetId, host, now);
                if (raw.getBefore() != null && before == null) {
                    auditIds.remove(id);
                    result.dropped++;
                    continue;
                }
                boolean adjusted = false;
                Instant createdAt = raw.getCreatedAt();
                if (createdAt == null) {
                    createdAt = now;
                    adjusted = true;
                } else if (createdAt.isAfter(now)) {
                    createdAt = now;
                    adjusted = true;
                }
                Instant maxUndoExpiry = createdAt.plus(UNDO_WINDOW);
                Instant expiresAt = raw.getExpiresAt();
                if (expiresAt == null) {
                    expiresAt = maxUndoExpiry;
                    adjusted = true;
                } else if (expiresAt.isAfter(maxUndoExpiry)) {
                    expiresAt = maxUndoExpiry;
                    adjusted = true;
                } else if (expiresAt.isBefore(createdAt)) {
                    expiresAt = maxUndoExpiry;
                    adjusted = true;
                }
                Instant undoneAt = raw.getUndoneAt();
                if (undoneAt != null && undoneAt.isAfter(now)) {
                    undoneAt = now;
                    adjusted = true;
                }
                if (adjusted) {
                    result.dropped++;
                }
                SslExceptionAuditEntry copy = new SslExceptionAuditEntry();
                copy.setId(id);
                copy.setAction(action);
                copy.setTargetId(targetId);
                copy.setHost(host);
                copy.setDeviceIds(deviceIds);
                copy.setCreatedAt(createdAt);
                copy.setActorRef(actorRef);
                copy.setBefore(before);
                copy.setUndone(raw.isUndone());
                copy.setUndoneAt(undoneAt);
                copy.setExpiresAt(expiresAt);
                audit.add(copy);
            }
        }
        audit.sort(Comparator
                .comparing(SslExceptionAuditEntry::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(SslExceptionAuditEntry::getId, Comparator.nullsLast(String::compareTo)));
        while (audit.size() > MAX_AUDIT_ENTRIES) {
            audit.remove(0);
            result.dropped++;
        }

        result.exact = exact;
        result.temp = new ArrayList<>(keptActive);
        result.temp.addAll(retainedInactive);
        result.dismissals = dismissals;
        result.audit = audit;
        return result;
    }

    private List<String> normalizeDeviceIds(List<String> rawDeviceIds, int[] invalidCount) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        if (rawDeviceIds != null) {
            for (String rawDeviceId : rawDeviceIds) {
                if (normalized.size() >= MAX_DEVICE_IDS) {
                    invalidCount[0]++;
                    continue;
                }
                String deviceId = trimToNull(rawDeviceId);
                if (deviceId == null || deviceId.length() > MAX_ID_LENGTH) {
                    invalidCount[0]++;
                    continue;
                }
                normalized.add(deviceId);
            }
        }
        return new ArrayList<>(normalized);
    }

    private String tempDedupeKey(SslTempException exception) {
        String devices = exception.getScope() == SslTempException.Scope.DEVICES
                ? String.join(",", sorted(exception.getDeviceIds())) : "";
        return (exception.getHost() == null ? "" : exception.getHost())
                + "|" + (exception.getScope() == null ? "" : exception.getScope().name())
                + "|" + devices;
    }

    private Map<String, Object> sanitizeAuditBefore(Map<String, Object> before, String action,
                                                     String targetId, String auditHost, Instant now) {
        if (before == null) {
            return null;
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        boolean hasId = false;
        boolean hasHost = false;
        boolean hasKey = false;
        for (Map.Entry<String, Object> entry : before.entrySet()) {
            String key = entry.getKey();
            if (key == null || !AUDIT_SNAPSHOT_KEYS.contains(key)) {
                return null;
            }
            Object value = entry.getValue();
            switch (key) {
                case "host" -> {
                    if (!(value instanceof String hostValue)) {
                        return null;
                    }
                    boolean allowIp = ACTION_EXACT_DELETE.equals(action);
                    try {
                        sanitized.put(key, SslExceptionHostValidator.normalize(hostValue, allowIp).host());
                    } catch (RuntimeException e) {
                        return null;
                    }
                    hasHost = true;
                }
                case "id" -> {
                    if (!(value instanceof String idValue)) {
                        return null;
                    }
                    String idText = idValue.trim();
                    if (idText.isEmpty() || idText.length() > MAX_ID_LENGTH) {
                        return null;
                    }
                    sanitized.put(key, idText);
                    hasId = true;
                }
                case "label" -> {
                    if (value == null) {
                        sanitized.put(key, null);
                    } else if (value instanceof String labelValue) {
                        String labelText = labelValue.trim();
                        if (labelText.length() > MAX_LABEL_LENGTH) {
                            return null;
                        }
                        sanitized.put(key, labelText.isEmpty() ? null : labelText);
                    } else {
                        return null;
                    }
                }
                case "createdBy", "auditId", "source" -> {
                    int max = "auditId".equals(key) ? MAX_ID_LENGTH : MAX_TEXT_LENGTH;
                    if (value == null) {
                        sanitized.put(key, null);
                    } else if (value instanceof String textValue) {
                        String text = textValue.trim();
                        if (text.length() > max) {
                            return null;
                        }
                        sanitized.put(key, text.isEmpty() ? null : text);
                    } else {
                        return null;
                    }
                }
                case "enabled" -> {
                    if (!(value instanceof Boolean)) {
                        return null;
                    }
                    sanitized.put(key, value);
                }
                case "scope" -> {
                    if (!(value instanceof String scopeValue)) {
                        return null;
                    }
                    try {
                        SslTempException.Scope.valueOf(scopeValue);
                    } catch (IllegalArgumentException e) {
                        return null;
                    }
                    sanitized.put(key, scopeValue);
                }
                case "state" -> {
                    if (!(value instanceof String stateValue)) {
                        return null;
                    }
                    try {
                        SslTempException.State.valueOf(stateValue);
                    } catch (IllegalArgumentException e) {
                        return null;
                    }
                    sanitized.put(key, stateValue);
                }
                case "key" -> {
                    if (!(value instanceof String keyValue)) {
                        return null;
                    }
                    try {
                        String normalizedKey = normalizeSuggestionKey(keyValue);
                        if (normalizedKey.length() > MAX_TARGET_ID_LENGTH) {
                            return null;
                        }
                        sanitized.put(key, normalizedKey);
                    } catch (RuntimeException e) {
                        return null;
                    }
                    hasKey = true;
                }
                case "deviceIds" -> {
                    if (!(value instanceof List<?> deviceList) || deviceList.size() > MAX_DEVICE_IDS) {
                        return null;
                    }
                    LinkedHashSet<String> deviceIds = new LinkedHashSet<>();
                    for (Object deviceValue : deviceList) {
                        if (!(deviceValue instanceof String deviceText)) {
                            return null;
                        }
                        String deviceId = deviceText.trim();
                        if (deviceId.isEmpty() || deviceId.length() > MAX_ID_LENGTH) {
                            return null;
                        }
                        deviceIds.add(deviceId);
                    }
                    sanitized.put(key, new ArrayList<>(deviceIds));
                }
                case "createdAt", "expiresAt", "revokedAt", "dismissedAt" -> {
                    if (value == null) {
                        sanitized.put(key, null);
                        continue;
                    }
                    Instant instant;
                    if (value instanceof Number number) {
                        try {
                            instant = Instant.ofEpochMilli(number.longValue());
                        } catch (RuntimeException e) {
                            return null;
                        }
                    } else if (value instanceof String text) {
                        try {
                            instant = Instant.parse(text.trim());
                        } catch (RuntimeException e) {
                            return null;
                        }
                    } else {
                        return null;
                    }
                    if ("createdAt".equals(key) || "revokedAt".equals(key) || "dismissedAt".equals(key)) {
                        if (instant.isAfter(now)) {
                            return null;
                        }
                    } else if ("expiresAt".equals(key)) {
                        if (instant.isAfter(now.plus(Duration.ofMinutes(MAX_DURATION_MINUTES)))) {
                            return null;
                        }
                    }
                    sanitized.put(key, instant.toEpochMilli());
                }
                default -> {
                    return null;
                }
            }
        }
        boolean exactSnapshot = ACTION_EXACT_DELETE.equals(action);
        boolean tempSnapshot = ACTION_TEMP_REVOKE.equals(action)
                || ACTION_RECORDING_DISABLED.equals(action);
        boolean dismissSnapshot = ACTION_DISMISS.equals(action) || ACTION_UNDISMISS.equals(action);
        if (exactSnapshot) {
            if (!hasId || !hasHost || !sanitized.containsKey("enabled")
                    || !(sanitized.get("enabled") instanceof Boolean)) {
                return null;
            }
            if (!Objects.equals(sanitized.get("id"), targetId)
                    || !Objects.equals(sanitized.get("host"), auditHost)) {
                return null;
            }
        } else if (tempSnapshot) {
            if (!hasId || !hasHost
                    || !Objects.equals(sanitized.get("id"), targetId)
                    || !Objects.equals(sanitized.get("host"), auditHost)) {
                return null;
            }
        } else if (dismissSnapshot) {
            if (!hasKey || !Objects.equals(sanitized.get("key"), targetId)) {
                return null;
            }
            if (sanitized.get("dismissedAt") == null) {
                return null;
            }
        } else if ((ACTION_EXACT_CREATE.equals(action) || ACTION_TEMP_CREATE.equals(action))
                && !before.isEmpty()) {
            return null;
        }
        return sanitized;
    }

    private String boundedNullable(String value, int maxLength) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new BadRequestException("FIELD_TOO_LONG");
        }
        return trimmed;
    }

    private static String boundText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_TEXT_LENGTH
                ? trimmed.substring(0, MAX_TEXT_LENGTH) : trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class NormalizedBackupState {
        private List<SslExactException> exact = new ArrayList<>();
        private List<SslTempException> temp = new ArrayList<>();
        private List<SslSuggestionDismissal> dismissals = new ArrayList<>();
        private List<SslExceptionAuditEntry> audit = new ArrayList<>();
        private int dropped;
    }

    public boolean isDismissed(String key, Instant lastOccurrence) {
        if (key == null) {
            return false;
        }
        synchronized (lock) {
            SslSuggestionDismissal dismissal = findDismissal(loadDismissalsLocked(), key);
            if (dismissal == null) {
                return false;
            }
            return lastOccurrence == null || !dismissal.getDismissedAt().isBefore(lastOccurrence);
        }
    }

    public int occurrenceWindowDays() {
        return WINDOW_DAYS;
    }

    public List<SslSuggestionDevice> suggestionDevices(Collection<String> deviceIds) {
        if (deviceIds == null) {
            return new ArrayList<>();
        }
        List<SslSuggestionDevice> result = new ArrayList<>();
        for (String id : deviceIds) {
            Device device = deviceService == null || id == null ? null : deviceService.getDeviceById(id);
            if (device != null) {
                result.add(new SslSuggestionDevice(device.getId(),
                        device.getName() != null ? device.getName() : device.getId(),
                        device.isSslEnabled(), device.isSslRecordErrorsEnabled()));
            } else {
                result.add(new SslSuggestionDevice(id, id, false, false));
            }
        }
        return result;
    }

    private void revokeActiveTempForRecordingDisabled() {
        synchronized (lock) {
            List<SslTempException> temp = loadTempLocked();
            List<SslTempException> active = activeTemp(temp);
            if (active.isEmpty()) {
                return;
            }
            StoreSnapshot storesBefore = snapshotStoresLocked();
            Instant now = clock.instant();
            List<SslExceptionAuditEntry> audit = loadAuditLocked();
            boolean changed = false;
            for (SslTempException exception : active) {
                Map<String, Object> before = snapshotTemp(exception);
                exception.setState(SslTempException.State.REVOKED);
                exception.setRevokedAt(now);
                String auditId = nextId("audit", auditIds(audit));
                audit.add(newAuditEntry(auditId, ACTION_RECORDING_DISABLED, exception.getId(), exception.getHost(),
                        exception.getDeviceIds(), "system:recording_disabled", before, now));
                changed = true;
            }
            if (changed) {
                saveTempLocked(temp);
                saveAuditLocked(audit);
                syncArtifactsOrRollbackLocked(storesBefore);
            }
        }
    }

    private int clampDuration(Integer requested) {
        if (requested == null) {
            return DEFAULT_DURATION_MINUTES;
        }
        return Math.max(MIN_DURATION_MINUTES, Math.min(MAX_DURATION_MINUTES, requested));
    }

    private int durationFrom(SslTempException exception) {
        if (exception.getCreatedAt() == null || exception.getExpiresAt() == null) {
            return DEFAULT_DURATION_MINUTES;
        }
        return (int) Math.max(MIN_DURATION_MINUTES, Math.min(MAX_DURATION_MINUTES,
                Duration.between(exception.getCreatedAt(), exception.getExpiresAt()).toMinutes()));
    }

    private List<String> validateDevices(List<String> deviceIds, boolean nullMeansAll) {
        if (deviceIds == null) {
            return nullMeansAll ? null : null;
        }
        if (deviceIds.isEmpty()) {
            throw new BadRequestException("DEVICE_REQUIRED");
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String raw : deviceIds) {
            if (raw == null || raw.trim().isEmpty()) {
                throw new BadRequestException("INVALID_DEVICE");
            }
            String id = raw.trim();
            if (id.length() > MAX_ID_LENGTH) {
                throw new BadRequestException("INVALID_DEVICE");
            }
            unique.add(id);
        }
        if (unique.size() > MAX_DEVICE_IDS) {
            throw new BadRequestException("TOO_MANY_DEVICES");
        }
        for (String id : unique) {
            if (deviceService == null || deviceService.getDeviceById(id) == null) {
                throw new BadRequestException("DEVICE_NOT_FOUND");
            }
        }
        return new ArrayList<>(unique);
    }

    private String normalizeLabel(String label) {
        if (label == null || label.trim().isEmpty()) {
            return null;
        }
        String trimmed = label.trim();
        if (trimmed.length() > MAX_LABEL_LENGTH) {
            throw new BadRequestException("LABEL_TOO_LONG");
        }
        return trimmed;
    }

    private String normalizeSuggestionKey(String key) {
        if (key == null || key.trim().isEmpty()) {
            throw new BadRequestException("KEY_REQUIRED");
        }
        String value = key.trim();
        if (value.startsWith("module:")) {
            String id = value.substring("module:".length());
            if (id.isEmpty() || !id.matches("[0-9]+")) {
                throw new BadRequestException("INVALID_KEY");
            }
            return "module:" + id;
        }
        return SslExceptionHostValidator.normalize(value, true).host();
    }

    private String requireId(String id, String code) {
        if (id == null || id.trim().isEmpty()) {
            throw new BadRequestException(code);
        }
        return id.trim();
    }

    private String tempEffect(String host, SslTempException.Scope scope, List<String> deviceIds, int duration) {
        String scopeText = scope == SslTempException.Scope.ALL_DEVICES
                ? "all devices" : deviceIds.size() + " selected device(s)";
        return "TLS inspection disabled for exact host " + host + " on " + scopeText
                + " for " + duration + " minute(s); client retries the app; no subdomains; DNS/parental/malware filtering stays active.";
    }

    private boolean hasLegacySubdomainCoverage(String host) {
        if (appModuleService == null || host == null) {
            return false;
        }
        try {
            List<AppWhitelistModule> modules = appModuleService.getAll();
            if (modules == null) {
                return false;
            }
            for (AppWhitelistModule module : modules) {
                if (module == null || !module.isEnabled() || module.getWhitelistedDomains() == null) {
                    continue;
                }
                if (module.getWhitelistedDomains().stream().anyMatch(entry -> UrlUtils.isSameDomain(entry, host))) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
    }

    private List<String> allDeviceIds() {
        if (deviceService == null) {
            return new ArrayList<>();
        }
        Collection<Device> devices = deviceService.getDevices(false);
        if (devices == null) {
            return new ArrayList<>();
        }
        return devices.stream().filter(Objects::nonNull).map(Device::getId).filter(Objects::nonNull)
                .sorted().collect(Collectors.toList());
    }

    private List<String> deviceAddresses(String deviceId) {
        if (deviceService == null || deviceId == null) {
            return Collections.emptyList();
        }
        Device device = deviceService.getDeviceById(deviceId);
        if (device == null || device.getIpAddresses() == null) {
            return Collections.emptyList();
        }
        return device.getIpAddresses().stream().filter(Objects::nonNull).map(IpAddress::toString)
                .distinct().sorted().collect(Collectors.toList());
    }

    private List<SslTempException> activeTemp(List<SslTempException> temp) {
        Instant now = clock.instant();
        return temp.stream()
                .filter(Objects::nonNull)
                .filter(e -> e.getState() == SslTempException.State.ACTIVE)
                .filter(e -> e.getExpiresAt() == null || e.getExpiresAt().isAfter(now))
                .sorted(Comparator.comparing(SslTempException::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SslTempException::getId, Comparator.nullsLast(String::compareTo)))
                .collect(Collectors.toList());
    }

    private boolean sweepExpiredLocked() {
        List<SslTempException> temp = loadTempLocked();
        Instant now = clock.instant();
        boolean changed = false;
        for (SslTempException exception : temp) {
            if (exception != null && exception.getState() == SslTempException.State.ACTIVE
                    && exception.getExpiresAt() != null && !exception.getExpiresAt().isAfter(now)) {
                exception.setState(SslTempException.State.EXPIRED);
                changed = true;
            }
        }
        if (changed) {
            saveTempLocked(temp);
        }
        return changed;
    }

    private boolean sweepExpiredAndSyncLocked() {
        boolean expired = sweepExpiredLocked();
        if (expired) {
            regenerateAndReloadLocked();
        }
        return expired;
    }

    private boolean pruneInactiveTempLocked() {
        List<SslTempException> temp = loadTempLocked();
        boolean changed = pruneInactiveTempList(temp);
        if (changed) {
            saveTempLocked(temp);
        }
        return changed;
    }

    private boolean pruneInactiveTempList(List<SslTempException> temp) {
        Instant cutoff = clock.instant().minus(UNDO_WINDOW);
        int originalSize = temp.size();
        temp.removeIf(e -> {
            if (e == null || e.getState() == SslTempException.State.ACTIVE) {
                return false;
            }
            Instant stamp = inactiveTimestamp(e);
            return stamp != null && stamp.isBefore(cutoff);
        });
        List<SslTempException> inactive = temp.stream()
                .filter(e -> e != null && e.getState() != SslTempException.State.ACTIVE)
                .sorted(Comparator.comparing(SslExceptionService::inactiveTimestamp,
                                Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(SslTempException::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        while (inactive.size() > MAX_INACTIVE_TEMP) {
            SslTempException oldest = inactive.remove(0);
            temp.remove(oldest);
        }
        temp.removeIf(Objects::isNull);
        return temp.size() != originalSize;
    }

    private static Instant inactiveTimestamp(SslTempException exception) {
        if (exception.getState() == SslTempException.State.REVOKED && exception.getRevokedAt() != null) {
            return exception.getRevokedAt();
        }
        if (exception.getExpiresAt() != null) {
            return exception.getExpiresAt();
        }
        return exception.getCreatedAt();
    }

    private void regenerateAndReloadLocked() {
        if (regenerateAclArtifactsLocked() && squidReloadingService != null) {
            squidReloadingService.tellSquidToReloadConfig();
        }
    }

    private static final class StoreSnapshot {
        private final List<SslExactException> exact;
        private final List<SslTempException> temp;
        private final List<SslSuggestionDismissal> dismissals;
        private final List<SslExceptionAuditEntry> audit;

        private StoreSnapshot(List<SslExactException> exact, List<SslTempException> temp,
                              List<SslSuggestionDismissal> dismissals, List<SslExceptionAuditEntry> audit) {
            this.exact = exact;
            this.temp = temp;
            this.dismissals = dismissals;
            this.audit = audit;
        }
    }

    private StoreSnapshot snapshotStoresLocked() {
        return new StoreSnapshot(loadExactLocked(), loadTempLocked(), loadDismissalsLocked(), loadAuditLocked());
    }

    private void restoreStoresLocked(StoreSnapshot snapshot) {
        saveExactLocked(snapshot.exact);
        saveTempLocked(snapshot.temp);
        saveDismissalsLocked(snapshot.dismissals);
        saveAuditLocked(snapshot.audit);
    }

    private void syncArtifactsOrRollbackLocked(StoreSnapshot before) {
        try {
            regenerateAndReloadLocked();
        } catch (RuntimeException e) {
            restoreStoresLocked(before);
            try {
                regenerateAclArtifactsLocked();
            } catch (RuntimeException restoreError) {
                artifactRetryRequired = true;
                LOG.error("Could not restore SSL exception ACL artifacts after rollback: {}",
                        restoreError.getMessage());
            }
            throw e;
        }
    }

    private void ensureArtifactFilesExist() {
        try {
            Path parent = exactHostAclPath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path ipParent = exactIpAclPath.toAbsolutePath().getParent();
            if (ipParent != null) {
                Files.createDirectories(ipParent);
            }
            Files.createDirectories(tempDirectoryPath);
            if (!Files.exists(exactHostAclPath)) {
                writeAtomic(exactHostAclPath, "");
            }
            if (!Files.exists(exactIpAclPath)) {
                writeAtomic(exactIpAclPath, "");
            }
            Path include = tempDirectoryPath.resolve(TEMP_INCLUDE_NAME);
            if (!Files.exists(include)) {
                writeAtomic(include, "");
            }
        } catch (IOException e) {
            LOG.warn("Could not prepare SSL exception ACL files: {}", e.getMessage());
        }
    }

    private boolean regenerateAclArtifactsLocked() {
        boolean changed = false;
        Map<Path, byte[]> backups = new LinkedHashMap<>();
        try {
            Files.createDirectories(tempDirectoryPath);
            backupArtifact(exactHostAclPath, backups);
            backupArtifact(exactIpAclPath, backups);
            backupArtifact(tempDirectoryPath.resolve(TEMP_INCLUDE_NAME), backups);
            try (var existing = Files.list(tempDirectoryPath)) {
                existing.filter(Files::isRegularFile).forEach(path -> backupArtifactUnchecked(path, backups));
            }
            List<SslExactException> exact = loadExactLocked().stream()
                    .filter(e -> e != null && e.isEnabled() && e.getHost() != null)
                    .sorted(Comparator.comparing(SslExactException::getHost))
                    .collect(Collectors.toList());
            List<String> hostRegexes = new ArrayList<>();
            List<String> ips = new ArrayList<>();
            for (SslExactException entry : exact) {
                if (SslExceptionHostValidator.isIpLiteral(entry.getHost())) {
                    ips.add(entry.getHost());
                } else {
                    hostRegexes.add(SslExceptionHostValidator.exactHostRegex(entry.getHost()));
                }
            }
            changed |= artifactFileWriter.write(exactHostAclPath, linesContent(hostRegexes));
            changed |= artifactFileWriter.write(exactIpAclPath, linesContent(ips));

            List<SslTempException> active = activeTemp(loadTempLocked());
            if (active.size() > MAX_ACTIVE_TEMP) {
                active = new ArrayList<>(active.subList(0, MAX_ACTIVE_TEMP));
            }
            Set<String> expectedFiles = new LinkedHashSet<>();
            expectedFiles.add(TEMP_INCLUDE_NAME);
            List<String> includeLines = new ArrayList<>();
            includeLines.add("# Generated by eBlocker SslExceptionService - do not edit");
            int index = 1;
            for (SslTempException entry : active) {
                String hostFile = "ssl-tmp-host-" + index;
                String regexFileContent = linesContent(List.of(
                        SslExceptionHostValidator.exactHostRegex(entry.getHost())));
                Path hostPath = tempDirectoryPath.resolve(hostFile);
                backupArtifact(hostPath, backups);
                changed |= artifactFileWriter.write(hostPath, regexFileContent);
                expectedFiles.add(hostFile);
                String aclName = "ssl_tmp_host_" + index;
                includeLines.add("acl " + aclName + " ssl::server_name_regex \""
                        + INSTALLED_SQUID_DIR + "/" + hostFile + "\"");
                if (entry.getScope() == SslTempException.Scope.DEVICES) {
                    String devFile = "ssl-tmp-dev-" + index;
                    Set<String> addresses = new LinkedHashSet<>();
                    for (String deviceId : entry.getDeviceIds()) {
                        addresses.addAll(deviceAddresses(deviceId));
                    }
                    Path devPath = tempDirectoryPath.resolve(devFile);
                    backupArtifact(devPath, backups);
                    changed |= artifactFileWriter.write(devPath, linesContent(new ArrayList<>(addresses)));
                    expectedFiles.add(devFile);
                    String devAcl = "ssl_tmp_dev_" + index;
                    includeLines.add("acl " + devAcl + " src \"" + INSTALLED_SQUID_DIR + "/" + devFile + "\"");
                    includeLines.add("ssl_bump splice " + aclName + " " + devAcl + " !parentalcontrolfilter");
                    includeLines.add("ssl_bump splice " + aclName + " " + devAcl
                            + " parentalcontrolfilter !domainblacklist");
                } else {
                    includeLines.add("ssl_bump splice " + aclName + " !parentalcontrolfilter");
                    includeLines.add("ssl_bump splice " + aclName + " parentalcontrolfilter !domainblacklist");
                }
                index++;
            }
            Path includePath = tempDirectoryPath.resolve(TEMP_INCLUDE_NAME);
            backupArtifact(includePath, backups);
            changed |= artifactFileWriter.write(includePath, linesContent(includeLines));
            List<Path> stale = new ArrayList<>();
            try (var stream = Files.list(tempDirectoryPath)) {
                stream.filter(Files::isRegularFile).forEach(path -> {
                    String name = path.getFileName().toString();
                    if (name.startsWith("ssl-tmp-") && !expectedFiles.contains(name)) {
                        stale.add(path);
                    }
                });
            }
            for (Path path : stale) {
                if (Files.deleteIfExists(path)) {
                    changed = true;
                }
            }
            artifactRetryRequired = false;
        } catch (IOException e) {
            restoreArtifactBackups(backups);
            artifactRetryRequired = true;
            LOG.error("Could not regenerate SSL exception ACL artifacts", e);
            throw new ServiceException(HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    "SSL_EXCEPTION_ARTIFACT_FAILED");
        }
        return changed;
    }

    private void backupArtifact(Path path, Map<Path, byte[]> backups) throws IOException {
        if (!backups.containsKey(path)) {
            backups.put(path, Files.exists(path) ? Files.readAllBytes(path) : null);
        }
    }

    private void backupArtifactUnchecked(Path path, Map<Path, byte[]> backups) {
        try {
            backupArtifact(path, backups);
        } catch (IOException e) {
            LOG.debug("Could not back up SSL exception artifact {}: {}", path.getFileName(), e.getMessage());
        }
    }

    private void restoreArtifactBackups(Map<Path, byte[]> backups) {
        for (Map.Entry<Path, byte[]> entry : backups.entrySet()) {
            Path path = entry.getKey();
            byte[] content = entry.getValue();
            try {
                if (content == null) {
                    Files.deleteIfExists(path);
                } else {
                    if (!Files.exists(path) || !java.util.Arrays.equals(Files.readAllBytes(path), content)) {
                        Files.write(path, content);
                    }
                    try {
                        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-r--r--"));
                    } catch (UnsupportedOperationException | IOException ignored) {
                        // Non-POSIX filesystem.
                    }
                }
            } catch (IOException restoreError) {
                LOG.warn("Could not restore SSL exception artifact {}: {}", path.getFileName(),
                        restoreError.getMessage());
            }
        }
    }

    private static String linesContent(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        return String.join("\n", lines) + "\n";
    }

    private boolean writeAtomic(Path path, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        try {
            if (Files.exists(path) && java.util.Arrays.equals(Files.readAllBytes(path), bytes)) {
                return false;
            }
        } catch (IOException ignored) {
            // rewrite below
        }
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(parent, "." + path.getFileName(), ".tmp");
        try {
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-r--r--"));
            } catch (UnsupportedOperationException | IOException ignored) {
                // Non-POSIX filesystem: keep default permissions.
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        return true;
    }

    private SslExceptionAuditEntry newAuditEntry(String id, String action, String targetId, String host,
                                                 List<String> deviceIds, String actorRef,
                                                 Map<String, Object> before, Instant now) {
        SslExceptionAuditEntry entry = new SslExceptionAuditEntry();
        entry.setId(id);
        entry.setAction(action);
        entry.setTargetId(targetId);
        entry.setHost(host);
        entry.setDeviceIds(deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds));
        entry.setCreatedAt(now);
        String boundedActor = boundText(actorRef);
        entry.setActorRef(boundedActor == null ? "adminconsole" : boundedActor);
        entry.setBefore(before);
        entry.setUndone(false);
        entry.setExpiresAt(now.plus(UNDO_WINDOW));
        return entry;
    }

    private Map<String, Object> snapshotExact(SslExactException exception) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", exception.getId());
        snapshot.put("host", exception.getHost());
        snapshot.put("label", exception.getLabel());
        snapshot.put("createdBy", exception.getCreatedBy());
        snapshot.put("createdAt", exception.getCreatedAt() == null ? null : exception.getCreatedAt().toEpochMilli());
        snapshot.put("enabled", exception.isEnabled());
        snapshot.put("auditId", exception.getAuditId());
        return snapshot;
    }

    private SslExactException exactFromSnapshot(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return null;
        }
        SslExactException exception = new SslExactException();
        exception.setId((String) snapshot.get("id"));
        exception.setHost((String) snapshot.get("host"));
        exception.setLabel((String) snapshot.get("label"));
        exception.setCreatedBy((String) snapshot.get("createdBy"));
        exception.setCreatedAt(instantFrom(snapshot.get("createdAt")));
        exception.setEnabled(Boolean.TRUE.equals(snapshot.get("enabled")));
        exception.setAuditId((String) snapshot.get("auditId"));
        return exception.getHost() == null ? null : exception;
    }

    private Map<String, Object> snapshotTemp(SslTempException exception) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", exception.getId());
        snapshot.put("host", exception.getHost());
        snapshot.put("scope", exception.getScope() == null ? null : exception.getScope().name());
        snapshot.put("deviceIds", new ArrayList<>(exception.getDeviceIds()));
        snapshot.put("createdAt", exception.getCreatedAt() == null ? null : exception.getCreatedAt().toEpochMilli());
        snapshot.put("expiresAt", exception.getExpiresAt() == null ? null : exception.getExpiresAt().toEpochMilli());
        snapshot.put("state", exception.getState() == null ? null : exception.getState().name());
        snapshot.put("source", exception.getSource());
        snapshot.put("createdBy", exception.getCreatedBy());
        snapshot.put("revokedAt", exception.getRevokedAt() == null ? null : exception.getRevokedAt().toEpochMilli());
        snapshot.put("auditId", exception.getAuditId());
        return snapshot;
    }

    @SuppressWarnings("unchecked")
    private SslTempException tempFromSnapshot(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return null;
        }
        SslTempException exception = new SslTempException();
        exception.setId((String) snapshot.get("id"));
        exception.setHost((String) snapshot.get("host"));
        Object scope = snapshot.get("scope");
        if (scope instanceof String) {
            exception.setScope(SslTempException.Scope.valueOf((String) scope));
        }
        Object deviceIds = snapshot.get("deviceIds");
        if (deviceIds instanceof List<?>) {
            exception.setDeviceIds(((List<?>) deviceIds).stream().map(String::valueOf).collect(Collectors.toList()));
        }
        exception.setCreatedAt(instantFrom(snapshot.get("createdAt")));
        exception.setExpiresAt(instantFrom(snapshot.get("expiresAt")));
        Object state = snapshot.get("state");
        if (state instanceof String) {
            exception.setState(SslTempException.State.valueOf((String) state));
        }
        exception.setSource((String) snapshot.get("source"));
        exception.setCreatedBy((String) snapshot.get("createdBy"));
        exception.setRevokedAt(instantFrom(snapshot.get("revokedAt")));
        exception.setAuditId((String) snapshot.get("auditId"));
        return exception;
    }

    private Map<String, Object> snapshotDismissal(SslSuggestionDismissal dismissal) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("key", dismissal.getKey());
        snapshot.put("dismissedAt", dismissal.getDismissedAt() == null ? null : dismissal.getDismissedAt().toEpochMilli());
        return snapshot;
    }

    private SslSuggestionDismissal dismissalFromSnapshot(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return null;
        }
        return new SslSuggestionDismissal((String) snapshot.get("key"), instantFrom(snapshot.get("dismissedAt")));
    }

    private Instant instantFrom(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof Number number) {
            return Instant.ofEpochMilli(number.longValue());
        }
        try {
            return Instant.parse(String.valueOf(value));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<SslExactException> loadExactLocked() {
        SslExactExceptionsEntity entity = dataSource == null ? null : dataSource.get(SslExactExceptionsEntity.class);
        if (entity == null || entity.getExceptions() == null) {
            return new ArrayList<>();
        }
        return entity.getExceptions().stream().filter(Objects::nonNull).map(SslExactException::copy)
                .collect(Collectors.toList());
    }

    private void saveExactLocked(List<SslExactException> exceptions) {
        if (dataSource != null) {
            dataSource.save(new SslExactExceptionsEntity(new ArrayList<>(exceptions)));
        }
    }

    private List<SslTempException> loadTempLocked() {
        SslTempExceptionsEntity entity = dataSource == null ? null : dataSource.get(SslTempExceptionsEntity.class);
        if (entity == null || entity.getExceptions() == null) {
            return new ArrayList<>();
        }
        return entity.getExceptions().stream().filter(Objects::nonNull).map(SslTempException::copy)
                .collect(Collectors.toList());
    }

    private void saveTempLocked(List<SslTempException> exceptions) {
        if (dataSource != null) {
            dataSource.save(new SslTempExceptionsEntity(new ArrayList<>(exceptions)));
        }
    }

    private List<SslSuggestionDismissal> loadDismissalsLocked() {
        SslSuggestionDismissalsEntity entity = dataSource == null ? null
                : dataSource.get(SslSuggestionDismissalsEntity.class);
        if (entity == null || entity.getDismissals() == null) {
            return new ArrayList<>();
        }
        return entity.getDismissals().stream().filter(Objects::nonNull).map(SslSuggestionDismissal::copy)
                .collect(Collectors.toList());
    }

    private void saveDismissalsLocked(List<SslSuggestionDismissal> dismissals) {
        if (dataSource != null) {
            dataSource.save(new SslSuggestionDismissalsEntity(new ArrayList<>(dismissals)));
        }
    }

    private List<SslExceptionAuditEntry> loadAuditLocked() {
        SslExceptionAuditEntity entity = dataSource == null ? null : dataSource.get(SslExceptionAuditEntity.class);
        if (entity == null || entity.getEntries() == null) {
            return new ArrayList<>();
        }
        return entity.getEntries().stream().filter(Objects::nonNull).map(SslExceptionAuditEntry::copy)
                .collect(Collectors.toList());
    }

    private void saveAuditLocked(List<SslExceptionAuditEntry> audit) {
        while (audit.size() > MAX_AUDIT_ENTRIES) {
            audit.remove(0);
        }
        if (dataSource != null) {
            dataSource.save(new SslExceptionAuditEntity(new ArrayList<>(audit)));
        }
    }

    private SslTempException findTemp(List<SslTempException> temp, String id) {
        if (id == null) {
            return null;
        }
        for (SslTempException exception : temp) {
            if (exception != null && id.equals(exception.getId())) {
                return exception;
            }
        }
        return null;
    }

    private SslExactException findExact(List<SslExactException> exact, String id) {
        if (id == null) {
            return null;
        }
        for (SslExactException exception : exact) {
            if (exception != null && id.equals(exception.getId())) {
                return exception;
            }
        }
        return null;
    }

    private SslSuggestionDismissal findDismissal(List<SslSuggestionDismissal> dismissals, String key) {
        if (key == null) {
            return null;
        }
        for (SslSuggestionDismissal dismissal : dismissals) {
            if (dismissal != null && key.equals(dismissal.getKey())) {
                return dismissal;
            }
        }
        return null;
    }

    private List<String> tempIds(List<SslTempException> temp) {
        return temp.stream().filter(Objects::nonNull).map(SslTempException::getId).filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private List<String> exactIds(List<SslExactException> exact) {
        return exact.stream().filter(Objects::nonNull).map(SslExactException::getId).filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private List<String> auditIds(List<SslExceptionAuditEntry> audit) {
        List<String> ids = audit.stream().filter(Objects::nonNull).map(SslExceptionAuditEntry::getId)
                .filter(Objects::nonNull).collect(Collectors.toList());
        for (SslExceptionAuditEntry entry : audit) {
            if (entry != null && entry.getTargetId() != null) {
                ids.add(entry.getTargetId());
            }
        }
        return ids;
    }

    private List<String> idsWithAudit(Collection<String> existing, List<SslExceptionAuditEntry> audit) {
        List<String> ids = new ArrayList<>();
        if (existing != null) {
            ids.addAll(existing);
        }
        ids.addAll(auditIds(audit));
        return ids;
    }

    private String nextId(String prefix, Collection<String> existing) {
        int max = 0;
        String prefixWithDash = prefix + "-";
        if (existing != null) {
            for (String id : existing) {
                if (id != null && id.startsWith(prefixWithDash)) {
                    try {
                        max = Math.max(max, Integer.parseInt(id.substring(prefixWithDash.length())));
                    } catch (NumberFormatException ignored) {
                        // not a generated id
                    }
                }
            }
        }
        return prefixWithDash + (max + 1);
    }

    private List<String> sorted(List<String> values) {
        if (values == null) {
            return Collections.emptyList();
        }
        List<String> copy = new ArrayList<>(values);
        Collections.sort(copy);
        return copy;
    }
}
