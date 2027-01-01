package org.eblocker.server.http.service.diagnostics;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorStrictModeRedactionTest {

    @Test
    void structuredDeviceRedactionAllowsTorStrictModeFlagAndUsesTokens() {
        RedactionContext context = new RedactionContext();
        String json = "[{\"id\":\"device:aa:bb:cc:dd:ee:ff\",\"name\":\"EBMARK-Device-Secret\","
                + "\"routeThroughTor\":true,\"useAnonymizationService\":true,\"torStrictMode\":true}]";
        StructuredRedactor.Result result = StructuredRedactor.redactDevices(
                json.getBytes(StandardCharsets.UTF_8), context);
        assertFalse(result.isParseError());
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertTrue(output.contains("\"torStrictMode\":true"), output);
        assertFalse(output.contains("EBMARK-Device-Secret"), output);
    }
}
