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
import org.eblocker.crypto.EncryptedData;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class BackupCryptoServiceTest {
    private final byte[] key = key(1);
    private final BackupCryptoService service = new BackupCryptoService(key);

    @Test
    void encryptDecryptRoundtripUsesRandomIvAndTag() throws Exception {
        byte[] plaintext = "secret backup payload".getBytes(StandardCharsets.UTF_8);
        EncryptedData first = service.encrypt(plaintext);
        EncryptedData second = service.encrypt(plaintext);

        assertEquals(12, first.getInitializationVector().length);
        assertTrue(first.getCipherText().length >= plaintext.length + 16);
        assertFalse(Arrays.equals(first.getInitializationVector(), second.getInitializationVector()));
        assertFalse(Arrays.equals(first.getCipherText(), second.getCipherText()));
        assertArrayEquals(plaintext, service.decrypt(first));
        assertArrayEquals(plaintext, service.decrypt(second));
    }

    @Test
    void tamperedCiphertextOrIvOrWrongKeyFails() throws Exception {
        byte[] plaintext = "secret backup payload".getBytes(StandardCharsets.UTF_8);
        EncryptedData encrypted = service.encrypt(plaintext);

        byte[] tamperedCipherText = encrypted.getCipherText().clone();
        tamperedCipherText[tamperedCipherText.length - 1] ^= 0x01;
        assertThrows(CryptoException.class,
                () -> service.decrypt(new EncryptedData(encrypted.getInitializationVector(), tamperedCipherText)));

        byte[] tamperedIv = encrypted.getInitializationVector().clone();
        tamperedIv[0] ^= 0x01;
        assertThrows(CryptoException.class,
                () -> service.decrypt(new EncryptedData(tamperedIv, encrypted.getCipherText())));

        BackupCryptoService wrongKeyService = new BackupCryptoService(key(2));
        assertThrows(CryptoException.class, () -> wrongKeyService.decrypt(encrypted));
    }

    @Test
    void malformedEncryptedDataFailsCleanly() {
        assertThrows(CryptoException.class, () -> service.decrypt(null));
        assertThrows(CryptoException.class, () -> service.decrypt(new EncryptedData(null, new byte[32])));
        assertThrows(CryptoException.class, () -> service.decrypt(new EncryptedData(new byte[12], null)));
        assertThrows(CryptoException.class, () -> service.decrypt(new EncryptedData(new byte[16], new byte[32])));
        assertThrows(CryptoException.class, () -> service.decrypt(new EncryptedData(new byte[12], new byte[15])));
        assertThrows(CryptoException.class, () -> service.encrypt(null));
        assertThrows(IllegalArgumentException.class, () -> new BackupCryptoService(new byte[16]));
        assertThrows(IllegalArgumentException.class, () -> new BackupCryptoService(null));
    }

    private static byte[] key(int seed) {
        byte[] bytes = new byte[32];
        new Random(seed).nextBytes(bytes);
        return bytes;
    }
}
