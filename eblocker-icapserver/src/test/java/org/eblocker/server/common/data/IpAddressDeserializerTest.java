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
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

public class IpAddressDeserializerTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    public void setUp() {
        SimpleModule module = new SimpleModule();
        module.addDeserializer(IpAddress.class, new IpAddressDeserializer<>(IpAddress.class));
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(module);
    }

    @Test
    public void testIpv4Deserialization() throws IOException {
        IpAddress deserialized = objectMapper.readValue("\"192.168.3.3\"", IpAddress.class);
        Assertions.assertEquals(Ip4Address.parse("192.168.3.3"), deserialized);
    }

    @Test
    public void testIpv6Deserialization() throws IOException {
        IpAddress deserialized = objectMapper.readValue("\"2a00:1450:4005:80b::200e\"", IpAddress.class);
        Assertions.assertEquals(Ip6Address.parse("2a00:1450:4005:80b::200e"), deserialized);
    }

    @Test
    public void testNullDeserialization() throws IOException {
        IpAddress deserialized = objectMapper.readValue("null", IpAddress.class);
        Assertions.assertNull(deserialized);
    }

}
