/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class IcapserverMemorySettingsTest {

    private static final String SCRIPT = "src/main/package/bin/eblocker-icapserver.sh";

    @TempDir
    Path tempDir;

    @Test
    void fourGbRamWithTwentyMbListsUsesEstimatedHeap() throws Exception {
        ProcessResult result = runScript(writeMemInfo(4021200L), createListDir(20L * 1024 * 1024));

        assertDryRun(result, 0, "");
        assertValue(result, "SYSTEM_MEMORY_IN_MB", "3927");
        assertValue(result, "LIST_BYTES", String.valueOf(20L * 1024 * 1024));
        assertValue(result, "LIST_MB", "20");
        assertValue(result, "ESTIMATED_HEAP_MB", "2000");
        assertValue(result, "MAX_HEAP_BY_RAM_MB", "2356");
        assertValue(result, "MAX_JVM_HEAP_SIZE_IN_MB", "2000");
        String settings = result.values.get("MEMORY_SETTINGS");
        assertTrue(settings.contains("-Xmx2000m"), settings);
        assertFalse(result.stderr.contains("WARNING"), result.stderr);
    }

    @Test
    void eightGbRamWithTwentyMbListsUsesEstimatedHeap() throws Exception {
        ProcessResult result = runScript(writeMemInfo(8388608L), createListDir(20L * 1024 * 1024));

        assertDryRun(result, 0, "");
        assertValue(result, "SYSTEM_MEMORY_IN_MB", "8192");
        assertValue(result, "LIST_MB", "20");
        assertValue(result, "ESTIMATED_HEAP_MB", "2000");
        assertValue(result, "MAX_HEAP_BY_RAM_MB", "4915");
        assertValue(result, "MAX_JVM_HEAP_SIZE_IN_MB", "2000");
        assertTrue(result.values.get("MEMORY_SETTINGS").contains("-Xmx2000m"));
        assertFalse(result.stderr.contains("WARNING"), result.stderr);
    }

    @Test
    void twoGbRamWithTwentyMbListsCapsHeapAndWarns() throws Exception {
        ProcessResult result = runScript(writeMemInfo(2097152L), createListDir(20L * 1024 * 1024));

        assertDryRun(result, 0, "eblocker-icapserver: WARNING: pattern lists (20 MB) estimate 2000 MB heap, capping to 1228 MB for 2048 MB RAM");
        assertValue(result, "SYSTEM_MEMORY_IN_MB", "2048");
        assertValue(result, "LIST_MB", "20");
        assertValue(result, "ESTIMATED_HEAP_MB", "2000");
        assertValue(result, "MAX_HEAP_BY_RAM_MB", "1228");
        assertValue(result, "MAX_JVM_HEAP_SIZE_IN_MB", "1228");
        assertTrue(result.values.get("MEMORY_SETTINGS").contains("-Xmx1228m"));
    }

    @Test
    void fourGbRamWithSmallListsUsesMinimumHeapFloor() throws Exception {
        ProcessResult result = runScript(writeMemInfo(4021200L), createListDir(1024L * 1024));

        assertDryRun(result, 0, "");
        assertValue(result, "SYSTEM_MEMORY_IN_MB", "3927");
        assertValue(result, "LIST_BYTES", String.valueOf(1024L * 1024));
        assertValue(result, "LIST_MB", "1");
        assertValue(result, "ESTIMATED_HEAP_MB", "512");
        assertValue(result, "MAX_HEAP_BY_RAM_MB", "2356");
        assertValue(result, "MAX_JVM_HEAP_SIZE_IN_MB", "512");
        assertTrue(result.values.get("MEMORY_SETTINGS").contains("-Xmx512m"));
        assertFalse(result.stderr.contains("WARNING"), result.stderr);
    }

    @Test
    void missingMeminfoAndListDirectoryUseFallbacks() throws Exception {
        ProcessResult result = runScript(tempDir.resolve("missing-meminfo"), tempDir.resolve("missing-lists"));

        assertDryRun(result, 0, "");
        assertValue(result, "SYSTEM_MEMORY_IN_MB", "2048");
        assertValue(result, "LIST_BYTES", "0");
        assertValue(result, "LIST_MB", "0");
        assertValue(result, "ESTIMATED_HEAP_MB", "512");
        assertValue(result, "MAX_HEAP_BY_RAM_MB", "1228");
        assertValue(result, "MAX_JVM_HEAP_SIZE_IN_MB", "512");
        assertTrue(result.values.get("MEMORY_SETTINGS").contains("-Xmx512m"));
        assertFalse(result.stderr.contains("WARNING"), result.stderr);
    }

    @Test
    void invalidMeminfoFallsBackToTwoGb() throws Exception {
        Path meminfo = tempDir.resolve("meminfo-invalid");
        Files.write(meminfo, "MemTotal: not-a-number kB\n".getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runScript(meminfo, createListDir(1024L * 1024));

        assertDryRun(result, 0, "");
        assertValue(result, "SYSTEM_MEMORY_IN_MB", "2048");
        assertValue(result, "LIST_MB", "1");
        assertValue(result, "ESTIMATED_HEAP_MB", "512");
        assertValue(result, "MAX_HEAP_BY_RAM_MB", "1228");
        assertValue(result, "MAX_JVM_HEAP_SIZE_IN_MB", "512");
    }

    @Test
    void memorySettingsPreserveExistingJvmOptions() throws Exception {
        ProcessResult result = runScript(writeMemInfo(4021200L), createListDir(20L * 1024 * 1024));

        assertDryRun(result, 0, "");
        String settings = result.values.get("MEMORY_SETTINGS");
        assertTrue(settings.contains("-XX:+ExitOnOutOfMemoryError"), settings);
        assertTrue(settings.contains("-XX:MaxDirectMemorySize=200m"), settings);
        assertTrue(settings.contains("-Dio.netty.allocator.numDirectArenas=8"), settings);
        assertTrue(settings.contains("-Dio.netty.allocator.numHeapArenas=8"), settings);
        assertTrue(settings.contains("-Xmx2000m"), settings);
    }

    @Test
    void scriptHasValidPosixSyntax() throws Exception {
        ProcessBuilder builder = new ProcessBuilder("sh", "-n", SCRIPT);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "sh -n did not terminate");
        assertEquals(0, process.exitValue(), "stdout: " + stdout + "\nstderr: " + stderr);
    }

    private ProcessResult runScript(Path meminfo, Path listDir) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("sh", SCRIPT);
        builder.environment().put("EBLOCKER_ICAP_DRY_RUN", "1");
        builder.environment().put("EBLOCKER_ICAP_MEMINFO", meminfo.toString());
        builder.environment().put("EBLOCKER_ICAP_LIST_DIR", listDir.toString());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            fail("icapserver script did not terminate");
        }
        Map<String, String> values = new HashMap<>();
        for (String line : stdout.split("\\R")) {
            int equals = line.indexOf('=');
            if (equals > 0) {
                values.put(line.substring(0, equals), line.substring(equals + 1));
            }
        }
        return new ProcessResult(process.exitValue(), stdout, stderr, values);
    }

    private Path writeMemInfo(long memTotalKb) throws IOException {
        Path meminfo = tempDir.resolve("meminfo");
        String content = "MemTotal:       " + memTotalKb + " kB\nMemFree:        1 kB\n";
        Files.write(meminfo, content.getBytes(StandardCharsets.UTF_8));
        return meminfo;
    }

    private Path createListDir(long bytes) throws IOException {
        Path listDir = tempDir.resolve("easylist");
        Files.createDirectories(listDir);
        Path txt = listDir.resolve("list.txt");
        try (RandomAccessFile file = new RandomAccessFile(txt.toFile(), "rw")) {
            file.setLength(bytes);
        }
        // Non-.txt files and nested directories must not contribute to LIST_BYTES.
        Files.write(listDir.resolve("ignored.js"), new byte[]{1, 2, 3});
        Files.createDirectory(listDir.resolve("nested"));
        return listDir;
    }

    private void assertDryRun(ProcessResult result, int expectedExit, String expectedStderr) {
        assertEquals(expectedExit, result.exitCode, "stdout: " + result.stdout + "\nstderr: " + result.stderr);
        assertEquals(expectedStderr, result.stderr.trim());
        assertTrue(result.stdout.contains("SYSTEM_MEMORY_IN_MB="), result.stdout);
        assertTrue(result.stdout.contains("LIST_BYTES="), result.stdout);
        assertTrue(result.stdout.contains("LIST_MB="), result.stdout);
        assertTrue(result.stdout.contains("ESTIMATED_HEAP_MB="), result.stdout);
        assertTrue(result.stdout.contains("MAX_HEAP_BY_RAM_MB="), result.stdout);
        assertTrue(result.stdout.contains("MAX_JVM_HEAP_SIZE_IN_MB="), result.stdout);
        assertTrue(result.stdout.contains("MEMORY_SETTINGS="), result.stdout);
    }

    private void assertValue(ProcessResult result, String key, String expected) {
        assertEquals(expected, result.values.get(key), "stdout: " + result.stdout);
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;
        private final Map<String, String> values;

        private ProcessResult(int exitCode, String stdout, String stderr, Map<String, String> values) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
            this.values = values;
        }
    }
}
