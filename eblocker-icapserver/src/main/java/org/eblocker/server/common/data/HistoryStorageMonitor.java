package org.eblocker.server.common.data;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

/** Read-only background probes. Only fixed labels and numeric measurements leave the service. */
final class HistoryStorageMonitor {
    private static final Logger LOG = LoggerFactory.getLogger(HistoryStorageMonitor.class);
    private static final long MIB = 1048576L;
    private static final Path USB = Path.of("/opt/eblocker-icap/mnt");
    private static final Set<String> CAPACITY_ONLY = Set.of("system", "data", "runtime", "temporary", "imports", "usb");
    private final Map<String, Path> paths;
    private final IntSupplier reserve;
    private volatile Map<String, Long> sizes = Map.of();
    private volatile long measuredAt;
    private volatile Map<String, Volume> volumes = Map.of();
    private volatile long checkedAt;
    private Set<String> previous = Set.of();

    record Volume(long freeMiB, boolean warning) {}

    HistoryStorageMonitor(Path root, List<String> groups, IntSupplier reserve) {
        this.reserve = reserve;
        paths = new LinkedHashMap<>();
        paths.put("system", Path.of("/"));
        paths.put("data", Path.of("/var/lib"));
        paths.put("runtime", Path.of("/run"));
        paths.put("temporary", Path.of("/tmp"));
        groups.forEach(group -> paths.put(group, root.resolve(group)));
        paths.put("transactions", root.resolve("transactions"));
        paths.put("capture", Path.of("/var/lib/eblocker-history-capture"));
        paths.put("redis", Path.of("/var/lib/redis"));
        paths.put("logs", Path.of("/var/log"));
        paths.put("application", Path.of("/var/log/eblocker"));
        paths.put("squid", Path.of("/var/log/squid"));
        paths.put("dhcp", Path.of("/var/lib/dhcp"));
        paths.put("cache", Path.of("/var/cache/eblocker-icap"));
        paths.put("restored", Path.of("/var/lib/eblocker-restored"));
        // Imported read views hard-link restored data. Never count them a second time.
        paths.put("imports", Path.of("/var/lib/eblocker-history-imports"));
        paths.put("usb", USB);
    }

    void start(ScheduledExecutorService scheduler) {
        scheduler.scheduleWithFixedDelay(this::check, 0, 60, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(this::measure, 1, 600, TimeUnit.SECONDS);
    }

    static Volume volume(long usable, long total, boolean readOnly, int reserveMiB, boolean transientStore) {
        long free = usable / MIB;
        long threshold = transientStore ? Math.min(reserveMiB + 512L, total / MIB / 10) : reserveMiB + 512L;
        return new Volume(free, readOnly || free <= threshold);
    }

    static Volume probe(Path path, int reserveMiB, boolean transientStore) throws IOException {
        // The parent filesystem will host a writer's directory until its first creation.
        while (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) path = path.getParent();
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid storage directory");
        FileStore store = Files.getFileStore(path);
        return volume(store.getUsableSpace(), store.getTotalSpace(), store.isReadOnly() && !path.equals(Path.of("/")), reserveMiB, transientStore);
    }

    static Set<Path> mountPoints() throws IOException {
        Set<Path> result = new HashSet<>();
        for (String line : Files.readAllLines(Path.of("/proc/self/mountinfo"))) {
            String[] fields = line.split(" ", 6);
            if (fields.length < 6) throw new IOException("Invalid mount information");
            result.add(Path.of(fields[4].replace("\\040", " ").replace("\\011", "\t")
                    .replace("\\012", "\n").replace("\\134", "\\")));
        }
        return result;
    }

    void check() {
        Map<String, Volume> result = new LinkedHashMap<>();
        Set<String> warnings = new TreeSet<>();
        try {
            int limit = reserve.getAsInt();
            Set<Path> mounts = mountPoints();
            for (var entry : paths.entrySet()) {
                String label = entry.getKey();
                Path path = entry.getValue();
                if (label.equals("usb") && !mounts.contains(USB)) continue;
                try {
                    boolean small = Set.of("runtime", "temporary", "usb").contains(label);
                    Volume current = probe(path, limit, small);
                    if (!CAPACITY_ONLY.contains(label)) {
                        for (Path mount : mounts) {
                            if (!mount.equals(path) && mount.startsWith(path)) {
                                Volume nested = probe(mount, limit, false);
                                current = new Volume(Math.min(current.freeMiB(), nested.freeMiB()),
                                        current.warning() || nested.warning());
                            }
                        }
                    }
                    result.put(label, current);
                    if (current.warning()) warnings.add(label);
                } catch (IOException | RuntimeException e) {
                    result.put(label, new Volume(-1, true));
                    warnings.add(label);
                }
            }
        } catch (IOException | RuntimeException e) {
            warnings.add("monitor");
            result.put("system", new Volume(-1, true));
        }
        volumes = result;
        checkedAt = Instant.now().getEpochSecond();
        if (!warnings.equals(previous)) {
            if (warnings.isEmpty()) LOG.info("History storage recovered");
            else LOG.warn("Storage low, unavailable or read-only for {}. Check USB archive storage. No automatic cleanup.", warnings);
            previous = warnings;
        }
    }

    static long size(Path path) {
        try {
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return 0;
            if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return -1;
            long[] bytes = {0};
            Files.walkFileTree(path, new SimpleFileVisitor<>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Interrupted");
                    if (attrs.isRegularFile()) bytes[0] = Math.addExact(bytes[0], attrs.size());
                    return FileVisitResult.CONTINUE;
                }
            });
            return bytes[0];
        } catch (IOException | RuntimeException e) {
            // Access restricted (e.g. Redis or root-owned logs) or files changed during enumeration.
            return -1;
        }
    }

    void measure() {
        Map<String, Long> result = new LinkedHashMap<>();
        paths.forEach((key, path) -> {
            if (!CAPACITY_ONLY.contains(key)) result.put(key, size(path));
        });
        sizes = result;
        measuredAt = Instant.now().getEpochSecond();
    }

    boolean addStatus(Map<String, Object> status) {
        var current = volumes;
        status.put("volumes", current);
        status.put("groupBytes", sizes);
        status.put("checkedAt", checkedAt);
        status.put("measuredAt", measuredAt);
        return current.values().stream().anyMatch(Volume::warning)
                || (checkedAt != 0 && Instant.now().getEpochSecond() - checkedAt > 180);
    }
}
