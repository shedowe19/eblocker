package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

@Singleton
public class WireGuardPeerService {

    /**
     * Typed validation errors so the controller can map device failures to
     * wireguardInvalidDevice / wireguardPeerUpdateFailed without conflating
     * them with wireguardInvalidPeerName.
     */
    public static class InvalidDeviceException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        public InvalidDeviceException(String message) {
            super(message);
        }
    }

    public static class DeviceAlreadyBoundException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        public DeviceAlreadyBoundException(String message) {
            super(message);
        }
    }

    private static final String WG_NET_PREFIX = "10.13.13.";
    private static final int FIRST_PEER_HOST = 2;
    private static final int LAST_PEER_HOST = 254;
    private static final int MAX_PEER_NAME_LENGTH = 64;
    private static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");

    private final DataSource dataSource;
    private final WireGuardPeerSyncService peerSyncService;
    private final NetworkStateMachine networkStateMachine;
    private final WireGuardServerControlService controlService;
    private final EblockerDnsServer dnsServer;
    private final String wireGuardCommand;
    private final DeviceService deviceService;
    private final WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector;
    private final Provider<WireGuardServerService> serverServiceProvider;
    private String lastAppliedAuthorizationSignature;

    @Inject
    public WireGuardPeerService(DataSource dataSource,
                                WireGuardPeerSyncService peerSyncService,
                                NetworkStateMachine networkStateMachine,
                                @Named("wireguard.command") String wireGuardCommand,
                                WireGuardServerControlService controlService,
                                EblockerDnsServer dnsServer,
                                DeviceService deviceService,
                                WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector,
                                Provider<WireGuardServerService> serverServiceProvider) {
        this.dataSource = dataSource;
        this.peerSyncService = peerSyncService;
        this.networkStateMachine = networkStateMachine;
        this.wireGuardCommand = wireGuardCommand;
        this.controlService = controlService;
        this.dnsServer = dnsServer;
        this.deviceService = deviceService;
        this.runtimePeerSelector = runtimePeerSelector;
        this.serverServiceProvider = serverServiceProvider;
    }

    public WireGuardPeerService(DataSource dataSource,
                                WireGuardPeerSyncService peerSyncService,
                                NetworkStateMachine networkStateMachine,
                                @Named("wireguard.command") String wireGuardCommand,
                                WireGuardServerControlService controlService,
                                EblockerDnsServer dnsServer,
                                DeviceService deviceService,
                                WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector) {
        this(dataSource, peerSyncService, networkStateMachine, wireGuardCommand,
                controlService, dnsServer, deviceService, runtimePeerSelector, null);
    }

    public WireGuardPeerService(DataSource dataSource,
                                WireGuardPeerSyncService peerSyncService,
                                NetworkStateMachine networkStateMachine,
                                @Named("wireguard.command") String wireGuardCommand,
                                WireGuardServerControlService controlService,
                                EblockerDnsServer dnsServer) {
        this(dataSource, peerSyncService, networkStateMachine, wireGuardCommand,
                controlService, dnsServer, null, null, null);
    }

    public WireGuardPeerService(DataSource dataSource,
                                WireGuardPeerSyncService peerSyncService,
                                NetworkStateMachine networkStateMachine,
                                String wireGuardCommand) {
        this(dataSource, peerSyncService, networkStateMachine, wireGuardCommand, null, null, null, null, null);
    }

    /**
     * Creates an IPv4-only (Lite) peer.
     */
    public synchronized WireGuardPeer createPeer(String name) {
        return createPeer(name, WireGuardExperimentMode.LITE);
    }

    public synchronized WireGuardPeer createPeer(String name, WireGuardExperimentMode mode) {
        return createPeer(name, mode, null);
    }

    public synchronized WireGuardPeer createPeer(String name, WireGuardExperimentMode mode, String deviceId) {
        String normalizedName = validateName(name);
        String normalizedDeviceId = normalizeAndValidateDeviceBinding(deviceId, null);
        boolean dualStack = mode == WireGuardExperimentMode.FULL;
        List<WireGuardPeer> existingPeers = currentPeers();
        int host = allocateNextHost(existingPeers);
        String allowedIp = WG_NET_PREFIX + host + "/32";
        String ula = null;
        String allowedIp6 = null;
        if (dualStack) {
            if (controlService == null) {
                throw new IllegalStateException("WireGuard IPv6 control service is unavailable.");
            }
            ula = controlService.ensureUla();
            allowedIp6 = WireGuardIpv6Addressing.peerAddressCidr(ula, host);
        }

        String privateKey = runWg("genkey");
        String publicKey = runWgWithStdin("pubkey", privateKey);
        String presharedKey = runWg("genpsk");
        validateGeneratedKey(privateKey);
        validateGeneratedKey(publicKey);
        validateGeneratedKey(presharedKey);

        int id = dataSource.nextId(WireGuardPeer.class);

        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setName(normalizedName);
        peer.setAllowedIp(allowedIp);
        peer.setAllowedIp6(allowedIp6);
        peer.setDeviceId(normalizedDeviceId);
        peer.setAllowLanAccess(false);
        peer.setTunnelMode(WireGuardTunnelMode.FULL_TUNNEL);
        peer.setCustomAllowedIps(new ArrayList<>());
        peer.setPrivateKey(privateKey);
        peer.setPublicKey(publicKey);
        peer.setPresharedKey(presharedKey);

        WireGuardPeer saved = dataSource.save(peer, peer.getId());
        if (saved == null) {
            throw new IllegalStateException("Could not persist new WireGuard peer.");
        }

        List<WireGuardPeer> desiredPeers = new ArrayList<>(existingPeers);
        desiredPeers.add(peer);

        try {
            peerSyncService.synchronize(desiredPeers, dualStack, ula);
            lastAppliedAuthorizationSignature = buildAuthorizationSignature(desiredPeers);
            networkStateMachine.updateFirewall();
            refreshDnsMapping();
        } catch (RuntimeException syncException) {
            rollbackFailedCreate(peer, existingPeers, dualStack, ula, syncException);
            throw new IllegalStateException("Could not activate new WireGuard peer; rollback was attempted.",
                    syncException);
        }

        return peer;
    }

    public synchronized boolean deletePeer(int id) {
        WireGuardPeer existing = dataSource.get(WireGuardPeer.class, id);
        if (existing == null) {
            return false;
        }

        List<WireGuardPeer> existingPeers = currentPeers();
        List<WireGuardPeer> desiredPeers = new ArrayList<>();
        for (WireGuardPeer peer : existingPeers) {
            if (peer.getId() != id) {
                desiredPeers.add(peer);
            }
        }

        boolean dualStack = isDualStackRuntimeActive();
        String ula = dualStack ? dataSource.getWireGuardIpv6Prefix() : null;

        // Revoke runtime access before deleting the source-of-truth entry.
        peerSyncService.synchronize(desiredPeers, dualStack, ula);
        lastAppliedAuthorizationSignature = buildAuthorizationSignature(desiredPeers);

        try {
            dataSource.delete(WireGuardPeer.class, id);
            WireGuardPeer stillPersisted = dataSource.get(WireGuardPeer.class, id);
            if (stillPersisted != null) {
                throw new IllegalStateException("WireGuard peer remained in persistent storage.");
            }
        } catch (RuntimeException persistenceException) {
            rollbackRuntimePeers(existingPeers, dualStack, ula, persistenceException);
            throw new IllegalStateException(
                    "Could not remove WireGuard peer from persistent storage; runtime rollback was attempted.",
                    persistenceException);
        }

        refreshFirewallAfterPersistentChange("WireGuard peer deletion");
        refreshDnsMapping();
        return true;
    }

    public synchronized void reconcilePeers() {
        reconcilePeers(false, null);
    }

    public synchronized void reconcilePeers(boolean dualStack, String ulaPrefix) {
        List<WireGuardPeer> peers = currentPeers();
        peerSyncService.synchronize(peers, dualStack, ulaPrefix);
        lastAppliedAuthorizationSignature = buildAuthorizationSignature(peers);
    }

    /**
     * Signature of the runtime-relevant projection of the peers last sent to
     * the root helper. A concurrent authorization/binding change while wg0 is
     * starting is detected by comparing this with the current signature and
     * re-reconciling before the server is considered enabled.
     */
    public synchronized String getLastAppliedAuthorizationSignature() {
        return lastAppliedAuthorizationSignature;
    }

    public synchronized String currentAuthorizationSignature() {
        return buildAuthorizationSignature(currentPeers());
    }

    private String buildAuthorizationSignature(List<WireGuardPeer> peers) {
        List<WireGuardPeer> selected = runtimePeerSelector == null ? peers : runtimePeerSelector.select(peers);
        List<WireGuardPeer> sorted = new ArrayList<>(selected);
        sorted.sort((a, b) -> Integer.compare(a == null ? 0 : a.getId(), b == null ? 0 : b.getId()));
        StringBuilder signature = new StringBuilder();
        for (WireGuardPeer peer : sorted) {
            if (peer == null) {
                continue;
            }
            signature.append(peer.getId()).append('|')
                    .append(peer.getPublicKey() == null ? "" : peer.getPublicKey().trim()).append('|')
                    .append(peer.getAllowedIp() == null ? "" : peer.getAllowedIp().trim()).append('|')
                    .append(peer.getAllowedIp6() == null ? "" : peer.getAllowedIp6().trim()).append('|')
                    .append(peer.isAllowLanAccess()).append('|')
                    .append(peer.getDeviceId() == null ? "" : peer.getDeviceId().trim()).append('\n');
        }
        return signature.toString();
    }

    /**
     * Backfills/validates persisted peer IPv6 addresses against the given ULA
     * prefix. Existing peers persisted in Lite get their deterministic
     * {@code <ula>::<n>/128} derived from the IPv4 host number.
     */
    public synchronized void assignIpv6Addresses(String ulaPrefix) {
        String ula = WireGuardIpv6Addressing.canonicalUlaPrefix(ulaPrefix);
        boolean changed = false;
        for (WireGuardPeer peer : currentPeers()) {
            if (peer == null) {
                continue;
            }
            int host = WireGuardIpv6Addressing.ipv4PeerHost(peer.getAllowedIp());
            if (host < 0) {
                continue;
            }
            String expected = WireGuardIpv6Addressing.peerAddressCidr(ula, host);
            if (expected.equals(peer.getAllowedIp6())) {
                continue;
            }
            String previous = peer.getAllowedIp6();
            peer.setAllowedIp6(expected);
            WireGuardPeer saved;
            try {
                saved = dataSource.save(peer, peer.getId());
            } catch (RuntimeException persistenceException) {
                peer.setAllowedIp6(previous);
                throw new IllegalStateException("Could not persist WireGuard peer IPv6 address.",
                        persistenceException);
            }
            if (saved == null) {
                peer.setAllowedIp6(previous);
                throw new IllegalStateException("Could not persist WireGuard peer IPv6 address.");
            }
            changed = true;
        }
        if (changed) {
            refreshDnsMapping();
        }
    }

    public synchronized void deleteAllPeers() {
        dataSource.deleteAll(WireGuardPeer.class);
        dataSource.setIdSequence(WireGuardPeer.class, 0);
        refreshDnsMapping();
    }

    /**
     * Re-applies the peer DNS mapping after peers were restored from a backup
     * (bypassing create/delete paths). Used by the #94 backup restore.
     */
    public synchronized void refreshPeerDnsMapping() {
        refreshDnsMapping();
    }

    /**
     * Binds this peer to exactly one eBlocker device or unbinds it when
     * {@code deviceId} is null/blank. Persisted binding is the source of
     * truth; runtime/firewall/DNS are reconciled immediately and failures
     * stop wg0 fail-closed instead of rolling a possible revocation back to
     * an allowed state.
     */
    public boolean setDeviceBinding(int id, String deviceId) {
        RuntimeException failure = null;
        synchronized (this) {
            WireGuardPeer peer = dataSource.get(WireGuardPeer.class, id);
            if (peer == null) {
                return false;
            }
            String normalizedDeviceId = normalizeAndValidateDeviceBinding(deviceId, id);
            String previousDeviceId = peer.getDeviceId();
            if (Objects.equals(previousDeviceId, normalizedDeviceId)) {
                return true;
            }
            peer.setDeviceId(normalizedDeviceId);
            try {
                WireGuardPeer saved = dataSource.save(peer, peer.getId());
                if (saved == null) {
                    throw new IllegalStateException("Could not persist WireGuard peer device binding.");
                }
            } catch (RuntimeException persistenceException) {
                peer.setDeviceId(previousDeviceId);
                throw new IllegalStateException("Could not persist WireGuard peer device binding.",
                        persistenceException);
            }
            try {
                if (dataSource.getWireGuardServerState()) {
                    reconcileAuthorizedRuntime();
                } else {
                    refreshDnsMapping();
                }
            } catch (RuntimeException reconcileException) {
                failure = stopRuntimeFailClosedForPeerChange(reconcileException);
            }
        }
        if (failure != null) {
            throw completePeerBindingFailClosed(failure);
        }
        return true;
    }

    /**
     * Re-synchronizes runtime wg0 peers (authorization-filtered), IPv4+IPv6
     * firewall rules and the DNS peer mapping for the currently running mode.
     */
    public synchronized void reconcileAuthorizedRuntime() {
        boolean dualStack = isDualStackRuntimeActive();
        String ula = dualStack ? dataSource.getWireGuardIpv6Prefix() : null;
        List<WireGuardPeer> peers = currentPeers();
        peerSyncService.synchronize(peers, dualStack, ula);
        lastAppliedAuthorizationSignature = buildAuthorizationSignature(peers);
        networkStateMachine.updateFirewall();
        refreshDnsMapping();
    }

    public synchronized List<WireGuardPeer> getAuthorizedPeers() {
        List<WireGuardPeer> peers = currentPeers();
        if (runtimePeerSelector == null) {
            return peers;
        }
        return runtimePeerSelector.select(peers);
    }

    public synchronized int countAuthorizedPeers() {
        return getAuthorizedPeers().size();
    }

    public synchronized int countDeniedPeers() {
        int total = currentPeers().size();
        int authorized = getAuthorizedPeers().size();
        return Math.max(0, total - authorized);
    }

    public WireGuardPeer getPeer(int id) {
        return dataSource.get(WireGuardPeer.class, id);
    }

    public List<WireGuardPeer> getPeers() {
        return currentPeers();
    }

    public synchronized boolean setLanAccess(int id, boolean allowLanAccess) {
        WireGuardPeer peer = dataSource.get(WireGuardPeer.class, id);
        if (peer == null) {
            return false;
        }

        if (peer.isAllowLanAccess() == allowLanAccess) {
            refreshFirewallAfterPersistentChange("WireGuard LAN access policy");
            return true;
        }

        boolean previousValue = peer.isAllowLanAccess();
        peer.setAllowLanAccess(allowLanAccess);

        WireGuardPeer saved;
        try {
            saved = dataSource.save(peer, peer.getId());
        } catch (RuntimeException persistenceException) {
            peer.setAllowLanAccess(previousValue);
            throw new IllegalStateException("Could not persist WireGuard LAN access policy.",
                    persistenceException);
        }
        if (saved == null) {
            peer.setAllowLanAccess(previousValue);
            throw new IllegalStateException("Could not persist WireGuard LAN access policy.");
        }

        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            peer.setAllowLanAccess(previousValue);
            try {
                dataSource.save(peer, peer.getId());
            } catch (RuntimeException rollbackException) {
                if (rollbackException != firewallException) {
                    firewallException.addSuppressed(rollbackException);
                }
            }
            try {
                networkStateMachine.updateFirewall();
            } catch (RuntimeException rollbackException) {
                if (rollbackException != firewallException) {
                    firewallException.addSuppressed(rollbackException);
                }
            }
            throw new IllegalStateException("Could not refresh firewall for WireGuard LAN access policy.",
                    firewallException);
        }

        return true;
    }

    /**
     * Persists the per-peer client routing policy. Routing only affects the
     * generated client configuration; it never touches server routes, the
     * firewall or the running wg0 interface (no restart/sync).
     */
    public synchronized boolean setRouting(int id, WireGuardTunnelMode tunnelMode,
                                           List<String> customAllowedIps) {
        if (tunnelMode == null) {
            throw new IllegalArgumentException("WireGuard tunnel mode is required.");
        }
        List<String> normalized = WireGuardCustomRouteValidator.validateAndNormalize(
                tunnelMode, customAllowedIps);
        WireGuardPeer peer = dataSource.get(WireGuardPeer.class, id);
        if (peer == null) {
            return false;
        }
        if (peer.getTunnelMode() == tunnelMode && peer.getCustomAllowedIps().equals(normalized)) {
            return true;
        }

        WireGuardTunnelMode previousMode = peer.getTunnelMode();
        List<String> previousCustom = peer.getCustomAllowedIps();
        peer.setTunnelMode(tunnelMode);
        peer.setCustomAllowedIps(normalized);

        WireGuardPeer saved;
        try {
            saved = dataSource.save(peer, peer.getId());
        } catch (RuntimeException persistenceException) {
            peer.setTunnelMode(previousMode);
            peer.setCustomAllowedIps(previousCustom);
            throw new IllegalStateException("Could not persist WireGuard routing policy.",
                    persistenceException);
        }
        if (saved == null) {
            peer.setTunnelMode(previousMode);
            peer.setCustomAllowedIps(previousCustom);
            throw new IllegalStateException("Could not persist WireGuard routing policy.");
        }
        return true;
    }

    private String normalizeAndValidateDeviceBinding(String deviceId, Integer peerId) {
        String normalized = WireGuardAuthorizedRuntimePeerSelector.normalizeDeviceId(deviceId);
        if (normalized == null) {
            return null;
        }
        if (deviceService == null || deviceService.getDeviceById(normalized) == null) {
            throw new InvalidDeviceException("WireGuard target device not found.");
        }
        for (WireGuardPeer other : currentPeers()) {
            if (other == null || other.getId() == (peerId == null ? -1 : peerId)) {
                continue;
            }
            String otherDeviceId = WireGuardAuthorizedRuntimePeerSelector.normalizeDeviceId(other.getDeviceId());
            if (normalized.equals(otherDeviceId)) {
                throw new DeviceAlreadyBoundException("Device is already bound to another WireGuard peer.");
            }
        }
        return normalized;
    }

    private RuntimeException stopRuntimeFailClosedForPeerChange(RuntimeException originalException) {
        if (controlService != null) {
            try {
                controlService.stop();
            } catch (RuntimeException stopException) {
                if (stopException != originalException) {
                    originalException.addSuppressed(stopException);
                }
            }
        }
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            if (firewallException != originalException) {
                originalException.addSuppressed(firewallException);
            }
        }
        try {
            refreshDnsMapping();
        } catch (RuntimeException dnsException) {
            if (dnsException != originalException) {
                originalException.addSuppressed(dnsException);
            }
        }
        return originalException;
    }

    /**
     * Called after releasing the peer monitor (server -> peer lock order):
     * transition WireGuardServerService to the consistent AUS/disabled state
     * with lastError, clearing firewall/DNS gating and unblocking provider use.
     */
    private IllegalStateException completePeerBindingFailClosed(RuntimeException originalException) {
        WireGuardServerService serverService = null;
        if (serverServiceProvider != null) {
            try {
                serverService = serverServiceProvider.get();
            } catch (RuntimeException providerException) {
                if (providerException != originalException) {
                    originalException.addSuppressed(providerException);
                }
            }
        }
        if (serverService != null) {
            serverService.failClosedAfterAuthorizationReconcileFailure(
                    WireGuardAuthorizationManagementService.AUTHORIZATION_RECONCILE_FAILED);
        }
        return new IllegalStateException(
                "WireGuard peer change was persisted, but runtime reconciliation failed. WireGuard runtime was stopped fail-closed.",
                originalException);
    }

    private boolean isDualStackRuntimeActive() {
        if (dataSource == null || !dataSource.getWireGuardIpv6State()) {
            return false;
        }
        String prefix = dataSource.getWireGuardIpv6Prefix();
        return prefix != null && WireGuardIpv6Addressing.isValidUlaPrefix(prefix);
    }

    private List<WireGuardPeer> currentPeers() {
        List<WireGuardPeer> peers = dataSource.getAll(WireGuardPeer.class);
        return peers == null ? new ArrayList<>() : new ArrayList<>(peers);
    }

    private String validateName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("WireGuard peer name is required.");
        }
        String normalized = name.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("WireGuard peer name is required.");
        }
        if (normalized.length() > MAX_PEER_NAME_LENGTH) {
            throw new IllegalArgumentException("WireGuard peer name is too long.");
        }
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("WireGuard peer name is invalid.");
            }
        }
        return normalized;
    }

    private int allocateNextHost(List<WireGuardPeer> peers) {
        Set<Integer> used = new HashSet<>();
        for (WireGuardPeer peer : peers) {
            if (peer == null || peer.getAllowedIp() == null) {
                continue;
            }
            int host = WireGuardIpv6Addressing.ipv4PeerHost(peer.getAllowedIp().trim());
            if (host >= 0) {
                used.add(host);
            }
        }
        for (int host = FIRST_PEER_HOST; host <= LAST_PEER_HOST; host++) {
            if (!used.contains(host)) {
                return host;
            }
        }
        throw new IllegalStateException("No free IPs left in 10.13.13.0/24.");
    }

    private void validateGeneratedKey(String key) {
        if (key == null || !WIREGUARD_KEY.matcher(key).matches()) {
            throw new IllegalStateException("WireGuard key generation returned invalid key format.");
        }
    }

    private void refreshFirewallAfterPersistentChange(String change) {
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            throw new IllegalStateException(
                    change + " was persisted, but firewall refresh failed. The persistent state remains the source of truth.",
                    firewallException);
        }
    }

    private void refreshDnsMapping() {
        if (dnsServer == null) {
            return;
        }
        try {
            dnsServer.refreshWireGuardDnsState();
        } catch (RuntimeException e) {
            throw new IllegalStateException("Could not refresh WireGuard DNS peer mapping.", e);
        }
    }

    private void rollbackFailedCreate(WireGuardPeer peer, List<WireGuardPeer> previousPeers,
                                      boolean dualStack, String ula,
                                      RuntimeException originalException) {
        try {
            dataSource.delete(WireGuardPeer.class, peer.getId());
            WireGuardPeer stillPersisted = dataSource.get(WireGuardPeer.class, peer.getId());
            if (stillPersisted != null) {
                originalException.addSuppressed(new IllegalStateException(
                        "WireGuard peer remained in persistent storage after create rollback."));
            }
        } catch (RuntimeException rollbackException) {
            originalException.addSuppressed(rollbackException);
        }
        rollbackRuntimePeers(previousPeers, dualStack, ula, originalException);
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            if (firewallException != originalException) {
                originalException.addSuppressed(firewallException);
            }
        }
        try {
            refreshDnsMapping();
        } catch (RuntimeException dnsException) {
            if (dnsException != originalException) {
                originalException.addSuppressed(dnsException);
            }
        }
    }

    private void rollbackRuntimePeers(List<WireGuardPeer> previousPeers, boolean dualStack,
                                      String ula, RuntimeException originalException) {
        try {
            peerSyncService.synchronize(previousPeers, dualStack, ula);
        } catch (RuntimeException rollbackException) {
            if (rollbackException != originalException) {
                originalException.addSuppressed(rollbackException);
            }
        }
    }

    private String runWg(String argument) {
        return runCommand(new String[]{wireGuardCommand, argument}, null);
    }

    private String runWgWithStdin(String argument, String stdin) {
        return runCommand(new String[]{wireGuardCommand, argument}, stdin);
    }

    private String runCommand(String[] command, String stdin) {
        Process process;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to start WireGuard command.", e);
        }

        try {
            if (stdin != null) {
                process.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
                process.getOutputStream().flush();
            }
            process.getOutputStream().close();
            String output = readAll(process.getInputStream()).trim();
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new IllegalStateException("WireGuard command failed with exit code " + exitCode + ".");
            }
            if (output.isEmpty()) {
                throw new IllegalStateException("WireGuard command returned no output.");
            }
            return output;
        } catch (IOException e) {
            process.destroy();
            throw new IllegalStateException("WireGuard command I/O failed.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
            throw new IllegalStateException("Interrupted while running WireGuard command.", e);
        }
    }

    private String readAll(InputStream inputStream) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = inputStream.read(buffer)) >= 0) {
            output.write(buffer, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }
}
