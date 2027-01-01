package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorStrictStateFileTest {

    @TempDir
    Path tempDir;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void writesAtomicStateFileWithMode0644AndNoSecrets() throws Exception {
        Path path = tempDir.resolve("nested/tor-strict.state");
        TorStrictStateFile writer = new TorStrictStateFile(path, CLOCK);
        writer.write(3, TorPathState.OUTAGE, List.of(
                new TorStrictStateFile.StrictDevice("device:112233445566",
                        List.of("192.168.1.50"), List.of("2a00:1111::50"))));

        assertTrue(Files.exists(path));
        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
        assertEquals(PosixFilePermissions.fromString("rw-r--r--"), permissions);
        try (Stream<Path> entries = Files.list(path.getParent())) {
            assertEquals(List.of(path), entries.toList(), "no temporary files may remain");
        }
        String content = Files.readString(path);
        JsonNode root = new ObjectMapper().readTree(content);
        assertEquals(1, root.get("v").asInt());
        assertEquals(3, root.get("generation").asLong());
        assertEquals("2027-01-01T10:00:00Z", root.get("updatedAt").asText());
        assertEquals("outage", root.get("torState").asText());
        JsonNode device = root.get("strictDevices").get(0);
        assertEquals("device:112233445566", device.get("id").asText());
        assertEquals("192.168.1.50", device.get("ip4").get(0).asText());
        assertEquals("2a00:1111::50", device.get("ip6").get(0).asText());
        assertFalse(content.toLowerCase().contains("cookie"));
        assertFalse(content.toLowerCase().contains("password"));

        writer.write(4, TorPathState.ACTIVE, List.of());
        JsonNode updated = new ObjectMapper().readTree(Files.readString(path));
        assertEquals(4, updated.get("generation").asLong());
        assertEquals("active", updated.get("torState").asText());
        assertEquals(0, updated.get("strictDevices").size());
    }
}
