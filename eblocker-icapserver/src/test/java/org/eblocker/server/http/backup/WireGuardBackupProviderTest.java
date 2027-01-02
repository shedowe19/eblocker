package org.eblocker.server.http.backup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.WireGuardProviderService;
import org.eblocker.server.http.service.WireGuardServerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardBackupProviderTest extends BackupProviderTestBase {
    private static final String SERVER_PRIVATE_KEY = "SERVERPRIVATEKEYAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String SERVER_PUBLIC_KEY = "SERVERPUBLICKEYAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PEER_PRIVATE_KEY = "PEERPRIVATEKEYAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PEER_PUBLIC_KEY = "PEERPUBLICKEYAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PEER_PRESHARED_KEY = "PEERPRESHAREDKEYAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PROVIDER_PRIVATE_KEY = "PROVIDERPRIVATEKEYAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PROVIDER_PUBLIC_KEY = "PROVIDERPUBLICKEYAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PROVIDER_PEER_KEY = "PROVIDERPEERKEYAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PROVIDER_PEER_PSK = "PROVIDERPEERPSKAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String ULA = "fd12:3456:789a:1::/64";

    private WireGuardServerService serverService;
    private WireGuardProviderService providerService;
    private DeviceService deviceService;
    private WireGuardBackupProvider provider;
    private WireGuardBackupProvider providerNoPassword;

    @BeforeEach
    void setUp() throws Exception {
        serverService = Mockito.mock(WireGuardServerService.class);
        providerService = Mockito.mock(WireGuardProviderService.class);
        deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDevices(false)).thenReturn(List.of(device("dev-1", false, null)));
        Mockito.when(serverService.exportBackupState()).thenReturn(serverBackup());
        Mockito.when(providerService.exportBackupState()).thenReturn(providerBackup());
        provider = new WireGuardBackupProvider(serverService, providerService, deviceService,
                createCryptoService("backup-password"));
        providerNoPassword = new WireGuardBackupProvider(serverService, providerService, deviceService, null);
    }

    @Test
    void exportEncryptsAllSecretsAndImportRestoresThem() throws Exception {
        byte[] archive = exportBackup(provider);
        Map<String, byte[]> entries = readEntries(archive);
        assertEquals(1, entries.size());
        assertTrue(entries.containsKey(WireGuardBackupProvider.WIREGUARD_ENTRY));
        String raw = new String(entries.get(WireGuardBackupProvider.WIREGUARD_ENTRY), StandardCharsets.UTF_8);
        for (String secret : List.of(SERVER_PRIVATE_KEY, PEER_PRIVATE_KEY, PEER_PRESHARED_KEY,
                PROVIDER_PRIVATE_KEY, PROVIDER_PEER_PSK)) {
            assertFalse(raw.contains(secret), "Archive entry must not contain plaintext secret " + secret);
        }
        JsonNode root = new ObjectMapper().readTree(entries.get(WireGuardBackupProvider.WIREGUARD_ENTRY));
        assertEquals(WireGuardBackupProvider.BACKUP_FORMAT, root.get("format").asText());
        assertTrue(root.get("server").get("privateKey").isTextual());
        assertNotEquals(SERVER_PRIVATE_KEY, root.get("server").get("privateKey").asText());
        assertTrue(root.get("server").get("peers").get(0).get("privateKey").isTextual());
        assertNotEquals(PEER_PRIVATE_KEY, root.get("server").get("peers").get(0).get("privateKey").asText());
        assertNotEquals(PEER_PRESHARED_KEY,
                root.get("server").get("peers").get(0).get("presharedKey").asText());
        assertNotEquals(PROVIDER_PRIVATE_KEY,
                root.get("provider").get("profiles").get(0).get("privateKey").asText());
        assertNotEquals(PROVIDER_PEER_PSK,
                root.get("provider").get("profiles").get(0).get("peers").get(0).get("presharedKey").asText());
        // Non-secret fields stay readable:
        assertEquals("AUS", root.get("server").get("mode").asText());
        assertEquals(ULA, root.get("server").get("ulaPrefix").asText());
        assertEquals("Work", root.get("provider").get("profiles").get(0).get("name").asText());

        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, createCryptoService("backup-password"));
        verifyBackup(archive, importer);
        assertTrue(importer.getWarnings().isEmpty());
        Mockito.verify(targetServer, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(targetProvider, Mockito.never()).restoreBackupState(Mockito.any());

        importBackup(archive, importer);
        ArgumentCaptor<WireGuardServerBackup> serverCaptor = ArgumentCaptor.forClass(WireGuardServerBackup.class);
        Mockito.verify(targetServer).restoreBackupState(serverCaptor.capture());
        WireGuardServerBackup restoredServer = serverCaptor.getValue();
        assertEquals("AUS", restoredServer.getMode());
        assertEquals(SERVER_PRIVATE_KEY, restoredServer.getPrivateKey());
        assertEquals(SERVER_PUBLIC_KEY, restoredServer.getPublicKey());
        assertEquals(ULA, restoredServer.getUlaPrefix());
        assertEquals(7, restoredServer.getPeerIdSequence());
        assertEquals(WireGuardEndpointType.FIXED_IP, restoredServer.getEndpoint().getType());
        assertEquals("vpn.example.test", restoredServer.getEndpoint().getHost());
        assertEquals(1, restoredServer.getPeers().size());
        WireGuardPeer restoredPeer = restoredServer.getPeers().get(0);
        assertEquals(5, restoredPeer.getId());
        assertEquals("Laptop", restoredPeer.getName());
        assertEquals(PEER_PRIVATE_KEY, restoredPeer.getPrivateKey());
        assertEquals(PEER_PUBLIC_KEY, restoredPeer.getPublicKey());
        assertEquals(PEER_PRESHARED_KEY, restoredPeer.getPresharedKey());
        assertEquals("10.13.13.5/32", restoredPeer.getAllowedIp());
        assertEquals(ULA.replace("::/64", "::5/128"), restoredPeer.getAllowedIp6());
        assertEquals("dev-1", restoredPeer.getDeviceId());
        assertTrue(restoredPeer.isAllowLanAccess());
        assertEquals(WireGuardTunnelMode.LAN_ONLY, restoredPeer.getTunnelMode());

        ArgumentCaptor<WireGuardProviderBackup> providerCaptor = ArgumentCaptor.forClass(WireGuardProviderBackup.class);
        Mockito.verify(targetProvider).restoreBackupState(providerCaptor.capture());
        WireGuardProviderBackup restoredProvider = providerCaptor.getValue();
        assertEquals(3, restoredProvider.getEnabledProfileId());
        assertEquals(3, restoredProvider.getActiveProfileId());
        assertEquals("CONNECTED", restoredProvider.getRuntimeState());
        assertEquals(3, restoredProvider.getProfileIdSequence());
        assertEquals(1, restoredProvider.getProfiles().size());
        WireGuardProviderProfile restoredProfile = restoredProvider.getProfiles().get(0);
        assertEquals(3, restoredProfile.getId());
        assertEquals("Work", restoredProfile.getName());
        assertEquals("Office", restoredProfile.getDescription());
        assertEquals(PROVIDER_PRIVATE_KEY, restoredProfile.getPrivateKey());
        assertEquals(PROVIDER_PUBLIC_KEY, restoredProfile.getPublicKey());
        assertEquals(List.of("10.99.0.2/32", "fd12:3456:789a:1::5/128"), restoredProfile.getAddresses());
        assertEquals(List.of("1.1.1.1"), restoredProfile.getDnsServers());
        assertEquals(WireGuardProviderDnsMode.PROFILE, restoredProfile.getDnsMode());
        assertEquals(1380, restoredProfile.getMtu());
        assertEquals(WireGuardProviderRoutingMode.CUSTOM, restoredProfile.getRoutingMode());
        assertEquals(List.of("10.20.0.0/16"), restoredProfile.getCustomAllowedIps());
        assertTrue(restoredProfile.isKillSwitch());
        assertTrue(restoredProfile.isAcceptDnsLeak());
        assertEquals(Set.of("dev-1"), restoredProfile.getDeviceIds());
        assertEquals(1, restoredProfile.getPeers().size());
        WireGuardProviderPeer restoredProviderPeer = restoredProfile.getPeers().get(0);
        assertEquals(PROVIDER_PEER_KEY, restoredProviderPeer.getPublicKey());
        assertEquals(PROVIDER_PEER_PSK, restoredProviderPeer.getPresharedKey());
        assertEquals("vpn.example.test", restoredProviderPeer.getEndpoint());
        assertEquals(51820, restoredProviderPeer.getPort());
        assertEquals(25, restoredProviderPeer.getPersistentKeepalive());
    }

    @Test
    void importRestoresEmptyServerWithoutKeysOrPeers() throws Exception {
        WireGuardServerBackup emptyServer = new WireGuardServerBackup();
        emptyServer.setMode("AUS");
        emptyServer.setPeers(new ArrayList<>());
        WireGuardProviderBackup emptyProvider = new WireGuardProviderBackup();
        emptyProvider.setProfiles(new ArrayList<>());
        Mockito.when(serverService.exportBackupState()).thenReturn(emptyServer);
        Mockito.when(providerService.exportBackupState()).thenReturn(emptyProvider);
        byte[] archive = exportBackup(provider);

        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, createCryptoService("backup-password"));
        verifyBackup(archive, importer);
        importBackup(archive, importer);
        ArgumentCaptor<WireGuardServerBackup> serverCaptor = ArgumentCaptor.forClass(WireGuardServerBackup.class);
        Mockito.verify(targetServer).restoreBackupState(serverCaptor.capture());
        assertNull(serverCaptor.getValue().getPrivateKey());
        assertNull(serverCaptor.getValue().getEndpoint());
        assertTrue(serverCaptor.getValue().getPeers().isEmpty());
        ArgumentCaptor<WireGuardProviderBackup> providerCaptor = ArgumentCaptor.forClass(WireGuardProviderBackup.class);
        Mockito.verify(targetProvider).restoreBackupState(providerCaptor.capture());
        assertTrue(providerCaptor.getValue().getProfiles().isEmpty());
    }

    @Test
    void exportWithoutEncryptionFailsClosedWithoutWritingSecrets() throws Exception {
        assertThrows(EncryptionUnavailableException.class, () -> exportBackup(providerNoPassword));
        Mockito.verify(serverService, Mockito.never()).exportBackupState();
        Mockito.verify(providerService, Mockito.never()).exportBackupState();
    }

    @Test
    void importWithoutPasswordWarnsAndDoesNotRestore() throws Exception {
        byte[] archive = exportBackup(provider);
        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, null);
        verifyBackup(archive, importer);
        assertEquals(List.of(
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_NOT_IMPORTED),
                new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED)),
                importer.getWarnings());
        Mockito.verifyNoInteractions(targetServer, targetProvider);
        importBackup(archive, importer);
        Mockito.verifyNoInteractions(targetServer, targetProvider);
    }

    @Test
    void importRejectsUnknownEntryFormatAndNeverRestores() throws Exception {
        byte[] archive = exportBackup(provider);
        Map<String, byte[]> entries = readEntries(archive);
        String json = new String(entries.get(WireGuardBackupProvider.WIREGUARD_ENTRY), StandardCharsets.UTF_8);
        assertTrue(json.contains(WireGuardBackupProvider.BACKUP_FORMAT));
        byte[] tampered = json.replace(WireGuardBackupProvider.BACKUP_FORMAT, "classic-wireguard-v6")
                .getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new JarEntry(WireGuardBackupProvider.WIREGUARD_ENTRY));
            jar.write(tampered);
            jar.closeEntry();
        }
        byte[] badArchive = out.toByteArray();
        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, createCryptoService("backup-password"));
        assertThrows(UnsupportedBackupFormatException.class, () -> verifyBackup(badArchive, importer));
        assertThrows(UnsupportedBackupFormatException.class, () -> importBackup(badArchive, importer));
        Mockito.verify(targetServer, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(targetProvider, Mockito.never()).restoreBackupState(Mockito.any());
    }

    @Test
    void importRejectsConflictingServerAndProviderStateBeforeRestore() throws Exception {
        WireGuardBackup backup = new WireGuardBackup();
        backup.setFormat(WireGuardBackupProvider.BACKUP_FORMAT);
        WireGuardServerBackup server = serverBackup();
        server.setMode("FULL");
        backup.setServer(server);
        backup.setProvider(providerBackup());
        byte[] archive = archiveWithBackup(backup);
        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, createCryptoService("backup-password"));
        assertThrows(CorruptedBackupException.class, () -> verifyBackup(archive, importer));
        assertThrows(CorruptedBackupException.class, () -> importBackup(archive, importer));
        Mockito.verify(targetServer, Mockito.never()).restoreBackupState(Mockito.any());
        Mockito.verify(targetProvider, Mockito.never()).restoreBackupState(Mockito.any());
    }

    @Test
    void importRejectsProviderDeviceAssignedToTorVpnOrMissingDevice() throws Exception {
        WireGuardServerBackup server = serverBackup();
        server.setMode("AUS");
        server.getPeers().get(0).setDeviceId(null);
        WireGuardProviderBackup providerBackup = providerBackup();
        String usersTor = usersEntry(device("dev-1", true, null));
        String usersVpn = usersEntry(device("dev-1", false, 4));
        String usersMissing = usersEntry(device("other", false, null));
        byte[] archive = archiveWithBackup(backup(server, providerBackup));

        for (String usersJson : List.of(usersTor, usersVpn, usersMissing)) {
            WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
            WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
            WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                    deviceService, createCryptoService("backup-password"));
            importer.setArchiveEntries(Map.of(
                    UsersBackupProvider.USERS_ENTRY, usersJson.getBytes(StandardCharsets.UTF_8)));
            assertThrows(CorruptedBackupException.class, () -> verifyBackup(archive, importer));
            assertThrows(CorruptedBackupException.class, () -> importBackup(archive, importer));
            Mockito.verify(targetProvider, Mockito.never()).restoreBackupState(Mockito.any());
        }
    }

    @Test
    void importAcceptsProviderDevicePresentInArchivedUsers() throws Exception {
        WireGuardServerBackup server = serverBackup();
        server.setMode("AUS");
        server.getPeers().get(0).setDeviceId(null);
        WireGuardProviderBackup providerBackup = providerBackup();
        byte[] archive = archiveWithBackup(backup(server, providerBackup));
        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, createCryptoService("backup-password"));
        importer.setArchiveEntries(Map.of(UsersBackupProvider.USERS_ENTRY,
                usersEntry(device("dev-1", false, null)).getBytes(StandardCharsets.UTF_8)));
        verifyBackup(archive, importer);
        importBackup(archive, importer);
        Mockito.verify(targetServer).restoreBackupState(Mockito.any());
        Mockito.verify(targetProvider).restoreBackupState(Mockito.any());
    }

    @Test
    void importWithoutWireGuardEntryForOlderV7ArchiveIsNoOp() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new JarEntry("eblocker-config/network.json"));
            jar.write("{}".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        // Simulate the WireGuard provider consuming the stream positioned at the end of older entries.
        byte[] archive = out.toByteArray();
        WireGuardServerService targetServer = Mockito.mock(WireGuardServerService.class);
        WireGuardProviderService targetProvider = Mockito.mock(WireGuardProviderService.class);
        WireGuardBackupProvider importer = new WireGuardBackupProvider(targetServer, targetProvider,
                deviceService, createCryptoService("backup-password"));
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            // consume the existing entry like earlier providers would
            in.getNextJarEntry();
            in.readAllBytes();
            importer.verifyConfiguration(in, 42);
            importer.importConfiguration(in, 42);
        }
        assertTrue(importer.getWarnings().isEmpty());
        Mockito.verifyNoInteractions(targetServer, targetProvider);
    }

    private WireGuardServerBackup serverBackup() {
        WireGuardServerBackup backup = new WireGuardServerBackup();
        backup.setMode("AUS");
        backup.setEndpoint(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "vpn.example.test"));
        backup.setPrivateKey(SERVER_PRIVATE_KEY);
        backup.setPublicKey(SERVER_PUBLIC_KEY);
        backup.setUlaPrefix(ULA);
        backup.setPeerIdSequence(7);
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(5);
        peer.setName("Laptop");
        peer.setPrivateKey(PEER_PRIVATE_KEY);
        peer.setPublicKey(PEER_PUBLIC_KEY);
        peer.setPresharedKey(PEER_PRESHARED_KEY);
        peer.setAllowedIp("10.13.13.5/32");
        peer.setAllowedIp6("fd12:3456:789a:1::5/128");
        peer.setDeviceId("dev-1");
        peer.setAllowLanAccess(true);
        peer.setTunnelMode(WireGuardTunnelMode.LAN_ONLY);
        peer.setCustomAllowedIps(new ArrayList<>());
        backup.setPeers(new ArrayList<>(List.of(peer)));
        return backup;
    }

    private WireGuardProviderBackup providerBackup() {
        WireGuardProviderBackup backup = new WireGuardProviderBackup();
        backup.setEnabledProfileId(3);
        backup.setActiveProfileId(3);
        backup.setRuntimeState("CONNECTED");
        backup.setProfileIdSequence(3);
        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setId(3);
        profile.setName("Work");
        profile.setDescription("Office");
        profile.setEnabled(true);
        profile.setPrivateKey(PROVIDER_PRIVATE_KEY);
        profile.setPublicKey(PROVIDER_PUBLIC_KEY);
        profile.setAddresses(new ArrayList<>(List.of("10.99.0.2/32", "fd12:3456:789a:1::5/128")));
        profile.setDnsServers(new ArrayList<>(List.of("1.1.1.1")));
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setMtu(1380);
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(new ArrayList<>(List.of("10.20.0.0/16")));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(true);
        profile.setDeviceIds(new LinkedHashSet<>(Set.of("dev-1")));
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PROVIDER_PEER_KEY);
        peer.setPresharedKey(PROVIDER_PEER_PSK);
        peer.setEndpoint("vpn.example.test");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        profile.setPeers(new ArrayList<>(List.of(peer)));
        backup.setProfiles(new ArrayList<>(List.of(profile)));
        return backup;
    }

    private WireGuardBackup backup(WireGuardServerBackup server, WireGuardProviderBackup providerBackup) {
        WireGuardBackup backup = new WireGuardBackup();
        backup.setFormat(WireGuardBackupProvider.BACKUP_FORMAT);
        backup.setServer(server);
        backup.setProvider(providerBackup);
        return backup;
    }

    private byte[] archiveWithBackup(WireGuardBackup backup) throws IOException {
        WireGuardBackupProvider exporter = new WireGuardBackupProvider(serverService, providerService,
                deviceService, createCryptoService("backup-password"));
        Mockito.when(serverService.exportBackupState()).thenReturn(backup.getServer());
        Mockito.when(providerService.exportBackupState()).thenReturn(backup.getProvider());
        return exportBackup(exporter);
    }

    private Device device(String id, boolean tor, Integer vpnProfileId) {
        Device device = new Device();
        device.setId(id);
        device.setName(id);
        device.setRouteThroughTor(tor);
        device.setUseVPNProfileID(vpnProfileId);
        return device;
    }

    private String usersEntry(Device device) {
        String vpn = device.getUseVPNProfileID() == null ? "null" : device.getUseVPNProfileID().toString();
        return "{\"devices\":[{\"id\":\"" + device.getId() + "\",\"name\":\"" + device.getName()
                + "\",\"routeThroughTor\":" + device.isRoutedThroughTor()
                + ",\"useVPNProfileID\":" + vpn + "}]}";
    }

    private Map<String, byte[]> readEntries(byte[] archive) throws IOException {
        Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(archive))) {
            JarEntry entry;
            while ((entry = in.getNextJarEntry()) != null) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
