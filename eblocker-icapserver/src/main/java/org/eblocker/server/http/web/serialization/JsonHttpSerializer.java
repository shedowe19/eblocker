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

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import org.eblocker.server.common.data.IpAddressModule;
import org.eblocker.server.http.web.ContentType;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.Date;
import java.util.function.Consumer;

/**
 * JSON serialization for the HTTP API. Maintains the mapper configuration of the
 * HTTP server (field visibility, non-null inclusion, date formats and java.time modules).
 */
public class JsonHttpSerializer {
    public static final String MEDIA_TYPE = "application/json; charset=UTF-8";
    private static final String DATE_OUTPUT_FORMAT = "yyyy-MM-dd'T'HH:mm:ss'Z'";

    private static final JsonHttpSerializer DEFAULT = standard();

    private final ObjectMapper mapper;

    public JsonHttpSerializer() {
        this(m -> { });
    }

    public JsonHttpSerializer(Consumer<ObjectMapper> customizer) {
        this.mapper = createBaseMapper();
        if (customizer != null) {
            customizer.accept(mapper);
        }
    }

    public JsonHttpSerializer(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public static JsonHttpSerializer standard() {
        return new JsonHttpSerializer(mapper -> {
            mapper.registerModule(new JavaTimeModule());
            mapper.registerModule(new IpAddressModule());
            mapper.enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        });
    }

    public static JsonHttpSerializer getDefault() {
        return DEFAULT;
    }

    public ObjectMapper getMapper() {
        return mapper;
    }

    public String getMediaType() {
        return MEDIA_TYPE;
    }

    public <T> T deserialize(ByteBuf buffer, Class<T> type) {
        try {
            if (buffer == null || buffer.readableBytes() == 0) {
                return null;
            }
            return mapper.readValue(new InputStreamReader(new ByteBufInputStream(buffer), ContentType.CHARSET), type);
        } catch (JsonProcessingException e) {
            throw new DeserializationException(e);
        } catch (IOException e) {
            throw new DeserializationException(e);
        }
    }

    public <T> T deserialize(String value, Class<T> type) {
        try {
            return value == null || value.trim().isEmpty() ? null : mapper.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new DeserializationException(e);
        } catch (IOException e) {
            throw new DeserializationException(e);
        }
    }

    public byte[] serialize(Object object) {
        try {
            if (object == null) {
                return new byte[0];
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            mapper.writeValue(out, object);
            return out.toByteArray();
        } catch (IOException e) {
            throw new SerializationException(e);
        }
    }

    private static ObjectMapper createBaseMapper() {
        ObjectMapper mapper = new ObjectMapper();
        SimpleModule module = new SimpleModule();
        module.addSerializer(Date.class, new JsonSerializer<Date>() {
            @Override
            public void serialize(Date value, com.fasterxml.jackson.core.JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeString(DateAdapters.formatTimestamp(value));
            }
        });
        module.addDeserializer(Date.class, new JsonDeserializer<Date>() {
            @Override
            public Date deserialize(JsonParser parser, DeserializationContext context) throws IOException {
                try {
                    return DateAdapters.parseIso8601Timestamp(parser.getText());
                } catch (ParseException e) {
                    throw new DeserializationException(e);
                }
            }
        });
        module.addSerializer(LocalDate.class, new JsonSerializer<LocalDate>() {
            @Override
            public void serialize(LocalDate value, com.fasterxml.jackson.core.JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeString(value.toString());
            }
        });
        module.addDeserializer(LocalDate.class, new JsonDeserializer<LocalDate>() {
            @Override
            public LocalDate deserialize(JsonParser parser, DeserializationContext context) throws IOException {
                return LocalDate.parse(parser.getText());
            }
        });
        mapper.registerModule(module);

        mapper
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .setSerializationInclusion(JsonInclude.Include.NON_NULL)
                .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
                .setVisibility(PropertyAccessor.GETTER, JsonAutoDetect.Visibility.NONE)
                .setVisibility(PropertyAccessor.SETTER, JsonAutoDetect.Visibility.NONE)
                .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
                .setDateFormat(new SimpleDateFormat(DATE_OUTPUT_FORMAT));
        return mapper;
    }
}
