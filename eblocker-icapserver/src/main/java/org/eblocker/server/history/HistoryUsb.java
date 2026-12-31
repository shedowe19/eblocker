package org.eblocker.server.history;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import static java.nio.file.StandardOpenOption.*;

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
    static final SecureRandom RANDOM = new SecureRandom();

    static void require(boolean ok) throws IOException {
        if (!ok) throw new IOException("USB history verification failed");
    }

    static final class Records {
        final SecretKeySpec key;
        final MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long index;

        Records(char[] pass, byte[] salt) throws Exception {
            require(salt.length == 32);
            PBEKeySpec spec = new PBEKeySpec(pass, salt, 600000, 256);
            try {
                key = new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).getEncoded(), "AES");
            } finally {
                spec.clearPassword();
            }
        }

        byte[] crypt(int mode, byte[] data) throws Exception {
            require(index < Integer.MAX_VALUE);
            byte[] nonce = ByteBuffer.allocate(12).putInt(0x45424831).putLong(index++).array();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            return cipher.doFinal(data);
        }

        void write(DataOutputStream out, byte[] plain) throws Exception {
            byte[] encrypted = crypt(Cipher.ENCRYPT_MODE, plain);
            out.writeInt(encrypted.length);
            out.write(encrypted);
            record(plain);
        }

        byte[] read(DataInputStream in) throws Exception {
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
        Records records = new Records(pass, salt);
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(target, CREATE_NEW, WRITE))) {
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
    }

    static byte[] read(Path file, char[] pass, Path dest, ByteArrayOutputStream config) throws Exception {
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))) {
            require(in.readInt() == 0x45424831);
            Records records = new Records(pass, in.readNBytes(32));
            boolean first = true;
            while (true) {
                byte[] header = records.read(in);
                if (header.length == 0) break;
                require(header.length <= 8192);
                String name = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(header)).toString();
                require(first ? name.equals(CONFIG) : ROOTS.stream().anyMatch(root -> name.startsWith(root + "/")));
                Path path = Path.of(name);
                require(!path.isAbsolute() && path.normalize().toString().equals(name));
                OutputStream output = OutputStream.nullOutputStream();
                if (dest != null) {
                    require(dest.resolve(path).normalize().startsWith(dest));
                    Files.createDirectories(dest.resolve(path).getParent());
                    output = Files.newOutputStream(dest.resolve(path), CREATE_NEW, WRITE);
                } else if (first && config != null) output = config;
                try (OutputStream sink = output) {
                    long count = 0;
                    while (true) {
                        byte[] bytes = records.read(in);
                        if (bytes.length == 0) break;
                        count += bytes.length;
                        if (first) require(count <= LIMIT);
                        sink.write(bytes);
                    }
                    if (first) require(count > 0);
                }
                first = false;
            }
            require(!first && in.read() == -1);
            return records.digest.digest();
        }
    }

    static void restore(char[] pass) throws Exception {
        String name;
        try (var list = Files.list(USB)) {
            name = list.map(p -> p.getFileName().toString())
                    .filter(n -> n.matches("history-[0-9]{13}-[a-f0-9-]{36}\\.ebh"))
                    .max(String::compareTo).orElseThrow();
        }
        Path src = USB.resolve(name);
        byte[] expected = read(src, pass, null, null);
        Files.createDirectories(RESTORE);
        Path output = RESTORE.resolve(name.substring(0, name.length() - 4));
        require(Files.notExists(output));
        Path stage = Files.createTempDirectory(RESTORE, ".pending-");
        try {
            require(MessageDigest.isEqual(expected, read(src, pass, stage, null)));
            Files.move(stage, output);
        } finally {
            if (Files.exists(stage)) {
                try (var files = Files.walk(stage)) {
                    for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = System.in.read()) != 10) {
            require(c > 0 && c != 13 && line.size() < 512);
            line.write(c);
        }
        String password = line.toString(StandardCharsets.UTF_8);
        require(!password.isBlank());
        char[] pass = password.toCharArray();
        String action = args[0];
        if (action.equals("restore")) {
            restore(pass);
            return;
        }
        Path proof = STATE.resolve("proof");
        if (action.equals("prepare")) {
            Files.deleteIfExists(proof);
            byte[] config = System.in.readNBytes(LIMIT + 1);
            require(config.length > 0 && config.length <= LIMIT);
            String id = System.currentTimeMillis() + "-" + UUID.randomUUID();
            Path target = USB.resolve("history-" + id + ".cfg");
            byte[] expected = seal(target, pass, config, null);
            require(MessageDigest.isEqual(expected, read(target, pass, null, null)));
            Files.writeString(proof, id + "\n" + HexFormat.of().formatHex(expected), CREATE_NEW);
            return;
        }
        require(action.equals("check") || action.equals("commit"));
        List<String> lines = Files.readAllLines(proof);
        String id = lines.get(0);
        require(id.matches("[0-9]{13}-[a-f0-9-]{36}"));
        long age = System.currentTimeMillis() - Long.parseLong(id.substring(0,13));
        require(age >= 0 && age < 300000);
        ByteArrayOutputStream config = new ByteArrayOutputStream();
        Path source = USB.resolve("history-" + id + ".cfg");
        require(MessageDigest.isEqual(HexFormat.of().parseHex(lines.get(1)), read(source, pass, null, config)));
        if (action.equals("check")) return;
        Files.delete(proof);
        Path partial = USB.resolve("history-" + id + ".partial");
        Path archive = USB.resolve("history-" + id + ".ebh");
        byte[] expected = seal(partial, pass, config.toByteArray(), Path.of("/"));
        require(MessageDigest.isEqual(expected, read(partial, pass, null, null)));
        Files.move(partial, archive);
        require(MessageDigest.isEqual(expected, read(archive, pass, null, null)));
    }
}
