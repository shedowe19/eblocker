package org.eblocker.server.common.network;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

@Singleton
public class WireGuardSystemProbeImpl implements WireGuardSystemProbe {

    private static final int DNS_LISTENER_PORT = 5300;

    private final Path ipv4RouteFile;
    private final Path ipv6ForwardingFile;
    private final Path ip6TablesNamesFile;
    private final Path wireGuardConfigDir;
    private final Path wireGuardIpv6File;
    private final int dnsListenerPort;

    @Inject
    public WireGuardSystemProbeImpl() {
        this(Paths.get("/proc/net/route"),
                Paths.get("/proc/sys/net/ipv6/conf/all/forwarding"),
                Paths.get("/proc/net/ip6_tables_names"),
                Paths.get("/etc/wireguard"),
                Paths.get("/etc/wireguard/wg0.ip6"),
                DNS_LISTENER_PORT);
    }

    WireGuardSystemProbeImpl(Path ipv4RouteFile, Path ipv6ForwardingFile,
                             Path ip6TablesNamesFile, Path wireGuardConfigDir) {
        this(ipv4RouteFile, ipv6ForwardingFile, ip6TablesNamesFile, wireGuardConfigDir,
                wireGuardConfigDir.resolve("wg0.ip6"), DNS_LISTENER_PORT);
    }

    WireGuardSystemProbeImpl(Path ipv4RouteFile, Path ipv6ForwardingFile,
                             Path ip6TablesNamesFile, Path wireGuardConfigDir,
                             Path wireGuardIpv6File, int dnsListenerPort) {
        this.ipv4RouteFile = ipv4RouteFile;
        this.ipv6ForwardingFile = ipv6ForwardingFile;
        this.ip6TablesNamesFile = ip6TablesNamesFile;
        this.wireGuardConfigDir = wireGuardConfigDir;
        this.wireGuardIpv6File = wireGuardIpv6File;
        this.dnsListenerPort = dnsListenerPort;
    }

    @Override
    public boolean isIpv4DefaultRoutePresent() {
        try {
            List<String> lines = Files.readAllLines(ipv4RouteFile, StandardCharsets.US_ASCII);
            for (int i = 1; i < lines.size(); i++) {
                String[] fields = lines.get(i).trim().split("\\s+");
                if (fields.length >= 4 && "00000000".equals(fields[1])) {
                    long flags = Long.parseLong(fields[3], 16);
                    if ((flags & 0x1L) != 0) {
                        return true;
                    }
                }
            }
        } catch (IOException | NumberFormatException ignored) {
            // Unreadable proc data is reported as not present.
        }
        return false;
    }

    @Override
    public boolean isIpv6ForwardingEnabled() {
        try {
            return Files.readString(ipv6ForwardingFile, StandardCharsets.US_ASCII).trim().equals("1");
        } catch (IOException ignored) {
            return false;
        }
    }

    @Override
    public boolean isIp6TablesNatAvailable() {
        try {
            for (String line : Files.readAllLines(ip6TablesNamesFile, StandardCharsets.US_ASCII)) {
                if ("nat".equals(line.trim())) {
                    return true;
                }
            }
        } catch (IOException ignored) {
            // Missing ip6tables table list means NAT66 capability is not visible.
        }
        return false;
    }

    @Override
    public boolean isWireGuardConfigDirPresent() {
        return Files.isDirectory(wireGuardConfigDir);
    }

    @Override
    public String readWireGuardIpv6Prefix() {
        if (!Files.isRegularFile(wireGuardIpv6File)) {
            return null;
        }
        try {
            String value = Files.readString(wireGuardIpv6File, StandardCharsets.US_ASCII).trim();
            return value.isEmpty() ? null : value;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public boolean isLocalDnsListenerReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", dnsListenerPort), 500);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
