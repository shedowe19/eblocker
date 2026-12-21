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
package org.eblocker.server.icap.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.json.JSONCryptoHandler;
import org.eblocker.crypto.keys.SystemKey;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.common.transaction.TransactionContext;
import org.eblocker.server.common.util.FileUtils;
import org.eblocker.server.icap.filter.learning.AsynchronousLearningFilter;
import org.eblocker.server.icap.filter.learning.NotLearningFilter;
import org.eblocker.server.icap.resources.ResourceHandler;
import org.eblocker.server.icap.resources.SimpleResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class FilterManagerTest {
    private static final String FILTER_NAME = "test-filter";
    private static final String TRACKER_URL = "http://0tracker.com/";
    private static final String FILE_SUFFIX = ".json.enc";

    private List<FilterStoreConfiguration> defaultConfigurations;
    private Path defaultConfigurationsPath;
    private Path resourceFile;

    private Path keyFile;
    private Path cacheDirectory;
    private DataSource dataSource;
    private ObjectMapper objectMapper;
    private SystemKey systemKey;
    private Path tempDirectory;

    @BeforeEach
    public void setUp() throws Exception {
        String tempFilePrefix = FilterManager.class.getSimpleName();

        dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getAll(FilterStoreConfiguration.class)).thenReturn(new ArrayList<>());
        AtomicInteger nextId = new AtomicInteger();
        Mockito.when(dataSource.nextId(FilterStoreConfiguration.class)).then(im -> nextId.incrementAndGet());

        objectMapper = new ObjectMapper();
        cacheDirectory = Files.createTempDirectory(tempFilePrefix + "-cache");

        keyFile = Files.createTempFile("system.", ".key");
        Files.deleteIfExists(keyFile);
        systemKey = new SystemKey(keyFile.toString());

        tempDirectory = Files.createTempDirectory(tempFilePrefix + "-tmp");
        resourceFile = Files.createTempFile(tempFilePrefix + "-resource", ".txt");

        defaultConfigurations = new ArrayList<>();
        defaultConfigurations.add(new FilterStoreConfiguration(0, FILTER_NAME, Category.EBLOCKER, true, 0, new String[]{ resourceFile.toString() }, FilterLearningMode.NONE, FilterDefinitionFormat.EASYLIST, false, new String[0], true));
        defaultConfigurationsPath = Files.createTempFile(FilterManager.class.getSimpleName() + "-default", ".json");
        objectMapper.writeValue(defaultConfigurationsPath.toFile(), defaultConfigurations);
    }

    @AfterEach
    public void tearDown() throws Exception {
        FileUtils.deleteDirectory(cacheDirectory);
        FileUtils.deleteDirectory(tempDirectory);
        Files.deleteIfExists(keyFile);
        Files.deleteIfExists(defaultConfigurationsPath);
        Files.deleteIfExists(resourceFile);
    }

    @Test
    public void testDefaultFilterStoreCreation() {
        FilterManager manager = createManager();
        Filter filter = manager.getFilter(Category.EBLOCKER);
        Assertions.assertNotNull(filter);
        assertEquals(NotLearningFilter.class, filter.getClass());
        Assertions.assertTrue(Files.exists(cacheDirectory.resolve("0" + FILE_SUFFIX)));
    }

    @Test
    public void testDefaultFilterStoreUpdate() throws IOException, CryptoException {
        setupStoredConfig(defaultConfigurations);

        // create new default configuration on disk
        List<FilterStoreConfiguration> newDefaultConfigurations = Collections
                .singletonList(new FilterStoreConfiguration(0, FILTER_NAME, Category.EBLOCKER, true, 1, new String[]{ resourceFile.toString() }, FilterLearningMode.ASYNCHRONOUS, FilterDefinitionFormat.EASYLIST, false, new String[0], true));
        objectMapper.writeValue(defaultConfigurationsPath.toFile(), newDefaultConfigurations);

        FilterManager manager = createManager();
        Filter filter = manager.getFilter(Category.EBLOCKER);
        Assertions.assertNotNull(filter);
        assertEquals(AsynchronousLearningFilter.class, filter.getClass());
        Assertions.assertTrue(Files.exists(cacheDirectory.resolve(0 + FILE_SUFFIX)));
    }

    @Test
    public void testDefaultFilterStoreRemoval() throws IOException, CryptoException {
        setupStoredConfig(defaultConfigurations);

        // create new empty default configuration on disk
        objectMapper.writeValue(defaultConfigurationsPath.toFile(), Collections.emptyList());

        FilterManager manager = createManager();
        Filter filter = manager.getFilter(Category.EBLOCKER);
        Assertions.assertNotNull(filter);
        assertEquals(NullFilter.class, filter.getClass());
        Assertions.assertFalse(Files.exists(cacheDirectory.resolve("0" + FILE_SUFFIX)));
    }

    // Use bootstrap lists if no cached lists are available:
    @Test
    public void testFilterStoreUpdater() throws Exception {
        FilterManager manager = createManager();
        assertEquals(Decision.NO_DECISION, decisionForURL(manager.getFilter(Category.EBLOCKER), TRACKER_URL)); // Not blocked, since we bootstrapped an empty list

        waitForLastModificationTime();
        writeEasyListToCache();

        manager.getFilterStoreUpdater().run();
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.EBLOCKER), TRACKER_URL)); // Now the list has been updated with easyprivacy.txt
    }

    // Do not use bootstrap lists if cached lists (from the eblocker-lists package) are available:
    @Test
    public void testUseAlreadyAvailableLists() throws Exception {
        writeEasyListToCache();
        waitForLastModificationTime();
        FilterManager manager = createManager();
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.EBLOCKER), TRACKER_URL));
    }

    @Test
    public void testAddFilter() throws IOException {
        FilterManager manager = createManager();
        writeEasyListToCache();
        FilterStoreConfiguration newConfiguration = new FilterStoreConfiguration(null, "test", Category.ADS, false, System.currentTimeMillis(), new String[]{ resourceFile.toString() }, FilterLearningMode.ASYNCHRONOUS, FilterDefinitionFormat.EASYLIST, true,
                new String[0], true);
        FilterStoreConfiguration savedConfiguration = manager.addFilter(newConfiguration);
        Assertions.assertNotNull(savedConfiguration.getId());
        assertEquals(newConfiguration.getName(), savedConfiguration.getName());
        assertEquals(newConfiguration.getCategory(), savedConfiguration.getCategory());
        assertEquals(newConfiguration.getLearningMode(), savedConfiguration.getLearningMode());
        assertEquals(newConfiguration.getVersion(), savedConfiguration.getVersion());
        assertEquals(newConfiguration.getFormat(), savedConfiguration.getFormat());
        Assertions.assertArrayEquals(newConfiguration.getResources(), savedConfiguration.getResources());
        Assertions.assertArrayEquals(newConfiguration.getRuleFilters(), savedConfiguration.getRuleFilters());
        assertEquals(newConfiguration.isEnabled(), savedConfiguration.isEnabled());

        Assertions.assertSame(savedConfiguration, manager.getFilterStoreConfigurationById(savedConfiguration.getId()));
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), TRACKER_URL)); // Now the list has been updated with easyprivacy.txt
        assertEquals("test", manager.getSourceName(
                manager.getFilter(Category.ADS).filter(new TestContext(TRACKER_URL, "http://www.example.com/", null)).getDecider()));

        // check for issue with "null.json.enc" file
        Assertions.assertTrue(Files.exists(cacheDirectory.resolve(savedConfiguration.getId() + FILE_SUFFIX)));

        Mockito.verify(dataSource).nextId(FilterStoreConfiguration.class);
        Mockito.verify(dataSource).save(Mockito.any(FilterStoreConfiguration.class), Mockito.eq(savedConfiguration.getId()));
    }

    @Test
    public void testCustomPatternListCspRuleIsAppliedToCspCategory() throws IOException {
        Files.writeString(resourceFile, "||example.com^$csp=script-src 'none'\n");
        FilterManager manager = createManager();
        manager.addFilter(new FilterStoreConfiguration(null, "custom csp", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true));

        FilterResult result = manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                .filter(new TestContext("http://example.com/page"));
        assertEquals(Decision.SET_CSP_HEADER, result.getDecision());
        assertEquals("script-src 'none'", result.getValue());
    }

    @Test
    public void testCustomPatternListCspRuleIsCombinedWithBuiltinCspRules() throws IOException {
        Path builtinResource = Files.createTempFile(tempDirectory, "builtin-csp", ".txt");
        Files.writeString(builtinResource, "||builtin.example^$csp=script-src 'self'\n");
        List<FilterStoreConfiguration> configurations = new ArrayList<>();
        configurations.add(new FilterStoreConfiguration(0, "csp", Category.CONTENT_SECURITY_POLICIES, true, 0,
                new String[]{builtinResource.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[]{"csp"}, true));
        objectMapper.writeValue(defaultConfigurationsPath.toFile(), configurations);
        Files.writeString(resourceFile, "||custom.example^$csp=script-src 'none'\n");

        FilterManager manager = createManager();
        manager.addFilter(new FilterStoreConfiguration(null, "custom csp", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true));

        Filter cspFilter = manager.getFilter(Category.CONTENT_SECURITY_POLICIES);
        FilterResult builtinResult = cspFilter.filter(new TestContext("http://builtin.example/page"));
        assertEquals(Decision.SET_CSP_HEADER, builtinResult.getDecision());
        assertEquals("script-src 'self'", builtinResult.getValue());

        FilterResult customResult = cspFilter.filter(new TestContext("http://custom.example/page"));
        assertEquals(Decision.SET_CSP_HEADER, customResult.getDecision());
        assertEquals("script-src 'none'", customResult.getValue());
    }

    @Test
    public void testDisabledCustomPatternListDoesNotContributeCspRule() throws IOException {
        Files.writeString(resourceFile, "||example.com^$csp=script-src 'none'\n");
        FilterManager manager = createManager();
        FilterStoreConfiguration added = manager.addFilter(new FilterStoreConfiguration(null, "custom csp", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true));
        Filter cspFilter = manager.getFilter(Category.CONTENT_SECURITY_POLICIES);
        assertEquals(Decision.SET_CSP_HEADER,
                cspFilter.filter(new TestContext("http://example.com/page")).getDecision());

        manager.updateFilter(new FilterStoreConfiguration(added.getId(), null, null, false, 0,
                null, null, null, false, null, false));
        assertEquals(Decision.NO_DECISION,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://example.com/page")).getDecision());

        manager.updateFilter(new FilterStoreConfiguration(added.getId(), null, null, false, 0,
                null, null, null, false, null, true));
        assertEquals(Decision.SET_CSP_HEADER,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://example.com/page")).getDecision());
    }

    @Test
    public void testRefreshCustomPatternListRebuildsCspRules() throws IOException {
        Files.writeString(resourceFile, "||old.example^$csp=script-src 'none'\n");
        FilterManager manager = createManager();
        int id = manager.addFilter(new FilterStoreConfiguration(null, "custom csp", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true)).getId();
        assertEquals(Decision.SET_CSP_HEADER,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://old.example/page")).getDecision());

        Files.writeString(resourceFile, "||new.example^$csp=default-src 'self'\n");
        manager.refreshCustomFilter(id);

        assertEquals(Decision.NO_DECISION,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://old.example/page")).getDecision());
        FilterResult newResult = manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                .filter(new TestContext("http://new.example/page"));
        assertEquals(Decision.SET_CSP_HEADER, newResult.getDecision());
        assertEquals("default-src 'self'", newResult.getValue());
    }

    @Test
    public void testUpdateCustomPatternListRebuildsCspRules() throws IOException {
        Files.writeString(resourceFile, "||old.example^$csp=script-src 'none'\n");
        FilterManager manager = createManager();
        manager.addFilter(new FilterStoreConfiguration(null, "custom csp", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true));
        assertEquals(Decision.SET_CSP_HEADER,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://old.example/page")).getDecision());

        waitForLastModificationTime();
        Files.writeString(resourceFile, "||new.example^$csp=script-src 'self'\n");
        manager.update();

        assertEquals(Decision.NO_DECISION,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://old.example/page")).getDecision());
        assertEquals(Decision.SET_CSP_HEADER,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://new.example/page")).getDecision());
    }

    @Test
    public void testRemoveAndFormatChangeRebuildCspRules() throws IOException {
        Files.writeString(resourceFile, "||old.example^$csp=script-src 'none'\n");
        FilterManager manager = createManager();
        int firstId = manager.addFilter(new FilterStoreConfiguration(null, "first csp", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true)).getId();
        assertEquals(Decision.SET_CSP_HEADER,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://old.example/page")).getDecision());

        Files.writeString(resourceFile, "new.example/path\n");
        manager.changeCustomFilterFormat(firstId, FilterDefinitionFormat.URL);
        assertEquals(Decision.NO_DECISION,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://old.example/page")).getDecision());

        Path secondResource = Files.createTempFile(tempDirectory, "second-csp", ".txt");
        Files.writeString(secondResource, "||second.example^$csp=script-src 'self'\n");
        int secondId = manager.addFilter(new FilterStoreConfiguration(null, "second csp", Category.ADS, false,
                0, new String[]{secondResource.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true)).getId();
        assertEquals(Decision.SET_CSP_HEADER,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://second.example/page")).getDecision());

        manager.removeFilter(secondId);
        assertEquals(Decision.NO_DECISION,
                manager.getFilter(Category.CONTENT_SECURITY_POLICIES)
                        .filter(new TestContext("http://second.example/page")).getDecision());
    }

    @Test
    public void testRefreshCustomFilterUpdatesOnlyRequestedList() throws IOException {
        FilterManager manager = createManager();
        Files.writeString(resourceFile, "||old.example^\n");
        FilterStoreConfiguration configuration = new FilterStoreConfiguration(null, "custom", Category.ADS,
                false, 0, new String[]{ resourceFile.toString() }, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(configuration).getId();
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));

        Files.writeString(resourceFile, "||new.example^\n");
        manager.refreshCustomFilter(id);

        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://new.example/"));
        assertEquals(Decision.NO_DECISION, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
    }

    @Test
    public void testRefreshCustomFilterReportsMissingSourceAndKeepsOldDecision() throws IOException {
        FilterManager manager = createManager();
        Files.writeString(resourceFile, "||old.example^\n");
        FilterStoreConfiguration configuration = new FilterStoreConfiguration(null, "custom", Category.ADS,
                false, 0, new String[]{ resourceFile.toString() }, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(configuration).getId();
        Files.delete(resourceFile);

        try {
            manager.refreshCustomFilter(id);
            Assertions.fail("missing source must fail the update");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("missing resources"));
        }
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
    }

    @Test
    public void testRefreshCustomFilterReportsCacheWriteFailureAndKeepsOldDecision() throws IOException {
        FilterManager manager = createManager();
        Files.writeString(resourceFile, "||old.example^\n");
        FilterStoreConfiguration configuration = new FilterStoreConfiguration(null, "custom", Category.ADS,
                false, 0, new String[]{ resourceFile.toString() }, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(configuration).getId();
        Files.writeString(resourceFile, "||new.example^\n");
        FileUtils.deleteDirectory(tempDirectory);

        try {
            manager.refreshCustomFilter(id);
            Assertions.fail("failed cache write must fail the update");
        } catch (IOException expected) {
            Assertions.assertNotNull(expected.getMessage());
        }
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
        assertEquals(Decision.NO_DECISION, decisionForURL(manager.getFilter(Category.ADS), "http://new.example/"));
    }

    @Test
    public void testChangeCustomFilterFormatInBothDirections() throws IOException {
        Files.writeString(resourceFile, "||old.example^\n");
        FilterManager manager = createManager();
        FilterStoreConfiguration custom = new FilterStoreConfiguration(null, "format test", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(custom).getId();
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));

        Files.writeString(resourceFile, "new.example/path\n");
        Assertions.assertTrue(manager.changeCustomFilterFormat(id, FilterDefinitionFormat.URL));
        assertEquals(FilterDefinitionFormat.URL, manager.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.NO_DECISION, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://new.example/path"));

        Mockito.when(dataSource.getAll(FilterStoreConfiguration.class)).thenReturn(new ArrayList<>(List.of(
                defaultConfigurations.get(0), manager.getFilterStoreConfigurationById(id))));
        FilterManager restarted = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString());
        restarted.init();
        assertEquals(FilterDefinitionFormat.URL, restarted.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.BLOCK, decisionForURL(restarted.getFilter(Category.ADS), "http://new.example/path"));

        Files.writeString(resourceFile, "||third.example^\n");
        Assertions.assertTrue(manager.changeCustomFilterFormat(id, FilterDefinitionFormat.EASYLIST));
        assertEquals(FilterDefinitionFormat.EASYLIST, manager.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.NO_DECISION, decisionForURL(manager.getFilter(Category.ADS), "http://new.example/path"));
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://third.example/"));
        Mockito.verify(dataSource).save(Mockito.argThat((FilterStoreConfiguration c) -> c.getFormat() == FilterDefinitionFormat.URL), Mockito.eq(id));
    }

    @Test
    public void testChangeCustomFilterFormatKeepsOldRulesWhenSourceIsMissing() throws IOException {
        Files.writeString(resourceFile, "||old.example^\n");
        FilterManager manager = createManager();
        FilterStoreConfiguration custom = new FilterStoreConfiguration(null, "format test", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(custom).getId();
        Files.delete(resourceFile);

        try {
            manager.changeCustomFilterFormat(id, FilterDefinitionFormat.URL);
            Assertions.fail("missing source must reject the format change");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("missing source"));
        }
        assertEquals(FilterDefinitionFormat.EASYLIST, manager.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
    }

    @Test
    public void testChangeCustomFilterFormatRejectsEasyListSyntaxAsUrlList() throws IOException {
        Files.writeString(resourceFile, "||old.example^\n");
        FilterManager manager = createManager();
        FilterStoreConfiguration custom = new FilterStoreConfiguration(null, "format test", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(custom).getId();

        try {
            manager.changeCustomFilterFormat(id, FilterDefinitionFormat.URL);
            Assertions.fail("EasyList syntax must not become a URL list");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("URL"));
        }
        assertEquals(FilterDefinitionFormat.EASYLIST, manager.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
    }

    @Test
    public void testChangeCustomFilterFormatRollsBackFailedMetadataSave() throws IOException {
        Files.writeString(resourceFile, "||old.example^\n");
        FilterManager manager = createManager();
        FilterStoreConfiguration custom = new FilterStoreConfiguration(null, "format test", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(custom).getId();
        byte[] previousCache = Files.readAllBytes(cacheDirectory.resolve(id + FILE_SUFFIX));
        Files.writeString(resourceFile, "new.example/path\n");
        Mockito.when(dataSource.save(Mockito.argThat((FilterStoreConfiguration c) -> c.getFormat() == FilterDefinitionFormat.URL), Mockito.eq(id)))
                .thenThrow(new IllegalStateException("metadata unavailable"));

        try {
            manager.changeCustomFilterFormat(id, FilterDefinitionFormat.URL);
            Assertions.fail("failed metadata write must reject the format change");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("failed to change"));
        }
        assertEquals(FilterDefinitionFormat.EASYLIST, manager.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
        Assertions.assertArrayEquals(previousCache, Files.readAllBytes(cacheDirectory.resolve(id + FILE_SUFFIX)));
    }

    @Test
    public void testChangeCustomFilterFormatKeepsRecoveryCopyWhenCacheRollbackFails() throws IOException {
        Files.writeString(resourceFile, "||old.example^\n");
        FilterManager manager = createManager();
        FilterStoreConfiguration custom = new FilterStoreConfiguration(null, "format test", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        int id = manager.addFilter(custom).getId();
        Path cachePath = cacheDirectory.resolve(id + FILE_SUFFIX);
        byte[] previousCache = Files.readAllBytes(cachePath);
        Files.writeString(resourceFile, "new.example/path\n");
        Mockito.when(dataSource.save(Mockito.argThat((FilterStoreConfiguration c) -> c.getFormat() == FilterDefinitionFormat.URL), Mockito.eq(id)))
                .thenAnswer(invocation -> {
                    Files.delete(cachePath);
                    Files.createDirectory(cachePath);
                    Files.writeString(cachePath.resolve("block-restore"), "occupied");
                    throw new IllegalStateException("metadata unavailable");
                });

        try {
            manager.changeCustomFilterFormat(id, FilterDefinitionFormat.URL);
            Assertions.fail("failed metadata write must reject the format change");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("failed to change"));
            Assertions.assertTrue(expected.getSuppressed().length > 0, "cache rollback failure must be reported");
        }
        assertEquals(FilterDefinitionFormat.EASYLIST, manager.getFilterStoreConfigurationById(id).getFormat());
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://old.example/"));
        try (java.util.stream.Stream<Path> files = Files.list(cacheDirectory)) {
            Path backup = files.filter(path -> path.getFileName().toString().startsWith("eblocker-previous-format-"))
                    .findFirst().orElseThrow();
            Assertions.assertArrayEquals(previousCache, Files.readAllBytes(backup));
        }
    }

    @Test
    public void testSourceNameWithTwoListsInSameCategory() throws IOException {
        FilterManager manager = createManager();
        writeEasyListToCache();
        manager.addFilter(new FilterStoreConfiguration(null, "first list", Category.ADS, false,
                System.currentTimeMillis(), new String[]{resourceFile.toString()},
                FilterLearningMode.NONE, FilterDefinitionFormat.EASYLIST, true, new String[0], true));

        Path secondResource = Files.createTempFile(tempDirectory, "second-list", ".txt");
        Files.write(secondResource, "||second.example^".getBytes(Charset.forName("UTF-8")));
        manager.addFilter(new FilterStoreConfiguration(null, "second list", Category.ADS, false,
                System.currentTimeMillis(), new String[]{secondResource.toString()},
                FilterLearningMode.NONE, FilterDefinitionFormat.EASYLIST, true, new String[0], true));

        Filter filter = manager.getFilter(Category.ADS);
        assertEquals("first list", manager.getSourceName(
                filter.filter(new TestContext(TRACKER_URL, "http://www.example.com/", null)).getDecider()));
        assertEquals("second list", manager.getSourceName(
                filter.filter(new TestContext("http://second.example/path", "http://www.example.com/", null)).getDecider()));
    }

    @Test
    public void testInitHandlesNullConfigurationsAndUninitializedAccessIsSafe() {
        Mockito.when(dataSource.getAll(FilterStoreConfiguration.class)).thenReturn(null);
        FilterManager manager = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString());
        manager.init();
        Assertions.assertNotNull(manager.getFilterConfigurations());
        Assertions.assertNotNull(manager.getFilter(Category.EBLOCKER));

        FilterManager uninitialized = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString());
        Assertions.assertNull(uninitialized.getFilterStore(0));
        assertEquals(NullFilter.class, uninitialized.getFilter(null).getClass());
        assertEquals(NullFilter.class, uninitialized.getFilter(Category.ADS).getClass());
    }

    @Test
    public void testNullRuleFiltersAreAccepted() throws IOException {
        Files.writeString(resourceFile, "||null-filters.example^\n");
        FilterManager manager = createManager();
        manager.addFilter(new FilterStoreConfiguration(null, "null filters", Category.ADS, false,
                0, new String[]{resourceFile.toString()}, FilterLearningMode.NONE,
                FilterDefinitionFormat.EASYLIST, false, null, true));

        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.ADS), "http://null-filters.example/"));
    }

    @Test
    public void testNullConfigurationIdIsIgnored() throws Exception {
        FilterManager manager = createManager();
        FilterStoreConfiguration nullIdConfiguration = Mockito.mock(FilterStoreConfiguration.class);
        Mockito.when(nullIdConfiguration.getId()).thenReturn(null);
        setField(manager, "configurations", new ArrayList<>(List.of(nullIdConfiguration)));

        Assertions.assertNull(manager.getFilterStoreConfigurationById(0));
    }

    @Test
    public void testUpdateCreatesMissingFilterStore() throws Exception {
        FilterManager manager = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString());
        setField(manager, "configurations", new ArrayList<>(defaultConfigurations));
        setField(manager, "cache", newCacheInstance());

        manager.update();

        Assertions.assertNotNull(manager.getFilterStore(0));
        Assertions.assertNotNull(manager.getFilter(Category.EBLOCKER));
    }

    @Test
    public void testUpdateEscalatesErrors() throws Exception {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        FilterManager manager = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString(), fatalErrorHandler);
        FilterStore store = Mockito.mock(FilterStore.class);
        AssertionError error = new AssertionError("simulated");
        Mockito.when(store.getLastUpdate()).thenThrow(error);
        setField(manager, "configurations", new ArrayList<>(defaultConfigurations));
        Object cache = newCacheInstance();
        putStore(cache, 0, store);
        setField(manager, "cache", cache);

        AssertionError thrown = Assertions.assertThrows(AssertionError.class, manager::update);

        Assertions.assertSame(error, thrown);
        Mockito.verify(fatalErrorHandler).onFatalError("FilterManager.update-0", error);
    }

    @Test
    public void testAsynchronousLearnersIsolateRuntimeExceptionsAndEscalateErrors() throws Exception {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        FilterManager manager = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString(), fatalErrorHandler);

        FilterStoreConfiguration firstConfig = new FilterStoreConfiguration(1, "first", Category.ADS, false, 0,
                new String[0], FilterLearningMode.ASYNCHRONOUS, FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        FilterStoreConfiguration secondConfig = new FilterStoreConfiguration(2, "second", Category.ADS, false, 0,
                new String[0], FilterLearningMode.ASYNCHRONOUS, FilterDefinitionFormat.EASYLIST, false, new String[0], true);
        FilterStore firstStore = Mockito.mock(FilterStore.class);
        FilterStore secondStore = Mockito.mock(FilterStore.class);
        FilterDomainContainer failingFilter = Mockito.mock(FilterDomainContainer.class,
                Mockito.withSettings().extraInterfaces(Runnable.class));
        FilterDomainContainer succeedingFilter = Mockito.mock(FilterDomainContainer.class,
                Mockito.withSettings().extraInterfaces(Runnable.class));
        Mockito.doThrow(new RuntimeException("boom")).when((Runnable) failingFilter).run();
        AtomicBoolean secondRan = new AtomicBoolean();
        AssertionError error = new AssertionError("fatal learner");
        AtomicInteger secondCalls = new AtomicInteger();
        Mockito.doAnswer(invocation -> {
            if (secondCalls.getAndIncrement() == 0) {
                secondRan.set(true);
                return null;
            }
            throw error;
        }).when((Runnable) succeedingFilter).run();
        Mockito.when(firstStore.getFilter()).thenReturn(failingFilter);
        Mockito.when(secondStore.getFilter()).thenReturn(succeedingFilter);

        setField(manager, "configurations", new ArrayList<>(List.of(firstConfig, secondConfig)));
        Object cache = newCacheInstance();
        putStore(cache, 1, firstStore);
        putStore(cache, 2, secondStore);
        setField(manager, "cache", cache);

        Assertions.assertDoesNotThrow(() -> manager.getAsynchronousLearnersUpdater().run());
        Assertions.assertTrue(secondRan.get());

        AssertionError thrown = Assertions.assertThrows(AssertionError.class,
                () -> manager.getAsynchronousLearnersUpdater().run());
        Assertions.assertSame(error, thrown);
        Mockito.verify(fatalErrorHandler).onFatalError("FilterManager.asyncLearner-2", error);
    }

    private Object newCacheInstance() throws Exception {
        Class<?> cacheClass = Class.forName("org.eblocker.server.icap.filter.FilterManager$Cache");
        Constructor<?> constructor = cacheClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    @SuppressWarnings("unchecked")
    private void putStore(Object cache, Integer id, FilterStore store) throws Exception {
        Field field = cache.getClass().getDeclaredField("storeById");
        field.setAccessible(true);
        ((Map<Integer, FilterStore>) field.get(cache)).put(id, store);
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field field = FilterManager.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    public void testRemoveFilter() throws IOException, CryptoException {
        // create single non-default config
        objectMapper.writeValue(defaultConfigurationsPath.toFile(), Collections.emptyList());
        setupStoredConfig(new ArrayList<>(
                Collections.singletonList(new FilterStoreConfiguration(0, FILTER_NAME, Category.EBLOCKER, false, 0, new String[]{ resourceFile.toString() }, FilterLearningMode.ASYNCHRONOUS, FilterDefinitionFormat.EASYLIST, true, new String[0], true))));

        FilterManager manager = createManager();
        Assertions.assertNotNull(manager.getFilterStoreConfigurationById(0));
        assertEquals(NotLearningFilter.class, manager.getFilter(Category.EBLOCKER).getClass());

        manager.removeFilter(0);
        Assertions.assertNull(manager.getFilterStoreConfigurationById(0));
        assertEquals(NullFilter.class, manager.getFilter(Category.EBLOCKER).getClass());
        Mockito.verify(dataSource).delete(FilterStoreConfiguration.class, 0);
    }

    @Test
    public void testDisableEnableFilter() throws IOException, CryptoException {
        setupStoredConfig(defaultConfigurations);
        writeEasyListToCache();

        FilterManager manager = createManager();
        Assertions.assertNotNull(manager.getFilterStoreConfigurationById(0));
        assertEquals(NotLearningFilter.class, manager.getFilter(Category.EBLOCKER).getClass());
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.EBLOCKER), TRACKER_URL)); // Now the list has been updated with easyprivacy.txt

        manager.updateFilter(new FilterStoreConfiguration(0, null, null, false, 0, null, null, null, false, null, false));
        assertEquals(NullFilter.class, manager.getFilter(Category.EBLOCKER).getClass());

        manager.updateFilter(new FilterStoreConfiguration(0, null, null, false, 0, null, null, null, false, null, true));
        assertEquals(NotLearningFilter.class, manager.getFilter(Category.EBLOCKER).getClass());
        assertEquals(Decision.BLOCK, decisionForURL(manager.getFilter(Category.EBLOCKER), TRACKER_URL)); // Now the list has been updated with easyprivacy.txt
    }

    private void setupStoredConfig(List<FilterStoreConfiguration> configurations) throws IOException, CryptoException {
        Mockito.when(dataSource.getAll(FilterStoreConfiguration.class)).thenReturn(configurations);
        for (FilterStoreConfiguration configuration : configurations) {
            Path cachedPath = Files.createFile(cacheDirectory.resolve(configuration.getId() + FILE_SUFFIX));
            try (OutputStream out = Files.newOutputStream(cachedPath)) {
                CryptoService cryptoService = CryptoServiceFactory.getInstance().setKey(systemKey.get()).build();
                JSONCryptoHandler.encrypt(new FilterStore(new NotLearningFilter()), cryptoService, out);
            }
        }
    }

    private FilterManager createManager() {
        FilterManager manager = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(), FILE_SUFFIX, dataSource, objectMapper, systemKey, tempDirectory.toString());
        manager.init();
        manager.getFilterStoreUpdater().run(); // run first update / load
        return manager;
    }

    private Decision decisionForURL(Filter filter, String url) {
        TransactionContext context = new TestContext(url, "http://www.example.com/", null);
        FilterResult result = filter.filter(context);
        return result.getDecision();
    }

    private void waitForLastModificationTime() {
        try {
            Thread.sleep(1000); // Wait a second, because the resolution of the file modification date is only 1000ms, while the FilterStore.getLastUpdate() has 1ms accuracy.
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void writeEasyListToCache() throws IOException {
        SimpleResource source = new SimpleResource("classpath:test-data/filter/easyprivacy.txt");
        String list = ResourceHandler.load(source);
        Files.write(resourceFile, list.getBytes(Charset.forName("UTF-8")));
    }
}
