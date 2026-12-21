/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TlsForwarderPackagingTest {

    private static String readProjectFile(String relativePath) throws IOException {
        Path path = Paths.get(relativePath);
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver", relativePath);
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    @Test
    public void serviceUnitIsHardenedAndLoopbackOnly() throws IOException {
        String unit = readProjectFile("src/main/package/systemd/eblocker-tls-forwarder.service");

        assertTrue(unit.contains("\nUser=icapd\n"), "service must run as icapd");
        assertTrue(unit.contains("\nBefore=squid.service\n"), "service must start before Squid");
        assertTrue(unit.contains("\nExecStart=/opt/eblocker-icap/bin/eblocker-tls-forwarder -listen 127.0.0.1:3129 -fingerprint chrome\n"),
                "service must listen on loopback port 3129 only");
        assertTrue(unit.contains("\nEnvironment=GOMEMLIMIT=128MiB\n"));
        assertTrue(unit.contains("\nMemoryMax=256M\n"));
        assertTrue(unit.contains("\nNoNewPrivileges=true\n"));
        assertTrue(unit.contains("\nProtectSystem=strict\n"));
        assertFalse(unit.contains("0.0.0.0"), "service must not bind to all interfaces");
    }

    @Test
    public void packagePostinstEnablesAndRestartsServiceOnUpgrade() throws IOException {
        String postinst = readProjectFile("src/deb/control/postinst");

        assertTrue(postinst.contains("systemctl enable eblocker-tls-forwarder\n"),
                "package configure must enable the service for installs and upgrades");
        assertTrue(postinst.contains("systemctl restart eblocker-tls-forwarder"),
                "package configure must restart the service to pick up the new binary");
    }
}
