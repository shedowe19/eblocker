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
package org.eblocker.certificate.validator.squid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeystoreSecretsTest {

    @TempDir
    Path tempDir;

    @Test
    void readsSecretValueAndAlias() throws IOException {
        Path file = writeSecrets("validator.pin.trustStore.password=secret-value\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertEquals("secret-value", secrets.getSecret("validator.pin.trustStore.password"));
        assertEquals("secret-value", secrets.requireAnySecret(
                "validator.pin.trustStore.password", "icapserver.keystore.password"));
    }

    @Test
    void aliasKeyIsAcceptedWhenPrimaryKeyIsMissing() throws IOException {
        Path file = writeSecrets("icapserver.keystore.password=alias-secret\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertNull(secrets.getSecret("validator.pin.trustStore.password"));
        assertEquals("alias-secret", secrets.requireAnySecret(
                "validator.pin.trustStore.password", "icapserver.keystore.password"));
    }

    @Test
    void missingRequiredKeyFailsClearly() throws IOException {
        Path file = writeSecrets("other.key=value\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.requireAnySecret(
                        "validator.pin.trustStore.password", "icapserver.keystore.password"));
        assertTrue(error.getMessage().contains("validator.pin.trustStore.password"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
    }

    @Test
    void missingFileFailsWithActionableError() {
        KeystoreSecrets secrets = new KeystoreSecrets(tempDir.resolve("missing.properties"));
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("validator.pin.trustStore.password"));
        assertTrue(error.getMessage().contains("does not exist"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
        assertTrue(error.getMessage().contains("setup-dev-keystore-secrets.sh"));
    }

    @Test
    void malformedFileFailsWithActionableError() throws IOException {
        Path file = writeSecrets("validator.pin.trustStore.password=\\uZZZZ\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("validator.pin.trustStore.password"));
        assertTrue(error.getMessage().contains("Could not read keystore secrets file"));
    }

    @Test
    void insecurePermissionsAreRejected() throws IOException {
        Path file = writeSecrets("validator.pin.trustStore.password=secret-value\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("validator.pin.trustStore.password"));
        assertTrue(error.getMessage().contains("insecure permissions"));
        assertFalse(error.getMessage().contains("secret-value"));
    }

    @Test
    void groupReadablePermissionsAreAccepted() throws IOException {
        Path file = writeSecrets("validator.pin.trustStore.password=secret-value\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertEquals("secret-value", secrets.getSecret("validator.pin.trustStore.password"));
        assertTrue(KeystoreSecrets.hasSecurePermissions(file));
    }

    @Test
    void shippedPropertiesContainNoStaticPassword() throws IOException {
        Path source = Paths.get("src/main/resources/certificate-validator.properties");
        if (!Files.isRegularFile(source)) {
            source = Paths.get("eblocker-certificate-validator/src/main/resources/certificate-validator.properties");
        }
        assertTrue(Files.isRegularFile(source), "certificate-validator.properties not found");
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(source)) {
            properties.load(in);
        }
        assertNotNull(properties.getProperty("keystore.secrets.path"));
        assertFalse(properties.containsKey("validator.pin.trustStore.password"));
    }

    private Path writeSecrets(String content) throws IOException {
        Path file = tempDir.resolve("keystore-secrets.properties");
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        return file;
    }
}
