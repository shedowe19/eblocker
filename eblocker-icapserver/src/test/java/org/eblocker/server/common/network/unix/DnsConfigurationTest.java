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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        assertEquals(3, result.size());
        assertEquals("192.168.3.20", result.get(0));
        assertEquals("192.168.3.1", result.get(1));
        assertEquals("fd00::3681:c4ff:fedc:c5d5", result.get(2));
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
    public void testWriteSupportsIpv6AndFiltersNullOrBlankEntries() throws IOException {
        Path tempFile = Files.createTempFile("DnsConfigurationTest", "-resolv-ipv6.conf");
        tempFile.toFile().deleteOnExit();

        DnsConfiguration output = new DnsConfiguration(null, tempFile.toString());
        output.setNameserverAddresses(Arrays.asList(
                "2001:0db8:0000:0000:0000:0000:0000:0053",
                null,
                "",
                "   ",
                "192.168.1.23",
                "fe80::1"));

        assertEquals("nameserver 2001:db8::53\nnameserver 192.168.1.23\nnameserver fe80::1\n",
                new String(Files.readAllBytes(tempFile), StandardCharsets.UTF_8));
        DnsConfiguration input = new DnsConfiguration(tempFile.toString(), null);
        assertEquals(Arrays.asList("2001:db8::53", "192.168.1.23", "fe80::1"), input.getNameserverAddresses());
    }

    @Test
    public void testWriteWithOnlyNullAndBlankEntriesWritesEmptyFile() throws IOException {
        Path tempFile = Files.createTempFile("DnsConfigurationTest", "-resolv-empty.conf");
        tempFile.toFile().deleteOnExit();

        DnsConfiguration output = new DnsConfiguration(null, tempFile.toString());
        output.setNameserverAddresses(Arrays.asList(null, "", " "));

        assertEquals("", new String(Files.readAllBytes(tempFile), StandardCharsets.UTF_8));
    }

    @Test
    public void testReadSupportsIpv6AndIgnoresInvalidEntries() throws IOException {
        Path tempFile = Files.createTempFile("DnsConfigurationTest", "-resolv-mixed.conf");
        tempFile.toFile().deleteOnExit();
        Files.write(tempFile, ("nameserver 2001:db8::53\n"
                + "nameserver null\n"
                + "# nameserver 8.8.8.8\n"
                + "nameserver 192.168.1.42\n").getBytes(StandardCharsets.UTF_8));

        DnsConfiguration input = new DnsConfiguration(tempFile.toString(), null);
        assertEquals(Arrays.asList("2001:db8::53", "192.168.1.42"), input.getNameserverAddresses());
    }

    @Test
    public void testWriteRejectsInvalidAddressWithoutTruncatingExistingFile() throws IOException {
        Path tempFile = Files.createTempFile("DnsConfigurationTest", "-resolv-invalid.conf");
        tempFile.toFile().deleteOnExit();
        Files.write(tempFile, "nameserver 127.0.0.1\n".getBytes(StandardCharsets.UTF_8));

        DnsConfiguration output = new DnsConfiguration(null, tempFile.toString());
        assertThrows(IOException.class,
                () -> output.setNameserverAddresses(Arrays.asList("8.8.8.8", "not-an-address")));

        assertEquals("nameserver 127.0.0.1\n",
                new String(Files.readAllBytes(tempFile), StandardCharsets.UTF_8));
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
