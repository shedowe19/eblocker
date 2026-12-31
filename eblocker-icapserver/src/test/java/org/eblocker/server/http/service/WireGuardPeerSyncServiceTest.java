package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPeerSyncServiceTest {

    private static final String COMMAND = "wireguard-server-control";
    private static final String PUBLIC_KEY_1 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PSK_1 = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PUBLIC_KEY_2 = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String PSK_2 = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";

    @TempDir
    Path tempDir;

    @Test
    void rendersPeerConfigurationAndSkipsIncompleteOrInvalidPeers() {
        WireGuardPeerSyncService service = new WireGuardPeerSyncService(
                Mockito.mock(ScriptRunner.class), COMMAND, tempDir);

        WireGuardPeer invalidAddress = peer(PUBLIC_KEY_2, PSK_2, "192.168.1.50/32");
        WireGuardPeer incomplete = peer(PUBLIC_KEY_2, null, "10.13.13.4/32");

        String config = service.renderPeerConfiguration(Arrays.asList(
                peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"),
                invalidAddress,
                incomplete,
                peer(PUBLIC_KEY_2, PSK_2, "10.13.13.3/32")));

        assertEquals("[Peer]\n"
                + "PublicKey = " + PUBLIC_KEY_1 + "\n"
                + "PresharedKey = " + PSK_1 + "\n"
                + "AllowedIPs = 10.13.13.2/32\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + PUBLIC_KEY_2 + "\n"
                + "PresharedKey = " + PSK_2 + "\n"
                + "AllowedIPs = 10.13.13.3/32\n"
                + "\n", config);
        assertEquals("", service.renderPeerConfiguration(null));
        assertEquals("", service.renderPeerConfiguration(Collections.emptyList()));
    }

    @Test
    void synchronizeUsesConfiguredTmpDirPermissionsAndRemovesFile() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        AtomicReference<Path> observedPath = new AtomicReference<>();
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString())).thenAnswer(invocation -> {
            Path path = Path.of(invocation.getArgument(2, String.class));
            observedPath.set(path);
            assertTrue(Files.exists(path));
            assertFalse(Files.isSymbolicLink(path));
            assertEquals(tempDir.toAbsolutePath().normalize(), path.getParent());
            assertTrue(path.getFileName().toString().startsWith("eblocker-wireguard-peers-"));
            assertTrue(path.getFileName().toString().endsWith(".conf"));
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(path));
            String content = Files.readString(path, StandardCharsets.UTF_8);
            assertTrue(content.contains("PublicKey = " + PUBLIC_KEY_1));
            assertTrue(content.contains("PresharedKey = " + PSK_1));
            assertTrue(content.contains("AllowedIPs = 10.13.13.2/32"));
            return 0;
        });

        WireGuardPeerSyncService service = new WireGuardPeerSyncService(scriptRunner, COMMAND, tempDir);
        service.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32")));

        Path path = observedPath.get();
        assertFalse(Files.exists(path), "Temporary peer file must be removed");
    }

    @Test
    void nonZeroApplyPeersExitCodeIsNotIgnored() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString())).thenReturn(7);

        WireGuardPeerSyncService service = new WireGuardPeerSyncService(scriptRunner, COMMAND, tempDir);
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"))));
        assertTrue(exception.getMessage().contains("exit code 7"));
    }

    @Test
    void ioFailureIsWrappedAndInterruptPreserved() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString())).thenThrow(new IOException("boom"));
        WireGuardPeerSyncService service = new WireGuardPeerSyncService(scriptRunner, COMMAND, tempDir);
        assertThrows(IllegalStateException.class,
                () -> service.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"))));

        ScriptRunner interrupting = Mockito.mock(ScriptRunner.class);
        Mockito.when(interrupting.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString())).thenThrow(new InterruptedException());
        WireGuardPeerSyncService interrupted = new WireGuardPeerSyncService(interrupting, COMMAND, tempDir);
        try {
            assertThrows(IllegalStateException.class,
                    () -> interrupted.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"))));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private WireGuardPeer peer(String publicKey, String presharedKey, String allowedIp) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(1);
        peer.setName("Peer");
        peer.setPublicKey(publicKey);
        peer.setPresharedKey(presharedKey);
        peer.setAllowedIp(allowedIp);
        return peer;
    }
}
