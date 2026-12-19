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

import org.eblocker.server.http.web.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

public class PasswordUtil {

    private static final Logger LOG = LoggerFactory.getLogger(PasswordUtil.class);

    private static final Random RANDOM = new SecureRandom();

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String PREFIX = "PBKDF2-SHA256";
    private static final byte[] PREFIX_BYTES = (PREFIX + "$").getBytes(StandardCharsets.US_ASCII);
    static final int DEFAULT_ITERATIONS = 600_000;
    private static final int MAX_ITERATIONS = 10_000_000;
    private static final int KEY_LENGTH = 32;
    private static final int SALT_LENGTH = 32;
    private static final int MIN_SALT_LENGTH = 16;
    private static final int MIN_KEY_LENGTH = 32;

    // Legacy format: 32 bytes salt followed by 32 bytes PBKDF2-HMAC-SHA1 (3 iterations)
    private static final String LEGACY_ALGORITHM = "PBKDF2WithHmacSHA1";
    private static final int LEGACY_ITERATIONS = 3;
    private static final int LEGACY_SALT_LENGTH = 32;
    private static final int LEGACY_KEY_LENGTH = 32;
    private static final int LEGACY_LENGTH = LEGACY_SALT_LENGTH + LEGACY_KEY_LENGTH;

    public static byte[] generateSalt() {
        byte[] salt = new byte[SALT_LENGTH];
        RANDOM.nextBytes(salt);
        return salt;
    }

    public static byte[] hashPassword(String password) {
        return hashPassword(password.toCharArray(), generateSalt());
    }

    public static boolean verifyPassword(String password, byte[] passwordHash) {
        if (password == null || passwordHash == null) {
            return false;
        }
        if (isNewFormat(passwordHash)) {
            return verifyNewFormat(password, passwordHash);
        }
        if (passwordHash.length == LEGACY_LENGTH) {
            return verifyLegacyFormat(password, passwordHash);
        }
        return false;
    }

    public static byte[] hashPassword(final char[] password, final byte[] salt) {
        return hashPassword(password, salt, DEFAULT_ITERATIONS);
    }

    static byte[] hashPassword(final char[] password, final byte[] salt, int iterations) {
        if (salt == null || salt.length < MIN_SALT_LENGTH) {
            throw new IllegalArgumentException("salt must be at least " + MIN_SALT_LENGTH + " bytes");
        }
        if (iterations < 1 || iterations > MAX_ITERATIONS) {
            throw new IllegalArgumentException("invalid iteration count: " + iterations);
        }
        byte[] hash = pbkdf2(password, salt, iterations, KEY_LENGTH, ALGORITHM);
        String encoded = PREFIX + "$" + iterations + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
        return encoded.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Returns true if the given hash does not use the current algorithm parameters and
     * should be replaced after a successful verification.
     */
    public static boolean needsRehash(byte[] passwordHash) {
        if (passwordHash == null) {
            return false;
        }
        if (!isNewFormat(passwordHash)) {
            return passwordHash.length == LEGACY_LENGTH;
        }
        String[] parts = new String(passwordHash, StandardCharsets.US_ASCII).split("\\$", -1);
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] hash = Base64.getDecoder().decode(parts[3]);
            return iterations < DEFAULT_ITERATIONS
                    || salt.length < MIN_SALT_LENGTH
                    || hash.length < MIN_KEY_LENGTH;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isNewFormat(byte[] passwordHash) {
        if (passwordHash.length < PREFIX_BYTES.length) {
            return false;
        }
        for (int i = 0; i < PREFIX_BYTES.length; ++i) {
            if (passwordHash[i] != PREFIX_BYTES[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyNewFormat(String password, byte[] passwordHash) {
        String[] parts = new String(passwordHash, StandardCharsets.US_ASCII).split("\\$", -1);
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        int iterations;
        byte[] salt;
        byte[] expectedHash;
        try {
            iterations = Integer.parseInt(parts[1]);
            salt = Base64.getDecoder().decode(parts[2]);
            expectedHash = Base64.getDecoder().decode(parts[3]);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (iterations < 1 || iterations > MAX_ITERATIONS
                || salt.length < MIN_SALT_LENGTH
                || expectedHash.length < MIN_KEY_LENGTH) {
            return false;
        }
        byte[] actualHash = pbkdf2(password.toCharArray(), salt, iterations, expectedHash.length, ALGORITHM);
        return MessageDigest.isEqual(expectedHash, actualHash);
    }

    private static boolean verifyLegacyFormat(String password, byte[] passwordHash) {
        byte[] salt = Arrays.copyOfRange(passwordHash, 0, LEGACY_SALT_LENGTH);
        byte[] expectedHash = pbkdf2(password.toCharArray(), salt, LEGACY_ITERATIONS, LEGACY_KEY_LENGTH, LEGACY_ALGORITHM);
        byte[] actualHash = new byte[LEGACY_LENGTH];
        System.arraycopy(salt, 0, actualHash, 0, LEGACY_SALT_LENGTH);
        System.arraycopy(expectedHash, 0, actualHash, LEGACY_SALT_LENGTH, LEGACY_KEY_LENGTH);
        return MessageDigest.isEqual(passwordHash, actualHash);
    }

    private static byte[] pbkdf2(final char[] password, final byte[] salt, int iterations, int keyLength, String algorithm) {
        PBEKeySpec keySpec = new PBEKeySpec(password, salt, iterations, keyLength * 8);
        try {
            SecretKeyFactory secretKeyFactory = SecretKeyFactory.getInstance(algorithm);
            SecretKey key = secretKeyFactory.generateSecret(keySpec);
            return key.getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            LOG.error("Cannot hash password.", e);
            throw new ServiceException("error.credentials.cannotHashPassword");
        } finally {
            keySpec.clearPassword();
        }
    }

}
