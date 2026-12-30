package org.eblocker.server.common.developer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only system summary for the Developer Mode admin API.
 *
 * <p>JSON fields (consumed by the admin UI):
 * <ul>
 *   <li>{@code uptimeSeconds} — system uptime from {@code /proc/uptime}</li>
 *   <li>{@code loadAverage} — one-minute load average from the JVM OS MXBean</li>
 *   <li>{@code processors} — available processors</li>
 *   <li>{@code memoryTotalBytes}, {@code memoryAvailableBytes}, {@code memoryFreeBytes}
 *       — memory values from {@code /proc/meminfo} in bytes</li>
 *   <li>{@code diskPath}, {@code diskTotalBytes}, {@code diskUsableBytes}
 *       — root filesystem usage from {@link FileStore}</li>
 *   <li>{@code interfaces} — list of {@code {name, displayName, up, loopback, addresses}}</li>
 *   <li>{@code routes} — list of {@code {interfaceName, destination, gateway, mask, flags, metric}}
 *       from {@code /proc/net/route}</li>
 * </ul>
 */
public class DeveloperSystemInfo {

    private static final Logger log = LoggerFactory.getLogger(DeveloperSystemInfo.class);

    private final double uptimeSeconds;
    private final double loadAverage;
    private final int processors;
    private final long memoryTotalBytes;
    private final long memoryAvailableBytes;
    private final long memoryFreeBytes;
    private final String diskPath;
    private final long diskTotalBytes;
    private final long diskUsableBytes;
    private final List<NetworkInterfaceInfo> interfaces;
    private final List<RouteEntry> routes;

    public DeveloperSystemInfo(double uptimeSeconds, double loadAverage, int processors,
                               long memoryTotalBytes, long memoryAvailableBytes, long memoryFreeBytes,
                               String diskPath, long diskTotalBytes, long diskUsableBytes,
                               List<NetworkInterfaceInfo> interfaces, List<RouteEntry> routes) {
        this.uptimeSeconds = uptimeSeconds;
        this.loadAverage = loadAverage;
        this.processors = processors;
        this.memoryTotalBytes = memoryTotalBytes;
        this.memoryAvailableBytes = memoryAvailableBytes;
        this.memoryFreeBytes = memoryFreeBytes;
        this.diskPath = diskPath;
        this.diskTotalBytes = diskTotalBytes;
        this.diskUsableBytes = diskUsableBytes;
        this.interfaces = interfaces;
        this.routes = routes;
    }

    public static DeveloperSystemInfo collect() {
        double uptime = readUptimeSeconds();
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        double loadAverage = osBean.getSystemLoadAverage();
        int processors = osBean.getAvailableProcessors();
        MemoryInfo memory = readMemoryInfo();
        DiskInfo disk = readDiskInfo(Paths.get("/"));
        List<NetworkInterfaceInfo> interfaces = readInterfaces();
        List<RouteEntry> routes = readRoutes();
        return new DeveloperSystemInfo(uptime, loadAverage, processors,
                memory.totalBytes, memory.availableBytes, memory.freeBytes,
                disk.path, disk.totalBytes, disk.usableBytes, interfaces, routes);
    }

    public double getUptimeSeconds() {
        return uptimeSeconds;
    }

    public double getLoadAverage() {
        return loadAverage;
    }

    public int getProcessors() {
        return processors;
    }

    public long getMemoryTotalBytes() {
        return memoryTotalBytes;
    }

    public long getMemoryAvailableBytes() {
        return memoryAvailableBytes;
    }

    public long getMemoryFreeBytes() {
        return memoryFreeBytes;
    }

    public String getDiskPath() {
        return diskPath;
    }

    public long getDiskTotalBytes() {
        return diskTotalBytes;
    }

    public long getDiskUsableBytes() {
        return diskUsableBytes;
    }

    public List<NetworkInterfaceInfo> getInterfaces() {
        return interfaces;
    }

    public List<RouteEntry> getRoutes() {
        return routes;
    }

    private static double readUptimeSeconds() {
        try {
            String content = Files.readString(Paths.get("/proc/uptime"), StandardCharsets.US_ASCII);
            String[] parts = content.trim().split("\\s+");
            if (parts.length > 0) {
                return Double.parseDouble(parts[0]);
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Could not read system uptime", e);
        }
        return 0;
    }

    private static MemoryInfo readMemoryInfo() {
        long total = 0;
        long available = 0;
        long free = 0;
        Map<String, Long> values = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(Paths.get("/proc/meminfo"), StandardCharsets.US_ASCII)) {
                int separator = line.indexOf(':');
                if (separator <= 0) {
                    continue;
                }
                String key = line.substring(0, separator);
                String[] parts = line.substring(separator + 1).trim().split("\\s+");
                if (parts.length > 0) {
                    try {
                        values.put(key, Long.parseLong(parts[0]) * 1024L);
                    } catch (NumberFormatException ignored) {
                        // skip malformed line
                    }
                }
            }
            total = values.getOrDefault("MemTotal", 0L);
            free = values.getOrDefault("MemFree", 0L);
            available = values.getOrDefault("MemAvailable", free);
        } catch (IOException | RuntimeException e) {
            log.debug("Could not read system memory info", e);
        }
        return new MemoryInfo(total, available, free);
    }

    private static DiskInfo readDiskInfo(Path path) {
        try {
            FileStore store = Files.getFileStore(path);
            return new DiskInfo(path.toString(), store.getTotalSpace(), store.getUsableSpace());
        } catch (IOException | RuntimeException e) {
            log.debug("Could not read disk info for {}", path, e);
            return new DiskInfo(path.toString(), 0, 0);
        }
    }

    private static List<NetworkInterfaceInfo> readInterfaces() {
        List<NetworkInterfaceInfo> result = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> enumeration = NetworkInterface.getNetworkInterfaces();
            if (enumeration == null) {
                return result;
            }
            while (enumeration.hasMoreElements()) {
                NetworkInterface networkInterface = enumeration.nextElement();
                boolean up;
                try {
                    up = networkInterface.isUp();
                } catch (SocketException e) {
                    up = false;
                }
                boolean loopback;
                try {
                    loopback = networkInterface.isLoopback();
                } catch (SocketException e) {
                    loopback = false;
                }
                List<String> addresses = new ArrayList<>();
                Enumeration<InetAddress> inetAddresses = networkInterface.getInetAddresses();
                while (inetAddresses.hasMoreElements()) {
                    addresses.add(inetAddresses.nextElement().getHostAddress());
                }
                Collections.sort(addresses);
                result.add(new NetworkInterfaceInfo(networkInterface.getName(),
                        networkInterface.getDisplayName(), up, loopback, addresses));
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Could not read network interfaces", e);
        }
        result.sort(Comparator.comparing(NetworkInterfaceInfo::getName,
                Comparator.nullsFirst(Comparator.naturalOrder())));
        return result;
    }

    private static List<RouteEntry> readRoutes() {
        List<RouteEntry> result = new ArrayList<>();
        try {
            List<String> lines = Files.readAllLines(Paths.get("/proc/net/route"), StandardCharsets.US_ASCII);
            boolean header = true;
            for (String line : lines) {
                if (header) {
                    header = false;
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 8) {
                    continue;
                }
                result.add(new RouteEntry(parts[0],
                        formatIpv4(parts[1]),
                        formatIpv4(parts[2]),
                        formatIpv4(parts[7]),
                        parseHex(parts[3]),
                        parseDecimal(parts[6])));
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Could not read system routes", e);
        }
        return result;
    }

    private static String formatIpv4(String hex) {
        try {
            long value = Long.parseLong(hex, 16);
            return String.format("%d.%d.%d.%d",
                    value & 0xff, (value >> 8) & 0xff, (value >> 16) & 0xff, (value >> 24) & 0xff);
        } catch (NumberFormatException e) {
            return hex;
        }
    }

    private static int parseHex(String hex) {
        try {
            return Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int parseDecimal(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final class MemoryInfo {
        private final long totalBytes;
        private final long availableBytes;
        private final long freeBytes;

        private MemoryInfo(long totalBytes, long availableBytes, long freeBytes) {
            this.totalBytes = totalBytes;
            this.availableBytes = availableBytes;
            this.freeBytes = freeBytes;
        }
    }

    private static final class DiskInfo {
        private final String path;
        private final long totalBytes;
        private final long usableBytes;

        private DiskInfo(String path, long totalBytes, long usableBytes) {
            this.path = path;
            this.totalBytes = totalBytes;
            this.usableBytes = usableBytes;
        }
    }

    public static class NetworkInterfaceInfo {
        private final String name;
        private final String displayName;
        private final boolean up;
        private final boolean loopback;
        private final List<String> addresses;

        public NetworkInterfaceInfo(String name, String displayName, boolean up,
                                    boolean loopback, List<String> addresses) {
            this.name = name;
            this.displayName = displayName;
            this.up = up;
            this.loopback = loopback;
            this.addresses = addresses;
        }

        public String getName() {
            return name;
        }

        public String getDisplayName() {
            return displayName;
        }

        public boolean isUp() {
            return up;
        }

        public boolean isLoopback() {
            return loopback;
        }

        public List<String> getAddresses() {
            return addresses;
        }
    }

    public static class RouteEntry {
        private final String interfaceName;
        private final String destination;
        private final String gateway;
        private final String mask;
        private final int flags;
        private final int metric;

        public RouteEntry(String interfaceName, String destination, String gateway,
                          String mask, int flags, int metric) {
            this.interfaceName = interfaceName;
            this.destination = destination;
            this.gateway = gateway;
            this.mask = mask;
            this.flags = flags;
            this.metric = metric;
        }

        public String getInterfaceName() {
            return interfaceName;
        }

        public String getDestination() {
            return destination;
        }

        public String getGateway() {
            return gateway;
        }

        public String getMask() {
            return mask;
        }

        public int getFlags() {
            return flags;
        }

        public int getMetric() {
            return metric;
        }
    }
}
