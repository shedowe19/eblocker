package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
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

    @Inject
    public WireGuardPeerSyncService(ScriptRunner scriptRunner,
                                    @Named("wireguard.server.command") String wireGuardServerCommand,
                                    @Named("tmpDir") String tmpDir) {
        this.scriptRunner = scriptRunner;
        this.wireGuardServerCommand = wireGuardServerCommand;
        this.transferDirectory = Paths.get(tmpDir).toAbsolutePath().normalize();
    }

    WireGuardPeerSyncService(ScriptRunner scriptRunner,
                             String wireGuardServerCommand,
                             Path transferDirectory) {
        this.scriptRunner = scriptRunner;
        this.wireGuardServerCommand = wireGuardServerCommand;
        this.transferDirectory = transferDirectory.toAbsolutePath().normalize();
    }

    public void synchronize(List<WireGuardPeer> peers) {
        Path peerFile = null;
        try {
            peerFile = Files.createTempFile(transferDirectory, "eblocker-wireguard-peers-", ".conf");
            try {
                Files.setPosixFilePermissions(peerFile,
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // Production is POSIX/Linux.
            }
            String content = renderPeerConfiguration(peers);
            Files.write(peerFile, content.getBytes(StandardCharsets.UTF_8));

            int exitCode = scriptRunner.runScript(wireGuardServerCommand, "apply-peers",
                    peerFile.toAbsolutePath().toString());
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
        StringBuilder config = new StringBuilder();
        if (peers == null) {
            return "";
        }
        for (WireGuardPeer peer : peers) {
            if (!isCompletePeer(peer)) {
                continue;
            }
            config.append("[Peer]\n")
                    .append("PublicKey = ").append(peer.getPublicKey().trim()).append('\n')
                    .append("PresharedKey = ").append(peer.getPresharedKey().trim()).append('\n')
                    .append("AllowedIPs = ").append(peer.getAllowedIp().trim()).append('\n')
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
