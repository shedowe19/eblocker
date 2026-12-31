package org.eblocker.server.http.service.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SectionPlannerTest {

    @Test
    void mapsKnownEntriesAndSubtreesToFixedSectionIds() {
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "eblocker-status.log", false),
                "status", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "devices.json", false),
                "devices", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "dns-settings.json", false),
                "dns.settings", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "iptables.txt", false),
                "firewall.ipv4", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "ip6tables.txt", false),
                "firewall.ipv6", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "network-packet-info.log", false),
                "network.packet_info", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "netty-pool.txt", false),
                "netty_pool", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "eblocker-system.log", false),
                "logs.system", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "events.log", false),
                "events", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "custom-list-diagnostics.tsv", false),
                "custom_lists", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "apt/history.log", false),
                "logs.apt:apt/history.log", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "apt/term.log.1.gz", false),
                "logs.apt:apt/term.log.1.gz", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.DETAIL, "sysstat/sa01", false),
                "sysstat:sysstat/sa01", SectionPlanner.Action.INCLUDE, false, null);
        assertTrue(SectionPlanner.isKnownEntry("devices.json"));
        assertTrue(SectionPlanner.isKnownEntry("apt/history.log"));
        assertFalse(SectionPlanner.isKnownEntry("new-module/data.bin"));
    }

    @Test
    void shortProfileUsesOnlyNoPiiSummariesAndWithholdsTheRest() {
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.SHORT, "network-packet-info.log", false),
                "network.packet_info", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.SHORT, "netty-pool.txt", false),
                "netty_pool", SectionPlanner.Action.INCLUDE, false, null);

        for (String summaryEntry : new String[]{"devices.json", "iptables.txt", "ip6tables.txt", "events.log",
                "eblocker-system.log", "filter-service-warnings.log", "dns-service-errors.log",
                "known-filter-failures.log", "known-application-failures.log", "filter-runtime-status.txt",
                "custom-list-diagnostics.tsv", "eblocker-status.log", "dns-settings.json", "dns-state.json",
                "tasks-stats.json", "tasks-log.json"}) {
            assertEquals(SectionPlanner.Action.SUMMARY,
                    SectionPlanner.plan(DiagnosticsProfile.SHORT, summaryEntry, false).getAction(), summaryEntry);
        }

        for (String withheldEntry : new String[]{"journal_catalog.log", "last.txt", "openvpn.log",
                "certificate-validator.log", "install-eblocker-updates.log", "recover-eblocker-updates.log",
                "dhcpd.leases", "apt/history.log"}) {
            SectionPlanner.Decision decision = SectionPlanner.plan(DiagnosticsProfile.SHORT, withheldEntry, false);
            assertEquals(SectionPlanner.Action.WITHHOLD, decision.getAction(), withheldEntry);
            assertEquals(SectionPlanner.REASON_WITHHELD, decision.getWithheldReason(), withheldEntry);
            assertFalse(decision.isUnclassified(), withheldEntry);
        }

        SectionPlanner.Decision sysstat = SectionPlanner.plan(DiagnosticsProfile.SHORT, "sysstat/sa01", false);
        assertEquals(SectionPlanner.Action.WITHHOLD, sysstat.getAction());
        assertEquals(SectionPlanner.REASON_WITHHELD, sysstat.getWithheldReason());
    }

    @Test
    void supportProfileRedactsAllKnownEntriesAndWithholdsSysstat() {
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.SUPPORT, "network-packet-info.log", false),
                "network.packet_info", SectionPlanner.Action.INCLUDE, false, null);
        assertDecision(SectionPlanner.plan(DiagnosticsProfile.SUPPORT, "netty-pool.txt", false),
                "netty_pool", SectionPlanner.Action.INCLUDE, false, null);

        for (String redactedEntry : new String[]{"eblocker-status.log", "devices.json", "iptables.txt",
                "eblocker-system.log", "events.log", "custom-list-diagnostics.tsv", "journal_catalog.log",
                "apt/history.log", "dns-settings.json", "dns-state.json", "tasks-stats.json", "tasks-log.json",
                "dhcpd.leases", "last.txt", "openvpn.log", "certificate-validator.log"}) {
            SectionPlanner.Decision decision = SectionPlanner.plan(DiagnosticsProfile.SUPPORT, redactedEntry, false);
            assertEquals(SectionPlanner.Action.REDACT, decision.getAction(), redactedEntry);
            assertNull(decision.getWithheldReason(), redactedEntry);
        }

        SectionPlanner.Decision sysstat = SectionPlanner.plan(DiagnosticsProfile.SUPPORT, "sysstat/sa01", false);
        assertEquals(SectionPlanner.Action.WITHHOLD, sysstat.getAction());
        assertEquals(SectionPlanner.REASON_WITHHELD, sysstat.getWithheldReason());
    }

    @Test
    void curatedLogRegistryCoversLogEntriesAndAptSubtree() {
        assertTrue(SectionPlanner.isCuratedLog("journal_catalog.log"));
        assertTrue(SectionPlanner.isCuratedLog("eblocker-system.log"));
        assertTrue(SectionPlanner.isCuratedLog("apt/history.log"));
        assertTrue(SectionPlanner.isCuratedLog("last.txt"));
        assertTrue(SectionPlanner.isSeverityCuratedLog("journal_catalog.log"));
        assertTrue(SectionPlanner.isSeverityCuratedLog("eblocker-system.log"));
        assertFalse(SectionPlanner.isSeverityCuratedLog("apt/history.log"));
        assertFalse(SectionPlanner.isCuratedLog("eblocker-status.log"));
        assertFalse(SectionPlanner.isCuratedLog("devices.json"));
    }

    @Test
    void unknownEntriesFailClosedInShortAndSupportAndAreUnclassifiedInDetail() {
        for (DiagnosticsProfile profile : new DiagnosticsProfile[]{DiagnosticsProfile.SHORT, DiagnosticsProfile.SUPPORT}) {
            SectionPlanner.Decision decision = SectionPlanner.plan(profile, "new-module/data.bin", false);
            assertEquals(SectionPlanner.Action.WITHHOLD, decision.getAction());
            assertEquals(SectionPlanner.REASON_UNCLASSIFIED, decision.getWithheldReason());
            assertTrue(decision.isUnclassified());
            assertEquals("unclassified:new-module/data.bin", decision.getSectionId());
            assertEquals("Unclassified entry", decision.getTitle());
        }
        SectionPlanner.Decision detail = SectionPlanner.plan(DiagnosticsProfile.DETAIL, "new-module/data.bin", false);
        assertEquals(SectionPlanner.Action.INCLUDE, detail.getAction());
        assertTrue(detail.isUnclassified());
        assertNull(detail.getWithheldReason());
        assertEquals("unclassified:new-module/data.bin", detail.getSectionId());
    }

    @Test
    void keyMaterialIsWithheldInEveryProfile() {
        for (DiagnosticsProfile profile : DiagnosticsProfile.values()) {
            SectionPlanner.Decision known = SectionPlanner.plan(profile, "openvpn.log", true);
            assertEquals(SectionPlanner.Action.WITHHOLD, known.getAction(), profile.name());
            assertEquals(SectionPlanner.REASON_KEY_MATERIAL, known.getWithheldReason(), profile.name());
            assertEquals("logs.openvpn", known.getSectionId());

            SectionPlanner.Decision unknown = SectionPlanner.plan(profile, "private.key", true);
            assertEquals(SectionPlanner.Action.WITHHOLD, unknown.getAction(), profile.name());
            assertEquals(SectionPlanner.REASON_KEY_MATERIAL, unknown.getWithheldReason(), profile.name());
            assertTrue(unknown.isUnclassified());
            assertEquals("unclassified:private.key", unknown.getSectionId());
        }
    }

    private void assertDecision(SectionPlanner.Decision decision, String sectionId,
                                SectionPlanner.Action action, boolean unclassified, String reason) {
        assertEquals(sectionId, decision.getSectionId());
        assertEquals(action, decision.getAction());
        assertEquals(unclassified, decision.isUnclassified());
        assertEquals(reason, decision.getWithheldReason());
    }
}
