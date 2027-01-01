package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class HistoryStorageMonitorTest {
    @TempDir Path temp;
    private static final long MIB = 1048576;

    @Test void thresholdsIncludeReserveAndReadOnlyVolumes() {
        assertTrue(HistoryStorageMonitor.volume(1536*MIB, 8192*MIB, false, 1024, false).warning());
        assertFalse(HistoryStorageMonitor.volume(1537*MIB, 8192*MIB, false, 1024, false).warning());
        assertTrue(HistoryStorageMonitor.volume(6000*MIB, 8192*MIB, true, 1024, false).warning());
        assertFalse(HistoryStorageMonitor.volume(20*MIB, 100*MIB, false, 1024, true).warning());
        assertTrue(HistoryStorageMonitor.volume(10*MIB, 100*MIB, false, 1024, true).warning());
    }

    @Test void sizesIncludeNestedFilesWithoutModifyingThem() throws Exception {
        Path group = temp.resolve("events");
        assertEquals(0, HistoryStorageMonitor.size(group));
        Path file = Files.createDirectories(group.resolve("segment")).resolve("event");
        Files.writeString(file, "sample");
        assertEquals(6, HistoryStorageMonitor.size(group));
        assertEquals(-1, HistoryStorageMonitor.size(file));
        assertEquals("sample", Files.readString(file));
    }

    @Test void failedChecksCanRunAgainAndDoNotDeleteAnything() throws Exception {
        Path file = Files.writeString(temp.resolve("keep"), "original");
        int[] attempts = {0};
        var monitor = new HistoryStorageMonitor(temp, List.of("events"), () -> {
            attempts[0]++;
            throw new IllegalStateException();
        });
        monitor.check();
        monitor.check();
        assertEquals(2, attempts[0]);
        Map<String, Object> status = new HashMap<>();
        assertTrue(monitor.addStatus(status));
        assertEquals("original", Files.readString(file));
        assertFalse(new ObjectMapper().writeValueAsString(status).contains(temp.toString()));
    }

    @Test void unavailableArchiveStillReturnsWarningAndHidesConfiguration() throws Exception {
        Path file = Files.writeString(temp.resolve("archive"), "keep");
        var status = new HistoryArchive(file, new ObjectMapper()).status();
        assertEquals(true, status.get("warning"));
        assertEquals(-1L, status.get("freeMiB"));
        assertEquals(Map.of(), status.get("settings"));
        assertEquals("keep", Files.readString(file));
    }
}
