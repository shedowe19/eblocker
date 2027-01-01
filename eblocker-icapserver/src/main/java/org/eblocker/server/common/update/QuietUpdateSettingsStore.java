package org.eblocker.server.common.update;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;

/**
 * Writes the admin-configured quiet-update settings to a root-readable file
 * consumed by the root updater script. The file only contains fixed
 * KEY=value integer lines (no shell syntax), is written atomically with mode
 * 0644 and lives outside package-managed conffiles. The updater parses it
 * with a strict whitelist and never sources it as shell code.
 */
@Singleton
public class QuietUpdateSettingsStore {

    private static final Logger log = LoggerFactory.getLogger(QuietUpdateSettingsStore.class);

    public static final String DEFAULT_SETTINGS_DIR = "/opt/eblocker-icap/updater";
    public static final String DEFAULT_SETTINGS_FILE = DEFAULT_SETTINGS_DIR + "/settings.conf";

    private final Path file;

    @Inject
    public QuietUpdateSettingsStore() {
        this(Paths.get(DEFAULT_SETTINGS_FILE));
    }

    QuietUpdateSettingsStore(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    public Path getFile() {
        return file;
    }

    /**
     * Synchronize the managed settings file with the persisted configuration.
     * Without explicit quiet-update settings no managed file is kept so
     * /etc/default/eblocker-updater (or the script defaults) remain in effect.
     * I/O failures are logged and leave the update path functional.
     */
    public synchronized void sync(AutomaticUpdaterConfiguration configuration) {
        try {
            if (configuration != null && configuration.hasExplicitQuietSettings()) {
                write(configuration);
            } else {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            log.warn("Could not update managed quiet-update settings file {}", file, e);
        }
    }

    private void write(AutomaticUpdaterConfiguration configuration) throws IOException {
        Path directory = file.toAbsolutePath().getParent();
        if (directory != null) {
            Files.createDirectories(directory);
        }
        String content = render(configuration);
        Path temp = Files.createTempFile(directory, "settings-", ".tmp");
        try {
            Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r--r--"));
            Files.write(temp, content.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static String render(AutomaticUpdaterConfiguration configuration) {
        StringBuilder content = new StringBuilder();
        content.append("# Managed by the eBlocker admin console. Changes are overwritten.\n");
        content.append("# Manual overrides belong in /etc/default/eblocker-updater.\n");
        content.append("EBLOCKER_QUIET_UPDATE=").append(configuration.isQuietUpdateEnabled() ? 1 : 0).append('\n');
        content.append("EBLOCKER_QUIET_UPDATE_MAX_WAIT=").append(configuration.getQuietUpdateMaxWait()).append('\n');
        content.append("EBLOCKER_QUIET_UPDATE_WINDOW=").append(configuration.getQuietUpdateWindow()).append('\n');
        content.append("EBLOCKER_QUIET_UPDATE_INTERVAL=").append(configuration.getQuietUpdateInterval()).append('\n');
        content.append("EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=").append(configuration.getQuietUpdateThresholdKib()).append('\n');
        return content.toString();
    }
}
