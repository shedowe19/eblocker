package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.data.wireguard.Ipv4Cidr;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;
import org.eblocker.server.common.data.wireguard.WireGuardProviderState;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.WireGuardProviderSystemProbe;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.openvpn.RoutingController;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.model.WireGuardProviderCapabilities;
import org.eblocker.server.http.model.WireGuardProviderClientConfigView;
import org.eblocker.server.http.model.WireGuardProviderDeviceConflict;
import org.eblocker.server.http.model.WireGuardProviderErrorResponse;
import org.eblocker.server.http.model.WireGuardProviderFieldError;
import org.eblocker.server.http.model.WireGuardProviderImportResult;
import org.eblocker.server.http.model.WireGuardProviderKeypairResponse;
import org.eblocker.server.http.model.WireGuardProviderPeerView;
import org.eblocker.server.http.model.WireGuardProviderPreflightReport;
import org.eblocker.server.http.backup.WireGuardProviderBackup;
import org.eblocker.server.http.model.WireGuardProviderProfileView;
import org.eblocker.server.http.model.WireGuardProviderRoutingRequest;
import org.eblocker.server.http.model.WireGuardProviderRoutingView;
import org.eblocker.server.http.model.WireGuardProviderStatusView;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Owns the developer WireGuard outgoing provider profiles and the runtime
 * state machine (DISABLED / STARTING / CONNECTED / DEGRADED / SWITCHING /
 * ERROR / STOPPING).
 *
 * Phase 3b implements: dual-stack IPv4/IPv6 runtime with IPv6 fail-closed
 * blocking for IPv4-only FULL_TUNNEL profiles, DNS PROFILE/DEFAULT modes with
 * tunnel-bound resolver attachment and leak validation, health monitoring
 * (DEGRADED/retry backoff) and kill-switch guard semantics across IPv4/IPv6
 * (including Squid-proxied HTTP(S) and tunnel-bound DNS), and profile
 * switching with rollback. Server/provider mutual exclusion remains race-safe
 * with the lock order server -> provider and lock-free server reservation
 * reads.
 */
@Singleton
@SubSystemService(value = SubSystem.NETWORK_STATE_MACHINE, initPriority = 60)
public class WireGuardProviderService {

    private static final Logger LOG = LoggerFactory.getLogger(WireGuardProviderService.class);

    private static final String PROVIDER_INTERFACE = "wg1";
    private static final long DEFAULT_HANDSHAKE_TIMEOUT_MS = 15_000L;
    private static final long DEFAULT_POLL_INTERVAL_MS = 500L;
    private static final long DEFAULT_HANDSHAKE_STALE_SECONDS = 180L;
    private static final long DEFAULT_STATUS_INTERVAL_MS = 5_000L;
    private static final long RETRY_INITIAL_DELAY_MS = 5_000L;
    private static final long RETRY_MAX_DELAY_MS = 60_000L;

    private final DataSource dataSource;
    private final DeveloperModeService developerModeService;
    private final WireGuardServerService serverService;
    private final WireGuardProviderControlService controlService;
    private final WireGuardProviderValidator validator;
    private final WireGuardProviderConfParser confParser;
    private final RoutingController routingController;
    private final SquidConfigController squidConfigController;
    private final NetworkStateMachine networkStateMachine;
    private final DeviceService deviceService;
    private final AnonymousService anonymousService;
    private final WireGuardProviderSystemProbe systemProbe;
    private final EblockerDnsServer eblockerDnsServer;
    private final FeatureToggleRouter featureToggleRouter;
    private final Clock clock;
    private final WireGuardProviderScheduler scheduler;
    private final long handshakeTimeoutMs;
    private final long pollIntervalMs;
    private final long handshakeStaleSeconds;
    private final long statusIntervalMs;

    private final Object lock = new Object();
    private WireGuardProviderRuntimeState runtime = new WireGuardProviderRuntimeState();
    private WireGuardProviderScheduler.Cancellable healthMonitorHandle;
    private long monitorGeneration;

    @Inject
    public WireGuardProviderService(DataSource dataSource,
                                    DeveloperModeService developerModeService,
                                    WireGuardServerService serverService,
                                    WireGuardProviderControlService controlService,
                                    WireGuardProviderValidator validator,
                                    WireGuardProviderConfParser confParser,
                                    RoutingController routingController,
                                    SquidConfigController squidConfigController,
                                    NetworkStateMachine networkStateMachine,
                                    DeviceService deviceService,
                                    AnonymousService anonymousService,
                                    WireGuardProviderSystemProbe systemProbe,
                                    EblockerDnsServer eblockerDnsServer,
                                    FeatureToggleRouter featureToggleRouter,
                                    Clock clock,
                                    @Named("lowPrioScheduledExecutor") ScheduledExecutorService executorService,
                                    @Named("wireguard.provider.start.timeout.seconds") long startTimeoutSeconds,
                                    @Named("wireguard.provider.handshake.timeout.seconds") long handshakeStaleSeconds,
                                    @Named("wireguard.provider.status.interval.seconds") long statusIntervalSeconds) {
        this(dataSource, developerModeService, serverService, controlService, validator, confParser,
                routingController, squidConfigController, networkStateMachine, deviceService,
                anonymousService, systemProbe, eblockerDnsServer, featureToggleRouter, clock,
                executorScheduler(executorService),
                startTimeoutSeconds > 0 ? startTimeoutSeconds * 1000L : DEFAULT_HANDSHAKE_TIMEOUT_MS,
                DEFAULT_POLL_INTERVAL_MS,
                handshakeStaleSeconds > 0 ? handshakeStaleSeconds : DEFAULT_HANDSHAKE_STALE_SECONDS,
                statusIntervalSeconds > 0 ? statusIntervalSeconds * 1000L : DEFAULT_STATUS_INTERVAL_MS);
    }

    public WireGuardProviderService(DataSource dataSource,
                                    DeveloperModeService developerModeService,
                                    WireGuardServerService serverService,
                                    WireGuardProviderControlService controlService,
                                    WireGuardProviderValidator validator,
                                    WireGuardProviderConfParser confParser,
                                    RoutingController routingController,
                                    SquidConfigController squidConfigController,
                                    NetworkStateMachine networkStateMachine,
                                    DeviceService deviceService,
                                    AnonymousService anonymousService,
                                    WireGuardProviderSystemProbe systemProbe) {
        this(dataSource, developerModeService, serverService, controlService, validator, confParser,
                routingController, squidConfigController, networkStateMachine, deviceService,
                anonymousService, systemProbe, null, null, Clock.systemUTC(),
                WireGuardProviderScheduler.NO_OP, DEFAULT_HANDSHAKE_TIMEOUT_MS, DEFAULT_POLL_INTERVAL_MS,
                DEFAULT_HANDSHAKE_STALE_SECONDS, DEFAULT_STATUS_INTERVAL_MS);
    }

    WireGuardProviderService(DataSource dataSource,
                             DeveloperModeService developerModeService,
                             WireGuardServerService serverService,
                             WireGuardProviderControlService controlService,
                             WireGuardProviderValidator validator,
                             WireGuardProviderConfParser confParser,
                             RoutingController routingController,
                             SquidConfigController squidConfigController,
                             NetworkStateMachine networkStateMachine,
                             DeviceService deviceService,
                             AnonymousService anonymousService,
                             WireGuardProviderSystemProbe systemProbe,
                             long handshakeTimeoutMs,
                             long pollIntervalMs) {
        this(dataSource, developerModeService, serverService, controlService, validator, confParser,
                routingController, squidConfigController, networkStateMachine, deviceService,
                anonymousService, systemProbe, null, null, Clock.systemUTC(),
                WireGuardProviderScheduler.NO_OP, handshakeTimeoutMs, pollIntervalMs,
                DEFAULT_HANDSHAKE_STALE_SECONDS, DEFAULT_STATUS_INTERVAL_MS);
    }

    WireGuardProviderService(DataSource dataSource,
                             DeveloperModeService developerModeService,
                             WireGuardServerService serverService,
                             WireGuardProviderControlService controlService,
                             WireGuardProviderValidator validator,
                             WireGuardProviderConfParser confParser,
                             RoutingController routingController,
                             SquidConfigController squidConfigController,
                             NetworkStateMachine networkStateMachine,
                             DeviceService deviceService,
                             AnonymousService anonymousService,
                             WireGuardProviderSystemProbe systemProbe,
                             EblockerDnsServer eblockerDnsServer,
                             FeatureToggleRouter featureToggleRouter,
                             Clock clock,
                             WireGuardProviderScheduler scheduler,
                             long handshakeTimeoutMs,
                             long pollIntervalMs,
                             long handshakeStaleSeconds,
                             long statusIntervalMs) {
        this.dataSource = dataSource;
        this.developerModeService = developerModeService;
        this.serverService = serverService;
        this.controlService = controlService;
        this.validator = validator;
        this.confParser = confParser;
        this.routingController = routingController;
        this.squidConfigController = squidConfigController;
        this.networkStateMachine = networkStateMachine;
        this.deviceService = deviceService;
        this.anonymousService = anonymousService;
        this.systemProbe = systemProbe;
        this.eblockerDnsServer = eblockerDnsServer;
        this.featureToggleRouter = featureToggleRouter;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.scheduler = scheduler == null ? WireGuardProviderScheduler.NO_OP : scheduler;
        this.handshakeTimeoutMs = handshakeTimeoutMs > 0 ? handshakeTimeoutMs : DEFAULT_HANDSHAKE_TIMEOUT_MS;
        this.pollIntervalMs = pollIntervalMs > 0 ? pollIntervalMs : DEFAULT_POLL_INTERVAL_MS;
        this.handshakeStaleSeconds = handshakeStaleSeconds > 0
                ? handshakeStaleSeconds : DEFAULT_HANDSHAKE_STALE_SECONDS;
        this.statusIntervalMs = statusIntervalMs > 0 ? statusIntervalMs : DEFAULT_STATUS_INTERVAL_MS;
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
        }
    }

    private static WireGuardProviderScheduler executorScheduler(ScheduledExecutorService executorService) {
        if (executorService == null) {
            return WireGuardProviderScheduler.NO_OP;
        }
        return (task, delayMillis) -> {
            ScheduledFuture<?> future = executorService.schedule(task,
                    Math.max(0L, delayMillis), TimeUnit.MILLISECONDS);
            return () -> future.cancel(false);
        };
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            loadRuntime();
            cancelHealthMonitorLocked();
            List<WireGuardProviderProfile> profiles = loadProfiles();
            if (developerModeService == null || !developerModeService.isActive()) {
                forceTeardownInternal(false);
                return;
            }
            WireGuardProviderProfile enabled = null;
            for (WireGuardProviderProfile profile : profiles) {
                if (profile.isEnabled()) {
                    if (enabled == null) {
                        enabled = profile;
                    } else {
                        profile.setEnabled(false);
                        safeSave(profile);
                    }
                }
            }
            if (enabled == null) {
                cleanupStaleRuntimeInternal(false);
                return;
            }
            if (isServerActivationBlocked()) {
                enabled.setEnabled(false);
                safeSave(enabled);
                cleanupStaleRuntimeInternal(false);
                runtime.setState(WireGuardProviderState.ERROR.name());
                runtime.setLastError("wireguard_server_active");
                persistRuntime();
                return;
            }
            // RoutingController's constructor has already dropped stale
            // wireguard<id> names from rt_tables, so explicitly flush any
            // stale provider tables/rules before allocating a fresh route for
            // the restored profile.
            try {
                routingController.cleanupStaleWireGuardProviderRoutes(
                        runtime.getRoute() == null ? List.of() : List.of(runtime.getRoute()));
            } catch (RuntimeException e) {
                LOG.warn("Could not clean stale WireGuard provider routes before boot restore: {}",
                        e.getClass().getSimpleName());
            }
            try {
                startFreshInternal(enabled, null);
            } catch (RuntimeException e) {
                LOG.warn("Could not restore WireGuard provider profile {} at boot: {}",
                        enabled.getId(), e.getClass().getSimpleName());
            }
        }
    }

    private void loadRuntime() {
        WireGuardProviderRuntimeState loaded = dataSource.get(WireGuardProviderRuntimeState.class);
        runtime = loaded == null ? new WireGuardProviderRuntimeState() : loaded;
    }

    private void persistRuntime() {
        dataSource.save(runtime);
    }

    private List<WireGuardProviderProfile> loadProfiles() {
        List<WireGuardProviderProfile> profiles = dataSource.getAll(WireGuardProviderProfile.class);
        if (profiles == null) {
            return new ArrayList<>();
        }
        List<WireGuardProviderProfile> sorted = new ArrayList<>(profiles);
        sorted.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        return sorted;
    }

    // ------------------------------------------------------------------
    // Queries: status, preflight, profiles
    // ------------------------------------------------------------------

    public WireGuardProviderStatusView getStatus() {
        synchronized (lock) {
            return buildStatus();
        }
    }

    /**
     * True while any provider profile is enabled or the provider runtime is
     * active (used by the server experiment mode switch to return 409
     * {@code wireguard_provider_active}).
     */
    public boolean isAnyProfileEnabledOrActive() {
        synchronized (lock) {
            if (runtime.getActiveProfileId() != null
                    && runtime.stateEnum() != WireGuardProviderState.DISABLED
                    && runtime.stateEnum() != WireGuardProviderState.ERROR) {
                return true;
            }
            for (WireGuardProviderProfile profile : loadProfiles()) {
                if (profile.isEnabled()) {
                    return true;
                }
            }
            return false;
        }
    }

    public List<WireGuardProviderProfileView> listProfiles() {
        requireDeveloperActive();
        synchronized (lock) {
            List<WireGuardProviderProfileView> result = new ArrayList<>();
            for (WireGuardProviderProfile profile : loadProfiles()) {
                result.add(toView(profile));
            }
            return result;
        }
    }

    public WireGuardProviderProfileView getProfileView(int id) {
        requireDeveloperActive();
        synchronized (lock) {
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, id);
            return profile == null ? null : toView(profile);
        }
    }

    public WireGuardProviderRoutingView getRouting(int id) {
        requireDeveloperActive();
        synchronized (lock) {
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, id);
            if (profile == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            return toRoutingView(profile);
        }
    }

    public WireGuardProviderPreflightReport getPreflight(Integer profileId) {
        requireDeveloperActive();
        synchronized (lock) {
            return evaluatePreflight(profileId);
        }
    }

    // ------------------------------------------------------------------
    // Profile CRUD / import / keypair / routing / devices
    // ------------------------------------------------------------------

    public WireGuardProviderProfileView createProfile(byte[] body, boolean forceBody) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderValidator.ParsedProfile parsed = validator.parseProfileJson(body, null);
            WireGuardProviderProfile profile = parsed.getProfile();
            boolean force = forceBody || parsed.isForce();
            resolveKeysForCreate(profile);
            List<WireGuardProviderFieldError> errors = validator.validateModel(profile, false);
            if (!errors.isEmpty()) {
                throw new WireGuardProviderValidationException(errors);
            }
            validateDeviceAssignment(profile.getDeviceIds(), null, force);
            allowReassignConflicts(profile.getDeviceIds(), null);
            profile.setId(dataSource.nextId(WireGuardProviderProfile.class));
            profile.setEnabled(false);
            WireGuardProviderProfile saved = dataSource.save(profile, profile.getId());
            if (saved == null) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            return toView(saved);
        }
    }

    public WireGuardProviderProfileView updateProfile(int id, byte[] body, boolean forceBody) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile existing = dataSource.get(WireGuardProviderProfile.class, id);
            if (existing == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            WireGuardProviderProfile previous = copyProfile(existing);
            WireGuardProviderValidator.ParsedProfile parsed = validator.parseProfileJson(body, existing);
            WireGuardProviderProfile candidate = parsed.getProfile();
            boolean force = forceBody || parsed.isForce();
            candidate.setId(id);
            candidate.setEnabled(existing.isEnabled());
            resolveKeysForUpdate(candidate, existing);
            List<WireGuardProviderFieldError> errors = validator.validateModel(candidate, false);
            if (!errors.isEmpty()) {
                throw new WireGuardProviderValidationException(errors);
            }
            validateDeviceAssignment(candidate.getDeviceIds(), id, force);
            allowReassignConflicts(candidate.getDeviceIds(), id);

            boolean identityChanged = !Objects.equals(previous.getAddresses(), candidate.getAddresses())
                    || !Objects.equals(previous.getMtu(), candidate.getMtu())
                    || previous.getRoutingMode() != candidate.getRoutingMode()
                    || !Objects.equals(previous.getCustomAllowedIps(), candidate.getCustomAllowedIps())
                    || previous.getDnsMode() != candidate.getDnsMode()
                    || !Objects.equals(previous.getDnsServers(), candidate.getDnsServers())
                    || previous.isKillSwitch() != candidate.isKillSwitch();
            boolean keyChanged = !Objects.equals(previous.getPrivateKey(), candidate.getPrivateKey())
                    || !Objects.equals(previous.getPublicKey(), candidate.getPublicKey());
            boolean peersChanged = keyChanged || !peersEqual(previous.getPeers(), candidate.getPeers());
            boolean devicesChanged = !previous.getDeviceIds().equals(candidate.getDeviceIds());

            WireGuardProviderProfile saved = dataSource.save(candidate, id);
            if (saved == null) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            boolean active = isActiveProfile(id);
            boolean runtimeOwned = isRuntimeProfile(id);
            if (active) {
                if (identityChanged || keyChanged) {
                    restartActiveProfile(previous, candidate);
                } else if (peersChanged) {
                    syncActiveProfilePeers(previous, candidate);
                }
                if (devicesChanged) {
                    applyActiveDevices(candidate);
                }
                if (!Objects.equals(runtime.getActiveProfileName(), candidate.getName())) {
                    runtime.setActiveProfileName(candidate.getName());
                    persistRuntime();
                }
            } else if (runtimeOwned) {
                applyRuntimeOwnedProfileUpdate(candidate, identityChanged || keyChanged, devicesChanged);
            }
            return toView(candidate);
        }
    }

    public boolean deleteProfile(int id) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, id);
            if (profile == null) {
                return false;
            }
            if (profile.isEnabled() || isRuntimeProfile(id)) {
                disableInternal(profile);
            } else {
                restoreDefaultResolverForProfile(profile);
                removeProviderResolverConfig(id);
            }
            squidConfigController.clearWireGuardProviderDevicesAcl(id);
            squidConfigController.updateSquidConfig();
            dataSource.delete(WireGuardProviderProfile.class, id);
            if (Integer.valueOf(id).equals(runtime.getActiveProfileId())) {
                runtime = new WireGuardProviderRuntimeState();
                persistRuntime();
                refreshFirewallSafe();
            }
            return true;
        }
    }

    public WireGuardProviderImportResult importConf(byte[] body, String name, boolean commit) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderConfParser.ParsedConf parsed = confParser.parse(body, name);
            WireGuardProviderImportResult result = new WireGuardProviderImportResult();
            result.setValid(parsed.isValid());
            result.setErrors(parsed.getErrors());
            result.setWarnings(parsed.getWarnings());
            if (parsed.getProfile() != null) {
                result.setPreview(toView(parsed.getProfile(), false));
            }
            if (!parsed.isValid()) {
                return result;
            }
            if (!commit) {
                return result;
            }
            WireGuardProviderProfile profile = parsed.getProfile();
            resolveKeysForCreate(profile);
            List<WireGuardProviderFieldError> errors = validator.validateModel(profile, false);
            if (!errors.isEmpty()) {
                result.setValid(false);
                result.setErrors(errors);
                return result;
            }
            profile.setId(dataSource.nextId(WireGuardProviderProfile.class));
            profile.setEnabled(false);
            WireGuardProviderProfile saved = dataSource.save(profile, profile.getId());
            if (saved == null) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            result.setCommitted(true);
            result.setProfile(toView(saved));
            return result;
        }
    }

    public WireGuardProviderKeypairResponse generateKeypair(int id, boolean confirm) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile existing = dataSource.get(WireGuardProviderProfile.class, id);
            if (existing == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            if (!existing.getPeers().isEmpty() && !confirm) {
                WireGuardProviderErrorResponse error = new WireGuardProviderErrorResponse(
                        "confirmation_required",
                        "adminconsole.developer.error.wireguardProviderConfirmationRequired");
                error.setProfileId(id);
                throw new WireGuardProviderConflictException(409, error);
            }
            WireGuardProviderControlService.Keypair keypair;
            try {
                keypair = controlService.deriveOrGenerateKeypair(null);
            } catch (RuntimeException e) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderKeypairFailed", e);
            }
            WireGuardProviderProfile previous = copyProfile(existing);
            WireGuardProviderProfile candidate = copyProfile(existing);
            candidate.setPrivateKey(keypair.getPrivateKey());
            candidate.setPublicKey(keypair.getPublicKey());
            List<WireGuardProviderFieldError> errors = validator.validateModel(candidate, false);
            if (!errors.isEmpty()) {
                throw new WireGuardProviderValidationException(errors);
            }
            boolean active = isActiveProfile(id);
            WireGuardProviderProfile saved = dataSource.save(candidate, id);
            if (saved == null) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            if (active) {
                restartActiveProfile(previous, candidate);
            }
            return new WireGuardProviderKeypairResponse(id, keypair.getPublicKey());
        }
    }

    public WireGuardProviderRoutingView updateRouting(int id, WireGuardProviderRoutingRequest request) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile existing = dataSource.get(WireGuardProviderProfile.class, id);
            if (existing == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            List<WireGuardProviderFieldError> errors = new ArrayList<>();
            WireGuardProviderRoutingMode mode;
            try {
                mode = WireGuardProviderRoutingMode.parse(request == null ? null : request.getRoutingMode());
            } catch (IllegalArgumentException e) {
                errors.add(new WireGuardProviderFieldError("routingMode", null, "invalid_routing_mode",
                        "Invalid routing mode."));
                throw new WireGuardProviderValidationException(errors);
            }
            WireGuardProviderProfile previous = copyProfile(existing);
            WireGuardProviderProfile candidate = copyProfile(existing);
            candidate.setRoutingMode(mode);
            candidate.setCustomAllowedIps(request.getCustomAllowedIps());
            errors = validator.validateModel(candidate, false);
            if (!errors.isEmpty()) {
                throw new WireGuardProviderValidationException(errors);
            }
            boolean active = isActiveProfile(id);
            WireGuardProviderProfile saved = dataSource.save(candidate, id);
            if (saved == null) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            if (active) {
                restartActiveProfile(previous, candidate);
            } else if (isRuntimeProfile(id)) {
                applyRuntimeOwnedProfileUpdate(candidate, true, false);
            }
            return toRoutingView(candidate);
        }
    }

    public WireGuardProviderProfileView setDevices(int id, List<String> rawDeviceIds, boolean force) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile existing = dataSource.get(WireGuardProviderProfile.class, id);
            if (existing == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            Set<String> deviceIds = normalizeDeviceIds(rawDeviceIds);
            validateDeviceAssignment(deviceIds, id, force);
            allowReassignConflicts(deviceIds, id);
            if (!Objects.equals(existing.getDeviceIds(), deviceIds)) {
                WireGuardProviderProfile candidate = copyProfile(existing);
                candidate.setDeviceIds(deviceIds);
                WireGuardProviderProfile saved = dataSource.save(candidate, id);
                if (saved == null) {
                    throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
                }
                if (isRuntimeProfile(id)) {
                    applyActiveDevices(candidate);
                }
                return toView(candidate);
            }
            return toView(existing);
        }
    }

    // ------------------------------------------------------------------
    // Enable / disable / reset
    // ------------------------------------------------------------------

    public WireGuardProviderStatusView enableProfile(int id) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, id);
            if (profile == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            WireGuardProviderState currentState = runtime.stateEnum();
            if (profile.isEnabled() && Integer.valueOf(id).equals(runtime.getActiveProfileId())
                    && (currentState == WireGuardProviderState.CONNECTED
                    || currentState == WireGuardProviderState.DEGRADED)) {
                return buildStatus();
            }
            if (isServerActivationBlocked()) {
                throw serverActiveConflict(id);
            }
            WireGuardProviderProfile candidate = copyProfile(profile);
            List<WireGuardProviderFieldError> errors = validator.validateModel(candidate, false);
            if (!errors.isEmpty()) {
                throw profileInvalid(id, errors, "stored_profile_invalid", null);
            }
            if (WireGuardProviderValidator.hasIpv6RuntimeRequirement(candidate)
                    && !WireGuardProviderValidator.hasIpv6Address(candidate)) {
                List<WireGuardProviderFieldError> ipv6Errors = List.of(new WireGuardProviderFieldError(
                        "addresses", null, "ipv6_address_required",
                        "IPv6 AllowedIPs require an IPv6 tunnel address."));
                throw profileInvalid(id, ipv6Errors, "ipv6_address_required", null);
            }
            WireGuardProviderPreflightReport preflight = evaluatePreflight(id);
            if (preflight.isBlocked()) {
                String reason = firstFailureValue(preflight);
                throw profileInvalid(id, List.of(), reason, preflight);
            }
            // Re-check the server mode/reservation after preflight and before
            // persisting enabled=true or starting wg1. This closes the race
            // with a concurrent server AUS -> LITE/FULL transition while
            // keeping the lock-free server mode read (no server lock taken
            // while holding the provider lock).
            if (isServerActivationBlocked()) {
                throw serverActiveConflict(id);
            }
            WireGuardProviderProfile other = findOtherActiveProfile(id);
            boolean reuseErrorRoute = other == null
                    && isRuntimeProfile(id)
                    && currentState == WireGuardProviderState.ERROR
                    && runtime.getRoute() != null
                    && runtime.getRoute() >= 1 && runtime.getRoute() <= 254;
            Integer route;
            boolean clearStaleSquidBeforeStart = false;
            if (reuseErrorRoute) {
                route = runtime.getRoute();
                try {
                    routingController.clearWireGuardProviderRoutes(route);
                } catch (RuntimeException e) {
                    LOG.warn("Could not clear stale provider table/rules before ERROR retry: {}",
                            e.getClass().getSimpleName());
                }
                clearStaleSquidBeforeStart = true;
            } else {
                route = routingController.createWireGuardProviderRoute();
                if (route == null) {
                    WireGuardProviderPreflightReport report = evaluatePreflight(id);
                    report.setBlocked(true);
                    report.setPassed(false);
                    report.setError("fwmark_exhausted");
                    throw profileInvalid(id, List.of(), "fwmark_exhausted", report);
                }
            }
            if (other != null && isRuntimeProfile(other.getId())) {
                try {
                    switchProfileInternal(other, profile, route);
                } catch (ActivationException e) {
                    throw handshakeFailed(id, "profile_switch_failed", e);
                } catch (RuntimeException e) {
                    rollbackFailedSwitchCleanup(profile, route);
                    throw handshakeFailed(id, "profile_switch_failed", e);
                }
                return buildStatus();
            }
            // Clear stale enabled flags on profiles that have no active runtime.
            for (WireGuardProviderProfile stored : loadProfiles()) {
                if (stored.getId() != id && stored.isEnabled()) {
                    stored.setEnabled(false);
                    safeSave(stored);
                }
            }
            profile.setEnabled(true);
            WireGuardProviderProfile saved = dataSource.save(profile, id);
            if (saved == null) {
                routingController.deleteWireGuardProviderRoute(route);
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            try {
                startFreshInternal(profile, route, clearStaleSquidBeforeStart);
            } catch (ActivationException e) {
                throw handshakeFailed(id, e.reason, e);
            } catch (RuntimeException e) {
                rollbackFailedEnable(profile, route, "enable_failed");
                throw handshakeFailed(id, "enable_failed", e);
            }
            return buildStatus();
        }
    }

    public WireGuardProviderStatusView disableProfile(int id) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, id);
            if (profile == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            if (!isRuntimeProfile(id)) {
                // Inactive profile (or a non-active profile while another one
                // is CONNECTED/STARTING): only persist enabled=false and clear
                // this profile's own Squid ACL. Never touch the active tunnel,
                // runtime state, route/table/rules or the active profile's ACL.
                if (profile.isEnabled()) {
                    profile.setEnabled(false);
                    dataSource.save(profile, id);
                }
                squidConfigController.clearWireGuardProviderDevicesAcl(id);
                return buildStatus();
            }
            disableInternal(profile);
            return buildStatus();
        }
    }

    public WireGuardProviderStatusView reset() {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            wipeInternal(true);
            return buildStatus();
        }
    }

    public void wipeForRestore() {
        synchronized (lock) {
            wipeInternal(true);
        }
    }

    // ------------------------------------------------------------------
    // Configuration backup (#94) export / validate / restore
    // ------------------------------------------------------------------

    /**
     * Captures the persisted provider profiles and active intent for the v7
     * backup. Runtime files (wg1.conf, routes, guard rules) are never
     * exported; secrets are encrypted by the backup provider's ObjectMapper.
     */
    public WireGuardProviderBackup exportBackupState() {
        synchronized (lock) {
            WireGuardProviderBackup backup = new WireGuardProviderBackup();
            List<WireGuardProviderProfile> copies = new ArrayList<>();
            Integer enabledProfileId = null;
            int maxId = 0;
            for (WireGuardProviderProfile profile : loadProfiles()) {
                WireGuardProviderProfile copy = copyProfile(profile);
                copies.add(copy);
                maxId = Math.max(maxId, copy.getId());
                if (copy.isEnabled() && enabledProfileId == null) {
                    enabledProfileId = copy.getId();
                }
            }
            backup.setProfiles(copies);
            backup.setEnabledProfileId(enabledProfileId);
            // Runtime-only fields (activeProfileId/runtimeState) are
            // intentionally not exported: they are re-derived on start and
            // must not make the backup payload or factory-reset fingerprint
            // volatile across CONNECTED/DEGRADED/ERROR transitions.
            int sequence = 0;
            try {
                sequence = dataSource.getIdSequence(WireGuardProviderProfile.class);
            } catch (RuntimeException ignored) {
                // Fall back to the maximum profile id below.
            }
            backup.setProfileIdSequence(Math.max(sequence, maxId));
            return backup;
        }
    }

    /**
     * Structural validation of a provider backup block. Pure: never mutates
     * runtime or persisted state. Device existence and Tor/VPN Connect
     * conflicts are validated by the backup provider against the archived
     * users/devices payload. Throws {@link IllegalArgumentException} on
     * invalid or ambiguous data.
     */
    public void validateBackupState(WireGuardProviderBackup backup) {
        if (backup == null) {
            return;
        }
        List<WireGuardProviderProfile> profiles = backup.getProfiles();
        Set<Integer> ids = new LinkedHashSet<>();
        int enabledCount = 0;
        Set<String> assignedDevices = new LinkedHashSet<>();
        for (WireGuardProviderProfile profile : profiles) {
            if (profile == null) {
                throw new IllegalArgumentException("WireGuard provider profile in backup is null.");
            }
            if (profile.getId() <= 0 || !ids.add(profile.getId())) {
                throw new IllegalArgumentException("WireGuard provider profile id in backup is invalid or duplicated.");
            }
            List<WireGuardProviderFieldError> errors = validator.validateModel(profile, false);
            if (!errors.isEmpty()) {
                WireGuardProviderFieldError first = errors.get(0);
                throw new IllegalArgumentException("WireGuard provider profile in backup is invalid: "
                        + first.getField() + ":" + first.getCode());
            }
            if (profile.isEnabled()) {
                enabledCount++;
            }
            for (String deviceId : profile.getDeviceIds()) {
                if (!assignedDevices.add(deviceId)) {
                    throw new IllegalArgumentException(
                            "WireGuard provider backup assigns a device to more than one profile.");
                }
            }
        }
        if (enabledCount > 1) {
            throw new IllegalArgumentException("WireGuard provider backup has more than one enabled profile.");
        }
        if (backup.getEnabledProfileId() != null) {
            if (!ids.contains(backup.getEnabledProfileId())) {
                throw new IllegalArgumentException(
                        "WireGuard provider backup enabled profile id references a missing profile.");
            }
        }
        if (backup.getActiveProfileId() != null && !ids.contains(backup.getActiveProfileId())) {
            throw new IllegalArgumentException(
                    "WireGuard provider backup active profile id references a missing profile.");
        }
        if (backup.getProfileIdSequence() < 0) {
            throw new IllegalArgumentException("WireGuard provider profile id sequence in backup is invalid.");
        }
    }

    /**
     * Restores the WireGuard provider state from a v7 backup block. Always
     * quiesces and wipes wg1/routes/guard/resolvers/Squid ACLs first, restores
     * profiles with their original ids and enabled intent, and starts the
     * enabled profile only when Developer Mode is active, the server
     * experiment is AUS and no device conflict remains. A start failure
     * leaves the provider disabled with no stale runtime/rules/guard state.
     */
    public void restoreBackupState(WireGuardProviderBackup backup) {
        if (backup != null) {
            validateBackupState(backup);
        }
        synchronized (lock) {
            try {
                wipeInternal(false);
                // Refresh IPv4+IPv6 firewall immediately after teardown so no
                // stale marks/NAT/guard rules remain while restored profiles load.
                networkStateMachine.updateFirewall();
            } catch (RuntimeException e) {
                LOG.warn("Could not quiesce WireGuard provider before backup restore: {}",
                        e.getClass().getSimpleName());
                refreshFirewallSafe();
                return;
            }
            if (backup == null) {
                refreshFirewallSafe();
                return;
            }
            try {
                Map<String, Device> devices = trackedDevices();
                boolean deviceServiceAvailable = deviceService != null;
                Integer effectiveEnabledProfileId = backup.getEnabledProfileId();
                if (effectiveEnabledProfileId == null) {
                    for (WireGuardProviderProfile source : backup.getProfiles()) {
                        if (source.isEnabled()) {
                            effectiveEnabledProfileId = source.getId();
                            break;
                        }
                    }
                }
                final Integer enabledIdToRestore = effectiveEnabledProfileId;
                int maxId = 0;
                for (WireGuardProviderProfile source : backup.getProfiles()) {
                    WireGuardProviderProfile profile = copyProfile(source);
                    profile.setEnabled(enabledIdToRestore != null && enabledIdToRestore == profile.getId());
                    Set<String> keptDevices = new LinkedHashSet<>();
                    for (String deviceId : profile.getDeviceIds()) {
                        Device device = devices.get(deviceId);
                        if (deviceServiceAvailable) {
                            if (device == null) {
                                LOG.warn("Dropping WireGuard provider backup assignment for missing device");
                                continue;
                            }
                            if (device.isRoutedThroughTor() || device.getUseVPNProfileID() != null) {
                                LOG.warn("Dropping WireGuard provider backup assignment for conflicting device");
                                continue;
                            }
                        }
                        keptDevices.add(deviceId);
                    }
                    profile.setDeviceIds(keptDevices);
                    dataSource.save(profile, profile.getId());
                    maxId = Math.max(maxId, profile.getId());
                }
                dataSource.setIdSequence(WireGuardProviderProfile.class,
                        Math.max(backup.getProfileIdSequence(), maxId));
                runtime = new WireGuardProviderRuntimeState();
                runtime.setState(WireGuardProviderState.DISABLED.name());
                persistRuntime();

                WireGuardProviderProfile enabled = null;
                if (enabledIdToRestore != null) {
                    for (WireGuardProviderProfile profile : loadProfiles()) {
                        if (profile.getId() == enabledIdToRestore) {
                            enabled = profile;
                            break;
                        }
                    }
                }
                boolean serverBlocked = isServerActivationBlocked();
                boolean developerActive = developerModeService != null && developerModeService.isActive();
                if (serverBlocked) {
                    clearEnabledProfilesLocked();
                }
                if (enabled != null && developerActive && !serverBlocked) {
                    // Re-check the server mode/reservation immediately before
                    // starting wg1, mirroring enableProfile's post-preflight
                    // guard. Server -> provider lock order is preserved because
                    // isServerActivationBlocked only reads lock-free server state.
                    if (isServerActivationBlocked()) {
                        clearEnabledProfilesLocked();
                        refreshFirewallSafe();
                    } else {
                        try {
                            startFreshInternal(enabled, null);
                        } catch (RuntimeException e) {
                            LOG.warn("Could not start restored WireGuard provider profile; leaving disabled: {}",
                                    e.getClass().getSimpleName());
                            cleanupStaleRuntimeInternal(true);
                            clearEnabledProfilesLocked();
                            runtime = new WireGuardProviderRuntimeState();
                            runtime.setState(WireGuardProviderState.DISABLED.name());
                            try {
                                persistRuntime();
                            } catch (RuntimeException ignored) {
                                // Best effort persistence.
                            }
                            refreshFirewallSafe();
                        }
                    }
                } else {
                    refreshFirewallSafe();
                }
            } catch (RuntimeException e) {
                LOG.warn("Could not restore WireGuard provider state from backup: {}",
                        e.getClass().getSimpleName());
                try {
                    cleanupStaleRuntimeInternal(true);
                } catch (RuntimeException cleanupException) {
                    e.addSuppressed(cleanupException);
                }
                clearEnabledProfilesLocked();
                runtime = new WireGuardProviderRuntimeState();
                runtime.setState(WireGuardProviderState.DISABLED.name());
                try {
                    persistRuntime();
                } catch (RuntimeException ignored) {
                    // Best effort persistence.
                }
                refreshFirewallSafe();
            }
        }
    }

    /**
     * Removes a device from every provider profile (called when the device is
     * assigned to Tor or a VPN Connect profile). Refreshes firewall and Squid
     * state if the active profile changed.
     */
    public boolean removeDeviceFromAllProfiles(String deviceId) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            return false;
        }
        synchronized (lock) {
            boolean changed = false;
            WireGuardProviderProfile activeChanged = null;
            for (WireGuardProviderProfile profile : loadProfiles()) {
                if (!profile.getDeviceIds().contains(deviceId)) {
                    continue;
                }
                WireGuardProviderProfile updated = copyProfile(profile);
                Set<String> ids = new LinkedHashSet<>(updated.getDeviceIds());
                ids.remove(deviceId);
                updated.setDeviceIds(ids);
                safeSave(updated);
                changed = true;
                if (Integer.valueOf(updated.getId()).equals(runtime.getActiveProfileId())) {
                    activeChanged = updated;
                }
            }
            if (activeChanged != null) {
                List<String> previousDeviceIds = new ArrayList<>(runtime.getDeviceIds());
                boolean ipv6Blocked = computeIpv6Blocked(activeChanged);
                runtime.setDeviceIds(new ArrayList<>(activeChanged.getDeviceIds()));
                runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(activeChanged));
                runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(activeChanged));
                runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(activeChanged));
                runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(activeChanged));
                runtime.setIpv6Blocked(ipv6Blocked);
                runtime.setIpv6BlockedDeviceIds(ipv6Blocked
                        ? new ArrayList<>(activeChanged.getDeviceIds()) : List.of());
                if (runtime.stateEnum() == WireGuardProviderState.ERROR
                        || runtime.stateEnum() == WireGuardProviderState.DEGRADED) {
                    boolean guardActive = runtime.isKillSwitch()
                            && !activeChanged.getDeviceIds().isEmpty();
                    runtime.setGuardActive(guardActive);
                    if (runtime.stateEnum() == WireGuardProviderState.ERROR) {
                        runtime.setMarksActive(guardActive);
                    }
                }
                persistRuntime();
                if (eblockerDnsServer != null) {
                    for (String previousId : previousDeviceIds) {
                        if (!activeChanged.getDeviceIds().contains(previousId)) {
                            Device device = deviceService == null ? null : deviceService.getDeviceById(previousId);
                            if (device != null) {
                                try {
                                    eblockerDnsServer.useDefaultResolver(device);
                                } catch (RuntimeException e) {
                                    LOG.warn("Could not restore default resolver after provider device removal: {}",
                                            e.getClass().getSimpleName());
                                }
                            }
                        }
                    }
                }
                try {
                    refreshSquidAcl(activeChanged);
                } catch (RuntimeException e) {
                    LOG.warn("Could not refresh Squid ACL after provider device removal: {}",
                            e.getClass().getSimpleName());
                }
                refreshFirewallSafe();
            }
            return changed;
        }
    }

    private void onDeveloperModeDeactivated() {
        synchronized (lock) {
            try {
                wipeInternal(true);
            } catch (RuntimeException e) {
                LOG.warn("Could not wipe WireGuard provider state during Developer Mode teardown: {}",
                        e.getClass().getSimpleName());
            }
        }
    }

    // ------------------------------------------------------------------
    // Client config / QR export
    // ------------------------------------------------------------------

    public WireGuardProviderClientConfigView getClientConfig(int id) {
        requireDeveloperActive();
        synchronized (lock) {
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, id);
            if (profile == null) {
                throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
            }
            List<WireGuardProviderFieldError> errors = validator.validateModel(profile, false);
            if (!errors.isEmpty()) {
                throw new ServiceException("adminconsole.developer.error.wireguardProviderClientConfigUnavailable");
            }
            return new WireGuardProviderClientConfigView(id,
                    WireGuardProviderConfParser.renderCanonicalConfig(profile));
        }
    }

    public byte[] renderQrPng(int id) {
        String configuration = getClientConfig(id).getConfiguration();
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.MARGIN, 1);
        try {
            BitMatrix matrix = new QRCodeWriter().encode(configuration, BarcodeFormat.QR_CODE,
                    360, 360, hints);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", output);
            return output.toByteArray();
        } catch (WriterException | IOException e) {
            throw new IllegalStateException("Could not render WireGuard provider configuration QR code.", e);
        }
    }

    // ------------------------------------------------------------------
    // Runtime internals
    // ------------------------------------------------------------------

    private void startFreshInternal(WireGuardProviderProfile profile, Integer preallocatedRoute) {
        startFreshInternal(profile, preallocatedRoute, false);
    }

    private void startFreshInternal(WireGuardProviderProfile profile, Integer preallocatedRoute,
                                    boolean clearStaleSquidBeforeStart) {
        int route;
        if (preallocatedRoute != null) {
            route = preallocatedRoute;
        } else {
            Integer allocated = routingController.createWireGuardProviderRoute();
            if (allocated == null) {
                profile.setEnabled(false);
                safeSave(profile);
                runtime = new WireGuardProviderRuntimeState();
                runtime.setState(WireGuardProviderState.ERROR.name());
                runtime.setLastError("fwmark_exhausted");
                persistRuntime();
                throw new ActivationException("fwmark_exhausted");
            }
            route = allocated;
        }
        try {
            prepareRuntimeStarting(profile, route);
            persistRuntime();
            if (clearStaleSquidBeforeStart) {
                squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
                squidConfigController.updateSquidConfig();
            }
            try {
                networkStateMachine.updateFirewall();
            } catch (RuntimeException e) {
                throw new ActivationException("firewall_failed");
            }
            try {
                controlService.up(profile, route, WireGuardProviderValidator.effectiveMtu(profile));
            } catch (RuntimeException e) {
                throw new ActivationException("helper_up_failed");
            }
            WireGuardProviderRuntimeStatus helperStatus = waitForFirstHandshake();
            activateConnectedRuntime(profile, route, helperStatus);
            scheduleHealthPollLocked(profile);
        } catch (RuntimeException e) {
            String reason = e instanceof ActivationException
                    ? ((ActivationException) e).reason : "enable_failed";
            rollbackFailedEnable(profile, route, reason);
            if (e instanceof ActivationException) {
                throw (ActivationException) e;
            }
            throw new ActivationException(reason);
        }
    }

    private void prepareRuntimeStarting(WireGuardProviderProfile profile, int route) {
        WireGuardProviderRuntimeState next = new WireGuardProviderRuntimeState();
        next.setState(WireGuardProviderState.STARTING.name());
        next.setActiveProfileId(profile.getId());
        next.setActiveProfileName(profile.getName());
        next.setRoute(route);
        next.setInterfaceName(PROVIDER_INTERFACE);
        next.setMarksActive(false);
        boolean ipv6Blocked = computeIpv6Blocked(profile);
        next.setGuardActive(profile.isKillSwitch() && !profile.getDeviceIds().isEmpty());
        next.setIpv6Blocked(ipv6Blocked);
        next.setIpv6BlockedDeviceIds(ipv6Blocked ? new ArrayList<>(profile.getDeviceIds()) : List.of());
        next.setKillSwitch(profile.isKillSwitch());
        next.setRoutingMode(profile.getRoutingMode().name());
        next.setDeviceIds(new ArrayList<>(profile.getDeviceIds()));
        next.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
        next.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(profile));
        next.setTunnelIpv4Addresses(ipv4TunnelAddresses(profile));
        next.setTunnelIpv6Addresses(ipv6TunnelAddresses(profile));
        next.setDnsResolverAttached(false);
        next.setDnsServerAddresses(profileDnsServerAddresses(profile));
        next.setGuardDnsServerAddresses(List.of());
        WireGuardProviderPeer firstPeer = profile.getPeers().isEmpty() ? null : profile.getPeers().get(0);
        if (firstPeer != null) {
            next.setEndpointHost(firstPeer.getEndpoint());
            next.setEndpointPort(firstPeer.getPort());
            next.setEndpointResolvedIp(resolveFirstEndpoint(firstPeer));
        }
        next.setLastError(null);
        runtime = next;
    }

    private String resolveFirstEndpoint(WireGuardProviderPeer peer) {
        if (systemProbe == null || peer == null) {
            return null;
        }
        try {
            List<String> resolved = systemProbe.resolveHost(peer.getEndpoint());
            if (resolved != null && !resolved.isEmpty()) {
                return resolved.get(0);
            }
        } catch (RuntimeException ignored) {
            // Resolution is best-effort runtime detail; preflight reports hard failures.
        }
        return null;
    }

    private void activateConnectedRuntime(WireGuardProviderProfile profile, int route,
                                          WireGuardProviderRuntimeStatus helperStatus) {
        boolean ipv6Blocked = computeIpv6Blocked(profile);
        runtime.setState(WireGuardProviderState.CONNECTED.name());
        runtime.setActiveProfileId(profile.getId());
        runtime.setActiveProfileName(profile.getName());
        runtime.setRoute(route);
        runtime.setInterfaceName(PROVIDER_INTERFACE);
        runtime.setMarksActive(true);
        runtime.setGuardActive(false);
        runtime.setDeviceIds(new ArrayList<>(profile.getDeviceIds()));
        runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
        runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(profile));
        runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(profile));
        runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(profile));
        runtime.setRoutingMode(profile.getRoutingMode().name());
        runtime.setKillSwitch(profile.isKillSwitch());
        updateRuntimeEndpoint(profile);
        runtime.setIpv6Blocked(ipv6Blocked);
        runtime.setIpv6BlockedDeviceIds(ipv6Blocked ? new ArrayList<>(profile.getDeviceIds()) : List.of());
        runtime.setGuardDeviceIds(List.of());
        runtime.setGuardEffectiveIpv4Cidrs(List.of());
        runtime.setGuardEffectiveIpv6Cidrs(List.of());
        runtime.setGuardFullTunnel(null);
        runtime.setRetryAttempt(0);
        runtime.setNextRetryEpochMillis(null);
        runtime.setConnectedSinceEpochMillis(clock.millis());
        runtime.setDnsResolverAttached(false);
        runtime.setDnsServerAddresses(profileDnsServerAddresses(profile));
        runtime.setGuardDnsServerAddresses(List.of());
        runtime.setLastError(null);
        persistRuntime();
        try {
            routingController.setWireGuardProviderRoutes(route, PROVIDER_INTERFACE,
                    WireGuardProviderValidator.effectiveAllowedIps(profile));
            routingController.setWireGuardProviderDnsRules(route, profileDnsServerAddresses(profile));
        } catch (RuntimeException e) {
            throw new ActivationException("route_failed");
        }
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException e) {
            throw new ActivationException("firewall_failed");
        }
        try {
            refreshSquidAcl(profile);
        } catch (RuntimeException e) {
            throw new ActivationException("squid_failed");
        }
        applyDnsOnActivate(profile);
        try {
            WireGuardProviderRuntimeStatus post = controlService.getStatus();
            if (post == null || !post.isUp()) {
                throw new ActivationException("probe_failed");
            }
        } catch (ActivationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ActivationException("probe_failed");
        }
    }

    private WireGuardProviderRuntimeStatus waitForFirstHandshake() {
        long deadline = System.currentTimeMillis() + handshakeTimeoutMs;
        WireGuardProviderRuntimeStatus last = null;
        while (true) {
            try {
                last = controlService.getStatus();
            } catch (RuntimeException e) {
                last = null;
            }
            if (last != null && last.isUp() && last.latestHandshakeEpochSeconds() > 0) {
                return last;
            }
            long now = System.currentTimeMillis();
            if (now >= deadline) {
                throw new ActivationException("handshake_timeout");
            }
            long sleep = Math.min(pollIntervalMs, Math.max(1L, deadline - now));
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ActivationException("interrupted");
            }
        }
    }

    private void rollbackFailedEnable(WireGuardProviderProfile profile, Integer route, String reason) {
        cancelHealthMonitorLocked();
        restoreDefaultResolverForProfile(profile);
        removeProviderResolverConfig(profile.getId());
        try {
            controlService.down();
        } catch (RuntimeException e) {
            LOG.warn("Could not stop WireGuard provider during rollback: {}", e.getClass().getSimpleName());
        }
        if (route != null) {
            try {
                routingController.deleteWireGuardProviderRoute(route);
            } catch (RuntimeException e) {
                LOG.warn("Could not remove provider route during rollback: {}", e.getClass().getSimpleName());
            }
        }
        try {
            profile.setEnabled(false);
            if (profile.getId() > 0) {
                dataSource.save(profile, profile.getId());
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not persist disabled profile during rollback: {}", e.getClass().getSimpleName());
        }
        runtime = new WireGuardProviderRuntimeState();
        runtime.setState(WireGuardProviderState.ERROR.name());
        runtime.setLastError(reason);
        try {
            persistRuntime();
        } catch (RuntimeException e) {
            LOG.warn("Could not persist provider error state: {}", e.getClass().getSimpleName());
        }
        try {
            squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clear provider Squid ACL during rollback: {}", e.getClass().getSimpleName());
        }
        refreshFirewallSafe();
    }

    private void disableInternal(WireGuardProviderProfile profile) {
        boolean failure = false;
        cancelHealthMonitorLocked();
        runtime.setState(WireGuardProviderState.STOPPING.name());
        try {
            persistRuntime();
        } catch (RuntimeException e) {
            failure = true;
        }
        Integer route = runtime.getRoute();
        try {
            controlService.down();
        } catch (RuntimeException e) {
            failure = true;
            LOG.warn("Could not stop WireGuard provider during disable: {}", e.getClass().getSimpleName());
        }
        if (route != null) {
            try {
                routingController.deleteWireGuardProviderRoute(route);
            } catch (RuntimeException e) {
                failure = true;
                LOG.warn("Could not remove provider route during disable: {}", e.getClass().getSimpleName());
            }
        }
        restoreDefaultResolverForProfile(profile);
        removeProviderResolverConfig(profile.getId());
        try {
            profile.setEnabled(false);
            dataSource.save(profile, profile.getId());
        } catch (RuntimeException e) {
            failure = true;
            LOG.warn("Could not persist disabled provider profile: {}", e.getClass().getSimpleName());
        }
        runtime = new WireGuardProviderRuntimeState();
        runtime.setState(WireGuardProviderState.DISABLED.name());
        runtime.setLastError(failure ? "disable_failed" : null);
        try {
            persistRuntime();
        } catch (RuntimeException e) {
            LOG.warn("Could not persist disabled provider state: {}", e.getClass().getSimpleName());
        }
        try {
            squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            failure = true;
            LOG.warn("Could not clear provider Squid ACL during disable: {}", e.getClass().getSimpleName());
        }
        if (failure) {
            runtime.setLastError("disable_failed");
            try {
                persistRuntime();
            } catch (RuntimeException ignored) {
                // Best effort persistence of the disable failure marker.
            }
        }
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException e) {
            runtime.setLastError("disable_failed");
            persistRuntime();
            LOG.warn("Could not refresh firewall during provider disable: {}", e.getClass().getSimpleName());
        }
    }

    private void cleanupStaleRuntimeInternal(boolean refreshFirewall) {
        cancelHealthMonitorLocked();
        Integer staleRoute = runtime.getRoute();
        restoreDefaultResolverForAllProfiles();
        try {
            controlService.delete();
        } catch (RuntimeException e) {
            LOG.warn("Could not stop stale WireGuard provider runtime at init: {}", e.getClass().getSimpleName());
        }
        try {
            routingController.releaseAllWireGuardProviderRoutes();
            if (staleRoute != null) {
                routingController.cleanupStaleWireGuardProviderRoutes(List.of(staleRoute));
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean stale WireGuard provider routes at init: {}", e.getClass().getSimpleName());
        }
        Set<Integer> validIds = new LinkedHashSet<>();
        for (WireGuardProviderProfile profile : loadProfiles()) {
            validIds.add(profile.getId());
        }
        runtime = new WireGuardProviderRuntimeState();
        runtime.setState(WireGuardProviderState.DISABLED.name());
        persistRuntime();
        try {
            if (squidConfigController.removeOrphanWireGuardProviderAcls(validIds)) {
                squidConfigController.updateSquidConfig();
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean stale WireGuard provider ACLs at init: {}", e.getClass().getSimpleName());
        }
        try {
            if (eblockerDnsServer != null) {
                eblockerDnsServer.removeOrphanWireGuardProviderResolvers(Set.of());
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean stale WireGuard provider resolvers at init: {}", e.getClass().getSimpleName());
        }
        if (refreshFirewall) {
            refreshFirewallSafe();
        }
    }

    private void wipeInternal(boolean refreshFirewall) {
        cancelHealthMonitorLocked();
        Integer staleRoute = runtime.getRoute();
        restoreDefaultResolverForAllProfiles();
        try {
            controlService.delete();
        } catch (RuntimeException e) {
            LOG.warn("Could not remove WireGuard provider runtime during wipe: {}", e.getClass().getSimpleName());
        }
        try {
            routingController.releaseAllWireGuardProviderRoutes();
            if (staleRoute != null) {
                routingController.cleanupStaleWireGuardProviderRoutes(List.of(staleRoute));
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean WireGuard provider routes during wipe: {}", e.getClass().getSimpleName());
        }
        runtime = new WireGuardProviderRuntimeState();
        runtime.setState(WireGuardProviderState.DISABLED.name());
        try {
            persistRuntime();
        } catch (RuntimeException e) {
            LOG.warn("Could not persist provider disabled state during wipe: {}", e.getClass().getSimpleName());
        }
        try {
            squidConfigController.removeOrphanWireGuardProviderAcls(Set.of());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clean WireGuard provider ACLs during wipe: {}", e.getClass().getSimpleName());
        }
        try {
            if (eblockerDnsServer != null) {
                eblockerDnsServer.removeOrphanWireGuardProviderResolvers(Set.of());
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean WireGuard provider resolvers during wipe: {}", e.getClass().getSimpleName());
        }
        try {
            dataSource.deleteAll(WireGuardProviderProfile.class);
            dataSource.setIdSequence(WireGuardProviderProfile.class, 0);
        } catch (RuntimeException e) {
            LOG.warn("Could not delete WireGuard provider profiles during wipe: {}", e.getClass().getSimpleName());
        }
        if (refreshFirewall) {
            refreshFirewallSafe();
        }
    }

    private void forceTeardownInternal(boolean refreshFirewall) {
        try {
            wipeInternal(refreshFirewall);
        } catch (RuntimeException e) {
            LOG.warn("Could not wipe WireGuard provider state at startup: {}", e.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------
    // Profile switching (SWITCHING with rollback)
    // ------------------------------------------------------------------

    private void switchProfileInternal(WireGuardProviderProfile from, WireGuardProviderProfile target,
                                       int routeB) {
        Integer routeA = runtime.getRoute();
        if (routeA == null || routeA < 1 || routeA > 254) {
            routingController.deleteWireGuardProviderRoute(routeB);
            throw new ActivationException("profile_switch_failed");
        }
        cancelHealthMonitorLocked();
        boolean guardNeeded = from.isKillSwitch() || target.isKillSwitch();
        List<String> guardDevices = unionStrings(from.getDeviceIds(), target.getDeviceIds());
        boolean guardActive = guardNeeded && !guardDevices.isEmpty();
        List<String> guardV4 = unionStrings(WireGuardProviderValidator.effectiveIpv4AllowedIps(from),
                WireGuardProviderValidator.effectiveIpv4AllowedIps(target));
        List<String> guardV6 = unionStrings(WireGuardProviderValidator.effectiveIpv6AllowedIps(from),
                WireGuardProviderValidator.effectiveIpv6AllowedIps(target));
        boolean guardFull = from.getRoutingMode() == WireGuardProviderRoutingMode.FULL_TUNNEL
                || target.getRoutingMode() == WireGuardProviderRoutingMode.FULL_TUNNEL;
        List<String> blockedIds = new ArrayList<>();
        if (computeIpv6Blocked(from)) {
            blockedIds.addAll(from.getDeviceIds());
        }
        if (computeIpv6Blocked(target)) {
            blockedIds.addAll(target.getDeviceIds());
        }
        blockedIds = unionStrings(blockedIds, List.of());
        boolean ipv6Blocked = !blockedIds.isEmpty();

        target.setEnabled(true);
        if (dataSource.save(target, target.getId()) == null) {
            routingController.deleteWireGuardProviderRoute(routeB);
            throw new ActivationException("profile_switch_failed");
        }
        boolean rollbackHandled = false;
        try {
            runtime.setState(WireGuardProviderState.SWITCHING.name());
            runtime.setGuardActive(guardActive);
            runtime.setKillSwitch(guardNeeded);
            runtime.setGuardDeviceIds(guardActive ? guardDevices : List.of());
            runtime.setGuardEffectiveIpv4Cidrs(guardActive ? guardV4 : List.of());
            runtime.setGuardEffectiveIpv6Cidrs(guardActive ? guardV6 : List.of());
            runtime.setGuardFullTunnel(guardActive ? guardFull : null);
            runtime.setDnsServerAddresses(profileDnsServerAddresses(from));
            runtime.setGuardDnsServerAddresses(guardActive
                    ? unionStrings(profileDnsServerAddresses(from), profileDnsServerAddresses(target))
                    : List.of());
            runtime.setIpv6Blocked(ipv6Blocked);
            runtime.setIpv6BlockedDeviceIds(ipv6Blocked ? blockedIds : List.of());
            runtime.setRetryAttempt(0);
            runtime.setNextRetryEpochMillis(null);
            runtime.setLastError(null);
            persistRuntime();
            try {
                networkStateMachine.updateFirewall();
            } catch (RuntimeException e) {
                throw new ActivationException("firewall_failed");
            }
            try {
                controlService.up(target, routeB, WireGuardProviderValidator.effectiveMtu(target));
            } catch (RuntimeException e) {
                throw new ActivationException("helper_up_failed");
            }
            WireGuardProviderRuntimeStatus helperStatus = waitForFirstHandshake();
            try {
                activateConnectedRuntime(target, routeB, helperStatus);
            } catch (RuntimeException e) {
                String reason = e instanceof ActivationException ? ((ActivationException) e).reason : "enable_failed";
                rollbackSwitchFailure(from, target, routeA, routeB, guardNeeded, guardDevices, guardV4,
                        guardV6, guardFull, ipv6Blocked, blockedIds, reason);
                rollbackHandled = true;
                throw new ActivationException(reason);
            }
            from.setEnabled(false);
            safeSave(from);
            target.setEnabled(true);
            safeSave(target);
            cleanupSourceAfterSwitch(from, target, routeA);
            scheduleHealthPollLocked(target);
        } catch (ActivationException e) {
            if (!rollbackHandled) {
                rollbackSwitchFailure(from, target, routeA, routeB, guardNeeded, guardDevices, guardV4,
                        guardV6, guardFull, ipv6Blocked, blockedIds, e.reason);
            }
            throw e;
        } catch (RuntimeException e) {
            if (!rollbackHandled) {
                rollbackSwitchFailure(from, target, routeA, routeB, guardNeeded, guardDevices, guardV4,
                        guardV6, guardFull, ipv6Blocked, blockedIds, "profile_switch_failed");
            }
            throw new ActivationException("profile_switch_failed");
        }
    }

    private void rollbackSwitchFailure(WireGuardProviderProfile from, WireGuardProviderProfile target,
                                       int routeA, int routeB, boolean guardNeeded,
                                       List<String> guardDevices, List<String> guardV4,
                                       List<String> guardV6, boolean guardFull, boolean ipv6Blocked,
                                       List<String> blockedIds, String reason) {
        cancelHealthMonitorLocked();
        // Remove any partial target artifacts before restoring the source.
        restoreDefaultResolverForProfile(target);
        removeProviderResolverConfig(target.getId());
        try {
            squidConfigController.clearWireGuardProviderDevicesAcl(target.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clear target provider Squid ACL during switch rollback: {}",
                    e.getClass().getSimpleName());
        }
        try {
            routingController.deleteWireGuardProviderRoute(routeB);
        } catch (RuntimeException e) {
            LOG.warn("Could not remove target provider route during switch rollback: {}",
                    e.getClass().getSimpleName());
        }
        target.setEnabled(false);
        safeSave(target);
        from.setEnabled(true);
        safeSave(from);
        try {
            prepareRuntimeStarting(from, routeA);
            persistRuntime();
            networkStateMachine.updateFirewall();
            controlService.up(from, routeA, WireGuardProviderValidator.effectiveMtu(from));
            WireGuardProviderRuntimeStatus restoredStatus = waitForFirstHandshake();
            activateConnectedRuntime(from, routeA, restoredStatus);
            scheduleHealthPollLocked(from);
        } catch (RuntimeException restoreException) {
            LOG.warn("Could not restore previous provider profile after failed switch: {}",
                    restoreException.getClass().getSimpleName());
            applySwitchErrorGuard(from, target, routeA, guardNeeded, guardDevices, guardV4, guardV6,
                    guardFull, ipv6Blocked, blockedIds, "profile_switch_failed");
            refreshFirewallSafe();
        }
    }

    private void applySwitchErrorGuard(WireGuardProviderProfile previous, WireGuardProviderProfile target,
                                       int route, boolean guardNeeded,
                                       List<String> guardDevices, List<String> guardV4,
                                       List<String> guardV6, boolean guardFull, boolean ipv6Blocked,
                                       List<String> blockedIds, String reason) {
        boolean guardActive = guardNeeded && !guardDevices.isEmpty();
        WireGuardProviderRuntimeState failed = new WireGuardProviderRuntimeState();
        failed.setState(WireGuardProviderState.ERROR.name());
        failed.setActiveProfileId(previous.getId());
        failed.setActiveProfileName(previous.getName());
        failed.setRoute(route);
        failed.setInterfaceName(PROVIDER_INTERFACE);
        failed.setMarksActive(guardActive);
        failed.setGuardActive(guardActive);
        failed.setGuardDeviceIds(guardActive ? guardDevices : List.of());
        failed.setGuardEffectiveIpv4Cidrs(guardActive ? guardV4 : List.of());
        failed.setGuardEffectiveIpv6Cidrs(guardActive ? guardV6 : List.of());
        failed.setGuardFullTunnel(guardActive ? guardFull : null);
        failed.setIpv6Blocked(ipv6Blocked);
        failed.setIpv6BlockedDeviceIds(ipv6Blocked ? blockedIds : List.of());
        failed.setKillSwitch(guardNeeded);
        failed.setRoutingMode(previous.getRoutingMode().name());
        failed.setDeviceIds(new ArrayList<>(previous.getDeviceIds()));
        failed.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(previous));
        failed.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(previous));
        failed.setTunnelIpv4Addresses(ipv4TunnelAddresses(previous));
        failed.setTunnelIpv6Addresses(ipv6TunnelAddresses(previous));
        failed.setDnsResolverAttached(false);
        failed.setDnsServerAddresses(profileDnsServerAddresses(previous));
        failed.setGuardDnsServerAddresses(guardActive
                ? unionStrings(profileDnsServerAddresses(previous), profileDnsServerAddresses(target))
                : List.of());
        WireGuardProviderPeer firstPeer = previous.getPeers().isEmpty() ? null : previous.getPeers().get(0);
        if (firstPeer != null) {
            failed.setEndpointHost(firstPeer.getEndpoint());
            failed.setEndpointPort(firstPeer.getPort());
            failed.setEndpointResolvedIp(resolveFirstEndpoint(firstPeer));
        }
        failed.setLastError(reason);
        runtime = failed;
        safeSave(previous);
        persistRuntime();
        if (guardActive && effectiveDnsMode(previous) == WireGuardProviderDnsMode.PROFILE) {
            try {
                routingController.setWireGuardProviderDnsRules(route,
                        profileDnsServerAddresses(previous));
            } catch (RuntimeException e) {
                LOG.warn("Could not refresh provider DNS rules after failed switch ERROR: {}",
                        e.getClass().getSimpleName());
            }
            applyFailClosedDnsForGuard(previous);
        } else {
            restoreDefaultResolverForProfile(previous);
            removeProviderResolverConfig(previous.getId());
            runtime.setDnsResolverAttached(false);
            persistRuntime();
            if (!guardActive) {
                try {
                    routingController.clearWireGuardProviderRoutes(route);
                } catch (RuntimeException e) {
                    LOG.warn("Could not clear provider routes after failed switch ERROR: {}",
                            e.getClass().getSimpleName());
                }
            }
        }
        refreshSquidForGuardError(previous, guardActive);
    }

    private void cleanupSourceAfterSwitch(WireGuardProviderProfile from, WireGuardProviderProfile target,
                                          int routeA) {
        try {
            squidConfigController.clearWireGuardProviderDevicesAcl(from.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clear source provider Squid ACL after switch: {}", e.getClass().getSimpleName());
        }
        Set<String> targetDeviceIds = new LinkedHashSet<>(target.getDeviceIds());
        if (eblockerDnsServer != null) {
            for (Device device : devicesForProfile(from)) {
                if (!targetDeviceIds.contains(device.getId())) {
                    try {
                        eblockerDnsServer.useDefaultResolver(device);
                    } catch (RuntimeException e) {
                        LOG.warn("Could not restore default resolver for source provider device: {}",
                                e.getClass().getSimpleName());
                    }
                }
            }
            try {
                eblockerDnsServer.removeWireGuardProviderResolver(from.getId());
            } catch (RuntimeException e) {
                LOG.warn("Could not remove source provider resolver after switch: {}",
                        e.getClass().getSimpleName());
            }
        }
        try {
            routingController.deleteWireGuardProviderRoute(routeA);
        } catch (RuntimeException e) {
            LOG.warn("Could not remove source provider route after switch: {}", e.getClass().getSimpleName());
        }
    }

    private void rollbackFailedSwitchCleanup(WireGuardProviderProfile target, int routeB) {
        cancelHealthMonitorLocked();
        try {
            restoreDefaultResolverForProfile(target);
            removeProviderResolverConfig(target.getId());
        } catch (RuntimeException e) {
            LOG.warn("Could not clean target provider resolver after switch failure: {}",
                    e.getClass().getSimpleName());
        }
        try {
            squidConfigController.clearWireGuardProviderDevicesAcl(target.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clean target provider Squid ACL after switch failure: {}",
                    e.getClass().getSimpleName());
        }
        try {
            routingController.deleteWireGuardProviderRoute(routeB);
        } catch (RuntimeException e) {
            LOG.warn("Could not remove target provider route after switch failure: {}",
                    e.getClass().getSimpleName());
        }
        target.setEnabled(false);
        safeSave(target);
        refreshFirewallSafe();
    }

    // ------------------------------------------------------------------
    // Health monitoring / DEGRADED / retry backoff
    // ------------------------------------------------------------------

    private void cancelHealthMonitorLocked() {
        monitorGeneration++;
        if (healthMonitorHandle != null) {
            try {
                healthMonitorHandle.cancel();
            } catch (RuntimeException ignored) {
                // Best effort cancellation of a scheduled health/retry task.
            }
            healthMonitorHandle = null;
        }
    }

    private void scheduleHealthPollLocked(WireGuardProviderProfile profile) {
        cancelHealthMonitorLocked();
        long generation = monitorGeneration;
        healthMonitorHandle = scheduler.schedule(() -> healthTick(generation), statusIntervalMs);
    }

    private void scheduleRetryLocked(long delayMillis) {
        cancelHealthMonitorLocked();
        long generation = monitorGeneration;
        healthMonitorHandle = scheduler.schedule(() -> retryTick(generation), delayMillis);
    }

    private void healthTick(long generation) {
        synchronized (lock) {
            if (generation != monitorGeneration) {
                return;
            }
            if (runtime.stateEnum() != WireGuardProviderState.CONNECTED) {
                return;
            }
            Integer profileId = runtime.getActiveProfileId();
            if (profileId == null) {
                return;
            }
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, profileId);
            if (profile == null || !profile.isEnabled()) {
                return;
            }
            WireGuardProviderRuntimeStatus status = null;
            try {
                status = controlService.getStatus();
            } catch (RuntimeException e) {
                status = null;
            }
            String reason = null;
            if (status == null || !status.isUp()) {
                reason = "interface_missing";
            } else if (profileHasKeepalive(profile)) {
                long nowSeconds = clock.millis() / 1000L;
                long epoch = status.latestHandshakeEpochSeconds();
                if (epoch <= 0) {
                    Long connectedSince = runtime.getConnectedSinceEpochMillis();
                    if (connectedSince != null
                            && clock.millis() - connectedSince >= handshakeStaleSeconds * 1000L) {
                        reason = "handshake_stale";
                    }
                } else if (nowSeconds - epoch > handshakeStaleSeconds) {
                    reason = "handshake_stale";
                }
            }
            if (reason == null) {
                scheduleHealthPollLocked(profile);
                return;
            }
            enterDegradedLocked(profile, reason);
        }
    }

    private void enterDegradedLocked(WireGuardProviderProfile profile, String reason) {
        runtime.setRetryAttempt(0);
        runtime.setNextRetryEpochMillis(clock.millis() + RETRY_INITIAL_DELAY_MS);
        applyDegradedPolicyLocked(profile, reason);
        scheduleRetryLocked(RETRY_INITIAL_DELAY_MS);
    }

    private void applyDegradedPolicyLocked(WireGuardProviderProfile profile, String reason) {
        List<String> previousDeviceIds = runtime.getDeviceIds();
        runtime.setState(WireGuardProviderState.DEGRADED.name());
        runtime.setActiveProfileName(profile.getName());
        runtime.setLastError(reason);
        runtime.setGuardDeviceIds(List.of());
        runtime.setGuardEffectiveIpv4Cidrs(List.of());
        runtime.setGuardEffectiveIpv6Cidrs(List.of());
        runtime.setGuardFullTunnel(null);
        runtime.setGuardDnsServerAddresses(List.of());
        runtime.setRoutingMode(profile.getRoutingMode().name());
        WireGuardProviderPeer firstPeer = profile.getPeers().isEmpty() ? null : profile.getPeers().get(0);
        if (firstPeer != null) {
            runtime.setEndpointHost(firstPeer.getEndpoint());
            runtime.setEndpointPort(firstPeer.getPort());
            runtime.setEndpointResolvedIp(resolveFirstEndpoint(firstPeer));
        }
        if (profile.isKillSwitch()) {
            runtime.setKillSwitch(true);
            runtime.setGuardActive(!profile.getDeviceIds().isEmpty());
            runtime.setMarksActive(true);
            runtime.setIpv6Blocked(computeIpv6Blocked(profile));
            runtime.setIpv6BlockedDeviceIds(runtime.isIpv6Blocked()
                    ? new ArrayList<>(profile.getDeviceIds()) : List.of());
            runtime.setDeviceIds(new ArrayList<>(profile.getDeviceIds()));
            runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
            runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(profile));
            runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(profile));
            runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(profile));
            runtime.setDnsServerAddresses(profileDnsServerAddresses(profile));
            persistRuntime();
            Integer route = runtime.getRoute();
            if (route != null && route >= 1 && route <= 254) {
                try {
                    routingController.setWireGuardProviderRoutes(route, PROVIDER_INTERFACE,
                            WireGuardProviderValidator.effectiveAllowedIps(profile));
                } catch (RuntimeException e) {
                    LOG.warn("Could not refresh provider routes in DEGRADED state: {}",
                            e.getClass().getSimpleName());
                }
                try {
                    routingController.setWireGuardProviderDnsRules(route, profileDnsServerAddresses(profile));
                } catch (RuntimeException e) {
                    LOG.warn("Could not refresh provider DNS rules in DEGRADED state: {}",
                            e.getClass().getSimpleName());
                }
            }
            if (effectiveDnsMode(profile) == WireGuardProviderDnsMode.PROFILE
                    && !profile.getDnsServers().isEmpty()) {
                applyFailClosedDnsForGuard(profile);
            } else {
                restoreDefaultResolverForProfile(profile);
                removeProviderResolverConfig(profile.getId());
                runtime.setDnsResolverAttached(false);
                persistRuntime();
            }
            restoreDefaultResolverForRemovedDevices(profile, previousDeviceIds);
            refreshSquidForGuardError(profile, true);
            refreshFirewallSafe();
        } else {
            runtime.setKillSwitch(false);
            runtime.setGuardActive(false);
            runtime.setMarksActive(false);
            runtime.setIpv6Blocked(false);
            runtime.setIpv6BlockedDeviceIds(List.of());
            runtime.setDeviceIds(new ArrayList<>(profile.getDeviceIds()));
            runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
            runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(profile));
            runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(profile));
            runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(profile));
            runtime.setDnsServerAddresses(List.of());
            runtime.setDnsResolverAttached(false);
            persistRuntime();
            Integer route = runtime.getRoute();
            if (route != null) {
                try {
                    routingController.clearWireGuardProviderRoutes(route);
                } catch (RuntimeException e) {
                    LOG.warn("Could not clear provider routes during degraded fail-open: {}",
                            e.getClass().getSimpleName());
                }
            }
            restoreDefaultResolverForProfile(profile);
            restoreDefaultResolverForRemovedDevices(profile, previousDeviceIds);
            removeProviderResolverConfig(profile.getId());
            try {
                squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
                squidConfigController.updateSquidConfig();
            } catch (RuntimeException e) {
                LOG.warn("Could not clear provider Squid ACL during degraded fail-open: {}",
                        e.getClass().getSimpleName());
            }
            persistRuntime();
            refreshFirewallSafe();
        }
    }

    private void applyFailClosedDnsForGuard(WireGuardProviderProfile profile) {
        if (effectiveDnsMode(profile) == WireGuardProviderDnsMode.PROFILE
                && !profile.getDnsServers().isEmpty()) {
            try {
                attachProviderResolver(profile);
            } catch (RuntimeException e) {
                LOG.warn("Could not attach fail-closed provider resolver: {}", e.getClass().getSimpleName());
            }
        }
    }

    private void retryTick(long generation) {
        synchronized (lock) {
            if (generation != monitorGeneration) {
                return;
            }
            if (runtime.stateEnum() != WireGuardProviderState.DEGRADED) {
                return;
            }
            Integer profileId = runtime.getActiveProfileId();
            if (profileId == null) {
                return;
            }
            WireGuardProviderProfile profile = dataSource.get(WireGuardProviderProfile.class, profileId);
            if (profile == null || !profile.isEnabled()) {
                return;
            }
            Integer route = runtime.getRoute();
            if (route == null) {
                return;
            }
            WireGuardProviderRuntimeStatus status = null;
            try {
                status = controlService.getStatus();
            } catch (RuntimeException e) {
                status = null;
            }
            if (status == null || !status.isUp()) {
                try {
                    controlService.up(profile, route, WireGuardProviderValidator.effectiveMtu(profile));
                } catch (RuntimeException e) {
                    LOG.info("Provider retry helper up failed: {}", e.getClass().getSimpleName());
                }
                try {
                    status = controlService.getStatus();
                } catch (RuntimeException e) {
                    status = null;
                }
            }
            if (isHandshakeFresh(profile, status)) {
                try {
                    activateConnectedRuntime(profile, route, status);
                    scheduleHealthPollLocked(profile);
                    return;
                } catch (RuntimeException e) {
                    String reason = e instanceof ActivationException
                            ? ((ActivationException) e).reason : "recovery_failed";
                    applyDegradedPolicyLocked(profile, reason);
                }
            }
            int nextAttempt = runtime.getRetryAttempt() + 1;
            long delay = retryDelayForAttempt(nextAttempt);
            runtime.setRetryAttempt(nextAttempt);
            runtime.setNextRetryEpochMillis(clock.millis() + delay);
            persistRuntime();
            scheduleRetryLocked(delay);
        }
    }

    private boolean isHandshakeFresh(WireGuardProviderProfile profile, WireGuardProviderRuntimeStatus status) {
        if (status == null || !status.isUp()) {
            return false;
        }
        long epoch = status.latestHandshakeEpochSeconds();
        if (epoch <= 0) {
            return false;
        }
        if (!profileHasKeepalive(profile)) {
            return true;
        }
        return clock.millis() / 1000L - epoch <= handshakeStaleSeconds;
    }

    private boolean profileHasKeepalive(WireGuardProviderProfile profile) {
        for (WireGuardProviderPeer peer : profile.getPeers()) {
            if (peer != null && peer.getPersistentKeepalive() > 0) {
                return true;
            }
        }
        return false;
    }

    private static long retryDelayForAttempt(int attempt) {
        if (attempt <= 0) {
            return RETRY_INITIAL_DELAY_MS;
        }
        int shift = Math.min(attempt, 4);
        long delay = RETRY_INITIAL_DELAY_MS * (1L << shift);
        return Math.min(RETRY_MAX_DELAY_MS, delay);
    }

    // ------------------------------------------------------------------
    // Active profile edits
    // ------------------------------------------------------------------

    private void restartActiveProfile(WireGuardProviderProfile previous, WireGuardProviderProfile candidate) {
        int route = runtime.getRoute() == null ? 0 : runtime.getRoute();
        if (route < 1) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderEnableFailed");
        }
        cancelHealthMonitorLocked();
        prepareRuntimeStarting(candidate, route);
        persistRuntime();
        try {
            networkStateMachine.updateFirewall();
            controlService.up(candidate, route, WireGuardProviderValidator.effectiveMtu(candidate));
            WireGuardProviderRuntimeStatus helperStatus = waitForFirstHandshake();
            activateConnectedRuntime(candidate, route, helperStatus);
            scheduleHealthPollLocked(candidate);
            return;
        } catch (RuntimeException e) {
            LOG.warn("Could not apply provider profile change while active; restoring previous profile: {}",
                    e.getClass().getSimpleName());
        }
        // Attempt to restore the previous profile under guard.
        try {
            safeSave(previous);
            prepareRuntimeStarting(previous, route);
            persistRuntime();
            networkStateMachine.updateFirewall();
            controlService.up(previous, route, WireGuardProviderValidator.effectiveMtu(previous));
            WireGuardProviderRuntimeStatus restoredStatus = waitForFirstHandshake();
            activateConnectedRuntime(previous, route, restoredStatus);
            scheduleHealthPollLocked(previous);
        } catch (RuntimeException restoreException) {
            LOG.warn("Could not restore previous provider profile after failed change: {}",
                    restoreException.getClass().getSimpleName());
            boolean guardActive = previous.isKillSwitch() && !previous.getDeviceIds().isEmpty();
            boolean ipv6Blocked = computeIpv6Blocked(previous);
            WireGuardProviderRuntimeState failed = new WireGuardProviderRuntimeState();
            failed.setState(WireGuardProviderState.ERROR.name());
            failed.setActiveProfileId(previous.getId());
            failed.setActiveProfileName(previous.getName());
            failed.setRoute(route);
            failed.setInterfaceName(PROVIDER_INTERFACE);
            failed.setMarksActive(guardActive);
            failed.setGuardActive(guardActive);
            failed.setIpv6Blocked(ipv6Blocked);
            failed.setIpv6BlockedDeviceIds(ipv6Blocked
                    ? new ArrayList<>(previous.getDeviceIds()) : List.of());
            failed.setKillSwitch(previous.isKillSwitch());
            failed.setRoutingMode(previous.getRoutingMode().name());
            failed.setDeviceIds(new ArrayList<>(previous.getDeviceIds()));
            failed.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(previous));
            failed.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(previous));
            failed.setTunnelIpv4Addresses(ipv4TunnelAddresses(previous));
            failed.setTunnelIpv6Addresses(ipv6TunnelAddresses(previous));
            failed.setDnsResolverAttached(false);
            failed.setDnsServerAddresses(profileDnsServerAddresses(previous));
            failed.setGuardDnsServerAddresses(List.of());
            WireGuardProviderPeer firstPeer = previous.getPeers().isEmpty()
                    ? null : previous.getPeers().get(0);
            if (firstPeer != null) {
                failed.setEndpointHost(firstPeer.getEndpoint());
                failed.setEndpointPort(firstPeer.getPort());
                failed.setEndpointResolvedIp(resolveFirstEndpoint(firstPeer));
            }
            failed.setLastError("profile_restart_failed");
            runtime = failed;
            safeSave(previous);
            persistRuntime();
            if (guardActive && effectiveDnsMode(previous) == WireGuardProviderDnsMode.PROFILE) {
                applyFailClosedDnsForGuard(previous);
            } else {
                restoreDefaultResolverForProfile(previous);
                removeProviderResolverConfig(previous.getId());
                runtime.setDnsResolverAttached(false);
                persistRuntime();
            }
            refreshSquidForGuardError(previous, guardActive);
            refreshFirewallSafe();
        }
        throw handshakeFailed(candidate.getId(), "profile_restart_failed", null);
    }

    private void syncActiveProfilePeers(WireGuardProviderProfile previous, WireGuardProviderProfile candidate) {
        try {
            controlService.syncConf(candidate);
        } catch (RuntimeException e) {
            safeSave(previous);
            throw handshakeFailed(candidate.getId(), "sync_failed", e);
        }
        updateRuntimeEndpoint(candidate);
        persistRuntime();
    }

    private void applyActiveDevices(WireGuardProviderProfile candidate) {
        List<String> previousDeviceIds = new ArrayList<>(runtime.getDeviceIds());
        boolean ipv6Blocked = computeIpv6Blocked(candidate);
        runtime.setDeviceIds(new ArrayList<>(candidate.getDeviceIds()));
        runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(candidate));
        runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(candidate));
        runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(candidate));
        runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(candidate));
        runtime.setIpv6Blocked(ipv6Blocked);
        runtime.setIpv6BlockedDeviceIds(ipv6Blocked ? new ArrayList<>(candidate.getDeviceIds()) : List.of());
        runtime.setDnsServerAddresses(profileDnsServerAddresses(candidate));
        updateRuntimeEndpoint(candidate);
        if (runtime.stateEnum() == WireGuardProviderState.ERROR
                || runtime.stateEnum() == WireGuardProviderState.DEGRADED) {
            boolean guardActive = runtime.isKillSwitch() && !candidate.getDeviceIds().isEmpty();
            runtime.setGuardActive(guardActive);
            if (runtime.stateEnum() == WireGuardProviderState.ERROR) {
                runtime.setMarksActive(guardActive);
            }
        }
        persistRuntime();
        if (runtime.isDnsResolverAttached() && eblockerDnsServer != null) {
            for (Device device : devicesForProfile(candidate)) {
                try {
                    eblockerDnsServer.useWireGuardProviderResolver(device, candidate.getId());
                } catch (RuntimeException e) {
                    LOG.warn("Could not map provider resolver for device: {}", e.getClass().getSimpleName());
                }
            }
            for (String previousId : previousDeviceIds) {
                if (!candidate.getDeviceIds().contains(previousId)) {
                    Device device = deviceService == null ? null : deviceService.getDeviceById(previousId);
                    if (device != null) {
                        try {
                            eblockerDnsServer.useDefaultResolver(device);
                        } catch (RuntimeException e) {
                            LOG.warn("Could not restore default resolver for removed provider device: {}",
                                    e.getClass().getSimpleName());
                        }
                    }
                }
            }
        }
        try {
            refreshSquidAcl(candidate);
        } catch (RuntimeException e) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed", e);
        }
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException e) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderEnableFailed", e);
        }
    }

    // ------------------------------------------------------------------
    // DNS helpers
    // ------------------------------------------------------------------

    private WireGuardProviderDnsMode effectiveDnsMode(WireGuardProviderProfile profile) {
        if (profile == null) {
            return WireGuardProviderDnsMode.DEFAULT;
        }
        WireGuardProviderDnsMode mode = profile.getDnsMode();
        if (mode != null) {
            return mode;
        }
        return profile.getDnsServers().isEmpty()
                ? WireGuardProviderDnsMode.DEFAULT : WireGuardProviderDnsMode.PROFILE;
    }

    private List<String> profileDnsServerAddresses(WireGuardProviderProfile profile) {
        if (profile == null || effectiveDnsMode(profile) != WireGuardProviderDnsMode.PROFILE) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String server : profile.getDnsServers()) {
            if (server != null && !server.trim().isEmpty()) {
                result.add(server.trim());
            }
        }
        return result;
    }

    private void restoreDefaultResolverForRemovedDevices(WireGuardProviderProfile profile,
                                                         List<String> previousDeviceIds) {
        if (eblockerDnsServer == null || previousDeviceIds == null) {
            return;
        }
        for (String previousId : previousDeviceIds) {
            if (profile.getDeviceIds().contains(previousId)) {
                continue;
            }
            Device device = deviceService == null ? null : deviceService.getDeviceById(previousId);
            if (device != null) {
                try {
                    eblockerDnsServer.useDefaultResolver(device);
                } catch (RuntimeException e) {
                    LOG.warn("Could not restore default resolver for removed provider device: {}",
                            e.getClass().getSimpleName());
                }
            }
        }
    }

    private void applyDnsOnActivate(WireGuardProviderProfile profile) {
        if (effectiveDnsMode(profile) == WireGuardProviderDnsMode.PROFILE
                && !profile.getDnsServers().isEmpty()) {
            attachProviderResolver(profile);
        } else {
            runtime.setDnsResolverAttached(false);
            restoreDefaultResolverForProfile(profile);
            removeProviderResolverConfig(profile.getId());
            persistRuntime();
        }
    }

    private void attachProviderResolver(WireGuardProviderProfile profile) {
        if (eblockerDnsServer == null) {
            runtime.setDnsResolverAttached(false);
            return;
        }
        if (effectiveDnsMode(profile) != WireGuardProviderDnsMode.PROFILE
                || profile.getDnsServers().isEmpty()) {
            runtime.setDnsResolverAttached(false);
            return;
        }
        String ipv4BindHost = firstTunnelAddress(profile, false);
        String ipv6BindHost = firstTunnelAddress(profile, true);
        try {
            boolean registered = eblockerDnsServer.addWireGuardProviderResolver(
                    profile.getId(), profile.getDnsServers(), ipv4BindHost, ipv6BindHost);
            if (!registered) {
                throw new ActivationException("dns_failed");
            }
            for (Device device : devicesForProfile(profile)) {
                eblockerDnsServer.useWireGuardProviderResolver(device, profile.getId());
            }
            runtime.setDnsResolverAttached(true);
            persistRuntime();
        } catch (ActivationException e) {
            runtime.setDnsResolverAttached(false);
            throw e;
        } catch (RuntimeException e) {
            runtime.setDnsResolverAttached(false);
            throw new ActivationException("dns_failed");
        }
    }

    private void restoreDefaultResolverForProfile(WireGuardProviderProfile profile) {
        if (eblockerDnsServer == null || profile == null) {
            return;
        }
        for (Device device : devicesForProfile(profile)) {
            try {
                eblockerDnsServer.useDefaultResolver(device);
            } catch (RuntimeException e) {
                LOG.warn("Could not restore default resolver for provider device: {}",
                        e.getClass().getSimpleName());
            }
        }
    }

    private void restoreDefaultResolverForAllProfiles() {
        if (eblockerDnsServer == null) {
            return;
        }
        for (WireGuardProviderProfile profile : loadProfiles()) {
            restoreDefaultResolverForProfile(profile);
        }
    }

    private void removeProviderResolverConfig(int profileId) {
        if (eblockerDnsServer == null) {
            return;
        }
        try {
            eblockerDnsServer.removeWireGuardProviderResolver(profileId);
        } catch (RuntimeException e) {
            LOG.warn("Could not remove provider resolver config: {}", e.getClass().getSimpleName());
        }
    }

    private String firstTunnelAddress(WireGuardProviderProfile profile, boolean ipv6) {
        for (String address : ipv6 ? ipv6TunnelAddresses(profile) : ipv4TunnelAddresses(profile)) {
            if (address != null && !address.trim().isEmpty()) {
                return address.trim();
            }
        }
        return null;
    }

    private List<String> ipv6TunnelAddresses(WireGuardProviderProfile profile) {
        List<String> result = new ArrayList<>();
        for (String address : profile.getAddresses()) {
            if (address == null || address.indexOf(':') < 0) {
                continue;
            }
            String value = address.trim();
            if (!value.contains("/")) {
                value = value + "/128";
            }
            try {
                result.add(Ipv6Cidr.parse(value).getNetworkAddress());
            } catch (IllegalArgumentException ignored) {
                // Validated elsewhere; skip malformed values.
            }
        }
        return result;
    }

    private boolean isIpv6FeatureEnabled() {
        return featureToggleRouter != null && featureToggleRouter.isIp6Enabled();
    }

    private boolean isIpv6CapableNetwork() {
        if (isIpv6FeatureEnabled()) {
            return true;
        }
        return systemProbe != null && systemProbe.hasGlobalIpv6Address();
    }

    private boolean isDnsEnabled() {
        return eblockerDnsServer == null || eblockerDnsServer.isEnabled();
    }

    private boolean computeIpv6Blocked(WireGuardProviderProfile profile) {
        if (profile == null) {
            return false;
        }
        boolean ipv4OnlyFullTunnel = profile.getRoutingMode() == WireGuardProviderRoutingMode.FULL_TUNNEL
                && !WireGuardProviderValidator.hasIpv6Address(profile);
        return ipv4OnlyFullTunnel && isIpv6CapableNetwork();
    }

    private static List<String> unionStrings(Collection<String> a, Collection<String> b) {
        Set<String> result = new LinkedHashSet<>();
        if (a != null) {
            result.addAll(a);
        }
        if (b != null) {
            result.addAll(b);
        }
        return new ArrayList<>(result);
    }

    // ------------------------------------------------------------------
    // Key resolution helpers
    // ------------------------------------------------------------------

    private void resolveKeysForCreate(WireGuardProviderProfile profile) {
        WireGuardProviderControlService.Keypair keypair;
        try {
            keypair = controlService.deriveOrGenerateKeypair(profile.getPrivateKey());
        } catch (RuntimeException e) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderKeypairFailed", e);
        }
        if (!WireGuardProviderValidator.isValidWireGuardKey(keypair.getPrivateKey())
                || !WireGuardProviderValidator.isValidWireGuardKey(keypair.getPublicKey())) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderKeypairFailed");
        }
        profile.setPrivateKey(keypair.getPrivateKey());
        profile.setPublicKey(keypair.getPublicKey());
    }

    private void resolveKeysForUpdate(WireGuardProviderProfile candidate,
                                      WireGuardProviderProfile existing) {
        if (Objects.equals(candidate.getPrivateKey(), existing.getPrivateKey())
                && candidate.getPublicKey() != null) {
            return;
        }
        WireGuardProviderControlService.Keypair keypair;
        try {
            keypair = controlService.deriveOrGenerateKeypair(candidate.getPrivateKey());
        } catch (RuntimeException e) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderKeypairFailed", e);
        }
        if (!WireGuardProviderValidator.isValidWireGuardKey(keypair.getPrivateKey())
                || !WireGuardProviderValidator.isValidWireGuardKey(keypair.getPublicKey())) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderKeypairFailed");
        }
        candidate.setPrivateKey(keypair.getPrivateKey());
        candidate.setPublicKey(keypair.getPublicKey());
    }

    // ------------------------------------------------------------------
    // Device assignment / conflicts
    // ------------------------------------------------------------------

    private Set<String> normalizeDeviceIds(List<String> rawDeviceIds) {
        List<WireGuardProviderFieldError> errors = new ArrayList<>();
        Set<String> result = new LinkedHashSet<>();
        if (rawDeviceIds == null) {
            return result;
        }
        for (String raw : rawDeviceIds) {
            if (raw == null || raw.trim().isEmpty()) {
                errors.add(new WireGuardProviderFieldError("deviceIds", null, "invalid_device_id",
                        "Device id must not be empty."));
                continue;
            }
            if (hasControlCharacters(raw)) {
                errors.add(new WireGuardProviderFieldError("deviceIds", null, "invalid_device_id",
                        "Device id must not contain control characters."));
                continue;
            }
            result.add(raw.trim());
        }
        if (!errors.isEmpty()) {
            throw new WireGuardProviderValidationException(errors);
        }
        return result;
    }

    private void validateDeviceAssignment(Set<String> deviceIds, Integer targetProfileId, boolean force) {
        List<WireGuardProviderFieldError> errors = new ArrayList<>();
        Map<String, Device> devices = trackedDevices();
        for (String deviceId : deviceIds) {
            if (!devices.containsKey(deviceId)) {
                errors.add(new WireGuardProviderFieldError("deviceIds", null, "unknown_device",
                        "Device id is not a tracked device."));
            }
        }
        if (!errors.isEmpty()) {
            throw new WireGuardProviderValidationException(errors);
        }
        List<WireGuardProviderDeviceConflict> conflicts = findConflicts(deviceIds, targetProfileId, devices);
        if (!conflicts.isEmpty() && !force) {
            WireGuardProviderErrorResponse error = new WireGuardProviderErrorResponse(
                    "device_conflict",
                    "adminconsole.developer.error.wireguardProviderDeviceConflict");
            error.setProfileId(targetProfileId);
            error.setConflicts(conflicts);
            throw new WireGuardProviderConflictException(409, error);
        }
    }

    private List<WireGuardProviderDeviceConflict> findConflicts(Set<String> deviceIds, Integer targetProfileId,
                                                               Map<String, Device> devices) {
        List<WireGuardProviderDeviceConflict> conflicts = new ArrayList<>();
        for (String deviceId : deviceIds) {
            Device device = devices.get(deviceId);
            if (device == null) {
                continue;
            }
            String name = device.getName();
            if (device.isRoutedThroughTor() || (device.isUseAnonymizationService() && device.isRoutedThroughTor())) {
                conflicts.add(new WireGuardProviderDeviceConflict(deviceId, name,
                        WireGuardProviderDeviceConflict.TOR));
            } else if (device.getUseVPNProfileID() != null) {
                conflicts.add(new WireGuardProviderDeviceConflict(deviceId, name,
                        WireGuardProviderDeviceConflict.VPN_CONNECT));
            } else if (assignedToOtherProfile(deviceId, targetProfileId)) {
                conflicts.add(new WireGuardProviderDeviceConflict(deviceId, name,
                        WireGuardProviderDeviceConflict.WIREGUARD_PROVIDER));
            }
        }
        return conflicts;
    }

    private boolean assignedToOtherProfile(String deviceId, Integer targetProfileId) {
        for (WireGuardProviderProfile profile : loadProfiles()) {
            if (targetProfileId != null && profile.getId() == targetProfileId) {
                continue;
            }
            if (profile.getDeviceIds().contains(deviceId)) {
                return true;
            }
        }
        return false;
    }

    private void allowReassignConflicts(Set<String> deviceIds, Integer targetProfileId) {
        Map<String, Device> devices = trackedDevices();
        List<WireGuardProviderDeviceConflict> conflicts = findConflicts(deviceIds, targetProfileId, devices);
        for (WireGuardProviderDeviceConflict conflict : conflicts) {
            Device device = devices.get(conflict.getDeviceId());
            if (device == null) {
                continue;
            }
            if (WireGuardProviderDeviceConflict.TOR.equals(conflict.getReason())) {
                if (anonymousService != null) {
                    anonymousService.disableTor(device);
                }
            } else if (WireGuardProviderDeviceConflict.VPN_CONNECT.equals(conflict.getReason())) {
                if (anonymousService != null) {
                    anonymousService.disableVpn(device);
                }
            } else if (WireGuardProviderDeviceConflict.WIREGUARD_PROVIDER.equals(conflict.getReason())) {
                for (WireGuardProviderProfile profile : loadProfiles()) {
                    if (targetProfileId != null && profile.getId() == targetProfileId) {
                        continue;
                    }
                    if (profile.getDeviceIds().contains(conflict.getDeviceId())) {
                        WireGuardProviderProfile updated = copyProfile(profile);
                        Set<String> ids = new LinkedHashSet<>(updated.getDeviceIds());
                        ids.remove(conflict.getDeviceId());
                        updated.setDeviceIds(ids);
                        safeSave(updated);
                        if (isRuntimeProfile(updated.getId())) {
                            boolean wasMappedToResolver = runtime.isDnsResolverAttached();
                            boolean ipv6Blocked = computeIpv6Blocked(updated);
                            runtime.setDeviceIds(new ArrayList<>(updated.getDeviceIds()));
                            runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator
                                    .effectiveIpv4AllowedIps(updated));
                            runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator
                                    .effectiveIpv6AllowedIps(updated));
                            runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(updated));
                            runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(updated));
                            runtime.setIpv6Blocked(ipv6Blocked);
                            runtime.setIpv6BlockedDeviceIds(ipv6Blocked
                                    ? new ArrayList<>(updated.getDeviceIds()) : List.of());
                            if (runtime.stateEnum() == WireGuardProviderState.ERROR
                                    || runtime.stateEnum() == WireGuardProviderState.DEGRADED) {
                                boolean guardActive = runtime.isKillSwitch()
                                        && !updated.getDeviceIds().isEmpty();
                                runtime.setGuardActive(guardActive);
                                if (runtime.stateEnum() == WireGuardProviderState.ERROR) {
                                    runtime.setMarksActive(guardActive);
                                }
                            }
                            persistRuntime();
                            if (wasMappedToResolver && eblockerDnsServer != null) {
                                try {
                                    eblockerDnsServer.useDefaultResolver(device);
                                } catch (RuntimeException e) {
                                    LOG.warn("Could not restore default resolver for reassigned device: {}",
                                            e.getClass().getSimpleName());
                                }
                            }
                            try {
                                refreshSquidAcl(updated);
                            } catch (RuntimeException e) {
                                LOG.warn("Could not refresh Squid ACL of source provider profile {}: {}",
                                        updated.getId(), e.getClass().getSimpleName());
                            }
                            refreshFirewallSafe();
                        }
                    }
                }
            }
        }
    }

    private Map<String, Device> trackedDevices() {
        Map<String, Device> result = new HashMap<>();
        if (deviceService == null) {
            return result;
        }
        Collection<Device> devices = deviceService.getDevices(false);
        if (devices != null) {
            for (Device device : devices) {
                if (device != null && device.getId() != null) {
                    result.put(device.getId(), device);
                }
            }
        }
        return result;
    }

    private Set<Device> devicesForProfile(WireGuardProviderProfile profile) {
        Set<Device> result = new LinkedHashSet<>();
        Map<String, Device> devices = trackedDevices();
        for (String id : profile.getDeviceIds()) {
            Device device = devices.get(id);
            if (device != null) {
                result.add(device);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Preflight
    // ------------------------------------------------------------------

    private WireGuardProviderPreflightReport evaluatePreflight(Integer profileId) {
        List<WireGuardPreflightCheck> checks = new ArrayList<>();
        add(checks, "developer_mode", WireGuardPreflightCheck.PASS, "active");
        WireGuardExperimentMode serverMode = serverService == null
                ? WireGuardExperimentMode.AUS : serverService.getMode();
        boolean serverBlocked = isServerActivationBlocked();
        add(checks, "server_mode_exclusion",
                !serverBlocked ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                serverMode != null && serverMode != WireGuardExperimentMode.AUS
                        ? serverMode.name() : (serverBlocked ? "transitioning" : "AUS"));

        WireGuardProviderProfile profile = null;
        boolean profileValid = false;
        List<WireGuardProviderFieldError> profileErrors = List.of();
        if (profileId != null) {
            profile = dataSource.get(WireGuardProviderProfile.class, profileId);
            if (profile == null) {
                add(checks, "profile_validation", WireGuardPreflightCheck.FAIL, "not_found");
            } else {
                profileErrors = validator.validateModel(copyProfile(profile), false);
                profileValid = profileErrors.isEmpty();
                add(checks, "profile_validation",
                        profileValid ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                        profileValid ? "valid" : "invalid");
            }
        } else {
            add(checks, "profile_validation", WireGuardPreflightCheck.PASS, "not_selected");
        }

        WireGuardProviderRuntimeStatus helperStatus = null;
        try {
            helperStatus = controlService.getStatus();
        } catch (RuntimeException e) {
            helperStatus = null;
        }
        add(checks, "wireguard_helper", helperStatus != null ? WireGuardPreflightCheck.PASS
                : WireGuardPreflightCheck.FAIL, helperStatus != null ? "available" : "unavailable");
        boolean moduleAvailable = (helperStatus != null && helperStatus.isModuleAvailable())
                || (systemProbe != null && systemProbe.isKernelModuleAvailable());
        add(checks, "wireguard_module", moduleAvailable ? WireGuardPreflightCheck.PASS
                : WireGuardPreflightCheck.FAIL, moduleAvailable ? "available" : "missing");
        boolean toolsAvailable = (helperStatus != null && helperStatus.isToolsAvailable())
                || (systemProbe != null && systemProbe.areToolsAvailable());
        add(checks, "wireguard_tools", toolsAvailable ? WireGuardPreflightCheck.PASS
                : WireGuardPreflightCheck.FAIL, toolsAvailable ? "available" : "missing");

        boolean ipv6Feature = isIpv6FeatureEnabled();
        boolean ipv6Forwarding = systemProbe != null && systemProbe.isIpv6ForwardingEnabled();
        boolean ipv6Nat66 = systemProbe != null && systemProbe.isIp6TablesNatAvailable();
        boolean dnsEnabled = isDnsEnabled();

        if (profile != null && profileValid) {
            evaluateEndpointCheck(checks, profile);
            add(checks, "ipv4_runtime", WireGuardPreflightCheck.PASS, "active");
            add(checks, "mtu", WireGuardPreflightCheck.PASS,
                    Integer.toString(WireGuardProviderValidator.effectiveMtu(profile)));
            WireGuardProviderDnsMode dnsMode = effectiveDnsMode(profile);
            add(checks, "dns_mode", WireGuardPreflightCheck.PASS, dnsMode.name());
            if (dnsMode == WireGuardProviderDnsMode.PROFILE) {
                if (!dnsEnabled) {
                    add(checks, "dns_runtime", WireGuardPreflightCheck.FAIL, "dns_disabled");
                } else if (!dnsServerFamiliesHaveTunnelAddress(profile)) {
                    add(checks, "dns_runtime", WireGuardPreflightCheck.FAIL, "dns_server_unroutable");
                } else {
                    add(checks, "dns_runtime", WireGuardPreflightCheck.PASS, "resolver_ready");
                }
            } else {
                add(checks, "dns_runtime", WireGuardPreflightCheck.PASS, "default_resolver");
            }
            evaluateDnsLeakCheck(checks, profile);
            List<WireGuardProviderDeviceConflict> conflicts = findConflicts(profile.getDeviceIds(),
                    profile.getId(), trackedDevices());
            add(checks, "device_conflicts",
                    conflicts.isEmpty() ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.WARN,
                    conflicts.isEmpty() ? "none" : Integer.toString(conflicts.size()));

            boolean ipv6Required = WireGuardProviderValidator.hasIpv6RuntimeRequirement(profile);
            if (ipv6Required) {
                add(checks, "ipv6_feature",
                        ipv6Feature ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                        ipv6Feature ? "enabled" : "disabled");
                add(checks, "ipv6_forwarding",
                        ipv6Forwarding ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                        ipv6Forwarding ? "enabled" : "disabled");
                add(checks, "ipv6_nat66",
                        ipv6Nat66 ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                        ipv6Nat66 ? "available" : "unavailable");
                add(checks, "ipv6_dns",
                        dnsEnabled ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                        dnsEnabled ? "enabled" : "disabled");
                String missing = !ipv6Feature ? "feature_disabled"
                        : !ipv6Forwarding ? "forwarding_disabled"
                        : !ipv6Nat66 ? "nat66_unavailable"
                        : !dnsEnabled ? "dns_disabled" : null;
                add(checks, "ipv6_readiness", missing == null
                        ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.FAIL,
                        missing == null ? "dual_stack" : missing);
            } else {
                add(checks, "ipv6_feature", WireGuardPreflightCheck.PASS, "not_required");
                add(checks, "ipv6_forwarding", WireGuardPreflightCheck.PASS, "not_required");
                add(checks, "ipv6_nat66", WireGuardPreflightCheck.PASS, "not_required");
                add(checks, "ipv6_dns", WireGuardPreflightCheck.PASS, "not_required");
                if (isIpv6CapableNetwork()) {
                    add(checks, "ipv6_readiness", WireGuardPreflightCheck.WARN, "ipv6_blocked");
                } else {
                    add(checks, "ipv6_readiness", WireGuardPreflightCheck.PASS, "not_required");
                }
            }
        } else if (profile == null) {
            add(checks, "endpoint_resolution", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "ipv4_runtime", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "mtu", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "dns_mode", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "dns_runtime", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "dns_leak_risk", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "device_conflicts", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            for (String id : List.of("ipv6_feature", "ipv6_forwarding", "ipv6_nat66", "ipv6_dns")) {
                add(checks, id, profileId == null ? WireGuardPreflightCheck.PASS
                        : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            }
            add(checks, "ipv6_readiness", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
        } else {
            add(checks, "endpoint_resolution", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "ipv4_runtime", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "mtu", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "dns_mode", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "dns_runtime", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "dns_leak_risk", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "device_conflicts", WireGuardPreflightCheck.FAIL, "profile_invalid");
            for (String id : List.of("ipv6_feature", "ipv6_forwarding", "ipv6_nat66", "ipv6_dns")) {
                add(checks, id, WireGuardPreflightCheck.FAIL, "profile_invalid");
            }
            add(checks, "ipv6_readiness", WireGuardPreflightCheck.FAIL, "profile_invalid");
        }

        boolean openVpnMobile = dataSource != null && dataSource.getOpenVpnServerState();
        add(checks, "openvpn_mobile", openVpnMobile ? WireGuardPreflightCheck.WARN
                : WireGuardPreflightCheck.PASS, openVpnMobile ? "active_warn_only" : "off");

        boolean fwmarkAvailable = routingController != null && routingController.hasAvailableRoute();
        boolean providerRouteHeld = runtime.getRoute() != null
                && Integer.valueOf(profileId == null ? -1 : profileId).equals(runtime.getActiveProfileId());
        add(checks, "fwmark_available",
                fwmarkAvailable || providerRouteHeld ? WireGuardPreflightCheck.PASS
                        : WireGuardPreflightCheck.FAIL,
                fwmarkAvailable || providerRouteHeld ? "available" : "exhausted");
        boolean staleWg1 = helperStatus != null && helperStatus.isUp()
                && runtime.getActiveProfileId() == null;
        add(checks, "stale_wg1", staleWg1 ? WireGuardPreflightCheck.WARN : WireGuardPreflightCheck.PASS,
                helperStatus == null ? "unknown" : (helperStatus.isUp() ? "up" : "down"));

        WireGuardProviderPreflightReport report = new WireGuardProviderPreflightReport();
        report.setProfileId(profileId);
        report.setChecks(checks);
        int warnings = 0;
        boolean blocked = false;
        for (WireGuardPreflightCheck check : checks) {
            if (WireGuardPreflightCheck.FAIL.equals(check.getStatus())) {
                blocked = true;
            } else if (WireGuardPreflightCheck.WARN.equals(check.getStatus())) {
                warnings++;
            }
        }
        report.setWarnings(warnings);
        report.setBlocked(blocked);
        report.setPassed(!blocked);
        report.setRequiresConfirmation(!blocked && warnings > 0);
        return report;
    }

    private void evaluateDnsLeakCheck(List<WireGuardPreflightCheck> checks, WireGuardProviderProfile profile) {
        WireGuardProviderDnsMode dnsMode = effectiveDnsMode(profile);
        boolean fullTunnel = profile.getRoutingMode() == WireGuardProviderRoutingMode.FULL_TUNNEL;
        if (dnsMode == WireGuardProviderDnsMode.PROFILE) {
            if (fullTunnel) {
                add(checks, "dns_leak_risk", WireGuardPreflightCheck.PASS, "profile_dns_via_tunnel");
                return;
            }
            int unrouted = 0;
            for (String server : profile.getDnsServers()) {
                if (!dnsServerIsRoutedByProfile(profile, server)) {
                    unrouted++;
                }
            }
            if (unrouted > 0) {
                add(checks, "dns_leak_risk", WireGuardPreflightCheck.WARN, "dns_server_not_routed");
            } else {
                add(checks, "dns_leak_risk", WireGuardPreflightCheck.PASS, "dns_servers_routed");
            }
            return;
        }
        if (fullTunnel) {
            if (profile.isAcceptDnsLeak()) {
                add(checks, "dns_leak_risk", WireGuardPreflightCheck.PASS, "dns_leak_accepted");
            } else if (profile.isKillSwitch()) {
                add(checks, "dns_leak_risk", WireGuardPreflightCheck.FAIL,
                        "dns_leak_requires_profile_or_accept");
            } else {
                add(checks, "dns_leak_risk", WireGuardPreflightCheck.WARN, "dns_leak_warning");
            }
        } else {
            add(checks, "dns_leak_risk", WireGuardPreflightCheck.PASS, "default_resolver_wan_ok");
        }
    }

    private boolean dnsServerFamiliesHaveTunnelAddress(WireGuardProviderProfile profile) {
        for (String server : profile.getDnsServers()) {
            if (server == null) {
                continue;
            }
            if (server.indexOf(':') >= 0) {
                if (!WireGuardProviderValidator.hasIpv6Address(profile)) {
                    return false;
                }
            } else if (ipv4TunnelAddresses(profile).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private boolean dnsServerIsRoutedByProfile(WireGuardProviderProfile profile, String server) {
        if (server == null) {
            return false;
        }
        List<String> cidrs = WireGuardProviderValidator.effectiveAllowedIps(profile);
        boolean ipv6 = server.indexOf(':') >= 0;
        for (String cidr : cidrs) {
            if (cidr == null) {
                continue;
            }
            try {
                if (ipv6) {
                    if (cidr.indexOf(':') >= 0 && Ipv6Cidr.parse(cidr).containsAddress(server)) {
                        return true;
                    }
                } else if (cidr.indexOf(':') < 0 && Ipv4Cidr.parse(cidr).containsAddress(server)) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
                // Validated profiles only carry canonical CIDRs.
            }
        }
        return false;
    }

    private void evaluateEndpointCheck(List<WireGuardPreflightCheck> checks, WireGuardProviderProfile profile) {
        if (systemProbe == null || profile.getPeers().isEmpty()) {
            add(checks, "endpoint_resolution", WireGuardPreflightCheck.PASS, "not_checked");
            return;
        }
        String firstHost = null;
        String firstResolved = null;
        for (WireGuardProviderPeer peer : profile.getPeers()) {
            List<String> resolved;
            try {
                resolved = systemProbe.resolveHost(peer.getEndpoint());
            } catch (RuntimeException e) {
                resolved = List.of();
            }
            if (resolved == null || resolved.isEmpty()) {
                add(checks, "endpoint_resolution", WireGuardPreflightCheck.FAIL, "unresolved");
                return;
            }
            if (firstHost == null) {
                firstHost = peer.getEndpoint();
                firstResolved = resolved.get(0);
            }
            boolean routable = false;
            for (String ip : resolved) {
                boolean wan;
                try {
                    wan = systemProbe.isWanRoutable(ip);
                } catch (RuntimeException e) {
                    wan = false;
                }
                if (wan) {
                    routable = true;
                    break;
                }
            }
            if (!routable) {
                add(checks, "endpoint_resolution", WireGuardPreflightCheck.FAIL, "not_routable_on_wan");
                return;
            }
        }
        add(checks, "endpoint_resolution", WireGuardPreflightCheck.PASS,
                firstHost + "->" + firstResolved);
    }

    private void add(List<WireGuardPreflightCheck> checks, String id, String status, String value) {
        checks.add(new WireGuardPreflightCheck(id, status,
                "adminconsole.developer.wireguard.provider.check." + id, value));
    }

    private String firstFailureValue(WireGuardProviderPreflightReport report) {
        for (WireGuardPreflightCheck check : report.getChecks()) {
            if (WireGuardPreflightCheck.FAIL.equals(check.getStatus())) {
                if ("server_mode_exclusion".equals(check.getId())) {
                    return "wireguard_server_active";
                }
                if ("profile_validation".equals(check.getId())) {
                    return "stored_profile_invalid";
                }
                return check.getId() + ":" + check.getValue();
            }
        }
        return "preflight_failed";
    }

    // ------------------------------------------------------------------
    // Status / view building
    // ------------------------------------------------------------------

    private WireGuardProviderStatusView buildStatus() {
        synchronized (lock) {
            WireGuardProviderStatusView view = new WireGuardProviderStatusView();
            WireGuardProviderState state = runtime.stateEnum();
            view.setState(state.name());
            view.setEnabled(state == WireGuardProviderState.STARTING
                    || state == WireGuardProviderState.CONNECTED
                    || state == WireGuardProviderState.DEGRADED
                    || state == WireGuardProviderState.SWITCHING);
            view.setActiveProfileId(runtime.getActiveProfileId());
            view.setActiveProfileName(runtime.getActiveProfileName());
            view.setInterfaceName(PROVIDER_INTERFACE);
            view.setRoute(runtime.getRoute());
            view.setGuardActive(runtime.isGuardActive());
            view.setKillSwitchActive(runtime.isGuardActive());
            view.setIpv6Blocked(runtime.isIpv6Blocked());
            view.setAssignedDeviceIds(runtime.getDeviceIds());
            view.setDnsResolverAttached(runtime.isDnsResolverAttached());
            view.setLastError(runtime.getLastError());
            if (serverService == null) {
                view.setServerMode(WireGuardExperimentMode.AUS.name());
            } else {
                WireGuardExperimentMode serverMode = serverService.getMode();
                if (serverMode != null && serverMode != WireGuardExperimentMode.AUS) {
                    view.setServerMode(serverMode.name());
                } else {
                    // Match the preflight server_mode_exclusion value while a
                    // server transition is reserved/in progress instead of
                    // claiming AUS (which would hide the exclusion).
                    view.setServerMode(serverService.isProviderActivationBlocked()
                            ? "transitioning" : WireGuardExperimentMode.AUS.name());
                }
            }
            view.setRetryAttempt(runtime.getRetryAttempt());
            if (runtime.getNextRetryEpochMillis() != null) {
                long remaining = runtime.getNextRetryEpochMillis() - clock.millis();
                view.setRetryInSeconds((int) Math.max(0L, (remaining + 999L) / 1000L));
            } else {
                view.setRetryInSeconds(null);
            }
            WireGuardProviderCapabilities capabilities = new WireGuardProviderCapabilities();
            view.setCapabilities(capabilities);

            WireGuardProviderProfile activeProfile = null;
            if (runtime.getActiveProfileId() != null) {
                activeProfile = dataSource.get(WireGuardProviderProfile.class, runtime.getActiveProfileId());
            }
            view.setKillSwitchConfigured(activeProfile != null && activeProfile.isKillSwitch());
            if (activeProfile != null) {
                view.setAddresses(activeProfile.getAddresses());
                view.setDnsMode(activeProfile.getDnsMode() == null
                        ? null : activeProfile.getDnsMode().name());
                if (!activeProfile.getPeers().isEmpty()) {
                    WireGuardProviderPeer peer = activeProfile.getPeers().get(0);
                    view.setEndpointHost(peer.getEndpoint());
                    view.setEndpointPort(peer.getPort());
                }
            }
            if (runtime.getEndpointHost() != null) {
                view.setEndpointHost(runtime.getEndpointHost());
                view.setEndpointPort(runtime.getEndpointPort());
            }
            view.setEndpointResolvedIp(runtime.getEndpointResolvedIp());

            WireGuardProviderRuntimeStatus helperStatus = null;
            try {
                helperStatus = controlService.getStatus();
            } catch (RuntimeException e) {
                helperStatus = null;
            }
            view.setHelper(helperStatus);
            if (helperStatus != null) {
                long epoch = helperStatus.latestHandshakeEpochSeconds();
                if (epoch > 0) {
                    view.setLatestHandshakeEpochSeconds(epoch);
                    long now = clock.millis() / 1000L;
                    view.setLatestHandshakeAgeSeconds(Math.max(0L, now - epoch));
                }
                view.setRxBytes(helperStatus.totalRxBytes());
                view.setTxBytes(helperStatus.totalTxBytes());
            }
            return view;
        }
    }

    private WireGuardProviderProfileView toView(WireGuardProviderProfile profile) {
        return toView(profile, true);
    }

    private WireGuardProviderProfileView toView(WireGuardProviderProfile profile, boolean filterStaleDevices) {
        WireGuardProviderProfileView view = new WireGuardProviderProfileView();
        if (profile == null) {
            return view;
        }
        view.setId(profile.getId());
        view.setName(profile.getName());
        view.setDescription(profile.getDescription());
        view.setEnabled(profile.isEnabled());
        view.setHasPrivateKey(profile.getPrivateKey() != null && !profile.getPrivateKey().isEmpty());
        WireGuardProviderDnsMode dnsMode = profile.getDnsMode();
        if (dnsMode == null) {
            dnsMode = profile.getDnsServers().isEmpty()
                    ? WireGuardProviderDnsMode.DEFAULT : WireGuardProviderDnsMode.PROFILE;
        }
        view.setDnsMode(dnsMode.name());
        boolean anyPsk = false;
        List<WireGuardProviderPeerView> peers = new ArrayList<>();
        for (WireGuardProviderPeer peer : profile.getPeers()) {
            WireGuardProviderPeerView peerView = WireGuardProviderPeerView.fromPeer(peer);
            anyPsk |= peerView.isHasPresharedKey();
            peers.add(peerView);
        }
        view.setHasPresharedKey(anyPsk);
        view.setPublicKey(profile.getPublicKey());
        view.setAddresses(profile.getAddresses());
        view.setDnsServers(profile.getDnsServers());
        view.setMtu(profile.getMtu());
        view.setEffectiveMtu(WireGuardProviderValidator.effectiveMtu(profile));
        view.setRoutingMode(profile.getRoutingMode().name());
        view.setCustomAllowedIps(profile.getCustomAllowedIps());
        view.setEffectiveAllowedIps(WireGuardProviderValidator.effectiveAllowedIps(profile));
        view.setKillSwitch(profile.isKillSwitch());
        view.setAcceptDnsLeak(profile.isAcceptDnsLeak());
        Set<String> deviceIds = new LinkedHashSet<>(profile.getDeviceIds());
        if (filterStaleDevices && deviceService != null) {
            Map<String, Device> devices = trackedDevices();
            deviceIds.removeIf(id -> !devices.containsKey(id));
        }
        view.setDeviceIds(deviceIds);
        view.setPeers(peers);
        return view;
    }

    private WireGuardProviderRoutingView toRoutingView(WireGuardProviderProfile profile) {
        WireGuardProviderRoutingView view = new WireGuardProviderRoutingView();
        view.setProfileId(profile.getId());
        view.setRoutingMode(profile.getRoutingMode().name());
        view.setCustomAllowedIps(profile.getCustomAllowedIps());
        view.setEffectiveAllowedIps(WireGuardProviderValidator.effectiveAllowedIps(profile));
        view.setEffectiveMtu(WireGuardProviderValidator.effectiveMtu(profile));
        return view;
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private boolean isActiveProfile(int id) {
        return Integer.valueOf(id).equals(runtime.getActiveProfileId())
                && (runtime.stateEnum() == WireGuardProviderState.CONNECTED
                || runtime.stateEnum() == WireGuardProviderState.STARTING);
    }

    /**
     * Applies profile edits that affect the runtime guard inputs while the
     * profile is in a non-ACTIVE but runtime-owned state (ERROR-with-route/
     * guard, DEGRADED). No tunnel restart is attempted; runtime device ids,
     * CIDRs, routing mode, endpoint and guard flag are updated and persisted
     * so provider-guard and status stay consistent with the profile.
     */
    private void applyRuntimeOwnedProfileUpdate(WireGuardProviderProfile candidate,
                                                boolean guardInputsChanged, boolean devicesChanged) {
        WireGuardProviderState state = runtime.stateEnum();
        if (state == WireGuardProviderState.DEGRADED) {
            if (guardInputsChanged || devicesChanged) {
                applyDegradedPolicyLocked(candidate, runtime.getLastError() == null
                        ? "degraded" : runtime.getLastError());
            } else {
                runtime.setActiveProfileName(candidate.getName());
                updateRuntimeEndpoint(candidate);
                persistRuntime();
            }
            return;
        }
        if (state == WireGuardProviderState.ERROR) {
            if (!guardInputsChanged && !devicesChanged) {
                runtime.setActiveProfileName(candidate.getName());
                updateRuntimeEndpoint(candidate);
                persistRuntime();
                return;
            }
            List<String> previousDeviceIds = runtime.getDeviceIds();
            boolean guardActive = candidate.isKillSwitch() && !candidate.getDeviceIds().isEmpty();
            boolean ipv6Blocked = computeIpv6Blocked(candidate);
            runtime.setActiveProfileName(candidate.getName());
            runtime.setDeviceIds(new ArrayList<>(candidate.getDeviceIds()));
            runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(candidate));
            runtime.setEffectiveIpv6Cidrs(WireGuardProviderValidator.effectiveIpv6AllowedIps(candidate));
            runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(candidate));
            runtime.setTunnelIpv6Addresses(ipv6TunnelAddresses(candidate));
            runtime.setRoutingMode(candidate.getRoutingMode().name());
            runtime.setKillSwitch(candidate.isKillSwitch());
            runtime.setIpv6Blocked(ipv6Blocked);
            runtime.setIpv6BlockedDeviceIds(ipv6Blocked
                    ? new ArrayList<>(candidate.getDeviceIds()) : List.of());
            runtime.setGuardDeviceIds(List.of());
            runtime.setGuardEffectiveIpv4Cidrs(List.of());
            runtime.setGuardEffectiveIpv6Cidrs(List.of());
            runtime.setGuardFullTunnel(null);
            runtime.setDnsServerAddresses(profileDnsServerAddresses(candidate));
            runtime.setGuardDnsServerAddresses(List.of());
            runtime.setGuardActive(guardActive);
            runtime.setMarksActive(guardActive);
            updateRuntimeEndpoint(candidate);
            persistRuntime();
            Integer route = runtime.getRoute();
            if (guardActive) {
                if (route != null && route >= 1 && route <= 254) {
                    try {
                        routingController.setWireGuardProviderRoutes(route, PROVIDER_INTERFACE,
                                WireGuardProviderValidator.effectiveAllowedIps(candidate));
                    } catch (RuntimeException e) {
                        LOG.warn("Could not refresh provider routes in ERROR guard state: {}",
                                e.getClass().getSimpleName());
                    }
                    try {
                        routingController.setWireGuardProviderDnsRules(route,
                                profileDnsServerAddresses(candidate));
                    } catch (RuntimeException e) {
                        LOG.warn("Could not refresh provider DNS rules in ERROR guard state: {}",
                                e.getClass().getSimpleName());
                    }
                }
                if (effectiveDnsMode(candidate) == WireGuardProviderDnsMode.PROFILE
                        && !candidate.getDnsServers().isEmpty()) {
                    applyFailClosedDnsForGuard(candidate);
                } else {
                    restoreDefaultResolverForProfile(candidate);
                    removeProviderResolverConfig(candidate.getId());
                    runtime.setDnsResolverAttached(false);
                    persistRuntime();
                }
                restoreDefaultResolverForRemovedDevices(candidate, previousDeviceIds);
                try {
                    refreshSquidAcl(candidate);
                } catch (RuntimeException e) {
                    LOG.warn("Could not refresh Squid ACL in ERROR guard state: {}",
                            e.getClass().getSimpleName());
                }
                refreshFirewallSafe();
            } else {
                if (route != null && route >= 1 && route <= 254) {
                    try {
                        routingController.clearWireGuardProviderRoutes(route);
                    } catch (RuntimeException e) {
                        LOG.warn("Could not clear provider routes in ERROR state: {}",
                                e.getClass().getSimpleName());
                    }
                }
                restoreDefaultResolverForProfile(candidate);
                restoreDefaultResolverForRemovedDevices(candidate, previousDeviceIds);
                removeProviderResolverConfig(candidate.getId());
                runtime.setDnsResolverAttached(false);
                persistRuntime();
                refreshSquidForGuardError(candidate, false);
                refreshFirewallSafe();
            }
        }
    }

    private void updateRuntimeEndpoint(WireGuardProviderProfile profile) {
        WireGuardProviderPeer firstPeer = profile.getPeers().isEmpty() ? null : profile.getPeers().get(0);
        if (firstPeer != null) {
            runtime.setEndpointHost(firstPeer.getEndpoint());
            runtime.setEndpointPort(firstPeer.getPort());
            runtime.setEndpointResolvedIp(resolveFirstEndpoint(firstPeer));
        } else {
            runtime.setEndpointHost(null);
            runtime.setEndpointPort(null);
            runtime.setEndpointResolvedIp(null);
        }
    }

    private boolean isServerActivationBlocked() {
        if (serverService == null) {
            return false;
        }
        WireGuardExperimentMode mode = serverService.getMode();
        return (mode != null && mode != WireGuardExperimentMode.AUS)
                || serverService.isProviderActivationBlocked();
    }

    private WireGuardProviderConflictException serverActiveConflict(int profileId) {
        WireGuardExperimentMode mode = serverService == null ? WireGuardExperimentMode.AUS
                : serverService.getMode();
        WireGuardProviderErrorResponse error = new WireGuardProviderErrorResponse(
                "wireguard_server_active",
                "adminconsole.developer.error.wireguardProviderServerActive");
        error.setProfileId(profileId);
        error.setReason(mode != null && mode != WireGuardExperimentMode.AUS
                ? "server_mode_" + mode.name() : "server_transition_active");
        return new WireGuardProviderConflictException(409, error);
    }

    /**
     * True when the runtime state belongs to this profile in any non-DISABLED
     * state (CONNECTED/STARTING, transient STOPPING/SWITCHING, DEGRADED or a
     * failed-restart ERROR holding a route/guard). Used so disabling an
     * unrelated inactive profile never tears down the active tunnel.
     */
    private boolean isRuntimeProfile(int id) {
        return Integer.valueOf(id).equals(runtime.getActiveProfileId())
                && runtime.stateEnum() != WireGuardProviderState.DISABLED;
    }

    private WireGuardProviderProfile findOtherActiveProfile(int id) {
        WireGuardProviderProfile runtimeProfile = null;
        if (runtime.getActiveProfileId() != null && runtime.getActiveProfileId() != id
                && runtime.stateEnum() != WireGuardProviderState.DISABLED) {
            runtimeProfile = dataSource.get(WireGuardProviderProfile.class, runtime.getActiveProfileId());
            if (runtimeProfile != null && runtime.stateEnum() != WireGuardProviderState.ERROR) {
                return runtimeProfile;
            }
        }
        for (WireGuardProviderProfile profile : loadProfiles()) {
            if (profile.getId() != id && profile.isEnabled()) {
                return profile;
            }
        }
        return runtimeProfile;
    }

    private void refreshSquidAcl(WireGuardProviderProfile profile) {
        squidConfigController.updateWireGuardProviderDevicesAcl(profile.getId(),
                devicesForProfile(profile));
        squidConfigController.updateSquidConfig();
    }

    private void refreshSquidForGuardError(WireGuardProviderProfile profile, boolean marksActive) {
        try {
            if (marksActive) {
                squidConfigController.updateWireGuardProviderDevicesAcl(profile.getId(),
                        devicesForProfile(profile));
            } else {
                squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
            }
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not refresh Squid state for provider guard error: {}",
                    e.getClass().getSimpleName());
        }
    }

    private void refreshFirewallSafe() {
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException e) {
            LOG.warn("Could not refresh firewall after WireGuard provider change: {}",
                    e.getClass().getSimpleName());
        }
    }

    private List<String> ipv4TunnelAddresses(WireGuardProviderProfile profile) {
        List<String> result = new ArrayList<>();
        for (String address : profile.getAddresses()) {
            if (address == null || address.indexOf(':') >= 0) {
                continue;
            }
            try {
                result.add(Ipv4Cidr.parse(address).getNetworkAddress());
            } catch (IllegalArgumentException ignored) {
                // Validated elsewhere; skip malformed values.
            }
        }
        return result;
    }

    private WireGuardProviderProfile copyProfile(WireGuardProviderProfile source) {
        WireGuardProviderProfile copy = new WireGuardProviderProfile();
        copy.setId(source.getId());
        copy.setName(source.getName());
        copy.setDescription(source.getDescription());
        copy.setEnabled(source.isEnabled());
        copy.setPrivateKey(source.getPrivateKey());
        copy.setPublicKey(source.getPublicKey());
        copy.setAddresses(source.getAddresses());
        copy.setDnsServers(source.getDnsServers());
        copy.setDnsMode(source.getDnsMode());
        copy.setMtu(source.getMtu());
        copy.setRoutingMode(source.getRoutingMode());
        copy.setCustomAllowedIps(source.getCustomAllowedIps());
        copy.setKillSwitch(source.isKillSwitch());
        copy.setDeviceIds(source.getDeviceIds());
        copy.setAcceptDnsLeak(source.isAcceptDnsLeak());
        List<WireGuardProviderPeer> peers = new ArrayList<>();
        for (WireGuardProviderPeer peer : source.getPeers()) {
            WireGuardProviderPeer peerCopy = new WireGuardProviderPeer();
            peerCopy.setPublicKey(peer.getPublicKey());
            peerCopy.setPresharedKey(peer.getPresharedKey());
            peerCopy.setEndpoint(peer.getEndpoint());
            peerCopy.setPort(peer.getPort());
            peerCopy.setPersistentKeepalive(peer.getPersistentKeepalive());
            peers.add(peerCopy);
        }
        copy.setPeers(peers);
        return copy;
    }

    private boolean peersEqual(List<WireGuardProviderPeer> a, List<WireGuardProviderPeer> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            WireGuardProviderPeer pa = a.get(i);
            WireGuardProviderPeer pb = b.get(i);
            if (!Objects.equals(pa.getPublicKey(), pb.getPublicKey())
                    || !Objects.equals(pa.getPresharedKey(), pb.getPresharedKey())
                    || !Objects.equals(pa.getEndpoint(), pb.getEndpoint())
                    || pa.getPort() != pb.getPort()
                    || pa.getPersistentKeepalive() != pb.getPersistentKeepalive()) {
                return false;
            }
        }
        return true;
    }

    private WireGuardProviderConflictException profileInvalid(int profileId,
                                                              List<WireGuardProviderFieldError> errors,
                                                              String reason,
                                                              WireGuardProviderPreflightReport preflight) {
        WireGuardProviderErrorResponse response = new WireGuardProviderErrorResponse(
                "profile_invalid",
                "adminconsole.developer.error.wireguardProviderProfileInvalid");
        response.setProfileId(profileId);
        response.setReason(reason);
        response.setErrors(errors);
        response.setPreflight(preflight);
        return new WireGuardProviderConflictException(409, response);
    }

    private WireGuardProviderConflictException handshakeFailed(int profileId, String reason, Throwable cause) {
        WireGuardProviderErrorResponse response = new WireGuardProviderErrorResponse(
                "handshake_failed",
                "adminconsole.developer.error.wireguardProviderHandshakeFailed");
        response.setProfileId(profileId);
        response.setReason(reason);
        return new WireGuardProviderConflictException(409, response);
    }

    private void safeSave(WireGuardProviderProfile profile) {
        try {
            dataSource.save(profile, profile.getId());
        } catch (RuntimeException e) {
            LOG.warn("Could not persist WireGuard provider profile {}: {}",
                    profile.getId(), e.getClass().getSimpleName());
        }
    }

    private void clearEnabledProfilesLocked() {
        for (WireGuardProviderProfile profile : loadProfiles()) {
            if (profile.isEnabled()) {
                profile.setEnabled(false);
                safeSave(profile);
            }
        }
    }

    private void requireDeveloperActive() {
        if (developerModeService == null || !developerModeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }

    private static boolean hasControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static final class ActivationException extends RuntimeException {
        private final String reason;

        ActivationException(String reason) {
            super(reason);
            this.reason = reason;
        }
    }
}
