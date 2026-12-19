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

import org.eblocker.crypto.pki.CertificateAndKey;
import org.eblocker.crypto.pki.PKI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyStore;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MigrateKeystoreSecretsScriptTest {

    private static final String LEGACY_PASSWORD = "dgtb86eQ1GIKVmN9FaDC";
    private static final String LEGACY_REGISTRATION_PASSWORD = "eblocker-truststore";

    @TempDir
    Path tempDir;

    @Test
    public void migratesExistingLegacyJksAndRegistrationTruststoreIdempotently() throws Exception {
        assumeKeytoolAvailable();
        Path script = findScript();
        Path keyDir = Files.createDirectory(tempDir.resolve("keys"));
        Path sslDir = Files.createDirectories(keyDir.resolve("ssl"));
        createKeyStore(sslDir.resolve("eblocker.jks"), "root", LEGACY_PASSWORD);
        createKeyStore(sslDir.resolve("eblocker-renewal.jks"), "root", LEGACY_PASSWORD);
        createKeyStore(sslDir.resolve("icapserver.jks"), "https", LEGACY_PASSWORD);
        createKeyStore(sslDir.resolve("icapserver-renewal.jks"), "https", LEGACY_PASSWORD);
        createKeyStore(sslDir.resolve("parentControlRedirect.jks"), "parentalControlRedirectService", LEGACY_PASSWORD);

        ProcessResult result = runScript(script, keyDir);
        assertEquals(0, result.exitCode, result.output);
        assertFalse(result.output.contains(LEGACY_PASSWORD));
        assertFalse(result.output.contains(LEGACY_REGISTRATION_PASSWORD));

        Path secretsFile = keyDir.resolve("keystore-secrets.properties");
        assertTrue(Files.isRegularFile(secretsFile));
        if (Files.getFileStore(secretsFile).supportsFileAttributeView(java.nio.file.attribute.PosixFileAttributeView.class)) {
            assertEquals("rw-r-----", PosixFilePermissions.toString(Files.getPosixFilePermissions(secretsFile)));
        }
        Properties secrets = loadProperties(secretsFile);
        String caSecret = secrets.getProperty("ca.keystore.password");
        String icapSecret = secrets.getProperty("icapserver.keystore.password");
        String parentalSecret = secrets.getProperty("parentalControl.redirect.keyStore.password");
        String registrationSecret = secrets.getProperty("registration.truststore.password");
        assertNotNull(caSecret);
        assertNotNull(icapSecret);
        assertNotNull(parentalSecret);
        assertNotNull(registrationSecret);
        assertEquals(48, caSecret.length());
        assertEquals(48, icapSecret.length());
        assertEquals(48, parentalSecret.length());
        assertEquals(48, registrationSecret.length());
        assertEquals(icapSecret, secrets.getProperty("validator.pin.trustStore.password"));
        assertNotEquals(LEGACY_PASSWORD, caSecret);
        assertNotEquals(LEGACY_PASSWORD, icapSecret);
        assertNotEquals(LEGACY_PASSWORD, parentalSecret);
        assertNotEquals(LEGACY_REGISTRATION_PASSWORD, registrationSecret);
        assertNotEquals(caSecret, icapSecret);
        assertFalse(result.output.contains(caSecret));
        assertFalse(result.output.contains(icapSecret));
        assertFalse(result.output.contains(parentalSecret));
        assertFalse(result.output.contains(registrationSecret));

        assertKeyUsable(sslDir.resolve("eblocker.jks"), "root", caSecret);
        assertKeyUsable(sslDir.resolve("eblocker-renewal.jks"), "root", caSecret);
        assertKeyUsable(sslDir.resolve("icapserver.jks"), "https", icapSecret);
        assertKeyUsable(sslDir.resolve("icapserver-renewal.jks"), "https", icapSecret);
        assertKeyUsable(sslDir.resolve("parentControlRedirect.jks"), "parentalControlRedirectService", parentalSecret);
        assertKeyNotUsable(sslDir.resolve("eblocker.jks"), "root", LEGACY_PASSWORD);
        assertKeyNotUsable(sslDir.resolve("icapserver.jks"), "https", LEGACY_PASSWORD);

        Path registrationTruststore = sslDir.resolve("registration-truststore.jks");
        assertTrue(Files.isRegularFile(registrationTruststore));
        assertTruststoreUsable(registrationTruststore, registrationSecret);
        assertTruststoreNotUsable(registrationTruststore, LEGACY_REGISTRATION_PASSWORD);

        String firstContent = new String(Files.readAllBytes(secretsFile), StandardCharsets.UTF_8);
        ProcessResult second = runScript(script, keyDir);
        assertEquals(0, second.exitCode, second.output);
        assertEquals(firstContent, new String(Files.readAllBytes(secretsFile), StandardCharsets.UTF_8));
        assertKeyUsable(sslDir.resolve("eblocker.jks"), "root", caSecret);
        assertKeyUsable(sslDir.resolve("icapserver.jks"), "https", icapSecret);
        assertTruststoreUsable(registrationTruststore, registrationSecret);
    }

    @Test
    public void corruptKeystoreGroupIsSkippedWithoutAffectingOtherGroups() throws Exception {
        assumeKeytoolAvailable();
        Path script = findScript();
        Path keyDir = Files.createDirectory(tempDir.resolve("keys"));
        Path sslDir = Files.createDirectories(keyDir.resolve("ssl"));
        createKeyStore(sslDir.resolve("eblocker.jks"), "root", LEGACY_PASSWORD);
        createKeyStore(sslDir.resolve("icapserver.jks"), "https", LEGACY_PASSWORD);
        Files.write(sslDir.resolve("parentControlRedirect.jks"), "corrupt".getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runScript(script, keyDir);
        assertEquals(1, result.exitCode, result.output);
        assertFalse(result.output.contains(LEGACY_PASSWORD));
        assertFalse(result.output.contains(LEGACY_REGISTRATION_PASSWORD));

        Path secretsFile = keyDir.resolve("keystore-secrets.properties");
        assertTrue(Files.isRegularFile(secretsFile));
        Properties secrets = loadProperties(secretsFile);
        String caSecret = secrets.getProperty("ca.keystore.password");
        String icapSecret = secrets.getProperty("icapserver.keystore.password");
        assertNotNull(caSecret);
        assertNotNull(icapSecret);
        // Corrupt keystore group must omit its key so runtime fails clearly instead of trying legacy passwords.
        assertFalse(secrets.containsKey("parentalControl.redirect.keyStore.password"));
        assertNotNull(secrets.getProperty("registration.truststore.password"));

        assertKeyUsable(sslDir.resolve("eblocker.jks"), "root", caSecret);
        assertKeyUsable(sslDir.resolve("icapserver.jks"), "https", icapSecret);
        assertEquals("corrupt", new String(Files.readAllBytes(sslDir.resolve("parentControlRedirect.jks")),
                StandardCharsets.UTF_8));

        String firstContent = new String(Files.readAllBytes(secretsFile), StandardCharsets.UTF_8);
        ProcessResult second = runScript(script, keyDir);
        assertEquals(1, second.exitCode, second.output);
        assertEquals(firstContent, new String(Files.readAllBytes(secretsFile), StandardCharsets.UTF_8));
        assertKeyUsable(sslDir.resolve("eblocker.jks"), "root", caSecret);
    }

    @Test
    public void corruptSecondFileKeepsWholeGroupUnchangedAndRollsBack() throws Exception {
        assumeKeytoolAvailable();
        Path script = findScript();
        Path keyDir = Files.createDirectory(tempDir.resolve("keys"));
        Path sslDir = Files.createDirectories(keyDir.resolve("ssl"));
        createKeyStore(sslDir.resolve("icapserver.jks"), "https", LEGACY_PASSWORD);
        Files.write(sslDir.resolve("icapserver-renewal.jks"), "corrupt".getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runScript(script, keyDir);
        assertEquals(1, result.exitCode, result.output);

        Properties secrets = loadProperties(keyDir.resolve("keystore-secrets.properties"));
        assertFalse(secrets.containsKey("icapserver.keystore.password"));
        assertFalse(secrets.containsKey("validator.pin.trustStore.password"));
        assertKeyUsable(sslDir.resolve("icapserver.jks"), "https", LEGACY_PASSWORD);
        assertEquals("corrupt", new String(Files.readAllBytes(sslDir.resolve("icapserver-renewal.jks")),
                StandardCharsets.UTF_8));
        try (java.util.stream.Stream<Path> files = Files.list(sslDir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().contains(".rekey")),
                    "no temporary or backup files left behind");
        }
    }

    @Test
    public void reusesPersistedSecretWhenJksWasNotYetRekeyed() throws Exception {
        assumeKeytoolAvailable();
        Path script = findScript();
        Path keyDir = Files.createDirectory(tempDir.resolve("keys"));
        Path sslDir = Files.createDirectories(keyDir.resolve("ssl"));
        createKeyStore(sslDir.resolve("eblocker.jks"), "root", LEGACY_PASSWORD);
        Path secretsFile = keyDir.resolve("keystore-secrets.properties");
        String persistedSecret = "0123456789abcdef0123456789abcdef0123456789abcdef";
        Files.write(secretsFile,
                ("ca.keystore.password=" + persistedSecret + "\n").getBytes(StandardCharsets.UTF_8));
        Files.setPosixFilePermissions(secretsFile, PosixFilePermissions.fromString("rw-r-----"));

        ProcessResult result = runScript(script, keyDir);
        assertEquals(0, result.exitCode, result.output);

        Properties secrets = loadProperties(secretsFile);
        assertEquals(persistedSecret, secrets.getProperty("ca.keystore.password"));
        assertKeyUsable(sslDir.resolve("eblocker.jks"), "root", persistedSecret);
        assertKeyNotUsable(sslDir.resolve("eblocker.jks"), "root", LEGACY_PASSWORD);
        assertNotNull(secrets.getProperty("icapserver.keystore.password"));
        assertNotNull(secrets.getProperty("parentalControl.redirect.keyStore.password"));
        assertNotNull(secrets.getProperty("registration.truststore.password"));
    }

    private static void createKeyStore(Path file, String alias, String password) throws Exception {
        CertificateAndKey cak = PKI.generateSelfSignedCertificateRequest("CN=" + alias, 2048);
        try (OutputStream out = Files.newOutputStream(file)) {
            PKI.generateKeyStore(cak, alias, password.toCharArray(), out);
        }
        if (Files.getFileStore(file).supportsFileAttributeView(java.nio.file.attribute.PosixFileAttributeView.class)) {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        }
    }

    private static void assertKeyUsable(Path file, String alias, String password) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
        try (InputStream in = Files.newInputStream(file)) {
            keyStore.load(in, password.toCharArray());
        }
        assertTrue(keyStore.containsAlias(alias));
        assertNotNull(keyStore.getKey(alias, password.toCharArray()));
    }

    private static void assertKeyNotUsable(Path file, String alias, String password) throws Exception {
        try {
            KeyStore keyStore = KeyStore.getInstance("JKS");
            try (InputStream in = Files.newInputStream(file)) {
                keyStore.load(in, password.toCharArray());
            }
            assertFalse(keyStore.containsAlias(alias) && keyStore.getKey(alias, password.toCharArray()) != null);
        } catch (IOException | java.security.GeneralSecurityException e) {
            // expected: old password no longer opens the rekeyed keystore
        }
    }

    private static void assertTruststoreUsable(Path file, String password) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
        try (InputStream in = Files.newInputStream(file)) {
            keyStore.load(in, password.toCharArray());
        }
        assertTrue(keyStore.aliases().hasMoreElements());
    }

    private static void assertTruststoreNotUsable(Path file, String password) throws Exception {
        try {
            KeyStore keyStore = KeyStore.getInstance("JKS");
            try (InputStream in = Files.newInputStream(file)) {
                keyStore.load(in, password.toCharArray());
            }
            assertFalse(true, "truststore should not be readable with legacy password");
        } catch (IOException e) {
            // expected: tampered/wrong password
        }
    }

    private static Properties loadProperties(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        }
        return properties;
    }

    private static void assumeKeytoolAvailable() {
        try {
            Process process = new ProcessBuilder("sh", "-c", "command -v keytool").start();
            Assumptions.assumeTrue(process.waitFor() == 0, "keytool not available");
        } catch (Exception e) {
            Assumptions.assumeTrue(false, "keytool not available: " + e);
        }
    }

    private static Path findScript() {
        Path path = Paths.get("src/main/package/scripts/migrate-keystore-secrets");
        if (Files.isRegularFile(path)) {
            return path.toAbsolutePath();
        }
        Path fallback = Paths.get("eblocker-icapserver/src/main/package/scripts/migrate-keystore-secrets");
        if (Files.isRegularFile(fallback)) {
            return fallback.toAbsolutePath();
        }
        throw new IllegalStateException("migrate-keystore-secrets script not found");
    }

    private static Path findRegistrationTruststoreSource() {
        Path path = Paths.get("src/main/resources/prod-ca/eblocker-truststore.jks");
        if (Files.isRegularFile(path)) {
            return path.toAbsolutePath();
        }
        Path fallback = Paths.get("eblocker-icapserver/src/main/resources/prod-ca/eblocker-truststore.jks");
        if (Files.isRegularFile(fallback)) {
            return fallback.toAbsolutePath();
        }
        throw new IllegalStateException("packaged registration truststore not found");
    }

    private static ProcessResult runScript(Path script, Path keyDir) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("sh", script.toString());
        builder.environment().put("EBLOCKER_ICAP_KEYDIR", keyDir.toString());
        builder.environment().put("EBLOCKER_REGISTRATION_TRUSTSTORE_SOURCE",
                findRegistrationTruststoreSource().toString());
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
