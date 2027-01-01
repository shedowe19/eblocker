package org.eblocker.server.common.developer;

import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeveloperPrivilegedServiceControlledTest {

    @TempDir
    Path tempDir;

    private Path wrapper(String content) throws IOException {
        Path wrapper = tempDir.resolve("wrapper");
        Files.writeString(wrapper, content, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
        return wrapper;
    }

    private DeveloperPrivilegedService service(Path wrapper) {
        return new DeveloperPrivilegedService(Mockito.mock(ScriptRunner.class), wrapper.toString(),
                new DeveloperDebugSettings(tempDir.resolve("state")));
    }

    @Test
    void passesTimeoutArgumentValidatesBoundsAndReportsTruncation() throws IOException {
        Path wrapper = wrapper("#!/bin/bash\n"
                + "set -u\n"
                + "printf '%s\\n' \"$@\" > '" + tempDir.resolve("args") + "'\n"
                + "cat '" + tempDir.resolve("output") + "'\n");
        String big = "x".repeat(70_000);
        Files.writeString(tempDir.resolve("output"), big, StandardCharsets.UTF_8);
        DeveloperPrivilegedService service = service(wrapper);

        DeveloperPrivilegedService.DiagResult result =
                service.runDiagControlled("ping", "example.com", 42, null);
        assertEquals(List.of("developer_diag", "ping", "example.com", "42"),
                Files.readAllLines(tempDir.resolve("args")));
        assertEquals(0, result.getExitCode());
        assertFalse(result.isTimedOut());
        assertTrue(result.isTruncated());
        assertEquals(64 * 1024, result.getStdout().length());

        Files.deleteIfExists(tempDir.resolve("args"));
        for (long timeout : new long[]{0, 121}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.runDiagControlled("ping", "example.com", timeout, null));
        }
        assertThrows(IllegalArgumentException.class,
                () -> service.runDiagControlled("ping", "bad host", 5, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.runDiagControlled("dns", "example.com", 5, null));
        assertFalse(Files.exists(tempDir.resolve("args")));
    }

    @Test
    void mapsScriptExit124ToTimedOutWithPartialOutput() throws IOException {
        Path wrapper = wrapper("#!/bin/bash\necho partial-output\nexit 124\n");
        DeveloperPrivilegedService service = service(wrapper);
        DeveloperPrivilegedService.DiagResult result =
                service.runDiagControlled("ping", "example.com", 5, null);
        assertTrue(result.isTimedOut());
        assertEquals(124, result.getExitCode());
        assertTrue(result.getStdout().contains("partial-output"), result.getStdout());
    }

    @Test
    void reportsTimeoutFlagForSlowHelper() throws IOException {
        Path wrapper = wrapper("#!/bin/bash\nsleep 5\n");
        DeveloperPrivilegedService service = service(wrapper);
        long started = System.nanoTime();
        DeveloperPrivilegedService.DiagResult result =
                service.runDiagControlled("ping", "example.com", 1, null);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(result.isTimedOut());
        assertEquals(-1, result.getExitCode());
        assertTrue(elapsedMillis < 4500, "timeout took too long: " + elapsedMillis);
    }

    @Test
    void destroyProcessTreeAbortsRunningHelper() throws Exception {
        Path wrapper = wrapper("#!/bin/bash\nsleep 15\necho done\n");
        DeveloperPrivilegedService service = service(wrapper);
        AtomicReference<Process> processRef = new AtomicReference<>();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<DeveloperPrivilegedService.DiagResult> future = executor.submit(() ->
                    service.runDiagControlled("ping", "example.com", 30, process -> {
                        processRef.set(process);
                        synchronized (processRef) {
                            processRef.notifyAll();
                        }
                    }));
            long waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            synchronized (processRef) {
                while (processRef.get() == null && System.nanoTime() < waitDeadline) {
                    processRef.wait(50);
                }
            }
            assertNotNull(processRef.get(), "process observer was not called");
            long abortStart = System.nanoTime();
            DeveloperPrivilegedService.destroyProcessTree(processRef.get());
            DeveloperPrivilegedService.DiagResult result = future.get(3, TimeUnit.SECONDS);
            long abortMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - abortStart);
            assertFalse(result.isTimedOut());
            assertTrue(abortMillis < 3000, "abort took too long: " + abortMillis);
        } finally {
            executor.shutdownNow();
            Process process = processRef.get();
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
