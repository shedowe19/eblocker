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
package org.eblocker.server.http.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.EncryptedData;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.backup.ConfigBackupExportResult;
import org.eblocker.server.common.data.backup.ConfigBackupImportResult;
import org.eblocker.server.common.data.backup.ConfigBackupReference;
import org.eblocker.server.common.data.backup.FactoryResetVerificationResult;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.http.backup.BackupAttributes;
import org.eblocker.server.http.backup.BackupCryptoService;
import org.eblocker.server.http.backup.BackupProvider;
import org.eblocker.server.http.backup.BackupProviderFactory;
import org.eblocker.server.http.backup.AppModulesBackupProvider;
import org.eblocker.server.http.backup.BlockersBackupProvider;
import org.eblocker.server.http.backup.CorruptedBackupException;
import org.eblocker.server.http.backup.DevicesLegacyBackupProvider;
import org.eblocker.server.http.backup.DnsBackupProvider;
import org.eblocker.server.http.backup.FactoryResetVerificationException;
import org.eblocker.server.http.backup.GeneralSettingsBackupProvider;
import org.eblocker.server.http.backup.HttpsKeysBackupProvider;
import org.eblocker.server.http.backup.NetworkBackupProvider;
import org.eblocker.server.http.backup.OpenVpnClientBackupProvider;
import org.eblocker.server.http.backup.OpenVpnServerBackupProvider;
import org.eblocker.server.http.backup.RegistrationBackupProvider;
import org.eblocker.server.http.backup.SslExceptionsBackupProvider;
import org.eblocker.server.http.backup.TorConfigBackupProvider;
import org.eblocker.server.http.backup.UsersBackupProvider;
import org.eblocker.server.http.backup.DecryptionFailedException;
import org.eblocker.server.http.backup.IntegrityCheckFailedException;
import org.eblocker.server.http.backup.PasswordRequiredException;
import org.eblocker.server.http.backup.UnsignedBackupRejectedException;
import org.eblocker.server.http.backup.UnsupportedBackupFormatException;
import org.eblocker.server.http.backup.UnsupportedBackupVersionException;
import org.eblocker.server.http.backup.WireGuardBackupProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipException;

/**
 * This service exports/imports configuration to/from a JAR file.
 * <p>
 * The configuration version is written to the JAR's manifest file.
 * Starting with version 6 the complete archive is authenticated with an
 * HMAC-SHA256 key derived from the backup password via PBKDF2.
 * Version 7 uses a random-salt PBKDF2 key derivation with domain-separated
 * authentication and encryption keys and encrypts payloads with AES-256-GCM.
 */
@Singleton
public class ConfigurationBackupService {
    private static final Logger LOG = LoggerFactory.getLogger(ConfigurationBackupService.class);
    private static final Logger STATUS = LoggerFactory.getLogger("STATUS");

    private static final Duration RESET_VERIFICATION_TTL = Duration.ofMinutes(5);
    private static final String CLASSIC_WIREGUARD_ENTRY = "eblocker-config/wireGuard.json";
    private static final List<String> LEGACY_FULL_ENTRY_NAMES = List.of(
            HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY,
            AppModulesBackupProvider.APP_MODULES_ENTRY,
            UsersBackupProvider.USERS_ENTRY,
            BlockersBackupProvider.BLOCKERS_ENTRY,
            TorConfigBackupProvider.TOR_ENTRY,
            OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY,
            OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY,
            RegistrationBackupProvider.REGISTRATION_ENTRY,
            DnsBackupProvider.DNS_ENTRY,
            GeneralSettingsBackupProvider.GENERAL_ENTRY,
            NetworkBackupProvider.NETWORK_ENTRY);
    private static final List<String> CURRENT_ENTRY_NAMES = List.of(
            HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY,
            AppModulesBackupProvider.APP_MODULES_ENTRY,
            UsersBackupProvider.USERS_ENTRY,
            BlockersBackupProvider.BLOCKERS_ENTRY,
            TorConfigBackupProvider.TOR_ENTRY,
            OpenVpnServerBackupProvider.OPENVPN_SERVER_ENTRY,
            OpenVpnClientBackupProvider.OPENVPN_CLIENTS_ENTRY,
            RegistrationBackupProvider.REGISTRATION_ENTRY,
            DnsBackupProvider.DNS_ENTRY,
            GeneralSettingsBackupProvider.GENERAL_ENTRY,
            NetworkBackupProvider.NETWORK_ENTRY,
            WireGuardBackupProvider.WIREGUARD_ENTRY,
            SslExceptionsBackupProvider.SSL_EXCEPTIONS_ENTRY);
    private static final List<String> VERSION_1_ENTRY_NAMES = List.of(AppModulesBackupProvider.APP_MODULES_ENTRY);
    private static final List<String> VERSION_2_ENTRY_NAMES = List.of(
            AppModulesBackupProvider.APP_MODULES_ENTRY, DevicesLegacyBackupProvider.DEVICES_ENTRY);
    private static final List<String> VERSION_3_ENTRY_NAMES = List.of(
            AppModulesBackupProvider.APP_MODULES_ENTRY, DevicesLegacyBackupProvider.DEVICES_ENTRY,
            TorConfigBackupProvider.TOR_ENTRY);
    private static final List<String> VERSION_4_ENTRY_NAMES = List.of(
            HttpsKeysBackupProvider.HTTPS_KEYS_ENTRY, AppModulesBackupProvider.APP_MODULES_ENTRY,
            DevicesLegacyBackupProvider.DEVICES_ENTRY, TorConfigBackupProvider.TOR_ENTRY);

    private static final int VERSION_1_ONLY_APP_MODULES = 1;
    private static final int VERSION_2_APP_MODULES_AND_DEVICES = 2;
    private static final int VERSION_3_APP_MODULES_DEVICES_TOR = 3;
    private static final int VERSION_4_WITH_KEYS = 4;
    private static final int VERSION_5_FULL = 5;
    private static final int VERSION_6_SIGNED = 6;
    private static final int VERSION_7_ENCRYPTED = 7;
    private static final int CURRENT_VERSION = VERSION_7_ENCRYPTED;
    private static final int MIN_VERSION = VERSION_1_ONLY_APP_MODULES;
    private static final int MAX_VERSION = CURRENT_VERSION;
    private static final byte[] LEGACY_CRYPTO_SALT = {-58, -73, 41, -28, 37, 23, -61, 93, 47, -57, -45, 23, -77, 97, 102, 49};

    private static final String AUTH_ALGORITHM = "HmacSHA256";
    private static final String AUTH_KDF = "PBKDF2WithHmacSHA256";
    private static final int AUTH_ITERATIONS = 120_000;
    private static final int MIN_AUTH_ITERATIONS = 120_000;
    private static final int MAX_AUTH_ITERATIONS = 10_000_000;
    private static final int AUTH_SALT_LENGTH = 32;
    private static final int MIN_AUTH_SALT_LENGTH = 16;
    private static final int AUTH_KEY_LENGTH_BITS = 256;

    private static final String AUTH_ALGORITHM_ATTRIBUTE = "Backup-Auth-Algorithm";
    private static final String AUTH_KDF_ATTRIBUTE = "Backup-Auth-KDF";
    private static final String AUTH_ITERATIONS_ATTRIBUTE = "Backup-Auth-Iterations";
    private static final String AUTH_SALT_ATTRIBUTE = "Backup-Auth-Salt";
    private static final String AUTH_MAC_ATTRIBUTE = "Backup-Auth-MAC";
    private static final String AUTH_KEY_CHECK_ATTRIBUTE = "Backup-Auth-Key-Check";
    private static final String AUTH_ATTRIBUTE_PREFIX = "Backup-Auth-";
    private static final String ENCRYPTION_ALGORITHM = BackupCryptoService.ALGORITHM;
    private static final String ENCRYPTION_KDF = "PBKDF2WithHmacSHA256";
    private static final String ENCRYPTION_ALGORITHM_ATTRIBUTE = "Backup-Encryption-Algorithm";
    private static final String ENCRYPTION_KDF_ATTRIBUTE = "Backup-Encryption-KDF";
    private static final String ENCRYPTION_ITERATIONS_ATTRIBUTE = "Backup-Encryption-Iterations";
    private static final String ENCRYPTION_SALT_ATTRIBUTE = "Backup-Encryption-Salt";
    private static final String ENCRYPTION_ATTRIBUTE_PREFIX = "Backup-Encryption-";
    private static final Set<String> AUTH_METADATA_ATTRIBUTES = Set.of(
            AUTH_ALGORITHM_ATTRIBUTE, AUTH_KDF_ATTRIBUTE, AUTH_ITERATIONS_ATTRIBUTE,
            AUTH_SALT_ATTRIBUTE, AUTH_MAC_ATTRIBUTE, AUTH_KEY_CHECK_ATTRIBUTE);
    private static final Set<String> ENCRYPTION_METADATA_ATTRIBUTES = Set.of(
            ENCRYPTION_ALGORITHM_ATTRIBUTE, ENCRYPTION_KDF_ATTRIBUTE,
            ENCRYPTION_ITERATIONS_ATTRIBUTE, ENCRYPTION_SALT_ATTRIBUTE);
    private static final byte[] AUTH_KEY_LABEL = "eBlocker-Backup-v7-Auth-Key".getBytes(StandardCharsets.UTF_8);
    private static final byte[] ENCRYPTION_KEY_LABEL = "eBlocker-Backup-v7-Encryption-Key".getBytes(StandardCharsets.UTF_8);
    private static final byte[] KEY_CHECK_MARKER = "eBlocker-Backup-Auth-Key-Check-v1".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ObjectMapper FINGERPRINT_MAPPER = new ObjectMapper();
    private static final Set<String> VOLATILE_FINGERPRINT_FIELDS = Set.of(
            "lastSeen", "isOnline", "isCurrentDevice");
    private static final Set<String> VOLATILE_BLOCKER_FINGERPRINT_FIELDS = Set.of(
            "lastUpdate", "updateStatus");

    private final BackupProviderFactory providerFactory;
    private final Clock clock;
    private final Map<String, ResetVerificationToken> resetTokens = new ConcurrentHashMap<>();
    private ExportProof lastExport;

    private DataSource dataSource;
    private Runnable restoreTeardownHook = () -> { };
    private Runnable restoreReconcileHook = () -> { };

    @Inject
    public ConfigurationBackupService(DataSource dataSource, BackupProviderFactory providerFactory) {
        this(dataSource, providerFactory, Clock.systemUTC());
    }

    /**
     * Until the WireGuard backup provider (#94) exists, restoring a backup
     * forces WireGuard teardown and wipe so stale peers/keys never meet
     * restored devices/users. Method injection keeps direct unit-test
     * construction unchanged.
     */
    @Inject
    public void setWireGuardRestoreTeardown(WireGuardServerService wireGuardServerService) {
        if (wireGuardServerService != null) {
            Runnable previous = this.restoreTeardownHook;
            this.restoreTeardownHook = () -> {
                previous.run();
                wireGuardServerService.wipeForRestore();
            };
        }
    }

    /**
     * Restoring a backup restores per-device torStrictMode flags. Reconcile
     * strict-mode firewall/DNS/state-file enforcement after device import so
     * restored strict flags are applied atomically before traffic resumes.
     */
    @Inject
    public void setTorStrictRestoreTeardown(org.eblocker.server.common.tor.TorStrictModeService torStrictModeService) {
        if (torStrictModeService != null) {
            Runnable previous = this.restoreReconcileHook;
            this.restoreReconcileHook = () -> {
                previous.run();
                torStrictModeService.reconcileAll("restore");
            };
        }
    }

    /**
     * Until the #94 provider backup contract exists, restoring a backup also
     * wipes persisted provider profiles/state/runtime/rules so stale provider
     * assignments never meet restored devices/users.
     */
    @Inject
    public void setWireGuardProviderRestoreTeardown(WireGuardProviderService wireGuardProviderService) {
        if (wireGuardProviderService != null) {
            Runnable previous = this.restoreTeardownHook;
            this.restoreTeardownHook = () -> {
                previous.run();
                wireGuardProviderService.wipeForRestore();
            };
        }
    }

    ConfigurationBackupService(DataSource dataSource, BackupProviderFactory providerFactory, Clock clock) {
        this.providerFactory = providerFactory;
        this.dataSource = dataSource;
        this.clock = clock;
    }

    private List<BackupProvider> createBackupProviders(int version, @Nullable CryptoService cryptoService) {
        switch (version) {
            case VERSION_1_ONLY_APP_MODULES:
                return List.of(providerFactory.createAppModulesBackupProvider());

            case VERSION_2_APP_MODULES_AND_DEVICES:
                return List.of(
                        providerFactory.createAppModulesBackupProvider(),
                        providerFactory.createDevicesLegacyBackupProvider());

            case VERSION_3_APP_MODULES_DEVICES_TOR:
                return List.of(
                        providerFactory.createAppModulesBackupProvider(),
                        providerFactory.createDevicesLegacyBackupProvider(),
                        providerFactory.createTorConfigBackupProvider());

            case VERSION_4_WITH_KEYS:
                return List.of(
                        providerFactory.createHttpsKeysBackupProvider(cryptoService), // fail early if the password is wrong!
                        providerFactory.createAppModulesBackupProvider(),
                        providerFactory.createDevicesLegacyBackupProvider(),
                        providerFactory.createTorConfigBackupProvider());

            case VERSION_5_FULL:
            case VERSION_6_SIGNED:
                return createLegacyFullProviders(cryptoService);

            case VERSION_7_ENCRYPTED:
                List<BackupProvider> v7Providers = new ArrayList<>(createLegacyFullProviders(cryptoService));
                v7Providers.add(providerFactory.createWireGuardBackupProvider(cryptoService));
                v7Providers.add(providerFactory.createSslExceptionsBackupProvider(cryptoService));
                return v7Providers;

            default:
                throw new UnsupportedBackupVersionException(version);
        }
    }

    private List<BackupProvider> createLegacyFullProviders(@Nullable CryptoService cryptoService) {
        return List.of(
                providerFactory.createHttpsKeysBackupProvider(cryptoService),
                providerFactory.createAppModulesBackupProvider(),
                providerFactory.createUsersBackupProvider(),
                providerFactory.createBlockersBackupProvider(cryptoService),
                providerFactory.createTorConfigBackupProvider(),
                providerFactory.createOpenVpnServerBackupProvider(cryptoService),
                providerFactory.createOpenVpnClientBackupProvider(cryptoService),
                providerFactory.createRegistrationBackupProvider(cryptoService),
                providerFactory.createDnsBackupProvider(),
                providerFactory.createGeneralSettingsBackupProvider(cryptoService),
                providerFactory.createNetworkBackupProvider());
    }

    /**
     * Exports the configuration to the given OutputStream. A non-empty password is required.
     * Version 7 archives always contain encrypted keys, use AES-256-GCM for payloads and
     * are authenticated with HMAC-SHA256.
     * @param outputStream
     * @param password
     * @throws IOException
     */
    public ConfigBackupExportResult exportConfiguration(OutputStream outputStream, String password) throws IOException {
        if (isBlank(password)) {
            throw new PasswordRequiredException("A non-empty backup password is required");
        }
        ConfigBackupExportResult result = new ConfigBackupExportResult();
        BackupAttributes attribs = getBackupAttributes(true);
        byte[] authSalt = generateSalt();
        AuthMetadata metadata = new AuthMetadata(AUTH_ALGORITHM, AUTH_KDF, AUTH_ITERATIONS, authSalt, null, null);
        EncryptionMetadata encryptionMetadata = new EncryptionMetadata(
                ENCRYPTION_ALGORITHM, ENCRYPTION_KDF, AUTH_ITERATIONS, authSalt);
        DerivedKeys keys = deriveKeys(password, authSalt, AUTH_ITERATIONS);
        CryptoService cryptoService = new BackupCryptoService(keys.encryptionKey);

        Manifest intermediateManifest = new Manifest();
        attribs.addToAttributes(intermediateManifest.getMainAttributes());
        putAuthMetadata(intermediateManifest.getMainAttributes(), metadata);
        putEncryptionMetadata(intermediateManifest.getMainAttributes(), encryptionMetadata);

        ByteArrayOutputStream intermediate = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(intermediate, intermediateManifest)) {
            for (BackupProvider provider : createBackupProviders(CURRENT_VERSION, cryptoService)) {
                provider.exportConfiguration(jarStream);
                result.addWarnings(provider.getWarnings());
            }
        }

        List<ArchiveEntry> entries = readEntries(intermediate.toByteArray());
        metadata = metadata.withMac(computeMac(keys.authKey, attribs, metadata, encryptionMetadata, entries));
        metadata = metadata.withKeyCheck(createKeyCheck(cryptoService));

        Manifest manifest = new Manifest();
        attribs.addToAttributes(manifest.getMainAttributes());
        putAuthMetadata(manifest.getMainAttributes(), metadata);
        putEncryptionMetadata(manifest.getMainAttributes(), encryptionMetadata);

        ByteArrayOutputStream archiveOut = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(archiveOut, manifest)) {
            for (ArchiveEntry entry : entries) {
                JarEntry jarEntry = new JarEntry(entry.name);
                jarStream.putNextEntry(jarEntry);
                jarStream.write(entry.content);
                jarStream.closeEntry();
            }
        }
        byte[] archiveBytes = archiveOut.toByteArray();
        byte[] stateFingerprint = computeStateFingerprint();
        outputStream.write(archiveBytes);
        synchronized (this) {
            lastExport = new ExportProof(sha256(archiveBytes), stateFingerprint, clock.instant(),
                    List.copyOf(result.getWarnings()));
        }
        return result;
    }

    /**
     * Reads the manifest from the given InputStream and returns whether a password is required
     * to read the contained private keys or to authenticate the archive.
     * @param inputStream
     * @return
     * @throws IOException
     */
    public boolean requiresPassword(InputStream inputStream) throws IOException {
        return inspectBackup(inputStream).isPasswordRequired();
    }

    /**
     * Returns whether the backup archive is signed (v6 or v7).
     */
    public boolean isSigned(InputStream inputStream) throws IOException {
        return inspectBackup(inputStream).isSigned();
    }

    /**
     * Inspects a backup archive and returns its password requirement and signature flag.
     */
    public ConfigBackupReference inspectBackup(InputStream inputStream) throws IOException {
        byte[] archiveBytes = inputStream.readAllBytes();
        Archive archive = readArchive(archiveBytes);
        BackupAttributes attribs = getVerifiedAttributes(archive.manifest);
        validateArchiveFormat(attribs, archive);
        ConfigBackupReference reference = new ConfigBackupReference();
        int version = attribs.getVersion();
        if (version == VERSION_6_SIGNED || version == VERSION_7_ENCRYPTED) {
            reference.setPasswordRequired(true);
            reference.setSigned(true);
        } else {
            reference.setPasswordRequired(attribs.isPasswordRequired());
            reference.setSigned(false);
        }
        return reference;
    }

    /**
     * Verifies the configuration from the given InputStream. For versions 6 and 7 the signature is
     * always verified; keys are only decrypted if includeKeys is true. Unsigned legacy backups
     * are rejected unless allowUnsigned is true.
     * @param inputStream
     * @param password
     * @throws IOException
     */
    public ConfigBackupImportResult verifyConfiguration(InputStream inputStream, String password) throws IOException {
        return verifyConfiguration(inputStream, password, true, false);
    }

    public ConfigBackupImportResult verifyConfiguration(InputStream inputStream, String password,
                                                        boolean includeKeys, boolean allowUnsigned) throws IOException {
        ConfigBackupImportResult result = new ConfigBackupImportResult();
        byte[] archiveBytes = inputStream.readAllBytes();
        Archive archive = readArchive(archiveBytes);
        BackupAttributes attribs = getVerifiedAttributes(archive.manifest);
        validateArchiveFormat(attribs, archive);
        CryptoService providerCryptoService = prepareArchiveForReading(archive, attribs, password, includeKeys, allowUnsigned);
        Map<String, byte[]> entries = entriesByName(archive.entries);
        processProviders(archiveBytes, entries, attribs, providerCryptoService, true, result);
        return result;
    }

    public ConfigBackupImportResult verifyConfiguration(InputStream inputStream, String password, ConfigBackupReference reference) throws IOException {
        return verifyConfiguration(inputStream, password, reference.isIncludeKeys(), reference.isAllowUnsigned());
    }

    /**
     * Imports the configuration from the given InputStream. For versions 6 and 7 the signature is
     * always verified; keys are only decrypted if includeKeys is true. Unsigned legacy backups
     * are rejected unless allowUnsigned is true.
     * @param inputStream
     * @param password
     * @throws IOException
     */
    public ConfigBackupImportResult importConfiguration(InputStream inputStream, String password) throws IOException {
        return importConfiguration(inputStream, password, true, false);
    }

    public ConfigBackupImportResult importConfiguration(InputStream inputStream, String password,
                                                        boolean includeKeys, boolean allowUnsigned) throws IOException {
        ConfigBackupImportResult result = new ConfigBackupImportResult();
        byte[] archiveBytes = inputStream.readAllBytes();
        Archive archive = readArchive(archiveBytes);
        BackupAttributes attribs = getVerifiedAttributes(archive.manifest);
        validateArchiveFormat(attribs, archive);
        CryptoService providerCryptoService = prepareArchiveForReading(archive, attribs, password, includeKeys, allowUnsigned);
        Map<String, byte[]> entries = entriesByName(archive.entries);
        // Validate the complete archive (all providers, entries and cross-provider
        // references) before teardown or any mutation so rejected/corrupt archives
        // can never partially import or delete devices/users/profiles/settings.
        ConfigBackupImportResult validationResult = new ConfigBackupImportResult();
        processProviders(archiveBytes, entries, attribs, providerCryptoService, true, validationResult);
        try {
            restoreTeardownHook.run();
        } catch (RuntimeException e) {
            throw new IOException("Could not reset WireGuard state before restore", e);
        }
        processProviders(archiveBytes, entries, attribs, providerCryptoService, false, result);
        restoreReconcileHook.run();
        return result;
    }

    public ConfigBackupImportResult importConfiguration(InputStream inputStream, String password, ConfigBackupReference reference) throws IOException {
        return importConfiguration(inputStream, password, reference.isIncludeKeys(), reference.isAllowUnsigned());
    }

    /**
     * Verifies an externally stored export as the mandatory precondition for a factory reset.
     * The archive must be the exact current complete export produced by this server (verified by
     * digest and entry completeness), the mandatory password must authenticate and decrypt all
     * payloads including certificates and private keys, and the live configuration fingerprint
     * must still match the state at export time.
     *
     * @return a short-lived one-time verification token for the reset endpoint
     */
    public synchronized FactoryResetVerificationResult verifyConfigurationForFactoryReset(
            InputStream inputStream, String password) throws IOException {
        return verifyConfigurationForFactoryReset(inputStream.readAllBytes(), password);
    }

    public synchronized FactoryResetVerificationResult verifyConfigurationForFactoryReset(
            byte[] archiveBytes, String password) throws IOException {
        if (isBlank(password)) {
            throw new PasswordRequiredException("A non-empty backup password is required");
        }
        ExportProof proof = lastExport;
        if (proof == null) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.EXPORT_REQUIRED);
        }
        // A local entitlement is supplied by the appliance, not by a registration archive.
        // Keep the notice in the export result. All data loss warnings still block reset.
        if (proof.warnings.stream().anyMatch(w -> w.getId() != BackupWarning.Id.LICENSE_LOCAL_ONLY_NOT_BACKED_UP)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.EXPORT_INCOMPLETE);
        }
        Archive archive = readArchive(archiveBytes);
        BackupAttributes attribs = getVerifiedAttributes(archive.manifest);
        validateArchiveFormat(attribs, archive);
        if (attribs.getVersion() != CURRENT_VERSION) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.EXPORT_INCOMPLETE);
        }
        List<String> entryNames = archive.entries.stream().map(entry -> entry.name).collect(Collectors.toList());
        if (!entryNames.equals(CURRENT_ENTRY_NAMES)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.MISSING_COMPONENTS);
        }
        if (!MessageDigest.isEqual(sha256(archiveBytes), proof.archiveDigest)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.EXPORT_MISMATCH);
        }
        CryptoService providerCryptoService = prepareArchiveForReading(archive, attribs, password, true, false);
        ConfigBackupImportResult verifyResult = new ConfigBackupImportResult();
        processProviders(archiveBytes, entriesByName(archive.entries), attribs, providerCryptoService, true, verifyResult);
        if (verifyResult.hasWarnings()) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.EXPORT_INCOMPLETE);
        }
        byte[] currentFingerprint = computeStateFingerprint();
        if (!MessageDigest.isEqual(currentFingerprint, proof.stateFingerprint)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.CONFIGURATION_CHANGED);
        }
        String token = UUID.randomUUID().toString();
        Instant expiresAt = clock.instant().plus(RESET_VERIFICATION_TTL);
        resetTokens.put(token, new ResetVerificationToken(proof.archiveDigest.clone(),
                currentFingerprint.clone(), expiresAt));
        return new FactoryResetVerificationResult(token, expiresAt.toEpochMilli());
    }

    /**
     * Consumes and validates the one-time proof issued by
     * {@link #verifyConfigurationForFactoryReset(InputStream, String)}. A configuration change
     * after verification blocks the reset as well.
     */
    public synchronized void consumeFactoryResetVerificationToken(String token) throws IOException {
        if (isBlank(token)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.VERIFICATION_REQUIRED);
        }
        ResetVerificationToken verification = resetTokens.get(token);
        if (verification == null) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.VERIFICATION_REQUIRED);
        }
        resetTokens.remove(token);
        if (!verification.expiresAt.isAfter(clock.instant())) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.VERIFICATION_EXPIRED);
        }
        ExportProof proof = lastExport;
        if (proof == null || !MessageDigest.isEqual(proof.archiveDigest, verification.archiveDigest)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.VERIFICATION_REQUIRED);
        }
        byte[] currentFingerprint = computeStateFingerprint();
        if (!MessageDigest.isEqual(currentFingerprint, verification.stateFingerprint)
                || !MessageDigest.isEqual(currentFingerprint, proof.stateFingerprint)) {
            throw new FactoryResetVerificationException(FactoryResetVerificationException.CONFIGURATION_CHANGED);
        }
    }

    /**
     * Revokes an unused verification token, e.g. when the user cancels the reset flow.
     * Unknown, expired or blank tokens are ignored.
     */
    public synchronized void revokeFactoryResetVerificationToken(String token) {
        if (!isBlank(token)) {
            resetTokens.remove(token);
        }
    }

    /**
     * Computes a deterministic fingerprint of all backed-up configuration data. Providers are run
     * with a deterministic in-memory crypto service so that random encryption IVs/salts do not
     * change the fingerprint while any configuration change does.
     */
    private byte[] computeStateFingerprint() throws IOException {
        DeterministicCryptoService deterministicCrypto = new DeterministicCryptoService();
        ByteArrayOutputStream deterministicArchive = new ByteArrayOutputStream();
        try (JarOutputStream jarStream = new JarOutputStream(deterministicArchive)) {
            for (BackupProvider provider : createBackupProviders(CURRENT_VERSION, deterministicCrypto)) {
                provider.exportConfiguration(jarStream);
            }
        }
        MessageDigest digest = sha256Digest();
        try (JarInputStream jarStream = new JarInputStream(
                new ByteArrayInputStream(deterministicArchive.toByteArray()))) {
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                byte[] content = normalizeFingerprintContent(entry.getName(), jarStream.readAllBytes());
                updateLengthPrefixed(digest, entry.getName().getBytes(StandardCharsets.UTF_8));
                updateLengthPrefixed(digest, content);
            }
        }
        return digest.digest();
    }

    /**
     * Removes runtime-only device fields (lastSeen, online state and the transient
     * isCurrentDevice flag) from backup payloads before fingerprinting. Network traffic
     * updates these fields continuously, so they must not block a factory reset as
     * "configuration changed" even though the exported data still contains them.
     */
    private byte[] normalizeFingerprintContent(String entryName, byte[] content) {
        try {
            JsonNode tree = FINGERPRINT_MAPPER.readTree(content);
            if (tree == null) {
                return content;
            }
            // The blocker service refreshes timestamps and runtime update state even when the
            // rules are unchanged. Ignore only this metadata on direct blocker entries. Keep
            // the actual archive intact and keep hashing enabled, rules, contents and settings.
            if (BlockersBackupProvider.BLOCKERS_ENTRY.equals(entryName) && tree.path("blockers").isArray()) {
                for (JsonNode blocker : tree.path("blockers")) {
                    if (blocker instanceof ObjectNode) {
                        ((ObjectNode) blocker).remove(VOLATILE_BLOCKER_FINGERPRINT_FIELDS);
                    }
                }
            }
            // WireGuard provider runtime fields are re-derived on start and
            // can change between backup export and factory-reset verification.
            // Never let CONNECTED/DEGRADED/ERROR transitions change the
            // configuration fingerprint.
            if (WireGuardBackupProvider.WIREGUARD_ENTRY.equals(entryName)
                    && tree.get("provider") instanceof ObjectNode) {
                ObjectNode provider = (ObjectNode) tree.get("provider");
                provider.remove("activeProfileId");
                provider.remove("runtimeState");
            }
            removeVolatileFields(tree);
            return FINGERPRINT_MAPPER.writeValueAsBytes(tree);
        } catch (IOException e) {
            return content;
        }
    }

    private void removeVolatileFields(JsonNode node) {
        if (node instanceof ObjectNode) {
            ObjectNode object = (ObjectNode) node;
            for (String field : VOLATILE_FINGERPRINT_FIELDS) {
                object.remove(field);
            }
            object.elements().forEachRemaining(this::removeVolatileFields);
        } else if (node != null && node.isArray()) {
            node.elements().forEachRemaining(this::removeVolatileFields);
        }
    }

    private byte[] sha256(byte[] data) {
        return sha256Digest().digest(data);
    }

    private MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new EblockerException("SHA-256 is not available", e);
        }
    }

    private void updateLengthPrefixed(MessageDigest digest, byte[] bytes) {
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }

    private CryptoService prepareArchiveForReading(Archive archive, BackupAttributes attribs,
                                                   @Nullable String password, boolean includeKeys,
                                                   boolean allowUnsigned) throws IOException {
        int version = attribs.getVersion();
        if (version == VERSION_7_ENCRYPTED) {
            if (isBlank(password)) {
                throw new PasswordRequiredException("The backup password is required to verify this backup");
            }
            if (!attribs.isPasswordRequired()) {
                throw new IntegrityCheckFailedException("Signed backup does not require a password");
            }
            Attributes mainAttributes = archive.manifest.getMainAttributes();
            validateMetadataAttributes(mainAttributes, true, true);
            AuthMetadata metadata = readAuthMetadata(mainAttributes);
            EncryptionMetadata encryptionMetadata = readEncryptionMetadata(mainAttributes);
            validateEncryptionMetadata(metadata, encryptionMetadata);
            DerivedKeys keys = deriveKeys(password, metadata.salt, metadata.iterations);
            CryptoService cryptoService = new BackupCryptoService(keys.encryptionKey);
            return verifySignedArchive(archive, attribs, metadata, encryptionMetadata, keys.authKey, cryptoService, includeKeys);
        }

        if (version == VERSION_6_SIGNED) {
            if (isBlank(password)) {
                throw new PasswordRequiredException("The backup password is required to verify this backup");
            }
            if (!attribs.isPasswordRequired()) {
                throw new IntegrityCheckFailedException("Signed backup does not require a password");
            }
            Attributes mainAttributes = archive.manifest.getMainAttributes();
            validateMetadataAttributes(mainAttributes, true, false);
            AuthMetadata metadata = readAuthMetadata(mainAttributes);
            byte[] authKey = deriveAuthKey(password, metadata.salt, metadata.iterations);
            CryptoService cryptoService = createCryptoService(password);
            return verifySignedArchive(archive, attribs, metadata, null, authKey, cryptoService, includeKeys);
        }

        Attributes mainAttributes = archive.manifest.getMainAttributes();
        validateMetadataAttributes(mainAttributes, false, false);
        if (!allowUnsigned) {
            throw new UnsignedBackupRejectedException("Unsigned legacy backup archive rejected");
        }
        LOG.warn("Accepting unsigned legacy configuration backup (version {}) because allowUnsigned=true", version);
        if (!includeKeys) {
            return null;
        }
        return createCryptoService(password);
    }

    private CryptoService verifySignedArchive(Archive archive, BackupAttributes attribs,
                                              AuthMetadata metadata,
                                              @Nullable EncryptionMetadata encryptionMetadata,
                                              byte[] authKey, CryptoService cryptoService,
                                              boolean includeKeys) {
        boolean keyCheckValid = isKeyCheckValid(metadata.keyCheck, cryptoService);
        byte[] expectedMac = computeMac(authKey, attribs, metadata, encryptionMetadata, archive.entries);
        boolean macValid = MessageDigest.isEqual(expectedMac, metadata.mac);
        if (!macValid) {
            if (keyCheckValid) {
                throw new IntegrityCheckFailedException("Backup archive integrity check failed");
            }
            throw new DecryptionFailedException("Invalid backup password");
        }
        if (!keyCheckValid) {
            throw new IntegrityCheckFailedException("Backup archive key check failed");
        }
        return includeKeys ? cryptoService : null;
    }

    /**
     * Explicit backup format detection and full entry audit. Must run before
     * any provider or archive mutation. Distinguishes Shedowe v1-v5 legacy,
     * v6 signed and v7 encrypted archives from the legacy fork's version 6
     * "with WireGuard" format (wireGuard.json), and rejects unknown/ambiguous
     * formats and foreign or extra WireGuard entries.
     */
    private void validateArchiveFormat(BackupAttributes attribs, Archive archive) {
        int version = attribs.getVersion();
        Attributes mainAttributes = archive.manifest.getMainAttributes();
        boolean hasClassicWireGuardEntry = false;
        for (ArchiveEntry entry : archive.entries) {
            if (isClassicWireGuardEntry(entry.name)) {
                hasClassicWireGuardEntry = true;
                break;
            }
        }
        boolean hasAuthMetadata = hasAttributePrefix(mainAttributes, AUTH_ATTRIBUTE_PREFIX);
        boolean hasEncryptionMetadata = hasAttributePrefix(mainAttributes, ENCRYPTION_ATTRIBUTE_PREFIX);
        if (hasClassicWireGuardEntry) {
            if (version == VERSION_6_SIGNED && !hasAuthMetadata) {
                throw new UnsupportedBackupFormatException(
                        "Classic WireGuard v6 backup format is not supported (legacy wireGuard.json archive)");
            }
            throw new UnsupportedBackupFormatException(
                    "Unsupported foreign WireGuard entry wireGuard.json in backup archive");
        }
        if (version == VERSION_6_SIGNED && !hasAuthMetadata && !hasEncryptionMetadata) {
            throw new UnsupportedBackupFormatException(
                    "Unknown version 6 backup format without authentication metadata");
        }
        if (version == VERSION_7_ENCRYPTED && !hasAuthMetadata) {
            throw new UnsupportedBackupFormatException(
                    "Unknown version 7 backup format without authentication metadata");
        }
        // Downgraded/tampered archives that carry metadata not allowed for their
        // version are rejected with the established integrity error in
        // prepareArchiveForReading; do not mask it with the entry audit.
        if (version <= VERSION_5_FULL && (hasAuthMetadata || hasEncryptionMetadata)) {
            return;
        }
        if (version == VERSION_6_SIGNED && hasEncryptionMetadata) {
            return;
        }
        validateArchiveEntries(version, archive.entries);
    }

    private void validateArchiveEntries(int version, List<ArchiveEntry> entries) {
        List<String> allowed = allowedEntryNames(version);
        Set<String> seen = new HashSet<>();
        int lastIndex = -1;
        for (ArchiveEntry entry : entries) {
            if (entry.name == null || entry.name.isEmpty()) {
                throw new CorruptedBackupException("Backup contains an entry without a name");
            }
            if (entry.name.endsWith("/")) {
                throw new CorruptedBackupException("Backup contains a directory entry: " + entry.name);
            }
            if (!seen.add(entry.name)) {
                throw new CorruptedBackupException("Backup contains a duplicate entry: " + entry.name);
            }
            if (!allowed.contains(entry.name)) {
                if (WireGuardBackupProvider.WIREGUARD_ENTRY.equals(entry.name)) {
                    throw new UnsupportedBackupFormatException(
                            "WireGuard backup entry is not supported in backup version " + version);
                }
                throw new UnsupportedBackupFormatException("Unsupported backup entry: " + entry.name);
            }
            int index = allowed.indexOf(entry.name);
            if (index <= lastIndex) {
                throw new CorruptedBackupException("Backup entries are out of order: " + entry.name);
            }
            lastIndex = index;
        }
    }

    private List<String> allowedEntryNames(int version) {
        switch (version) {
            case VERSION_1_ONLY_APP_MODULES:
                return VERSION_1_ENTRY_NAMES;
            case VERSION_2_APP_MODULES_AND_DEVICES:
                return VERSION_2_ENTRY_NAMES;
            case VERSION_3_APP_MODULES_DEVICES_TOR:
                return VERSION_3_ENTRY_NAMES;
            case VERSION_4_WITH_KEYS:
                return VERSION_4_ENTRY_NAMES;
            case VERSION_5_FULL:
            case VERSION_6_SIGNED:
                return LEGACY_FULL_ENTRY_NAMES;
            case VERSION_7_ENCRYPTED:
                return CURRENT_ENTRY_NAMES;
            default:
                throw new UnsupportedBackupVersionException(version);
        }
    }

    private static boolean isClassicWireGuardEntry(String name) {
        if (name == null) {
            return false;
        }
        String normalized = name.replace('\\', '/').toLowerCase(Locale.ROOT);
        return normalized.equals(CLASSIC_WIREGUARD_ENTRY.toLowerCase(Locale.ROOT))
                || normalized.equals("wireguard.json")
                || normalized.endsWith("/wireguard.json");
    }

    private static boolean hasAttributePrefix(Attributes attributes, String prefix) {
        for (Object key : attributes.keySet()) {
            if (key != null && key.toString().startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, byte[]> entriesByName(List<ArchiveEntry> entries) {
        Map<String, byte[]> map = new LinkedHashMap<>();
        for (ArchiveEntry entry : entries) {
            map.putIfAbsent(entry.name, entry.content);
        }
        return map;
    }

    private void processProviders(byte[] archiveBytes, Map<String, byte[]> entriesByName, BackupAttributes attribs,
                                  @Nullable CryptoService cryptoService,
                                  boolean verify, ConfigBackupImportResult result) throws IOException {
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(archiveBytes))) {
            if (jarStream.getManifest() == null) {
                throw new CorruptedBackupException("Missing manifest file");
            }
            for (BackupProvider provider : createBackupProviders(attribs.getVersion(), cryptoService)) {
                provider.setArchiveEntries(entriesByName);
                long start = System.currentTimeMillis();
                if (verify) {
                    provider.verifyConfiguration(jarStream, attribs.getSchemaVersion());
                } else {
                    provider.importConfiguration(jarStream, attribs.getSchemaVersion());
                    if (provider.isSessionInvalidated()) {
                        result.setSessionInvalidated(true);
                    }
                }
                long elapsed = System.currentTimeMillis() - start;
                result.addWarnings(provider.getWarnings());
                if (!verify) {
                    STATUS.info("Configuration backup imported by {} in {}ms", provider.getClass().getSimpleName(), elapsed);
                }
            }
        } catch (CorruptedBackupException | UnsupportedBackupVersionException | UnsupportedBackupFormatException
                 | IntegrityCheckFailedException
                 | UnsignedBackupRejectedException | PasswordRequiredException | DecryptionFailedException e) {
            throw e;
        } catch (ZipException | EOFException e) {
            throw new CorruptedBackupException("Corrupted backup archive: " + e.getMessage());
        } catch (JsonProcessingException e) {
            if (isCausedByCryptoException(e)) {
                throw new DecryptionFailedException("Could not decrypt backup entry");
            }
            throw new CorruptedBackupException("Malformed backup entry: " + e.getOriginalMessage());
        } catch (IOException e) {
            throw e;
        }
    }

    private boolean isCausedByCryptoException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof CryptoException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private Archive readArchive(byte[] archiveBytes) {
        validateZipStructure(archiveBytes);
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(archiveBytes))) {
            Manifest manifest = jarStream.getManifest();
            if (manifest == null) {
                throw new CorruptedBackupException("Missing manifest file");
            }
            List<ArchiveEntry> entries = new ArrayList<>();
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                byte[] content = jarStream.readAllBytes();
                entries.add(new ArchiveEntry(entry.getName(), content));
            }
            return new Archive(manifest, entries);
        } catch (CorruptedBackupException e) {
            throw e;
        } catch (ZipException | EOFException | IllegalArgumentException e) {
            throw new CorruptedBackupException("Corrupted backup archive: " + e.getMessage());
        } catch (IOException e) {
            throw new CorruptedBackupException("Corrupted backup archive: " + e.getMessage());
        }
    }

    private List<ArchiveEntry> readEntries(byte[] archiveBytes) {
        validateZipStructure(archiveBytes);
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(archiveBytes))) {
            if (jarStream.getManifest() == null) {
                throw new CorruptedBackupException("Missing manifest file");
            }
            List<ArchiveEntry> entries = new ArrayList<>();
            JarEntry entry;
            while ((entry = jarStream.getNextJarEntry()) != null) {
                entries.add(new ArchiveEntry(entry.getName(), jarStream.readAllBytes()));
            }
            return entries;
        } catch (IOException e) {
            throw new CorruptedBackupException("Could not read backup entries: " + e.getMessage());
        }
    }

    private void validateZipStructure(byte[] data) {
        if (data.length < 22) {
            throw new CorruptedBackupException("Backup archive is empty or truncated");
        }
        int minPos = Math.max(0, data.length - 22 - 0xFFFF);
        int eocd = -1;
        for (int i = data.length - 22; i >= minPos; i--) {
            if (data[i] == 0x50 && data[i + 1] == 0x4b && data[i + 2] == 0x05 && data[i + 3] == 0x06) {
                eocd = i;
                break;
            }
        }
        if (eocd < 0) {
            throw new CorruptedBackupException("Backup archive has no ZIP end of central directory");
        }
        long cdSize = readUInt32LE(data, eocd + 12);
        long cdOffset = readUInt32LE(data, eocd + 16);
        int commentLength = readUInt16LE(data, eocd + 20);
        if (eocd + 22L + commentLength > data.length) {
            throw new CorruptedBackupException("Backup archive comment is truncated");
        }
        if (cdOffset + cdSize > eocd) {
            throw new CorruptedBackupException("Backup archive central directory is out of bounds");
        }
        if (cdSize > 0) {
            if (cdOffset + 4 > data.length
                    || data[(int) cdOffset] != 0x50 || data[(int) cdOffset + 1] != 0x4b
                    || data[(int) cdOffset + 2] != 0x01 || data[(int) cdOffset + 3] != 0x02) {
                throw new CorruptedBackupException("Backup archive central directory is corrupted");
            }
        }
    }

    private static long readUInt32LE(byte[] data, int offset) {
        return (data[offset] & 0xFFL)
                | ((data[offset + 1] & 0xFFL) << 8)
                | ((data[offset + 2] & 0xFFL) << 16)
                | ((data[offset + 3] & 0xFFL) << 24);
    }

    private static int readUInt16LE(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private AuthMetadata readAuthMetadata(Attributes attributes) {
        String algorithm = attributes.getValue(AUTH_ALGORITHM_ATTRIBUTE);
        String kdf = attributes.getValue(AUTH_KDF_ATTRIBUTE);
        String iterationsValue = attributes.getValue(AUTH_ITERATIONS_ATTRIBUTE);
        String saltValue = attributes.getValue(AUTH_SALT_ATTRIBUTE);
        String macValue = attributes.getValue(AUTH_MAC_ATTRIBUTE);
        String keyCheck = attributes.getValue(AUTH_KEY_CHECK_ATTRIBUTE);
        if (algorithm == null || kdf == null || iterationsValue == null || saltValue == null
                || macValue == null || keyCheck == null) {
            throw new IntegrityCheckFailedException("Missing backup authentication metadata");
        }
        if (!AUTH_ALGORITHM.equals(algorithm) || !AUTH_KDF.equals(kdf)) {
            throw new IntegrityCheckFailedException("Unsupported backup authentication algorithm");
        }
        int iterations;
        try {
            iterations = Integer.parseInt(iterationsValue.trim());
        } catch (NumberFormatException e) {
            throw new IntegrityCheckFailedException("Invalid backup authentication iterations");
        }
        if (iterations < MIN_AUTH_ITERATIONS || iterations > MAX_AUTH_ITERATIONS) {
            throw new IntegrityCheckFailedException("Invalid backup authentication iteration count");
        }
        byte[] authSalt;
        byte[] mac;
        try {
            authSalt = Base64.getDecoder().decode(saltValue);
            mac = Base64.getDecoder().decode(macValue);
        } catch (IllegalArgumentException e) {
            throw new IntegrityCheckFailedException("Invalid backup authentication metadata encoding");
        }
        if (authSalt.length < MIN_AUTH_SALT_LENGTH) {
            throw new IntegrityCheckFailedException("Invalid backup authentication salt");
        }
        if (mac.length != 32) {
            throw new IntegrityCheckFailedException("Invalid backup authentication MAC");
        }
        return new AuthMetadata(algorithm, kdf, iterations, authSalt, mac, keyCheck);
    }

    private void putAuthMetadata(Attributes attributes, AuthMetadata metadata) {
        attributes.putValue(AUTH_ALGORITHM_ATTRIBUTE, metadata.algorithm);
        attributes.putValue(AUTH_KDF_ATTRIBUTE, metadata.kdf);
        attributes.putValue(AUTH_ITERATIONS_ATTRIBUTE, String.valueOf(metadata.iterations));
        attributes.putValue(AUTH_SALT_ATTRIBUTE, Base64.getEncoder().encodeToString(metadata.salt));
        if (metadata.mac != null) {
            attributes.putValue(AUTH_MAC_ATTRIBUTE, Base64.getEncoder().encodeToString(metadata.mac));
        }
        if (metadata.keyCheck != null) {
            attributes.putValue(AUTH_KEY_CHECK_ATTRIBUTE, metadata.keyCheck);
        }
    }

    private EncryptionMetadata readEncryptionMetadata(Attributes attributes) {
        String algorithm = attributes.getValue(ENCRYPTION_ALGORITHM_ATTRIBUTE);
        String kdf = attributes.getValue(ENCRYPTION_KDF_ATTRIBUTE);
        String iterationsValue = attributes.getValue(ENCRYPTION_ITERATIONS_ATTRIBUTE);
        String saltValue = attributes.getValue(ENCRYPTION_SALT_ATTRIBUTE);
        if (algorithm == null || kdf == null || iterationsValue == null || saltValue == null) {
            throw new IntegrityCheckFailedException("Missing backup encryption metadata");
        }
        if (!ENCRYPTION_ALGORITHM.equals(algorithm) || !ENCRYPTION_KDF.equals(kdf)) {
            throw new IntegrityCheckFailedException("Unsupported backup encryption algorithm");
        }
        int iterations;
        try {
            iterations = Integer.parseInt(iterationsValue.trim());
        } catch (NumberFormatException e) {
            throw new IntegrityCheckFailedException("Invalid backup encryption iterations");
        }
        if (iterations < MIN_AUTH_ITERATIONS || iterations > MAX_AUTH_ITERATIONS) {
            throw new IntegrityCheckFailedException("Invalid backup encryption iteration count");
        }
        byte[] encryptionSalt;
        try {
            encryptionSalt = Base64.getDecoder().decode(saltValue);
        } catch (IllegalArgumentException e) {
            throw new IntegrityCheckFailedException("Invalid backup encryption metadata encoding");
        }
        if (encryptionSalt.length < MIN_AUTH_SALT_LENGTH) {
            throw new IntegrityCheckFailedException("Invalid backup encryption salt");
        }
        return new EncryptionMetadata(algorithm, kdf, iterations, encryptionSalt);
    }

    private void validateEncryptionMetadata(AuthMetadata authMetadata, EncryptionMetadata encryptionMetadata) {
        if (encryptionMetadata.iterations != authMetadata.iterations
                || !MessageDigest.isEqual(encryptionMetadata.salt, authMetadata.salt)) {
            throw new IntegrityCheckFailedException("Backup encryption metadata does not match authentication metadata");
        }
    }

    private void validateMetadataAttributes(Attributes attributes, boolean allowAuth, boolean allowEncryption) {
        for (Object key : attributes.keySet()) {
            if (!(key instanceof Attributes.Name)) {
                continue;
            }
            String name = ((Attributes.Name) key).toString();
            if (name.startsWith(AUTH_ATTRIBUTE_PREFIX)) {
                if (!allowAuth || !AUTH_METADATA_ATTRIBUTES.contains(name)) {
                    throw new IntegrityCheckFailedException("Unexpected backup authentication metadata attribute: " + name);
                }
            } else if (name.startsWith(ENCRYPTION_ATTRIBUTE_PREFIX)) {
                if (!allowEncryption || !ENCRYPTION_METADATA_ATTRIBUTES.contains(name)) {
                    throw new IntegrityCheckFailedException("Unexpected backup encryption metadata attribute: " + name);
                }
            }
        }
    }

    private void putEncryptionMetadata(Attributes attributes, EncryptionMetadata metadata) {
        attributes.putValue(ENCRYPTION_ALGORITHM_ATTRIBUTE, metadata.algorithm);
        attributes.putValue(ENCRYPTION_KDF_ATTRIBUTE, metadata.kdf);
        attributes.putValue(ENCRYPTION_ITERATIONS_ATTRIBUTE, String.valueOf(metadata.iterations));
        attributes.putValue(ENCRYPTION_SALT_ATTRIBUTE, Base64.getEncoder().encodeToString(metadata.salt));
    }

    private byte[] generateSalt() {
        byte[] generated = new byte[AUTH_SALT_LENGTH];
        RANDOM.nextBytes(generated);
        return generated;
    }

    private byte[] deriveAuthKey(String password, byte[] authSalt, int iterations) {
        PBEKeySpec keySpec = new PBEKeySpec(password.toCharArray(), authSalt, iterations, AUTH_KEY_LENGTH_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(AUTH_KDF);
            return factory.generateSecret(keySpec).getEncoded();
        } catch (Exception e) {
            throw new EblockerException("Could not derive backup authentication key", e);
        } finally {
            keySpec.clearPassword();
        }
    }

    private DerivedKeys deriveKeys(String password, byte[] salt, int iterations) {
        byte[] masterKey = deriveAuthKey(password, salt, iterations);
        try {
            byte[] authKey = hmacSha256(masterKey, AUTH_KEY_LABEL);
            byte[] encryptionKey = hmacSha256(masterKey, ENCRYPTION_KEY_LABEL);
            return new DerivedKeys(authKey, encryptionKey);
        } finally {
            Arrays.fill(masterKey, (byte) 0);
        }
    }

    private byte[] hmacSha256(byte[] key, byte[] label) {
        try {
            Mac mac = Mac.getInstance(AUTH_ALGORITHM);
            mac.init(new SecretKeySpec(key, AUTH_ALGORITHM));
            return mac.doFinal(label);
        } catch (Exception e) {
            throw new EblockerException("Could not derive backup key", e);
        }
    }

    private byte[] computeMac(byte[] authKey, BackupAttributes attribs, AuthMetadata metadata,
                              @Nullable EncryptionMetadata encryptionMetadata, List<ArchiveEntry> entries) {
        try {
            Mac mac = Mac.getInstance(AUTH_ALGORITHM);
            mac.init(new SecretKeySpec(authKey, AUTH_ALGORITHM));
            mac.update(canonicalManifest(attribs, metadata, encryptionMetadata));
            for (ArchiveEntry entry : entries) {
                updateLengthPrefixed(mac, entry.name.getBytes(StandardCharsets.UTF_8));
                updateLengthPrefixed(mac, entry.content);
            }
            return mac.doFinal();
        } catch (Exception e) {
            throw new EblockerException("Could not compute backup authentication MAC", e);
        }
    }

    private byte[] canonicalManifest(BackupAttributes attribs, AuthMetadata metadata,
                                     @Nullable EncryptionMetadata encryptionMetadata) {
        StringBuilder canonical = new StringBuilder();
        canonical.append("eBlocker-Backup-Version=").append(attribs.getVersion()).append("\n")
                .append("Schema-Version=").append(attribs.getSchemaVersion()).append("\n")
                .append("Password-Required=").append(attribs.isPasswordRequired()).append("\n")
                .append(AUTH_ALGORITHM_ATTRIBUTE).append('=').append(metadata.algorithm).append("\n")
                .append(AUTH_KDF_ATTRIBUTE).append('=').append(metadata.kdf).append("\n")
                .append(AUTH_ITERATIONS_ATTRIBUTE).append('=').append(metadata.iterations).append("\n")
                .append(AUTH_SALT_ATTRIBUTE).append('=').append(Base64.getEncoder().encodeToString(metadata.salt)).append("\n");
        if (encryptionMetadata != null) {
            canonical.append(ENCRYPTION_ALGORITHM_ATTRIBUTE).append('=').append(encryptionMetadata.algorithm).append("\n")
                    .append(ENCRYPTION_KDF_ATTRIBUTE).append('=').append(encryptionMetadata.kdf).append("\n")
                    .append(ENCRYPTION_ITERATIONS_ATTRIBUTE).append('=').append(encryptionMetadata.iterations).append("\n")
                    .append(ENCRYPTION_SALT_ATTRIBUTE).append('=').append(Base64.getEncoder().encodeToString(encryptionMetadata.salt)).append("\n");
        }
        return canonical.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void updateLengthPrefixed(Mac mac, byte[] bytes) {
        mac.update((byte) (bytes.length >>> 24));
        mac.update((byte) (bytes.length >>> 16));
        mac.update((byte) (bytes.length >>> 8));
        mac.update((byte) bytes.length);
        mac.update(bytes);
    }

    private String createKeyCheck(CryptoService cryptoService) throws IOException {
        try {
            EncryptedData encrypted = cryptoService.encrypt(KEY_CHECK_MARKER);
            Base64.Encoder encoder = Base64.getEncoder();
            return encoder.encodeToString(encrypted.getInitializationVector())
                    + ":" + encoder.encodeToString(encrypted.getCipherText());
        } catch (CryptoException e) {
            throw new IOException("Could not create backup key check", e);
        }
    }

    private boolean isKeyCheckValid(String keyCheck, @Nullable CryptoService cryptoService) {
        if (keyCheck == null || cryptoService == null) {
            return false;
        }
        String[] parts = keyCheck.split(":", -1);
        if (parts.length != 2) {
            return false;
        }
        try {
            byte[] iv = Base64.getDecoder().decode(parts[0]);
            byte[] cipherText = Base64.getDecoder().decode(parts[1]);
            byte[] decrypted = cryptoService.decrypt(new EncryptedData(iv, cipherText));
            return MessageDigest.isEqual(KEY_CHECK_MARKER, decrypted);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }

    CryptoService createCryptoService(String password) throws IOException {
        if (password == null) {
            return null;
        }
        try {
            return CryptoServiceFactory.getInstance().setSaltedPassword(password.toCharArray(), LEGACY_CRYPTO_SALT).build();
        } catch (Exception e) {
            LOG.error("Could not create CryptoService");
            throw new IOException("Could not create CryptoService", e);
        }
    }

    private BackupAttributes getVerifiedAttributes(Manifest manifest) {
        if (manifest == null) {
            throw new CorruptedBackupException("Missing manifest file");
        }
        BackupAttributes attribs = new BackupAttributes(manifest.getMainAttributes());
        int version = attribs.getVersion();
        if (version < MIN_VERSION || version > MAX_VERSION) {
            throw new UnsupportedBackupVersionException(version);
        }
        return attribs;
    }

    BackupAttributes getBackupAttributes(boolean passwordRequired) {
        return new BackupAttributes(CURRENT_VERSION, Integer.parseInt(dataSource.getVersion()), passwordRequired);
    }

    private static class Archive {
        private final Manifest manifest;
        private final List<ArchiveEntry> entries;

        private Archive(Manifest manifest, List<ArchiveEntry> entries) {
            this.manifest = manifest;
            this.entries = entries;
        }
    }

    private static class ArchiveEntry {
        private final String name;
        private final byte[] content;

        private ArchiveEntry(String name, byte[] content) {
            this.name = name;
            this.content = content;
        }
    }

    private static class EncryptionMetadata {
        private final String algorithm;
        private final String kdf;
        private final int iterations;
        private final byte[] salt;

        private EncryptionMetadata(String algorithm, String kdf, int iterations, byte[] salt) {
            this.algorithm = algorithm;
            this.kdf = kdf;
            this.iterations = iterations;
            this.salt = salt;
        }
    }

    private static class DerivedKeys {
        private final byte[] authKey;
        private final byte[] encryptionKey;

        private DerivedKeys(byte[] authKey, byte[] encryptionKey) {
            this.authKey = authKey;
            this.encryptionKey = encryptionKey;
        }
    }

    private static class ExportProof {
        private final byte[] archiveDigest;
        private final byte[] stateFingerprint;
        private final Instant createdAt;
        private final List<org.eblocker.server.common.data.backup.BackupWarning> warnings;

        private ExportProof(byte[] archiveDigest, byte[] stateFingerprint, Instant createdAt,
                            List<org.eblocker.server.common.data.backup.BackupWarning> warnings) {
            this.archiveDigest = archiveDigest;
            this.stateFingerprint = stateFingerprint;
            this.createdAt = createdAt;
            this.warnings = warnings;
        }
    }

    private static class ResetVerificationToken {
        private final byte[] archiveDigest;
        private final byte[] stateFingerprint;
        private final Instant expiresAt;

        private ResetVerificationToken(byte[] archiveDigest, byte[] stateFingerprint, Instant expiresAt) {
            this.archiveDigest = archiveDigest;
            this.stateFingerprint = stateFingerprint;
            this.expiresAt = expiresAt;
        }
    }

    /**
     * Deterministic, non-secret CryptoService used only to fingerprint current configuration
     * data in memory. It never persists ciphertext and cannot decrypt.
     */
    private static class DeterministicCryptoService implements CryptoService {
        private static final byte[] KEY = "eBlocker-Backup-Fingerprint-v1".getBytes(StandardCharsets.UTF_8);
        private static final int IV_LENGTH = 12;

        @Override
        public EncryptedData encrypt(byte[] data) throws CryptoException {
            if (data == null) {
                throw new CryptoException("Cannot fingerprint null backup data");
            }
            byte[] iv = new byte[IV_LENGTH];
            byte[] cipherText = new byte[data.length];
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                int offset = 0;
                int counter = 0;
                while (offset < data.length) {
                    digest.update(KEY);
                    digest.update((byte) (counter >>> 24));
                    digest.update((byte) (counter >>> 16));
                    digest.update((byte) (counter >>> 8));
                    digest.update((byte) counter);
                    byte[] block = digest.digest();
                    for (int i = 0; i < block.length && offset < data.length; i++, offset++) {
                        cipherText[offset] = (byte) (data[offset] ^ block[i]);
                    }
                    counter++;
                }
            } catch (NoSuchAlgorithmException e) {
                throw new CryptoException("Could not fingerprint backup data", e);
            }
            return new EncryptedData(iv, cipherText);
        }

        @Override
        public byte[] decrypt(EncryptedData encryptedData) throws CryptoException {
            throw new CryptoException("Fingerprint crypto service cannot decrypt");
        }
    }

    private static class AuthMetadata {
        private final String algorithm;
        private final String kdf;
        private final int iterations;
        private final byte[] salt;
        private final byte[] mac;
        private final String keyCheck;

        private AuthMetadata(String algorithm, String kdf, int iterations, byte[] salt, byte[] mac, String keyCheck) {
            this.algorithm = algorithm;
            this.kdf = kdf;
            this.iterations = iterations;
            this.salt = salt;
            this.mac = mac;
            this.keyCheck = keyCheck;
        }

        private AuthMetadata withMac(byte[] mac) {
            return new AuthMetadata(algorithm, kdf, iterations, salt, mac, keyCheck);
        }

        private AuthMetadata withKeyCheck(String keyCheck) {
            return new AuthMetadata(algorithm, kdf, iterations, salt, mac, keyCheck);
        }
    }
}
