package org.eblocker.server.http.service.diagnostics;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimestampResidualScannerTest {

    @Test
    void rfc3339TimestampsWithFractionalSecondsAndOffsetsAreNotFlaggedAsHosts() {
        String[] timestamps = {
                "2026-12-31T18:36:46Z",
                "2026-12-31T18:36:46.123Z",
                "2026-12-31T18:36:46.123456789Z",
                "2026-12-31T18:36:46.1Z",
                "2026-12-31T18:36:46.123+02:00",
                "2026-12-31T18:36:46.123456789-05:00",
                "2026-12-31T18:36:46+02:00",
                "2026-12-31 18:36:46.123Z",
                "2026-12-31 18:36:46,123456-05:00",
                "18:36:46.123Z"
        };
        for (String timestamp : timestamps) {
            String manifest = "{\"schemaVersion\":2,\"generatedAt\":\"" + timestamp + "\","
                    + "\"sections\":[],\"redactionCounts\":{}}";
            Set<String> findings = IndependentResidualScanner.scanGenerated(manifest);
            assertTrue(findings.isEmpty(), timestamp + " -> " + findings);
            assertTrue(RedactionVerifier.checkGenerated(manifest.getBytes(StandardCharsets.UTF_8), "TOKEN"),
                    timestamp + " failed generated verification");
        }
        // A bare fragment that is not part of a full timestamp must also not look like host + numeric TLD.
        assertTrue(IndependentResidualScanner.scanGenerated("fragment 46.123Z").isEmpty());
    }

    @Test
    void timestampsSurviveRedactionAndVerifyClean() {
        RedactionContext context = new RedactionContext();
        FreeTextRedactor redactor = new FreeTextRedactor(context);
        for (String timestamp : new String[]{
                "2026-12-31T18:36:46Z",
                "2026-12-31T18:36:46.123Z",
                "2026-12-31T18:36:46.123456789Z",
                "2026-12-31T18:36:46.123+02:00",
                "2026-12-31T18:36:46.123456789-05:00"}) {
            String input = "Dec 31 " + timestamp + " INFO event at " + timestamp;
            String output = redactor.redact(input);
            assertTrue(output.contains(timestamp), timestamp + " was altered: " + output);
            assertTrue(IndependentResidualScanner.scan(output, "journal_catalog.log", context, true).isEmpty(),
                    timestamp + " residual: " + IndependentResidualScanner.scan(output, "journal_catalog.log",
                            context, true));
        }
    }

    @Test
    void realHostnamesAndFqdnsAreStillDetected() {
        for (String host : new String[]{
                "host.example.com",
                "printer.localdomain",
                "EBMARK-target.network",
                "EBMARK-target.example2",
                "pc.lan",
                "server.internal"}) {
            Set<String> findings = IndependentResidualScanner.scanGenerated("host " + host + " connected");
            assertTrue(findings.contains("host"), host + " not detected: " + findings);
            assertFalse(RedactionVerifier.checkGenerated(
                    ("host " + host + " connected").getBytes(StandardCharsets.UTF_8), "TOKEN"),
                    host + " passed generated verification");
        }
    }

    @Test
    void realisticGeneratedMetadataDataTypesAreNotFlagged() {
        String metadata = "{"
                + "\"generatedAt\":\"2026-12-31T18:36:46.123581517Z\","
                + "\"version\":\"4.6.14\","
                + "\"date\":\"2026-12-31\","
                + "\"sizeBytes\":123456789,"
                + "\"tokens\":[\"net-1-host-2\",\"device-1\",\"host-1\",\"file-1\",\"[excluded-secret]\"],"
                + "\"literals\":[\"0.0.0.0\",\"127.0.0.1\",\"255.255.255.0\",\"::\",\"::1\"],"
                + "\"uuid\":\"123e4567-e89b-12d3-a456-426614174000\","
                + "\"offsets\":[\"+02:00\",\"-05:00\"],"
                + "\"ratio\":\"36%\""
                + "}";
        Set<String> findings = IndependentResidualScanner.scanGenerated(metadata);
        assertTrue(findings.isEmpty(), "generated metadata false positive: " + findings);
        assertTrue(RedactionVerifier.checkGenerated(metadata.getBytes(StandardCharsets.UTF_8), "TOKEN"));
    }
}
