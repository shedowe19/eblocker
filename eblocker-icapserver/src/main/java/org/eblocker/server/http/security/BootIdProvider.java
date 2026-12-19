/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

/**
 * Provides an identifier for the current boot of the machine. On Linux this is the kernel boot ID.
 * If the boot ID cannot be read, a random value generated at process start is used instead.
 */
public class BootIdProvider {

    private static final Logger LOG = LoggerFactory.getLogger(BootIdProvider.class);
    private static final String BOOT_ID_PATH = "/proc/sys/kernel/random/boot_id";
    private static final String FALLBACK_BOOT_ID = UUID.randomUUID().toString();

    public String getBootId() {
        Path path = Paths.get(BOOT_ID_PATH);
        try {
            String bootId = new String(Files.readAllBytes(path), StandardCharsets.UTF_8).trim();
            if (!bootId.isEmpty()) {
                return bootId;
            }
            LOG.warn("Kernel boot ID file {} is empty, using process-start fallback", BOOT_ID_PATH);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Cannot read kernel boot ID from {}, using process-start fallback: {}", BOOT_ID_PATH, e.getMessage());
        }
        return FALLBACK_BOOT_ID;
    }
}
