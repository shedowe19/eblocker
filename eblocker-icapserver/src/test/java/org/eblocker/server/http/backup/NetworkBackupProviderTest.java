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

import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkBackupProviderTest extends BackupProviderTestBase {
    private NetworkBackupProvider provider;
    private NetworkServices networkServices;
    private NetworkStateMachine networkStateMachine;
    private NetworkConfiguration networkConfiguration;

    @BeforeEach
    void setUp() {
        networkServices = Mockito.mock(NetworkServices.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        networkConfiguration = new NetworkConfiguration();
        networkConfiguration.setIpAddress("192.168.0.2");
        networkConfiguration.setRouterAdvertisementsEnabled(true);
        networkConfiguration.setPrivacyExtensionsEnabled(false);
        Mockito.when(networkServices.getCurrentNetworkConfiguration()).thenReturn(networkConfiguration);
        provider = new NetworkBackupProvider(networkServices, networkStateMachine);
    }

    @Test
    void roundTripRestoresNetworkConfigurationOnImportButNotOnVerify() throws IOException {
        byte[] exported = exportBackup(provider);
        String json = readNetworkEntry(exported);
        assertTrue(json.contains("\"privacyExtensionsEnabled\":false"), json);
        assertTrue(json.contains("\"routerAdvertisementsEnabled\":true"), json);

        verifyBackup(exported, provider);
        Mockito.verifyNoInteractions(networkStateMachine);

        importBackup(exported, provider);
        ArgumentCaptor<NetworkConfiguration> captor = ArgumentCaptor.forClass(NetworkConfiguration.class);
        Mockito.verify(networkStateMachine).updateConfiguration(captor.capture());
        assertEquals("192.168.0.2", captor.getValue().getIpAddress());
        assertEquals(Boolean.TRUE, captor.getValue().getRouterAdvertisementsEnabled());
        assertEquals(Boolean.FALSE, captor.getValue().getPrivacyExtensionsEnabled());
    }

    @Test
    void exportVerifyImport() throws IOException {
        exportVerifyImport(provider);
        Mockito.verify(networkStateMachine).updateConfiguration(networkConfiguration);
    }

    @Test
    void importFromBeforePrivacyExtensionsPreservesExplicitRouterOff() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(bytes)) {
            jar.putNextEntry(new JarEntry(NetworkBackupProvider.NETWORK_ENTRY));
            jar.write("{\"routerAdvertisementsEnabled\":false}".getBytes(StandardCharsets.UTF_8));
        }
        importBackup(bytes.toByteArray(), provider);
        ArgumentCaptor<NetworkConfiguration> captor = ArgumentCaptor.forClass(NetworkConfiguration.class);
        Mockito.verify(networkStateMachine).updateConfiguration(captor.capture());
        assertEquals(Boolean.FALSE, captor.getValue().getRouterAdvertisementsEnabled());
        assertNull(captor.getValue().getPrivacyExtensionsEnabled());
    }

    @Test
    void oldBackupWithoutRouterAdvertisementsKeepsFieldNull() throws IOException {
        NetworkConfiguration legacy = new NetworkConfiguration();
        legacy.setIpAddress("192.168.0.3");
        Mockito.when(networkServices.getCurrentNetworkConfiguration()).thenReturn(legacy);
        byte[] exported = exportBackup(new NetworkBackupProvider(networkServices, networkStateMachine));
        String json = readNetworkEntry(exported);
        assertTrue(!json.contains("routerAdvertisementsEnabled") || json.contains("\"routerAdvertisementsEnabled\":null"), json);
    }

    private String readNetworkEntry(byte[] archive) throws IOException {
        try (JarInputStream input = new JarInputStream(new ByteArrayInputStream(archive))) {
            input.getNextJarEntry();
            assertNotNull(input);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
