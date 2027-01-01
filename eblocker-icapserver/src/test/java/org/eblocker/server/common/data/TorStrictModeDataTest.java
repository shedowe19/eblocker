package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorStrictModeDataTest {

    @Test
    void deviceJsonSerializesTorStrictModeDefaultFalseAndTrue() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        Device defaults = new Device();
        assertFalse(defaults.isTorStrictMode());
        JsonNode defaultJson = mapper.readTree(mapper.writeValueAsBytes(defaults));
        assertTrue(defaultJson.has("torStrictMode"));
        assertFalse(defaultJson.get("torStrictMode").asBoolean());

        Device strict = new Device();
        strict.setTorStrictMode(true);
        JsonNode strictJson = mapper.readTree(mapper.writeValueAsBytes(strict));
        assertTrue(strictJson.get("torStrictMode").asBoolean());
        Device roundTrip = mapper.readValue(mapper.writeValueAsBytes(strict), Device.class);
        assertTrue(roundTrip.isTorStrictMode());
    }

    @Test
    void jedisDataSourceDefaultsMissingKeyToFalseAndRoundTripsTrue() {
        Jedis jedis = Mockito.mock(Jedis.class);
        JedisPool pool = Mockito.mock(JedisPool.class);
        Mockito.when(pool.getResource()).thenReturn(jedis);
        JedisDataSource dataSource = new JedisDataSource(pool, new ObjectMapper());

        String deviceId = "device:112233445566";
        Map<String, String> legacy = new HashMap<>();
        legacy.put("ipAddress", "10.10.10.10");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(legacy);
        Device loaded = dataSource.getDevice(deviceId);
        assertFalse(loaded.isTorStrictMode());

        Device device = new Device();
        device.setId(deviceId);
        device.setTorStrictMode(true);
        dataSource.save(device);
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(jedis).hmset(Mockito.eq(deviceId), captor.capture());
        assertEquals("true", captor.getValue().get("torStrictMode"));

        Map<String, String> stored = new HashMap<>();
        stored.put("torStrictMode", "true");
        Mockito.when(jedis.hgetAll(deviceId)).thenReturn(stored);
        assertTrue(dataSource.getDevice(deviceId).isTorStrictMode());

        stored.put("torStrictMode", "false");
        assertFalse(dataSource.getDevice(deviceId).isTorStrictMode());
    }
}
