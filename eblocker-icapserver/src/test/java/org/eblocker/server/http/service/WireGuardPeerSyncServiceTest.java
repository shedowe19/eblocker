package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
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
    private static final String ULA = "fd12:3456:789a:1::/64";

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
    void rendersDualStackPeerAllowedIpsWithMatchingUlaHostNumber() {
        WireGuardPeerSyncService service = new WireGuardPeerSyncService(
                Mockito.mock(ScriptRunner.class), COMMAND, tempDir);

        WireGuardPeer peer2 = peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32");
        peer2.setAllowedIp6("fd12:3456:789a:1::2/128");
        WireGuardPeer peer10 = peer(PUBLIC_KEY_2, PSK_2, "10.13.13.10/32");
        peer10.setAllowedIp6("fd12:3456:789a:1::a/128");

        String config = service.renderPeerConfiguration(List.of(peer2, peer10), true, ULA);
        assertEquals("[Peer]\n"
                + "PublicKey = " + PUBLIC_KEY_1 + "\n"
                + "PresharedKey = " + PSK_1 + "\n"
                + "AllowedIPs = 10.13.13.2/32, fd12:3456:789a:1::2/128\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + PUBLIC_KEY_2 + "\n"
                + "PresharedKey = " + PSK_2 + "\n"
                + "AllowedIPs = 10.13.13.10/32, fd12:3456:789a:1::a/128\n"
                + "\n", config);

        // IPv4 mode ignores stored IPv6 fields.
        String ipv4 = service.renderPeerConfiguration(List.of(peer2), false, null);
        assertTrue(ipv4.contains("AllowedIPs = 10.13.13.2/32\n"));
        assertFalse(ipv4.contains("fd12:"));
    }

    @Test
    void dualStackRejectsMissingMismatchedOrInvalidUlaPeerAddress() {
        WireGuardPeerSyncService service = new WireGuardPeerSyncService(
                Mockito.mock(ScriptRunner.class), COMMAND, tempDir);
        WireGuardPeer missing = peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32");
        assertThrows(IllegalStateException.class,
                () -> service.renderPeerConfiguration(List.of(missing), true, ULA));

        WireGuardPeer wrongHost = peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32");
        wrongHost.setAllowedIp6("fd12:3456:789a:1::3/128");
        assertThrows(IllegalStateException.class,
                () -> service.renderPeerConfiguration(List.of(wrongHost), true, ULA));

        WireGuardPeer valid = peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32");
        valid.setAllowedIp6("fd12:3456:789a:1::2/128");
        assertThrows(IllegalArgumentException.class,
                () -> service.renderPeerConfiguration(List.of(valid), true, "fc00::/64"));
        assertThrows(IllegalArgumentException.class,
                () -> service.renderPeerConfiguration(List.of(valid), true, null));
    }

    @Test
    void synchronizeUsesConfiguredTmpDirPermissionsAndRemovesFile() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        AtomicReference<Path> observedPath = new AtomicReference<>();
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("ipv4"))).thenAnswer(invocation -> {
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
    void synchronizeDualStackPassesDualModeAndDualPeerLines() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        AtomicReference<String> contentRef = new AtomicReference<>();
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("dual"))).thenAnswer(invocation -> {
            Path path = Path.of(invocation.getArgument(2, String.class));
            contentRef.set(Files.readString(path, StandardCharsets.UTF_8));
            return 0;
        });

        WireGuardPeer peer = peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32");
        peer.setAllowedIp6("fd12:3456:789a:1::2/128");
        WireGuardPeerSyncService service = new WireGuardPeerSyncService(scriptRunner, COMMAND, tempDir);
        service.synchronize(List.of(peer), true, ULA);

        assertTrue(contentRef.get().contains("AllowedIPs = 10.13.13.2/32, fd12:3456:789a:1::2/128"));
        Mockito.verify(scriptRunner).runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("dual"));
    }

    @Test
    void nonZeroApplyPeersExitCodeIsNotIgnored() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("ipv4"))).thenReturn(7);

        WireGuardPeerSyncService service = new WireGuardPeerSyncService(scriptRunner, COMMAND, tempDir);
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"))));
        assertTrue(exception.getMessage().contains("exit code 7"));
    }

    @Test
    void ioFailureIsWrappedAndInterruptPreserved() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("ipv4"))).thenThrow(new IOException("boom"));
        WireGuardPeerSyncService service = new WireGuardPeerSyncService(scriptRunner, COMMAND, tempDir);
        assertThrows(IllegalStateException.class,
                () -> service.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"))));

        ScriptRunner interrupting = Mockito.mock(ScriptRunner.class);
        Mockito.when(interrupting.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("ipv4"))).thenThrow(new InterruptedException());
        WireGuardPeerSyncService interrupted = new WireGuardPeerSyncService(interrupting, COMMAND, tempDir);
        try {
            assertThrows(IllegalStateException.class,
                    () -> interrupted.synchronize(List.of(peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32"))));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void synchronizeExcludesDeniedAndMissingBoundPeersButKeepsAllowedAndUnbound() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        AtomicReference<String> contentRef = new AtomicReference<>();
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("apply-peers"),
                Mockito.anyString(), Mockito.eq("ipv4"))).thenAnswer(invocation -> {
            Path path = Path.of(invocation.getArgument(2, String.class));
            contentRef.set(Files.readString(path, StandardCharsets.UTF_8));
            return 0;
        });

        DeviceService deviceService = Mockito.mock(DeviceService.class);
        UserService userService = Mockito.mock(UserService.class);
        DataSource dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Device allowedDevice = new Device();
        allowedDevice.setId("device:allowed");
        allowedDevice.setDefaultSystemUser(10);
        allowedDevice.setAssignedUser(10);
        allowedDevice.setWireGuardEnabled(true);
        Device deniedDevice = new Device();
        deniedDevice.setId("device:denied");
        deniedDevice.setDefaultSystemUser(20);
        deniedDevice.setAssignedUser(20);
        deniedDevice.setWireGuardEnabled(false);
        Mockito.when(deviceService.getDeviceById("device:allowed")).thenReturn(allowedDevice);
        Mockito.when(deviceService.getDeviceById("device:denied")).thenReturn(deniedDevice);
        Mockito.when(userService.getUserById(10)).thenReturn(systemUser(10));
        Mockito.when(userService.getUserById(20)).thenReturn(systemUser(20));

        WireGuardAuthorizationService authorizationService =
                new WireGuardAuthorizationService(dataSource, userService);
        WireGuardAuthorizedRuntimePeerSelector selector =
                new WireGuardAuthorizedRuntimePeerSelector(deviceService, authorizationService);

        WireGuardPeer allowed = peer(PUBLIC_KEY_1, PSK_1, "10.13.13.2/32");
        allowed.setDeviceId("device:allowed");
        WireGuardPeer denied = peer(PUBLIC_KEY_2, PSK_2, "10.13.13.3/32");
        denied.setDeviceId("device:denied");
        WireGuardPeer missing = new WireGuardPeer();
        missing.setId(3);
        missing.setPublicKey("EEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEE=");
        missing.setPresharedKey(PSK_2);
        missing.setAllowedIp("10.13.13.4/32");
        missing.setDeviceId("device:missing");
        WireGuardPeer unbound = new WireGuardPeer();
        unbound.setId(4);
        unbound.setPublicKey("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF=");
        unbound.setPresharedKey(PSK_1);
        unbound.setAllowedIp("10.13.13.5/32");

        WireGuardPeerSyncService service = new WireGuardPeerSyncService(
                scriptRunner, COMMAND, tempDir, selector);
        service.synchronize(List.of(allowed, denied, missing, unbound));

        String content = contentRef.get();
        assertTrue(content.contains(PUBLIC_KEY_1));
        assertTrue(content.contains("10.13.13.2/32"));
        assertFalse(content.contains(PUBLIC_KEY_2));
        assertFalse(content.contains("10.13.13.3/32"));
        assertFalse(content.contains("EEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEE="));
        assertFalse(content.contains("10.13.13.4/32"));
        assertTrue(content.contains("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF="));
        assertTrue(content.contains("10.13.13.5/32"));
    }

    private UserModule systemUser(int id) {
        return new UserModule(id, 1, "system-" + id, "SYSTEM", null, null,
                true, null, null, null, null, null);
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
