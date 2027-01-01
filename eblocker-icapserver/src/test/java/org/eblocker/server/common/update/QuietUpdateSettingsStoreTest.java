package org.eblocker.server.common.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class QuietUpdateSettingsStoreTest {

    @TempDir
    Path tempDir;

    @Test
    public void writesManagedSettingsFile() throws IOException {
        Path file = tempDir.resolve("updater/settings.conf");
        QuietUpdateSettingsStore store = new QuietUpdateSettingsStore(file);
        AutomaticUpdaterConfiguration configuration = new AutomaticUpdaterConfiguration();
        configuration.setBeginHour(2);
        configuration.setBeginMin(30);
        configuration.setEndHour(4);
        configuration.setEndMin(30);
        configuration.setQuietUpdateEnabled(false);
        configuration.setQuietUpdateMaxWait(600);
        configuration.setQuietUpdateWindow(45);
        configuration.setQuietUpdateInterval(6);
        configuration.setQuietUpdateThresholdKib(12);

        store.sync(configuration);

        assertTrue(Files.isRegularFile(file));
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.contains("EBLOCKER_QUIET_UPDATE=0"));
        assertTrue(lines.contains("EBLOCKER_QUIET_UPDATE_MAX_WAIT=600"));
        assertTrue(lines.contains("EBLOCKER_QUIET_UPDATE_WINDOW=45"));
        assertTrue(lines.contains("EBLOCKER_QUIET_UPDATE_INTERVAL=6"));
        assertTrue(lines.contains("EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=12"));
        assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        try (var stream = Files.list(file.getParent())) {
            assertEquals(1, stream.count());
        }
    }

    @Test
    public void removesManagedFileWithoutExplicitSettings() throws IOException {
        Path file = tempDir.resolve("updater/settings.conf");
        QuietUpdateSettingsStore store = new QuietUpdateSettingsStore(file);
        AutomaticUpdaterConfiguration explicit = new AutomaticUpdaterConfiguration();
        explicit.setQuietUpdateThresholdKib(5);
        store.sync(explicit);
        assertTrue(Files.exists(file));

        AutomaticUpdaterConfiguration implicit = new AutomaticUpdaterConfiguration();
        store.sync(implicit);
        assertFalse(Files.exists(file));

        store.sync(explicit);
        assertTrue(Files.exists(file));
        store.sync(null);
        assertFalse(Files.exists(file));
    }

    @Test
    public void renderUsesEffectiveDefaultsForPartialConfiguration() {
        AutomaticUpdaterConfiguration configuration = new AutomaticUpdaterConfiguration();
        configuration.setQuietUpdateEnabled(false);
        String rendered = QuietUpdateSettingsStore.render(configuration);
        assertTrue(rendered.contains("EBLOCKER_QUIET_UPDATE=0\n"));
        assertTrue(rendered.contains("EBLOCKER_QUIET_UPDATE_MAX_WAIT=900\n"));
        assertTrue(rendered.contains("EBLOCKER_QUIET_UPDATE_WINDOW=30\n"));
        assertTrue(rendered.contains("EBLOCKER_QUIET_UPDATE_INTERVAL=5\n"));
        assertTrue(rendered.contains("EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=8\n"));
    }

    @Test
    public void writeFailureIsLoggedAndDoesNotThrow() throws IOException {
        Path blocker = tempDir.resolve("blocker");
        Files.writeString(blocker, "not a directory");
        Path file = blocker.resolve("settings.conf");
        QuietUpdateSettingsStore store = new QuietUpdateSettingsStore(file);
        AutomaticUpdaterConfiguration configuration = new AutomaticUpdaterConfiguration();
        configuration.setQuietUpdateEnabled(false);

        assertDoesNotThrow(() -> store.sync(configuration));
        assertFalse(Files.exists(file));
    }
}
