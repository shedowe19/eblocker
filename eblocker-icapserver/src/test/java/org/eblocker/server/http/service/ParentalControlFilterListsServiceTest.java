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
package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.blacklist.BlacklistCompiler;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.parentalcontrol.Category;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterMetaData;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterSummaryData;
import org.eblocker.server.common.data.parentalcontrol.QueryTransformation;
import org.eblocker.server.common.util.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class ParentalControlFilterListsServiceTest {

    private Path metaDataPath;
    private Path customFiltersPath;
    private BlacklistCompiler blacklistCompiler;
    private DataSource dataSource;
    private DomainBlacklistService domainBlacklistService;
    private FileSystemWatchService fileSystemWatchService;
    private ObjectMapper objectMapper;
    private ParentalControlService parentalControlService;

    @BeforeEach
    public void setUp() throws IOException {
        dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.nextId(ParentalControlFilterMetaData.class)).thenReturn(1);
        Mockito.when(dataSource.save(Mockito.any(), Mockito.anyInt())).then(im -> im.getArgument(0));

        objectMapper = new ObjectMapper();
        metaDataPath = Files.createTempFile("parental-control-lists-service-test-config", ".json");
        setupMetadata();

        customFiltersPath = Files.createTempDirectory("parental-control-lists-service-test-custom");

        blacklistCompiler = Mockito.mock(BlacklistCompiler.class);
        domainBlacklistService = Mockito.mock(DomainBlacklistService.class);
        parentalControlService = Mockito.mock(ParentalControlService.class);
        fileSystemWatchService = Mockito.mock(FileSystemWatchService.class);
    }

    @AfterEach
    public void tearDown() throws IOException {
        Files.deleteIfExists(metaDataPath);
        FileUtils.deleteDirectory(customFiltersPath);
    }

    @Test
    public void testEnableDisableCustomFilter() throws IOException {
        setupMetadata(new ParentalControlFilterMetaData(0, null, null, null, null, null, new Date(), null, "blacklist", false, false, null, null, null));
        ParentalControlFilterListsService service = createService();

        // disable
        ParentalControlFilterSummaryData savedMetaData = service.updateFilterList(new ParentalControlFilterSummaryData(0, null, null, null, null, "blacklist", false, true, null, null, null, null), null);
        Assertions.assertTrue(savedMetaData.isDisabled());
        ArgumentCaptor<ParentalControlFilterMetaData> metadataCaptor = ArgumentCaptor.forClass(ParentalControlFilterMetaData.class);
        Mockito.verify(dataSource, Mockito.times(2)).save(metadataCaptor.capture(), Mockito.eq(Integer.valueOf(0))); //already called once at service creation
        Assertions.assertFalse(metadataCaptor.getValue().isBuiltin());
        Assertions.assertTrue(metadataCaptor.getValue().isDisabled());

        // enable
        savedMetaData = service.updateFilterList(new ParentalControlFilterSummaryData(0, null, null, null, null, "blacklist", false, false, null, null, null, null), null);
        Assertions.assertFalse(savedMetaData.isDisabled());
        Mockito.verify(dataSource, Mockito.times(3)).save(metadataCaptor.capture(), Mockito.eq(Integer.valueOf(0)));
        Assertions.assertFalse(metadataCaptor.getValue().isBuiltin());
        Assertions.assertFalse(metadataCaptor.getValue().isDisabled());
    }

    @Test
    public void testEnableDisableBuiltinFilter() throws IOException {
        ParentalControlFilterMetaData metadata = new ParentalControlFilterMetaData(
                0,
                Collections.singletonMap("en", "name"),
                Collections.singletonMap("en", "desc"),
                Category.ADS,
                Collections.singletonList("domains.txt"),
                "123",
                new Date(),
                "domainblacklist/string",
                "blacklist",
                true,
                false,
                Collections.singletonList(new QueryTransformation("x", "y")),
                null,
                null
        );

        setupMetadata(metadata);
        ParentalControlFilterListsService service = createService();

        // disable
        ParentalControlFilterSummaryData savedMetaData = service.updateFilterList(new ParentalControlFilterSummaryData(0, null, null, null, null, "blacklist", true, true, null, null, null, null), null);
        Assertions.assertTrue(savedMetaData.isDisabled());
        ArgumentCaptor<ParentalControlFilterMetaData> metadataCaptor = ArgumentCaptor.forClass(ParentalControlFilterMetaData.class);
        Mockito.verify(dataSource, Mockito.times(2)).save(metadataCaptor.capture(), Mockito.eq(Integer.valueOf(0))); //already called once at service creation
        Assertions.assertEquals(metadata.getId(), metadataCaptor.getValue().getId());
        Assertions.assertEquals(metadata.getName(), metadataCaptor.getValue().getName());
        Assertions.assertEquals(metadata.getDescription(), metadataCaptor.getValue().getDescription());
        Assertions.assertEquals(metadata.getCategory(), metadataCaptor.getValue().getCategory());
        Assertions.assertEquals(metadata.getFilenames(), metadataCaptor.getValue().getFilenames());
        Assertions.assertEquals(metadata.getVersion(), metadataCaptor.getValue().getVersion());
        Assertions.assertEquals(metadata.getDate(), metadataCaptor.getValue().getDate());
        Assertions.assertEquals(metadata.getFormat(), metadataCaptor.getValue().getFormat());
        Assertions.assertEquals(metadata.isBuiltin(), metadataCaptor.getValue().isBuiltin());
        Assertions.assertTrue(metadataCaptor.getValue().isDisabled());
        Assertions.assertEquals(metadata.getQueryTransformations(), metadataCaptor.getValue().getQueryTransformations());
        Assertions.assertEquals(metadata.getCustomerCreatedName(), metadataCaptor.getValue().getCustomerCreatedName());
        Assertions.assertEquals(metadata.getCustomerCreatedDescription(), metadataCaptor.getValue().getCustomerCreatedDescription());

        // enable
        savedMetaData = service.updateFilterList(new ParentalControlFilterSummaryData(0, null, null, null, null, "blacklist", true, false, null, null, null, null), null);
        Assertions.assertFalse(savedMetaData.isDisabled());
        Mockito.verify(dataSource, Mockito.times(3)).save(metadataCaptor.capture(), Mockito.eq(Integer.valueOf(0)));
        Assertions.assertEquals(metadata.getId(), metadataCaptor.getValue().getId());
        Assertions.assertEquals(metadata.getName(), metadataCaptor.getValue().getName());
        Assertions.assertEquals(metadata.getDescription(), metadataCaptor.getValue().getDescription());
        Assertions.assertEquals(metadata.getCategory(), metadataCaptor.getValue().getCategory());
        Assertions.assertEquals(metadata.getFilenames(), metadataCaptor.getValue().getFilenames());
        Assertions.assertEquals(metadata.getVersion(), metadataCaptor.getValue().getVersion());
        Assertions.assertEquals(metadata.getDate(), metadataCaptor.getValue().getDate());
        Assertions.assertEquals(metadata.getFormat(), metadataCaptor.getValue().getFormat());
        Assertions.assertEquals(metadata.isBuiltin(), metadataCaptor.getValue().isBuiltin());
        Assertions.assertFalse(metadataCaptor.getValue().isDisabled());
        Assertions.assertEquals(metadata.getQueryTransformations(), metadataCaptor.getValue().getQueryTransformations());
        Assertions.assertEquals(metadata.getCustomerCreatedName(), metadataCaptor.getValue().getCustomerCreatedName());
        Assertions.assertEquals(metadata.getCustomerCreatedDescription(), metadataCaptor.getValue().getCustomerCreatedDescription());
    }

    @Test
    @Disabled
    public void testMetaDataFileUpdate() throws IOException {
        ArgumentCaptor<Consumer<Path>> callbackCaptor = ArgumentCaptor.forClass(Consumer.class);
        Mockito.verify(fileSystemWatchService).watch(Mockito.eq(metaDataPath), callbackCaptor.capture());
        Consumer<Path> callback = callbackCaptor.getValue();

        setupMetadata(new ParentalControlFilterMetaData(
                0,
                Collections.singletonMap("en", "name"),
                Collections.singletonMap("en", "description"),
                Category.ADS,
                Arrays.asList("file0.filter", "file0.bloom"),
                "20180731",
                Date.from(Instant.now()),
                "domainblacklist/string",
                "blacklist",
                true,
                false,
                null,
                null,
                null));

        callback.accept(metaDataPath);

        Mockito.verify(dataSource).save(Mockito.any(ParentalControlFilterMetaData.class), Mockito.eq(0));
        Mockito.verify(domainBlacklistService, Mockito.times(2)).setFilters(Mockito.anyCollection());
        Mockito.verify(parentalControlService, Mockito.times(2)).updateFilters(Mockito.anyCollection());
    }

    @Test
    public void testCreateFilterFromDomainCollection() throws IOException {
        ParentalControlFilterListsService service = createService();

        ParentalControlFilterSummaryData data = new ParentalControlFilterSummaryData(
                null,
                Collections.singletonMap("en", "test-name"),
                Collections.singletonMap("en", "test-description"),
                null,
                null,
                "blacklist",
                false,
                false,
                Arrays.asList(".eblocker.com", ".etracker.com", "xkcd.org"),
                "test-customer-name",
                "test-customer-description",
                Category.ADS);
        ParentalControlFilterSummaryData savedData = service.createFilterList(data, "blacklist");

        Assertions.assertEquals(Integer.valueOf(1), savedData.getId());
        Assertions.assertNull(savedData.getName());
        Assertions.assertNull(savedData.getDescription());
        Assertions.assertEquals(data.getVersion(), savedData.getVersion());
        Assertions.assertNotNull(savedData.getLastUpdate());
        Assertions.assertEquals(data.getFilterType(), savedData.getFilterType());
        Assertions.assertNull(savedData.getDomains());
        Assertions.assertNull(savedData.getDomainsStreamSupplier());
        Assertions.assertEquals(data.getCustomerCreatedName(), savedData.getCustomerCreatedName());
        Assertions.assertEquals(data.getCustomerCreatedDescription(), savedData.getCustomerCreatedDescription());
        Assertions.assertEquals(data.getCategory(), savedData.getCategory());

        ArgumentCaptor<ParentalControlFilterMetaData> savedMetadataCaptor = ArgumentCaptor.forClass(ParentalControlFilterMetaData.class);
        Mockito.verify(dataSource).save(savedMetadataCaptor.capture(), Mockito.eq(1));
        Assertions.assertEquals(Integer.valueOf(1), savedMetadataCaptor.getValue().getId());
        Assertions.assertNull(savedMetadataCaptor.getValue().getName());
        Assertions.assertNull(savedMetadataCaptor.getValue().getDescription());
        Assertions.assertFalse(savedMetadataCaptor.getValue().isBuiltin());
        Assertions.assertFalse(savedMetadataCaptor.getValue().isDisabled());
        Assertions.assertEquals("domainblacklist/string", savedMetadataCaptor.getValue().getFormat());
        Assertions.assertNull(savedMetadataCaptor.getValue().getVersion());
        Assertions.assertEquals("blacklist", savedMetadataCaptor.getValue().getFilterType());
        Assertions.assertNull(savedMetadataCaptor.getValue().getQueryTransformations());
        Assertions.assertEquals(data.getCustomerCreatedName(), savedMetadataCaptor.getValue().getCustomerCreatedName());
        Assertions.assertEquals(data.getCustomerCreatedDescription(), savedMetadataCaptor.getValue().getCustomerCreatedDescription());

        Mockito.verify(blacklistCompiler).compile(Mockito.eq(1),
                Mockito.eq("test-customer-name"),
                Mockito.eq(Arrays.asList(".eblocker.com", ".etracker.com", ".xkcd.org")),
                Mockito.anyString(),
                Mockito.anyString());
    }

    @Test
    public void testCreateFilterFromDomainStream() throws IOException {
        ParentalControlFilterListsService service = createService();

        ParentalControlFilterSummaryData data = new ParentalControlFilterSummaryData(
                null,
                Collections.singletonMap("en", "test-name"),
                Collections.singletonMap("en", "test-description"),
                null,
                null,
                "blacklist",
                false,
                false,
                null,
                "test-customer-name",
                "test-customer-description",
                Category.ADS);
        List<String> domains = Arrays.asList(".eblocker.com", ".etracker.com", "xkcd.org");
        data.setDomainsStreamSupplier(domains::stream);

        ParentalControlFilterSummaryData savedData = service.createFilterList(data, "blacklist");

        Assertions.assertEquals(Integer.valueOf(1), savedData.getId());
        Assertions.assertNull(savedData.getName());
        Assertions.assertNull(savedData.getDescription());
        Assertions.assertEquals(data.getVersion(), savedData.getVersion());
        Assertions.assertNotNull(savedData.getLastUpdate());
        Assertions.assertEquals(data.getFilterType(), savedData.getFilterType());
        Assertions.assertNull(savedData.getDomains());
        Assertions.assertNull(savedData.getDomainsStreamSupplier());
        Assertions.assertEquals(data.getCustomerCreatedName(), savedData.getCustomerCreatedName());
        Assertions.assertEquals(data.getCustomerCreatedDescription(), savedData.getCustomerCreatedDescription());
        Assertions.assertEquals(data.getCategory(), savedData.getCategory());

        ArgumentCaptor<ParentalControlFilterMetaData> savedMetadataCaptor = ArgumentCaptor.forClass(ParentalControlFilterMetaData.class);
        Mockito.verify(dataSource).save(savedMetadataCaptor.capture(), Mockito.eq(1));
        Assertions.assertEquals(Integer.valueOf(1), savedMetadataCaptor.getValue().getId());
        Assertions.assertNull(savedMetadataCaptor.getValue().getName());
        Assertions.assertNull(savedMetadataCaptor.getValue().getDescription());
        Assertions.assertFalse(savedMetadataCaptor.getValue().isBuiltin());
        Assertions.assertFalse(savedMetadataCaptor.getValue().isDisabled());
        Assertions.assertEquals("domainblacklist/string", savedMetadataCaptor.getValue().getFormat());
        Assertions.assertNull(savedMetadataCaptor.getValue().getVersion());
        Assertions.assertEquals("blacklist", savedMetadataCaptor.getValue().getFilterType());
        Assertions.assertNull(savedMetadataCaptor.getValue().getQueryTransformations());
        Assertions.assertEquals(data.getCustomerCreatedName(), savedMetadataCaptor.getValue().getCustomerCreatedName());
        Assertions.assertEquals(data.getCustomerCreatedDescription(), savedMetadataCaptor.getValue().getCustomerCreatedDescription());

        Mockito.verify(blacklistCompiler).compile(Mockito.eq(1), Mockito.eq("test-customer-name"), Mockito.any(Supplier.class), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    public void testPreserveDisabledState() throws IOException {
        ParentalControlFilterMetaData metadata = new ParentalControlFilterMetaData(
            9,
            Collections.singletonMap("en", "name"),
            Collections.singletonMap("en", "desc"),
            Category.ADS,
            Collections.singletonList("domains.txt"),
            "123",
            new Date(),
            "domainblacklist/string",
            "blacklist",
            true,
            false,
            Collections.singletonList(new QueryTransformation("x", "y")),
            null,
            null
        );

        setupMetadataDisk(metadata); // built-in filter is enabled by default...
        metadata.setDisabled(true);
        setupMetadataDB(metadata);   // ... but was disabled by user
        createService();

        ArgumentCaptor<ParentalControlFilterMetaData> savedMetadataCaptor = ArgumentCaptor.forClass(ParentalControlFilterMetaData.class);
        Mockito.verify(dataSource).save(savedMetadataCaptor.capture(), Mockito.eq(9));
        Assertions.assertTrue(savedMetadataCaptor.getValue().isDisabled());
    }

    private void setupMetadata(ParentalControlFilterMetaData... metaData) throws IOException {
        setupMetadataDisk(metaData);
        setupMetadataDB(metaData);
    }

    private void setupMetadataDB(ParentalControlFilterMetaData... metaData) {
        List<ParentalControlFilterMetaData> metadataList = metaData != null ? Arrays.asList(metaData) : Collections.emptyList();
        Mockito.when(dataSource.getAll(ParentalControlFilterMetaData.class)).thenReturn(metadataList);
        for (ParentalControlFilterMetaData d : metadataList) {
            Mockito.when(dataSource.get(ParentalControlFilterMetaData.class, d.getId())).thenReturn(d);
        }
    }

    private void setupMetadataDisk(ParentalControlFilterMetaData... metaData) throws IOException {
        List<ParentalControlFilterMetaData> metadataList = metaData != null ? Arrays.asList(metaData) : Collections.emptyList();
        try (OutputStream out = Files.newOutputStream(metaDataPath)) {
            objectMapper.writeValue(out, metadataList);
        }
    }

    private ParentalControlFilterListsService createService() throws IOException {
        return new ParentalControlFilterListsService(metaDataPath.toString(), customFiltersPath.toString(), dataSource, fileSystemWatchService, objectMapper, parentalControlService, domainBlacklistService, blacklistCompiler);
    }

}
