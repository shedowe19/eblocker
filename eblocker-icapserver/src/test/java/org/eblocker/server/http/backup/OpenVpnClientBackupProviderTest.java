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
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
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
    private OpenVpnProfile secondProfile;
    private OpenVpnProfileFiles profileFiles;
    private OpenVpnConfiguration openVpnConfiguration;
    private OpenVpnConfiguration secondConfiguration;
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
    private static final int secondProfileId = 24;
    private static final String secondPassword = "SecondPassword";
    private static final String secondPrivateKey = "second private key";
    private static final String secondSourceConfigSecret = "SECOND_SOURCE_CONFIG_SECRET";
    private static final String secondSourceConfig = "client\nremote second.example 1194\n<ca>" + secondSourceConfigSecret + "</ca>";
    private static final String secondInlineContentSecret = "SECOND_INLINE_PROFILE_SECRET";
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

    private void addSecondVpnProfile() throws IOException {
        secondProfile = new OpenVpnProfile(secondProfileId, "Second VPN");
        VpnLoginCredentials secondCredentials = new VpnLoginCredentials();
        secondCredentials.setUsername("SecondUser");
        secondCredentials.setPassword(secondPassword);
        secondProfile.setLoginCredentials(secondCredentials);
        secondConfiguration = new OpenVpnConfiguration();
        secondConfiguration.setSourceConfig(secondSourceConfig);
        secondConfiguration.setUserOptions(List.of(
                new SimpleOption(3, "remote", new String[]{"second.example", "1194"}),
                new SimpleOption(4, "cipher", new String[]{"AES-256-GCM"})
        ));
        Map<String, String> secondInlineContent = new HashMap<>();
        secondInlineContent.put("ca", secondInlineContentSecret);
        secondConfiguration.setInlinedContentByName(secondInlineContent);
        profileFiles.createProfileDirectory(secondProfileId);
        profileFiles.writeConfigOptionFile(secondProfileId, "ca", secondPrivateKey.getBytes(Charsets.UTF_8));
        Mockito.when(openVpnService.getVpnProfiles()).thenReturn(List.of(openVpnProfile, secondProfile));
        Mockito.when(openVpnService.getOpenVpnProfileById(secondProfileId)).thenReturn(secondProfile);
        Mockito.when(openVpnService.getProfileClientConfig(secondProfileId)).thenReturn(secondConfiguration);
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
    void multipleProfilesAreAllEncryptedAndRestore() throws IOException {
        addSecondVpnProfile();
        byte[] backup = exportBackup(provider);
        String rawJson = readEntry(backup);
        for (String secret : List.of(
                sourceConfigSecret,
                inlineContentSecret,
                privateKey,
                password,
                secondSourceConfigSecret,
                secondInlineContentSecret,
                secondPrivateKey,
                secondPassword)) {
            assertFalse(rawJson.contains(secret), "Raw archive must not contain plaintext secret " + secret);
        }
        assertFalse(rawJson.contains("\"sourceConfig\""));
        assertFalse(rawJson.contains("\"inlinedContentByName\""));
        assertFalse(rawJson.contains("\"userOptions\""));

        JsonNode backups = new ObjectMapper().readTree(rawJson);
        assertEquals(2, backups.size());
        assertEquals(2, rawJson.split("\"configuration\":\"", -1).length - 1);
        for (JsonNode backupNode : backups) {
            JsonNode configuration = backupNode.get("configuration");
            assertNotNull(configuration);
            assertTrue(configuration.isTextual(), "Every profile configuration must be encrypted");
        }
        assertNotEquals(backups.get(0).get("configuration").asText(), backups.get(1).get("configuration").asText());

        OpenVpnClientBackupProvider decryptingProvider = new OpenVpnClientBackupProvider(
                openVpnService, profileFiles, deviceService, createCryptoService("top secret!!!"));
        List<OpenVpnClientBackup> decoded = readBackups(backup, decryptingProvider);
        assertEquals(2, decoded.size());
        assertConfigurationRestored(decoded.get(0), sourceConfig, inlineContentSecret, "remote", password);
        assertConfigurationRestored(decoded.get(1), secondSourceConfig, secondInlineContentSecret, "remote", secondPassword);
        assertArrayEquals(privateKey.getBytes(Charsets.UTF_8), decoded.get(0).getExternalFiles().get(0).getContent());
        assertArrayEquals(secondPrivateKey.getBytes(Charsets.UTF_8), decoded.get(1).getExternalFiles().get(0).getContent());
        assertEquals("remote", decoded.get(1).getConfiguration().getUserOptions().get(0).getName());
        assertEquals("cipher", decoded.get(1).getConfiguration().getUserOptions().get(1).getName());
        assertArrayEquals(new String[]{"second.example", "1194"},
                ((SimpleOption) decoded.get(1).getConfiguration().getUserOptions().get(0)).getArguments());
    }

    @Test
    void repeatedExportWithSameProviderKeepsEncryption() throws IOException {
        byte[] firstBackup = exportBackup(provider);
        byte[] secondBackup = exportBackup(provider);
        for (byte[] backup : List.of(firstBackup, secondBackup)) {
            String rawJson = readEntry(backup);
            assertTrue(rawJson.contains("\"configuration\":\""));
            assertFalse(rawJson.contains("\"sourceConfig\""));
            assertFalse(rawJson.contains("\"inlinedContentByName\""));
            assertFalse(rawJson.contains("\"userOptions\""));
            assertFalse(rawJson.contains(sourceConfigSecret));
            assertFalse(rawJson.contains(inlineContentSecret));
            assertFalse(rawJson.contains(password));
            assertFalse(rawJson.contains(privateKey));
            JsonNode backups = new ObjectMapper().readTree(rawJson);
            assertEquals(1, backups.size());
            assertTrue(backups.get(0).get("configuration").isTextual());
        }
        OpenVpnClientBackupProvider decryptingProvider = new OpenVpnClientBackupProvider(
                openVpnService, profileFiles, deviceService, createCryptoService("top secret!!!"));
        List<OpenVpnClientBackup> decoded = readBackups(secondBackup, decryptingProvider);
        assertEquals(sourceConfig, decoded.get(0).getConfiguration().getSourceConfig());
        assertEquals(inlineContentSecret, decoded.get(0).getConfiguration().getInlinedContentByName().get("key"));
    }

    @Test
    void wrongPasswordFailsAtConfigurationDecryptionWithoutLeakingSecrets() throws IOException {
        // Omit earlier encrypted fields (password, external files) so decryption reaches configuration first.
        openVpnProfile.setLoginCredentials(null);
        openVpnConfiguration.setInlinedContentByName(new HashMap<>());
        byte[] backup = exportBackup(provider);
        String rawJson = readEntry(backup);
        assertFalse(rawJson.contains("\"password\""));
        assertFalse(rawJson.contains("\"sourceConfig\""));
        assertFalse(rawJson.contains(sourceConfigSecret));
        assertTrue(rawJson.contains("\"configuration\":\""));

        OpenVpnClientBackupProvider wrongPasswordProvider = new OpenVpnClientBackupProvider(
                openVpnService, profileFiles, deviceService, createCryptoService("wrong password"));
        IOException exception = assertThrows(IOException.class, () -> importBackup(backup, wrongPasswordProvider));
        assertTrue(referencesConfiguration(exception),
                "Expected failure while decrypting configuration: " + exception);
        assertNoSecretInThrowable(exception, sourceConfigSecret);
        assertNoSecretInThrowable(exception, inlineContentSecret);
        assertNoSecretInThrowable(exception, privateKey);
        assertNoSecretInThrowable(exception, password);
        Mockito.verify(openVpnService, Mockito.never()).setProfileClientConfig(Mockito.anyInt(), Mockito.anyString());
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

    private static void assertConfigurationRestored(OpenVpnClientBackup backup, String expectedSourceConfig,
                                                   String expectedInlineSecret, String expectedOptionName,
                                                   String expectedPassword) {
        OpenVpnConfiguration configuration = backup.getConfiguration();
        assertNotNull(configuration);
        assertEquals(expectedSourceConfig, configuration.getSourceConfig());
        assertTrue(configuration.getInlinedContentByName().containsValue(expectedInlineSecret));
        assertFalse(configuration.getUserOptions().isEmpty());
        assertTrue(configuration.getUserOptions().get(0) instanceof SimpleOption);
        assertEquals(expectedOptionName, configuration.getUserOptions().get(0).getName());
        assertEquals(expectedPassword, backup.getProfile().getLoginCredentials().getPassword());
    }

    private static boolean referencesConfiguration(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (String.valueOf(current.getMessage()).contains("configuration")) {
                return true;
            }
            if (current instanceof JsonMappingException) {
                for (JsonMappingException.Reference reference : ((JsonMappingException) current).getPath()) {
                    if ("configuration".equals(reference.getFieldName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void assertNoSecretInThrowable(Throwable throwable, String secret) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            String message = String.valueOf(current.getMessage());
            assertFalse(message.contains(secret), "Exception must not leak plaintext: " + message);
        }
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