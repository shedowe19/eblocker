package org.eblocker.server.history;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.EnumSet;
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
                .lookupPrincipalByGroupName("icapd"), HistoryUsb.rootOwner());
    }

    static void project(Path restored, Path index, GroupPrincipal group) throws IOException {
        project(restored, index, group, HistoryUsb.rootOwner());
    }

    static void project(Path restored, Path index, GroupPrincipal group, UserPrincipal expectedOwner) throws IOException {
        try (SecureDirectoryStream<Path> restoredDir = HistoryUsb.openVerifiedChildDirectory(
                restored, expectedOwner, false, true);
             SecureDirectoryStream<Path> indexDir = HistoryUsb.openVerifiedChildDirectory(
                     index, expectedOwner, true, false)) {
            cleanStale(index, expectedOwner);
            visit(restored, restoredDir, index, indexDir, group, expectedOwner, 0);
        }
    }

    private static void cleanStale(Path index, UserPrincipal expectedOwner) throws IOException {
        if (Files.notExists(index, NOFOLLOW_LINKS)) return;
        try (var entries = Files.newDirectoryStream(index, ".index-*")) {
            for (Path entry : entries) {
                PosixFileAttributes attrs = Files.readAttributes(entry, PosixFileAttributes.class, NOFOLLOW_LINKS);
                if (!attrs.isDirectory() || attrs.isSymbolicLink()) continue;
                if (!attrs.owner().getName().equals(expectedOwner.getName())) continue;
                deleteTree(entry);
            }
        }
    }

    private static void deleteTree(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void visit(Path restored, SecureDirectoryStream<Path> restoredDir,
                              Path index, SecureDirectoryStream<Path> indexDir,
                              GroupPrincipal group, UserPrincipal expectedOwner, int depth) throws IOException {
        if (depth > 64) throw new IOException("Too many nested backups");
        try (var dirs = Files.newDirectoryStream(restored, "history-*")) {
            for (Path dir : dirs) {
                String id = dir.getFileName().toString();
                if (!id.matches("history-[0-9]{13}-[0-9a-f-]{36}")) continue;
                PosixFileAttributes dirAttrs;
                try {
                    dirAttrs = Files.readAttributes(dir, PosixFileAttributes.class, NOFOLLOW_LINKS);
                } catch (NoSuchFileException missing) {
                    continue;
                }
                if (!dirAttrs.isDirectory() || dirAttrs.isSymbolicLink()) continue;
                if (!dirAttrs.owner().getName().equals(expectedOwner.getName())) continue;
                try (SecureDirectoryStream<Path> verifiedDir = restoredDir.newDirectoryStream(
                        dir.getFileName(), NOFOLLOW_LINKS)) {
                    PosixFileAttributeView dirView = verifiedDir.getFileAttributeView(PosixFileAttributeView.class);
                    if (dirView == null || !dirView.readAttributes().isDirectory()
                            || !dirView.readAttributes().owner().getName().equals(expectedOwner.getName())) continue;
                }
                Path lib = dir.resolve("var/lib");
                if (!Files.isDirectory(lib, NOFOLLOW_LINKS)) continue;
                requireNoLink(lib);
                Path nested = lib.resolve("eblocker-restored");
                if (Files.isDirectory(nested, NOFOLLOW_LINKS)) {
                    try (SecureDirectoryStream<Path> nestedDir = HistoryUsb.openVerifiedChildDirectory(
                            nested, expectedOwner, false, true)) {
                        visit(nested, nestedDir, index, indexDir, group, expectedOwner, depth + 1);
                    }
                }
                Path dest = index.resolve(id);
                if (Files.exists(dest, NOFOLLOW_LINKS)) continue;
                Path live = lib.resolve("eblocker-history");
                Path stage = Files.createTempDirectory(index, ".index-",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
                Path stageName = stage.getFileName();
                try {
                    try (SecureDirectoryStream<Path> stageDir = indexDir.newDirectoryStream(stageName, NOFOLLOW_LINKS)) {
                        validateStage(stageDir, expectedOwner);
                        Path summary = live.resolve("statistics-v1.json");
                        if (Files.isDirectory(live, NOFOLLOW_LINKS) && Files.isRegularFile(summary, NOFOLLOW_LINKS)) {
                            requireOwned(summary, expectedOwner);
                            if (Files.size(summary) > 65536) throw new IOException("Invalid history summary");
                            copyFile(summary, stage, stageDir, Path.of(summary.getFileName().toString()),
                                    expectedOwner);
                            protect(stage.resolve(summary.getFileName()), group, expectedOwner, false);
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
                                    requireOwned(file, expectedOwner);
                                    Path link = stage.resolve(rel);
                                    Files.createDirectories(link.getParent(), PosixFilePermissions.asFileAttribute(
                                            PosixFilePermissions.fromString("rwx------")));
                                    for (Path p = link.getParent(); !p.equals(stage); p = p.getParent()) {
                                        protect(p, group, expectedOwner, true);
                                    }
                                    requireOwned(link.getParent(), expectedOwner);
                                    Files.createLink(link, file);
                                    protect(link, group, expectedOwner, false);
                                }
                            }
                        }
                        protect(stage, group, expectedOwner, true);
                        indexDir.move(stageName, indexDir, Path.of(id));
                    }
                } finally {
                    if (Files.exists(stage, NOFOLLOW_LINKS)) deleteTree(stage);
                }
            }
        }
    }

    private static void requireNoLink(Path path) throws IOException {
        if (Files.isSymbolicLink(path) || !path.toRealPath().equals(path)) {
            throw new IOException("Unexpected link");
        }
    }

    private static void requireOwned(Path path, UserPrincipal expectedOwner) throws IOException {
        PosixFileAttributes attrs = Files.readAttributes(path, PosixFileAttributes.class, NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink()) throw new IOException("Unexpected link");
        if (!attrs.owner().getName().equals(expectedOwner.getName())) {
            throw new IOException("Unexpected owner: " + path);
        }
    }

    private static void validateStage(SecureDirectoryStream<Path> stage, UserPrincipal expectedOwner) throws IOException {
        PosixFileAttributeView view = stage.getFileAttributeView(PosixFileAttributeView.class);
        if (view == null) throw new IOException("Missing attribute view");
        PosixFileAttributes attrs = view.readAttributes();
        if (!attrs.isDirectory() || attrs.isSymbolicLink()) throw new IOException("Invalid history stage");
        if (!attrs.owner().getName().equals(expectedOwner.getName())) throw new IOException("Invalid stage owner");
        Set<PosixFilePermission> perms = attrs.permissions();
        if (perms.contains(PosixFilePermission.GROUP_WRITE) || perms.contains(PosixFilePermission.OTHERS_WRITE)
                || perms.contains(PosixFilePermission.GROUP_READ) || perms.contains(PosixFilePermission.GROUP_EXECUTE)
                || perms.contains(PosixFilePermission.OTHERS_READ) || perms.contains(PosixFilePermission.OTHERS_EXECUTE)) {
            throw new IOException("Invalid stage permissions");
        }
    }

    private static void copyFile(Path source, Path stage, SecureDirectoryStream<Path> stageDir, Path relative,
                                 UserPrincipal expectedOwner) throws IOException {
        requireOwned(source, expectedOwner);
        try (InputStream in = Files.newInputStream(source, NOFOLLOW_LINKS)) {
            Set<OpenOption> options = new java.util.HashSet<>(Set.of(StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, NOFOLLOW_LINKS));
            SeekableByteChannel channel = stageDir.newByteChannel(relative, options,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            try (OutputStream out = Channels.newOutputStream(channel)) {
                in.transferTo(out);
            }
        }
    }

    private static void protect(Path path, GroupPrincipal group, UserPrincipal expectedOwner, boolean directory)
            throws IOException {
        requireOwned(path, expectedOwner);
        PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class, NOFOLLOW_LINKS);
        if (view == null) throw new IOException("Missing POSIX view");
        PosixFileAttributes attrs = view.readAttributes();
        if (directory ? !attrs.isDirectory() : !attrs.isRegularFile()) {
            throw new IOException("Unexpected history path");
        }
        view.setGroup(group);
        view.setPermissions(PosixFilePermissions.fromString(directory ? "rwxr-x---" : "rw-r-----"));
    }
}
