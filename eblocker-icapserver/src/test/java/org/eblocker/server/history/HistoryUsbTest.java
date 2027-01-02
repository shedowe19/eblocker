package org.eblocker.server.history;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HistoryUsbTest {
    @TempDir Path temp;

    @Test
    void roundTripAndRejectIncompleteOrConflictingRestore() throws Exception {
        Path source = Files.createDirectory(temp.resolve("source"));
        Path capture = Path.of("var/lib/eblocker-history-capture/session/test.pcap");
        Path log = Path.of("var/log/test.log");
        Files.createDirectories(source.resolve(capture).getParent());
        Files.createDirectories(source.resolve(log).getParent());
        byte[] raw = new byte[HistoryUsb.CHUNK * 2 + 17];
        Arrays.fill(raw, (byte) 71);
        Files.write(source.resolve(capture), raw);
        Files.writeString(source.resolve(log), "synthetic history");
        Path dest = Files.createDirectory(temp.resolve("restore"));
        Path file = temp.resolve("test.ebh");
        char[] pass = "Synthetisch-ä".toCharArray();
        byte[] config = {5, 6, 7};
        byte[] digest = HistoryUsb.seal(file, pass, config, source);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertArrayEquals(digest, HistoryUsb.read(file, pass, null, bytes));
        assertArrayEquals(config, bytes.toByteArray());
        if (Files.getFileStore(temp).supportsFileAttributeView("posix")) {
            Path exported = HistoryRecovery.recover(file, temp, pass);
            assertArrayEquals(config, Files.readAllBytes(exported));
            assertEquals("rw-------", PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(exported)));
        }
        assertArrayEquals(digest, HistoryUsb.read(file, pass, dest, null));
        assertArrayEquals(raw, Files.readAllBytes(dest.resolve(capture)));
        assertEquals("synthetic history", Files.readString(dest.resolve(log)));
        assertThrows(FileAlreadyExistsException.class, () -> HistoryUsb.read(file, pass, dest, null));
        assertThrows(Exception.class, () -> HistoryUsb.read(file, "wrong".toCharArray(), null, null));
        try (RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
            out.setLength(out.length() - 3);
        }
        assertThrows(java.io.IOException.class, () -> HistoryUsb.read(file, pass, null, null));
    }

    @Test
    void restoreValidatesRootOwnedDirectoriesCleansStaleStagesAndRejectsCaps() throws Exception {
        var attrs = Files.readAttributes(temp, PosixFileAttributes.class);
        UserPrincipal owner = attrs.owner();
        Path source = Files.createDirectory(temp.resolve("source"));
        Path exported = Path.of("var/lib/eblocker-history-capture/session/test.pcap");
        Files.createDirectories(source.resolve(exported).getParent());
        byte[] payload = new byte[HistoryUsb.CHUNK + 9];
        Arrays.fill(payload, (byte) 42);
        Files.write(source.resolve(exported), payload);
        Path usb = Files.createDirectory(temp.resolve("usb"));
        String id = "history-1700000000000-" + UUID.randomUUID();
        Path archive = usb.resolve(id + ".ebh");
        char[] pass = "Synthetisch-ä".toCharArray();
        byte[] config = {1, 2, 3};
        HistoryUsb.seal(archive, pass, config, source);

        Path restore = Files.createDirectory(temp.resolve("restore"));
        Files.setPosixFilePermissions(restore, PosixFilePermissions.fromString("rwx------"));
        Path stale = Files.createDirectory(restore.resolve(".pending-stale"));
        Files.writeString(stale.resolve("old"), "stale");
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Path outsideFile = Files.writeString(outside.resolve("keep"), "keep");
        Path symlink = Files.createSymbolicLink(restore.resolve(".pending-link"), outside);
        HistoryUsb.restore(pass, usb, restore, owner, HistoryUsb.RestoreLimits.DEFAULT);
        assertFalse(Files.exists(stale));
        assertTrue(Files.isSymbolicLink(symlink));
        assertEquals("keep", Files.readString(outsideFile));
        Path restored = restore.resolve(id);
        assertArrayEquals(payload, Files.readAllBytes(restored.resolve(exported)));
        assertFalse(Files.exists(restore.resolve(".pending-")));
        assertThrows(FileAlreadyExistsException.class,
                () -> HistoryUsb.restore(pass, usb, restore, owner, HistoryUsb.RestoreLimits.DEFAULT));

        Path restore2 = Files.createDirectory(temp.resolve("restore2"));
        Files.setPosixFilePermissions(restore2, PosixFilePermissions.fromString("rwx------"));
        java.nio.file.attribute.UserPrincipal untrusted = () -> "untrusted-owner";
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.restore(pass, usb, restore2, untrusted, HistoryUsb.RestoreLimits.DEFAULT));
        Path link = temp.resolve("restore-link");
        Files.createSymbolicLink(link, restore2);
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.restore(pass, usb, link, owner, HistoryUsb.RestoreLimits.DEFAULT));
        Path loose = Files.createDirectory(temp.resolve("loose"));
        Files.setPosixFilePermissions(loose, PosixFilePermissions.fromString("rwxr-xr-x"));
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.restore(pass, usb, loose, owner, HistoryUsb.RestoreLimits.DEFAULT));

        // Bounds reject excessive entries, total bytes and per-file bytes without leaving stages.
        for (HistoryUsb.RestoreLimits limits : new HistoryUsb.RestoreLimits[]{
                new HistoryUsb.RestoreLimits(1, 1_000_000, 1_000_000, 1_000_000),
                new HistoryUsb.RestoreLimits(100, 10, 1_000_000, 1_000_000),
                new HistoryUsb.RestoreLimits(100, 1_000_000, 10, 1_000_000),
                new HistoryUsb.RestoreLimits(100, 1_000_000, 1_000_000, 2)}) {
            assertThrows(java.io.IOException.class,
                    () -> HistoryUsb.restore(pass, usb, restore2, owner, limits));
            try (var files = Files.list(restore2)) {
                assertEquals(0, files.count());
            }
        }
    }

    @Test
    void restoreSelectsOnlyBoundedRegularArchives() throws Exception {
        Path usb = Files.createDirectory(temp.resolve("usb"));
        char[] pass = "pw".toCharArray();
        Path source = Files.createDirectory(temp.resolve("src"));
        Files.createDirectories(source.resolve("var/log"));
        Files.writeString(source.resolve("var/log/a.log"), "x");
        String older = "history-1700000000000-" + UUID.randomUUID();
        Path valid = usb.resolve(older + ".ebh");
        HistoryUsb.seal(valid, pass, new byte[]{1}, source);
        String newer = "history-1800000000000-" + UUID.randomUUID();
        Files.createSymbolicLink(usb.resolve(newer + ".ebh"), valid);
        assertEquals(older + ".ebh", HistoryUsb.selectArchive(usb, HistoryUsb.MAX_ARCHIVE_BYTES));
        Path oversized = usb.resolve("history-1900000000000-" + UUID.randomUUID() + ".ebh");
        try (RandomAccessFile out = new RandomAccessFile(oversized.toFile(), "rw")) {
            out.setLength(Files.size(valid) + 1000);
        }
        assertEquals(older + ".ebh", HistoryUsb.selectArchive(usb, Files.size(valid)));
        Files.delete(valid);
        assertThrows(java.io.IOException.class, () -> HistoryUsb.selectArchive(usb, Files.size(oversized) - 1));
    }

    @Test
    void passwordInputRejectsMalformedAndBlankValues() throws Exception {
        char[] pass = HistoryUsb.readPassword(new ByteArrayInputStream("ä 123\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals("ä 123", new String(pass));
        for (byte[] bad : new byte[][]{new byte[]{'\n'}, " \t\n".getBytes(StandardCharsets.UTF_8),
                new byte[]{(byte) 0xff, '\n'}, new byte[]{'a', '\r', 'b', '\n'}}) {
            assertThrows(java.io.IOException.class,
                    () -> HistoryUsb.readPassword(new ByteArrayInputStream(bad)));
        }
    }

    private static Path createState(Path temp) throws Exception {
        Path state = Files.createDirectory(temp.resolve("state"));
        Files.setPosixFilePermissions(state, PosixFilePermissions.fromString("rwx------"));
        return state;
    }

    @Test
    void prepareCleansStaleCfgAndPartialAndAbortedPrepareLeavesNone() throws Exception {
        UserPrincipal owner = Files.readAttributes(temp, PosixFileAttributes.class).owner();
        Path usb = Files.createDirectory(temp.resolve("usb"));
        Path state = createState(temp);
        char[] pass = "pw".toCharArray();
        Path outside = Files.writeString(temp.resolve("outside.txt"), "keep");
        String staleId = "history-1600000000000-" + UUID.randomUUID();
        Path staleCfg = Files.writeString(usb.resolve(staleId + ".cfg"), "stale-cfg");
        Path stalePartial = Files.writeString(usb.resolve(staleId + ".partial"), "stale-partial");
        String unsafeId = "history-1700000000000-" + UUID.randomUUID();
        Path symlinkCfg = Files.createSymbolicLink(usb.resolve(unsafeId + ".cfg"), outside);
        Path oversizedCfg = usb.resolve("history-1700000000001-" + UUID.randomUUID() + ".cfg");
        try (RandomAccessFile out = new RandomAccessFile(oversizedCfg.toFile(), "rw")) {
            out.setLength(HistoryUsb.MAX_CFG_FILE_BYTES + 1);
        }
        Path foreign = Files.writeString(usb.resolve("notes.txt"), "keep");

        HistoryUsb.prepare(pass, new ByteArrayInputStream("config-1".getBytes(StandardCharsets.UTF_8)),
                usb, state, owner);
        assertFalse(Files.exists(staleCfg));
        assertFalse(Files.exists(stalePartial));
        assertTrue(Files.exists(symlinkCfg, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.isSymbolicLink(symlinkCfg));
        assertEquals("keep", Files.readString(outside));
        assertTrue(Files.exists(oversizedCfg));
        assertEquals("keep", Files.readString(foreign));
        String firstId = Files.readAllLines(state.resolve("proof")).get(0);
        Path firstCfg = usb.resolve("history-" + firstId + ".cfg");
        assertTrue(Files.exists(firstCfg));

        HistoryUsb.prepare(pass, new ByteArrayInputStream("config-2".getBytes(StandardCharsets.UTF_8)),
                usb, state, owner);
        String secondId = Files.readAllLines(state.resolve("proof")).get(0);
        assertNotEquals(firstId, secondId);
        assertFalse(Files.exists(firstCfg));
        Path secondCfg = usb.resolve("history-" + secondId + ".cfg");
        assertTrue(Files.exists(secondCfg));
        try (var list = Files.list(usb)) {
            List<String> names = list.map(p -> p.getFileName().toString()).toList();
            assertTrue(names.contains("history-" + secondId + ".cfg"));
            assertFalse(names.contains("history-" + firstId + ".cfg"));
        }

        Path abandoned = Files.writeString(
                usb.resolve("history-1800000000000-" + UUID.randomUUID() + ".partial"), "abandoned");
        assertThrows(java.io.IOException.class, () -> HistoryUsb.prepare(pass,
                new ByteArrayInputStream(new byte[0]), usb, state, owner));
        assertFalse(Files.exists(secondCfg));
        assertFalse(Files.exists(state.resolve("proof")));
        assertFalse(Files.exists(abandoned));
        assertTrue(Files.isSymbolicLink(symlinkCfg));
        assertEquals("keep", Files.readString(outside));
    }

    @Test
    void failedCheckAndCommitKeepActiveProofUntilVerifiedCommit() throws Exception {
        UserPrincipal owner = Files.readAttributes(temp, PosixFileAttributes.class).owner();
        Path usb = Files.createDirectory(temp.resolve("usb"));
        Path state = createState(temp);
        Path archiveBase = Files.createDirectory(temp.resolve("root"));
        char[] pass = "pw".toCharArray();
        HistoryUsb.prepare(pass, new ByteArrayInputStream("config".getBytes(StandardCharsets.UTF_8)),
                usb, state, owner);
        Path proof = state.resolve("proof");
        String id = Files.readAllLines(proof).get(0);
        Path cfg = usb.resolve("history-" + id + ".cfg");
        Path staleCfg = Files.writeString(
                usb.resolve("history-1600000000000-" + UUID.randomUUID() + ".cfg"), "stale");
        Path stalePartial = Files.writeString(
                usb.resolve("history-1600000000000-" + UUID.randomUUID() + ".partial"), "stale");

        assertThrows(Exception.class, () -> HistoryUsb.checkOrCommit(
                "check", "wrong".toCharArray(), id, usb, state, archiveBase));
        assertFalse(Files.exists(staleCfg));
        assertFalse(Files.exists(stalePartial));
        assertTrue(Files.exists(cfg));
        assertTrue(Files.exists(proof));

        Path blocker = Files.createDirectory(usb.resolve("history-" + id + ".partial"));
        Files.writeString(blocker.resolve("block"), "x");
        assertThrows(Exception.class, () -> HistoryUsb.checkOrCommit(
                "commit", pass, id, usb, state, archiveBase));
        assertTrue(Files.exists(cfg));
        assertTrue(Files.exists(proof));
        assertFalse(Files.exists(usb.resolve("history-" + id + ".ebh")));
        Files.delete(blocker.resolve("block"));
        Files.delete(blocker);

        HistoryUsb.checkOrCommit("commit", pass, id, usb, state, archiveBase);
        assertTrue(Files.exists(usb.resolve("history-" + id + ".ebh")));
        assertFalse(Files.exists(cfg));
        assertFalse(Files.exists(proof));
    }

    @Test
    void archiveSelectionAndStaleCleanupEnforceEntryScanCap() throws Exception {
        Path usb = Files.createDirectory(temp.resolve("usb"));
        String valid = "history-1700000000000-" + UUID.randomUUID() + ".ebh";
        Files.writeString(usb.resolve(valid), "x");
        Files.writeString(usb.resolve("other-1"), "x");
        Files.writeString(usb.resolve("other-2"), "x");
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.selectArchive(usb, HistoryUsb.MAX_ARCHIVE_BYTES, 2));
        assertEquals(valid, HistoryUsb.selectArchive(usb, HistoryUsb.MAX_ARCHIVE_BYTES, 3));
        Files.writeString(usb.resolve("history-1600000000000-" + UUID.randomUUID() + ".cfg"), "x");
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.cleanStaleUsbFiles(usb, null, 2));
    }

    @Test
    void discardRestoredRemovesOnlyVerifiedStagingWithoutFollowingSymlinks() throws Exception {
        UserPrincipal owner = Files.readAttributes(temp, PosixFileAttributes.class).owner();
        Path restore = Files.createDirectory(temp.resolve("restore"));
        Files.setPosixFilePermissions(restore, PosixFilePermissions.fromString("rwx------"));
        String name = "history-1700000000000-" + UUID.randomUUID();
        Path output = Files.createDirectory(restore.resolve(name));
        Files.setPosixFilePermissions(output, PosixFilePermissions.fromString("rwx------"));
        Path nested = Files.createDirectories(output.resolve("var/lib/eblocker-history"));
        Files.writeString(nested.resolve("a.txt"), "restored");
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Path keep = Files.writeString(outside.resolve("keep"), "keep");
        Files.createSymbolicLink(output.resolve("escape"), outside);
        Files.createSymbolicLink(nested.resolve("escape-file"), keep);

        HistoryUsb.discardRestored(restore, owner, name);
        assertFalse(Files.exists(output, LinkOption.NOFOLLOW_LINKS));
        try (var list = Files.list(restore)) {
            assertEquals(0, list.count());
        }
        assertEquals("keep", Files.readString(keep));

        Path linkedOutput = restore.resolve("history-1700000000001-" + UUID.randomUUID());
        Files.createSymbolicLink(linkedOutput, outside);
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.discardRestored(restore, owner, linkedOutput.getFileName().toString()));
        assertTrue(Files.isSymbolicLink(linkedOutput));
        assertEquals("keep", Files.readString(keep));
        assertThrows(java.io.IOException.class,
                () -> HistoryUsb.discardRestored(restore, owner, "../outside"));
    }
}
