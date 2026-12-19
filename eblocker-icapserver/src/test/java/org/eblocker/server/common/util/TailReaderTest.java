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
package org.eblocker.server.common.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Timeout;
public class TailReaderTest {

    private final long SLEEP = 100;
    private Path path;

    @BeforeEach
    public void setUp() throws IOException {
        path = Files.createTempFile("tail-reader-test", "");
    }

    @AfterEach
    public void tearDown() throws IOException {
        Files.deleteIfExists(path);
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testTailingNoSeek() throws IOException {
        Files.write(path, new byte[]{ (byte) 0x7f });

        Reader in = new TailReader(path.toString(), false, SLEEP);

        startGenerator(new byte[]{ 0, 1, 2, 3, 4 }, 150);

        Assertions.assertEquals(127, in.read());
        Assertions.assertEquals(0, in.read());
        Assertions.assertEquals(1, in.read());
        Assertions.assertEquals(2, in.read());
        Assertions.assertEquals(3, in.read());
        Assertions.assertEquals(4, in.read());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testTailingSeek() throws IOException {
        byte[] bytes = new byte[1024];
        Arrays.fill(bytes, (byte) 0xff);
        Files.write(path, bytes);

        Reader in = new TailReader(path.toString(), true, SLEEP);

        startGenerator(new byte[]{ 0, 1, 2, 3, 4 }, 150);

        Assertions.assertEquals(0, in.read());
        Assertions.assertEquals(1, in.read());
        Assertions.assertEquals(2, in.read());
        Assertions.assertEquals(3, in.read());
        Assertions.assertEquals(4, in.read());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testTruncate() throws IOException {
        TailReader in = new TailReader(path.toString(), false, SLEEP);

        startGenerator(new byte[]{ 0, 1, 2, 3, 4 }, 150);

        Assertions.assertEquals(0, in.read());
        Assertions.assertEquals(1, in.read());
        Assertions.assertEquals(2, in.read());
        Assertions.assertEquals(3, in.read());
        Assertions.assertEquals(4, in.read());

        Files.write(path, new byte[0], StandardOpenOption.TRUNCATE_EXISTING);

        startGenerator(new byte[]{ 5, 6, 7, 8, 9 }, 150);

        Assertions.assertEquals(5, in.read());
        Assertions.assertEquals(6, in.read());
        Assertions.assertEquals(7, in.read());
        Assertions.assertEquals(8, in.read());
        Assertions.assertEquals(9, in.read());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testRollover() throws IOException {
        Reader in = new TailReader(path.toString(), false, SLEEP);

        startGenerator(new byte[]{ 0, 1, 2, 3, 4 }, 150);

        Assertions.assertEquals(0, in.read());
        Assertions.assertEquals(1, in.read());
        Assertions.assertEquals(2, in.read());
        Assertions.assertEquals(3, in.read());
        Assertions.assertEquals(4, in.read());

        Files.write(path, new byte[0], StandardOpenOption.CREATE);

        startGenerator(new byte[]{ 5, 6, 7, 8, 9 }, 150);

        Assertions.assertEquals(5, in.read());
        Assertions.assertEquals(6, in.read());
        Assertions.assertEquals(7, in.read());
        Assertions.assertEquals(8, in.read());
        Assertions.assertEquals(9, in.read());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testRolloverNoInstantCreate() throws IOException {
        Reader in = new TailReader(path.toString(), false, SLEEP);

        new Thread(() -> {
            try {
                startGenerator(new byte[]{ 0, 1, 2, 3, 4 }, 150);

                Thread.sleep(1000);
                Files.delete(path);

                Thread.sleep(1000);
                Files.write(path, new byte[0]);

                startGenerator(new byte[]{ 5, 6, 7, 8, 9, 10 }, 150);
            } catch (InterruptedException | IOException e) {
                throw new RuntimeException(e);
            }
        }).start();

        Assertions.assertEquals(0, in.read());
        Assertions.assertEquals(1, in.read());
        Assertions.assertEquals(2, in.read());
        Assertions.assertEquals(3, in.read());
        Assertions.assertEquals(4, in.read());
        Assertions.assertEquals(5, in.read());
        Assertions.assertEquals(6, in.read());
        Assertions.assertEquals(7, in.read());
        Assertions.assertEquals(8, in.read());
        Assertions.assertEquals(9, in.read());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testNoFileOnStart() throws IOException, InterruptedException {
        Files.delete(path);

        Reader in = new TailReader(path.toString(), false, SLEEP);

        Thread.sleep(1000);
        startGenerator(new byte[]{ 0, 1, 2, 3, 4 }, 150);

        Assertions.assertEquals(0, in.read());
        Assertions.assertEquals(1, in.read());
        Assertions.assertEquals(2, in.read());
        Assertions.assertEquals(3, in.read());
        Assertions.assertEquals(4, in.read());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void testLineReading() throws IOException {
        try (BufferedReader br = new BufferedReader(new TailReader(path.toString(), false, SLEEP))) {
            startGenerator("hello\nworld\nanother\nline\ngood bye\n".getBytes(), 53);
            Assertions.assertEquals("hello", br.readLine());
            Assertions.assertEquals("world", br.readLine());
            Assertions.assertEquals("another", br.readLine());
            Assertions.assertEquals("line", br.readLine());
            Assertions.assertEquals("good bye", br.readLine());
        }
    }

    private void startGenerator(byte[] bytes, long sleep) {
        new Thread(() -> {
            try (FileOutputStream out = new FileOutputStream(path.toFile(), true)) {
                for (byte b : bytes) {
                    out.write(b);
                    out.flush();
                    Thread.sleep(sleep);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }).start();
    }
}

