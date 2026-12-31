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
package org.eblocker.server.common.data.statistic;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapdb.BTreeMap;
import org.mapdb.DB;
import org.mapdb.DBMaker;
import org.mapdb.HTreeMap;
import org.mapdb.Serializer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class BlockedDomainStatisticsDatabaseLoaderTest {

    @org.junit.jupiter.api.io.TempDir
    Path testDir;
    private Path dbPath;
    private BlockedDomainStatisticsDatabaseLoader loader;

    @BeforeEach
    public void setUp() throws IOException {
        dbPath = testDir.resolve("stats.db");
        loader = new BlockedDomainStatisticsDatabaseLoader();
    }

    @Test
    public void testCreate() {
        DB db = loader.createOrOpen(dbPath.toString());
        Assertions.assertNotNull(db);
        Assertions.assertFalse(db.isClosed());

        HTreeMap<String, String> map = db.hashMap("test", Serializer.STRING_ASCII, Serializer.STRING_ASCII).createOrOpen();
        map.put("unit", "test");
        db.commit();
        Assertions.assertEquals("test", map.get("unit"));
        db.close();
    }

    @Test
    public void testOpen() {
        DB db = DBMaker.fileDB(dbPath.toFile()).transactionEnable().make();
        db.hashMap("test", Serializer.STRING_ASCII, Serializer.STRING_ASCII)
                .createOrOpen().put("unit", "test");
        db.commit();
        db.close();

        db = loader.createOrOpen(dbPath.toString());
        Assertions.assertNotNull(db);
        Assertions.assertFalse(db.isClosed());
        HTreeMap<String, String> map = db.hashMap("test", Serializer.STRING_ASCII, Serializer.STRING_ASCII).open();
        Assertions.assertEquals("test", map.get("unit"));
        db.close();
    }

    @Test
    public void testPersistentRoundTrip() {
        DB db = loader.createOrOpen(dbPath.toString());
        Assertions.assertNotNull(db);
        BTreeMap<String, Integer> stats = db.treeMap("001020304050:ADS", Serializer.STRING, Serializer.INTEGER)
                .createOrOpen();
        stats.put("blocked.example", 7);
        stats.put("other.example", 3);
        BTreeMap<String, Long> resets = db.treeMap("reset", Serializer.STRING, Serializer.LONG).createOrOpen();
        resets.put("001020304050", 123456789L);
        db.commit();
        db.close();

        db = loader.createOrOpen(dbPath.toString());
        Assertions.assertNotNull(db);
        BTreeMap<String, Integer> reopened = db.treeMap("001020304050:ADS", Serializer.STRING, Serializer.INTEGER).open();
        Assertions.assertEquals(Integer.valueOf(7), reopened.get("blocked.example"));
        Assertions.assertEquals(Integer.valueOf(3), reopened.get("other.example"));
        Assertions.assertEquals(Long.valueOf(123456789L),
                db.treeMap("reset", Serializer.STRING, Serializer.LONG).open().get("001020304050"));
        db.close();
    }

    @Test
    public void testCorrupted() throws IOException {
        DB db = DBMaker.fileDB(dbPath.toFile()).transactionEnable().make();
        db.hashMap("test", Serializer.STRING_ASCII, Serializer.STRING_ASCII)
                .createOrOpen().put("unit", "test");
        db.commit();
        db.close();

        try (FileChannel channel = FileChannel.open(dbPath, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.allocate(32);
            channel.write(buffer, 0);
        }

        assertPreserved();
    }

    private void assertPreserved() throws IOException {
        byte[] before = Files.readAllBytes(dbPath);
        Assertions.assertNull(loader.createOrOpen(dbPath.toString()));
        Assertions.assertArrayEquals(before, Files.readAllBytes(dbPath));
    }

    @Test
    public void testEmpty() throws IOException {
        Files.createFile(dbPath);

        assertPreserved();
    }

    @Test
    public void testNoMapDb() throws IOException {
        try (OutputStream out = Files.newOutputStream(dbPath)) {
            for (int i = 0; i < 1024; ++i) {
                out.write(i % 256);
            }
        }

        assertPreserved();
    }

    @Test
    public void testLegacyMapDb1DatabaseIsPreserved() throws IOException {
        copyResource("legacy-mapdb1-stats.db", dbPath);
        Path p = testDir.resolve("stats.db.p");
        Path t = testDir.resolve("stats.db.t");
        copyResource("legacy-mapdb1-stats.db.p", p);
        copyResource("legacy-mapdb1-stats.db.t", t);
        byte[] beforeP = Files.readAllBytes(p);
        byte[] beforeT = Files.readAllBytes(t);
        assertPreserved();
        Assertions.assertArrayEquals(beforeP, Files.readAllBytes(p));
        Assertions.assertArrayEquals(beforeT, Files.readAllBytes(t));
    }

    @Test
    public void testIoError() {
        Assertions.assertNull(loader.createOrOpen("/tmp/non-existing-path" + Math.random() + "/" + Math.random()));
    }

    private void copyResource(String resourceName, Path target) throws IOException {
        String path = "/org/eblocker/server/common/data/statistic/" + resourceName;
        try (InputStream in = getClass().getResourceAsStream(path)) {
            Assertions.assertNotNull(in, "Missing test resource " + path);
            Files.copy(in, target);
        }
    }
}
