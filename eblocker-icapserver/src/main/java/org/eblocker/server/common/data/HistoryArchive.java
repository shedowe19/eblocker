package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

/** Private snapshots outside Redis. Rotation never deletes a segment. */
@Singleton
public final class HistoryArchive {
    private static final List<String> GROUPS = List.of("firewall", "events", "dns", "filter", "https", "usage");
    private static final List<Integer> HOURS = List.of(1, 6, 12, 24, 168, 720);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private final Path root;
    private final ObjectMapper mapper;
    private final Map<String, Integer> settings = new LinkedHashMap<>();
    private final HistoryStorageMonitor monitor;
    private boolean loaded;
    private final java.util.Set<String> failed = new java.util.HashSet<>();

    @Inject
    public HistoryArchive(ObjectMapper mapper,
                          @com.google.inject.name.Named("lowPrioScheduledExecutor")
                          java.util.concurrent.ScheduledExecutorService scheduler) {
        this(Path.of("/var/lib/eblocker-history"), mapper);
        monitor.start(scheduler);
    }

    HistoryArchive(Path root, ObjectMapper mapper) {
        this.root = root;
        this.mapper = mapper;
        GROUPS.forEach(group -> settings.put(group, 24));
        settings.put("reserveMiB", 1024);
        monitor = new HistoryStorageMonitor(root, GROUPS, this::reserve);
    }

    private synchronized int reserve() {
        try {
            initialize();
            return settings.get("reserveMiB");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void initialize() throws IOException {
        if (loaded) return;
        directory(root);
        Path file = root.resolve("rotation.json");
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            Map<String, Integer> stored = mapper.readValue(Files.readAllBytes(file),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() {});
            validate(stored);
            settings.putAll(stored);
        }
        loaded = true;
    }

    private static Path directory(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectory(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        }
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid history directory");
        return path;
    }

    private void validate(Map<String, Integer> proposed) {
        if (!settings.keySet().equals(proposed.keySet()) || proposed.values().stream().anyMatch(java.util.Objects::isNull)
                || GROUPS.stream().anyMatch(group -> !HOURS.contains(proposed.get(group)))
                || !List.of(512, 1024, 2048, 4096).contains(proposed.get("reserveMiB"))) {
            throw new IllegalArgumentException("Invalid rotation settings");
        }
    }

    public synchronized Map<String, Object> status() throws IOException {
        Map<String, Object> status = new LinkedHashMap<>();
        boolean warning = monitor.addStatus(status);
        long free = -1;
        try {
            initialize();
            free = Files.getFileStore(root).getUsableSpace() / 1048576;
            status.put("settings", Map.copyOf(settings));
        } catch (IOException | IllegalArgumentException e) {
            status.put("settings", Map.of());
        }
        status.put("freeMiB", free);
        status.put("warning", warning || !failed.isEmpty() || free <= settings.get("reserveMiB") + 512);
        return status;
    }

    public synchronized void configure(Map<String, Integer> proposed) throws IOException {
        initialize();
        validate(proposed);
        publish(root.resolve("rotation.json"), mapper.writeValueAsBytes(proposed), false);
        settings.putAll(proposed);
    }

    private static void publish(Path target, byte[] bytes, boolean compress) throws IOException {
        Path tmp = Files.createTempFile(target.getParent(), ".writing-", ".tmp");
        try {
            if (compress) {
                try (GZIPOutputStream out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
                    out.write(bytes);
                }
            } else {
                Files.write(tmp, bytes);
            }
            try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            try (FileChannel dir = FileChannel.open(target.getParent(), StandardOpenOption.READ)) {
                dir.force(true);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public synchronized void append(String group, Object data) {
        write(group, null, Instant.now(), UUID.randomUUID().toString(), data);
    }

    public synchronized void firewall(String id, Instant begin, Object bin) {
        // A cumulative checkpoint replaces only the earlier snapshot of this exact bin.
        write("firewall", device(id), begin, Long.toString(begin.toEpochMilli()), bin);
    }

    private static String device(String id) {
        if (id == null || !id.matches("device:[a-fA-F0-9]{12}")) throw new IllegalArgumentException("Invalid device");
        return id.substring(7);
    }

    private void write(String group, String device, Instant time, String name, Object data) {
        if (!GROUPS.contains(group)) throw new IllegalArgumentException("Unknown history group");
        try {
            initialize();
            long seconds = settings.get(group) * 3600L;
            Instant start = Instant.ofEpochSecond(Math.floorDiv(time.getEpochSecond(), seconds) * seconds);
            Path folder = directory(root.resolve(group));
            if (device != null) folder = directory(folder.resolve(device));
            Path segment = directory(folder.resolve(TIME.format(start) + "-" + settings.get(group) + "h"));
            byte[] bytes = mapper.writeValueAsBytes(data);
            if (Files.getFileStore(segment).getUsableSpace() < settings.get("reserveMiB") * 1048576L + bytes.length) {
                throw new IOException("History storage reserve reached; attach archive storage");
            }
            publish(segment.resolve(name + ".json.gz"), bytes, true);
            failed.remove(group);
        } catch (IOException e) {
            failed.add(group);
            throw new UncheckedIOException("History unavailable; keeping source data", e);
        }
    }

    /** Called only by the explicitly confirmed developer operation. */
    public synchronized void purgeFirewall(String id) throws IOException {
        initialize();
        Path group = root.resolve("firewall");
        if (!Files.exists(group, LinkOption.NOFOLLOW_LINKS)) return;
        Path folder = directory(group).resolve(device(id));
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) return;
        directory(folder);
        try (var files = Files.walk(folder, 2)) {
            for (Path file : files.toList()) {
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && file.getFileName().toString().matches("[0-9]+\\.json\\.gz")) {
                    Files.delete(file);
                }
            }
        }
    }
}
