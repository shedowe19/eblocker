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
}
