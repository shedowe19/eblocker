package org.eblocker.server.common.blocker;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterMetaData;
import org.eblocker.server.common.malware.MalwareFilterService;
import org.eblocker.server.http.service.ParentalControlFilterListsService;
import org.eblocker.server.icap.filter.FilterDefinitionFormat;
import org.eblocker.server.icap.filter.FilterLearningMode;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
import org.eblocker.server.icap.filter.content.ContentFilterManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BlockerApiIdResolutionTest {

    private static final Date UPDATE_DATE = new Date(1767225600000L);

    private BlockerService blockerService;
    private BlockerIdTypeIdCache idCache;

    @BeforeEach
    void setUp() {
        ExternalDefinition pendingDomain = new ExternalDefinition(1000, "pending-domain", "desc",
                Category.ADS, Type.DOMAIN, null, Format.DOMAINS, null, UpdateInterval.NEVER,
                UpdateStatus.NEW, null, "/tmp/pending-domain", true, "blacklist");
        ExternalDefinition definitionDomain = new ExternalDefinition(1001, "def-domain", "desc",
                Category.ADS, Type.DOMAIN, 100, Format.DOMAINS, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/def-domain", true, "blacklist");
        ExternalDefinition definitionPattern = new ExternalDefinition(1002, "def-pattern", "desc",
                Category.ADS, Type.PATTERN, 200, Format.EASYLIST, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/def-pattern", true, "blacklist");
        ExternalDefinition definitionContent = new ExternalDefinition(1003, "def-content", "desc",
                Category.CONTENT, Type.CONTENT, 1003, Format.EASYLIST, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/def-content", true, "content");
        ExternalDefinition orphanDomain = new ExternalDefinition(1004, "orphan-domain", "desc",
                Category.ADS, Type.DOMAIN, 105, Format.DOMAINS, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/orphan-domain", true, "blacklist");
        ExternalDefinition orphanPattern = new ExternalDefinition(1005, "orphan-pattern", "desc",
                Category.ADS, Type.PATTERN, 206, Format.EASYLIST, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/orphan-pattern", true, "blacklist");
        ExternalDefinition unexposedMalware = new ExternalDefinition(1006, "unexposed-malware", "desc",
                Category.MALWARE, Type.MALWARE_URL, 300, Format.EASYLIST, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/unexposed-malware", true, "blacklist");
        ExternalDefinition shadowingMalware = new ExternalDefinition(1007, "shadowing-malware", "desc",
                Category.MALWARE, Type.MALWARE_URL, 0, Format.EASYLIST, null, UpdateInterval.NEVER,
                UpdateStatus.READY, null, "/tmp/shadowing-malware", true, "blacklist");
        List<ExternalDefinition> definitions = Arrays.asList(pendingDomain, definitionDomain,
                definitionPattern, definitionContent, orphanDomain, orphanPattern,
                unexposedMalware, shadowingMalware);

        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getAll(ExternalDefinition.class)).thenReturn(definitions);

        List<ParentalControlFilterMetaData> metadata = Arrays.asList(
                metadata(100, org.eblocker.server.common.data.parentalcontrol.Category.ADS,
                        "def-domain", false),
                metadata(101, org.eblocker.server.common.data.parentalcontrol.Category.ADS,
                        "builtin-domain-ADS", true),
                metadata(102, org.eblocker.server.common.data.parentalcontrol.Category.CUSTOM,
                        "custom-domain-CUSTOM", false),
                metadata(103, org.eblocker.server.common.data.parentalcontrol.Category.ADS_TRACKERS_BLOOM_FILTER,
                        "unmapped-domain", true));
        ParentalControlFilterListsService filterListsService = mock(ParentalControlFilterListsService.class);
        when(filterListsService.getParentalControlFilterMetaData()).thenReturn(metadata);
        when(filterListsService.getParentalControlFilterMetaData(anyInt())).thenAnswer(inv ->
                metadata.stream().filter(m -> m.getId().equals(inv.getArgument(0))).findFirst().orElse(null));

        List<FilterStoreConfiguration> configurations = Arrays.asList(
                configuration(200, "def-pattern", org.eblocker.server.icap.filter.Category.ADS),
                configuration(201, "builtin-pattern-ADS", org.eblocker.server.icap.filter.Category.ADS),
                configuration(202, "builtin-pattern-TRACKER", org.eblocker.server.icap.filter.Category.TRACKER_BLOCKER),
                configuration(203, "unmapped-pattern", org.eblocker.server.icap.filter.Category.EBLOCKER));
        FilterManager filterManager = mock(FilterManager.class);
        when(filterManager.getFilterConfigurations()).thenReturn(configurations);
        when(filterManager.getFilterStoreConfigurationById(anyInt())).thenAnswer(inv ->
                configurations.stream().filter(c -> c.getId().equals(inv.getArgument(0))).findFirst().orElse(null));

        MalwareFilterService malwareFilterService = mock(MalwareFilterService.class);
        when(malwareFilterService.isEnabled()).thenReturn(true);
        when(malwareFilterService.getLastUpdate()).thenReturn(UPDATE_DATE.getTime());
        ContentFilterManager contentFilterManager = mock(ContentFilterManager.class);
        when(contentFilterManager.getLastUpdate()).thenReturn(UPDATE_DATE.getTime());

        idCache = new BlockerIdTypeIdCache();
        DomainBlockerService domainBlockerService = new DomainBlockerService(
                new org.eblocker.server.common.TestClock(LocalDateTime.of(2027, 1, 1, 10, 0, 0)),
                idCache, filterListsService);
        PatternBlockerService patternBlockerService = new PatternBlockerService(
                idCache, filterManager, malwareFilterService, contentFilterManager);
        blockerService = new BlockerService(Paths.get("/tmp/blocker-api-id-test").toString(), idCache,
                dataSource, domainBlockerService, patternBlockerService,
                mock(ScheduledExecutorService.class), mock(UpdateTaskFactory.class));
    }

    private static ParentalControlFilterMetaData metadata(int id,
                                                          org.eblocker.server.common.data.parentalcontrol.Category category,
                                                          String name, boolean builtin) {
        return new ParentalControlFilterMetaData(id, Map.of("en", name), null, category, null, null,
                UPDATE_DATE, "domainblacklist/string", "blacklist", builtin, false,
                Collections.emptyList(), name, null);
    }

    private static FilterStoreConfiguration configuration(int id, String name,
                                                         org.eblocker.server.icap.filter.Category category) {
        return new FilterStoreConfiguration(id, name, category, true, 0, new String[0],
                FilterLearningMode.ASYNCHRONOUS, FilterDefinitionFormat.EASYLIST, true, new String[0], true);
    }

    @Test
    void resolvedIdsMatchBlockerApiEntriesIncludingPreAssignedPseudoIds() {
        // Resolving before the first getBlockers() must keep the same pseudo id later assigned by getBlockers().
        Integer preAssignedPatternId = blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 201));
        assertNotNull(preAssignedPatternId);

        Map<Integer, Blocker> blockersById = blockerService.getBlockers(false).stream()
                .collect(Collectors.toMap(Blocker::getId, Function.identity(), (a, b) -> a));
        Map<String, Blocker> blockersByName = blockersById.values().stream()
                .collect(Collectors.toMap(b -> b.getName().get("en"), Function.identity(), (a, b) -> a));

        Blocker builtinPattern = blockersByName.get("builtin-pattern-ADS");
        assertNotNull(builtinPattern);
        assertEquals(builtinPattern.getId(), preAssignedPatternId);
        assertEquals(builtinPattern.getId(), blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 201)));

        assertEquals(blockersByName.get("builtin-domain-ADS").getId(),
                blockerService.resolveBlockerId(new TypeId(Type.DOMAIN, 101)));
        assertEquals(blockersByName.get("custom-domain-CUSTOM").getId(),
                blockerService.resolveBlockerId(new TypeId(Type.DOMAIN, 102)));
        assertEquals(blockersByName.get("builtin-pattern-TRACKER").getId(),
                blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 202)));

        assertEquals(Integer.valueOf(1001), blockerService.resolveBlockerId(new TypeId(Type.DOMAIN, 100)));
        assertEquals("def-domain", blockersById.get(1001).getName().get("en"));
        assertEquals(Integer.valueOf(1002), blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 200)));
        assertEquals("def-pattern", blockersById.get(1002).getName().get("en"));
        assertEquals(Integer.valueOf(1003), blockerService.resolveBlockerId(new TypeId(Type.CONTENT, 1003)));
        assertEquals("def-content", blockersById.get(1003).getName().get("en"));

        assertEquals(blockersByName.get("Malware").getId(),
                blockerService.resolveBlockerId(new TypeId(Type.MALWARE_URL, 0)));
        assertTrue(blockersById.containsKey(blockerService.resolveBlockerId(new TypeId(Type.MALWARE_URL, 0))),
                "built-in malware id must be exposed by getBlockers()");
        assertEquals(blockersByName.get("uBlock Filters").getId(),
                blockerService.resolveBlockerId(new TypeId(Type.CONTENT, 0)));

        assertNull(blockerService.resolveBlockerId(new TypeId(Type.MALWARE_URL, 300)),
                "MALWARE_URL ExternalDefinitions are not exposed by getBlockers()");
        Function<TypeId, Integer> lookup = blockerService.blockerIdLookup();
        assertEquals(builtinPattern.getId(), lookup.apply(new TypeId(Type.PATTERN, 201)));
        assertEquals(Integer.valueOf(1002), lookup.apply(new TypeId(Type.PATTERN, 200)));
        assertNull(lookup.apply(new TypeId(Type.MALWARE_URL, 300)));

        List<Integer> exposedIds = new ArrayList<>(blockersById.keySet());
        for (TypeId typeId : Arrays.asList(
                new TypeId(Type.DOMAIN, 100), new TypeId(Type.DOMAIN, 101),
                new TypeId(Type.DOMAIN, 102), new TypeId(Type.PATTERN, 200),
                new TypeId(Type.PATTERN, 201), new TypeId(Type.PATTERN, 202),
                new TypeId(Type.CONTENT, 1003), new TypeId(Type.CONTENT, 0),
                new TypeId(Type.MALWARE_URL, 0))) {
            Integer resolved = blockerService.resolveBlockerId(typeId);
            assertNotNull(resolved, "expected resolved id for " + typeId);
            assertTrue(exposedIds.contains(resolved), "resolved id " + resolved + " missing from getBlockers()");
        }
    }

    @Test
    void unknownOrUnexposedListsResolveToNullWithoutChangingBlockerIds() {
        Map<String, Integer> idsBefore = blockerService.getBlockers(false).stream()
                .collect(Collectors.toMap(b -> b.getName().get("en"), Blocker::getId, (a, b) -> a));
        Set<Integer> idSetBefore = idsBefore.values().stream().collect(Collectors.toSet());

        assertNull(blockerService.resolveBlockerId(new TypeId(Type.DOMAIN, 999)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 999)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.DOMAIN, 103)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 203)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.DOMAIN, 105)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.PATTERN, 206)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.MALWARE_URL, 1)));
        assertNull(blockerService.resolveBlockerId(new TypeId(Type.CONTENT, 1)));
        assertNull(blockerService.resolveBlockerId(null));

        Map<String, Integer> idsAfter = blockerService.getBlockers(false).stream()
                .collect(Collectors.toMap(b -> b.getName().get("en"), Blocker::getId, (a, b) -> a));
        assertEquals(idsBefore, idsAfter);
        assertEquals(idSetBefore, new HashMap<>(idsAfter).values().stream().collect(Collectors.toSet()));
    }
}
