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
package org.eblocker.server.common.network.unix;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.IpAddress;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Provides access to nameserver configuration of the system.
 */
public class DnsConfiguration {
    private final String resolvConfReadPath;
    private final String resolvConfWritePath;
    private static final Pattern nameserverPattern = Pattern.compile("^\\s*nameserver\\s+(\\S+)\\s*$");

    @Inject
    public DnsConfiguration(@Named("network.unix.nameserver.config.read.path") String resolvConfReadPath,
                            @Named("network.unix.nameserver.config.write.path") String resolvConfWritePath) {
        this.resolvConfReadPath = resolvConfReadPath;
        this.resolvConfWritePath = resolvConfWritePath;
    }

    public List<String> getNameserverAddresses() throws IOException {
        List<String> nameserverAddresses = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(resolvConfReadPath))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher matcher = nameserverPattern.matcher(line);
                if (matcher.matches()) {
                    try {
                        nameserverAddresses.add(IpAddress.parse(matcher.group(1)).toString());
                    } catch (IllegalArgumentException e) {
                        // Ignore non-address entries (e.g. comments or unsupported resolver syntax).
                    }
                }
            }
        }
        return nameserverAddresses;
    }

    public void setNameserverAddresses(List<String> nameserverAddresses) throws IOException {
        List<String> normalized = new ArrayList<>();
        for (String address : nameserverAddresses) {
            if (address == null || address.isBlank()) {
                continue;
            }
            try {
                normalized.add(IpAddress.parse(address.trim()).toString());
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid nameserver address: " + address, e);
            }
        }
        Path target = Paths.get(resolvConfWritePath);
        try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            for (String address : normalized) {
                writer.append("nameserver ");
                writer.append(address);
                writer.newLine();
            }
        }
        try {
            // The file is moved to /etc/resolv.conf by apply_network_configuration and must stay
            // readable by the unprivileged icapd service (no secrets are stored in resolv.conf).
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-r--r--"));
        } catch (UnsupportedOperationException e) {
            // non-POSIX filesystem: rely on default file permissions
        }
    }
}
