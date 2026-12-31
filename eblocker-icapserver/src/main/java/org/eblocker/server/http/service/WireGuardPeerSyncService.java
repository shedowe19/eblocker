package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.system.ScriptRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.regex.Pattern;

@Singleton
public class WireGuardPeerSyncService {

    private static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");
    private static final Pattern PEER_ADDRESS = Pattern.compile(
            "^10\\.13\\.13\\.([2-9]|[1-9][0-9]|1[0-9][0-9]|2[0-4][0-9]|25[0-4])/32$");

    private final ScriptRunner scriptRunner;
    private final String wireGuardServerCommand;
    private final Path transferDirectory;
    private final WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector;

    @Inject
    public WireGuardPeerSyncService(ScriptRunner scriptRunner,
                                    @Named("wireguard.server.command") String wireGuardServerCommand,
                                    @Named("tmpDir") String tmpDir,
                                    WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector) {
        this(scriptRunner, wireGuardServerCommand, Paths.get(tmpDir), runtimePeerSelector);
    }

    WireGuardPeerSyncService(ScriptRunner scriptRunner,
                             String wireGuardServerCommand,
                             Path transferDirectory) {
        this(scriptRunner, wireGuardServerCommand, transferDirectory, null);
    }

    WireGuardPeerSyncService(ScriptRunner scriptRunner,
                             String wireGuardServerCommand,
                             Path transferDirectory,
                             WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector) {
        this.scriptRunner = scriptRunner;
        this.wireGuardServerCommand = wireGuardServerCommand;
        this.transferDirectory = transferDirectory.toAbsolutePath().normalize();
        this.runtimePeerSelector = runtimePeerSelector;
    }

    /**
     * IPv4-only Lite synchronization (kept for callers that do not need the
     * dual-stack Full interface).
     */
    public void synchronize(List<WireGuardPeer> peers) {
        synchronize(peers, false, null);
    }

    public void synchronize(List<WireGuardPeer> peers, boolean dualStack, String ulaPrefix) {
        Path peerFile = null;
        try {
            String ula = dualStack ? WireGuardIpv6Addressing.canonicalUlaPrefix(ulaPrefix) : null;
            List<WireGuardPeer> runtimePeers = runtimePeerSelector == null
                    ? peers : runtimePeerSelector.select(peers);
            String content = renderPeerConfiguration(runtimePeers, dualStack, ula);
            peerFile = Files.createTempFile(transferDirectory, "eblocker-wireguard-peers-", ".conf");
            try {
                Files.setPosixFilePermissions(peerFile,
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // Production is POSIX/Linux.
            }
            Files.write(peerFile, content.getBytes(StandardCharsets.UTF_8));

            int exitCode = scriptRunner.runScript(wireGuardServerCommand, "apply-peers",
                    peerFile.toAbsolutePath().toString(), dualStack ? "dual" : "ipv4");
            if (exitCode != 0) {
                throw new IllegalStateException("Could not apply WireGuard peers (script exit code "
                        + exitCode + ").");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not prepare WireGuard peer configuration.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while applying WireGuard peers.", e);
        } finally {
            if (peerFile != null) {
                try {
                    Files.deleteIfExists(peerFile);
                } catch (IOException ignored) {
                    // Best effort; the privileged control script also removes the file.
                }
            }
        }
    }

    String renderPeerConfiguration(List<WireGuardPeer> peers) {
        return renderPeerConfiguration(peers, false, null);
    }

    String renderPeerConfiguration(List<WireGuardPeer> peers, boolean dualStack, String ulaPrefix) {
        StringBuilder config = new StringBuilder();
        if (peers == null) {
            return "";
        }
        String ula = dualStack ? WireGuardIpv6Addressing.canonicalUlaPrefix(ulaPrefix) : null;
        for (WireGuardPeer peer : peers) {
            if (!isCompletePeer(peer)) {
                continue;
            }
            String allowedIps;
            if (dualStack) {
                String allowedIp6 = peer.getAllowedIp6();
                if (!WireGuardIpv6Addressing.isPeerIpv6ForIpv4(allowedIp6, ula, peer.getAllowedIp().trim())) {
                    throw new IllegalStateException(
                            "WireGuard peer IPv6 address is missing or does not match the ULA prefix.");
                }
                allowedIps = peer.getAllowedIp().trim() + ", " + allowedIp6;
            } else {
                allowedIps = peer.getAllowedIp().trim();
            }
            config.append("[Peer]\n")
                    .append("PublicKey = ").append(peer.getPublicKey().trim()).append('\n')
                    .append("PresharedKey = ").append(peer.getPresharedKey().trim()).append('\n')
                    .append("AllowedIPs = ").append(allowedIps).append('\n')
                    .append('\n');
        }
        return config.toString();
    }

    private boolean isCompletePeer(WireGuardPeer peer) {
        return peer != null
                && hasValidKey(peer.getPublicKey())
                && hasValidKey(peer.getPresharedKey())
                && hasValidAddress(peer.getAllowedIp());
    }

    private boolean hasValidKey(String value) {
        return value != null && WIREGUARD_KEY.matcher(value.trim()).matches();
    }

    private boolean hasValidAddress(String value) {
        return value != null && PEER_ADDRESS.matcher(value.trim()).matches();
    }
}
