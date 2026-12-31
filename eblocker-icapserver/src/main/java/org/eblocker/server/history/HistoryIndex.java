package org.eblocker.server.history;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.Set;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Expose only statistical checkpoints to ICAP. Never open a restored Redis, log or PCAP as ICAP. */
public final class HistoryIndex {
    static final Path INDEX = Path.of("/var/lib/eblocker-history-imports");
    private static final Set<String> GROUPS = Set.of("firewall", "filter", "dns", "events", "https", "usage");

    private HistoryIndex() {}

    public static void main(String[] args) throws IOException {
        if (Files.notExists(HistoryUsb.RESTORE, NOFOLLOW_LINKS)) return;
        project(HistoryUsb.RESTORE, INDEX, FileSystems.getDefault().getUserPrincipalLookupService()
                .lookupPrincipalByGroupName("icapd"));
    }

    static void project(Path restored, Path index, GroupPrincipal group) throws IOException {
        if (!Files.isDirectory(restored, NOFOLLOW_LINKS)) throw new IOException("Invalid history store");
        if (Files.notExists(index, NOFOLLOW_LINKS)) Files.createDirectory(index);
        protect(index, group, true);
        visit(restored, index, group, 0);
    }

    private static void visit(Path restored, Path index, GroupPrincipal group, int depth) throws IOException {
        if (depth > 64) throw new IOException("Too many nested backups");
        try (var dirs = Files.newDirectoryStream(restored, "history-*")) {
            for (Path dir : dirs) {
                String id = dir.getFileName().toString();
                if (!id.matches("history-[0-9]{13}-[0-9a-f-]{36}") || !Files.isDirectory(dir, NOFOLLOW_LINKS)) continue;
                Path lib = dir.resolve("var/lib");
                if (!Files.isDirectory(lib, NOFOLLOW_LINKS)) continue;
                if (!lib.toRealPath().equals(lib)) throw new IOException("Unexpected link");
                Path nested = lib.resolve("eblocker-restored");
                if (Files.isDirectory(nested, NOFOLLOW_LINKS)) visit(nested, index, group, depth + 1);
                Path dest = index.resolve(id);
                if (Files.exists(dest, NOFOLLOW_LINKS)) continue;
                Path live = lib.resolve("eblocker-history");
                Path stage = Files.createTempDirectory(index, ".index-");
                try {
                    Path summary = live.resolve("statistics-v1.json");
                    if (Files.isDirectory(live, NOFOLLOW_LINKS) && Files.isRegularFile(summary, NOFOLLOW_LINKS)) {
                        if (Files.size(summary) > 65536) throw new IOException("Invalid history summary");
                        Files.copy(summary, stage.resolve(summary.getFileName()), NOFOLLOW_LINKS);
                        protect(stage.resolve(summary.getFileName()), group, false);
                    } else if (Files.isDirectory(live, NOFOLLOW_LINKS)) {
                        // Older packages have no totals for data still in memory or in Redis.
                        // Link only typed history files. The restored parent remains root-only.
                        try (var walk = Files.walk(live, 4)) {
                            var iterator = walk.iterator();
                            while (iterator.hasNext()) {
                                Path file = iterator.next();
                                if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) continue;
                                Path rel = live.relativize(file);
                                String category = rel.getName(0).toString();
                                if (!GROUPS.contains(category) || !file.toString().endsWith(".json.gz")) continue;
                                if (rel.getNameCount() != (category.equals("firewall") ? 4 : 3)) continue;
                                Path link = stage.resolve(rel);
                                Files.createDirectories(link.getParent());
                                for (Path p = link.getParent(); !p.equals(stage); p = p.getParent()) protect(p, group, true);
                                Files.createLink(link, file);
                                protect(link, group, false);
                            }
                        }
                    }
                    protect(stage, group, true);
                    Files.move(stage, dest, StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    if (Files.exists(stage, NOFOLLOW_LINKS)) {
                        try (var walk = Files.walk(stage)) {
                            for (Path f : walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f);
                        }
                    }
                }
            }
        }
    }

    private static void protect(Path path, GroupPrincipal group, boolean directory) throws IOException {
        if (directory ? !Files.isDirectory(path, NOFOLLOW_LINKS) : !Files.isRegularFile(path, NOFOLLOW_LINKS))
            throw new IOException("Unexpected history path");
        Files.getFileAttributeView(path, PosixFileAttributeView.class, NOFOLLOW_LINKS).setGroup(group);
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(directory ? "rwxr-x---" : "rw-r-----"));
    }
}
