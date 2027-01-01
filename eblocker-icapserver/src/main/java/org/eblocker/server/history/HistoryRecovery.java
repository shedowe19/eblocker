package org.eblocker.server.history;

import java.io.Console;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;

/** Recover the original V7 export on a trusted offline machine without importing any settings. */
public final class HistoryRecovery {
    private HistoryRecovery() {}

    public static void main(String[] args) throws Exception {
        Console console = System.console();
        if (args.length != 2 || console == null) {
            throw new IllegalArgumentException("Expected a console and two arguments: archive.ebh private-output-directory");
        }
        char[] password = console.readPassword("Backup password: ");
        if (password == null) throw new IOException("Canceled");
        try {
            Path file = recover(Path.of(args[0]), Path.of(args[1]), password);
            console.printf("V7 file for configuration import: %s%n", file.getFileName());
        } finally {
            Arrays.fill(password, (char) 0);
        }
    }

    static Path recover(Path source, Path privateDir, char[] password) throws Exception {
        HistoryUsb.SecretBytes config = new HistoryUsb.SecretBytes();
        Path output = null;
        byte[] bytes = null;
        try {
            HistoryUsb.read(source, password, null, config);
            output = Files.createTempFile(privateDir, "eblocker-config-", ".eblcfg",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            bytes = config.toByteArray();
            Files.write(output, bytes);
            Path result = output;
            output = null;
            return result;
        } catch (IOException e) {
            if (output != null) Files.deleteIfExists(output);
            throw e;
        } finally {
            if (bytes != null) Arrays.fill(bytes, (byte) 0);
            config.wipe();
        }
    }
}
