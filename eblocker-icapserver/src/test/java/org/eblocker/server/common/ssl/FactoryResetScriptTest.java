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
package org.eblocker.server.common.ssl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FactoryResetScriptTest {

    @TempDir
    Path tempDir;

    @Test
    public void clearSslKeystoresPreservesRegistrationTruststore() throws Exception {
        Path script = findScript("clear-ssl-keystores");
        Path keysDir = Files.createDirectory(tempDir.resolve("keys"));
        Path sslDir = Files.createDirectory(keysDir.resolve("ssl"));
        Path secrets = Files.write(keysDir.resolve("keystore-secrets.properties"),
                "ca.keystore.password=test\n".getBytes(StandardCharsets.UTF_8));
        byte[] truststoreContent = "registration-truststore-content".getBytes(StandardCharsets.UTF_8);
        Path truststore = Files.write(sslDir.resolve("registration-truststore.jks"), truststoreContent);
        for (String name : new String[]{"eblocker.cert", "eblocker.key", "eblocker.jks", "eblocker-renewal.jks",
                "icapserver.jks", "icapserver-renewal.jks", "parentControlRedirect.jks"}) {
            Files.write(sslDir.resolve(name), ("old-" + name).getBytes(StandardCharsets.UTF_8));
        }
        Path oldDir = Files.createDirectory(sslDir.resolve(".old-cache"));
        Files.write(oldDir.resolve("stale"), "stale".getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runScript(script, "EBLOCKER_ICAP_SSL_DIR", sslDir.toString());

        assertEquals(0, result.exitCode, result.output);
        assertTrue(Files.isRegularFile(truststore));
        assertEquals(new String(truststoreContent, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(truststore), StandardCharsets.UTF_8));
        assertTrue(Files.isRegularFile(secrets));
        try (java.util.stream.Stream<Path> remaining = Files.list(sslDir)) {
            java.util.List<Path> names = remaining.map(p -> p.getFileName()).collect(java.util.stream.Collectors.toList());
            assertEquals(java.util.Collections.singletonList(truststore.getFileName()), names);
        }
    }

    @Test
    public void factoryResetAndNetworkScriptsContainRequiredFixes() throws IOException {
        String factoryReset = new String(Files.readAllBytes(findScript("factory_reset")), StandardCharsets.UTF_8);
        assertFalse(factoryReset.contains("rm -f /opt/eblocker-icap/keys/ssl/*"),
                "factory reset must not delete the whole ssl directory");
        assertTrue(factoryReset.contains("/opt/eblocker-icap/scripts/clear-ssl-keystores"));
        assertTrue(factoryReset.contains("chmod 0644 /etc/network/interfaces"));
        assertTrue(factoryReset.contains("chmod 0644 /etc/resolv.conf"));

        String applyNetwork = new String(Files.readAllBytes(findScript("apply_network_configuration")),
                StandardCharsets.UTF_8);
        assertTrue(applyNetwork.contains("chmod 0644 $CONF_INTERFACES"));
        assertTrue(applyNetwork.contains("chmod 0644 /etc/network/interfaces"));
        assertTrue(applyNetwork.contains("chmod 0644 $CONF_RESOLV"));
        assertTrue(applyNetwork.contains("chmod 0644 /etc/resolv.conf"));
    }

    private static Path findScript(String name) {
        Path path = Paths.get("src/main/package/scripts", name);
        if (Files.isRegularFile(path)) {
            return path.toAbsolutePath();
        }
        Path fallback = Paths.get("eblocker-icapserver/src/main/package/scripts", name);
        if (Files.isRegularFile(fallback)) {
            return fallback.toAbsolutePath();
        }
        throw new IllegalStateException(name + " script not found");
    }

    private static ProcessResult runScript(Path script, String envName, String envValue) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("sh", script.toString());
        builder.environment().put(envName, envValue);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        byte[] output = process.getInputStream().readAllBytes();
        int exitCode = process.waitFor();
        return new ProcessResult(exitCode, new String(output, StandardCharsets.UTF_8));
    }

    private static class ProcessResult {
        final int exitCode;
        final String output;

        ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
