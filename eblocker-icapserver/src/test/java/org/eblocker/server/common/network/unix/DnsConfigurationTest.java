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
package org.eblocker.server.common.network.unix;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class DnsConfigurationTest {
    DnsConfiguration dnsConfiguration;

    @BeforeEach
    public void setUp() throws Exception {
        String resolvConfPath = ClassLoader.getSystemResource("test-data/resolv.conf").toURI().getPath();
        dnsConfiguration = new DnsConfiguration(resolvConfPath, null);
    }

    @AfterEach
    public void tearDown() throws Exception {
    }

    @Test
    public void testRead() throws IOException {
        List<String> result = dnsConfiguration.getNameserverAddresses();
        assertEquals(2, result.size());
        assertEquals("192.168.3.20", result.get(0));
        assertEquals("192.168.3.1", result.get(1));
    }

    @Test
    public void testWrite() throws IOException {
        File tempFile = File.createTempFile("DnsConfigurationTest", "-resolv.conf");
        tempFile.deleteOnExit();

        DnsConfiguration output = new DnsConfiguration(null, tempFile.getAbsolutePath());
        output.setNameserverAddresses(Arrays.asList("192.168.1.23", "192.168.1.42"));

        DnsConfiguration input = new DnsConfiguration(tempFile.getAbsolutePath(), null);
        List<String> result = input.getNameserverAddresses();
        assertEquals(2, result.size());
        assertEquals("192.168.1.23", result.get(0));
        assertEquals("192.168.1.42", result.get(1));
    }

    @Test
    public void testWriteSetsReadablePermissions() throws IOException {
        Path tempFile = Files.createTempFile("DnsConfigurationTest", "-resolv-perms.conf");
        tempFile.toFile().deleteOnExit();
        assumeTrue(Files.getFileStore(tempFile).supportsFileAttributeView("posix"),
                "POSIX permissions not supported");
        Files.setPosixFilePermissions(tempFile, PosixFilePermissions.fromString("rw-------"));

        DnsConfiguration output = new DnsConfiguration(null, tempFile.toString());
        output.setNameserverAddresses(Arrays.asList("127.0.0.1"));

        assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(tempFile)));
    }
}
