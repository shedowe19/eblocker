package org.eblocker.server.common.developer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Verifies Ed25519-signed Developer Mode activation tokens of the form
 * {@code eb1.<base64url(payload)>.<base64url(signature)>}.
 */
@Singleton
public class DeveloperTokenVerifier {

    public static final String DEFAULT_PUBLIC_KEY_RESOURCE = "/developer/developer-signing-public.pem";
    public static final String DEFAULT_KEY_ID = "1";

    private static final String TOKEN_PREFIX = "eb1";
    private static final int TOKEN_VERSION = 1;
    private static final int ED25519_SIGNATURE_LENGTH = 64;

    private final Map<String, PublicKey> keys;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Inject
    public DeveloperTokenVerifier() {
        this(DEFAULT_PUBLIC_KEY_RESOURCE);
    }

    public DeveloperTokenVerifier(String publicKeyResource) {
        this(loadPublicKey(publicKeyResource));
    }

    DeveloperTokenVerifier(Map<String, PublicKey> keys) {
        if (keys == null || keys.isEmpty()) {
            throw new IllegalArgumentException("At least one developer signing public key is required");
        }
        Map<String, PublicKey> copy = new LinkedHashMap<>();
        for (Map.Entry<String, PublicKey> entry : keys.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isEmpty() || entry.getValue() == null) {
                throw new IllegalArgumentException("Invalid developer signing public key entry");
            }
            copy.put(entry.getKey(), entry.getValue());
        }
        this.keys = Collections.unmodifiableMap(copy);
    }

    public DeveloperTokenClaims verify(String token, String expectedDeviceId) {
        if (token == null) {
            throw new DeveloperTokenException("Token is missing");
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3 || !TOKEN_PREFIX.equals(parts[0]) || parts[1].isEmpty() || parts[2].isEmpty()) {
            throw new DeveloperTokenException("Invalid token format");
        }
        byte[] payload = decodeRawBase64Url(parts[1]);
        byte[] signature = decodeRawBase64Url(parts[2]);

        DeveloperTokenClaims claims;
        try {
            claims = objectMapper.readValue(payload, DeveloperTokenClaims.class);
        } catch (IOException | RuntimeException e) {
            throw new DeveloperTokenException("Invalid token payload");
        }
        if (claims == null) {
            throw new DeveloperTokenException("Invalid token payload");
        }
        if (claims.getV() != TOKEN_VERSION) {
            throw new DeveloperTokenException("Unsupported token version");
        }
        PublicKey publicKey = keys.get(claims.getKid());
        if (publicKey == null) {
            throw new DeveloperTokenException("Unknown token key");
        }
        if (signature.length != ED25519_SIGNATURE_LENGTH) {
            throw new DeveloperTokenException("Invalid token signature");
        }
        boolean valid;
        try {
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(publicKey);
            verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            valid = verifier.verify(signature);
        } catch (GeneralSecurityException e) {
            throw new DeveloperTokenException("Invalid token signature");
        }
        if (!valid) {
            throw new DeveloperTokenException("Invalid token signature");
        }
        if (claims.getJti() == null || claims.getJti().isEmpty()) {
            throw new DeveloperTokenException("Invalid token payload");
        }
        if (expectedDeviceId == null || !expectedDeviceId.equals(claims.getDeviceId())) {
            throw new DeveloperTokenException("Token device mismatch");
        }
        return claims;
    }

    private static byte[] decodeRawBase64Url(String part) {
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            boolean allowed = (c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '_';
            if (!allowed) {
                throw new DeveloperTokenException("Invalid token encoding");
            }
        }
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(part);
        } catch (IllegalArgumentException e) {
            throw new DeveloperTokenException("Invalid token encoding");
        }
        if (!Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(part)) {
            throw new DeveloperTokenException("Invalid token encoding");
        }
        return decoded;
    }

    private static Map<String, PublicKey> loadPublicKey(String resourceName) {
        if (resourceName == null || resourceName.isEmpty()) {
            throw new IllegalArgumentException("Public key resource must not be empty");
        }
        String path = resourceName.startsWith("/") ? resourceName : "/" + resourceName;
        try (InputStream input = DeveloperTokenVerifier.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("Developer signing public key resource not found: " + path);
            }
            String pem = new String(input.readAllBytes(), StandardCharsets.US_ASCII);
            PublicKey publicKey = parsePem(pem);
            return Map.of(DEFAULT_KEY_ID, publicKey);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Could not load developer signing public key", e);
        }
    }

    private static PublicKey parsePem(String pem) throws GeneralSecurityException {
        StringBuilder base64 = new StringBuilder();
        for (String line : pem.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("-----")) {
                continue;
            }
            base64.append(trimmed);
        }
        if (base64.length() == 0) {
            throw new GeneralSecurityException("Empty public key");
        }
        byte[] der = Base64.getMimeDecoder().decode(base64.toString());
        KeyFactory keyFactory = KeyFactory.getInstance("Ed25519");
        return keyFactory.generatePublic(new X509EncodedKeySpec(der));
    }
}
