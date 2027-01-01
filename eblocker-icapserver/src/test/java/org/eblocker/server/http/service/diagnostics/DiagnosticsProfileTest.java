package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticsProfileTest {

    @Test
    void profilePresetsMatchDesign() {
        assertEquals(DiagnosticsScope.MINIMAL, DiagnosticsProfile.SHORT.getScope());
        assertEquals(AnonymizationMode.AGGREGATE, DiagnosticsProfile.SHORT.getAnonymization());
        assertTrue(DiagnosticsProfile.SHORT.isDefaultProfile());

        assertEquals(DiagnosticsScope.EXTENDED, DiagnosticsProfile.SUPPORT.getScope());
        assertEquals(AnonymizationMode.PSEUDONYMIZE, DiagnosticsProfile.SUPPORT.getAnonymization());
        assertFalse(DiagnosticsProfile.SUPPORT.isDefaultProfile());

        assertEquals(DiagnosticsScope.FULL, DiagnosticsProfile.DETAIL.getScope());
        assertEquals(AnonymizationMode.NONE, DiagnosticsProfile.DETAIL.getAnonymization());
        assertFalse(DiagnosticsProfile.DETAIL.isDefaultProfile());

        for (DiagnosticsProfile profile : DiagnosticsProfile.values()) {
            assertTrue(profile.isSecretGuardEnabled(), profile.name());
        }
        assertEquals(DiagnosticsProfile.SHORT, DiagnosticsProfile.getDefault());
    }

    @Test
    void profileParsingIsValidated() {
        assertEquals(DiagnosticsProfile.SHORT, DiagnosticsProfile.parseOrNull("SHORT"));
        assertEquals(DiagnosticsProfile.SUPPORT, DiagnosticsProfile.parseOrNull(" support "));
        assertEquals(DiagnosticsProfile.DETAIL, DiagnosticsProfile.parseOrNull("Detail"));
        assertNull(DiagnosticsProfile.parseOrNull(null));
        assertNull(DiagnosticsProfile.parseOrNull(""));
        assertNull(DiagnosticsProfile.parseOrNull("   "));
        assertNull(DiagnosticsProfile.parseOrNull("UNKNOWN"));
    }

    @Test
    void manifestSerializesExpectedFields() throws Exception {
        Map<String, Integer> redactions = new LinkedHashMap<>();
        redactions.put("secrets", 2);
        SectionStatus section = new SectionStatus("logs.system", "eBlocker system log",
                "eblocker-diagnostics-report/eblocker-system.log", 42,
                SectionStatus.Status.REDACTED, "abc123", redactions, 0);
        WithheldEntry withheld = new WithheldEntry("status", "eblocker-diagnostics-report/eblocker-status.log",
                SectionPlanner.REASON_PENDING_REDACTION);
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("secrets", 2);
        DiagnosticsManifest manifest = new DiagnosticsManifest(
                DiagnosticsManifest.CURRENT_SCHEMA_VERSION, "report-1", DiagnosticsProfile.SHORT,
                DiagnosticsProfile.SHORT.getScope(), DiagnosticsProfile.SHORT.getAnonymization(),
                "2026-12-31T12:00:00Z", "deadbeef", List.of(section), counts, List.of(withheld));

        byte[] json = JsonHttpSerializer.standard().serialize(manifest);
        JsonNode root = new ObjectMapper().readTree(json);

        assertEquals(DiagnosticsManifest.CURRENT_SCHEMA_VERSION, root.get("schemaVersion").asInt());
        assertEquals(2, root.get("schemaVersion").asInt());
        assertEquals("report-1", root.get("reportId").asText());
        assertEquals("SHORT", root.get("profile").asText());
        assertEquals("MINIMAL", root.get("scope").asText());
        assertEquals("AGGREGATE", root.get("anonymization").asText());
        assertEquals("2026-12-31T12:00:00Z", root.get("generatedAt").asText());
        assertEquals("deadbeef", root.get("manifestSha256").asText());
        assertEquals(2, root.get("redactionCounts").get("secrets").asInt());
        JsonNode sectionNode = root.get("sections").get(0);
        assertEquals("logs.system", sectionNode.get("id").asText());
        assertEquals("eBlocker system log", sectionNode.get("title").asText());
        assertEquals("eblocker-diagnostics-report/eblocker-system.log", sectionNode.get("entryPath").asText());
        assertEquals(42, sectionNode.get("bytes").asInt());
        assertEquals("REDACTED", sectionNode.get("status").asText());
        assertEquals("abc123", sectionNode.get("sha256").asText());
        assertEquals(2, sectionNode.get("redactions").get("secrets").asInt());
        assertEquals(0, sectionNode.get("withheldCount").asInt());
        SectionStatus curated = new SectionStatus("logs.journal", "System journal",
                "eblocker-diagnostics-report/journal_catalog.log", 10, SectionStatus.Status.REDACTED,
                "abc", Collections.singletonMap("secrets", 1), 0, 700, 500, 500, "tail+severity");
        JsonNode curatedNode = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(curated));
        assertEquals(700, curatedNode.get("originalLines").asInt());
        assertEquals(500, curatedNode.get("includedLines").asInt());
        assertEquals(500, curatedNode.get("lineLimit").asInt());
        assertEquals("tail+severity", curatedNode.get("curation").asText());
        JsonNode withheldNode = root.get("withheld").get(0);
        assertEquals("status", withheldNode.get("sectionId").asText());
        assertEquals("eblocker-diagnostics-report/eblocker-status.log", withheldNode.get("entryPath").asText());
        assertEquals("pending_redaction", withheldNode.get("reason").asText());
    }

    @Test
    void previewAndStatusSerializeExpectedFields() throws Exception {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("secrets", 0);
        DiagnosticsManifest manifest = new DiagnosticsManifest(1, "report-2", DiagnosticsProfile.DETAIL,
                DiagnosticsScope.FULL, AnonymizationMode.NONE, "2026-12-31T12:00:00Z", "hash",
                Collections.emptyList(), counts, Collections.emptyList());
        PreviewResponse preview = new PreviewResponse("job-1", DiagnosticsProfile.DETAIL,
                DiagnosticsJobState.FINISHED, 1234L, 3, manifest,
                List.of(new PreviewSnippet("overview", "Report overview", "Profile: DETAIL", false)),
                List.of("DETAIL warning"));
        byte[] json = JsonHttpSerializer.standard().serialize(preview);
        JsonNode root = new ObjectMapper().readTree(json);

        assertEquals("job-1", root.get("jobId").asText());
        assertEquals("DETAIL", root.get("profile").asText());
        assertEquals("FINISHED", root.get("state").asText());
        assertEquals(1234L, root.get("sizeBytes").asLong());
        assertEquals(3, root.get("fileCount").asInt());
        assertNotNull(root.get("manifest"));
        assertEquals("report-2", root.get("manifest").get("reportId").asText());
        assertEquals("overview", root.get("snippets").get(0).get("id").asText());
        assertEquals("Report overview", root.get("snippets").get(0).get("title").asText());
        assertEquals("Profile: DETAIL", root.get("snippets").get(0).get("content").asText());
        assertFalse(root.get("snippets").get(0).get("truncated").asBoolean());
        assertEquals("DETAIL warning", root.get("warnings").get(0).asText());

        DiagnosticsReportStatus status = new DiagnosticsReportStatus("job-1", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null);
        JsonNode statusJson = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(status));
        assertEquals("job-1", statusJson.get("jobId").asText());
        assertEquals("SHORT", statusJson.get("profile").asText());
        assertEquals("RUNNING", statusJson.get("state").asText());
        assertFalse(statusJson.has("error"));

        DiagnosticsReportStatus idle = new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null);
        JsonNode idleJson = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(idle));
        assertEquals("NOT_STARTED", idleJson.get("state").asText());
        assertFalse(idleJson.has("jobId"));
        assertFalse(idleJson.has("profile"));
    }
}
