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
package org.eblocker.server.common.blocker;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterMetaData;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterSummaryData;
import org.eblocker.server.common.malware.MalwareFilterService;
import org.eblocker.server.common.util.HttpClient;
import org.eblocker.server.http.service.ParentalControlFilterListsService;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.icap.filter.FilterDefinitionFormat;
import org.eblocker.server.icap.filter.FilterLearningMode;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
import org.eblocker.server.icap.filter.content.ContentFilterManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class UpdateTaskTest {

    private TestClock clock;
    private DataSource dataSource;
    private FilterManager filterManager;
    private ParentalControlFilterListsService filterListsService;
    private DomainBlockerService domainBlockerService;
    private PatternBlockerService patternBlockerService;
    private MalwareFilterService malwareFilterService;
    private ContentFilterManager contentFilterManager;

    private HttpClient httpClient;
    private UpdateTask updateTask;

    private List<ExternalDefinition> savedDefinitions;
    private Path sourceFile;

    @BeforeEach
    public void setUp() throws IOException {
        clock = new TestClock(ZonedDateTime.now());

        dataSource = Mockito.mock(DataSource.class);
        // not using argument captor as object is mutated
        savedDefinitions = new ArrayList<>();
        Mockito.when(dataSource.save(Mockito.any(ExternalDefinition.class), Mockito.eq(0))).then(im -> {
            ExternalDefinition saved = im.getArgument(0);
            savedDefinitions.add(new ExternalDefinition(saved.getId(), saved.getName(), saved.getDescription(), saved.getCategory(), saved.getType(), saved.getReferenceId(), saved.getFormat(), saved.getUrl(), saved.getUpdateInterval(),
                    saved.getUpdateStatus(), saved.getUpdateError(), saved.getFile(), saved.isEnabled(), "blacklist"));
            return saved;
        });

        filterManager = Mockito.mock(FilterManager.class);
        filterListsService = Mockito.mock(ParentalControlFilterListsService.class);
        malwareFilterService = Mockito.mock(MalwareFilterService.class);
        contentFilterManager = Mockito.mock(ContentFilterManager.class);
        httpClient = Mockito.mock(HttpClient.class);

        sourceFile = Files.createTempFile(UpdateTaskTest.class.getSimpleName(), ".test");

        BlockerIdTypeIdCache idCache = new BlockerIdTypeIdCache();
        domainBlockerService = new DomainBlockerService(clock, idCache, filterListsService);
        patternBlockerService = new PatternBlockerService(idCache, filterManager, malwareFilterService, contentFilterManager);
        updateTask = new UpdateTask(dataSource, domainBlockerService, patternBlockerService, httpClient, 0);
    }

    @AfterEach
    public void tearDown() throws IOException {
        Files.deleteIfExists(sourceFile);
    }

    @Test
    public void testCreateContentListDoesNotCreatePatternBlocker() throws IOException {
        Files.writeString(sourceFile, "example.org##.ad-slot\n");
        ExternalDefinition definition = new ExternalDefinition(0, "content", "", Category.CONTENT,
                Type.CONTENT, null, Format.EASYLIST, null, UpdateInterval.NEVER, UpdateStatus.NEW,
                null, sourceFile.toString(), true, "content");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);

        updateTask.run();

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(Integer.valueOf(0), savedDefinitions.get(1).getReferenceId());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Mockito.verify(contentFilterManager).refresh();
        Mockito.verify(filterManager, Mockito.never()).addFilter(Mockito.any(FilterStoreConfiguration.class));
    }

    @Test
    public void testCreateContentListFromUrl() throws IOException {
        Mockito.when(httpClient.download("https://lists.example.org/content.txt"))
                .thenReturn(new ByteArrayInputStream("www.example.org##.ad-slot\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "content-url", "", Category.CONTENT,
                Type.CONTENT, null, Format.EASYLIST, "https://lists.example.org/content.txt",
                UpdateInterval.DAILY, UpdateStatus.NEW, null, sourceFile.toString(), true, "content");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);

        updateTask.run();

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(Integer.valueOf(0), savedDefinitions.get(1).getReferenceId());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals("www.example.org##.ad-slot\n", Files.readString(sourceFile, StandardCharsets.UTF_8));
        Mockito.verify(contentFilterManager).refresh();
    }

    @Test
    public void testCreateDomainBlocker() throws IOException {
        Mockito.when(httpClient.download("http://filter.org/domains.txt")).thenReturn(new ByteArrayInputStream("eblocker.com\netracker.com\n".getBytes()));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.DOMAIN, null, Format.DOMAINS, "http://filter.org/domains.txt", UpdateInterval.DAILY, UpdateStatus.NEW, null, sourceFile.toString(), true,
                "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.createFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString())).thenReturn(new ParentalControlFilterSummaryData(123, null, null, null, null, null, false, false, null, null, null, null));

        updateTask.run();

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).createFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertNull(data.getId());
        Assertions.assertEquals("test", data.getCustomerCreatedName());
        Assertions.assertEquals("description", data.getCustomerCreatedDescription());
        Assertions.assertEquals("blacklist", data.getFilterType());
        Assertions.assertEquals(org.eblocker.server.common.data.parentalcontrol.Category.ADS, data.getCategory());
        Assertions.assertFalse(data.isDisabled());
        Assertions.assertNull(data.getDomains());
        Assertions.assertEquals(Date.from(clock.instant()), data.getLastUpdate());
        Assertions.assertEquals(Arrays.asList("eblocker.com", "etracker.com"), data.getDomainsStreamSupplier().get().collect(Collectors.toList()));

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.INITIAL_UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(123), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testUpdateDomainBlocker() throws IOException {
        Mockito.when(httpClient.download("http://filter.org/domains.txt")).thenReturn(new ByteArrayInputStream("eblocker.com\netracker.com\n".getBytes()));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.DOMAIN, 123, Format.DOMAINS, "http://filter.org/domains.txt", UpdateInterval.DAILY, UpdateStatus.READY, null, sourceFile.toString(), true,
                "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.updateFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString())).thenReturn(new ParentalControlFilterSummaryData(0, null, null, null, null, null, false, false, null, null, null, null));
        Mockito.when(filterListsService.getParentalControlFilterMetaData(123)).thenReturn(new ParentalControlFilterMetaData(
                123,
                Collections.singletonMap("en", "test"),
                null,
                org.eblocker.server.common.data.parentalcontrol.Category.ADS,
                Collections.singletonList(sourceFile.toString()),
                null,
                Date.from(clock.instant()),
                "domainblacklist/string",
                "blacklist",
                false,
                false,
                Collections.emptyList(),
                "test",
                null));

        updateTask.run();

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).updateFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertEquals(Integer.valueOf(123), data.getId());
        Assertions.assertEquals("test", data.getCustomerCreatedName());
        Assertions.assertEquals("blacklist", data.getFilterType());
        Assertions.assertEquals(org.eblocker.server.common.data.parentalcontrol.Category.ADS, data.getCategory());
        Assertions.assertFalse(data.isDisabled());
        Assertions.assertNull(data.getDomains());
        Assertions.assertEquals(Date.from(clock.instant()), data.getLastUpdate());
        Assertions.assertEquals(Arrays.asList("eblocker.com", "etracker.com"), data.getDomainsStreamSupplier().get().collect(Collectors.toList()));

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
    }

    @Test
    public void testCreatePatternBlocker() throws IOException {
        Mockito.when(httpClient.download("http://filter.org/easylist.txt")).thenReturn(new ByteArrayInputStream("eblocker.com\netracker.com\n".getBytes()));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.PATTERN, null, Format.EASYLIST, "http://filter.org/easylist.txt", UpdateInterval.DAILY, UpdateStatus.NEW, null, sourceFile.toString(), true,
                "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.addFilter(Mockito.any(FilterStoreConfiguration.class))).thenReturn(new FilterStoreConfiguration(235, null, null, false, 0, null, null, null, false, null, true));
        Mockito.when(filterManager.getFilterStoreConfigurationById(235)).thenReturn(new FilterStoreConfiguration(
                235,
                "test",
                org.eblocker.server.icap.filter.Category.ADS,
                false,
                0,
                new String[]{ sourceFile.toString() },
                FilterLearningMode.ASYNCHRONOUS,
                FilterDefinitionFormat.EASYLIST,
                true,
                new String[0],
                true));

        updateTask.run();

        ArgumentCaptor<FilterStoreConfiguration> dataCaptor = ArgumentCaptor.forClass(FilterStoreConfiguration.class);
        Mockito.verify(filterManager).addFilter(dataCaptor.capture());
        FilterStoreConfiguration configuration = dataCaptor.getValue();
        Assertions.assertNull(configuration.getId());
        Assertions.assertEquals("test", configuration.getName());
        Assertions.assertEquals(org.eblocker.server.icap.filter.Category.ADS, configuration.getCategory());
        Assertions.assertEquals(FilterLearningMode.ASYNCHRONOUS, configuration.getLearningMode());
        Assertions.assertEquals(FilterDefinitionFormat.EASYLIST, configuration.getFormat());
        Assertions.assertArrayEquals(new String[]{ sourceFile.toString() }, configuration.getResources());
        Assertions.assertArrayEquals(new String[0], configuration.getRuleFilters());

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.INITIAL_UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(235), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testCreateMalwarePatternBlocker() throws IOException {
        Mockito.when(httpClient.download("http://filter.org/easylist.txt")).thenReturn(new ByteArrayInputStream("eblocker.com\netracker.com\n".getBytes()));

        ExternalDefinition definition = new ExternalDefinition(0, "test", null, Category.ADS, Type.PATTERN, null, Format.EASYLIST, "http://filter.org/easylist.txt", UpdateInterval.DAILY, UpdateStatus.NEW, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.addFilter(Mockito.any(FilterStoreConfiguration.class))).thenReturn(new FilterStoreConfiguration(235, null, null, false, 0, null, null, null, false, null, true));
        Mockito.when(filterManager.getFilterStoreConfigurationById(235)).thenReturn(new FilterStoreConfiguration(
                235,
                "test",
                org.eblocker.server.icap.filter.Category.MALWARE,
                false,
                0,
                new String[]{ sourceFile.toString() },
                FilterLearningMode.SYNCHRONOUS,
                FilterDefinitionFormat.EASYLIST,
                true,
                new String[0],
                true));

        updateTask.run();

        ArgumentCaptor<FilterStoreConfiguration> dataCaptor = ArgumentCaptor.forClass(FilterStoreConfiguration.class);
        Mockito.verify(filterManager).addFilter(dataCaptor.capture());
        FilterStoreConfiguration configuration = dataCaptor.getValue();
        Assertions.assertNull(configuration.getId());
        Assertions.assertEquals("test", configuration.getName());
        Assertions.assertEquals(org.eblocker.server.icap.filter.Category.ADS, configuration.getCategory());
        Assertions.assertEquals(FilterLearningMode.ASYNCHRONOUS, configuration.getLearningMode());
        Assertions.assertEquals(FilterDefinitionFormat.EASYLIST, configuration.getFormat());
        Assertions.assertArrayEquals(new String[]{ sourceFile.toString() }, configuration.getResources());
        Assertions.assertArrayEquals(new String[0], configuration.getRuleFilters());

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.INITIAL_UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(235), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testUpdatePatternBlocker() throws IOException {
        Mockito.when(httpClient.download("http://filter.org/easylist.txt")).thenReturn(new ByteArrayInputStream("eblocker.com\netracker.com\n".getBytes()));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.PATTERN, 235, Format.EASYLIST, "http://filter.org/easylist.txt", UpdateInterval.DAILY, UpdateStatus.READY, null, sourceFile.toString(), true,
                "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.addFilter(Mockito.any(FilterStoreConfiguration.class))).thenReturn(new FilterStoreConfiguration(235, null, null, false, 0, null, null, null, false, null, true));

        updateTask.run();

        Mockito.verify(filterManager).refreshCustomFilter(235);
        Mockito.verify(filterManager, Mockito.never()).update();

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(235), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testUpdateFailedBlocker() throws IOException {
        Mockito.when(httpClient.download("http://filter.org/easylist.txt")).thenThrow(new IOException("download failed"));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.PATTERN, 235, Format.EASYLIST, "http://filter.org/easylist.txt", UpdateInterval.DAILY, UpdateStatus.READY, null, sourceFile.toString(), true,
                "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.addFilter(Mockito.any(FilterStoreConfiguration.class))).thenReturn(new FilterStoreConfiguration(235, null, null, false, 0, null, null, null, false, null, true));

        updateTask.run();

        Mockito.verify(filterManager, Mockito.never()).update();

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.UPDATE_FAILED, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals("download failed", savedDefinitions.get(1).getUpdateError());
    }

    @Test
    public void testCreateBlockerNoDownload() throws IOException {
        Files.write(sourceFile, "eblocker.com\netracker.com\n".getBytes(StandardCharsets.UTF_8));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.DOMAIN, null, Format.DOMAINS, null, UpdateInterval.NEVER, UpdateStatus.NEW, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.createFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString())).thenReturn(new ParentalControlFilterSummaryData(123, null, null, null, null, null, false, false, null, null, null, null));

        updateTask.run();

        Mockito.verifyNoInteractions(httpClient);

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).createFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertNull(data.getId());
        Assertions.assertEquals("test", data.getCustomerCreatedName());
        Assertions.assertEquals("blacklist", data.getFilterType());
        Assertions.assertEquals(org.eblocker.server.common.data.parentalcontrol.Category.ADS, data.getCategory());
        Assertions.assertFalse(data.isDisabled());
        Assertions.assertNull(data.getDomains());
        Assertions.assertEquals(Date.from(clock.instant()), data.getLastUpdate());
        Assertions.assertEquals(Arrays.asList("eblocker.com", "etracker.com"), data.getDomainsStreamSupplier().get().collect(Collectors.toList()));

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.INITIAL_UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(123), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testUpdateBlockerNoDownload() throws IOException {
        Files.write(sourceFile, "eblocker.com\netracker.com\n".getBytes(StandardCharsets.UTF_8));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.DOMAIN, 123, Format.DOMAINS, null, UpdateInterval.DAILY, UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.updateFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString())).thenReturn(new ParentalControlFilterSummaryData(0, null, null, null, null, null, false, false, null, null, null, null));
        Mockito.when(filterListsService.getParentalControlFilterMetaData(123)).thenReturn(new ParentalControlFilterMetaData(
                123,
                Collections.singletonMap("en", "test"),
                null,
                org.eblocker.server.common.data.parentalcontrol.Category.ADS,
                Collections.singletonList(sourceFile.toString()),
                null,
                Date.from(clock.instant()),
                "domainblacklist/string",
                "blacklist",
                false,
                false,
                Collections.emptyList(),
                "test",
                null));

        updateTask.run();

        Mockito.verifyNoInteractions(httpClient);

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).updateFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertEquals(Integer.valueOf(123), data.getId());
        Assertions.assertEquals("test", data.getCustomerCreatedName());
        Assertions.assertEquals("blacklist", data.getFilterType());
        Assertions.assertEquals(org.eblocker.server.common.data.parentalcontrol.Category.ADS, data.getCategory());
        Assertions.assertFalse(data.isDisabled());
        Assertions.assertNull(data.getDomains());
        Assertions.assertEquals(Date.from(clock.instant()), data.getLastUpdate());
        Assertions.assertEquals(Arrays.asList("eblocker.com", "etracker.com"), data.getDomainsStreamSupplier().get().collect(Collectors.toList()));

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
    }

    @Test
    public void testUnknownBlocker() {
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(null);
        updateTask.run();

        Mockito.verify(filterManager, Mockito.never()).update();
    }

    // EB1-2460
    @Test
    public void testBlockerNonUtf8Encoding() throws IOException {
        String hosts = "127.0.0.1\tbireysel-ziraat-bankasi-giris.com\r\n" +
                "127.0.0.1\tbireysel-zîraat.com\r\n" +
                "127.0.0.1\tbireysel.halkwebsubesi.com\r\n";

        Mockito.when(httpClient.download("http://filter.org/domains.txt")).thenReturn(new ByteArrayInputStream(hosts.getBytes(StandardCharsets.ISO_8859_1)));

        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS, Type.DOMAIN, null, Format.ETC_HOSTS, "http://filter.org/domains.txt", UpdateInterval.DAILY, UpdateStatus.NEW, null, sourceFile.toString(), true,
                "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.createFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString())).thenReturn(new ParentalControlFilterSummaryData(123, null, null, null, null, null, false, false, null, null, null, null));

        updateTask.run();

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).createFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertNull(data.getId());
        Assertions.assertEquals("test", data.getCustomerCreatedName());
        Assertions.assertEquals("description", data.getCustomerCreatedDescription());
        Assertions.assertEquals("blacklist", data.getFilterType());
        Assertions.assertEquals(org.eblocker.server.common.data.parentalcontrol.Category.ADS, data.getCategory());
        Assertions.assertFalse(data.isDisabled());
        Assertions.assertNull(data.getDomains());
        Assertions.assertEquals(Date.from(clock.instant()), data.getLastUpdate());
        Assertions.assertEquals(Arrays.asList("bireysel-ziraat-bankasi-giris.com", "bireysel-zîraat.com", "bireysel.halkwebsubesi.com"), data.getDomainsStreamSupplier().get().collect(Collectors.toList()));

        Assertions.assertEquals(2, savedDefinitions.size());
        Assertions.assertEquals(UpdateStatus.INITIAL_UPDATE, savedDefinitions.get(0).getUpdateStatus());
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(123), savedDefinitions.get(1).getReferenceId());

    }

    @Test
    public void testChangePatternFormatUpdatesStoredParser() throws IOException {
        Files.writeString(sourceFile, "||old.example^\n");
        Mockito.when(httpClient.download("http://filter.org/urls.txt"))
                .thenReturn(new ByteArrayInputStream("new.example/path\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS,
                Type.PATTERN, 235, Format.URLS, "http://filter.org/urls.txt", UpdateInterval.DAILY,
                UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.getFilterStoreConfigurationById(235)).thenReturn(new FilterStoreConfiguration(
                235, "test", org.eblocker.server.icap.filter.Category.ADS, false, 0,
                new String[]{sourceFile.toString()}, FilterLearningMode.NONE, FilterDefinitionFormat.EASYLIST,
                false, new String[0], true));
        Mockito.when(filterManager.changeCustomFilterFormat(235, FilterDefinitionFormat.URL)).thenReturn(true);

        updateTask.run();

        Mockito.verify(filterManager).changeCustomFilterFormat(235, FilterDefinitionFormat.URL);
        Mockito.verify(filterManager, Mockito.never()).update();
        Assertions.assertEquals("new.example/path\n", Files.readString(sourceFile));
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Format.URLS, savedDefinitions.get(1).getFormat());
    }

    @Test
    public void testFailedFormatChangeRestoresSourceAndVisibleFormat() throws IOException {
        Files.writeString(sourceFile, "||old.example^\n");
        Mockito.when(httpClient.download("http://filter.org/urls.txt"))
                .thenReturn(new ByteArrayInputStream("new.example/path\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "test", "description", Category.ADS,
                Type.PATTERN, 235, Format.URLS, "http://filter.org/urls.txt", UpdateInterval.DAILY,
                UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.getFilterStoreConfigurationById(235)).thenReturn(new FilterStoreConfiguration(
                235, "test", org.eblocker.server.icap.filter.Category.ADS, false, 0,
                new String[]{sourceFile.toString()}, FilterLearningMode.NONE, FilterDefinitionFormat.EASYLIST,
                false, new String[0], true));
        Mockito.when(filterManager.changeCustomFilterFormat(235, FilterDefinitionFormat.URL))
                .thenThrow(new IOException("format rejected"));

        updateTask.run();

        Assertions.assertEquals("||old.example^\n", Files.readString(sourceFile));
        Assertions.assertEquals(UpdateStatus.UPDATE_FAILED, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Format.EASYLIST, savedDefinitions.get(1).getFormat());
        Assertions.assertEquals("format rejected", savedDefinitions.get(1).getUpdateError());
    }

    @Test
    public void wrongDomainFormatLeavesInstalledListUntouched() throws IOException {
        Files.writeString(sourceFile, "old.example\n");
        Mockito.when(httpClient.download("http://filter.org/adblock.txt"))
                .thenReturn(new ByteArrayInputStream("||bad.example^\n||other.example^\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "Wrong format", "", Category.ADS,
                Type.DOMAIN, 123, Format.DOMAINS, "http://filter.org/adblock.txt", UpdateInterval.DAILY,
                UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);

        updateTask.run();

        Assertions.assertEquals("old.example\n", Files.readString(sourceFile));
        Assertions.assertEquals(UpdateStatus.UPDATE_FAILED, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertTrue(savedDefinitions.get(1).getUpdateError().contains("no usable rules"));
        Mockito.verify(filterManager, Mockito.never()).update();
    }

    @Test
    public void processingFailureRestoresPreviousPatternFile() throws IOException {
        Files.writeString(sourceFile, "||old.example^\n");
        Mockito.when(httpClient.download("http://filter.org/easylist.txt"))
                .thenReturn(new ByteArrayInputStream("||new.example^\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "Pattern", "", Category.ADS,
                Type.PATTERN, 235, Format.EASYLIST, "http://filter.org/easylist.txt", UpdateInterval.DAILY,
                UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.doThrow(new IOException("processing failed")).doNothing().when(filterManager).refreshCustomFilter(235);

        updateTask.run();

        Assertions.assertEquals("||old.example^\n", Files.readString(sourceFile));
        Assertions.assertEquals(UpdateStatus.UPDATE_FAILED, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals("processing failed", savedDefinitions.get(1).getUpdateError());
        Mockito.verify(filterManager, Mockito.times(2)).refreshCustomFilter(235);
    }

    @Test
    public void processingFailureRestoresPreviousDomainFileAndRules() throws IOException {
        Files.writeString(sourceFile, "old.example\n");
        Mockito.when(httpClient.download("http://filter.org/domains.txt"))
                .thenReturn(new ByteArrayInputStream("new.example\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "Domain", "", Category.ADS,
                Type.DOMAIN, 123, Format.DOMAINS, "http://filter.org/domains.txt", UpdateInterval.DAILY,
                UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.getParentalControlFilterMetaData(123)).thenReturn(new ParentalControlFilterMetaData(
                123, Collections.singletonMap("en", "Domain"), null,
                org.eblocker.server.common.data.parentalcontrol.Category.ADS,
                Collections.singletonList(sourceFile.toString()), null, Date.from(clock.instant()),
                "domainblacklist/string", "blacklist", false, false, Collections.emptyList(), "Domain", null));
        Mockito.when(filterListsService.updateFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.eq("blacklist")))
                .thenThrow(new IllegalStateException("processing failed"))
                .thenReturn(new ParentalControlFilterSummaryData(123, null, null, null, null, null,
                        false, false, null, null, null, null));

        updateTask.run();

        Assertions.assertEquals("old.example\n", Files.readString(sourceFile));
        Assertions.assertEquals(UpdateStatus.UPDATE_FAILED, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals("processing failed", savedDefinitions.get(1).getUpdateError());
        ArgumentCaptor<ParentalControlFilterSummaryData> captor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService, Mockito.times(2)).updateFilterList(captor.capture(), Mockito.eq("blacklist"));
        Assertions.assertEquals(Arrays.asList("old.example"),
                captor.getAllValues().get(1).getDomainsStreamSupplier().get().collect(Collectors.toList()));
    }

    @Test
    public void testCreatePatternBlockerExpandsEasyListIncludes() throws IOException {
        String rootList = "! Title: uBlock filters\n" +
                "||root-tracker.example^\n" +
                "!#include filters-2026.txt\n" +
                "!#if env_mobile\n" +
                "!#include filters-mobile.txt\n" +
                "!#endif\n";
        String subList = "||included-2026.example^\n$removeparam=utm_source\n";

        Mockito.when(httpClient.download("https://ublockorigin.github.io/uAssets/filters/filters.txt"))
                .thenReturn(new ByteArrayInputStream(rootList.getBytes(StandardCharsets.UTF_8)));
        Mockito.when(httpClient.download("https://ublockorigin.github.io/uAssets/filters/filters-2026.txt"))
                .thenReturn(new ByteArrayInputStream(subList.getBytes(StandardCharsets.UTF_8)));

        ExternalDefinition definition = new ExternalDefinition(0, "uBlock Base", "uBO ads", Category.ADS, Type.PATTERN,
                null, Format.EASYLIST, "https://ublockorigin.github.io/uAssets/filters/filters.txt",
                UpdateInterval.DAILY, UpdateStatus.NEW, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterManager.addFilter(Mockito.any(FilterStoreConfiguration.class)))
                .thenReturn(new FilterStoreConfiguration(555, "uBlock Base", org.eblocker.server.icap.filter.Category.ADS,
                        false, 0, new String[]{sourceFile.toString()}, FilterLearningMode.ASYNCHRONOUS,
                        FilterDefinitionFormat.EASYLIST, false, new String[0], true));

        updateTask.run();

        String savedContent = Files.readString(sourceFile, StandardCharsets.UTF_8);
        Assertions.assertTrue(savedContent.contains("||root-tracker.example^"));
        Assertions.assertTrue(savedContent.contains("||included-2026.example^"));
        Assertions.assertTrue(savedContent.contains("$removeparam=utm_source"));
        Mockito.verify(httpClient, Mockito.never()).download("https://ublockorigin.github.io/uAssets/filters/filters-mobile.txt");
        Assertions.assertEquals(UpdateStatus.READY, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals(Integer.valueOf(555), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testCreateEasyListDomainBlockerWithInclude() throws IOException {
        Mockito.when(httpClient.download("https://filters.example.org/main.txt"))
                .thenReturn(new ByteArrayInputStream(("! Main\n||ad1.example^\n!#include sub.txt\n").getBytes(StandardCharsets.UTF_8)));
        Mockito.when(httpClient.download("https://filters.example.org/sub.txt"))
                .thenReturn(new ByteArrayInputStream(("||ad2.example^\n@@||safe.ad1.example^\n").getBytes(StandardCharsets.UTF_8)));

        ExternalDefinition definition = new ExternalDefinition(0, "easylist-domain", "desc", Category.ADS, Type.DOMAIN,
                null, Format.EASYLIST, "https://filters.example.org/main.txt", UpdateInterval.DAILY, UpdateStatus.NEW,
                null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.createFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString()))
                .thenReturn(new ParentalControlFilterSummaryData(456, null, null, null, null, null, false, false, null, null, null, null));

        updateTask.run();

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).createFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertEquals("domainblacklist/rules:EASYLIST", data.getFormat());
        List<String> lines = data.getDomainsStreamSupplier().get().collect(Collectors.toList());
        Assertions.assertTrue(lines.contains("||ad1.example^"));
        Assertions.assertTrue(lines.contains("||ad2.example^"));
        Assertions.assertTrue(lines.contains("@@||safe.ad1.example^"));
        Assertions.assertEquals(Integer.valueOf(456), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testCreateAutoDomainBlockerWithInclude() throws IOException {
        Mockito.when(httpClient.download("https://filters.example.org/auto.txt"))
                .thenReturn(new ByteArrayInputStream(("! Auto list\n||auto1.example^\n!#include auto-sub.txt\n").getBytes(StandardCharsets.UTF_8)));
        Mockito.when(httpClient.download("https://filters.example.org/auto-sub.txt"))
                .thenReturn(new ByteArrayInputStream("||auto2.example^\n".getBytes(StandardCharsets.UTF_8)));

        ExternalDefinition definition = new ExternalDefinition(0, "auto-domain", "desc", Category.ADS, Type.DOMAIN,
                null, Format.AUTO, "https://filters.example.org/auto.txt", UpdateInterval.DAILY, UpdateStatus.NEW,
                null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.createFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString()))
                .thenReturn(new ParentalControlFilterSummaryData(457, null, null, null, null, null, false, false, null, null, null, null));

        updateTask.run();

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).createFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        ParentalControlFilterSummaryData data = dataCaptor.getValue();
        Assertions.assertEquals("domainblacklist/rules:AUTO", data.getFormat());
        List<String> lines = data.getDomainsStreamSupplier().get().collect(Collectors.toList());
        Assertions.assertTrue(lines.contains("||auto1.example^"));
        Assertions.assertTrue(lines.contains("||auto2.example^"));
        Assertions.assertEquals(Integer.valueOf(457), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testCreateDnsmasqDomainBlocker() throws IOException {
        Mockito.when(httpClient.download("https://filters.example.org/dnsmasq.conf"))
                .thenReturn(new ByteArrayInputStream(("address=/ad.example.com/0.0.0.0\n").getBytes(StandardCharsets.UTF_8)));

        ExternalDefinition definition = new ExternalDefinition(0, "dnsmasq-domain", "desc", Category.TRACKER, Type.DOMAIN,
                null, Format.DNSMASQ, "https://filters.example.org/dnsmasq.conf", UpdateInterval.DAILY, UpdateStatus.NEW,
                null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.createFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.anyString()))
                .thenReturn(new ParentalControlFilterSummaryData(789, null, null, null, null, null, false, false, null, null, null, null));

        updateTask.run();

        ArgumentCaptor<ParentalControlFilterSummaryData> dataCaptor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService).createFilterList(dataCaptor.capture(), Mockito.eq("blacklist"));
        Assertions.assertEquals("domainblacklist/rules:DNSMASQ", dataCaptor.getValue().getFormat());
        Assertions.assertEquals(Integer.valueOf(789), savedDefinitions.get(1).getReferenceId());
    }

    @Test
    public void testUpdateEasyListDomainBlockerWithIncludeRestoresPreviousFileOnFailure() throws IOException {
        Files.writeString(sourceFile, "old.example\n");
        Mockito.when(httpClient.download("https://filters.example.org/update.txt"))
                .thenReturn(new ByteArrayInputStream(("! Main\n||new.example^\n!#include update-sub.txt\n").getBytes(StandardCharsets.UTF_8)));
        Mockito.when(httpClient.download("https://filters.example.org/update-sub.txt"))
                .thenReturn(new ByteArrayInputStream("||new2.example^\n".getBytes(StandardCharsets.UTF_8)));
        ExternalDefinition definition = new ExternalDefinition(0, "Domain", "", Category.ADS,
                Type.DOMAIN, 123, Format.EASYLIST, "https://filters.example.org/update.txt", UpdateInterval.DAILY,
                UpdateStatus.READY, null, sourceFile.toString(), true, "blacklist");
        Mockito.when(dataSource.get(ExternalDefinition.class, 0)).thenReturn(definition);
        Mockito.when(filterListsService.getParentalControlFilterMetaData(123)).thenReturn(new ParentalControlFilterMetaData(
                123, Collections.singletonMap("en", "Domain"), null,
                org.eblocker.server.common.data.parentalcontrol.Category.ADS,
                Collections.singletonList(sourceFile.toString()), null, Date.from(clock.instant()),
                "domainblacklist/rules:EASYLIST", "blacklist", false, false, Collections.emptyList(), "Domain", null));
        Mockito.when(filterListsService.updateFilterList(Mockito.any(ParentalControlFilterSummaryData.class), Mockito.eq("blacklist")))
                .thenThrow(new IllegalStateException("processing failed"))
                .thenReturn(new ParentalControlFilterSummaryData(123, null, null, null, null, null,
                        false, false, null, null, null, null));

        updateTask.run();

        Assertions.assertEquals("old.example\n", Files.readString(sourceFile));
        Assertions.assertEquals(UpdateStatus.UPDATE_FAILED, savedDefinitions.get(1).getUpdateStatus());
        Assertions.assertEquals("processing failed", savedDefinitions.get(1).getUpdateError());
        ArgumentCaptor<ParentalControlFilterSummaryData> captor = ArgumentCaptor.forClass(ParentalControlFilterSummaryData.class);
        Mockito.verify(filterListsService, Mockito.times(2)).updateFilterList(captor.capture(), Mockito.eq("blacklist"));
        Assertions.assertEquals(Arrays.asList("old.example"),
                captor.getAllValues().get(1).getDomainsStreamSupplier().get().collect(Collectors.toList()));
    }
}
