package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.keys.SystemKey;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainFilter;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.icap.filter.Category;
import org.eblocker.server.icap.filter.FilterDefinitionFormat;
import org.eblocker.server.icap.filter.FilterLearningMode;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Read-time rule/list resolution against a real FilterManager (not a mocked
 * FilterStore). Covers indexed pattern lists (ADS/TRACKER_BLOCKER/MALWARE),
 * non-indexed custom/EBLOCKER rules, disabled lists, deleted rules and
 * removed lists.
 */
class DeviceAnalysisRuleResolutionRealFilterManagerTest {

    private static final int ADS_ID = 101;
    private static final int TRACKER_ID = 102;
    private static final int MALWARE_ID = 103;
    private static final int CUSTOM_ID = 104;

    private Path tempDir;
    private FilterManager filterManager;
    private DomainBlacklistService domainBlacklistService;
    private DeviceAnalysisService service;

    @BeforeEach
    void setUp() throws Exception {
        tempDir = Files.createTempDirectory("p4-rule-resolution");
        Path ads = write("ads.txt", "||ads.example^\n");
        Path tracker = write("tracker.txt", "||tracker.example^\n");
        Path malware = write("malware.txt", "||malware.example^\n");
        Path custom = write("custom.txt", "||custom.example^\n||second.example^\n");
        Path customIndexed = write("custom-ads.txt", "||custom-ads.example^\n");

        ObjectMapper objectMapper = new ObjectMapper();
        List<FilterStoreConfiguration> defaults = List.of(
                new FilterStoreConfiguration(ADS_ID, "Ads", Category.ADS, true, 0,
                        new String[]{ads.toString()}, FilterLearningMode.NONE,
                        FilterDefinitionFormat.EASYLIST, false, new String[0], true),
                new FilterStoreConfiguration(TRACKER_ID, "Tracker", Category.TRACKER_BLOCKER, true, 0,
                        new String[]{tracker.toString()}, FilterLearningMode.NONE,
                        FilterDefinitionFormat.EASYLIST, false, new String[0], true),
                new FilterStoreConfiguration(MALWARE_ID, "Malware", Category.MALWARE, true, 0,
                        new String[]{malware.toString()}, FilterLearningMode.NONE,
                        FilterDefinitionFormat.EASYLIST, false, new String[0], true),
                new FilterStoreConfiguration(CUSTOM_ID, "Custom", Category.EBLOCKER, true, 0,
                        new String[]{custom.toString()}, FilterLearningMode.NONE,
                        FilterDefinitionFormat.EASYLIST, false, new String[0], true));
        Path defaultConfigs = tempDir.resolve("defaults.json");
        objectMapper.writeValue(defaultConfigs.toFile(), defaults);

        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getAll(FilterStoreConfiguration.class)).thenReturn(new ArrayList<>());
        AtomicInteger nextId = new AtomicInteger(500);
        when(dataSource.nextId(FilterStoreConfiguration.class)).thenAnswer(inv -> nextId.incrementAndGet());

        Path cacheDir = Files.createDirectories(tempDir.resolve("cache"));
        Path tmpDir = Files.createDirectories(tempDir.resolve("tmp"));
        Path keyFile = tempDir.resolve("system.key");
        SystemKey systemKey = new SystemKey(keyFile.toString());
        filterManager = new FilterManager(defaultConfigs.toString(), cacheDir.toString(), ".json.enc",
                dataSource, objectMapper, systemKey, tmpDir.toString());
        filterManager.init();

        // custom indexed list added and then removed in the removed-list test
        this.customIndexedId = filterManager.addFilter(new FilterStoreConfiguration(null, "Custom Ads",
                Category.ADS, false, 0, new String[]{customIndexed.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true)).getId();

        domainBlacklistService = mock(DomainBlacklistService.class);
        DomainFilter<?> blacklistFilter = mock(DomainFilter.class);
        when(blacklistFilter.getName()).thenReturn("ParentalList");
        when(domainBlacklistService.getFilter(5)).thenReturn(blacklistFilter);
        when(domainBlacklistService.getFilter(Mockito.eq(6))).thenReturn(null);

        service = new DeviceAnalysisService(mock(DiagnosticRunService.class), mock(DiagnosticRunStore.class),
                mock(DeviceEventRecorder.class), mock(TemporaryExceptionService.class), mock(DeviceService.class),
                filterManager, domainBlacklistService, new DiagnosticRunAuditLog(),
                mock(DiagnosticAuditStore.class), Clock.fixed(Instant.parse("2026-12-31T10:00:00Z"), ZoneOffset.UTC),
                objectMapper, 500);
    }

    private int customIndexedId;

    @AfterEach
    void tearDown() throws Exception {
        if (tempDir != null && Files.exists(tempDir)) {
            try (Stream<Path> walk = Files.walk(tempDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                        // best effort temp cleanup
                    }
                });
            }
        }
    }

    private Path write(String name, String content) throws Exception {
        Path file = tempDir.resolve(name);
        Files.writeString(file, content);
        return file;
    }

    @Test
    void indexedPatternListsResolveNamesAndNeverReportFalseRemoved() {
        // real indexed lists keep an empty meta FilterStore
        assertNotNull(filterManager.getFilterStoreConfigurationById(ADS_ID));
        assertTrue(filterManager.getFilterStore(ADS_ID).getFilters().isEmpty());
        assertTrue(filterManager.getFilterStoreConfigurationById(TRACKER_ID).getCategory() == Category.TRACKER_BLOCKER);
        assertTrue(filterManager.getFilterStoreConfigurationById(MALWARE_ID).getCategory() == Category.MALWARE);

        for (Object[] entry : List.of(
                new Object[]{ADS_ID, "||ads.example^", "Ads"},
                new Object[]{TRACKER_ID, "||tracker.example^", "Tracker"},
                new Object[]{MALWARE_ID, "||malware.example^", "Malware"},
                new Object[]{customIndexedId, "||custom-ads.example^", "Custom Ads"})) {
            Map<String, Object> resolution = service.resolveRule(new DeviceEventRule("pattern",
                    (String) entry[1], (Integer) entry[0], "legacy-name", 3));
            assertEquals(entry[2], resolution.get("listName"));
            assertEquals("filterManager", resolution.get("listNameSource"));
            assertEquals(true, resolution.get("listExists"));
            assertEquals(true, resolution.get("listEnabled"));
            assertEquals(true, resolution.get("listLoaded"));
            assertNull(resolution.get("ruleExists"));
            assertEquals("not_verifiable_indexed", resolution.get("ruleVerification"));
            assertEquals(false, resolution.get("removed"));
            assertNull(resolution.get("removedKind"));
            assertNull(resolution.get("removedLabelKey"));
        }
    }

    @Test
    void nonIndexedListDistinguishesPresentAndDeletedRule() {
        Map<String, Object> present = service.resolveRule(new DeviceEventRule("pattern",
                "||custom.example^", CUSTOM_ID, null, 3));
        assertEquals("Custom", present.get("listName"));
        assertEquals(true, present.get("listExists"));
        assertEquals(true, present.get("listEnabled"));
        assertEquals(true, present.get("listLoaded"));
        assertEquals(true, present.get("ruleExists"));
        assertEquals("verified_present", present.get("ruleVerification"));
        assertEquals(false, present.get("removed"));
        assertNull(present.get("removedLabelKey"));

        Map<String, Object> deleted = service.resolveRule(new DeviceEventRule("pattern",
                "||deleted.example^", CUSTOM_ID, null, 3));
        assertEquals("Custom", deleted.get("listName"));
        assertEquals(true, deleted.get("listExists"));
        assertEquals(false, deleted.get("ruleExists"));
        assertEquals("verified_absent", deleted.get("ruleVerification"));
        assertEquals(true, deleted.get("removed"));
        assertEquals("rule", deleted.get("removedKind"));
        assertEquals(DeviceAnalysisService.KEY_RULE_REMOVED, deleted.get("removedLabelKey"));
    }

    @Test
    void disabledListIsNotRemovedAndHasConsistentState() {
        filterManager.updateFilter(new FilterStoreConfiguration(ADS_ID, null, null, false, 0,
                null, null, null, false, null, false));
        assertFalse(filterManager.getFilterStoreConfigurationById(ADS_ID).isEnabled());
        assertNull(filterManager.getFilterStore(ADS_ID));

        Map<String, Object> resolution = service.resolveRule(new DeviceEventRule("pattern",
                "||ads.example^", ADS_ID, null, 3));
        assertEquals("Ads", resolution.get("listName"));
        assertEquals(true, resolution.get("listExists"));
        assertEquals(false, resolution.get("listEnabled"));
        assertEquals(false, resolution.get("listLoaded"));
        assertNull(resolution.get("ruleExists"));
        assertEquals("list_disabled", resolution.get("ruleVerification"));
        assertEquals(false, resolution.get("removed"));
        assertNull(resolution.get("removedKind"));
        assertNull(resolution.get("removedLabelKey"));
    }

    @Test
    void removedListIsReportedAsRemovedList() {
        Map<String, Object> active = service.resolveRule(new DeviceEventRule("pattern",
                "||custom-ads.example^", customIndexedId, null, 3));
        assertEquals(false, active.get("removed"));

        filterManager.removeFilter(customIndexedId);
        assertNull(filterManager.getFilterStoreConfigurationById(customIndexedId));
        Map<String, Object> removed = service.resolveRule(new DeviceEventRule("pattern",
                "||custom-ads.example^", customIndexedId, null, 3));
        assertEquals("filterManager", removed.get("listNameSource"));
        assertEquals(false, removed.get("listExists"));
        assertEquals(false, removed.get("listEnabled"));
        assertNull(removed.get("listName"));
        assertNull(removed.get("ruleExists"));
        assertEquals("not_available", removed.get("ruleVerification"));
        assertEquals(true, removed.get("removed"));
        assertEquals("list", removed.get("removedKind"));
        assertEquals(DeviceAnalysisService.KEY_LIST_REMOVED, removed.get("removedLabelKey"));
    }

    @Test
    void domainBlacklistListTypeResolvesNameAndRemovedList() {
        Map<String, Object> present = service.resolveRule(new DeviceEventRule("list",
                "blocked.example", 5, null, 2));
        assertEquals("ParentalList", present.get("listName"));
        assertEquals("domainBlacklistService", present.get("listNameSource"));
        assertEquals(true, present.get("listExists"));
        assertEquals(true, present.get("listEnabled"));
        assertEquals(false, present.get("removed"));
        assertNull(present.get("ruleExists"));

        Map<String, Object> removed = service.resolveRule(new DeviceEventRule("list",
                "blocked.example", 6, null, 2));
        assertEquals(false, removed.get("listExists"));
        assertNull(removed.get("listName"));
        assertEquals(true, removed.get("removed"));
        assertEquals("list", removed.get("removedKind"));
        assertEquals(DeviceAnalysisService.KEY_LIST_REMOVED, removed.get("removedLabelKey"));
    }
}
