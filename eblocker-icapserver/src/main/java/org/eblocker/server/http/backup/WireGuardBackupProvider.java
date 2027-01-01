package org.eblocker.server.http.backup;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.inject.assistedinject.Assisted;
import com.google.inject.assistedinject.AssistedInject;
import org.eblocker.crypto.CryptoService;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.WireGuardProviderService;
import org.eblocker.server.http.service.WireGuardServerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

/**
 * Backs up and restores the developer WireGuard experiment (server + outgoing
 * provider) in v7 encrypted backups. Secrets are encrypted with the backup
 * password through {@code @JsonEncrypt} on the nested persisted models. A
 * passwordless import skips both blocks with warnings and leaves WireGuard
 * torn down (AUS / provider disabled).
 *
 * The entry name deliberately differs from the legacy fork format's
 * {@code eblocker-config/wireGuard.json}, which is rejected by the archive
 * format audit.
 */
public class WireGuardBackupProvider extends BackupProvider {
    private static final Logger LOG = LoggerFactory.getLogger(WireGuardBackupProvider.class);
    public static final String WIREGUARD_ENTRY = "eblocker-config/wireGuardState.json";
    public static final String BACKUP_FORMAT = "shedowe-wireguard-backup-v1";

    private final WireGuardServerService serverService;
    private final WireGuardProviderService providerService;
    private final DeviceService deviceService;

    @AssistedInject
    public WireGuardBackupProvider(WireGuardServerService serverService,
                                   WireGuardProviderService providerService,
                                   DeviceService deviceService,
                                   @Assisted @Nullable CryptoService cryptoService) {
        super(cryptoService);
        this.serverService = serverService;
        this.providerService = providerService;
        this.deviceService = deviceService;
    }

    @Override
    public void exportConfiguration(JarOutputStream outputStream) throws IOException {
        if (!canEncrypt()) {
            LOG.error("Cannot encrypt WireGuard configuration");
            throw new EncryptionUnavailableException("Cannot encrypt WireGuard configuration");
        }
        WireGuardBackup backup = new WireGuardBackup();
        backup.setFormat(BACKUP_FORMAT);
        backup.setServer(serverService == null ? null : serverService.exportBackupState());
        backup.setProvider(providerService == null ? null : providerService.exportBackupState());
        writeNextEntry(outputStream, WIREGUARD_ENTRY, objectMapper.writeValueAsBytes(backup));
    }

    @Override
    public void importConfiguration(JarInputStream inputStream, int schemaVersion) throws IOException {
        importConfiguration(inputStream, schemaVersion, false);
    }

    @Override
    public void verifyConfiguration(JarInputStream inputStream, int schemaVersion) throws IOException {
        importConfiguration(inputStream, schemaVersion, true);
    }

    private void importConfiguration(JarInputStream inputStream, int schemaVersion, boolean dryRun) throws IOException {
        JarEntry entry = inputStream.getNextJarEntry();
        if (entry == null) {
            // Older v7 backups without the WireGuard entry: nothing to restore;
            // the restore teardown hook already wiped any stale WireGuard state.
            return;
        }
        if (!WIREGUARD_ENTRY.equals(entry.getName())) {
            throw new CorruptedBackupException("Expected entry " + WIREGUARD_ENTRY + ", got " + entry.getName());
        }
        if (entry.isDirectory()) {
            throw new CorruptedBackupException("Entry " + WIREGUARD_ENTRY + " is a directory.");
        }
        if (!canDecrypt()) {
            inputStream.readAllBytes();
            addWarning(new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_NOT_IMPORTED));
            addWarning(new BackupWarning(BackupWarning.Id.NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED));
            return;
        }

        WireGuardBackup backup = objectMapper.readValue(inputStream, WireGuardBackup.class);
        if (backup == null) {
            throw new CorruptedBackupException("Deserialized WireGuard backup object is null");
        }
        if (!BACKUP_FORMAT.equals(backup.getFormat())) {
            throw new UnsupportedBackupFormatException("Unsupported WireGuard backup entry format");
        }
        validateBackup(backup);

        if (!dryRun) {
            if (serverService != null) {
                serverService.restoreBackupState(backup.getServer());
            }
            if (providerService != null) {
                providerService.restoreBackupState(backup.getProvider());
            }
        }
    }

    private void validateBackup(WireGuardBackup backup) {
        try {
            if (backup.getServer() != null && serverService != null) {
                serverService.validateBackupState(backup.getServer());
            }
            if (backup.getProvider() != null && providerService != null) {
                providerService.validateBackupState(backup.getProvider());
            }
        } catch (IllegalArgumentException e) {
            throw new CorruptedBackupException("Invalid WireGuard backup: " + e.getMessage());
        }

        WireGuardExperimentMode serverMode = parseServerMode(backup.getServer());
        Integer enabledProfileId = effectiveEnabledProviderProfileId(backup.getProvider());
        if (serverMode != WireGuardExperimentMode.AUS && enabledProfileId != null) {
            throw new CorruptedBackupException(
                    "WireGuard backup contains both an active server experiment and an enabled provider profile");
        }

        Map<String, DeviceFlags> devices = loadArchiveDevices();
        boolean usersEntryPresent = getArchiveEntries().containsKey(UsersBackupProvider.USERS_ENTRY);

        WireGuardServerBackup server = backup.getServer();
        if (server != null) {
            for (WireGuardPeer peer : server.getPeers()) {
                if (peer.getDeviceId() == null) {
                    continue;
                }
                if (usersEntryPresent && !devices.containsKey(peer.getDeviceId())) {
                    throw new CorruptedBackupException(
                            "WireGuard server backup references a device missing from the users backup");
                }
            }
        }

        WireGuardProviderBackup provider = backup.getProvider();
        if (provider != null) {
            for (WireGuardProviderProfile profile : provider.getProfiles()) {
                for (String deviceId : profile.getDeviceIds()) {
                    if (usersEntryPresent && !devices.containsKey(deviceId)) {
                        throw new CorruptedBackupException(
                                "WireGuard provider backup references a device missing from the users backup");
                    }
                    DeviceFlags flags = devices.get(deviceId);
                    if (flags != null) {
                        if (flags.tor) {
                            throw new CorruptedBackupException(
                                    "WireGuard provider backup assigns a device routed through Tor");
                        }
                        if (flags.vpn) {
                            throw new CorruptedBackupException(
                                    "WireGuard provider backup assigns a device using VPN Connect");
                        }
                    }
                }
            }
        }
    }

    private Integer effectiveEnabledProviderProfileId(@Nullable WireGuardProviderBackup providerBackup) {
        if (providerBackup == null) {
            return null;
        }
        if (providerBackup.getEnabledProfileId() != null) {
            return providerBackup.getEnabledProfileId();
        }
        for (WireGuardProviderProfile profile : providerBackup.getProfiles()) {
            if (profile != null && profile.isEnabled()) {
                return profile.getId();
            }
        }
        return null;
    }

    private WireGuardExperimentMode parseServerMode(@Nullable WireGuardServerBackup server) {
        if (server == null || server.getMode() == null || server.getMode().trim().isEmpty()) {
            return WireGuardExperimentMode.AUS;
        }
        try {
            return WireGuardExperimentMode.parse(server.getMode());
        } catch (IllegalArgumentException e) {
            throw new CorruptedBackupException("WireGuard server mode in backup is invalid");
        }
    }

    private Map<String, DeviceFlags> loadArchiveDevices() {
        Map<String, DeviceFlags> result = new LinkedHashMap<>();
        byte[] usersContent = getArchiveEntries().get(UsersBackupProvider.USERS_ENTRY);
        if (usersContent != null) {
            try {
                JsonNode root = objectMapper.readTree(usersContent);
                if (root == null || !root.isObject()) {
                    throw new CorruptedBackupException("Malformed users backup while validating WireGuard devices");
                }
                JsonNode devicesNode = root.get("devices");
                if (devicesNode != null && !devicesNode.isArray()) {
                    throw new CorruptedBackupException("Users backup devices are malformed while validating WireGuard devices");
                }
                if (devicesNode == null) {
                    return result;
                }
                for (JsonNode deviceNode : devicesNode) {
                    if (deviceNode == null || !deviceNode.isObject()) {
                        continue;
                    }
                    JsonNode idNode = deviceNode.get("id");
                    if (idNode == null || !idNode.isTextual()) {
                        continue;
                    }
                    boolean tor = deviceNode.path("routeThroughTor").asBoolean(false);
                    boolean vpn = deviceNode.hasNonNull("useVPNProfileID");
                    result.put(idNode.asText(), new DeviceFlags(tor, vpn));
                }
            } catch (CorruptedBackupException e) {
                throw e;
            } catch (IOException e) {
                throw new CorruptedBackupException(
                        "Malformed users backup while validating WireGuard devices");
            }
            return result;
        }
        if (deviceService != null) {
            try {
                Collection<Device> current = deviceService.getDevices(false);
                if (current != null) {
                    for (Device device : current) {
                        if (device == null || device.getId() == null) {
                            continue;
                        }
                        result.put(device.getId(), new DeviceFlags(
                                device.isRoutedThroughTor(), device.getUseVPNProfileID() != null));
                    }
                }
            } catch (RuntimeException ignored) {
                // Best effort fallback; the import-time restore revalidates devices.
            }
        }
        return result;
    }

    private static final class DeviceFlags {
        private final boolean tor;
        private final boolean vpn;

        private DeviceFlags(boolean tor, boolean vpn) {
            this.tor = tor;
            this.vpn = vpn;
        }
    }
}
