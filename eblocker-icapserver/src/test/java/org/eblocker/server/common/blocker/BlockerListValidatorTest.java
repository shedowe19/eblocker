package org.eblocker.server.common.blocker;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;

public class BlockerListValidatorTest {
    private ExternalDefinition pattern(String name) {
        return new ExternalDefinition(1035, name, null, Category.ADS, Type.PATTERN,
                null, Format.EASYLIST, null, UpdateInterval.NEVER, UpdateStatus.NEW,
                null, null, true, "blacklist");
    }

    private ExternalDefinition content(String name) {
        return new ExternalDefinition(1040, name, null, Category.CONTENT, Type.CONTENT,
                null, Format.EASYLIST, null, UpdateInterval.NEVER, UpdateStatus.NEW,
                null, null, true, "content");
    }

    @Test
    public void acceptsValidPatternListBeyondFiftyThousandRules() throws Exception {
        Path source = Files.createTempFile("eblocker-pattern-rules", ".txt");
        try {
            try (var writer = Files.newBufferedWriter(source)) {
                for (int i = 0; i < 50_001; i++) {
                    writer.write("||example" + i + ".invalid^");
                    writer.newLine();
                }
            }
            new BlockerListValidator().validate(pattern("Large valid list"), source);
        } finally {
            Files.deleteIfExists(source);
        }
    }

    @Test
    public void acceptsCosmeticContentList() throws Exception {
        Path source = Files.createTempFile("eblocker-content-rules", ".txt");
        try {
            Files.writeString(source, "! title\nexample.org##.ad-slot\nexample.org#@#.allowed\n");
            new BlockerListValidator().validate(content("Content list"), source);
        } finally {
            Files.deleteIfExists(source);
        }
    }

    @Test
    public void rejectsContentListWithoutCosmeticRules() throws Exception {
        Path source = Files.createTempFile("eblocker-content-network-only", ".txt");
        try {
            Files.writeString(source, "||example.org^\n");
            assertThrows(java.io.IOException.class,
                    () -> new BlockerListValidator().validate(content("Network-only content list"), source));
        } finally {
            Files.deleteIfExists(source);
        }
    }

    @Test
    public void stillRejectsPatternSourceAboveEightMiB() throws Exception {
        Path oversized = Files.createTempFile("eblocker-oversized", ".txt");
        try {
            try (var out = Files.newOutputStream(oversized)) {
                byte[] chunk = new byte[8192];
                for (int i = 0; i <= 1024; i++) out.write(chunk);
            }
            assertThrows(java.io.IOException.class,
                    () -> new BlockerListValidator().validate(pattern("Oversized"), oversized));
        } finally {
            Files.deleteIfExists(oversized);
        }
    }
}
