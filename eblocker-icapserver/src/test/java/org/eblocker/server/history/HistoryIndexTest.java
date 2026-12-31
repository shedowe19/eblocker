package org.eblocker.server.history;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class HistoryIndexTest {
    @Test
    void projectsOnlyStatisticsAndDoesNotReimportNestedBackups(@TempDir Path temp) throws Exception {
        var group = Files.readAttributes(temp, java.nio.file.attribute.PosixFileAttributes.class).group();
        Path root = Files.createDirectory(temp.resolve("restore"));
        Path index = temp.resolve("index");
        String id = "history-1700000000000-" + UUID.randomUUID();
        Path lib = Files.createDirectories(root.resolve(id).resolve("var/lib"));
        Path summary = Files.createDirectory(lib.resolve("eblocker-history")).resolve("statistics-v1.json");
        Files.writeString(summary, "{}");
        Files.writeString(lib.resolve("dump.rdb"), "private");
        String old = "history-1600000000000-" + UUID.randomUUID();
        Path segment = Files.createDirectories(lib.resolve("eblocker-restored").resolve(old)
                .resolve("var/lib/eblocker-history/events/segment"));
        Files.writeString(segment.resolve("a.json.gz"), "event");
        Files.createSymbolicLink(segment.resolve("bad.json.gz"), lib.resolve("dump.rdb"));
        HistoryIndex.project(root, index, group);
        HistoryIndex.project(root, index, group);
        try (var files = Files.walk(index)) {
            assertEquals(2, files.filter(Files::isRegularFile).count());
        }
        assertEquals("{}", Files.readString(index.resolve(id).resolve("statistics-v1.json")));
        assertEquals("event", Files.readString(index.resolve(old).resolve("events/segment/a.json.gz")));
    }
}
