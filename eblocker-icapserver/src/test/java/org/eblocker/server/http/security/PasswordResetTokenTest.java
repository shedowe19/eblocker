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
package org.eblocker.server.http.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class PasswordResetTokenTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    public void bootIdIsSerializedAndDeserialized() throws Exception {
        PasswordResetToken token = new PasswordResetToken("token-1", new Date(1000L), 300L, true, "boot-id-1");
        String json = objectMapper.writeValueAsString(token);
        JsonNode node = objectMapper.readTree(json);
        assertEquals("boot-id-1", node.get("bootId").asText());

        PasswordResetToken restored = objectMapper.readValue(json, PasswordResetToken.class);
        assertEquals("boot-id-1", restored.getBootId());
        assertEquals("token-1", restored.getResetToken());
    }

    @Test
    public void legacyJsonWithoutBootIdDeserializesWithNullBootId() throws Exception {
        String json = "{\"resetToken\":\"old-token\",\"validTill\":1000,\"shutdownGracePeriod\":300,\"autoUpdateActive\":false}";
        PasswordResetToken token = objectMapper.readValue(json, PasswordResetToken.class);
        assertEquals("old-token", token.getResetToken());
        assertNull(token.getBootId());
    }
}
