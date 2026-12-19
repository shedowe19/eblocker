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
package org.eblocker.server.common;

import org.eblocker.server.common.ssl.KeystoreSecrets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ConfigurableModuleKeystoreSecretsTest {

    @TempDir
    Path tempDir;

    @Test
    public void secretsOverrideLegacyPasswordsAndSwitchToMigratedTruststore() throws IOException {
        Properties properties = legacyProperties();
        Path migrated = Files.createFile(tempDir.resolve("registration-truststore.jks"));
        properties.setProperty("registration.truststore.secret.resource", migrated.toString());
        Path secretsFile = writeSecrets(
                "ca.keystore.password=ca-secret\n"
                        + "icapserver.keystore.password=icap-secret\n"
                        + "parentalControl.redirect.keyStore.password=parental-secret\n"
                        + "registration.truststore.password=registration-secret\n");

        ConfigurableModule.resolveKeystoreSecrets(properties, new KeystoreSecrets(secretsFile));

        assertEquals("ca-secret", properties.getProperty("ca.keystore.password"));
        assertEquals("icap-secret", properties.getProperty("icapserver.keystore.password"));
        assertEquals("parental-secret", properties.getProperty("parentalControl.redirect.keyStore.password"));
        assertEquals("registration-secret", properties.getProperty("registration.truststore.password"));
        assertEquals(migrated.toString(), properties.getProperty("registration.truststore.resource"));
    }

    @Test
    public void missingMigratedRegistrationTruststoreFailsClearly() throws IOException {
        Properties properties = legacyProperties();
        properties.setProperty("registration.truststore.secret.resource",
                tempDir.resolve("missing.jks").toString());
        Path secretsFile = writeSecrets(
                "ca.keystore.password=ca-secret\n"
                        + "icapserver.keystore.password=icap-secret\n"
                        + "parentalControl.redirect.keyStore.password=parental-secret\n"
                        + "registration.truststore.password=registration-secret\n");

        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> ConfigurableModule.resolveKeystoreSecrets(properties, new KeystoreSecrets(secretsFile)));
        assertTrue(error.getMessage().contains("registration truststore"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
        assertFalse(error.getMessage().contains("registration-secret"));
    }

    @Test
    public void missingSecretsFileFailsClearlyWithoutLegacyFallback() {
        Properties properties = legacyProperties();
        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> ConfigurableModule.resolveKeystoreSecrets(properties,
                        new KeystoreSecrets(tempDir.resolve("missing.properties"))));
        assertTrue(error.getMessage().contains("does not exist"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
    }

    @Test
    public void missingRequiredSecretKeyFailsClearly() throws IOException {
        Properties properties = legacyProperties();
        Path secretsFile = writeSecrets(
                "ca.keystore.password=ca-secret\n"
                        + "icapserver.keystore.password=icap-secret\n"
                        + "registration.truststore.password=registration-secret\n");

        KeystoreSecrets.KeystoreSecretsException error = assertThrows(
                KeystoreSecrets.KeystoreSecretsException.class,
                () -> ConfigurableModule.resolveKeystoreSecrets(properties, new KeystoreSecrets(secretsFile)));
        assertTrue(error.getMessage().contains("parentalControl.redirect.keyStore.password"));
        assertTrue(error.getMessage().contains("migrate-keystore-secrets"));
    }

    @Test
    public void shippedConfigurationContainsNoStaticKeystorePasswords() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("configuration.properties")) {
            properties.load(in);
        }
        assertFalse(properties.containsKey("ca.keystore.password"));
        assertFalse(properties.containsKey("icapserver.keystore.password"));
        assertFalse(properties.containsKey("parentalControl.redirect.keyStore.password"));
        assertFalse(properties.containsKey("registration.truststore.password"));
        assertEquals("/opt/eblocker-icap/keys/keystore-secrets.properties",
                properties.getProperty("keystore.secrets.path"));
    }

    private Properties legacyProperties() {
        Properties properties = new Properties();
        properties.setProperty("ca.keystore.password", "legacy-ca");
        properties.setProperty("icapserver.keystore.password", "legacy-icap");
        properties.setProperty("parentalControl.redirect.keyStore.password", "legacy-parental");
        properties.setProperty("registration.truststore.resource", "classpath:prod-ca/eblocker-truststore.jks");
        properties.setProperty("registration.truststore.password", "legacy-registration");
        return properties;
    }

    private Path writeSecrets(String content) throws IOException {
        Path file = Files.createFile(tempDir.resolve("keystore-secrets.properties"));
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        return file;
    }
}
