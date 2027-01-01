package org.eblocker.server.http.service;

import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class HistoryUsbServiceTest {
    @Test
    void invalidPasswordNeverStartsWrapper() {
        HistoryUsbService helper = new HistoryUsbService("/missing");
        for (String password : new String[]{null, "", " ", "a\nb", "a\rb", "a\0b", "ä".repeat(257)}) {
            assertThrows(BadRequestException.class, () -> helper.restore(password));
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void onlyFixedArgumentsAndExactBinaryStdin(@TempDir Path home) throws Exception {
        Path wrapper = home.resolve("wrapper");
        Files.writeString(wrapper, """
                #!/bin/sh
                set -eu
                [ "$#" = 2 ] && [ "$1" = history_usb ] || exit 3
                cat > "$0.$2"
                """);
        assertTrue(wrapper.toFile().setExecutable(true, true));
        HistoryUsbService helper = new HistoryUsbService(wrapper.toString());
        String password = "ä 123 ";
        byte[] input = (password + "\n").getBytes(StandardCharsets.UTF_8);
        byte[] expected = java.util.Arrays.copyOf(input, input.length + 2);
        expected[expected.length - 1] = (byte) 255;
        helper.prepare(password, new byte[]{0, (byte) 255});
        helper.reset(password);
        helper.restore(password);
        assertArrayEquals(expected, Files.readAllBytes(home.resolve("wrapper.prepare")));
        assertArrayEquals(input, Files.readAllBytes(home.resolve("wrapper.reset")));
        assertArrayEquals(input, Files.readAllBytes(home.resolve("wrapper.restore")));
        assertThrows(ConflictException.class, () -> new HistoryUsbService("/bin/false").reset(password));
    }
}
