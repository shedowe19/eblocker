/*
 * Copyright 2026 eBlocker Open Source GmbH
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
package org.eblocker.server.http.backup;

import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.EncryptedData;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Authenticated encryption of backup payloads using AES-256-GCM.
 * <p>
 * A fresh random 12-byte initialization vector is generated for each value and
 * the 16-byte GCM authentication tag is appended to the cipher text.
 */
public class BackupCryptoService implements CryptoService {
    public static final String ALGORITHM = "AES-256-GCM";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String KEY_ALGORITHM = "AES";
    private static final int KEY_LENGTH_BYTES = 32;
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public BackupCryptoService(byte[] keyBytes) {
        if (keyBytes == null || keyBytes.length != KEY_LENGTH_BYTES) {
            throw new IllegalArgumentException("Backup encryption key must be 256 bits");
        }
        this.key = new SecretKeySpec(Arrays.copyOf(keyBytes, keyBytes.length), KEY_ALGORITHM);
    }

    @Override
    public EncryptedData encrypt(byte[] data) throws CryptoException {
        if (data == null) {
            throw new CryptoException("Cannot encrypt null backup data");
        }
        byte[] initializationVector = new byte[IV_LENGTH];
        random.nextBytes(initializationVector);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, initializationVector));
            byte[] cipherText = cipher.doFinal(data);
            return new EncryptedData(initializationVector, cipherText);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Could not encrypt backup data", e);
        }
    }

    @Override
    public byte[] decrypt(EncryptedData encryptedData) throws CryptoException {
        if (encryptedData == null || encryptedData.getInitializationVector() == null
                || encryptedData.getCipherText() == null) {
            throw new CryptoException("Invalid encrypted backup data");
        }
        byte[] initializationVector = encryptedData.getInitializationVector();
        byte[] cipherText = encryptedData.getCipherText();
        if (initializationVector.length != IV_LENGTH || cipherText.length < TAG_LENGTH_BYTES) {
            throw new CryptoException("Invalid encrypted backup data");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, initializationVector));
            return cipher.doFinal(cipherText);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Could not decrypt backup data", e);
        }
    }
}
