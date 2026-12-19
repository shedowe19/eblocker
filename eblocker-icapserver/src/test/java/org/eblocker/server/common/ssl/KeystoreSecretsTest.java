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
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class KeystoreSecretsTest {

    @TempDir
    Path tempDir;

    @Test
    public void readsSecretValue() throws IOException {
        Path file = writeSecrets("ca.keystore.password=secret-value\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertEquals("secret-value", secrets.getSecret("ca.keystore.password"));
        assertEquals("secret-value", secrets.requireAnySecret("ca.keystore.password", "other"));
    }

    @Test
    public void missingFileFailsWithActionableError() {
        Path file = tempDir.resolve("missing.properties");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("ca.keystore.password"));
        assertTrue(error.getMessage().contains(file.toString()));
        assertTrue(error.getMessage().contains("does not exist"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
        assertTrue(error.getMessage().contains("setup-dev-keystore-secrets.sh"));
    }

    @Test
    public void missingRequiredKeyFailsWithActionableError() throws IOException {
        Path file = writeSecrets("icapserver.keystore.password=other\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertNull(secrets.getSecret("ca.keystore.password"));
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.requireSecrets("ca.keystore.password", "icapserver.keystore.password"));
        assertTrue(error.getMessage().contains("ca.keystore.password"));
        assertFalse(error.getMessage().contains("icapserver.keystore.password,"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
        assertThrows(KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.requireAnySecret("ca.keystore.password"));
    }

    @Test
    public void blankValueIsTreatedAsMissing() throws IOException {
        Path file = writeSecrets("ca.keystore.password=   \n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertNull(secrets.getSecret("ca.keystore.password"));
        assertThrows(KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.requireSecrets("ca.keystore.password"));
    }

    @Test
    public void malformedFileFailsWithActionableError() throws IOException {
        Path file = writeSecrets("ca.keystore.password=\\uZZZZ\n");
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("ca.keystore.password"));
        assertTrue(error.getMessage().contains("Could not read keystore secrets file"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
    }

    @Test
    public void insecurePermissionsAreRejected() throws IOException {
        Path file = writeSecrets("ca.keystore.password=secret-value\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("ca.keystore.password"));
        assertTrue(error.getMessage().contains("insecure permissions"));
        assertFalse(error.getMessage().contains("secret-value"));
    }

    @Test
    public void groupWritablePermissionsAreRejected() throws IOException {
        Path file = writeSecrets("ca.keystore.password=secret-value\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw----"));
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertThrows(KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("ca.keystore.password"));
    }

    @Test
    public void groupReadablePermissionsAreAccepted() throws IOException {
        Path file = writeSecrets("ca.keystore.password=secret-value\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertEquals("secret-value", secrets.getSecret("ca.keystore.password"));
        Set<java.nio.file.attribute.PosixFilePermission> permissions = Files.getPosixFilePermissions(file);
        assertFalse(permissions.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_READ));
        assertTrue(KeystoreSecrets.hasSecurePermissions(file));
    }

    @Test
    public void ownerOnlyPermissionsAreAccepted() throws IOException {
        Path file = writeSecrets("ca.keystore.password=secret-value\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        KeystoreSecrets secrets = new KeystoreSecrets(file);
        assertEquals("secret-value", secrets.getSecret("ca.keystore.password"));
        assertTrue(KeystoreSecrets.hasSecurePermissions(file));
    }

    @Test
    public void symbolicLinkIsRejected() throws IOException {
        Path target = writeSecrets("ca.keystore.password=secret-value\n");
        Path link = tempDir.resolve("link.properties");
        Files.createSymbolicLink(link, target);
        KeystoreSecrets secrets = new KeystoreSecrets(link);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("ca.keystore.password"));
        assertTrue(error.getMessage().contains("symbolic link"));
    }

    @Test
    public void directoryIsRejected() throws IOException {
        Path directory = Files.createDirectory(tempDir.resolve("secrets.dir"));
        KeystoreSecrets secrets = new KeystoreSecrets(directory);
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> secrets.getSecret("ca.keystore.password"));
        assertTrue(error.getMessage().contains("not a regular file"));
    }

    private Path writeSecrets(String content) throws IOException {
        Path file = Files.createFile(tempDir.resolve("keystore-secrets.properties"));
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        return file;
    }
}
