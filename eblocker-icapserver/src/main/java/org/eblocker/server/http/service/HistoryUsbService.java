package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/** Only fixed operations may reach script_wrapper. Credentials and V7 data travel via stdin. */
public class HistoryUsbService {
    private final String wrapper;

    @Inject
    public HistoryUsbService(@Named("script.wrapper.path") String wrapper) {
        this.wrapper = wrapper;
    }

    public void prepare(String password, byte[] verifiedBackup) {
        run("prepare", password, verifiedBackup);
    }

    public void reset(String password) {
        run("reset", password, null);
    }

    public void restore(String password) {
        run("restore", password, null);
    }

    private void run(String operation, String password, byte[] backup) {
        if (password == null || password.isBlank() || password.indexOf('\n') >= 0
                || password.indexOf('\r') >= 0 || password.indexOf('\0') >= 0
                || !StandardCharsets.UTF_8.newEncoder().canEncode(password)) {
            throw new BadRequestException("adminconsole.factory_reset.error.password_required");
        }
        byte[] secret = password.getBytes(StandardCharsets.UTF_8);
        try {
            if (secret.length > 512) {
                throw new BadRequestException("adminconsole.factory_reset.error.password_required");
            }
            Process process = new ProcessBuilder(wrapper, "history_usb", operation)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            // The watchdog covers a stalled stdin pipe as well as a slow USB medium.
            var completed = process.onExit().orTimeout(4, TimeUnit.MINUTES);
            completed.exceptionally(error -> process.destroyForcibly());
            try {
                try (OutputStream stdin = process.getOutputStream()) {
                    stdin.write(secret);
                    stdin.write('\n');
                    if (backup != null) {
                        stdin.write(backup);
                    }
                }
                if (completed.get().exitValue() != 0) {
                    throw new ConflictException("adminconsole.factory_reset.error.history_failed");
                }
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ConflictException("adminconsole.factory_reset.error.history_failed");
        } catch (IOException | java.util.concurrent.ExecutionException failure) {
            throw new ConflictException("adminconsole.factory_reset.error.history_failed");
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }
}
