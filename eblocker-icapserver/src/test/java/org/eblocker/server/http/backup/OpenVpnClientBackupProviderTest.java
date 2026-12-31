/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.backup;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Charsets;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.TestDeviceFactory;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.openvpn.KeepAliveMode;
import org.eblocker.server.common.data.openvpn.OpenVpnProfile;
import org.eblocker.server.common.data.openvpn.VpnLoginCredentials;
import org.eblocker.server.common.openvpn.OpenVpnProfileFiles;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.configuration.OpenVpnConfiguration;
import org.eblocker.server.common.openvpn.configuration.SimpleOption;
import org.eblocker.server.common.util.FileUtils;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class OpenVpnClientBackupProviderTest extends BackupProviderTestBase {
    private OpenVpnClientBackupProvider provider;
    private OpenVpnClientBackupProvider providerNoPassword;
    private OpenVpnService openVpnService;
    private OpenVpnProfile openVpnProfile;
    private OpenVpnProfile newProfile;
    private OpenVpnProfileFiles profileFiles;
    private OpenVpnConfiguration openVpnConfiguration;
    private VpnLoginCredentials credentials;
    private DeviceService deviceService;
    private Device device;
    private static final String deviceMAC = "0123456789ab";
    private static final String deviceId = "device:" + deviceMAC;
    private static final String username = "TestUser";
    private static final String password = "TestPassword";
    private static final int profileId = 23;
    private static final String privateKey = "private key";
    private static final String sourceConfig = "client\nremote legacy.example 1194\n<ca>SOURCE_CONFIG_SECRET</ca>";
    private static final String inlineContent = "INLINE_PROFILE_SECRET";
    private static final String sourceConfigSecret = "SOURCE_CONFIG_SECRET";
    private static final String inlineContentSecret = "INLINE_PROFILE_SECRET";
    private static final int nextProfileId = 42;
    private Path openVpnDir;

    @BeforeEach
    void setUp() throws IOException {
        openVpnDir = Files.createTempDirectory("OpenVpnClientBackupProviderTest");
        profileFiles = new OpenVpnProfileFiles(openVpnDir.toString(), new ObjectMapper());
        setUpOpenVpnService();
        setUpDeviceService();
        provider = new OpenVpnClientBackupProvider(openVpnService, profileFiles, deviceService, createCryptoService("top secret!!!"));
        providerNoPassword = new OpenVpnClientBackupProvider(openVpnService, profileFiles, deviceService, null);
    }

    @AfterEach
    void tearDown() throws IOException {
        FileUtils.deleteDirectory(openVpnDir);
    }

    private void setUpOpenVpnService() throws IOException {
        openVpnService = Mockito.mock(OpenVpnService.class);
        openVpnProfile = new OpenVpnProfile(profileId, "Affordable VPN Services Inc.");
        newProfile = new OpenVpnProfile(nextProfileId, null);
        credentials = new VpnLoginCredentials();
        credentials.setUsername(username);
        credentials.setPassword(password);
        openVpnProfile.setLoginCredentials(credentials);
        openVpnConfiguration = new OpenVpnConfiguration();
        openVpnConfiguration.setSourceConfig(sourceConfig);
        openVpnConfiguration.setUserOptions(List.of(
                new SimpleOption(1, "remote", new String[]{"affordable-vpns.com", "1194"}),
                new SimpleOption(2, "key", new String[]{"private.key"})
        ));
        Map<String, String> inlineContent = new HashMap<>();
        inlineContent.put("key", inlineContentSecret);
        profileFiles.createProfileDirectory(profileId);
        profileFiles.writeConfigOptionFile(profileId, "key", privateKey.getBytes(Charsets.UTF_8));
        openVpnConfiguration.setInlinedContentByName(inlineContent);
        Mockito.when(openVpnService.getVpnProfiles()).thenReturn(List.of(openVpnProfile));
        Mockito.when(openVpnService.getOpenVpnProfileById(profileId)).thenReturn(openVpnProfile);
        Mockito.when(openVpnService.getProfileClientConfig(profileId)).thenReturn(openVpnConfiguration);
        Mockito.when(openVpnService.saveProfile(Mockito.argThat((profile) -> profile.getId() == null))).thenReturn(newProfile);
    }

    private void setUpDeviceService() {
        deviceService = Mockito.mock(DeviceService.class);
        TestDeviceFactory tdf = new TestDeviceFactory(deviceService);
        tdf.addDevice(deviceMAC, "192.168.0.23", true);
        tdf.commit();
        device = tdf.getDevice(deviceId);
        device.setUseVPNProfileID(profileId);
        device.setUseAnonymizationService(true);
    }
    @Test
    void credentialsAreEncrypted() throws IOException {
        byte[] backup = exportBackup(provider);
        JarInputStream jarInputStream = new JarInputStream(new ByteArrayInputStream(backup));
        jarInputStream.getNextEntry();
        String rawJson = new String(jarInputStream.readAllBytes(), Charsets.UTF_8);
        assertTrue(rawJson.contains(username));
        assertFalse(rawJson.contains(password));
    }

    @Test
    void configurationAndInlineContentAreEncryptedButRoundTrip() throws IOException {
        byte[] backup = exportBackup(provider);
        String rawJson = readEntry(backup);
        assertTrue(rawJson.contains(username));
        assertTrue(rawJson.contains("\"configuration\":\""));
        assertFalse(rawJson.contains("\"sourceConfig\""));
        assertFalse(rawJson.contains("\"inlinedContentByName\""));
        assertFalse(rawJson.contains(sourceConfigSecret));
        assertFalse(rawJson.contains(inlineContentSecret));
        assertFalse(rawJson.contains(privateKey));

        OpenVpnClientBackupProvider decryptingProvider = new OpenVpnClientBackupProvider(
                openVpnService, profileFiles, deviceService, createCryptoService("top secret!!!"));
        List<OpenVpnClientBackup> backups = readBackups(backup, decryptingProvider);
        OpenVpnConfiguration restoredConfiguration = backups.get(0).getConfiguration();
        assertNotNull(restoredConfiguration);
        assertEquals(sourceConfig, restoredConfiguration.getSourceConfig());
        assertEquals(inlineContentSecret, restoredConfiguration.getInlinedContentByName().get("key"));
        assertEquals(2, restoredConfiguration.getUserOptions().size());
        assertEquals(password, backups.get(0).getProfile().getLoginCredentials().getPassword());
        assertArrayEquals(privateKey.getBytes(Charsets.UTF_8), backups.get(0).getExternalFiles().get(0).getContent());
    }

    @Test
    void legacyPlaintextConfigurationRemainsImportable() throws IOException {
        OpenVpnClientBackup legacyBackup = new OpenVpnClientBackup();
        OpenVpnProfile legacyProfile = new OpenVpnProfile(profileId, "Legacy VPN");
        legacyProfile.setLoginCredentials(null);
        legacyBackup.setProfile(legacyProfile);
        OpenVpnConfiguration legacyConfiguration = new OpenVpnConfiguration();
        legacyConfiguration.setSourceConfig(sourceConfig);
        legacyConfiguration.setUserOptions(List.of(
                new SimpleOption(1, "remote", new String[]{"legacy.example", "1194"})));
        Map<String, String> legacyInlineContent = new HashMap<>();
        legacyInlineContent.put("ca", inlineContentSecret);
        legacyConfiguration.setInlinedContentByName(legacyInlineContent);
        legacyBackup.setConfiguration(legacyConfiguration);
        legacyBackup.setExternalFiles(List.of());
        legacyBackup.setDeviceIds(List.of());
        // Serializing without the JsonEncryptionModule produces the pre-fix plaintext configuration object.
        byte[] legacyEntry = new BackupSerializer(null).objectMapper.writeValueAsBytes(List.of(legacyBackup));
        String legacyJson = new String(legacyEntry, Charsets.UTF_8);
        assertTrue(legacyJson.contains("\"sourceConfig\":\"client"));
        assertTrue(legacyJson.contains("\"inlinedContentByName\":{"));
        assertTrue(legacyJson.contains(sourceConfigSecret));
        assertTrue(legacyJson.contains(inlineContentSecret));

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (JarOutputStream jarOutputStream = new JarOutputStream(outputStream)) {
            BackupProvider.writeNextEntry(jarOutputStream, OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY, legacyEntry);
        }

        importBackup(outputStream.toByteArray(), provider);
        assertTrue(provider.getWarnings().isEmpty());
        Mockito.verify(openVpnService).setProfileClientConfig(nextProfileId, sourceConfig);
    }

    @Test
    void wrongPasswordFailsSafelyWithoutLeakingSecrets() throws IOException {
        byte[] backup = exportBackup(provider);
        OpenVpnClientBackupProvider wrongPasswordProvider = new OpenVpnClientBackupProvider(
                openVpnService, profileFiles, deviceService, createCryptoService("wrong password"));
        IOException exception = assertThrows(IOException.class, () -> importBackup(backup, wrongPasswordProvider));
        String message = String.valueOf(exception.getMessage());
        assertFalse(message.contains(sourceConfigSecret));
        assertFalse(message.contains(inlineContentSecret));
        assertFalse(message.contains(privateKey));
        assertFalse(message.contains(password));
        Mockito.verify(openVpnService, Mockito.never()).setProfileClientConfig(Mockito.anyInt(), Mockito.anyString());
    }

    @Test
    void exportRequiresEncryption() {
        assertThrows(EncryptionUnavailableException.class, () -> exportBackup(providerNoPassword));
    }

    @Test
    public void noPasswordForImport() throws Exception {
        byte[] backup = exportBackup(provider);
        importBackup(backup, providerNoPassword);
        assertEquals(List.of(new BackupWarning(BackupWarning.Id.NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED)), providerNoPassword.getWarnings());
        Mockito.verify(openVpnService, Mockito.never()).setProfileClientConfig(Mockito.anyInt(), Mockito.anyString());
    }

    @Test
    public void importFailure() throws Exception {
        byte[] backup = exportBackup(provider);
        Mockito.doThrow(new IOException("Could not save profile")).when(openVpnService).saveProfile(Mockito.any());
        importBackup(backup, provider);
        List<BackupWarning> warnings = provider.getWarnings();
        assertEquals(1, warnings.size());
        assertEquals(BackupWarning.Id.ITEM_NOT_IMPORTED, warnings.get(0).getId());
    }

    @Test
    public void deviceMapping() throws Exception {
        byte[] backup = exportBackup(provider);
        importBackup(backup, provider);
        Mockito.verify(deviceService).updateDevice(Mockito.argThat((device) -> device.getUseVPNProfileID() == nextProfileId && device.getId().equals(deviceId)));
    }

    @Test
    public void remotePingProfileRestoresConfigurationBeforeProfile() throws Exception {
        openVpnProfile.setKeepAliveMode(KeepAliveMode.OPENVPN_REMOTE);
        byte[] backup = exportBackup(provider);

        importBackup(backup, provider);

        InOrder restoreOrder = Mockito.inOrder(openVpnService);
        restoreOrder.verify(openVpnService).setProfileClientConfig(nextProfileId, openVpnConfiguration.getSourceConfig());
        restoreOrder.verify(openVpnService).saveProfile(Mockito.argThat(profile ->
                profile.getId() == nextProfileId && profile.getKeepAliveMode() == KeepAliveMode.OPENVPN_REMOTE));
        assertTrue(provider.getWarnings().isEmpty());
    }

    @Test
    public void testExportVerifyImport() throws IOException {
        exportVerifyImport(provider);
    }

    private String readEntry(byte[] backup) throws IOException {
        JarInputStream jarInputStream = new JarInputStream(new ByteArrayInputStream(backup));
        jarInputStream.getNextEntry();
        return new String(jarInputStream.readAllBytes(), Charsets.UTF_8);
    }

    private List<OpenVpnClientBackup> readBackups(byte[] backup, OpenVpnClientBackupProvider reader) throws IOException {
        JarInputStream jarInputStream = new JarInputStream(new ByteArrayInputStream(backup));
        jarInputStream.getNextEntry();
        return reader.objectMapper.readValue(jarInputStream, new TypeReference<List<OpenVpnClientBackup>>() {});
    }
}