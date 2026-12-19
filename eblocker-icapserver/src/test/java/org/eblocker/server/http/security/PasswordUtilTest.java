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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.security;

import org.junit.jupiter.api.Test;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PasswordUtilTest {

    @Test
    public void test() {

        String password = "Hello World";
        byte[] salt = PasswordUtil.generateSalt();

        byte[] hash1 = PasswordUtil.hashPassword(password.toCharArray(), salt);
        byte[] hash2 = PasswordUtil.hashPassword(password.toCharArray(), salt);

        assertArrayEquals(hash1, hash2);

        assertTrue(PasswordUtil.verifyPassword(password, hash1));
        assertTrue(PasswordUtil.verifyPassword(password, hash2));

        assertFalse(PasswordUtil.verifyPassword(password + "x", hash2));
        assertFalse(PasswordUtil.verifyPassword("x", hash2));
        assertFalse(PasswordUtil.verifyPassword("", hash2));
    }

    @Test
    public void testNewFormatParameters() {
        byte[] hash = PasswordUtil.hashPassword("hello");

        String encoded = new String(hash, StandardCharsets.US_ASCII);
        String[] parts = encoded.split("\\$", -1);
        assertEquals(4, parts.length);
        assertEquals("PBKDF2-SHA256", parts[0]);
        int iterations = Integer.parseInt(parts[1]);
        assertTrue(iterations >= 600000);
        byte[] salt = Base64.getDecoder().decode(parts[2]);
        byte[] derivedKey = Base64.getDecoder().decode(parts[3]);
        assertTrue(salt.length >= 16);
        assertEquals(32, derivedKey.length);

        assertTrue(PasswordUtil.verifyPassword("hello", hash));
        assertFalse(PasswordUtil.verifyPassword("hello!", hash));
        assertFalse(PasswordUtil.needsRehash(hash));
    }

    @Test
    public void testUniqueSalts() {
        byte[] hash1 = PasswordUtil.hashPassword("same password");
        byte[] hash2 = PasswordUtil.hashPassword("same password");
        assertFalse(Arrays.equals(hash1, hash2));
        assertTrue(PasswordUtil.verifyPassword("same password", hash1));
        assertTrue(PasswordUtil.verifyPassword("same password", hash2));
    }

    @Test
    public void testLegacyFormatVerificationAndRehash() throws Exception {
        String password = "legacy password";
        byte[] salt = PasswordUtil.generateSalt();
        byte[] legacyHash = legacyHash(password, salt);

        assertEquals(64, legacyHash.length);
        assertTrue(PasswordUtil.verifyPassword(password, legacyHash));
        assertFalse(PasswordUtil.verifyPassword(password + "x", legacyHash));
        assertTrue(PasswordUtil.needsRehash(legacyHash));

        byte[] newHash = PasswordUtil.hashPassword(password);
        assertTrue(PasswordUtil.verifyPassword(password, newHash));
        assertFalse(PasswordUtil.needsRehash(newHash));
    }

    @Test
    public void testLowIterationsNeedRehash() {
        byte[] salt = PasswordUtil.generateSalt();
        byte[] weakHash = PasswordUtil.hashPassword("secret".toCharArray(), salt, 1000);
        assertTrue(PasswordUtil.verifyPassword("secret", weakHash));
        assertTrue(PasswordUtil.needsRehash(weakHash));

        byte[] upgraded = PasswordUtil.hashPassword("secret".toCharArray(), salt);
        assertTrue(PasswordUtil.verifyPassword("secret", upgraded));
        assertFalse(PasswordUtil.needsRehash(upgraded));
    }

    @Test
    public void testMalformedHashesRejected() {
        assertFalse(PasswordUtil.verifyPassword("secret", null));
        assertFalse(PasswordUtil.verifyPassword(null, PasswordUtil.hashPassword("secret")));
        assertFalse(PasswordUtil.verifyPassword("secret", new byte[0]));
        assertFalse(PasswordUtil.verifyPassword("secret", new byte[63]));
        assertFalse(PasswordUtil.verifyPassword("secret", "PBKDF2-SHA256$600000$bad$bad".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(PasswordUtil.verifyPassword("secret", "PBKDF2-SHA256$notanumber$AAAAAAAAAAAAAAAAAAAAAA==$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(PasswordUtil.verifyPassword("secret", "PBKDF2-SHA256$1000$short$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    public void testNeedsRehashForInvalidHash() {
        assertFalse(PasswordUtil.needsRehash(null));
        assertFalse(PasswordUtil.needsRehash(new byte[10]));
    }

    @Test
    public void testGeneratedSaltLength() {
        byte[] salt = PasswordUtil.generateSalt();
        assertNotNull(salt);
        assertTrue(salt.length >= 16);
        assertFalse(Arrays.equals(salt, PasswordUtil.generateSalt()));
    }

    private byte[] legacyHash(String password, byte[] salt) throws Exception {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        PBEKeySpec keySpec = new PBEKeySpec(password.toCharArray(), salt, 3, 32 * 8);
        byte[] key = factory.generateSecret(keySpec).getEncoded();
        byte[] legacyHash = new byte[64];
        System.arraycopy(salt, 0, legacyHash, 0, 32);
        System.arraycopy(key, 0, legacyHash, 32, 32);
        return legacyHash;
    }
}
