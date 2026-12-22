/*
 * Copyright 2026 eBlocker Open Source GmbH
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
package org.eblocker.server.icap.transaction.processor;

import com.google.inject.Singleton;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * Optional ClamAV integration (clamdscan/clamscan). Uses an explicitly configured
 * command via system property {@code eblocker.httpsShield.clamav.command} or
 * environment variable {@code EBLOCKER_HTTPS_SHIELD_CLAMAV_COMMAND}, otherwise
 * searches PATH. If no scanner is configured/available, scan() returns UNAVAILABLE
 * and the built-in signatures remain the only protection.
 */
@Singleton
public class HttpsShieldClamAvScanner implements HttpsShieldMalwareScanner {

    private static final String COMMAND_PROPERTY = "eblocker.httpsShield.clamav.command";
    private static final String COMMAND_ENV = "EBLOCKER_HTTPS_SHIELD_CLAMAV_COMMAND";
    private static final long SCAN_TIMEOUT_MS = 5_000;

    private final String command;

    public HttpsShieldClamAvScanner() {
        this(resolveCommand());
    }

    HttpsShieldClamAvScanner(String command) {
        this.command = command == null || command.isBlank() ? null : command.trim();
    }

    @Override
    public ScanResult scan(byte[] content) {
        if (command == null || content == null) {
            return ScanResult.UNAVAILABLE;
        }
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("eblocker-clamav-", ".bin");
            Files.write(tempFile, content);
            ProcessBuilder processBuilder = new ProcessBuilder(command, "--no-summary", tempFile.toString());
            processBuilder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            processBuilder.redirectError(ProcessBuilder.Redirect.DISCARD);
            Process process = processBuilder.start();
            boolean finished = process.waitFor(SCAN_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
                return ScanResult.UNAVAILABLE;
            }
            int exitCode = process.exitValue();
            if (exitCode == 0) {
                return ScanResult.CLEAN;
            }
            if (exitCode == 1) {
                return ScanResult.INFECTED;
            }
            return ScanResult.UNAVAILABLE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ScanResult.UNAVAILABLE;
        } catch (IOException | RuntimeException e) {
            return ScanResult.UNAVAILABLE;
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Temp file cleanup is best effort.
                }
            }
        }
    }

    static String resolveCommand() {
        String configured = System.getProperty(COMMAND_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = System.getenv(COMMAND_ENV);
        }
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        String clamdscan = findOnPath("clamdscan");
        if (clamdscan != null) {
            return clamdscan;
        }
        return findOnPath("clamscan");
    }

    private static String findOnPath(String executable) {
        String path = System.getenv("PATH");
        if (path == null || path.isBlank()) {
            return null;
        }
        for (String directory : path.split(File.pathSeparator)) {
            if (directory.isBlank()) {
                continue;
            }
            Path candidate = Paths.get(directory, executable);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        return null;
    }
}
