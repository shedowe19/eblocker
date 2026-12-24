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
package org.eblocker.server.common.network;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Reads IPv6 neighbor entries from Linux using iproute2.
 */
@Singleton
public class LinuxNeighborTable implements NeighborTable {
    private static final Logger log = LoggerFactory.getLogger(LinuxNeighborTable.class);
    private static final Pattern MAC_PATTERN = Pattern.compile("^([0-9a-f]{2}:){5}[0-9a-f]{2}$");
    private static final long COMMAND_TIMEOUT_MILLIS = 1500;

    private final String interfaceName;
    private final String ipCommand;

    @Inject
    public LinuxNeighborTable(@Named("network.interface.name") String interfaceName) {
        this(interfaceName, defaultIpCommand());
    }

    LinuxNeighborTable(String interfaceName, String ipCommand) {
        this.interfaceName = interfaceName;
        this.ipCommand = ipCommand;
    }

    @Override
    public Optional<String> findHardwareAddress(IpAddress ipAddress) {
        if (!(ipAddress instanceof Ip6Address)) {
            return Optional.empty();
        }
        List<String> command = List.of(
                ipCommand, "-6", "-o", "neigh", "show", "to", ipAddress.toString(), "dev", interfaceName);
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(COMMAND_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                log.debug("neighbor lookup timed out for {}", ipAddress);
                process.destroyForcibly();
                return Optional.empty();
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                log.debug("neighbor lookup for {} exited with {}: {}", ipAddress, process.exitValue(), output.trim());
                return Optional.empty();
            }
            return parseHardwareAddress(output);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | RuntimeException e) {
            log.debug("neighbor lookup failed for {}", ipAddress, e);
            return Optional.empty();
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    static Optional<String> parseHardwareAddress(String output) {
        if (output == null) {
            return Optional.empty();
        }
        for (String line : output.split("\\R")) {
            String[] tokens = line.trim().split("\\s+");
            for (int i = 0; i < tokens.length - 1; ++i) {
                if (!"lladdr".equals(tokens[i])) {
                    continue;
                }
                if (line.contains("INCOMPLETE") || line.contains("FAILED")) {
                    break;
                }
                String mac = tokens[i + 1].toLowerCase(Locale.ROOT);
                if (MAC_PATTERN.matcher(mac).matches()) {
                    return Optional.of(mac);
                }
            }
        }
        return Optional.empty();
    }

    private static String defaultIpCommand() {
        for (String candidate : List.of("/usr/sbin/ip", "/sbin/ip")) {
            if (Files.isExecutable(Path.of(candidate))) {
                return candidate;
            }
        }
        return "ip";
    }
}
