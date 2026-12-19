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
package org.eblocker.server.common.data.backup;

import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ConfigBackupReferenceTest {

    @Test
    void defaultsWhenFieldsAreMissing() {
        ConfigBackupReference reference = new ConfigBackupReference();
        assertFalse(reference.isAllowUnsigned());
        assertTrue(reference.isIncludeKeys());
        assertFalse(reference.isSigned());

        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        ConfigBackupReference parsed = serializer.deserialize(
                "{\"fileReference\":\"file\",\"password\":\"secret\",\"passwordRequired\":true}",
                ConfigBackupReference.class);
        assertNotNull(parsed);
        assertFalse(parsed.isAllowUnsigned());
        assertTrue(parsed.isIncludeKeys());
        assertFalse(parsed.isSigned());
    }

    @Test
    void restoreCredentialsDefaultsAndFlags() {
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        RestoreBackupCredentials defaults = serializer.deserialize("{\"password\":\"secret\"}",
                RestoreBackupCredentials.class);
        assertNotNull(defaults);
        assertTrue(defaults.isIncludeKeys());
        assertFalse(defaults.isAllowUnsigned());

        RestoreBackupCredentials explicit = serializer.deserialize(
                "{\"password\":\"secret\",\"includeKeys\":false,\"allowUnsigned\":true}",
                RestoreBackupCredentials.class);
        assertNotNull(explicit);
        assertFalse(explicit.isIncludeKeys());
        assertTrue(explicit.isAllowUnsigned());
    }

    @Test
    void explicitValuesAreParsedAndSerialized() {
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        ConfigBackupReference parsed = serializer.deserialize(
                "{\"allowUnsigned\":true,\"includeKeys\":false,\"signed\":true}",
                ConfigBackupReference.class);
        assertNotNull(parsed);
        assertTrue(parsed.isAllowUnsigned());
        assertFalse(parsed.isIncludeKeys());
        assertTrue(parsed.isSigned());

        ConfigBackupReference response = new ConfigBackupReference("file", null, true);
        response.setSigned(true);
        String json = new String(serializer.serialize(response), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"fileReference\":\"file\""));
        assertTrue(json.contains("\"passwordRequired\":true"));
        assertTrue(json.contains("\"signed\":true"));
    }
}
