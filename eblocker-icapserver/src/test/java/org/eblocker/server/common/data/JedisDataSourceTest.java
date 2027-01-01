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
package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class JedisDataSourceTest {

    private JedisPool jedisPool;
    private Jedis jedis;
    private ObjectMapper objectMapper;

    private JedisDataSource dataSource;

    @BeforeEach
    public void setup() {
        jedis = Mockito.mock(Jedis.class);
        jedisPool = Mockito.mock(JedisPool.class);
        Mockito.when(jedisPool.getResource()).thenReturn(jedis);

        objectMapper = new ObjectMapper();

        dataSource = new JedisDataSource(jedisPool, objectMapper);
    }

    @Test
    public void testSaveSingularEntity() {
        dataSource.save(new Entity());
        Mockito.verify(jedis).set(Mockito.eq("Entity"), Mockito.anyString());
    }

    @Test
    public void testSaveEntity() {
        dataSource.save(new Entity(), 5);
        Mockito.verify(jedis).set(Mockito.eq("Entity:5"), Mockito.anyString());
    }

    @Test
    public void testNextId() {
        Mockito.when(jedis.incr("Entity:sequence")).thenReturn(5L);
        assertEquals(5L, dataSource.nextId(Entity.class));
    }

    public static class Entity {
        private int id;

        public int getId() {
            return id;
        }

        public void setId(int id) {
            this.id = id;
        }
    }

    @Test
    public void testDeviceWithoutPauseFlagNotPaused() {
        String deviceId = "device:112233445566";

        // Need to set at least one parameter
        Map<String, String> map = new HashMap<>();
        map.put("TEST-KEY", "TEST-VALUE");

        // Needed to set the gateway
        Mockito.when(jedis.hgetAll(Mockito.eq(deviceId))).thenReturn(map);

        Device device = dataSource.getDevice(deviceId);

        assertFalse(device.isPaused());
    }

    @Test
    public void testDeviceSave() {
        Device device = new Device();
        device.setId("device:112233445566");
        device.setIpAddresses(Arrays.asList(IpAddress.parse("10.10.10.10"), IpAddress.parse("10.10.10.11")));

        dataSource.save(device);

        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(jedis).hmset(Mockito.eq("device:112233445566"), captor.capture());

        Map<String, String> map = captor.getValue();
        assertEquals("10.10.10.10,10.10.10.11", map.get("ipAddress"));
    }

    @Test
    public void testDeviceLoad() {
        String deviceId = "device:112233445566";

        Map<String, String> map = new HashMap<>();
        map.put("ipAddress", "10.10.10.10,10.10.10.11");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(map);

        Device device = dataSource.getDevice(deviceId);
        assertNotNull(device);
        assertNotNull(device.getIpAddresses());
        assertEquals(2, device.getIpAddresses().size());
        assertTrue(device.getIpAddresses().contains(IpAddress.parse("10.10.10.10")));
        assertTrue(device.getIpAddresses().contains(IpAddress.parse("10.10.10.11")));
        assertNull(device.getNameSource()); // legacy devices have no name source
    }

    @Test
    public void testDeviceSaveAndLoadNameSource() {
        String deviceId = "device:112233445566";
        Device device = new Device();
        device.setId(deviceId);
        device.setName("My Phone");
        device.setNameSource(Device.NameSource.DHCP);

        dataSource.save(device);

        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(jedis).hmset(Mockito.eq(deviceId), captor.capture());
        assertEquals("DHCP", captor.getValue().get("nameSource"));

        Map<String, String> map = new HashMap<>();
        map.put("name", "My Phone");
        map.put("nameSource", "DHCP");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(map);
        Device loaded = dataSource.getDevice(deviceId);
        assertEquals(Device.NameSource.DHCP, loaded.getNameSource());

        map.put("nameSource", "INVALID");
        Device loadedWithInvalidSource = dataSource.getDevice(deviceId);
        assertNull(loadedWithInvalidSource.getNameSource());
    }

    @Test
    public void testDeviceWireGuardAuthorizationSaveAndLoad() {
        String deviceId = "device:112233445566";
        Device device = new Device();
        device.setId(deviceId);
        device.setWireGuardEnabled(true);
        dataSource.save(device);
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(jedis).hmset(Mockito.eq(deviceId), captor.capture());
        assertEquals("true", captor.getValue().get("wireGuardEnabled"));

        Map<String, String> map = new HashMap<>();
        map.put("wireGuardEnabled", "true");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(map);
        assertTrue(dataSource.getDevice(deviceId).isWireGuardEnabled());

        Map<String, String> legacy = new HashMap<>();
        legacy.put("ipAddress", "10.10.10.10");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(legacy);
        assertFalse(dataSource.getDevice(deviceId).isWireGuardEnabled());
    }

    @Test
    public void testDeviceGateway() {
        String deviceId = "device:fb1122334455";

        Map<String, String> map = new HashMap<>();
        map.put("ipAddress", "192.168.1.1,fe80::2665:11ff:fe58:d32b");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(map);
        Mockito.when(jedis.get("gateway")).thenReturn("192.168.1.1");

        Device device = dataSource.getDevice(deviceId);
        assertTrue(device.isGateway());
    }

    @Test
    public void testGetDeviceScanningInterval() {
        // good value:
        Mockito.when(jedis.get(JedisDataSource.KEY_DEVICE_SCANNING_INTERVAL)).thenReturn("42");
        assertEquals(Long.valueOf(42), dataSource.getDeviceScanningInterval());

        // empty value:
        Mockito.when(jedis.get(JedisDataSource.KEY_DEVICE_SCANNING_INTERVAL)).thenReturn(null);
        assertNull(dataSource.getDeviceScanningInterval());
    }

    @Test
    public void testGetDeviceScanningIntervalBadValue() {
        // bad value:
        Mockito.when(jedis.get(JedisDataSource.KEY_DEVICE_SCANNING_INTERVAL)).thenReturn("not an integer");
        assertThrows(NumberFormatException.class, () -> {
            dataSource.getDeviceScanningInterval();
        });
    }

    @Test
    public void testSetDeviceScanningInterval() {
        dataSource.setDeviceScanningInterval(42L);
        Mockito.verify(jedis).set(JedisDataSource.KEY_DEVICE_SCANNING_INTERVAL, "42");
    }

    @Test
    public void testUpdateLastSeen() {
        String deviceId = "device:abcdef123456";
        Device device = new Device();
        device.setId(deviceId);
        device.setLastSeen(Instant.ofEpochMilli(1234));
        dataSource.updateLastSeen(device);
        Mockito.verify(jedis).hset(deviceId, JedisDataSource.KEY_DEVICE_LAST_SEEN, "1234");
    }

    /**
     * Test a race condition where a device is deleted between the calls to getDeviceIds() and getDevice().
     * (See issue #420).
     */
    @Test
    public void testGetDevicesRaceCondition() {
        Mockito.when(jedis.keys("device:*")).thenReturn(Set.of("device:111111111111", "device:222222222222"));
        // device 2 was deleted
        Map<String, String> device1 = Map.of("ipAddress", "192.168.23.42");
        Mockito.when(jedis.hgetAll("device:111111111111")).thenReturn(device1);
        Set<Device> devices = dataSource.getDevices();
        assertFalse(devices.contains(null));
        assertEquals(1, devices.size());
    }

    @Test
    public void testHttpsShieldModeDefaultsToOff() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_MODE)).thenReturn(null);
        assertEquals(HttpsShieldMode.OFF, dataSource.getHttpsShieldMode());
    }

    @Test
    public void testHttpsShieldModeReadsAndWritesMode() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_MODE)).thenReturn("STANDARD");
        assertEquals(HttpsShieldMode.STANDARD, dataSource.getHttpsShieldMode());

        dataSource.setHttpsShieldMode(HttpsShieldMode.STRICT);
        Mockito.verify(jedis).set(JedisDataSource.KEY_HTTPS_SHIELD_MODE, "STRICT");
    }

    @Test
    public void testHttpsShieldModeFallsBackToOffForUnknownValue() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_MODE)).thenReturn("UNKNOWN");
        assertEquals(HttpsShieldMode.OFF, dataSource.getHttpsShieldMode());
    }

    @Test
    public void testHttpsShieldMediaAdblockDefaultsToDisabled() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_MEDIA_ADBLOCK_ENABLED)).thenReturn(null);
        assertFalse(dataSource.getHttpsShieldMediaAdblockEnabled());
    }

    @Test
    public void testHttpsShieldMediaAdblockReadsAndWritesState() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_MEDIA_ADBLOCK_ENABLED)).thenReturn("true");
        assertTrue(dataSource.getHttpsShieldMediaAdblockEnabled());

        dataSource.setHttpsShieldMediaAdblockEnabled(true);
        Mockito.verify(jedis).set(JedisDataSource.KEY_HTTPS_SHIELD_MEDIA_ADBLOCK_ENABLED, "true");

        dataSource.setHttpsShieldMediaAdblockEnabled(false);
        Mockito.verify(jedis).set(JedisDataSource.KEY_HTTPS_SHIELD_MEDIA_ADBLOCK_ENABLED, "false");
    }

    @Test
    public void testHttpsShieldDownloadProtectionDefaultsToOff() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_DOWNLOAD_PROTECTION_MODE)).thenReturn(null);
        assertEquals(HttpsShieldDownloadProtectionMode.OFF, dataSource.getHttpsShieldDownloadProtectionMode());
    }

    @Test
    public void testHttpsShieldDownloadProtectionReadsAndWritesMode() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_DOWNLOAD_PROTECTION_MODE)).thenReturn("STANDARD");
        assertEquals(HttpsShieldDownloadProtectionMode.STANDARD, dataSource.getHttpsShieldDownloadProtectionMode());

        dataSource.setHttpsShieldDownloadProtectionMode(HttpsShieldDownloadProtectionMode.STRICT);
        Mockito.verify(jedis).set(JedisDataSource.KEY_HTTPS_SHIELD_DOWNLOAD_PROTECTION_MODE, "STRICT");
    }

    @Test
    public void testHttpsShieldDownloadProtectionFallsBackToOffForUnknownValue() {
        Mockito.when(jedis.get(JedisDataSource.KEY_HTTPS_SHIELD_DOWNLOAD_PROTECTION_MODE)).thenReturn("UNKNOWN");
        assertEquals(HttpsShieldDownloadProtectionMode.OFF, dataSource.getHttpsShieldDownloadProtectionMode());
    }

    @Test
    public void testHttpsShieldVirusTotalApiKeyPersistsAcrossDataSourceInstancesAndIsTrimmed() {
        String redisKey = JedisDataSource.KEY_HTTPS_SHIELD_VIRUSTOTAL_API_KEY;
        Map<String, String> store = new HashMap<>();
        Mockito.when(jedis.set(Mockito.eq(redisKey), Mockito.anyString())).thenAnswer(invocation -> {
            store.put(invocation.getArgument(0), invocation.getArgument(1));
            return "OK";
        });
        Mockito.when(jedis.get(redisKey)).thenAnswer(invocation -> store.get(redisKey));
        Mockito.when(jedis.del(redisKey)).thenAnswer(invocation -> store.remove(redisKey) != null ? 1L : 0L);

        dataSource.setHttpsShieldVirusTotalApiKey("  synthetic-persisted-vt-key-123456  ");

        assertEquals("synthetic-persisted-vt-key-123456", store.get(redisKey));
        assertEquals("synthetic-persisted-vt-key-123456", dataSource.getHttpsShieldVirusTotalApiKey());

        JedisDataSource restartedDataSource = new JedisDataSource(jedisPool, objectMapper);
        assertEquals("synthetic-persisted-vt-key-123456", restartedDataSource.getHttpsShieldVirusTotalApiKey());
    }

    @Test
    public void testHttpsShieldVirusTotalApiKeyDeleteAndBlankValuesRemoveStoredKey() {
        String redisKey = JedisDataSource.KEY_HTTPS_SHIELD_VIRUSTOTAL_API_KEY;
        Map<String, String> store = new HashMap<>();
        store.put(redisKey, "synthetic-existing-vt-key-123456");
        Mockito.when(jedis.set(Mockito.eq(redisKey), Mockito.anyString())).thenAnswer(invocation -> {
            store.put(invocation.getArgument(0), invocation.getArgument(1));
            return "OK";
        });
        Mockito.when(jedis.get(redisKey)).thenAnswer(invocation -> store.get(redisKey));
        Mockito.when(jedis.del(redisKey)).thenAnswer(invocation -> store.remove(redisKey) != null ? 1L : 0L);

        dataSource.deleteHttpsShieldVirusTotalApiKey();
        assertNull(dataSource.getHttpsShieldVirusTotalApiKey());
        assertFalse(store.containsKey(redisKey));

        dataSource.setHttpsShieldVirusTotalApiKey("synthetic-existing-vt-key-123456");
        dataSource.setHttpsShieldVirusTotalApiKey("   ");
        assertNull(dataSource.getHttpsShieldVirusTotalApiKey());
        assertFalse(store.containsKey(redisKey));

        store.put(redisKey, "   ");
        assertNull(dataSource.getHttpsShieldVirusTotalApiKey());
    }
}
