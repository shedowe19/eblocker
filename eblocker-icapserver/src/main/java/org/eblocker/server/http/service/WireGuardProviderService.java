package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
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
import org.eblocker.server.common.openvpn.RoutingController;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Owns the developer WireGuard outgoing provider profiles and the Phase 3a
 * IPv4 runtime state machine (DISABLED / STARTING / CONNECTED, plus ERROR
 * after a failed first start and STOPPING during disable).
 *
 * Phase 3a implements: profile CRUD/import/keypair, IPv4 first-handshake
 * verification and rollback, shared fwmark policy routing (wireguard&lt;id&gt;),
 * IPv4 firewall marks/NAT/OUTPUT/guard scaffolding, Squid provider ACL/mark,
 * per-device assignment with Tor/VPN Connect exclusivity, server/provider
 * mutual exclusion and teardown/boot cleanup.
 *
 * Deferred to Phase 3b (reported truthfully via capabilities/deferred): IPv6
 * provider runtime/dual-stack policy, DNS resolver attachment and leak
 * validation/acceptDnsLeak semantics, DEGRADED/retry/backoff and kill-switch
 * state semantics, and profile switching (SWITCHING rollback). Profiles that
 * require IPv6 runtime are rejected at enable time with 409 profile_invalid.
 */
@Singleton
@SubSystemService(value = SubSystem.NETWORK_STATE_MACHINE, initPriority = 60)
public class WireGuardProviderService {

    private static final Logger LOG = LoggerFactory.getLogger(WireGuardProviderService.class);

    private static final String PROVIDER_INTERFACE = "wg1";
    private static final long DEFAULT_HANDSHAKE_TIMEOUT_MS = 15_000L;
    private static final long DEFAULT_POLL_INTERVAL_MS = 500L;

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
    private final long handshakeTimeoutMs;
    private final long pollIntervalMs;

    private final Object lock = new Object();
    private WireGuardProviderRuntimeState runtime = new WireGuardProviderRuntimeState();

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
                                    WireGuardProviderSystemProbe systemProbe) {
        this(dataSource, developerModeService, serverService, controlService, validator, confParser,
                routingController, squidConfigController, networkStateMachine, deviceService,
                anonymousService, systemProbe, DEFAULT_HANDSHAKE_TIMEOUT_MS, DEFAULT_POLL_INTERVAL_MS);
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
        this.handshakeTimeoutMs = handshakeTimeoutMs > 0 ? handshakeTimeoutMs : DEFAULT_HANDSHAKE_TIMEOUT_MS;
        this.pollIntervalMs = pollIntervalMs > 0 ? pollIntervalMs : DEFAULT_POLL_INTERVAL_MS;
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
        }
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            loadRuntime();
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
            if (serverService != null && serverService.getMode() != WireGuardExperimentMode.AUS) {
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
                    || !Objects.equals(previous.getCustomAllowedIps(), candidate.getCustomAllowedIps());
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
            if (profile.isEnabled() && runtime.stateEnum() == WireGuardProviderState.CONNECTED
                    && Integer.valueOf(id).equals(runtime.getActiveProfileId())) {
                return buildStatus();
            }
            if (isServerActivationBlocked()) {
                throw serverActiveConflict(id);
            }
            if (hasOtherActiveProfile(id)) {
                WireGuardProviderErrorResponse error = new WireGuardProviderErrorResponse(
                        "profile_active",
                        "adminconsole.developer.error.wireguardProviderProfileActive");
                error.setProfileId(id);
                error.setReason("profile_switching_deferred");
                throw new WireGuardProviderConflictException(409, error);
            }
            List<WireGuardProviderFieldError> errors = validator.validateModel(copyProfile(profile), false)
                    .stream().toList();
            if (!errors.isEmpty()) {
                throw profileInvalid(id, errors, "stored_profile_invalid", null);
            }
            if (WireGuardProviderValidator.hasIpv6RuntimeRequirement(profile)) {
                List<WireGuardProviderFieldError> ipv6Errors = List.of(new WireGuardProviderFieldError(
                        "addresses", null, "ipv6_runtime_deferred",
                        "IPv6 provider runtime is deferred to Phase 3b."));
                throw profileInvalid(id, ipv6Errors, "ipv6_runtime_deferred", null);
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
            Integer route = routingController.createWireGuardProviderRoute();
            if (route == null) {
                WireGuardProviderPreflightReport report = evaluatePreflight(id);
                report.setBlocked(true);
                report.setPassed(false);
                report.setError("fwmark_exhausted");
                throw profileInvalid(id, List.of(), "fwmark_exhausted", report);
            }
            profile.setEnabled(true);
            WireGuardProviderProfile saved = dataSource.save(profile, id);
            if (saved == null) {
                routingController.deleteWireGuardProviderRoute(route);
                throw new ServiceException("adminconsole.developer.error.wireguardProviderSaveFailed");
            }
            try {
                startFreshInternal(profile, route);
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
                runtime.setDeviceIds(new ArrayList<>(activeChanged.getDeviceIds()));
                persistRuntime();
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
        next.setGuardActive(profile.isKillSwitch());
        next.setIpv6Blocked(false);
        next.setKillSwitch(profile.isKillSwitch());
        next.setRoutingMode(profile.getRoutingMode().name());
        next.setDeviceIds(new ArrayList<>(profile.getDeviceIds()));
        next.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
        next.setTunnelIpv4Addresses(ipv4TunnelAddresses(profile));
        next.setDnsResolverAttached(false);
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
        runtime.setState(WireGuardProviderState.CONNECTED.name());
        runtime.setMarksActive(true);
        runtime.setGuardActive(false);
        runtime.setDeviceIds(new ArrayList<>(profile.getDeviceIds()));
        runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
        runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(profile));
        runtime.setLastError(null);
        persistRuntime();
        try {
            routingController.setWireGuardProviderRoutes(route, PROVIDER_INTERFACE,
                    WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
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
            squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clear provider Squid ACL during rollback: {}", e.getClass().getSimpleName());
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
        refreshFirewallSafe();
    }

    private void disableInternal(WireGuardProviderProfile profile) {
        boolean failure = false;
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
        try {
            squidConfigController.clearWireGuardProviderDevicesAcl(profile.getId());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            failure = true;
            LOG.warn("Could not clear provider Squid ACL during disable: {}", e.getClass().getSimpleName());
        }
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
            networkStateMachine.updateFirewall();
        } catch (RuntimeException e) {
            runtime.setLastError("disable_failed");
            persistRuntime();
            LOG.warn("Could not refresh firewall during provider disable: {}", e.getClass().getSimpleName());
        }
    }

    private void cleanupStaleRuntimeInternal(boolean refreshFirewall) {
        Integer staleRoute = runtime.getRoute();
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
        try {
            if (squidConfigController.removeOrphanWireGuardProviderAcls(validIds)) {
                squidConfigController.updateSquidConfig();
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean stale WireGuard provider ACLs at init: {}", e.getClass().getSimpleName());
        }
        runtime = new WireGuardProviderRuntimeState();
        runtime.setState(WireGuardProviderState.DISABLED.name());
        persistRuntime();
        if (refreshFirewall) {
            refreshFirewallSafe();
        }
    }

    private void wipeInternal(boolean refreshFirewall) {
        Integer staleRoute = runtime.getRoute();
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
        try {
            squidConfigController.removeOrphanWireGuardProviderAcls(Set.of());
            squidConfigController.updateSquidConfig();
        } catch (RuntimeException e) {
            LOG.warn("Could not clean WireGuard provider ACLs during wipe: {}", e.getClass().getSimpleName());
        }
        try {
            dataSource.deleteAll(WireGuardProviderProfile.class);
            dataSource.setIdSequence(WireGuardProviderProfile.class, 0);
        } catch (RuntimeException e) {
            LOG.warn("Could not delete WireGuard provider profiles during wipe: {}", e.getClass().getSimpleName());
        }
        runtime = new WireGuardProviderRuntimeState();
        runtime.setState(WireGuardProviderState.DISABLED.name());
        try {
            persistRuntime();
        } catch (RuntimeException e) {
            LOG.warn("Could not persist provider disabled state during wipe: {}", e.getClass().getSimpleName());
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
    // Active profile edits
    // ------------------------------------------------------------------

    private void restartActiveProfile(WireGuardProviderProfile previous, WireGuardProviderProfile candidate) {
        int route = runtime.getRoute() == null ? 0 : runtime.getRoute();
        if (route < 1) {
            throw new ServiceException("adminconsole.developer.error.wireguardProviderEnableFailed");
        }
        prepareRuntimeStarting(candidate, route);
        persistRuntime();
        try {
            networkStateMachine.updateFirewall();
            controlService.up(candidate, route, WireGuardProviderValidator.effectiveMtu(candidate));
            WireGuardProviderRuntimeStatus helperStatus = waitForFirstHandshake();
            activateConnectedRuntime(candidate, route, helperStatus);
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
        } catch (RuntimeException restoreException) {
            LOG.warn("Could not restore previous provider profile after failed change: {}",
                    restoreException.getClass().getSimpleName());
            boolean guardActive = previous.isKillSwitch() && !previous.getDeviceIds().isEmpty();
            WireGuardProviderRuntimeState failed = new WireGuardProviderRuntimeState();
            failed.setState(WireGuardProviderState.ERROR.name());
            failed.setActiveProfileId(previous.getId());
            failed.setActiveProfileName(previous.getName());
            failed.setRoute(route);
            failed.setInterfaceName(PROVIDER_INTERFACE);
            failed.setMarksActive(false);
            failed.setGuardActive(guardActive);
            failed.setIpv6Blocked(false);
            failed.setKillSwitch(previous.isKillSwitch());
            failed.setRoutingMode(previous.getRoutingMode().name());
            failed.setDeviceIds(new ArrayList<>(previous.getDeviceIds()));
            failed.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(previous));
            failed.setTunnelIpv4Addresses(ipv4TunnelAddresses(previous));
            failed.setDnsResolverAttached(false);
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
    }

    private void applyActiveDevices(WireGuardProviderProfile candidate) {
        runtime.setDeviceIds(new ArrayList<>(candidate.getDeviceIds()));
        runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(candidate));
        if (runtime.stateEnum() == WireGuardProviderState.ERROR) {
            runtime.setGuardActive(runtime.isKillSwitch() && !candidate.getDeviceIds().isEmpty());
        }
        persistRuntime();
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
                            runtime.setDeviceIds(new ArrayList<>(updated.getDeviceIds()));
                            if (runtime.stateEnum() == WireGuardProviderState.ERROR) {
                                runtime.setGuardActive(runtime.isKillSwitch()
                                        && !updated.getDeviceIds().isEmpty());
                            }
                            persistRuntime();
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

        if (profile != null && profileValid) {
            evaluateEndpointCheck(checks, profile);
            boolean ipv6Required = WireGuardProviderValidator.hasIpv6RuntimeRequirement(profile);
            add(checks, "ipv4_runtime", ipv6Required ? WireGuardPreflightCheck.FAIL
                            : WireGuardPreflightCheck.PASS,
                    ipv6Required ? "ipv6_runtime_deferred" : "ipv4_only");
            add(checks, "mtu", WireGuardPreflightCheck.PASS,
                    Integer.toString(WireGuardProviderValidator.effectiveMtu(profile)));
            String dnsMode = profile.getDnsMode() == null
                    ? WireGuardProviderDnsMode.DEFAULT.name() : profile.getDnsMode().name();
            add(checks, "dns_mode", WireGuardPreflightCheck.PASS, dnsMode);
            add(checks, "dns_runtime", WireGuardPreflightCheck.WARN, "deferred_in_phase_3a");
            List<WireGuardProviderDeviceConflict> conflicts = findConflicts(profile.getDeviceIds(),
                    profile.getId(), trackedDevices());
            add(checks, "device_conflicts",
                    conflicts.isEmpty() ? WireGuardPreflightCheck.PASS : WireGuardPreflightCheck.WARN,
                    conflicts.isEmpty() ? "none" : Integer.toString(conflicts.size()));
        } else if (profile == null) {
            add(checks, "endpoint_resolution", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "ipv4_runtime", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "mtu", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "dns_mode", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
            add(checks, "dns_runtime", WireGuardPreflightCheck.WARN, "deferred_in_phase_3a");
            add(checks, "device_conflicts", profileId == null ? WireGuardPreflightCheck.PASS
                    : WireGuardPreflightCheck.FAIL, profileId == null ? "not_selected" : "not_available");
        } else {
            add(checks, "endpoint_resolution", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "ipv4_runtime", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "mtu", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "dns_mode", WireGuardPreflightCheck.FAIL, "profile_invalid");
            add(checks, "dns_runtime", WireGuardPreflightCheck.WARN, "deferred_in_phase_3a");
            add(checks, "device_conflicts", WireGuardPreflightCheck.FAIL, "profile_invalid");
        }

        add(checks, "ipv6_readiness", WireGuardPreflightCheck.WARN, "deferred_in_phase_3a");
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
                    || state == WireGuardProviderState.CONNECTED);
            view.setActiveProfileId(runtime.getActiveProfileId());
            view.setActiveProfileName(runtime.getActiveProfileName());
            view.setInterfaceName(PROVIDER_INTERFACE);
            view.setRoute(runtime.getRoute());
            view.setGuardActive(runtime.isGuardActive());
            view.setKillSwitchActive(runtime.isGuardActive());
            view.setIpv6Blocked(runtime.isIpv6Blocked());
            view.setAssignedDeviceIds(runtime.getDeviceIds());
            view.setDnsResolverAttached(false);
            view.setLastError(runtime.getLastError());
            if (serverService != null && serverService.getMode() != null) {
                view.setServerMode(serverService.getMode().name());
            } else {
                view.setServerMode(WireGuardExperimentMode.AUS.name());
            }
            view.setRetryAttempt(0);
            view.setRetryInSeconds(null);
            WireGuardProviderCapabilities capabilities = new WireGuardProviderCapabilities();
            view.setCapabilities(capabilities);

            WireGuardProviderProfile activeProfile = null;
            if (runtime.getActiveProfileId() != null) {
                activeProfile = dataSource.get(WireGuardProviderProfile.class, runtime.getActiveProfileId());
            }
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
                    long now = System.currentTimeMillis() / 1000L;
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
        runtime.setActiveProfileName(candidate.getName());
        runtime.setDeviceIds(new ArrayList<>(candidate.getDeviceIds()));
        runtime.setEffectiveIpv4Cidrs(WireGuardProviderValidator.effectiveIpv4AllowedIps(candidate));
        runtime.setTunnelIpv4Addresses(ipv4TunnelAddresses(candidate));
        runtime.setRoutingMode(candidate.getRoutingMode().name());
        runtime.setKillSwitch(candidate.isKillSwitch());
        if (runtime.stateEnum() == WireGuardProviderState.ERROR) {
            runtime.setGuardActive(candidate.isKillSwitch() && !candidate.getDeviceIds().isEmpty());
        }
        WireGuardProviderPeer firstPeer = candidate.getPeers().isEmpty() ? null : candidate.getPeers().get(0);
        if (firstPeer != null) {
            runtime.setEndpointHost(firstPeer.getEndpoint());
            runtime.setEndpointPort(firstPeer.getPort());
        }
        persistRuntime();
        if (devicesChanged) {
            try {
                refreshSquidAcl(candidate);
            } catch (RuntimeException e) {
                LOG.warn("Could not refresh Squid ACL in runtime-owned provider state: {}",
                        e.getClass().getSimpleName());
            }
        }
        if (guardInputsChanged || devicesChanged) {
            refreshFirewallSafe();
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

    private boolean hasOtherActiveProfile(int id) {
        if (runtime.getActiveProfileId() != null && runtime.getActiveProfileId() != id
                && runtime.stateEnum() != WireGuardProviderState.DISABLED
                && runtime.stateEnum() != WireGuardProviderState.ERROR) {
            return true;
        }
        for (WireGuardProviderProfile profile : loadProfiles()) {
            if (profile.getId() != id && profile.isEnabled()) {
                return true;
            }
        }
        return false;
    }

    private void refreshSquidAcl(WireGuardProviderProfile profile) {
        squidConfigController.updateWireGuardProviderDevicesAcl(profile.getId(),
                devicesForProfile(profile));
        squidConfigController.updateSquidConfig();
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
