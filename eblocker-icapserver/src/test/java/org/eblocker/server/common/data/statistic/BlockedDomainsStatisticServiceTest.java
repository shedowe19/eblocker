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

import org.eblocker.server.common.data.BlockedDomainsStats;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.parentalcontrol.BlockedDomainLogEntry;
import org.eblocker.server.common.data.parentalcontrol.Category;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterMetaData;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlFilterListsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapdb.BTreeMap;
import org.mapdb.DB;
import org.mapdb.DBMaker;
import org.mapdb.Serializer;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public class BlockedDomainsStatisticServiceTest {

    private static final String ID = "001020304050";
    private static final String DEVICE_ID = "device:" + ID;

    private Path dbPath;
    private DeviceService deviceService;
    private ParentalControlFilterListsService filterListsService;

    private DB db;
    private BlockedDomainStatisticsDatabaseLoader databaseLoader;
    private BlockedDomainsStatisticService statisticService;

    @BeforeEach
    public void setUp() throws IOException {
        dbPath = Files.createTempFile(BlockedDomainsStatisticServiceTest.class.getName(), ".db");
        Files.delete(dbPath);

        databaseLoader = Mockito.mock(BlockedDomainStatisticsDatabaseLoader.class);
        Mockito.when(databaseLoader.createOrOpen(dbPath.toString())).then(im -> {
            if (db == null) {
                createOpenDb();
            }
            return db;
        });

        deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(new Device());

        filterListsService = Mockito.mock(ParentalControlFilterListsService.class);
        Mockito.when(filterListsService.getParentalControlFilterMetaData(0)).thenReturn(mockFilterData(0, Category.ADS));
        Mockito.when(filterListsService.getParentalControlFilterMetaData(1)).thenReturn(mockFilterData(1, Category.CUSTOM));
        Mockito.when(filterListsService.getParentalControlFilterMetaData(2)).thenReturn(mockFilterData(2, Category.PARENTAL_CONTROL));
        Mockito.when(filterListsService.getParentalControlFilterMetaData(3)).thenReturn(mockFilterData(3, Category.TRACKERS));
    }

    @AfterEach
    public void tearDown() throws IOException {
        if (db != null && !db.isClosed()) {
            try {
                db.close();
            } catch (Exception e) {
                // ignore
            }
        }
        BlockedDomainStatisticsDatabaseLoader.deleteDatabaseFiles(dbPath.toString());
    }

    @Test
    public void testCountingHeapOnly() {
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 5, databaseLoader, deviceService, filterListsService);
        statisticService.init();

        for (int i = 0; i < 4; ++i) {
            for (int j = 0; j < 5; ++j) {
                countBlockedDomain(DEVICE_ID, "blocked" + i + "-" + j + ".com", i, j + 1);
            }
        }

        BlockedDomainsStats blockedDomainsStats = statisticService.getStatsByDeviceId(DEVICE_ID);
        Assertions.assertNotNull(blockedDomainsStats);
        Map<Category, List<Entry>> stats = blockedDomainsStats.getStats();
        Assertions.assertNotNull(stats);
        Category[] categories = { Category.ADS, Category.CUSTOM, Category.PARENTAL_CONTROL, Category.TRACKERS };
        for (int i = 0; i < categories.length; ++i) {
            Assertions.assertNotNull(stats.get(categories[i]));
            Assertions.assertEquals(5, stats.get(categories[i]).size());
            for (int j = 0; j < 5; ++j) {
                Assertions.assertEquals("blocked" + i + "-" + (4 - j) + ".com", stats.get(categories[i]).get(j).getDomain());
                Assertions.assertEquals((5 - j), stats.get(categories[i]).get(j).getCount());
            }
        }
    }

    @Test
    public void testCountingPersistent() {
        createOpenDb();
        BTreeMap<String, Integer> persistentStats = db.treeMap("001020304050:ADS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        persistentStats.put("blocked10", 10);
        persistentStats.put("blocked5", 5);
        persistentStats.put("blocked1", 1);

        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 2, databaseLoader, deviceService, filterListsService);
        statisticService.init();

        // check heap is set up correctly
        Map<Category, List<Entry>> stats = statisticService.getStatsByDeviceId(DEVICE_ID).getStats();
        Assertions.assertEquals(1, stats.size());
        Assertions.assertNotNull(stats.get(Category.ADS));
        Assertions.assertEquals(2, stats.get(Category.ADS).size());
        Assertions.assertEquals("blocked10", stats.get(Category.ADS).get(0).getDomain());
        Assertions.assertEquals(10, stats.get(Category.ADS).get(0).getCount());
        Assertions.assertEquals("blocked5", stats.get(Category.ADS).get(1).getDomain());
        Assertions.assertEquals(5, stats.get(Category.ADS).get(1).getCount());

        // check increasing off-heap counter works as expected
        statisticService.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "blocked1", 0));

        stats = statisticService.getStatsByDeviceId(DEVICE_ID).getStats();
        Assertions.assertEquals(3, stats.get(Category.ADS).size());
        Assertions.assertEquals("blocked10", stats.get(Category.ADS).get(0).getDomain());
        Assertions.assertEquals(10, stats.get(Category.ADS).get(0).getCount());
        Assertions.assertEquals("blocked5", stats.get(Category.ADS).get(1).getDomain());
        Assertions.assertEquals(5, stats.get(Category.ADS).get(1).getCount());
        Assertions.assertEquals("blocked1", stats.get(Category.ADS).get(2).getDomain());
        Assertions.assertEquals(2, stats.get(Category.ADS).get(2).getCount());
    }

    @Test
    public void testUpdatePersistentStats() {
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 5, databaseLoader, deviceService, filterListsService);
        statisticService.init();

        for (int i = 0; i < 10; ++i) {
            countBlockedDomain(DEVICE_ID, "blocked" + i + ".com", 0, i + 1);
        }

        BlockedDomainsStats blockedDomainsStats = statisticService.getStatsByDeviceId(DEVICE_ID);
        Assertions.assertNotNull(blockedDomainsStats);
        Map<Category, List<Entry>> stats = blockedDomainsStats.getStats();
        Assertions.assertNotNull(stats);
        Assertions.assertNotNull(stats.get(Category.ADS));
        Assertions.assertEquals(10, stats.get(Category.ADS).size());
        for (int i = 0; i < 10; ++i) {
            Assertions.assertEquals("blocked" + (9 - i) + ".com", stats.get(Category.ADS).get(i).getDomain());
            Assertions.assertEquals(10 - i, stats.get(Category.ADS).get(i).getCount());
        }

        statisticService.updatePersistentStats();

        // check persistent stats
        Assertions.assertNotNull(db.get("001020304050:ADS"));
        Assertions.assertTrue(db.get("001020304050:ADS") instanceof BTreeMap);
        BTreeMap<String, Integer> persistentStats = db.get("001020304050:ADS");
        Assertions.assertEquals(10, persistentStats.size());
        for (int i = 0; i < 10; ++i) {
            Assertions.assertEquals(Integer.valueOf(10 - i), persistentStats.get("blocked" + (9 - i) + ".com"));
        }

        // check heap stats has been truncated
        blockedDomainsStats = statisticService.getStatsByDeviceId(DEVICE_ID);
        Assertions.assertNotNull(blockedDomainsStats);
        stats = blockedDomainsStats.getStats();
        Assertions.assertNotNull(stats);
        Assertions.assertNotNull(stats.get(Category.ADS));
        Assertions.assertEquals(5, stats.get(Category.ADS).size());
        for (int i = 0; i < 5; ++i) {
            Assertions.assertEquals("blocked" + (9 - i) + ".com", stats.get(Category.ADS).get(i).getDomain());
            Assertions.assertEquals(10 - i, stats.get(Category.ADS).get(i).getCount());
        }
    }

    @Test
    public void testCountingMixedListIdCategoryEntries() {
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 3, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        statisticService.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "blocked.com", 0));
        statisticService.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "blocked.com", Category.ADS));
        Assertions.assertNotNull(statisticService.getStatsByDeviceId(DEVICE_ID).getStats());
        Assertions.assertNotNull(statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS));
        Assertions.assertEquals(1, statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS).size());
        Assertions.assertEquals("blocked.com", statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS).get(0).getDomain());
        Assertions.assertEquals(2, statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS).get(0).getCount());
    }

    @Test
    public void testResetStatsDevice() {
        createOpenDb();
        BTreeMap<String, Integer> persistentStats = db.treeMap("001020304050:ADS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        persistentStats.put("blocked10", 10);
        persistentStats.put("blocked5", 5);
        persistentStats.put("blocked1", 1);

        Instant lastReset = ZonedDateTime.of(2018, 7, 10, 10, 0, 0, 0, ZoneId.systemDefault()).toInstant().truncatedTo(ChronoUnit.MILLIS);
        BTreeMap<String, Long> resetMap = db.treeMap("reset", Serializer.STRING, Serializer.LONG).createOrOpen();
        resetMap.put(ID, lastReset.toEpochMilli());

        // init service and check initial loaded stats
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 3, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        BlockedDomainsStats blockedStats = statisticService.getStatsByDeviceId(DEVICE_ID);
        Assertions.assertEquals(lastReset, blockedStats.getLastReset());
        Assertions.assertNotNull(blockedStats.getStats());
        Assertions.assertEquals(1, blockedStats.getStats().size());
        Assertions.assertNotNull(blockedStats.getStats().get(Category.ADS));
        Assertions.assertEquals(3, blockedStats.getStats().get(Category.ADS).size());

        // reset stats and check they have been cleared
        statisticService.resetStats(DEVICE_ID);
        blockedStats = statisticService.getStatsByDeviceId(DEVICE_ID);
        Assertions.assertTrue(Duration.between(blockedStats.getLastReset(), Instant.now()).toMinutes() < 1);
        Assertions.assertNotNull(blockedStats.getStats());
        Assertions.assertEquals(0, blockedStats.getStats().size());
        Assertions.assertEquals(Long.valueOf(blockedStats.getLastReset().toEpochMilli()), resetMap.get(ID));
        Assertions.assertEquals(0, persistentStats.size());
        // MapDB 3 cannot delete named collections; reset clears them instead.
        Assertions.assertTrue(((Map<?, ?>) db.get("001020304050:ADS")).isEmpty());
    }

    @Test
    public void testResetStats() {
        Mockito.when(deviceService.getDeviceById("device:000000000000")).thenReturn(new Device());
        Mockito.when(deviceService.getDeviceById("device:000000000001")).thenReturn(new Device());

        createOpenDb();
        BTreeMap<String, Integer> persistentStatsDeviceA = db.treeMap("000000000000:ADS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        BTreeMap<String, Integer> persistentStatsDeviceB = db.treeMap("000000000001:TRACKERS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        persistentStatsDeviceA.put("blocked10", 10);
        persistentStatsDeviceA.put("blocked5", 5);
        persistentStatsDeviceA.put("blocked1", 1);
        persistentStatsDeviceB.putAll(persistentStatsDeviceA);

        Instant lastReset = ZonedDateTime.of(2018, 7, 10, 10, 0, 0, 0, ZoneId.systemDefault()).toInstant().truncatedTo(ChronoUnit.MILLIS);
        BTreeMap<String, Long> resetMap = db.treeMap("reset", Serializer.STRING, Serializer.LONG).createOrOpen();
        resetMap.put("000000000000", lastReset.toEpochMilli());
        resetMap.put("000000000001", lastReset.toEpochMilli());

        // init service and check initial loaded stats
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 3, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        BlockedDomainsStats blockedStats = statisticService.getStatsByDeviceId("device:000000000000");
        Assertions.assertEquals(lastReset, blockedStats.getLastReset());
        Assertions.assertNotNull(blockedStats.getStats());
        Assertions.assertEquals(1, blockedStats.getStats().size());
        Assertions.assertNotNull(blockedStats.getStats().get(Category.ADS));
        Assertions.assertEquals(3, blockedStats.getStats().get(Category.ADS).size());

        blockedStats = statisticService.getStatsByDeviceId("device:000000000001");
        Assertions.assertEquals(lastReset, blockedStats.getLastReset());
        Assertions.assertNotNull(blockedStats.getStats());
        Assertions.assertEquals(1, blockedStats.getStats().size());
        Assertions.assertNotNull(blockedStats.getStats().get(Category.TRACKERS));
        Assertions.assertEquals(3, blockedStats.getStats().get(Category.TRACKERS).size());

        // reset stats and check they have been cleared
        statisticService.resetStats();
        blockedStats = statisticService.getStatsByDeviceId("device:000000000000");
        Assertions.assertTrue(Duration.between(blockedStats.getLastReset(), Instant.now()).toMinutes() < 1);
        Assertions.assertNotNull(blockedStats.getStats());
        Assertions.assertEquals(0, blockedStats.getStats().size());
        Assertions.assertTrue(Duration.between(blockedStats.getLastReset(), Instant.ofEpochMilli(resetMap.get("000000000000"))).toMinutes() < 1);
        Assertions.assertEquals(0, persistentStatsDeviceA.size());

        blockedStats = statisticService.getStatsByDeviceId("device:000000000001");
        Assertions.assertTrue(Duration.between(blockedStats.getLastReset(), Instant.now()).toMinutes() < 1);
        Assertions.assertNotNull(blockedStats.getStats());
        Assertions.assertEquals(0, blockedStats.getStats().size());
        Assertions.assertTrue(Duration.between(blockedStats.getLastReset(), Instant.ofEpochMilli(resetMap.get("000000000001"))).toMinutes() < 1);
        Assertions.assertEquals(0, persistentStatsDeviceB.size());

        // MapDB 3 cannot delete named collections; reset clears them instead.
        Assertions.assertTrue(((Map<?, ?>) db.get("000000000000:ADS")).isEmpty());
        Assertions.assertTrue(((Map<?, ?>) db.get("000000000001:TRACKERS")).isEmpty());
    }

    @Test
    public void testStripLeadingDot() {
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 3, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        statisticService.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, ".blocked.com", 0));
        statisticService.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "blocked.com", 0));
        Assertions.assertNotNull(statisticService.getStatsByDeviceId(DEVICE_ID).getStats());
        Assertions.assertNotNull(statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS));
        Assertions.assertEquals(1, statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS).size());
        Assertions.assertEquals("blocked.com", statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS).get(0).getDomain());
        Assertions.assertEquals(2, statisticService.getStatsByDeviceId(DEVICE_ID).getStats().get(Category.ADS).get(0).getCount());
    }

    @Test
    public void testOrphanedStatsAreDeleted() {
        createOpenDb();
        BTreeMap<String, Integer> persistentStats = db.treeMap("000000000001:ADS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        persistentStats.put("blocked10", 10);
        persistentStats.put("blocked5", 5);
        persistentStats.put("blocked1", 1);

        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 2, databaseLoader, deviceService, filterListsService);
        statisticService.init();

        Assertions.assertTrue(((Map<?, ?>) db.get("000000000001:ADS")).isEmpty());
        Assertions.assertNotNull(statisticService.getStatsByDeviceId("device:000000000001"));
        Assertions.assertEquals(Collections.emptyMap(), statisticService.getStatsByDeviceId("device:000000000001").getStats());
    }

    @Test
    public void testTotalStats() {
        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 3, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        countBlockedDomain("device:000000000000", "a01.com", 0, 1);
        countBlockedDomain("device:000000000000", "b02.com", 0, 2);
        countBlockedDomain("device:000000000000", "c03.com", 0, 3);
        countBlockedDomain("device:000000000000", "d04.com", 0, 4);
        countBlockedDomain("device:000000000000", "a11.com", 1, 1);
        countBlockedDomain("device:000000000000", "b12.com", 1, 2);
        countBlockedDomain("device:000000000000", "c13.com", 1, 3);
        countBlockedDomain("device:000000000000", "d14.com", 1, 4);
        countBlockedDomain("device:000000000001", "b02.com", 0, 2);
        countBlockedDomain("device:000000000001", "c03.com", 0, 3);
        countBlockedDomain("device:000000000001", "d04.com", 0, 4);
        countBlockedDomain("device:000000000001", "e05.com", 0, 5);
        countBlockedDomain("device:000000000001", "b22.com", 2, 2);
        countBlockedDomain("device:000000000001", "c23.com", 2, 3);
        countBlockedDomain("device:000000000001", "d24.com", 2, 4);
        countBlockedDomain("device:000000000001", "e25.com", 2, 5);

        BlockedDomainsStats stats = statisticService.getStats();
        Assertions.assertNotNull(stats);
        Assertions.assertNotNull(stats.getStats());
        Assertions.assertEquals(3, stats.getStats().size());

        Assertions.assertNotNull(stats.getStats().get(Category.ADS));
        Assertions.assertEquals(5, stats.getStats().get(Category.ADS).size());
        assertEntry("d04.com", 8, stats.getStats().get(Category.ADS).get(0));
        assertEntry("c03.com", 6, stats.getStats().get(Category.ADS).get(1));
        assertEntry("e05.com", 5, stats.getStats().get(Category.ADS).get(2));
        assertEntry("b02.com", 4, stats.getStats().get(Category.ADS).get(3));
        assertEntry("a01.com", 1, stats.getStats().get(Category.ADS).get(4));

        Assertions.assertNotNull(stats.getStats().get(Category.CUSTOM));
        Assertions.assertEquals(4, stats.getStats().get(Category.CUSTOM).size());
        assertEntry("d14.com", 4, stats.getStats().get(Category.CUSTOM).get(0));
        assertEntry("c13.com", 3, stats.getStats().get(Category.CUSTOM).get(1));
        assertEntry("b12.com", 2, stats.getStats().get(Category.CUSTOM).get(2));
        assertEntry("a11.com", 1, stats.getStats().get(Category.CUSTOM).get(3));

        Assertions.assertNotNull(stats.getStats().get(Category.PARENTAL_CONTROL));
        Assertions.assertEquals(4, stats.getStats().get(Category.PARENTAL_CONTROL).size());
        assertEntry("e25.com", 5, stats.getStats().get(Category.PARENTAL_CONTROL).get(0));
        assertEntry("d24.com", 4, stats.getStats().get(Category.PARENTAL_CONTROL).get(1));
        assertEntry("c23.com", 3, stats.getStats().get(Category.PARENTAL_CONTROL).get(2));
        assertEntry("b22.com", 2, stats.getStats().get(Category.PARENTAL_CONTROL).get(3));
    }

    @Test
    public void testInitWithCorruptDatabase() throws IOException {
        createOpenDb();
        BTreeMap<String, Integer> persistentStatsDeviceA = db.treeMap("000000000000:ADS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        BTreeMap<String, Integer> persistentStatsDeviceB = db.treeMap("000000000001:TRACKERS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        persistentStatsDeviceA.put("blocked10", 10);
        persistentStatsDeviceA.put("blocked5", 5);
        persistentStatsDeviceA.put("blocked1", 1);
        persistentStatsDeviceB.putAll(persistentStatsDeviceA);
        db.close();
        db = null;

        byte[] rawDbContent = Files.readAllBytes(dbPath);
        for (int i = 0; i < 32; ++i) {
            rawDbContent[i] = 0;
        }
        Files.write(dbPath, rawDbContent);

        // need to replace mock to ensure db is actually reloaded
        Mockito.doAnswer(im -> {
            createOpenDb();
            return db;
        }).when(databaseLoader).createOrOpen(dbPath.toString());

        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 2, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        Assertions.assertTrue(Files.exists(dbPath));
        Assertions.assertFalse(db.exists("000000000000:ADS"));

        countBlockedDomain("device:000000000000", "a01.com", 0, 1);
        statisticService.updatePersistentStats();
        Assertions.assertTrue(db.exists("000000000000:ADS"));
        BTreeMap<String, Integer> persistent = db.treeMap("000000000000:ADS", Serializer.STRING, Serializer.INTEGER).createOrOpen();
        Assertions.assertEquals(Integer.valueOf(1), persistent.get("a01.com"));
    }

    @Test
    public void testInitWithoutDatabase() {
        Mockito.doReturn(null).when(databaseLoader).createOrOpen(dbPath.toString());

        statisticService = new BlockedDomainsStatisticService(dbPath.toString(), 2, databaseLoader, deviceService, filterListsService);
        statisticService.init();
        statisticService.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "blocked.com", 0));
        statisticService.updatePersistentStats();

        Assertions.assertTrue(statisticService.getStatsByDeviceId(DEVICE_ID).getStats().isEmpty());
        Assertions.assertTrue(statisticService.getStats().getStats().isEmpty());
        Assertions.assertEquals(Instant.EPOCH, statisticService.getStats().getLastReset());
    }

    @Test
    public void testPersistAndReload() {
        AtomicReference<DB> currentDb = new AtomicReference<>();
        BlockedDomainStatisticsDatabaseLoader trackingLoader = new BlockedDomainStatisticsDatabaseLoader() {
            @Override
            public DB createOrOpen(String path) {
                DB opened = super.createOrOpen(path);
                currentDb.set(opened);
                return opened;
            }
        };

        BlockedDomainsStatisticService writer = new BlockedDomainsStatisticService(dbPath.toString(), 2,
                trackingLoader, deviceService, filterListsService);
        writer.init();
        for (int i = 0; i < 5; ++i) {
            writer.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "blocked.com", 0));
        }
        for (int i = 0; i < 3; ++i) {
            writer.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "other.com", 0));
        }
        writer.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "third.com", 0));
        writer.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "custom.com", 1));
        writer.countBlockedDomain(new BlockedDomainLogEntry(DEVICE_ID, "custom.com", 1));
        writer.updatePersistentStats();
        currentDb.get().close();

        BlockedDomainsStatisticService reader = new BlockedDomainsStatisticService(dbPath.toString(), 2,
                trackingLoader, deviceService, filterListsService);
        reader.init();
        Map<Category, List<Entry>> stats = reader.getStatsByDeviceId(DEVICE_ID).getStats();
        Assertions.assertEquals(2, stats.size());
        Assertions.assertEquals(2, stats.get(Category.ADS).size());
        assertEntry("blocked.com", 5, stats.get(Category.ADS).get(0));
        assertEntry("other.com", 3, stats.get(Category.ADS).get(1));
        Assertions.assertEquals(1, stats.get(Category.CUSTOM).size());
        assertEntry("custom.com", 2, stats.get(Category.CUSTOM).get(0));

        // Reset is committed and reloading must not expose empty categories.
        reader.resetStats(DEVICE_ID);
        currentDb.get().close();

        BlockedDomainsStatisticService reloaded = new BlockedDomainsStatisticService(dbPath.toString(), 2,
                trackingLoader, deviceService, filterListsService);
        reloaded.init();
        Assertions.assertTrue(reloaded.getStatsByDeviceId(DEVICE_ID).getStats().isEmpty());
        currentDb.get().close();
    }

    private ParentalControlFilterMetaData mockFilterData(int id, Category category) {
        return new ParentalControlFilterMetaData(id, null, null, category, null, null, null, null, null, false, false, null, null, null);
    }

    private void createOpenDb() {
        db = DBMaker
                .fileDB(dbPath.toFile())
                .closeOnJvmShutdown()
                .make();
    }

    private void countBlockedDomain(String deviceId, String domain, Integer listId, int count) {
        for (int i = 0; i < count; ++i) {
            statisticService.countBlockedDomain(new BlockedDomainLogEntry(deviceId, domain, listId));
        }
    }

    private void assertEntry(String domain, int count, Entry entry) {
        Assertions.assertNotNull(entry);
        Assertions.assertEquals(domain, entry.getDomain());
        Assertions.assertEquals(count, entry.getCount());
    }
}
