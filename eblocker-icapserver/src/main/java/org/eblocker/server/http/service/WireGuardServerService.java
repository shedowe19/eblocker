package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.backup.WireGuardServerBackup;
import org.eblocker.server.http.model.WireGuardCapabilities;
import org.eblocker.server.http.model.WireGuardIpv6Status;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardServerStatusView;
import org.eblocker.server.http.model.WireGuardStatus;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Owns the developer-only WireGuard server experiment state machine.
 *
 * Lite runs the IPv4-only wg0 runtime; Full runs the dual-stack wg0 runtime
 * with the per-install ULA /64, per-peer /128, MTU 1280, NAT66/ip6tables
 * policy and DNS push. The state machine is gated by Developer Mode at boot,
 * at runtime and on Developer Mode deactivation/backup restore/factory reset.
 */
@Singleton
@SubSystemService(value = SubSystem.NETWORK_STATE_MACHINE, initPriority = 50)
public class WireGuardServerService {

    private static final Logger LOG = LoggerFactory.getLogger(WireGuardServerService.class);
    // Mirrors validate_ula_value in wireguard-server-control: four explicit
    // hextets after the fdXX prefix, canonical lower-case, no leading zeros.
    private static final java.util.regex.Pattern HELPER_ULA_PATTERN = java.util.regex.Pattern.compile(
            "^fd[0-9a-f]{2}(:(0|[1-9a-f][0-9a-f]{0,3})){3}::/64$");

    public static final String MODE_FILE_NAME = "wireguard-experiment.json";
    private static final int PHASE = 2;
    private static final int MAX_AUTHORIZATION_SETTLE_ATTEMPTS = 3;

    private static final Set<PosixFilePermission> DIR_PERMISSIONS =
            PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            PosixFilePermissions.fromString("rw-------");

    private final DataSource dataSource;
    private final WireGuardPeerService peerService;
    private final WireGuardServerControlService controlService;
    private final NetworkStateMachine networkStateMachine;
    private final DeveloperModeService developerModeService;
    private final WireGuardPreflightService preflightService;
    private final ObjectMapper objectMapper;
    private final Path stateDir;
    private final Path modeFile;
    private final Provider<WireGuardProviderService> providerServiceProvider;
    private final Object lock = new Object();

    // Volatile so the provider service can read the server mode while holding
    // its own lock without acquiring the server monitor. Lock ordering is
    // strictly server -> provider; provider code must never block on server
    // locks (prevents an ABBA deadlock between mode switch and provider enable).
    private volatile WireGuardExperimentMode mode = WireGuardExperimentMode.AUS;
    // Published while a non-AUS mode transition (preflight + start/switch) is
    // in progress so a concurrent provider enable sees the server reservation
    // via isProviderActivationBlocked() without taking the server monitor.
    private volatile WireGuardExperimentMode reservedMode;
    private String lastError;

    @Inject
    public WireGuardServerService(DataSource dataSource,
                                  WireGuardPeerService peerService,
                                  WireGuardServerControlService controlService,
                                  NetworkStateMachine networkStateMachine,
                                  DeveloperModeService developerModeService,
                                  WireGuardPreflightService preflightService,
                                  ObjectMapper objectMapper,
                                  @Named("developer.mode.state.dir") String stateDir,
                                  Provider<WireGuardProviderService> providerServiceProvider) {
        this.dataSource = dataSource;
        this.peerService = peerService;
        this.controlService = controlService;
        this.networkStateMachine = networkStateMachine;
        this.developerModeService = developerModeService;
        this.preflightService = preflightService;
        this.objectMapper = objectMapper;
        this.stateDir = Paths.get(stateDir);
        this.modeFile = this.stateDir.resolve(MODE_FILE_NAME);
        this.providerServiceProvider = providerServiceProvider;
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
        }
    }

    public WireGuardServerService(DataSource dataSource,
                                  WireGuardPeerService peerService,
                                  WireGuardServerControlService controlService,
                                  NetworkStateMachine networkStateMachine,
                                  DeveloperModeService developerModeService,
                                  WireGuardPreflightService preflightService,
                                  ObjectMapper objectMapper,
                                  String stateDir) {
        this(dataSource, peerService, controlService, networkStateMachine, developerModeService,
                preflightService, objectMapper, stateDir, null);
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            mode = readModeFile();
            if (developerModeService == null || !developerModeService.isActive()) {
                forceTeardownInternal(false);
                return;
            }
            if (mode == WireGuardExperimentMode.AUS) {
                try {
                    controlService.stop();
                } catch (RuntimeException e) {
                    LOG.warn("Could not stop stale WireGuard runtime at boot: {}", e.getClass().getSimpleName());
                }
                safeSetServerState(false);
                safeSetIpv6State(false);
                lastError = null;
                safeRefreshDnsMapping();
                return;
            }
            restoreRuntime(mode);
        }
    }

    private void restoreRuntime(WireGuardExperimentMode restoreMode) {
        boolean full = restoreMode == WireGuardExperimentMode.FULL;
        if (full && preflightService != null && !preflightService.isFullIpv6Ready()) {
            LOG.warn("WireGuard Full boot blocked: IPv6/DNS prerequisites are not available");
            lastError = "ipv6_prerequisites_missing";
            try {
                controlService.stop();
            } catch (RuntimeException e) {
                LOG.warn("Could not stop WireGuard runtime after IPv6 prerequisite failure: {}",
                        e.getClass().getSimpleName());
            }
            safeSetServerState(false);
            safeSetIpv6State(false);
            refreshFirewallSafe();
            safeRefreshDnsMapping();
            return;
        }
        synchronized (peerService) {
            try {
                String ula = null;
                if (full) {
                    ula = ensureUlaForFull();
                    peerService.assignIpv6Addresses(ula);
                }
                peerService.reconcilePeers(full, ula);
                controlService.start(full);
                dataSource.setWireGuardServerState(true);
                dataSource.setWireGuardIpv6State(full);
                settleRuntimeAfterStart(full, ula);
                lastError = null;
            } catch (RuntimeException e) {
                LOG.warn("Could not restore WireGuard {} runtime at boot: {}", restoreMode, e.getClass().getSimpleName());
                lastError = "boot_start_failed";
                safeStopAndClearRuntime(full);
                safeSetServerState(false);
                safeSetIpv6State(false);
                if (full) {
                    safeClearPrefix();
                }
                refreshFirewallSafe();
                safeRefreshDnsMapping();
            }
        }
    }

    public WireGuardExperimentMode getMode() {
        return mode;
    }

    /**
     * Lock-free exclusion check for the provider service: true while the
     * server experiment is active (LITE/FULL) or a mode transition is
     * reserved/in progress. Never acquires the server monitor, preserving the
     * server -> provider lock order and avoiding an ABBA deadlock.
     */
    public boolean isProviderActivationBlocked() {
        return mode != WireGuardExperimentMode.AUS || reservedMode != null;
    }

    public boolean isEnabled() {
        synchronized (lock) {
            return mode != WireGuardExperimentMode.AUS && dataSource.getWireGuardServerState();
        }
    }

    public boolean isRoutingApiAvailable() {
        synchronized (lock) {
            return mode == WireGuardExperimentMode.FULL;
        }
    }

    public WireGuardPreflightReport getPreflight(WireGuardExperimentMode targetMode) {
        synchronized (lock) {
            return preflightService.evaluate(targetMode, mode);
        }
    }

    public WireGuardModeConflictException preflightConflict(String code, WireGuardExperimentMode targetMode) {
        synchronized (lock) {
            WireGuardPreflightReport report = preflightService.evaluate(targetMode, mode);
            report.setError(code);
            return new WireGuardModeConflictException(code, report);
        }
    }

    public WireGuardServerStatusView applyMode(WireGuardExperimentMode targetMode, boolean confirmWarnings) {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            if (targetMode == null) {
                throw new IllegalArgumentException("WireGuard target mode is required.");
            }
            if (targetMode == WireGuardExperimentMode.AUS) {
                return transitionToAus();
            }
            if (isProviderActive()) {
                throw providerActiveConflict(targetMode);
            }
            boolean running = dataSource.getWireGuardServerState();
            if (mode == targetMode && running) {
                return buildStatus();
            }
            // Reserve the transition before preflight so a concurrent provider
            // enable (which never takes the server monitor) observes the
            // reservation via isProviderActivationBlocked() and gets 409
            // wireguard_server_active instead of starting wg1 alongside wg0.
            reservedMode = targetMode;
            try {
                // Every activation and upgrade (AUS -> LITE/FULL, LITE -> FULL)
                // runs preflight, warning confirmation and the OpenVPN Mobile
                // conflict check. A running FULL -> LITE downgrade switches the
                // runtime without preflight.
                boolean downgrade = mode == WireGuardExperimentMode.FULL
                        && targetMode == WireGuardExperimentMode.LITE && running;
                if (!downgrade) {
                    WireGuardPreflightReport report = preflightService.evaluate(targetMode, mode);
                    if (report.isBlocked()) {
                        String code = blockedCode(report);
                        report.setError(code);
                        throw new WireGuardModeConflictException(code, report);
                    }
                    if (report.isRequiresConfirmation() && !confirmWarnings) {
                        report.setError("warnings_require_confirmation");
                        throw new WireGuardModeConflictException("warnings_require_confirmation", report);
                    }
                    if (dataSource.getOpenVpnServerState()) {
                        WireGuardPreflightReport openVpnReport = preflightService.evaluate(targetMode, mode);
                        openVpnReport.setError("openvpn_server_active");
                        throw new WireGuardModeConflictException("openvpn_server_active", openVpnReport);
                    }
                }
                // Re-check after preflight while the reservation is still held:
                // a provider enable that raced past its own initial check either
                // completes before this lock acquisition (and loses the race)
                // or sees reservedMode in its post-preflight re-check.
                if (isProviderActive()) {
                    throw providerActiveConflict(targetMode);
                }
                if (running) {
                    return switchRunningMode(targetMode);
                }
                return transitionToRunning(targetMode);
            } finally {
                reservedMode = null;
            }
        }
    }

    private WireGuardModeConflictException providerActiveConflict(WireGuardExperimentMode targetMode) {
        WireGuardPreflightReport report = preflightService.evaluate(targetMode, mode);
        report.setError("wireguard_provider_active");
        return new WireGuardModeConflictException("wireguard_provider_active", report);
    }

    private String blockedCode(WireGuardPreflightReport report) {
        for (WireGuardPreflightCheck check : report.getChecks()) {
            if (!WireGuardPreflightCheck.FAIL.equals(check.getStatus())) {
                continue;
            }
            if ("openvpn_server".equals(check.getId())) {
                return "openvpn_server_active";
            }
            if ("developer_mode".equals(check.getId())) {
                return "developer_inactive";
            }
            if ("endpoint".equals(check.getId())) {
                return "endpoint_invalid";
            }
        }
        return "preflight_failed";
    }

    private String ensureUlaForFull() {
        String ula = WireGuardIpv6Addressing.canonicalUlaPrefix(controlService.ensureUla());
        if (preflightService != null && !preflightService.isWireGuardUlaAcceptable(ula)) {
            throw new IllegalStateException("WireGuard IPv6 ULA prefix is invalid or overlaps a LAN prefix.");
        }
        dataSource.setWireGuardIpv6Prefix(ula);
        return ula;
    }

    private WireGuardServerStatusView transitionToRunning(WireGuardExperimentMode targetMode) {
        // Re-check immediately before any runtime mutation so a concurrent
        // Developer Mode deactivation that set active=false while this lock
        // holder was in preflight cannot lead to a new server.
        requireDeveloperActive();
        WireGuardExperimentMode previousMode = mode;
        boolean previousState = dataSource.getWireGuardServerState();
        boolean full = targetMode == WireGuardExperimentMode.FULL;
        synchronized (peerService) {
            try {
                String ula = null;
                if (full) {
                    ula = ensureUlaForFull();
                    peerService.assignIpv6Addresses(ula);
                }
                // Reconcile peers before writing the final interface config so
                // apply-peers sees a real interface change (and restarts wg0)
                // instead of mistaking a pre-written config for an applied one.
                peerService.reconcilePeers(full, ula);
                controlService.init(full);
                // Final provider re-check under the server lock immediately before
                // starting wg0, while reservedMode is still held (server -> provider
                // lock order; the provider never blocks on the server monitor).
                if (isProviderActive()) {
                    throw providerActiveConflict(targetMode);
                }
                controlService.start(full);
                dataSource.setWireGuardServerState(true);
                dataSource.setWireGuardIpv6State(full);
                writeModeFile(targetMode);
                mode = targetMode;
                settleRuntimeAfterStart(full, ula);
                lastError = null;
                return buildStatus();
            } catch (WireGuardModeConflictException e) {
                // Clean provider race loss: roll back without recording an
                // apply failure in the server status.
                rollbackEnable(previousMode, previousState, e);
                throw e;
            } catch (RuntimeException e) {
                LOG.error("Could not start WireGuard {}; rolling back: {}", targetMode, e.getClass().getSimpleName());
                lastError = "apply_failed";
                rollbackEnable(previousMode, previousState, e);
                throw new ServiceException("adminconsole.developer.error.wireguardEnableFailed", e);
            }
        }
    }

    /**
     * Switches LITE <-> FULL on a running wg0 instance: ensures the ULA and
     * per-peer /128 addresses for Full, re-syncs runtime peers/interface
     * (brief wg-quick restart via the helper) and refreshes IPv4+IPv6
     * firewall state. Downgrading removes the IPv6 runtime/firewall rules and
     * keeps persisted IPv6 fields inactive.
     */
    private WireGuardServerStatusView switchRunningMode(WireGuardExperimentMode targetMode) {
        requireDeveloperActive();
        if (isProviderActive()) {
            throw providerActiveConflict(targetMode);
        }
        WireGuardExperimentMode previousMode = mode;
        boolean previousDual = previousMode == WireGuardExperimentMode.FULL;
        boolean previousIpv6State = dataSource.getWireGuardIpv6State();
        String previousPrefix = dataSource.getWireGuardIpv6Prefix();
        boolean full = targetMode == WireGuardExperimentMode.FULL;
        synchronized (peerService) {
            try {
                String ula = null;
                if (full) {
                    ula = ensureUlaForFull();
                    peerService.assignIpv6Addresses(ula);
                }
                // Reconcile (and apply-peers with the target mode) BEFORE
                // controlService.init writes the new [Interface] to wg0.conf:
                // apply-peers must detect the Address/MTU/ULA change against the
                // currently applied config and restart wg0. Writing init first
                // would make the interface sections compare equal and select
                // `wg syncconf`, which drops Address/MTU.
                peerService.reconcilePeers(full, ula);
                controlService.init(full);
                dataSource.setWireGuardIpv6State(full);
                writeModeFile(targetMode);
                mode = targetMode;
                settleRuntimeAfterStart(full, ula);
                lastError = null;
                return buildStatus();
            } catch (RuntimeException e) {
                LOG.error("Could not switch WireGuard mode to {}; restoring {}: {}",
                        targetMode, previousMode, e.getClass().getSimpleName());
                lastError = "mode_switch_failed";
                rollbackSwitchMode(previousMode, previousDual, previousIpv6State, previousPrefix, e);
                throw new ServiceException("adminconsole.developer.error.wireguardModeSwitchFailed", e);
            }
        }
    }

    private void rollbackSwitchMode(WireGuardExperimentMode previousMode, boolean previousDual,
                                    boolean previousIpv6State, String previousPrefix,
                                    RuntimeException originalException) {
        try {
            controlService.stop();
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        try {
            String ula = previousDual ? previousPrefix : null;
            if (previousDual && (ula == null || !WireGuardIpv6Addressing.isValidUlaPrefix(ula))) {
                ula = ensureUlaForFull();
            }
            // Reconcile (and apply-peers) before init so a rollback that could
            // not stop the target-mode interface still detects the interface
            // change and restarts with the previous mode's Address/MTU.
            if (previousDual) {
                peerService.reconcilePeers(true, ula);
            } else {
                peerService.reconcilePeers(false, null);
            }
            controlService.init(previousDual);
            controlService.start(previousDual);
            dataSource.setWireGuardServerState(true);
            dataSource.setWireGuardIpv6State(previousDual && previousIpv6State);
            writeModeFile(previousMode);
            mode = previousMode;
            networkStateMachine.updateFirewall();
            try {
                peerService.refreshPeerDnsMapping();
            } catch (RuntimeException dnsException) {
                suppress(originalException, dnsException);
            }
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
            LOG.error("Could not restore WireGuard {} runtime after failed mode switch", previousMode);
            try {
                controlService.stop();
            } catch (RuntimeException stopException) {
                suppress(originalException, stopException);
            }
            safeSetServerState(false);
            safeSetIpv6State(false);
            try {
                writeModeFile(previousMode);
            } catch (RuntimeException writeException) {
                suppress(originalException, writeException);
            }
            mode = previousMode;
            refreshFirewallSafe();
        }
    }

    private void rollbackEnable(WireGuardExperimentMode previousMode, boolean previousState,
                                RuntimeException originalException) {
        try {
            controlService.stop();
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        try {
            dataSource.setWireGuardServerState(false);
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        try {
            dataSource.setWireGuardIpv6State(false);
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        try {
            writeModeFile(previousMode);
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        mode = previousMode;
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        try {
            peerService.refreshPeerDnsMapping();
        } catch (RuntimeException rollbackException) {
            suppress(originalException, rollbackException);
        }
        if (previousState && previousMode != WireGuardExperimentMode.AUS) {
            lastError = "apply_failed";
        }
    }

    private WireGuardServerStatusView transitionToAus() {
        WireGuardExperimentMode previousMode = mode;
        boolean previousState = dataSource.getWireGuardServerState();
        boolean previousIpv6State = dataSource.getWireGuardIpv6State();
        synchronized (peerService) {
            try {
                controlService.stop();
                dataSource.setWireGuardServerState(false);
                dataSource.setWireGuardIpv6State(false);
                writeModeFile(WireGuardExperimentMode.AUS);
                mode = WireGuardExperimentMode.AUS;
                lastError = null;
                networkStateMachine.updateFirewall();
                peerService.refreshPeerDnsMapping();
                return buildStatus();
            } catch (RuntimeException e) {
                LOG.error("Could not switch WireGuard to AUS: {}", e.getClass().getSimpleName());
                lastError = "disable_failed";
                if (previousMode != WireGuardExperimentMode.AUS) {
                    try {
                        if (previousState) {
                            boolean previousDual = previousMode == WireGuardExperimentMode.FULL;
                            controlService.start(previousDual);
                            dataSource.setWireGuardServerState(true);
                            dataSource.setWireGuardIpv6State(previousDual && previousIpv6State);
                        } else {
                            dataSource.setWireGuardIpv6State(false);
                        }
                        writeModeFile(previousMode);
                        mode = previousMode;
                        networkStateMachine.updateFirewall();
                        try {
                            peerService.refreshPeerDnsMapping();
                        } catch (RuntimeException dnsException) {
                            suppress(e, dnsException);
                        }
                    } catch (RuntimeException rollbackException) {
                        suppress(e, rollbackException);
                        lastError = "disable_failed";
                    }
                }
                throw new ServiceException("adminconsole.developer.error.wireguardDisableFailed", e);
            }
        }
    }

    public WireGuardServerStatusView reset() {
        requireDeveloperActive();
        synchronized (lock) {
            requireDeveloperActive();
            wipeInternal(true);
            return buildStatus();
        }
    }

    private void requireDeveloperActive() {
        if (developerModeService == null || !developerModeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }

    private boolean isProviderActive() {
        if (providerServiceProvider == null) {
            return false;
        }
        // Fail closed: do not swallow provider lookup/check failures, because
        // returning false would allow the server experiment to start while the
        // provider might still be active (shared firewall/routing state).
        WireGuardProviderService providerService = providerServiceProvider.get();
        return providerService != null && providerService.isAnyProfileEnabledOrActive();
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
     * Captures the persisted WireGuard server state for the v7 backup.
     * Secrets are encrypted by the backup provider's ObjectMapper, never
     * persisted or logged here.
     */
    public WireGuardServerBackup exportBackupState() {
        synchronized (lock) {
            WireGuardServerBackup backup = new WireGuardServerBackup();
            backup.setMode(mode.name());
            WireGuardEndpointConfig endpoint = dataSource.get(WireGuardEndpointConfig.class);
            if (endpoint != null) {
                backup.setEndpoint(new WireGuardEndpointConfig(endpoint.getType(), endpoint.getHost()));
            }
            String privateKey = null;
            try {
                privateKey = controlService.exportPrivateKeyForBackup();
            } catch (RuntimeException e) {
                throw new IllegalStateException("Could not export WireGuard server key for backup.", e);
            }
            backup.setPrivateKey(privateKey);
            String publicKey = null;
            try {
                publicKey = controlService.getPublicKey();
            } catch (RuntimeException ignored) {
                // A server without keys yet has no public key.
            }
            backup.setPublicKey(publicKey);
            String ula = null;
            try {
                ula = controlService.getUlaPrefix();
            } catch (RuntimeException ignored) {
                // Fall back to the DataSource mirror below.
            }
            if (ula == null) {
                ula = dataSource.getWireGuardIpv6Prefix();
            }
            if (ula != null) {
                try {
                    ula = WireGuardIpv6Addressing.canonicalUlaPrefix(ula);
                } catch (IllegalArgumentException e) {
                    LOG.warn("Ignoring invalid WireGuard ULA prefix during backup export.");
                    ula = null;
                }
            }
            backup.setUlaPrefix(ula);
            List<WireGuardPeer> peers = new ArrayList<>();
            int maxId = 0;
            List<WireGuardPeer> storedPeers = dataSource.getAll(WireGuardPeer.class);
            if (storedPeers != null) {
                storedPeers.stream()
                        .filter(peer -> peer != null)
                        .sorted(Comparator.comparingInt(WireGuardPeer::getId))
                        .map(WireGuardServerService::copyPeer)
                        .forEach(peers::add);
            }
            for (WireGuardPeer peer : peers) {
                maxId = Math.max(maxId, peer.getId());
            }
            backup.setPeers(peers);
            int sequence = 0;
            try {
                sequence = dataSource.getIdSequence(WireGuardPeer.class);
            } catch (RuntimeException ignored) {
                // Fall back to the maximum peer id below.
            }
            backup.setPeerIdSequence(Math.max(sequence, maxId));
            return backup;
        }
    }

    /**
     * Structural validation of a WireGuard server backup block. Pure: never
     * touches runtime, helper or persisted state. Throws
     * {@link IllegalArgumentException} on invalid or ambiguous data.
     */
    public void validateBackupState(WireGuardServerBackup backup) {
        if (backup == null) {
            return;
        }
        WireGuardExperimentMode restoredMode = parseBackupMode(backup.getMode());
        if (backup.getEndpoint() != null) {
            try {
                WireGuardEndpointValidator.normalize(backup.getEndpoint());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("WireGuard endpoint in backup is invalid.", e);
            }
        }
        String privateKey = normalizeOptionalKey(backup.getPrivateKey());
        String publicKey = normalizeOptionalKey(backup.getPublicKey());
        String ula = null;
        if (backup.getUlaPrefix() != null) {
            try {
                ula = WireGuardIpv6Addressing.canonicalUlaPrefix(backup.getUlaPrefix());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("WireGuard ULA prefix in backup is invalid.", e);
            }
            if (!HELPER_ULA_PATTERN.matcher(ula).matches()) {
                throw new IllegalArgumentException(
                        "WireGuard ULA prefix in backup is not accepted by the root helper.");
            }
            if (preflightService != null && !preflightService.isWireGuardUlaAcceptable(ula)) {
                throw new IllegalArgumentException(
                        "WireGuard ULA prefix in backup is invalid or overlaps a LAN prefix.");
            }
        }
        boolean full = restoredMode == WireGuardExperimentMode.FULL;
        if (restoredMode != WireGuardExperimentMode.AUS && privateKey == null) {
            throw new IllegalArgumentException("WireGuard server backup has no private key for mode "
                    + restoredMode);
        }
        if (full && ula == null) {
            throw new IllegalArgumentException("WireGuard server backup has no ULA prefix for FULL mode.");
        }
        Set<Integer> peerIds = new HashSet<>();
        Set<String> allowedIp4s = new HashSet<>();
        Set<String> allowedIp6s = new HashSet<>();
        Set<String> boundDeviceIds = new HashSet<>();
        for (WireGuardPeer peer : backup.getPeers()) {
            if (peer == null) {
                throw new IllegalArgumentException("WireGuard peer in backup is null.");
            }
            if (peer.getId() < 1 || !peerIds.add(peer.getId())) {
                throw new IllegalArgumentException("WireGuard peer id in backup is invalid or duplicated.");
            }
            String name = peer.getName();
            if (name == null || name.trim().isEmpty() || name.length() > 64 || hasControlCharacters(name)) {
                throw new IllegalArgumentException("WireGuard peer name in backup is invalid.");
            }
            if (normalizeOptionalKey(peer.getPrivateKey()) == null) {
                throw new IllegalArgumentException("WireGuard peer private key in backup is invalid.");
            }
            if (normalizeOptionalKey(peer.getPublicKey()) == null) {
                throw new IllegalArgumentException("WireGuard peer public key in backup is invalid.");
            }
            if (peer.getPresharedKey() != null && normalizeOptionalKey(peer.getPresharedKey()) == null) {
                throw new IllegalArgumentException("WireGuard peer preshared key in backup is invalid.");
            }
            if (!WireGuardIpv6Addressing.isValidIpv4PeerAddress(peer.getAllowedIp())
                    || !allowedIp4s.add(peer.getAllowedIp().trim())) {
                throw new IllegalArgumentException("WireGuard peer IPv4 address in backup is invalid or duplicated.");
            }
            if (peer.getAllowedIp6() != null) {
                String ip6 = peer.getAllowedIp6().trim();
                if (ula != null) {
                    if (!WireGuardIpv6Addressing.isPeerIpv6ForIpv4(ip6, ula, peer.getAllowedIp().trim())) {
                        throw new IllegalArgumentException("WireGuard peer IPv6 address in backup does not match ULA and IPv4 address.");
                    }
                } else {
                    try {
                        Ipv6Cidr cidr = Ipv6Cidr.parse(ip6);
                        if (cidr.getPrefixLength() != 128) {
                            throw new IllegalArgumentException("WireGuard peer IPv6 address in backup must be a /128.");
                        }
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException("WireGuard peer IPv6 address in backup is invalid.", e);
                    }
                }
                if (!allowedIp6s.add(ip6)) {
                    throw new IllegalArgumentException("WireGuard peer IPv6 address in backup is duplicated.");
                }
            }
            try {
                WireGuardCustomRouteValidator.validateAndNormalize(peer.getTunnelMode(), peer.getCustomAllowedIps());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("WireGuard peer routing policy in backup is invalid.", e);
            }
            String deviceId = peer.getDeviceId();
            if (deviceId != null && (deviceId.trim().isEmpty() || deviceId.length() > 256
                    || hasControlCharacters(deviceId))) {
                throw new IllegalArgumentException("WireGuard peer device assignment in backup is invalid.");
            }
            if (deviceId != null && !boundDeviceIds.add(deviceId.trim())) {
                throw new IllegalArgumentException("WireGuard device is bound to multiple peers in backup.");
            }
        }
    }

    /**
     * Restores the WireGuard server state from a v7 backup block. Always
     * quiesces and wipes the running runtime first, persists the restored
     * state, and starts wg0 only when Developer Mode is active (FULL checks
     * IPv6 prerequisites like boot). Peers absent from the backup (revoked or
     * deleted) are not restored; the backed-up id sequence is preserved so
     * revoked ids are not reused. Runtime start failures leave the experiment
     * AUS with no stale keys/runtime and refresh IPv4+IPv6 firewall.
     */
    public void restoreBackupState(WireGuardServerBackup backup) {
        if (backup != null) {
            validateBackupState(backup);
        }
        synchronized (lock) {
            WireGuardExperimentMode requestedMode = backup == null
                    ? WireGuardExperimentMode.AUS : parseBackupMode(backup.getMode());
            if (backup != null && requestedMode != WireGuardExperimentMode.AUS) {
                // Reserve the transition before checking the provider or
                // mutating state so a concurrent provider enable/restore sees
                // isProviderActivationBlocked() and cannot start wg1.
                reservedMode = requestedMode;
            }
            try {
                if (backup != null && requestedMode != WireGuardExperimentMode.AUS && isProviderActive()) {
                    LOG.warn("Cannot restore WireGuard server state while provider is active; leaving AUS");
                    try {
                        wipeInternal(false);
                    } catch (RuntimeException wipeException) {
                        LOG.warn("Could not clean WireGuard server state after provider conflict: {}",
                                wipeException.getClass().getSimpleName());
                    }
                    mode = WireGuardExperimentMode.AUS;
                    lastError = "wireguard_provider_active";
                    refreshFirewallSafe();
                    return;
                }
                try {
                    wipeInternal(false);
                    // Refresh IPv4+IPv6 firewall immediately after teardown so no
                    // stale WG/NAT66 rules remain while the restored state is applied.
                    networkStateMachine.updateFirewall();
                } catch (RuntimeException e) {
                    mode = WireGuardExperimentMode.AUS;
                    lastError = "restore_failed";
                    refreshFirewallSafe();
                    LOG.warn("Could not quiesce WireGuard server before backup restore: {}",
                            e.getClass().getSimpleName());
                    return;
                }
                if (backup == null) {
                    mode = WireGuardExperimentMode.AUS;
                    lastError = null;
                    refreshFirewallSafe();
                    return;
                }
                try {
                    WireGuardExperimentMode restoredMode = requestedMode;
                    boolean runtimeSettled = false;
                    String privateKey = normalizeOptionalKey(backup.getPrivateKey());
                    String publicKey = normalizeOptionalKey(backup.getPublicKey());
                    String ula = backup.getUlaPrefix() == null ? null
                            : WireGuardIpv6Addressing.canonicalUlaPrefix(backup.getUlaPrefix());
                    if (privateKey != null) {
                        controlService.restorePrivateKeyForBackup(privateKey);
                    }
                    if (privateKey != null && publicKey != null) {
                        String derived = null;
                        try {
                            derived = controlService.getPublicKey();
                        } catch (RuntimeException ignored) {
                            // Verification is best-effort when the helper is not available in tests.
                        }
                        if (derived != null && !derived.equals(publicKey)) {
                            throw new IllegalStateException(
                                    "Restored WireGuard server key does not match backed-up public key.");
                        }
                    }
                    if (ula != null) {
                        controlService.restoreUlaPrefixForBackup(ula);
                        dataSource.setWireGuardIpv6Prefix(ula);
                    } else {
                        dataSource.deleteWireGuardIpv6Prefix();
                    }
                    if (backup.getEndpoint() != null) {
                        dataSource.save(WireGuardEndpointValidator.normalize(backup.getEndpoint()));
                    } else {
                        dataSource.delete(WireGuardEndpointConfig.class);
                    }
                    dataSource.deleteAll(WireGuardPeer.class);
                    int maxId = 0;
                    for (WireGuardPeer source : backup.getPeers()) {
                        WireGuardPeer peer = copyPeer(source);
                        peer.setName(peer.getName().trim());
                        peer.setPrivateKey(normalizeOptionalKey(peer.getPrivateKey()));
                        peer.setPublicKey(normalizeOptionalKey(peer.getPublicKey()));
                        peer.setPresharedKey(normalizeOptionalKey(peer.getPresharedKey()));
                        peer.setAllowedIp(peer.getAllowedIp().trim());
                        if (peer.getAllowedIp6() == null && ula != null) {
                            int host = WireGuardIpv6Addressing.ipv4PeerHost(peer.getAllowedIp());
                            if (host >= 0) {
                                peer.setAllowedIp6(WireGuardIpv6Addressing.peerAddressCidr(ula, host));
                            }
                        } else if (peer.getAllowedIp6() != null) {
                            peer.setAllowedIp6(peer.getAllowedIp6().trim());
                        }
                        peer.setCustomAllowedIps(WireGuardCustomRouteValidator.validateAndNormalize(
                                peer.getTunnelMode(), peer.getCustomAllowedIps()));
                        dataSource.save(peer, peer.getId());
                        maxId = Math.max(maxId, peer.getId());
                    }
                    dataSource.setIdSequence(WireGuardPeer.class, Math.max(backup.getPeerIdSequence(), maxId));
                    mode = restoredMode;
                    dataSource.setWireGuardServerState(false);
                    dataSource.setWireGuardIpv6State(false);
                    if (restoredMode == WireGuardExperimentMode.AUS) {
                        deleteModeFile();
                        lastError = null;
                    } else {
                        writeModeFile(restoredMode);
                        boolean developerActive = developerModeService != null && developerModeService.isActive();
                        if (!developerActive) {
                            lastError = null;
                        } else {
                            try {
                                startRestoredRuntime(restoredMode);
                                runtimeSettled = true;
                            } catch (RuntimeException startException) {
                                if ("wireguard_provider_active".equals(startException.getMessage())) {
                                    LOG.warn("Restored WireGuard {} start blocked by active provider; leaving AUS",
                                            restoredMode);
                                    wipeInternal(false);
                                    mode = WireGuardExperimentMode.AUS;
                                    lastError = "wireguard_provider_active";
                                } else {
                                    LOG.warn("Could not start restored WireGuard {} runtime; leaving AUS: {}",
                                            restoredMode, startException.getClass().getSimpleName());
                                    wipeInternal(false);
                                    mode = WireGuardExperimentMode.AUS;
                                    lastError = "restore_start_failed";
                                }
                            }
                        }
                    }
                    if (!runtimeSettled) {
                        networkStateMachine.updateFirewall();
                        peerService.refreshPeerDnsMapping();
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Could not restore WireGuard server state from backup: {}",
                            e.getClass().getSimpleName());
                    try {
                        wipeInternal(false);
                    } catch (RuntimeException wipeException) {
                        suppress(e, wipeException);
                    }
                    mode = WireGuardExperimentMode.AUS;
                    lastError = "restore_failed";
                    refreshFirewallSafe();
                }
            } finally {
                reservedMode = null;
            }
        }
    }

    private void startRestoredRuntime(WireGuardExperimentMode restoreMode) {
        // The restore path reserves the server transition before calling this
        // method; re-check the provider under server -> provider lock order
        // so a concurrently active provider can never coexist with wg0.
        if (isProviderActive()) {
            throw new IllegalStateException("wireguard_provider_active");
        }
        boolean full = restoreMode == WireGuardExperimentMode.FULL;
        if (full && preflightService != null && !preflightService.isFullIpv6Ready()) {
            LOG.warn("Restored WireGuard Full runtime blocked: IPv6/DNS prerequisites are not available");
            lastError = "ipv6_prerequisites_missing";
            try {
                controlService.stop();
            } catch (RuntimeException e) {
                LOG.warn("Could not stop WireGuard runtime after IPv6 prerequisite failure: {}",
                        e.getClass().getSimpleName());
            }
            dataSource.setWireGuardServerState(false);
            dataSource.setWireGuardIpv6State(false);
            return;
        }
        synchronized (peerService) {
            String ula = null;
            if (full) {
                ula = ensureUlaForFull();
                peerService.assignIpv6Addresses(ula);
            }
            peerService.reconcilePeers(full, ula);
            if (isProviderActive()) {
                throw new IllegalStateException("wireguard_provider_active");
            }
            controlService.start(full);
            dataSource.setWireGuardServerState(true);
            dataSource.setWireGuardIpv6State(full);
            settleRuntimeAfterStart(full, ula);
            lastError = null;
        }
    }

    /**
     * Called by WireGuardAuthorizationManagementService after the runtime was
     * stopped fail-closed because authorization reconciliation failed. Makes
     * the persisted/in-memory server state truthful (state=false, IPv6=false,
     * mode AUS with persisted lastError) so status, firewall/DNS gating,
     * provider coexistence and same-mode re-apply all recover consistently.
     */
    public void failClosedAfterAuthorizationReconcileFailure(String reason) {
        synchronized (lock) {
            try {
                controlService.stop();
            } catch (RuntimeException e) {
                LOG.warn("Could not stop WireGuard runtime during authorization fail-closed handling: {}",
                        e.getClass().getSimpleName());
            }
            safeSetServerState(false);
            safeSetIpv6State(false);
            try {
                writeModeFile(WireGuardExperimentMode.AUS);
            } catch (RuntimeException e) {
                LOG.warn("Could not persist AUS mode during authorization fail-closed handling: {}",
                        e.getClass().getSimpleName());
            }
            mode = WireGuardExperimentMode.AUS;
            lastError = reason == null || reason.trim().isEmpty()
                    ? "authorization_reconcile_failed" : reason.trim();
            refreshFirewallSafe();
            safeRefreshDnsMapping();
        }
    }

    private static WireGuardExperimentMode parseBackupMode(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard mode in backup is required.");
        }
        try {
            return WireGuardExperimentMode.parse(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("WireGuard mode in backup is invalid.", e);
        }
    }

    private static String normalizeOptionalKey(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.isEmpty() || !WireGuardProviderValidator.WIREGUARD_KEY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("WireGuard key in backup has invalid format.");
        }
        return normalized;
    }

    private static boolean hasControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static WireGuardPeer copyPeer(WireGuardPeer source) {
        WireGuardPeer copy = new WireGuardPeer();
        copy.setId(source.getId());
        copy.setName(source.getName());
        copy.setPrivateKey(source.getPrivateKey());
        copy.setPublicKey(source.getPublicKey());
        copy.setPresharedKey(source.getPresharedKey());
        copy.setAllowedIp(source.getAllowedIp());
        copy.setAllowedIp6(source.getAllowedIp6());
        copy.setDeviceId(source.getDeviceId());
        copy.setAllowLanAccess(source.isAllowLanAccess());
        copy.setTunnelMode(source.getTunnelMode());
        copy.setCustomAllowedIps(source.getCustomAllowedIps());
        return copy;
    }

    private void onDeveloperModeDeactivated() {
        synchronized (lock) {
            try {
                wipeInternal(true);
            } catch (RuntimeException e) {
                LOG.warn("Could not wipe WireGuard state during Developer Mode teardown: {}",
                        e.getClass().getSimpleName());
            }
        }
    }

    private void wipeInternal(boolean refreshFirewall) {
        RuntimeException failure = null;
        try {
            controlService.stop();
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        try {
            controlService.clearPrivateKey();
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        try {
            peerService.deleteAllPeers();
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        try {
            dataSource.delete(WireGuardEndpointConfig.class);
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        try {
            dataSource.setWireGuardServerState(false);
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        try {
            dataSource.setWireGuardIpv6State(false);
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        try {
            dataSource.deleteWireGuardIpv6Prefix();
        } catch (RuntimeException e) {
            failure = append(failure, e);
        }
        deleteModeFile();
        mode = WireGuardExperimentMode.AUS;
        lastError = null;
        if (refreshFirewall) {
            try {
                networkStateMachine.updateFirewall();
            } catch (RuntimeException e) {
                failure = append(failure, e);
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Could not completely wipe WireGuard state.", failure);
        }
    }

    private void forceTeardownInternal(boolean refreshFirewall) {
        try {
            wipeInternal(refreshFirewall);
        } catch (RuntimeException e) {
            LOG.warn("Could not wipe WireGuard state at startup: {}", e.getClass().getSimpleName());
        }
    }

    private RuntimeException append(RuntimeException current, RuntimeException next) {
        if (current == null) {
            return next;
        }
        suppress(current, next);
        return current;
    }

    private void suppress(Throwable primary, Throwable secondary) {
        if (secondary != null && secondary != primary) {
            primary.addSuppressed(secondary);
        }
    }

    private void safeSetServerState(boolean enabled) {
        try {
            dataSource.setWireGuardServerState(enabled);
        } catch (RuntimeException e) {
            LOG.warn("Could not persist WireGuard server state: {}", e.getClass().getSimpleName());
        }
    }

    private void safeSetIpv6State(boolean enabled) {
        try {
            dataSource.setWireGuardIpv6State(enabled);
        } catch (RuntimeException e) {
            LOG.warn("Could not persist WireGuard IPv6 state: {}", e.getClass().getSimpleName());
        }
    }

    private void safeClearPrefix() {
        try {
            dataSource.deleteWireGuardIpv6Prefix();
        } catch (RuntimeException e) {
            LOG.warn("Could not clear WireGuard IPv6 prefix state: {}", e.getClass().getSimpleName());
        }
    }

    private void safeStopAndClearRuntime(boolean full) {
        try {
            controlService.stop();
        } catch (RuntimeException ignored) {
            // Best effort during failure handling.
        }
        try {
            controlService.clearPrivateKey();
        } catch (RuntimeException ignored) {
            // Best effort during failure handling.
        }
    }

    private void refreshFirewallSafe() {
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            LOG.warn("Could not refresh firewall after WireGuard failure: {}",
                    firewallException.getClass().getSimpleName());
        }
    }

    /**
     * Must be called while holding the shared peer monitor. Reconciles peers
     * if the authorization signature changed, applies firewall and DNS, then
     * re-checks the signature after firewall/DNS settle; repeats until the
     * applied peer set matches the live device/user policy or fails closed.
     */
    private void settleRuntimeAfterStart(boolean full, String ula) {
        for (int attempt = 0; attempt < MAX_AUTHORIZATION_SETTLE_ATTEMPTS; attempt++) {
            reconcileAuthorizationAfterStart(full, ula);
            networkStateMachine.updateFirewall();
            peerService.refreshPeerDnsMapping();
            String applied = peerService.getLastAppliedAuthorizationSignature();
            String current = peerService.currentAuthorizationSignature();
            if (Objects.equals(applied, current)) {
                return;
            }
        }
        throw new IllegalStateException(
                "WireGuard authorization changed repeatedly during runtime activation.");
    }

    private void reconcileAuthorizationAfterStart(boolean full, String ula) {
        String applied = peerService.getLastAppliedAuthorizationSignature();
        String current = peerService.currentAuthorizationSignature();
        if (!Objects.equals(applied, current)) {
            // A device/user authorization or peer binding changed between the
            // pre-start peer snapshot and the server being marked enabled.
            // Re-sync peers (and let the caller refresh firewall/DNS) so a
            // revoked peer can never remain in wg0 or forwarding rules.
            peerService.reconcilePeers(full, ula);
        }
    }

    private void safeRefreshDnsMapping() {
        try {
            peerService.refreshPeerDnsMapping();
        } catch (RuntimeException dnsException) {
            LOG.warn("Could not refresh WireGuard DNS peer mapping: {}",
                    dnsException.getClass().getSimpleName());
        }
    }

    public WireGuardServerStatusView getStatus() {
        synchronized (lock) {
            return buildStatus();
        }
    }

    private WireGuardServerStatusView buildStatus() {
        WireGuardServerStatusView view = new WireGuardServerStatusView();
        view.setEnabled(mode != WireGuardExperimentMode.AUS && dataSource.getWireGuardServerState());
        view.setMode(mode.name());
        view.setLastError(lastError);
        WireGuardStatus runtime;
        try {
            runtime = controlService.getStatus();
        } catch (RuntimeException e) {
            runtime = new WireGuardStatus("wg0", "unknown", "down", 0, "status-unavailable");
        }
        view.setRuntime(runtime);
        try {
            view.setServerPublicKey(controlService.getPublicKey());
        } catch (RuntimeException e) {
            view.setServerPublicKey(null);
        }
        try {
            int peerCount = peerService.getPeers().size();
            int authorizedPeerCount = peerService.countAuthorizedPeers();
            view.setPeerCount(peerCount);
            view.setAuthorizedPeerCount(authorizedPeerCount);
            view.setDeniedPeerCount(Math.max(0, peerCount - authorizedPeerCount));
        } catch (RuntimeException e) {
            view.setPeerCount(0);
            view.setAuthorizedPeerCount(0);
            view.setDeniedPeerCount(0);
        }
        boolean full = mode == WireGuardExperimentMode.FULL;
        WireGuardIpv6Status ipv6 = preflightService.getIpv6Status(mode);
        if (ipv6 == null) {
            ipv6 = new WireGuardIpv6Status();
        }
        view.setIpv6(ipv6);
        view.setMtu(full ? WireGuardClientConfigurationService.FULL_IPV6_MTU
                : WireGuardClientConfigurationService.DEFAULT_MTU);
        boolean dnsPushed = full && ipv6.isDnsPushed();
        view.setDnsPushed(dnsPushed);
        List<String> dnsServers = new ArrayList<>();
        if (dnsPushed && ipv6.getPrefix() != null) {
            try {
                dnsServers.add(WireGuardIpv6Addressing.serverAddress(ipv6.getPrefix()));
                dnsServers.add(WireGuardClientConfigurationService.IPV4_DNS_SERVER);
            } catch (IllegalArgumentException e) {
                dnsPushed = false;
                dnsServers.clear();
                view.setDnsPushed(false);
            }
        }
        view.setDnsServers(dnsServers);
        WireGuardCapabilities capabilities = new WireGuardCapabilities();
        capabilities.setRoutingApi(full);
        capabilities.setIpv6Tunnel(full);
        capabilities.setDnsPush(full);
        capabilities.setPhase(PHASE);
        view.setCapabilities(capabilities);
        return view;
    }

    private WireGuardExperimentMode readModeFile() {
        if (!Files.exists(modeFile)) {
            return WireGuardExperimentMode.AUS;
        }
        try {
            JsonNode root = objectMapper.readTree(Files.readAllBytes(modeFile));
            if (root == null || !root.isObject() || !root.hasNonNull("mode")) {
                LOG.warn("Ignoring invalid WireGuard experiment state file");
                return WireGuardExperimentMode.AUS;
            }
            return WireGuardExperimentMode.parse(root.get("mode").asText());
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ignoring unreadable WireGuard experiment state file: {}", e.getClass().getSimpleName());
            return WireGuardExperimentMode.AUS;
        }
    }

    private void writeModeFile(WireGuardExperimentMode newMode) {
        try {
            ensureStateDir();
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("mode", newMode.name());
            byte[] json = objectMapper.writeValueAsBytes(record);
            Path temp = Files.createTempFile(stateDir, ".wireguard-experiment-", ".json",
                    PosixFilePermissions.asFileAttribute(FILE_PERMISSIONS));
            try {
                Files.write(temp, json);
                try {
                    Files.move(temp, modeFile, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, modeFile, StandardCopyOption.REPLACE_EXISTING);
                }
                setPermissions(modeFile, FILE_PERMISSIONS);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not persist WireGuard experiment mode.", e);
        }
    }

    private void ensureStateDir() throws IOException {
        if (!Files.isDirectory(stateDir)) {
            Files.createDirectories(stateDir);
        }
        setPermissions(stateDir, DIR_PERMISSIONS);
    }

    private void deleteModeFile() {
        try {
            Files.deleteIfExists(modeFile);
        } catch (IOException e) {
            LOG.warn("Could not remove WireGuard experiment state file: {}", e.getClass().getSimpleName());
        }
    }

    private static void setPermissions(Path path, Set<PosixFilePermission> permissions) {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException | IOException e) {
            LOG.debug("Could not set POSIX permissions on {}", path);
        }
    }
}
