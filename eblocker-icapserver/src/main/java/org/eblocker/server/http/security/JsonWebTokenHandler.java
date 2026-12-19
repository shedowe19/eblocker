/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTDecodeException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.interfaces.Verification;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

@Singleton
public class JsonWebTokenHandler {

    private static final Logger LOG = LoggerFactory.getLogger(JsonWebTokenHandler.class);
    private static final int SECRET_SIZE_BYTES = 32;
    private static final String OWNER_ONLY_PERMISSIONS = "rw-------";

    private final long tokenSquidValiditySeconds;
    private final long tokenSystemValiditySeconds;

    private final String issuer;
    private final String audience;
    private final Algorithm algorithm;
    private final JWTVerifier jwtVerifier;
    private final TokenRevocationService tokenRevocationService;

    /**
     * Legacy constructor generating an ephemeral random key. Used by unit tests and
     * kept for compatibility; production instances are injected with a persisted key path.
     */
    public JsonWebTokenHandler(
            long tokenSquidValiditySeconds,
            long tokenSystemValiditySeconds,
            BaseURLs baseURLs
    ) {
        this(tokenSquidValiditySeconds, tokenSystemValiditySeconds, baseURLs, null);
    }

    public JsonWebTokenHandler(
            long tokenSquidValiditySeconds,
            long tokenSystemValiditySeconds,
            BaseURLs baseURLs,
            String tokenSecretPath
    ) {
        this(tokenSquidValiditySeconds, tokenSystemValiditySeconds, baseURLs, tokenSecretPath,
                new TokenRevocationService(null));
    }

    @Inject
    public JsonWebTokenHandler(
            @Named("authentication.token.squid.validity.seconds") long tokenSquidValiditySeconds,
            @Named("authentication.token.system.validity.seconds") long tokenSystemValiditySeconds,
            BaseURLs baseURLs,
            @Named("authentication.token.secret.path") String tokenSecretPath,
            TokenRevocationService tokenRevocationService
    ) {
        this.tokenSquidValiditySeconds = tokenSquidValiditySeconds;
        this.tokenSystemValiditySeconds = tokenSystemValiditySeconds;
        this.tokenRevocationService = tokenRevocationService != null
                ? tokenRevocationService
                : new TokenRevocationService(null);
        this.issuer = baseURLs.getHttpsURL();
        this.audience = baseURLs.getHttpsURL();

        byte[] signingKey = loadOrCreateSigningKey(tokenSecretPath);
        algorithm = Algorithm.HMAC256(signingKey);
        Verification verification = JWT.require(algorithm);
        if (issuer != null) {
            verification.withIssuer(issuer);
        }
        if (audience != null) {
            verification.withAudience(audience);
        }
        jwtVerifier = verification.build();
    }

    private byte[] loadOrCreateSigningKey(String tokenSecretPath) {
        if (tokenSecretPath == null || tokenSecretPath.trim().isEmpty()) {
            LOG.warn("No JWT signing key path configured; using an ephemeral random key. Authentication tokens will be invalidated on restart.");
            return generateRandomKey();
        }

        Path path = Paths.get(tokenSecretPath.trim());
        if (Files.exists(path)) {
            try {
                byte[] key = readKey(path);
                LOG.info("Loaded JWT signing key from {}", path);
                ensureOwnerOnlyPermissions(path);
                return key;
            } catch (IOException e) {
                LOG.warn("JWT signing key at {} is invalid or unreadable ({}); generating a new key and rotating the file.",
                        path, e.getMessage());
            }
        } else {
            LOG.info("JWT signing key file {} does not exist; generating a new key.", path);
        }

        byte[] key = generateRandomKey();
        try {
            writeKey(path, key);
            LOG.info("Stored new JWT signing key at {} with owner-only permissions.", path);
        } catch (IOException e) {
            LOG.warn("Could not store JWT signing key at {} ({}). Using the generated key in memory only; authentication tokens will not survive a restart.",
                    path, e.toString());
            LOG.debug("Failed to store JWT signing key", e);
        }
        return key;
    }

    private static byte[] readKey(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Not a regular file");
        }
        String content = Files.readString(path, StandardCharsets.UTF_8).trim();
        if (content.isEmpty()) {
            throw new IOException("File is empty");
        }
        byte[] key;
        try {
            key = HexFormat.of().parseHex(content);
        } catch (IllegalArgumentException e) {
            throw new IOException("File does not contain valid hex", e);
        }
        if (key.length < SECRET_SIZE_BYTES) {
            throw new IOException("Key is too short (" + key.length + " bytes)");
        }
        return key;
    }

    private static void writeKey(Path path, byte[] key) throws IOException {
        Path absolutePath = path.toAbsolutePath();
        Path parent = absolutePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        boolean posixSupported = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
        Path tempFile = null;
        try {
            Path directory = parent != null ? parent : Paths.get(".").toAbsolutePath();
            if (posixSupported) {
                tempFile = Files.createTempFile(directory, ".jwt-signing.", ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY_PERMISSIONS)));
            } else {
                tempFile = Files.createTempFile(directory, ".jwt-signing.", ".tmp");
            }
            Files.writeString(tempFile, HexFormat.of().formatHex(key) + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
            if (posixSupported) {
                Files.setPosixFilePermissions(tempFile, PosixFilePermissions.fromString(OWNER_ONLY_PERMISSIONS));
            }
            try {
                Files.move(tempFile, absolutePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, absolutePath, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // best-effort cleanup
                }
            }
        }
    }

    private static void ensureOwnerOnlyPermissions(Path path) {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(OWNER_ONLY_PERMISSIONS));
        } catch (IOException e) {
            LOG.warn("Could not enforce owner-only permissions on JWT signing key {}: {}", path, e.getMessage());
        }
    }

    private static byte[] generateRandomKey() {
        byte[] key = new byte[SECRET_SIZE_BYTES];
        new SecureRandom().nextBytes(key);
        return key;
    }

    public TokenInfo verifyToken(String encodedToken) {
        TokenInfo tokenInfo;
        try {
            DecodedJWT decodedToken = jwtVerifier.verify(encodedToken);
            tokenInfo = new TokenInfo(decodedToken);

        } catch (JWTDecodeException e) {
            LOG.info("Received corrupted authn token: {}", e.getMessage());
            throw new UnauthorizedException("error.token.corrupt", e);

        } catch (JWTVerificationException e) {
            throw new UnauthorizedException("error.token.invalid", e);

        }
        tokenRevocationService.validateToken(tokenInfo);
        return tokenInfo;
    }

    public JsonWebToken generateToken(boolean passwordRequired, AppContext context, long tokenValiditySeconds, boolean isAuthenticationValid) {
        long iat = nowSeconds();
        long exp = iat + tokenValiditySeconds;
        long tokenVersion = tokenRevocationService.isExempt(context)
                ? TokenRevocationService.INITIAL_EPOCH
                : tokenRevocationService.getCurrentEpoch();

        Map<String, Object> claims = new HashMap<>();
        claims.put("iss", issuer);
        claims.put("aud", audience);
        claims.put("exp", exp);
        claims.put("iat", iat);
        claims.put("acx", context);
        claims.put("aut", isAuthenticationValid);
        claims.put(TokenRevocationService.TOKEN_VERSION_CLAIM, tokenVersion);

        String jwt = JWT.create()
                .withIssuer(issuer)
                .withAudience(audience)
                .withExpiresAt(Instant.ofEpochSecond(exp))
                .withIssuedAt(Instant.ofEpochSecond(iat))
                .withClaim("acx", context.name())
                .withClaim("aut", isAuthenticationValid)
                .withClaim(TokenRevocationService.TOKEN_VERSION_CLAIM, tokenVersion)
                .sign(algorithm);

        return new JsonWebToken(jwt, claims, passwordRequired);
    }

    public TokenRevocationService getTokenRevocationService() {
        return tokenRevocationService;
    }

    public JsonWebToken generateSystemToken() {
        return generateToken(false, AppContext.SYSTEM, tokenSystemValiditySeconds, true);
    }

    public JsonWebToken generateSquidToken() {
        return generateToken(false, AppContext.SQUID_ERROR, tokenSquidValiditySeconds, true);
    }

    private long nowSeconds() {
        return System.currentTimeMillis() / 1000L;
    }

}
