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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.network;

import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinuxNeighborTableTest {

    @Test
    void parsesLladdrFromIpOutput() {
        String output = "fd00:1::2 dev eth0 lladdr bc:24:11:eb:4c:01 REACHABLE\n";
        assertEquals(Optional.of("bc:24:11:eb:4c:01"), LinuxNeighborTable.parseHardwareAddress(output));
    }

    @Test
    void normalizesUpperCaseMacAddress() {
        String output = "fd00:1::2 dev eth0 lladdr BC:24:11:EB:4C:01 STALE";
        assertEquals(Optional.of("bc:24:11:eb:4c:01"), LinuxNeighborTable.parseHardwareAddress(output));
    }

    @Test
    void rejectsMissingOrInvalidLladdr() {
        assertTrue(LinuxNeighborTable.parseHardwareAddress("").isEmpty());
        assertTrue(LinuxNeighborTable.parseHardwareAddress("fd00:1::2 dev eth0 FAILED").isEmpty());
        assertTrue(LinuxNeighborTable.parseHardwareAddress("fd00:1::2 dev eth0 lladdr not-a-mac REACHABLE").isEmpty());
        assertTrue(LinuxNeighborTable.parseHardwareAddress("fd00:1::2 dev eth0 lladdr bc:24:11:eb:4c REACHABLE").isEmpty());
    }

    @Test
    void ignoresIpv4Addresses() {
        LinuxNeighborTable table = new LinuxNeighborTable("eth0", "/bin/false");
        assertTrue(table.findHardwareAddress(Ip4Address.parse("192.168.50.204")).isEmpty());
    }

    @Test
    void executesIpCommandWithExpectedArguments(@TempDir Path tempDir) throws Exception {
        Path argsFile = tempDir.resolve("args.txt");
        Path script = tempDir.resolve("fake-ip");
        Files.writeString(script, "#!/bin/sh\n"
                + "printf '%s' \"$*\" > " + argsFile + "\n"
                + "echo 'fd00:1::2 dev eth0 lladdr bc:24:11:eb:4c:01 REACHABLE'\n");
        assertTrue(script.toFile().setExecutable(true));

        LinuxNeighborTable table = new LinuxNeighborTable("eth0", script.toString());
        assertEquals(Optional.of("bc:24:11:eb:4c:01"), table.findHardwareAddress(Ip6Address.parse("fd00:1::2")));
        assertEquals("-6 -o neigh show to fd00:1::2 dev eth0", Files.readString(argsFile).trim());
    }

    @Test
    void returnsEmptyWhenCommandFails(@TempDir Path tempDir) throws Exception {
        Path script = tempDir.resolve("failing-ip");
        Files.writeString(script, "#!/bin/sh\nexit 1\n");
        assertTrue(script.toFile().setExecutable(true));

        LinuxNeighborTable table = new LinuxNeighborTable("eth0", script.toString());
        assertFalse(table.findHardwareAddress(Ip6Address.parse("fd00:1::2")).isPresent());
    }
}
