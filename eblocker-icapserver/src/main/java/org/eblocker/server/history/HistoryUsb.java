package org.eblocker.server.history;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.security.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static java.nio.file.StandardOpenOption.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Root worker. No paths or password on the command line. EBH1 uses bounded,
 * individually authenticated records with a mandatory authenticated end. */
public final class HistoryUsb {
    static final Path USB = Path.of("/opt/eblocker-icap/mnt");
    static final Path STATE = Path.of("/run/eblocker-history-usb");
    static final Path RESTORE = Path.of("/var/lib/eblocker-restored");
    static final List<String> ROOTS = List.of("var/lib/eblocker-history", "var/lib/eblocker-history-capture",
            "var/lib/redis", "var/log", "var/lib/eblocker-restored", "var/lib/dhcp", "var/cache/eblocker-icap");
    static final String CONFIG = "configuration.eblocker";
    static final int CHUNK = 512 * 1024;
    static final int LIMIT = 32 * 1024 * 1024;
    static final int MAX_RESTORE_ENTRIES = 200_000;
    static final long MAX_RESTORE_BYTES = 8L * 1024 * 1024 * 1024;
    static final long MAX_RESTORE_FILE_BYTES = 4L * 1024 * 1024 * 1024;
    static final long MAX_RESTORE_RECORDS = 2_000_000L;
    static final long MAX_ARCHIVE_BYTES = 16L * 1024 * 1024 * 1024;
    static final long MAX_CFG_FILE_BYTES = LIMIT + 65536L;
    static final int MAX_USB_SCAN_ENTRIES = MAX_RESTORE_ENTRIES;
    private static final Pattern HISTORY_ID = Pattern.compile("[0-9]{13}-[a-f0-9-]{36}");
    private static final Pattern ARCHIVE_FILE = Pattern.compile("history-[0-9]{13}-[a-f0-9-]{36}\\.ebh");
    private static final Pattern STALE_HISTORY_FILE =
            Pattern.compile("history-([0-9]{13}-[a-f0-9-]{36})\\.(cfg|partial)");
    static final SecureRandom RANDOM = new SecureRandom();

    static void require(boolean ok) throws IOException {
        if (!ok) throw new IOException("USB history verification failed");
    }

    static final class RestoreLimits {
        final int entries;
        final long bytes;
        final long fileBytes;
        final long records;

        RestoreLimits(int entries, long bytes, long fileBytes, long records) {
            this.entries = entries;
            this.bytes = bytes;
            this.fileBytes = fileBytes;
            this.records = records;
        }

        static final RestoreLimits DEFAULT = new RestoreLimits(MAX_RESTORE_ENTRIES, MAX_RESTORE_BYTES,
                MAX_RESTORE_FILE_BYTES, MAX_RESTORE_RECORDS);
    }

    static final class RestoreBudget {
        final RestoreLimits limits;
        long entries, bytes, records;

        RestoreBudget(RestoreLimits limits) {
            this.limits = limits;
        }

        void entry() throws IOException {
            require(++entries <= limits.entries);
        }

        void record() throws IOException {
            require(++records <= limits.records);
        }

        void bytes(long count) throws IOException {
            require(count >= 0 && count <= limits.fileBytes);
            require(bytes <= limits.bytes - count);
            bytes += count;
        }
    }

    static final class SecretBytes extends ByteArrayOutputStream {
        void wipe() {
            Arrays.fill(buf, 0, count, (byte) 0);
            count = 0;
        }
    }

    static final class Records implements AutoCloseable {
        final byte[] encodedKey = new byte[32];
        final MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long index;

        Records(char[] pass, byte[] salt) throws Exception {
            require(salt.length == 32);
            PBEKeySpec spec = new PBEKeySpec(pass, salt, 600000, 256);
            byte[] encoded = null;
            try {
                encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded();
                require(encoded != null && encoded.length == encodedKey.length);
                System.arraycopy(encoded, 0, encodedKey, 0, encodedKey.length);
            } finally {
                spec.clearPassword();
                if (encoded != null) Arrays.fill(encoded, (byte) 0);
            }
        }

        @Override
        public void close() {
            Arrays.fill(encodedKey, (byte) 0);
        }

        byte[] crypt(int mode, byte[] data) throws Exception {
            require(index < Integer.MAX_VALUE);
            byte[] nonce = ByteBuffer.allocate(12).putInt(0x45424831).putLong(index++).array();
            SecretKeySpec key = new SecretKeySpec(encodedKey, "AES");
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode, key, new GCMParameterSpec(128, nonce));
                return cipher.doFinal(data);
            } finally {
                // SecretKeySpec does not expose a public destroy on JDK 17; drop the
                // short-lived copy here while the persistent token is wiped on close().
                Arrays.fill(nonce, (byte) 0);
            }
        }

        void write(DataOutputStream out, byte[] plain) throws Exception {
            byte[] encrypted = crypt(Cipher.ENCRYPT_MODE, plain);
            out.writeInt(encrypted.length);
            out.write(encrypted);
            record(plain);
        }

        byte[] read(DataInputStream in, RestoreBudget budget) throws Exception {
            budget.record();
            int size = in.readInt();
            require(size >= 16 && size <= CHUNK + 16);
            byte[] bytes = in.readNBytes(size);
            require(bytes.length == size);
            byte[] plain = crypt(Cipher.DECRYPT_MODE, bytes);
            record(plain);
            return plain;
        }

        void record(byte[] data) {
            digest.update(ByteBuffer.allocate(4).putInt(data.length).array());
            digest.update(data);
        }

        void file(DataOutputStream out, String name, InputStream src, long size) throws Exception {
            byte[] header = name.getBytes(StandardCharsets.UTF_8);
            require(header.length > 0 && header.length <= 8192);
            write(out, header);
            while (size > 0) {
                byte[] chunk = src.readNBytes((int)Math.min(size, CHUNK));
                require(chunk.length > 0);
                write(out, chunk);
                size -= chunk.length;
            }
            write(out, new byte[0]);
        }
    }

    static void capture(Records records, DataOutputStream out, Path base) throws Exception {
        for (String root : ROOTS) {
            Path dir = base.resolve(root);
            if (Files.notExists(dir, LinkOption.NOFOLLOW_LINKS)) continue;
            require(Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS));
            try (var walk = Files.walk(dir)) {
                Iterator<Path> paths = walk.iterator();
                while (paths.hasNext()) {
                    Path p = paths.next();
                    if (root.startsWith("var/cache/") && !p.getFileName().toString().startsWith("stats.db")) continue;
                    BasicFileAttributes attr = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (!attr.isRegularFile()) continue;
                    require(p.toRealPath().equals(p));
                    try (InputStream src = Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS)) {
                        records.file(out, base.relativize(p).toString(), src, attr.size());
                    }
                    if (!root.equals("var/log")) {
                        BasicFileAttributes after = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                        require(after.size() == attr.size() && after.lastModifiedTime().equals(attr.lastModifiedTime()));
                    }
                }
            }
        }
    }

    static byte[] seal(Path target, char[] pass, byte[] config, Path base) throws Exception {
        byte[] salt = new byte[32];
        RANDOM.nextBytes(salt);
        boolean created = false;
        try (Records records = new Records(pass, salt)) {
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(target, CREATE_NEW, WRITE, NOFOLLOW_LINKS))) {
                created = true;
                out.writeInt(0x45424831);
                out.write(salt);
                records.file(out, CONFIG, new ByteArrayInputStream(config), config.length);
                if (base != null) capture(records, out, base);
                records.write(out, new byte[0]);
            }
            try (var channel = java.nio.channels.FileChannel.open(target, WRITE, LinkOption.NOFOLLOW_LINKS)) {
                channel.force(true);
            }
            return records.digest.digest();
        } catch (Exception e) {
            if (created) Files.deleteIfExists(target);
            throw e;
        }
    }

    static UserPrincipal ownerOf(Path path) throws IOException {
        return Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
    }

    static boolean sameOwner(Path path, UserPrincipal expected) throws IOException {
        if (expected == null) return true;
        PosixFileAttributes attrs = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attrs.owner().getName().equals(expected.getName());
    }

    private static void validateDirectoryHandle(SecureDirectoryStream<Path> dir, UserPrincipal expectedOwner,
                                                boolean allowGroupRead, boolean requirePrivate) throws IOException {
        PosixFileAttributeView view = dir.getFileAttributeView(PosixFileAttributeView.class);
        require(view != null);
        PosixFileAttributes attrs = view.readAttributes();
        require(attrs.isDirectory() && !attrs.isSymbolicLink());
        require(expectedOwner == null || attrs.owner().getName().equals(expectedOwner.getName()));
        Set<PosixFilePermission> perms = attrs.permissions();
        require(!perms.contains(PosixFilePermission.GROUP_WRITE));
        require(!perms.contains(PosixFilePermission.OTHERS_WRITE));
        require(!perms.contains(PosixFilePermission.OTHERS_READ));
        require(!perms.contains(PosixFilePermission.OTHERS_EXECUTE));
        if (requirePrivate) {
            require(!perms.contains(PosixFilePermission.GROUP_READ));
            require(!perms.contains(PosixFilePermission.GROUP_EXECUTE));
        } else if (!allowGroupRead) {
            require(!perms.contains(PosixFilePermission.GROUP_READ));
            require(!perms.contains(PosixFilePermission.GROUP_EXECUTE));
        }
    }

    private static void validateParent(Path path, UserPrincipal expectedOwner) throws IOException {
        Path parent = path.toAbsolutePath().normalize().getParent();
        require(parent != null);
        PosixFileAttributes attrs = Files.readAttributes(parent, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        require(attrs.isDirectory() && !attrs.isSymbolicLink());
        require(expectedOwner == null || attrs.owner().getName().equals(expectedOwner.getName()));
        Set<PosixFilePermission> perms = attrs.permissions();
        require(!perms.contains(PosixFilePermission.GROUP_WRITE));
        require(!perms.contains(PosixFilePermission.OTHERS_WRITE));
    }

    static SecureDirectoryStream<Path> openVerifiedChildDirectory(Path path, UserPrincipal expectedOwner,
                                                                    boolean allowGroupRead, boolean requirePrivate) throws IOException {
        Path abs = path.toAbsolutePath().normalize();
        Path parent = abs.getParent();
        require(parent != null);
        validateParent(abs, expectedOwner);
        DirectoryStream<Path> parentStream = Files.newDirectoryStream(parent);
        try {
            require(parentStream instanceof SecureDirectoryStream);
            SecureDirectoryStream<Path> ps = (SecureDirectoryStream<Path>) parentStream;
            SecureDirectoryStream<Path> child = ps.newDirectoryStream(abs.getFileName(), LinkOption.NOFOLLOW_LINKS);
            try {
                validateDirectoryHandle(child, expectedOwner, allowGroupRead, requirePrivate);
                return child;
            } catch (IOException e) {
                child.close();
                throw e;
            }
        } finally {
            parentStream.close();
        }
    }

    private static void requireOwnedPath(Path path, UserPrincipal expectedOwner, boolean directory) throws IOException {
        PosixFileAttributes attrs = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        require(attrs.isDirectory() == directory && !attrs.isSymbolicLink());
        if (directory) require(attrs.isDirectory());
        else require(attrs.isRegularFile());
        require(expectedOwner == null || attrs.owner().getName().equals(expectedOwner.getName()));
    }

    private static OutputStream createSecureFile(SecureDirectoryStream<Path> dir, Path dirPath, Path relative,
                                                 UserPrincipal expectedOwner) throws IOException {
        require(relative != null && !relative.isAbsolute() && relative.normalize().equals(relative));
        Path first = relative.getName(0);
        String name = first.toString();
        require(!name.isEmpty() && !name.equals(".") && !name.equals(".."));
        if (relative.getNameCount() == 1) {
            Set<OpenOption> options = new HashSet<>(Set.of(CREATE_NEW, WRITE, LinkOption.NOFOLLOW_LINKS));
            SeekableByteChannel channel = dir.newByteChannel(first, options,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            return Channels.newOutputStream(channel);
        }
        Path childPath = dirPath.resolve(name);
        try {
            Files.createDirectory(childPath, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        } catch (FileAlreadyExistsException ignored) {
        }
        requireOwnedPath(childPath, expectedOwner, true);
        require(!Files.isSymbolicLink(childPath));
        try (SecureDirectoryStream<Path> child = dir.newDirectoryStream(first, LinkOption.NOFOLLOW_LINKS)) {
            return createSecureFile(child, childPath, relative.subpath(1, relative.getNameCount()),
                    expectedOwner);
        }
    }

    static byte[] read(Path file, char[] pass, Path dest, ByteArrayOutputStream config) throws Exception {
        BasicFileAttributes srcAttrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        require(srcAttrs.isRegularFile() && !srcAttrs.isSymbolicLink());
        if (dest == null) {
            return read(file, pass, config, RestoreLimits.DEFAULT, null, null, null);
        }
        PosixFileAttributes destAttrs = Files.readAttributes(dest, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        require(destAttrs.isDirectory() && !destAttrs.isSymbolicLink());
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dest)) {
            require(ds instanceof SecureDirectoryStream);
            return read(file, pass, config, RestoreLimits.DEFAULT,
                    (SecureDirectoryStream<Path>) ds, dest, null);
        }
    }

    private static byte[] read(Path file, char[] pass, ByteArrayOutputStream config, RestoreLimits limits,
                               SecureDirectoryStream<Path> destDir, Path destPath, UserPrincipal expectedOwner)
            throws Exception {
        RestoreBudget budget = new RestoreBudget(limits);
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))) {
            require(in.readInt() == 0x45424831);
            byte[] salt = in.readNBytes(32);
            try (Records records = new Records(pass, salt)) {
                boolean first = true;
                while (true) {
                    byte[] header = records.read(in, budget);
                    if (header.length == 0) break;
                    require(header.length <= 8192);
                    String name = StandardCharsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(header)).toString();
                    require(first ? name.equals(CONFIG) : ROOTS.stream().anyMatch(root -> name.startsWith(root + "/")));
                    Path path = Path.of(name);
                    require(!path.isAbsolute() && path.normalize().toString().equals(name));
                    budget.entry();
                    OutputStream output = OutputStream.nullOutputStream();
                    if (destDir != null) {
                        require(destPath != null);
                        require(destPath.resolve(path).normalize().startsWith(destPath));
                        output = createSecureFile(destDir, destPath, path, expectedOwner);
                    } else if (first && config != null) {
                        output = config;
                    }
                    Long fileBytes = first ? null : 0L;
                    try (OutputStream sink = output) {
                        while (true) {
                            byte[] bytes = records.read(in, budget);
                            if (bytes.length == 0) break;
                            budget.bytes(bytes.length);
                            if (first) {
                                long count = (fileBytes == null ? 0 : fileBytes) + bytes.length;
                                require(count <= LIMIT);
                                fileBytes = count;
                            } else {
                                fileBytes += bytes.length;
                                require(fileBytes <= limits.fileBytes);
                            }
                            sink.write(bytes);
                        }
                        if (first) require(fileBytes != null && fileBytes > 0);
                    }
                    first = false;
                }
                require(!first && in.read() == -1);
                return records.digest.digest();
            }
        }
    }

    static UserPrincipal rootOwner() throws IOException {
        return FileSystems.getDefault().getUserPrincipalLookupService().lookupPrincipalByName("root");
    }

    static String selectArchive(Path usb, long maxBytes) throws IOException {
        return selectArchive(usb, maxBytes, MAX_USB_SCAN_ENTRIES);
    }

    static String selectArchive(Path usb, long maxBytes, int maxEntries) throws IOException {
        require(maxEntries >= 1);
        BasicFileAttributes usbAttrs = Files.readAttributes(usb, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        require(usbAttrs.isDirectory() && !usbAttrs.isSymbolicLink());
        String selected = null;
        int scanned = 0;
        try (var list = Files.newDirectoryStream(usb)) {
            for (Path p : list) {
                require(++scanned <= maxEntries);
                String name = p.getFileName().toString();
                if (!ARCHIVE_FILE.matcher(name).matches()) continue;
                BasicFileAttributes attrs = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attrs.isRegularFile() || attrs.isSymbolicLink()) continue;
                if (attrs.size() <= 0 || attrs.size() > maxBytes) continue;
                if (selected == null || name.compareTo(selected) > 0) selected = name;
            }
        }
        require(selected != null);
        return selected;
    }

    /** Remove stale encrypted config and interrupted archive files. The active proof's .cfg is kept. */
    static void cleanStaleUsbFiles(Path usb, String keepId) throws IOException {
        cleanStaleUsbFiles(usb, keepId, MAX_USB_SCAN_ENTRIES);
    }

    static void cleanStaleUsbFiles(Path usb, String keepId, int maxEntries) throws IOException {
        require(maxEntries >= 1);
        require(keepId == null || HISTORY_ID.matcher(keepId).matches());
        BasicFileAttributes usbAttrs = Files.readAttributes(usb, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        require(usbAttrs.isDirectory() && !usbAttrs.isSymbolicLink());
        int scanned = 0;
        try (var list = Files.newDirectoryStream(usb)) {
            for (Path p : list) {
                require(++scanned <= maxEntries);
                Matcher matcher = STALE_HISTORY_FILE.matcher(p.getFileName().toString());
                if (!matcher.matches()) continue;
                String id = matcher.group(1);
                boolean cfg = matcher.group(2).equals("cfg");
                if (cfg && keepId != null && keepId.equals(id)) continue;
                BasicFileAttributes attrs;
                try {
                    attrs = Files.readAttributes(p, BasicFileAttributes.class, NOFOLLOW_LINKS);
                } catch (NoSuchFileException missing) {
                    continue;
                }
                if (!attrs.isRegularFile() || attrs.isSymbolicLink()) continue;
                long maxBytes = cfg ? MAX_CFG_FILE_BYTES : MAX_ARCHIVE_BYTES;
                if (attrs.size() <= 0 || attrs.size() > maxBytes) continue;
                try {
                    Files.deleteIfExists(p);
                } catch (NoSuchFileException missing) {
                    // already removed
                }
            }
        }
    }

    private static List<String> readProof(Path proof) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(proof, BasicFileAttributes.class, NOFOLLOW_LINKS);
        require(attrs.isRegularFile() && !attrs.isSymbolicLink());
        require(attrs.size() > 0 && attrs.size() <= 4096);
        List<String> lines = Files.readAllLines(proof);
        require(lines.size() >= 2);
        return lines;
    }

    private static void deleteTree(Path root) throws IOException {
        if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) return;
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

    private static void cleanStale(Path parent, String prefix, UserPrincipal expectedOwner) throws IOException {
        if (Files.notExists(parent, LinkOption.NOFOLLOW_LINKS)) return;
        try (var entries = Files.newDirectoryStream(parent, prefix + "*")) {
            for (Path entry : entries) {
                PosixFileAttributes attrs = Files.readAttributes(entry, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attrs.isDirectory() || attrs.isSymbolicLink()) continue;
                if (expectedOwner != null && !attrs.owner().getName().equals(expectedOwner.getName())) continue;
                deleteTree(entry);
            }
        }
    }

    static String restore(char[] pass) throws Exception {
        return restore(pass, USB, RESTORE, rootOwner(), RestoreLimits.DEFAULT);
    }

    static String restore(char[] pass, Path usb, Path restorePath, UserPrincipal expectedOwner, RestoreLimits limits)
            throws Exception {
        try (SecureDirectoryStream<Path> restore = openVerifiedChildDirectory(restorePath, expectedOwner, false, true)) {
            cleanStale(restorePath, ".pending-", expectedOwner);
            String name = selectArchive(usb, MAX_ARCHIVE_BYTES);
            Path src = usb.resolve(name);
            byte[] expected = read(src, pass, null, limits, null, null, null);
            String outputName = name.substring(0, name.length() - 4);
            try {
                restore.getFileAttributeView(Path.of(outputName), PosixFileAttributeView.class,
                        LinkOption.NOFOLLOW_LINKS).readAttributes();
                throw new FileAlreadyExistsException(outputName);
            } catch (NoSuchFileException expectedMissing) {
                // output does not exist yet
            }
            Path stagePath = Files.createTempDirectory(restorePath, ".pending-",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            Path stageName = stagePath.getFileName();
            boolean moved = false;
            try {
                try (SecureDirectoryStream<Path> stage = restore.newDirectoryStream(stageName, LinkOption.NOFOLLOW_LINKS)) {
                    validateDirectoryHandle(stage, expectedOwner, false, true);
                    require(MessageDigest.isEqual(expected, read(src, pass, null, limits,
                            stage, stagePath, expectedOwner)));
                    restore.move(stageName, restore, Path.of(outputName));
                    moved = true;
                }
            } catch (Exception e) {
                if (moved) {
                    try {
                        discardRestored(restorePath, expectedOwner, outputName);
                    } catch (Exception ignored) {
                        // keep the original failure
                    }
                }
                throw e;
            } finally {
                if (Files.exists(stagePath, LinkOption.NOFOLLOW_LINKS)) deleteTree(stagePath);
            }
            return outputName;
        }
    }

    /** Remove one restored archive directory without following symlinks or leaving the verified root. */
    static void discardRestored(Path restorePath, UserPrincipal expectedOwner, String outputName) throws IOException {
        require(outputName != null && outputName.matches("history-[0-9]{13}-[a-f0-9-]{36}"));
        try (SecureDirectoryStream<Path> restore = openVerifiedChildDirectory(restorePath, expectedOwner, false, true)) {
            PosixFileAttributeView view = restore.getFileAttributeView(Path.of(outputName),
                    PosixFileAttributeView.class, NOFOLLOW_LINKS);
            require(view != null);
            PosixFileAttributes attrs;
            try {
                attrs = view.readAttributes();
            } catch (NoSuchFileException missing) {
                return;
            }
            require(attrs.isDirectory() && !attrs.isSymbolicLink());
            require(expectedOwner == null || attrs.owner().getName().equals(expectedOwner.getName()));
            try (SecureDirectoryStream<Path> dir = restore.newDirectoryStream(Path.of(outputName),
                    NOFOLLOW_LINKS)) {
                validateDirectoryHandle(dir, expectedOwner, false, true);
                deleteSecureTree(dir);
            }
            restore.deleteDirectory(Path.of(outputName));
        }
    }

    private static void deleteSecureTree(SecureDirectoryStream<Path> dir) throws IOException {
        List<Path> names = new ArrayList<>();
        for (Path entry : dir) {
            require(names.size() < MAX_RESTORE_ENTRIES);
            names.add(entry.getFileName());
        }
        for (Path name : names) {
            PosixFileAttributeView view = dir.getFileAttributeView(name,
                    PosixFileAttributeView.class, NOFOLLOW_LINKS);
            require(view != null);
            PosixFileAttributes attrs;
            try {
                attrs = view.readAttributes();
            } catch (NoSuchFileException missing) {
                continue;
            }
            if (attrs.isDirectory() && !attrs.isSymbolicLink()) {
                try (SecureDirectoryStream<Path> sub = dir.newDirectoryStream(name, NOFOLLOW_LINKS)) {
                    deleteSecureTree(sub);
                }
                dir.deleteDirectory(name);
            } else {
                dir.deleteFile(name);
            }
        }
    }

    static char[] readPassword(InputStream in) throws IOException {
        byte[] raw = new byte[512];
        try {
            int len = 0;
            int c;
            while ((c = in.read()) != 10) {
                require(c > 0 && c != 13 && len < raw.length);
                raw[len++] = (byte) c;
            }
            CharBuffer chars;
            try {
                chars = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(raw, 0, len));
            } catch (CharacterCodingException e) {
                throw new IOException("Invalid password encoding", e);
            }
            char[] pass = new char[chars.remaining()];
            chars.get(pass);
            if (chars.hasArray()) Arrays.fill(chars.array(), '\0');
            boolean blank = true;
            for (char ch : pass) if (!Character.isWhitespace(ch)) blank = false;
            require(!blank);
            return pass;
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    static void requireState() throws IOException {
        requireState(STATE, rootOwner());
    }

    static void requireState(Path statePath, UserPrincipal expectedOwner) throws IOException {
        try (SecureDirectoryStream<Path> state = openVerifiedChildDirectory(statePath, expectedOwner, false, true)) {
            validateDirectoryHandle(state, expectedOwner, false, true);
        }
    }

    static void prepare(char[] pass) throws Exception {
        prepare(pass, System.in, USB, STATE, rootOwner());
    }

    static void prepare(char[] pass, InputStream input, Path usb, Path state, UserPrincipal expectedOwner)
            throws Exception {
        requireState(state, expectedOwner);
        Path proof = state.resolve("proof");
        Files.deleteIfExists(proof);
        byte[] config = new byte[0];
        Path target = null;
        boolean written = false;
        try {
            cleanStaleUsbFiles(usb, null);
            config = input.readNBytes(LIMIT + 1);
            require(config.length > 0 && config.length <= LIMIT);
            String id = System.currentTimeMillis() + "-" + UUID.randomUUID();
            target = usb.resolve("history-" + id + ".cfg");
            byte[] expected = seal(target, pass, config, null);
            require(MessageDigest.isEqual(expected, read(target, pass, null, null)));
            Files.writeString(proof, id + "\n" + HexFormat.of().formatHex(expected),
                    CREATE_NEW, WRITE, NOFOLLOW_LINKS);
            written = true;
        } finally {
            Arrays.fill(config, (byte) 0);
            if (!written && target != null) {
                try {
                    Files.deleteIfExists(target);
                } catch (IOException ignored) {
                    // keep the original failure; next prepare retries cleanup
                }
            }
        }
    }

    static void checkOrCommit(String action, char[] pass, String expectedId) throws Exception {
        checkOrCommit(action, pass, expectedId, USB, STATE, Path.of("/"));
    }

    static void checkOrCommit(String action, char[] pass, String expectedId, Path usb, Path state)
            throws Exception {
        checkOrCommit(action, pass, expectedId, usb, state, Path.of("/"));
    }

    static void checkOrCommit(String action, char[] pass, String expectedId, Path usb, Path state, Path archiveBase)
            throws Exception {
        Path proof = state.resolve("proof");
        List<String> lines;
        try {
            lines = readProof(proof);
        } catch (NoSuchFileException missing) {
            cleanStaleUsbFiles(usb, null);
            throw missing;
        }
        String id = lines.get(0);
        require(HISTORY_ID.matcher(id).matches());
        require(expectedId == null || expectedId.equals(id));
        cleanStaleUsbFiles(usb, id);
        long age = System.currentTimeMillis() - Long.parseLong(id.substring(0, 13));
        require(age >= 0 && age < 300000);
        SecretBytes config = new SecretBytes();
        try {
            Path source = usb.resolve("history-" + id + ".cfg");
            require(MessageDigest.isEqual(HexFormat.of().parseHex(lines.get(1)), read(source, pass, null, config)));
            require(config.size() > 0);
            if (action.equals("check")) return;
            Path partial = usb.resolve("history-" + id + ".partial");
            Path archive = usb.resolve("history-" + id + ".ebh");
            byte[] configBytes = config.toByteArray();
            try {
                byte[] expected = seal(partial, pass, configBytes, archiveBase);
                require(MessageDigest.isEqual(expected, read(partial, pass, null, null)));
                Files.move(partial, archive);
                require(MessageDigest.isEqual(expected, read(archive, pass, null, null)));
                Files.deleteIfExists(source);
                Files.deleteIfExists(proof);
            } catch (Exception e) {
                Files.deleteIfExists(partial);
                throw e;
            } finally {
                Arrays.fill(configBytes, (byte) 0);
            }
        } finally {
            config.wipe();
        }
    }

    public static void main(String[] args) throws Exception {
        require(args.length >= 1);
        String action = args[0];
        require(args.length == 1 || (args.length == 2
                && (action.equals("check") || action.equals("commit"))));
        String expectedId = args.length == 2 ? args[1] : null;
        char[] pass = readPassword(System.in);
        try {
            if (action.equals("restore")) {
                System.out.println(restore(pass));
                return;
            }
            if (action.equals("prepare")) {
                prepare(pass);
                return;
            }
            require(action.equals("check") || action.equals("commit"));
            requireState();
            checkOrCommit(action, pass, expectedId);
        } finally {
            Arrays.fill(pass, '\0');
        }
    }
}
