package org.eblocker.server.common.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UpdaterRuntimeStateTest {

    @TempDir
    Path tempDir;

    private UpdaterRuntimeState state(Path flag, Path pending, Path drain) {
        return new UpdaterRuntimeState(flag, pending, drain);
    }

    @Test
    public void defaultsWithoutStateFiles() {
        UpdaterRuntimeState.Snapshot snapshot = state(
                tempDir.resolve("reboot-required"),
                tempDir.resolve("pending"),
                tempDir.resolve("drain")).read();

        assertFalse(snapshot.isRebootPending());
        assertEquals("", snapshot.getRebootScheduledAt());
        assertEquals("", snapshot.getRebootReason());
        assertEquals("idle", snapshot.getDrainState());
    }

    @Test
    public void readsPendingRebootAndDrainState() throws IOException {
        Path flag = tempDir.resolve("reboot-required");
        Path pending = tempDir.resolve("pending");
        Path drain = tempDir.resolve("drain");
        Files.writeString(pending, "pending=1\n"
                + "reason=package-requested,linux-image-6.1.0-18-amd64\n"
                + "requestedAt=1767225600\n"
                + "automatic=1\n"
                + "state=draining\n"
                + "scheduledAt=1767226500\n");
        Files.writeString(drain, "state=draining\nphase=reboot\n");

        UpdaterRuntimeState.Snapshot snapshot = state(flag, pending, drain).read();

        String expected = ZonedDateTime.ofInstant(Instant.ofEpochSecond(1767226500L), TimeZone.getDefault().toZoneId()).toString();
        int bracket = expected.indexOf('[');
        if (bracket > 0) {
            expected = expected.substring(0, bracket);
        }
        assertTrue(snapshot.isRebootPending());
        assertEquals(expected, snapshot.getRebootScheduledAt());
        assertEquals("package-requested,linux-image-6.1.0-18-amd64", snapshot.getRebootReason());
        assertEquals("draining", snapshot.getDrainState());
    }

    @Test
    public void rebootFlagAloneImportsPackageRequestedReason() throws IOException {
        Path flag = tempDir.resolve("reboot-required");
        Files.writeString(flag, "");

        UpdaterRuntimeState.Snapshot snapshot = state(flag, tempDir.resolve("missing"), tempDir.resolve("missing2")).read();

        assertTrue(snapshot.isRebootPending());
        assertEquals("package-requested", snapshot.getRebootReason());
        assertEquals("idle", snapshot.getDrainState());
    }

    @Test
    public void sanitizesReasonAndRejectsUnknownDrainState() throws IOException {
        Path pending = tempDir.resolve("pending");
        Path drain = tempDir.resolve("drain");
        Files.writeString(pending, "pending=1\nreason=bad reason; rm -rf / <script>libc6\n");
        Files.writeString(drain, "state=unknown\n");

        UpdaterRuntimeState.Snapshot snapshot = state(tempDir.resolve("flag"), pending, drain).read();

        assertTrue(snapshot.isRebootPending());
        assertEquals("badreasonrm-rfscriptlibc6", snapshot.getRebootReason());
        assertEquals("idle", snapshot.getDrainState());
    }

    @Test
    public void ignoresSymlinkedOversizedAndMalformedFiles() throws IOException {
        Path real = tempDir.resolve("real");
        Files.writeString(real, "pending=1\nreason=libc6\n");
        Path link = tempDir.resolve("pending-link");
        Files.createSymbolicLink(link, real);
        Files.writeString(tempDir.resolve("oversized"), "pending=1\nreason=" + "a".repeat(5000) + "\n");
        Files.writeString(tempDir.resolve("wrong-flag"), "pending=0\n");

        UpdaterRuntimeState.Snapshot linked = state(tempDir.resolve("flag1"), link, tempDir.resolve("drain1")).read();
        assertFalse(linked.isRebootPending());

        UpdaterRuntimeState.Snapshot oversized = state(tempDir.resolve("flag2"), tempDir.resolve("oversized"), tempDir.resolve("drain2")).read();
        assertFalse(oversized.isRebootPending());

        UpdaterRuntimeState.Snapshot notPending = state(tempDir.resolve("flag3"), tempDir.resolve("wrong-flag"), tempDir.resolve("drain3")).read();
        assertFalse(notPending.isRebootPending());
        assertEquals("", notPending.getRebootReason());
        assertEquals("", notPending.getRebootScheduledAt());
    }

    @Test
    public void ignoresStaleReasonAndOutOfRangeScheduledAtWithoutPending() throws IOException {
        Path pending = tempDir.resolve("stale");
        Files.writeString(pending, "pending=0\nreason=libc6\nscheduledAt=999999999999999999999999\n");
        UpdaterRuntimeState.Snapshot snapshot = state(tempDir.resolve("flag4"), pending, tempDir.resolve("drain4")).read();
        assertFalse(snapshot.isRebootPending());
        assertEquals("", snapshot.getRebootReason());
        assertEquals("", snapshot.getRebootScheduledAt());
        assertEquals("idle", snapshot.getDrainState());
    }

    @Test
    public void corruptScheduledAtDoesNotFailRead() throws IOException {
        Path pending = tempDir.resolve("corrupt-scheduled");
        Files.writeString(pending, "pending=1\nreason=libc6\nscheduledAt=9223372036854775807\n");
        UpdaterRuntimeState.Snapshot snapshot = state(tempDir.resolve("flag5"), pending, tempDir.resolve("drain5")).read();
        assertTrue(snapshot.isRebootPending());
        assertEquals("libc6", snapshot.getRebootReason());
        assertEquals("", snapshot.getRebootScheduledAt());
    }
}
