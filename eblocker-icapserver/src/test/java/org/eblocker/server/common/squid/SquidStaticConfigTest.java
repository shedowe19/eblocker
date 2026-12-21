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
package org.eblocker.server.common.squid;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SquidStaticConfigTest {

    @Test
    public void icapTimeoutsAreConfiguredWithoutChangingFailurePolicy() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.static");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.static");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertTrue(config.contains("\nicap_connect_timeout 3 seconds\n"), "icap_connect_timeout 3 seconds must be configured");
        assertTrue(config.contains("\nicap_io_timeout 5 seconds\n"), "icap_io_timeout 5 seconds must be configured");
        assertTrue(config.contains("\nicap_service eblocker_reqmod  reqmod_precache  0 icap://127.0.0.1:1344/request\n"));
        assertTrue(config.contains("\nicap_service eblocker_respmod respmod_precache 0 icap://127.0.0.1:1344/response\n"));
        assertTrue(config.contains("\nacl allowed_reqmod_method method GET POST HEAD PUT DELETE PATCH OPTIONS\n"),
                "REQMOD must allow HEAD and REST/API methods");
        assertTrue(config.contains("\nadaptation_access eblocker_reqmod deny !allowed_reqmod_method\n"),
                "REQMOD must use the extended method ACL");
        assertTrue(config.contains("\nadaptation_access eblocker_respmod deny !allowed_method\n"),
                "RESPMOD method ACL must remain unchanged");
        assertFalse(config.contains("bypass=on"), "ICAP bypass must not be enabled");
    }
}
