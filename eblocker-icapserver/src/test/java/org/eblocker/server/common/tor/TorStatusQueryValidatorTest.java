package org.eblocker.server.common.tor;

import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorStatusQueryValidatorTest {

    @Test
    void parsesStrictSingleDeviceQueryAndRejectsDuplicatesUnknownAndMalformedEscapes() {
        Map<String, String> parsed = new LinkedHashMap<>();
        TorStatusQueryValidator.parseRawQuery("deviceId=device-1", parsed);
        assertEquals("device-1", parsed.get("deviceId"));

        assertThrows(BadRequestException.class,
                () -> TorStatusQueryValidator.parseRawQuery("deviceId=device-1&deviceId=device-2", new LinkedHashMap<>()));
        assertThrows(BadRequestException.class,
                () -> TorStatusQueryValidator.parseRawQuery("deviceId=device-1&other=1", new LinkedHashMap<>()));
        assertThrows(BadRequestException.class,
                () -> TorStatusQueryValidator.parseRawQuery("deviceId=%ZZ", new LinkedHashMap<>()));
        assertThrows(BadRequestException.class,
                () -> TorStatusQueryValidator.parseRawQuery("=value", new LinkedHashMap<>()));

        BadRequestException controlChar = assertThrows(BadRequestException.class,
                () -> TorStatusQueryValidator.parseRawQuery("deviceId=device%0A1", new LinkedHashMap<>()));
        assertTrue(controlChar.getMessage().contains("invalidRequest"));
    }
}
