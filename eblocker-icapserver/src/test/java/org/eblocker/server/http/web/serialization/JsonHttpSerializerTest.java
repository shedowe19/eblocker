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
package org.eblocker.server.http.web.serialization;

import org.eblocker.server.common.data.IpAddress;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JsonHttpSerializerTest {

    @Test
    public void serializesUsingFieldVisibilityNonNullAndLegacyDateFormats() {
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        SerializationModel model = new SerializationModel();
        String json = new String(serializer.serialize(model), StandardCharsets.UTF_8);

        assertTrue(json.startsWith("{"), json);
        assertTrue(json.contains("\"date\":\"1973-11-29T21:33:09.000Z\""), json);
        assertTrue(json.contains("\"localDate\":[2020,1,2]"), json);
        assertTrue(json.contains("\"localDateTime\":[2020,1,2,3,4,5]"), json);
        assertTrue(json.contains("\"instant\":123456789.000000000"), json);
        assertTrue(json.contains("\"zdt\":1577934245.000000000"), json);
        assertTrue(json.contains("\"text\":\"a&b<c>d\\\"e\""), json);
        assertTrue(json.contains("\"ip\":\"10.2.3.4\""), json);
        assertFalse(json.contains("nullValue"), json);
        assertFalse(json.contains("\"getterOnly\""), json);
        assertTrue(json.contains("\"map\""), json);
    }

    @Test
    public void serializesNullAsEmpty() {
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        assertEquals(0, serializer.serialize(null).length);
    }

    @Test
    public void deserializesDatesAndIgnoresUnknownProperties() {
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        String json = "{\"date\":\"1963-12-06T12:30:00.000Z\",\"localDate\":\"2020-01-02\","
                + "\"localDateTime\":\"2020-01-02T03:04:05\",\"instant\":\"2020-01-02T03:04:05Z\","
                + "\"text\":\"value\",\"unknown\":\"ignored\"}";
        DeserializationModel model = serializer.deserialize(json, DeserializationModel.class);
        assertNotNull(model);
        assertEquals(Instant.parse("1963-12-06T12:30:00Z").toEpochMilli(), model.date.getTime());
        assertEquals(2020, model.localDate.getYear());
        assertEquals(1, model.localDate.getMonthValue());
        assertEquals(2, model.localDate.getDayOfMonth());
        assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5), model.localDateTime);
        assertEquals(Instant.parse("2020-01-02T03:04:05Z"), model.instant);
        assertEquals("value", model.text);
        assertNull(serializer.deserialize("", DeserializationModel.class));
        assertNull(serializer.deserialize((String) null, DeserializationModel.class));
    }

    @Test
    public void deserializesIsoDatesWithTimezoneOffsets() {
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        DeserializationModel model = serializer.deserialize(
                "{\"date\":\"1963-12-06T12:30:00.000+0100\"}", DeserializationModel.class);
        assertNotNull(model);
        assertEquals(Instant.parse("1963-12-06T11:30:00Z").toEpochMilli(), model.date.getTime());
    }

    public static class SerializationModel {
        public Date date = new Date(123456789000L);
        public LocalDate localDate = LocalDate.of(2020, 1, 2);
        public LocalDateTime localDateTime = LocalDateTime.of(2020, 1, 2, 3, 4, 5);
        public Instant instant = Instant.ofEpochMilli(123456789000L);
        public ZonedDateTime zdt = ZonedDateTime.of(2020, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);
        public String text = "a&b<c>d\"e";
        public IpAddress ip = IpAddress.parse("10.2.3.4");
        public String nullValue = null;
        public Map<String, Object> map = new LinkedHashMap<>();

        public SerializationModel() {
            map.put("k", "v&x");
            map.put("d", date);
        }

        public String getGetterOnly() {
            return "should-not-be-serialized";
        }
    }

    public static class DeserializationModel {
        public Date date;
        public LocalDate localDate;
        public LocalDateTime localDateTime;
        public Instant instant;
        public String text;
    }
}
