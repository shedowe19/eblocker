package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;
import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardProviderControlServiceTest {

    private static final String COMMAND = "wireguard-provider-control";
    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PEER_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String PSK = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";

    @TempDir
    Path tempDir;

    private WireGuardProviderControlService service(ScriptRunner scriptRunner) {
        return new WireGuardProviderControlService(scriptRunner, new ObjectMapper(), COMMAND, tempDir);
    }

    private WireGuardProviderProfile profile() {
        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setId(5);
        profile.setName("Work");
        profile.setPrivateKey(PRIVATE_KEY);
        profile.setPublicKey(PUBLIC_KEY);
        profile.setAddresses(List.of("10.99.0.2/32"));
        profile.setDnsServers(List.of("1.1.1.1"));
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(List.of("10.0.0.0/8", "192.168.0.0/16"));
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PEER_KEY);
        peer.setPresharedKey(PSK);
        peer.setEndpoint("vpn.example.com");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        profile.setPeers(List.of(peer));
        return profile;
    }

    @Test
    void upWritesTransferConfAndRunsHelperWithoutSecretsInArguments() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "up", "5", "7", "1420")).thenReturn(0);
        WireGuardProviderControlService service = service(scriptRunner);
        WireGuardProviderProfile profile = profile();
        service.up(profile, 7, 1420);

        ArgumentCaptor<String[]> args = ArgumentCaptor.forClass(String[].class);
        Mockito.verify(scriptRunner).runScript(Mockito.eq(COMMAND), args.capture());
        assertEquals(List.of("up", "5", "7", "1420"), List.of(args.getValue()));
        for (String arg : args.getValue()) {
            assertFalse(arg.contains(PRIVATE_KEY));
            assertFalse(arg.contains(PSK));
        }
        assertFalse(Files.exists(tempDir.resolve("eblocker-wireguard-provider-5.conf")),
                "transfer file must be removed after up");
    }

    @Test
    void transferConfFileIsCreatedWithOwnerOnlyPermissionsBeforeContentIsWritten() throws Exception {
        WireGuardProviderControlService service = service(Mockito.mock(ScriptRunner.class));
        Path file = service.writeTransferConf(profile());
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
                Files.getPosixFilePermissions(file)));
        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("PrivateKey = " + PRIVATE_KEY));
        assertTrue(content.contains("PresharedKey = " + PSK));
        Files.deleteIfExists(file);
    }

    @Test
    void transferConfContainsOnlyWgKeysAndNoDnsOrAddressInFileBody() {
        WireGuardProviderControlService service = service(Mockito.mock(ScriptRunner.class));
        String conf = service.renderTransferConf(profile());
        assertTrue(conf.contains("[Interface]\nPrivateKey = " + PRIVATE_KEY + "\n"));
        assertTrue(conf.contains("Address = 10.99.0.2/32\n"));
        assertTrue(conf.contains("[Peer]\nPublicKey = " + PEER_KEY + "\n"));
        assertTrue(conf.contains("PresharedKey = " + PSK + "\n"));
        assertTrue(conf.contains("Endpoint = vpn.example.com:51820\n"));
        assertTrue(conf.contains("AllowedIPs = 10.0.0.0/8, 192.168.0.0/16\n"));
        assertTrue(conf.contains("PersistentKeepalive = 25\n"));
        assertFalse(conf.contains("DNS"));
        assertFalse(conf.contains("MTU"));
        assertFalse(conf.contains("AllowedIPs = 0.0.0.0/0"));
    }

    @Test
    void transferConfIncludesDualStackAddressesAndAllowedIps() {
        WireGuardProviderControlService service = service(Mockito.mock(ScriptRunner.class));
        WireGuardProviderProfile profile = profile();
        profile.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        profile.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        profile.setCustomAllowedIps(List.of());
        String conf = service.renderTransferConf(profile);
        assertTrue(conf.contains("Address = 10.99.0.2/32, fd00::2/128\n"), conf);
        assertTrue(conf.contains("AllowedIPs = 0.0.0.0/0, ::/0\n"), conf);
        assertFalse(conf.contains("DNS"));
        assertFalse(conf.contains("MTU"));
    }

    @Test
    void helperFailureMessageDoesNotLeakKeysAndTransferRemoved() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "up", "5", "7", "1420")).thenReturn(4);
        WireGuardProviderControlService service = service(scriptRunner);
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.up(profile(), 7, 1420));
        assertTrue(exception.getMessage().contains("exit code 4"));
        assertFalse(exception.getMessage().contains(PRIVATE_KEY));
        assertFalse(exception.getMessage().contains(PSK));
        assertFalse(Files.exists(tempDir.resolve("eblocker-wireguard-provider-5.conf")));
    }

    @Test
    void syncConfUsesIdOnlyAndCleansTransferFile() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "syncconf", "5")).thenReturn(0);
        service(scriptRunner).syncConf(profile());
        Mockito.verify(scriptRunner).runScript(COMMAND, "syncconf", "5");
        assertFalse(Files.exists(tempDir.resolve("eblocker-wireguard-provider-5.conf")));
    }

    @Test
    void genkeyReadsKeypairFromTransferFileAndDeletesIt() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.any(String[].class)))
                .thenAnswer(invocation -> {
                    Object[] all = invocation.getArguments();
                    assertEquals("genkey", all[1]);
                    Path file = Path.of((String) all[2]);
                    assertTrue(Files.exists(file));
                    Files.writeString(file, PRIVATE_KEY + "\n" + PUBLIC_KEY + "\n", StandardCharsets.US_ASCII);
                    return 0;
                });
        WireGuardProviderControlService.Keypair keypair = service(scriptRunner).deriveOrGenerateKeypair(null);
        assertEquals(PRIVATE_KEY, keypair.getPrivateKey());
        assertEquals(PUBLIC_KEY, keypair.getPublicKey());
        try (var files = Files.list(tempDir)) {
            assertEquals(0, files.count(), "key transfer file must be deleted");
        }
    }

    @Test
    void statusParsesSecretFreeTelemetry() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess process = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "status-json")).thenReturn(process);
        Mockito.when(process.waitFor()).thenReturn(0);
        Mockito.when(process.pollStdout()).thenReturn(
                "{\"iface\":\"wg1\",\"wg\":\"up\",\"peers\":1,\"error\":\"\","
                        + "\"moduleAvailable\":true,\"toolsAvailable\":true,"
                        + "\"peerTelemetry\":[{\"publicKey\":\"" + PEER_KEY + "\","
                        + "\"latestHandshakeEpochSeconds\":1725000000,\"rxBytes\":1234,\"txBytes\":5678}]}",
                null);
        WireGuardProviderRuntimeStatus status = service(scriptRunner).getStatus();
        assertTrue(status.isUp());
        assertEquals("wg1", status.getIface());
        assertEquals(1, status.getPeers());
        assertEquals(1725000000L, status.latestHandshakeEpochSeconds());
        assertEquals(1234L, status.totalRxBytes());
        assertEquals(5678L, status.totalTxBytes());
        assertEquals(PEER_KEY, status.getPeerTelemetry().get(0).getPublicKey());
    }
}
