package org.eblocker.server.common.developer;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Set;

public class DeveloperSshKey {

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "ssh-ed25519",
            "ssh-rsa",
            "ecdsa-sha2-nistp256",
            "ecdsa-sha2-nistp384",
            "ecdsa-sha2-nistp521");
    private static final int MAX_LINE_LENGTH = 4096;

    private final String type;
    private final String comment;
    private final String fingerprint;
    private final String key;

    public DeveloperSshKey(String type, String comment, String fingerprint, String key) {
        this.type = type;
        this.comment = comment;
        this.fingerprint = fingerprint;
        this.key = key;
    }

    public static DeveloperSshKey fromLine(String line) {
        if (line == null) {
            throw new IllegalArgumentException("SSH key must not be null");
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_LINE_LENGTH) {
            throw new IllegalArgumentException("Invalid SSH key");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                throw new IllegalArgumentException("Invalid SSH key");
            }
        }
        String[] parts = trimmed.split("\\s+", 3);
        if (parts.length < 2) {
            throw new IllegalArgumentException("Invalid SSH key");
        }
        String type = parts[0];
        if (!ALLOWED_TYPES.contains(type)) {
            throw new IllegalArgumentException("Unsupported SSH key type");
        }
        String blob = parts[1];
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(blob);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid SSH key encoding", e);
        }
        if (decoded.length == 0) {
            throw new IllegalArgumentException("Invalid SSH key");
        }
        String comment = parts.length == 3 ? parts[2].trim() : "";
        String keyLine = comment.isEmpty() ? type + " " + blob : type + " " + blob + " " + comment;
        String fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding()
                .encodeToString(sha256(decoded));
        return new DeveloperSshKey(type, comment, fingerprint, keyLine);
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    public String getType() {
        return type;
    }

    public String getComment() {
        return comment;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public String getKey() {
        return key;
    }
}
