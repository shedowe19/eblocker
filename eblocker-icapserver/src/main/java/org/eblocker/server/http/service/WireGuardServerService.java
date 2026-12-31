package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.model.WireGuardCapabilities;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Owns the developer-only WireGuard server experiment state machine.
 *
 * Phase 1 implements AUS <-> LITE (IPv4-only). Phase 2a adds FULL: the same
 * IPv4 runtime as Lite plus the per-peer routing API/editor capability.
 * IPv6 tunnel, ULA/NAT66 and DNS push remain Phase 2b; the state machine is
 * gated by Developer Mode at boot, at runtime and on Developer Mode
 * deactivation/backup restore/factory reset.
 */
@Singleton
@SubSystemService(value = SubSystem.NETWORK_STATE_MACHINE, initPriority = 50)
public class WireGuardServerService {

    private static final Logger LOG = LoggerFactory.getLogger(WireGuardServerService.class);

    public static final String MODE_FILE_NAME = "wireguard-experiment.json";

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
    private final Object lock = new Object();

    private WireGuardExperimentMode mode = WireGuardExperimentMode.AUS;
    private String lastError;

    @Inject
    public WireGuardServerService(DataSource dataSource,
                                  WireGuardPeerService peerService,
                                  WireGuardServerControlService controlService,
                                  NetworkStateMachine networkStateMachine,
                                  DeveloperModeService developerModeService,
                                  WireGuardPreflightService preflightService,
                                  ObjectMapper objectMapper,
                                  @Named("developer.mode.state.dir") String stateDir) {
        this.dataSource = dataSource;
        this.peerService = peerService;
        this.controlService = controlService;
        this.networkStateMachine = networkStateMachine;
        this.developerModeService = developerModeService;
        this.preflightService = preflightService;
        this.objectMapper = objectMapper;
        this.stateDir = Paths.get(stateDir);
        this.modeFile = this.stateDir.resolve(MODE_FILE_NAME);
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
        }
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
                lastError = null;
                return;
            }
            restoreRuntime();
        }
    }

    private void restoreRuntime() {
        try {
            peerService.reconcilePeers();
            controlService.start();
            dataSource.setWireGuardServerState(true);
            networkStateMachine.updateFirewall();
            lastError = null;
        } catch (RuntimeException e) {
            LOG.warn("Could not restore WireGuard {} runtime at boot: {}", mode, e.getClass().getSimpleName());
            lastError = "boot_start_failed";
            safeStopAndClearRuntime();
            safeSetServerState(false);
            try {
                networkStateMachine.updateFirewall();
            } catch (RuntimeException firewallException) {
                LOG.warn("Could not refresh firewall after failed WireGuard boot: {}",
                        firewallException.getClass().getSimpleName());
            }
        }
    }

    public WireGuardExperimentMode getMode() {
        synchronized (lock) {
            return mode;
        }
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
            boolean running = dataSource.getWireGuardServerState();
            if (mode == targetMode && running) {
                return buildStatus();
            }
            // Phase 2a uses the same IPv4 wg0 runtime for LITE and FULL, so a
            // running downgrade FULL -> LITE switches capabilities only and
            // needs no preflight. Every activation and upgrade (AUS -> LITE/FULL,
            // LITE -> FULL) runs preflight, warning confirmation and the OpenVPN
            // Mobile conflict check.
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
            if (running) {
                return switchRunningMode(targetMode);
            }
            return transitionToRunning(targetMode);
        }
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

    private WireGuardServerStatusView transitionToRunning(WireGuardExperimentMode targetMode) {
        // Re-check immediately before any runtime mutation so a concurrent
        // Developer Mode deactivation that set active=false while this lock
        // holder was in preflight cannot lead to a new server.
        requireDeveloperActive();
        WireGuardExperimentMode previousMode = mode;
        boolean previousState = dataSource.getWireGuardServerState();
        try {
            controlService.init();
            peerService.reconcilePeers();
            controlService.start();
            dataSource.setWireGuardServerState(true);
            writeModeFile(targetMode);
            networkStateMachine.updateFirewall();
            mode = targetMode;
            lastError = null;
            return buildStatus();
        } catch (RuntimeException e) {
            LOG.error("Could not start WireGuard {}; rolling back: {}", targetMode, e.getClass().getSimpleName());
            lastError = "apply_failed";
            rollbackEnable(previousMode, previousState, e);
            throw new ServiceException("adminconsole.developer.error.wireguardEnableFailed", e);
        }
    }

    /**
     * Switches LITE <-> FULL on an already running wg0 instance. The IPv4
     * runtime, server peer sync and firewall boolean are identical in both
     * modes in Phase 2a, so wg0 is never restarted; only the persisted mode
     * (and with it the routing API capability) changes.
     */
    private WireGuardServerStatusView switchRunningMode(WireGuardExperimentMode targetMode) {
        requireDeveloperActive();
        WireGuardExperimentMode previousMode = mode;
        try {
            writeModeFile(targetMode);
            mode = targetMode;
            lastError = null;
            networkStateMachine.updateFirewall();
            return buildStatus();
        } catch (RuntimeException e) {
            LOG.error("Could not switch WireGuard mode to {}; restoring {}: {}",
                    targetMode, previousMode, e.getClass().getSimpleName());
            mode = previousMode;
            lastError = "mode_switch_failed";
            try {
                writeModeFile(previousMode);
            } catch (RuntimeException rollbackException) {
                suppress(e, rollbackException);
            }
            try {
                networkStateMachine.updateFirewall();
            } catch (RuntimeException rollbackException) {
                suppress(e, rollbackException);
            }
            throw new ServiceException("adminconsole.developer.error.wireguardModeSwitchFailed", e);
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
        if (previousState && previousMode != WireGuardExperimentMode.AUS) {
            lastError = "apply_failed";
        }
    }

    private WireGuardServerStatusView transitionToAus() {
        WireGuardExperimentMode previousMode = mode;
        boolean previousState = dataSource.getWireGuardServerState();
        try {
            controlService.stop();
            dataSource.setWireGuardServerState(false);
            writeModeFile(WireGuardExperimentMode.AUS);
            mode = WireGuardExperimentMode.AUS;
            lastError = null;
            networkStateMachine.updateFirewall();
            return buildStatus();
        } catch (RuntimeException e) {
            LOG.error("Could not switch WireGuard to AUS: {}", e.getClass().getSimpleName());
            lastError = "disable_failed";
            if (previousMode != WireGuardExperimentMode.AUS) {
                try {
                    if (previousState) {
                        controlService.start();
                        dataSource.setWireGuardServerState(true);
                    }
                    writeModeFile(previousMode);
                    mode = previousMode;
                    networkStateMachine.updateFirewall();
                } catch (RuntimeException rollbackException) {
                    suppress(e, rollbackException);
                    lastError = "disable_failed";
                }
            }
            throw new ServiceException("adminconsole.developer.error.wireguardDisableFailed", e);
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

    public void wipeForRestore() {
        synchronized (lock) {
            wipeInternal(true);
        }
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

    private void safeStopAndClearRuntime() {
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
            view.setPeerCount(peerService.getPeers().size());
        } catch (RuntimeException e) {
            view.setPeerCount(0);
        }
        view.setIpv6(preflightService.getIpv6Status(mode));
        view.setMtu(WireGuardClientConfigurationService.DEFAULT_MTU);
        view.setDnsPushed(false);
        view.setDnsServers(java.util.Collections.emptyList());
        WireGuardCapabilities capabilities = new WireGuardCapabilities();
        capabilities.setRoutingApi(mode == WireGuardExperimentMode.FULL);
        capabilities.setIpv6Tunnel(false);
        capabilities.setDnsPush(false);
        capabilities.setPhase(2);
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
