package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.common.network.NetworkStateMachine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Singleton
public class WireGuardPeerService {

    private static final String WG_NET_PREFIX = "10.13.13.";
    private static final int FIRST_PEER_HOST = 2;
    private static final int LAST_PEER_HOST = 254;
    private static final int MAX_PEER_NAME_LENGTH = 64;
    private static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");

    private final DataSource dataSource;
    private final WireGuardPeerSyncService peerSyncService;
    private final NetworkStateMachine networkStateMachine;
    private final String wireGuardCommand;

    @Inject
    public WireGuardPeerService(DataSource dataSource,
                                WireGuardPeerSyncService peerSyncService,
                                NetworkStateMachine networkStateMachine,
                                @Named("wireguard.command") String wireGuardCommand) {
        this.dataSource = dataSource;
        this.peerSyncService = peerSyncService;
        this.networkStateMachine = networkStateMachine;
        this.wireGuardCommand = wireGuardCommand;
    }

    public synchronized WireGuardPeer createPeer(String name) {
        String normalizedName = validateName(name);
        List<WireGuardPeer> existingPeers = currentPeers();
        String allowedIp = allocateNextIp(existingPeers);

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
            peerSyncService.synchronize(desiredPeers);
            networkStateMachine.updateFirewall();
        } catch (RuntimeException syncException) {
            rollbackFailedCreate(peer, existingPeers, syncException);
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

        // Revoke runtime access before deleting the source-of-truth entry.
        peerSyncService.synchronize(desiredPeers);

        try {
            dataSource.delete(WireGuardPeer.class, id);
            WireGuardPeer stillPersisted = dataSource.get(WireGuardPeer.class, id);
            if (stillPersisted != null) {
                throw new IllegalStateException("WireGuard peer remained in persistent storage.");
            }
        } catch (RuntimeException persistenceException) {
            rollbackRuntimePeers(existingPeers, persistenceException);
            throw new IllegalStateException(
                    "Could not remove WireGuard peer from persistent storage; runtime rollback was attempted.",
                    persistenceException);
        }

        refreshFirewallAfterPersistentChange("WireGuard peer deletion");
        return true;
    }

    public synchronized void reconcilePeers() {
        peerSyncService.synchronize(currentPeers());
    }

    public synchronized void deleteAllPeers() {
        dataSource.deleteAll(WireGuardPeer.class);
        dataSource.setIdSequence(WireGuardPeer.class, 0);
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

    private String allocateNextIp(List<WireGuardPeer> peers) {
        Set<String> used = new HashSet<>();
        for (WireGuardPeer peer : peers) {
            if (peer != null && peer.getAllowedIp() != null) {
                used.add(peer.getAllowedIp().trim());
            }
        }
        for (int host = FIRST_PEER_HOST; host <= LAST_PEER_HOST; host++) {
            String candidate = WG_NET_PREFIX + host + "/32";
            if (!used.contains(candidate)) {
                return candidate;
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

    private void rollbackFailedCreate(WireGuardPeer peer, List<WireGuardPeer> previousPeers,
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
        rollbackRuntimePeers(previousPeers, originalException);
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            if (firewallException != originalException) {
                originalException.addSuppressed(firewallException);
            }
        }
    }

    private void rollbackRuntimePeers(List<WireGuardPeer> previousPeers, RuntimeException originalException) {
        try {
            peerSyncService.synchronize(previousPeers);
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
