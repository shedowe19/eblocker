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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * Reads per-install keystore/truststore passwords from
 * {@code /opt/eblocker-icap/keys/keystore-secrets.properties}.
 * <p>
 * The secrets file is mandatory: there is no fallback to static passwords from
 * configuration.properties. A missing, unreadable, malformed or insecurely
 * permissioned file, as well as a missing required key, raises a
 * {@link KeystoreSecretsException} with an actionable message so startup fails
 * clearly instead of silently using shared credentials. Secret values are
 * never logged.
 */
public class KeystoreSecrets {

    private static final Logger LOG = LoggerFactory.getLogger(KeystoreSecrets.class);

    public static final String CONFIG_PATH_PROPERTY = "keystore.secrets.path";
    public static final String DEFAULT_PATH = "/opt/eblocker-icap/keys/keystore-secrets.properties";

    private static final String REMEDIATION =
            "Run /opt/eblocker-icap/scripts/migrate-keystore-secrets as root (the eblocker-icapserver "
                    + "package postinst normally runs it automatically); for local development run "
                    + "tools/setup-dev-keystore-secrets.sh from the source checkout (see README.md).";

    private final Path path;
    private final Properties secrets = new Properties();
    private boolean loaded;

    public KeystoreSecrets(String path) {
        this(Paths.get(path));
    }

    public KeystoreSecrets(Path path) {
        this.path = path;
    }

    /**
     * @return the secret value for the key, or {@code null} if the file is valid but the key is absent or blank
     * @throws KeystoreSecretsException if the secrets file is missing, unreadable, malformed or insecurely permissioned
     */
    public synchronized String getSecret(String key) {
        loadIfNeeded();
        if (key == null) {
            return null;
        }
        return normalized(secrets.getProperty(key));
    }

    /**
     * @return the first present non-blank secret for the given keys
     * @throws KeystoreSecretsException if the secrets file is invalid or none of the keys is present
     */
    public synchronized String requireAnySecret(String... keys) {
        loadIfNeeded();
        List<String> candidates = new ArrayList<>();
        for (String key : keys) {
            if (key != null) {
                candidates.add(key);
                String value = normalized(secrets.getProperty(key));
                if (value != null) {
                    return value;
                }
            }
        }
        throw new KeystoreSecretsException("Keystore secrets file " + path
                + " is missing required key: " + String.join(" or ", candidates) + ". " + REMEDIATION);
    }

    /**
     * Verifies that the secrets file is valid and contains every given key.
     *
     * @throws KeystoreSecretsException if the file is invalid or any key is missing/blank
     */
    public synchronized void requireSecrets(String... keys) {
        loadIfNeeded();
        List<String> missing = new ArrayList<>();
        for (String key : keys) {
            if (key != null && normalized(secrets.getProperty(key)) == null) {
                missing.add(key);
            }
        }
        if (!missing.isEmpty()) {
            throw new KeystoreSecretsException("Keystore secrets file " + path
                    + " is missing required key(s): " + String.join(", ", missing) + ". " + REMEDIATION);
        }
    }

    private static String normalized(String value) {
        if (value == null) {
            return null;
        }
        value = value.trim();
        return value.isEmpty() ? null : value;
    }

    private void loadIfNeeded() {
        if (loaded) {
            return;
        }
        if (path == null) {
            throw new KeystoreSecretsException("No keystore secrets file configured (property "
                    + CONFIG_PATH_PROPERTY + "). " + REMEDIATION);
        }
        if (Files.isSymbolicLink(path)) {
            throw new KeystoreSecretsException("Keystore secrets file " + path
                    + " is a symbolic link; replace it with a regular file with mode 0640 icapd:proxy. "
                    + REMEDIATION);
        }
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new KeystoreSecretsException("Keystore secrets file " + path + " does not exist. " + REMEDIATION);
        }
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new KeystoreSecretsException("Keystore secrets file " + path
                    + " is not a regular file. " + REMEDIATION);
        }
        if (!hasSecurePermissions(path)) {
            throw new KeystoreSecretsException("Keystore secrets file " + path
                    + " has insecure permissions; it must be mode 0640 (icapd:proxy) or 0600 and must not be "
                    + "accessible by others. Run: chown icapd:proxy " + path + " && chmod 640 " + path
                    + ". " + REMEDIATION);
        }
        try (InputStream in = Files.newInputStream(path)) {
            secrets.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException e) {
            secrets.clear();
            throw new KeystoreSecretsException("Could not read keystore secrets file " + path + ": "
                    + e.getMessage() + ". " + REMEDIATION, e);
        }
        loaded = true;
        LOG.debug("Loaded keystore secrets from {}", path);
    }

    /**
     * The secret file may be group-readable (certvalidator runs as a different user in group proxy),
     * but must not be writable by group/others and must not be accessible by others at all.
     */
    static boolean hasSecurePermissions(Path path) {
        try {
            if (!Files.getFileStore(path).supportsFileAttributeView(PosixFileAttributeView.class)) {
                return true; // non-POSIX filesystem: cannot check
            }
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
            if (permissions.contains(PosixFilePermission.GROUP_WRITE)) {
                return false;
            }
            return !permissions.contains(PosixFilePermission.OTHERS_READ)
                    && !permissions.contains(PosixFilePermission.OTHERS_WRITE)
                    && !permissions.contains(PosixFilePermission.OTHERS_EXECUTE);
        } catch (IOException | UnsupportedOperationException e) {
            LOG.warn("Could not determine permissions of keystore secrets file {}: {}", path, e.getMessage());
            return false;
        }
    }

    public static class KeystoreSecretsException extends IllegalStateException {
        public KeystoreSecretsException(String message) {
            super(message);
        }

        public KeystoreSecretsException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
