package org.eblocker.server.history;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class HistoryIndexTest {
    @Test
    void projectsOnlyStatisticsAndDoesNotReimportNestedBackups(@TempDir Path temp) throws Exception {
        var attrs = Files.readAttributes(temp, java.nio.file.attribute.PosixFileAttributes.class);
        var group = attrs.group();
        var owner = attrs.owner();
        Path root = Files.createDirectory(temp.resolve("restore"));
        Files.setPosixFilePermissions(root, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        Path index = Files.createDirectory(temp.resolve("index"));
        Files.setPosixFilePermissions(index, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-x---"));
        String id = "history-1700000000000-" + UUID.randomUUID();
        Path lib = Files.createDirectories(root.resolve(id).resolve("var/lib"));
        Path summary = Files.createDirectory(lib.resolve("eblocker-history")).resolve("statistics-v1.json");
        Files.writeString(summary, "{}");
        Files.writeString(lib.resolve("dump.rdb"), "private");
        String old = "history-1600000000000-" + UUID.randomUUID();
        Path nested = Files.createDirectories(lib.resolve("eblocker-restored"));
        Files.setPosixFilePermissions(nested, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        Path segment = Files.createDirectories(nested.resolve(old)
                .resolve("var/lib/eblocker-history/events/segment"));
        Files.writeString(segment.resolve("a.json.gz"), "event");
        Files.createSymbolicLink(segment.resolve("bad.json.gz"), lib.resolve("dump.rdb"));
        Path stale = Files.createDirectory(index.resolve(".index-stale"));
        Files.writeString(stale.resolve("old"), "leftover");
        HistoryIndex.project(root, index, group, owner);
        HistoryIndex.project(root, index, group, owner);
        assertFalse(Files.exists(stale));
        try (var files = Files.walk(index)) {
            assertEquals(2, files.filter(Files::isRegularFile).count());
        }
        assertEquals("{}", Files.readString(index.resolve(id).resolve("statistics-v1.json")));
        assertEquals("event", Files.readString(index.resolve(old).resolve("events/segment/a.json.gz")));
    }

    @Test
    void rejectsUntrustedOwnerSymlinksAndLoosePermissions(@TempDir Path temp) throws Exception {
        var attrs = Files.readAttributes(temp, java.nio.file.attribute.PosixFileAttributes.class);
        var group = attrs.group();
        var owner = attrs.owner();
        Path root = Files.createDirectory(temp.resolve("restore"));
        Files.setPosixFilePermissions(root, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        Path index = Files.createDirectory(temp.resolve("index"));
        Files.setPosixFilePermissions(index, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-x---"));
        java.nio.file.attribute.UserPrincipal untrusted = () -> "untrusted-owner";
        assertThrows(java.io.IOException.class, () -> HistoryIndex.project(root, index, group, untrusted));
        Path rootLink = temp.resolve("restore-link");
        Files.createSymbolicLink(rootLink, root);
        assertThrows(java.io.IOException.class, () -> HistoryIndex.project(rootLink, index, group, owner));
        Path indexLink = temp.resolve("index-link");
        Files.createSymbolicLink(indexLink, index);
        assertThrows(java.io.IOException.class, () -> HistoryIndex.project(root, indexLink, group, owner));
        Path loose = Files.createDirectory(temp.resolve("loose"));
        Files.setPosixFilePermissions(loose, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        assertThrows(java.io.IOException.class, () -> HistoryIndex.project(loose, index, group, owner));
        Files.setPosixFilePermissions(root, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        assertThrows(java.io.IOException.class, () -> HistoryIndex.project(root, index, group, owner));
    }
}
