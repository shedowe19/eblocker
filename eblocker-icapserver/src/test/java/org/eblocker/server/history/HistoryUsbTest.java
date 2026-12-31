package org.eblocker.server.history;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.nio.file.*;
import java.util.Arrays;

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
        Arrays.fill(raw, (byte)71);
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
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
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
}
