package org.eblocker.server.http.service.diagnostics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fixed registry mapping archive entries and subtrees to section IDs and
 * per-profile inclusion decisions (P2 inclusion matrix). Unknown entries
 * fail closed in SHORT and SUPPORT and are included (marked unclassified) in
 * DETAIL.
 */
public final class SectionPlanner {
    /** Kept for compatibility with P1 manifests/locale keys; P2 no longer emits it. */
    public static final String REASON_PENDING_REDACTION = "pending_redaction";
    public static final String REASON_UNCLASSIFIED = "unclassified";
    public static final String REASON_KEY_MATERIAL = "key_material";
    public static final String REASON_WITHHELD = "withheld";
    public static final String REASON_VERIFICATION_FAILED = "verification_failed";

    public static final String README_SECTION_ID = "readme";
    public static final String README_TITLE = "Report README";

    public enum Action {
        INCLUDE,
        SUMMARY,
        REDACT,
        WITHHOLD
    }

    public enum Policy {
        NO_PII,
        SUMMARY_SHORT,
        WITHHELD_SHORT,
        SUPPORT_WITHHELD
    }

    public static final class Decision {
        private final String sectionId;
        private final String title;
        private final Action action;
        private final boolean unclassified;
        private final String withheldReason;

        public Decision(String sectionId, String title, Action action, boolean unclassified, String withheldReason) {
            this.sectionId = sectionId;
            this.title = title;
            this.action = action;
            this.unclassified = unclassified;
            this.withheldReason = withheldReason;
        }

        public String getSectionId() {
            return sectionId;
        }

        public String getTitle() {
            return title;
        }

        public Action getAction() {
            return action;
        }

        public boolean isUnclassified() {
            return unclassified;
        }

        public String getWithheldReason() {
            return withheldReason;
        }
    }

    private static final class Section {
        private final String id;
        private final String title;
        private final Policy policy;
        private final String prefix;

        private Section(String id, String title, Policy policy, String prefix) {
            this.id = id;
            this.title = title;
            this.policy = policy;
            this.prefix = prefix;
        }
    }

    private static final Set<String> CURATED_LOGS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "eblocker-system.log", "journal_catalog.log", "filter-service-warnings.log",
            "dns-service-errors.log", "known-filter-failures.log", "known-application-failures.log",
            "filter-runtime-status.txt", "last.txt", "openvpn.log", "certificate-validator.log",
            "install-eblocker-updates.log", "install-eblocker-updates.errors.log",
            "recover-eblocker-updates.log", "recover-eblocker-updates.errors.log")));

    private static final Set<String> SEVERITY_CURATED_LOGS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "eblocker-system.log", "journal_catalog.log")));

    private static final Map<String, Section> EXACT_SECTIONS;
    private static final List<Section> SUBTREE_SECTIONS;

    static {
        Map<String, Section> exact = new LinkedHashMap<>();

        exact.put("network-packet-info.log",
                new Section("network.packet_info", "Network packet statistics", Policy.NO_PII, null));
        exact.put("netty-pool.txt",
                new Section("netty_pool", "Netty pool statistics", Policy.NO_PII, null));

        exact.put("eblocker-status.log",
                new Section("status", "eBlocker status log", Policy.SUMMARY_SHORT, null));
        exact.put("devices.json",
                new Section("devices", "Device inventory", Policy.SUMMARY_SHORT, null));
        exact.put("dns-settings.json",
                new Section("dns.settings", "DNS settings", Policy.SUMMARY_SHORT, null));
        exact.put("dns-state.json",
                new Section("dns.state", "DNS state", Policy.SUMMARY_SHORT, null));
        exact.put("iptables.txt",
                new Section("firewall.ipv4", "IPv4 firewall rules", Policy.SUMMARY_SHORT, null));
        exact.put("ip6tables.txt",
                new Section("firewall.ipv6", "IPv6 firewall rules", Policy.SUMMARY_SHORT, null));
        exact.put("tasks-stats.json",
                new Section("tasks.stats", "Task statistics", Policy.SUMMARY_SHORT, null));
        exact.put("tasks-log.json",
                new Section("tasks.log", "Task log", Policy.SUMMARY_SHORT, null));
        exact.put("filter-runtime-status.txt",
                new Section("logs.filter_runtime", "Filter runtime status", Policy.SUMMARY_SHORT, null));
        exact.put("filter-service-warnings.log",
                new Section("logs.filter_warnings", "Filter service warnings", Policy.SUMMARY_SHORT, null));
        exact.put("dns-service-errors.log",
                new Section("logs.dns_errors", "DNS service errors", Policy.SUMMARY_SHORT, null));
        exact.put("known-filter-failures.log",
                new Section("logs.known_filter_failures", "Known filter failures", Policy.SUMMARY_SHORT, null));
        exact.put("known-application-failures.log",
                new Section("logs.known_application_failures", "Known application failures", Policy.SUMMARY_SHORT, null));
        exact.put("eblocker-system.log",
                new Section("logs.system", "eBlocker system log", Policy.SUMMARY_SHORT, null));
        exact.put("events.log",
                new Section("events", "Events log", Policy.SUMMARY_SHORT, null));
        exact.put("custom-list-diagnostics.tsv",
                new Section("custom_lists", "Custom list diagnostics", Policy.SUMMARY_SHORT, null));

        exact.put("journal_catalog.log",
                new Section("logs.journal", "System journal", Policy.WITHHELD_SHORT, null));
        exact.put("last.txt",
                new Section("logins.last", "Last logins", Policy.WITHHELD_SHORT, null));
        exact.put("openvpn.log",
                new Section("logs.openvpn", "OpenVPN log", Policy.WITHHELD_SHORT, null));
        exact.put("certificate-validator.log",
                new Section("logs.certvalidator", "Certificate validator log", Policy.WITHHELD_SHORT, null));
        exact.put("install-eblocker-updates.log",
                new Section("logs.updates.install", "Update install log", Policy.WITHHELD_SHORT, null));
        exact.put("install-eblocker-updates.errors.log",
                new Section("logs.updates.install_errors", "Update install errors", Policy.WITHHELD_SHORT, null));
        exact.put("recover-eblocker-updates.log",
                new Section("logs.updates.recover", "Update recovery log", Policy.WITHHELD_SHORT, null));
        exact.put("recover-eblocker-updates.errors.log",
                new Section("logs.updates.recover_errors", "Update recovery errors", Policy.WITHHELD_SHORT, null));
        exact.put("dhcpd.leases",
                new Section("network.dhcp_leases", "DHCP leases", Policy.WITHHELD_SHORT, null));

        EXACT_SECTIONS = Collections.unmodifiableMap(exact);

        List<Section> subtrees = new ArrayList<>();
        subtrees.add(new Section("logs.apt", "APT logs", Policy.WITHHELD_SHORT, "apt/"));
        subtrees.add(new Section("sysstat", "Sysstat data", Policy.SUPPORT_WITHHELD, "sysstat/"));
        SUBTREE_SECTIONS = Collections.unmodifiableList(subtrees);
    }

    private SectionPlanner() {
    }

    public static boolean isKnownEntry(String relativePath) {
        return resolveSection(relativePath) != null;
    }

    public static boolean isCuratedLog(String relativePath) {
        if (relativePath == null) {
            return false;
        }
        return CURATED_LOGS.contains(relativePath) || relativePath.startsWith("apt/");
    }

    public static boolean isSeverityCuratedLog(String relativePath) {
        return relativePath != null && SEVERITY_CURATED_LOGS.contains(relativePath);
    }

    private static Section resolveSection(String relativePath) {
        if (relativePath == null) {
            return null;
        }
        Section exact = EXACT_SECTIONS.get(relativePath);
        if (exact != null) {
            return exact;
        }
        for (Section subtree : SUBTREE_SECTIONS) {
            if (relativePath.startsWith(subtree.prefix)) {
                return subtree;
            }
        }
        return null;
    }

    private static String sectionId(Section section, String relativePath) {
        if (section == null) {
            return "unclassified:" + relativePath;
        }
        if (section.prefix != null) {
            return section.id + ":" + relativePath;
        }
        return section.id;
    }

    public static Decision plan(DiagnosticsProfile profile, String relativePath, boolean keyMaterial) {
        Section section = resolveSection(relativePath);
        boolean unclassified = section == null;
        String sectionId = sectionId(section, relativePath);
        String title = section == null ? "Unclassified entry" : section.title;

        if (keyMaterial) {
            return new Decision(sectionId, title, Action.WITHHOLD, unclassified, REASON_KEY_MATERIAL);
        }
        if (section == null) {
            if (profile == DiagnosticsProfile.DETAIL) {
                return new Decision(sectionId, title, Action.INCLUDE, true, null);
            }
            return new Decision(sectionId, title, Action.WITHHOLD, true, REASON_UNCLASSIFIED);
        }
        if (profile == DiagnosticsProfile.DETAIL) {
            return new Decision(sectionId, title, Action.INCLUDE, false, null);
        }
        if (profile == DiagnosticsProfile.SUPPORT) {
            switch (section.policy) {
                case NO_PII:
                    return new Decision(sectionId, title, Action.INCLUDE, false, null);
                case SUPPORT_WITHHELD:
                    return new Decision(sectionId, title, Action.WITHHOLD, false, REASON_WITHHELD);
                case SUMMARY_SHORT:
                case WITHHELD_SHORT:
                default:
                    return new Decision(sectionId, title, Action.REDACT, false, null);
            }
        }
        // SHORT: aggregate summaries only; never raw content.
        switch (section.policy) {
            case NO_PII:
                return new Decision(sectionId, title, Action.INCLUDE, false, null);
            case SUMMARY_SHORT:
                return new Decision(sectionId, title, Action.SUMMARY, false, null);
            case WITHHELD_SHORT:
            case SUPPORT_WITHHELD:
            default:
                return new Decision(sectionId, title, Action.WITHHOLD, false, REASON_WITHHELD);
        }
    }
}
