/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.service;

import com.google.common.collect.Sets;
import org.eblocker.server.common.exceptions.DhcpDiscoveryException;
import org.eblocker.server.common.network.unix.DhcpDiscoveryService;
import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class DhcpDiscoveryServiceTest {

    private static final String INTERFACE_NAME = "eth5";
    private static final String DISCOVERY_COMMAND = "test_discovery";
    private static final int TIMEOUT = 23;

    private DeviceService deviceService;
    private ScriptRunner scriptRunner;
    private DhcpDiscoveryService service;

    @BeforeEach
    public void setUp() {
        deviceService = Mockito.mock(DeviceService.class);
        scriptRunner = Mockito.mock(ScriptRunner.class);
        service = new DhcpDiscoveryService(INTERFACE_NAME, DISCOVERY_COMMAND, TIMEOUT, deviceService, scriptRunner);
    }

    @Test
    public void testDiscovery() throws DhcpDiscoveryException, IOException {
        LoggingProcess process = Mockito.mock(LoggingProcess.class);
        Mockito.when(process.pollStdout()).thenReturn(
                "...",
                "offer from 10.10.10.10: 10.10.10.101 / 255.255.255.0",
                "offer from 10.10.10.100: 10.10.10.234 / 255.255.252.0",
                "...",
                null
        );

        ArgumentCaptor<String[]> captor = ArgumentCaptor.forClass(String[].class);
        Mockito.when(scriptRunner.startScript(Mockito.eq(DISCOVERY_COMMAND), captor.capture())).thenReturn(process);

        Set<String> dhcpServers = service.getDhcpServers();

        // check arguments
        String[] scriptArgs = captor.getValue();
        Assertions.assertEquals(3, scriptArgs.length);
        Assertions.assertEquals("-w " + TIMEOUT, scriptArgs[0]);
        Assertions.assertTrue(scriptArgs[1].matches("-h [0-9a-f]{12}"));
        Assertions.assertEquals(INTERFACE_NAME, scriptArgs[2]);

        Mockito.verify(deviceService).getDeviceById(Mockito.anyString());

        // check found dhcp servers
        Assertions.assertEquals(2, dhcpServers.size());
        Assertions.assertEquals(Sets.newHashSet("10.10.10.10", "10.10.10.100"), dhcpServers);
    }

    @Test
    public void testDiscoveryProcessException() throws DhcpDiscoveryException, IOException {
        assertThrows(DhcpDiscoveryException.class, () -> {
            Mockito.when(scriptRunner.startScript(Mockito.eq(DISCOVERY_COMMAND), Mockito.any(String[].class))).thenThrow(IOException.class);

            service.getDhcpServers();
        });
    }

    @Test
    public void testDiscoveryError() throws DhcpDiscoveryException, IOException, InterruptedException {
        assertThrows(DhcpDiscoveryException.class, () -> {
            LoggingProcess process = Mockito.mock(LoggingProcess.class);
            Mockito.when(process.waitFor()).thenReturn(1);
            Mockito.when(scriptRunner.startScript(Mockito.eq(DISCOVERY_COMMAND), Mockito.any(String[].class))).thenReturn(process);

            service.getDhcpServers();
        });
    }

}
