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
package org.eblocker.server.icap.transaction.processor;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.keys.SystemKey;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.TransactionContext;
import org.eblocker.server.icap.filter.Category;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterDefinitionFormat;
import org.eblocker.server.icap.filter.FilterLearningMode;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

public class ContentSecurityPoliciesProcessorTest {

    @TempDir
    Path tempDir;

    private Session session;
    private Transaction transaction;
    private Filter filter;
    private ContentSecurityPoliciesProcessor processor;

    @BeforeEach
    public void setUp() {
        session = Mockito.mock(Session.class);
        Mockito.when(session.isPatternFiltersEnabled()).thenReturn(true);

        transaction = Mockito.mock(Transaction.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(transaction.getSession()).thenReturn(session);

        filter = Mockito.mock(Filter.class);

        FilterManager filterManager = Mockito.mock(FilterManager.class);
        Mockito.when(filterManager.getFilter(Category.CONTENT_SECURITY_POLICIES)).thenReturn(filter);

        processor = new ContentSecurityPoliciesProcessor(filterManager);
    }

    @Test
    public void testSetCspHeader() {
        Mockito.when(filter.filter(Mockito.any(TransactionContext.class))).thenReturn(FilterResult.setCspHeader(filter, "script-src 'none' *"));

        Assertions.assertTrue(processor.process(transaction));
        Mockito.verify(transaction).setHeadersChanged(true);
        Mockito.verify(transaction.getResponse().headers()).set("Content-Security-Policy", "script-src 'none' *");
    }

    @Test
    public void testPass() {
        Mockito.when(filter.filter(Mockito.any(TransactionContext.class))).thenReturn(FilterResult.pass(filter));

        Assertions.assertTrue(processor.process(transaction));
        Mockito.verify(transaction, Mockito.never()).setHeadersChanged(Mockito.anyBoolean());
        Mockito.verify(transaction, Mockito.never()).getResponse();
    }

    @Test
    public void testNoDecision() {
        Mockito.when(filter.filter(Mockito.any(TransactionContext.class))).thenReturn(FilterResult.noDecision(filter));

        Assertions.assertTrue(processor.process(transaction));
        Mockito.verify(transaction, Mockito.never()).setHeadersChanged(Mockito.anyBoolean());
        Mockito.verify(transaction, Mockito.never()).getResponse();
    }

    @Test
    public void testPatternFilterDisabled() {
        Mockito.when(session.isPatternFiltersEnabled()).thenReturn(false);

        Assertions.assertTrue(processor.process(transaction));
        Mockito.verifyNoInteractions(filter);
        Mockito.verify(transaction, Mockito.never()).setHeadersChanged(Mockito.anyBoolean());
    }

    @Test
    public void testCspHeaderFromCustomPatternList() throws Exception {
        Path cacheDirectory = Files.createDirectory(tempDir.resolve("cache"));
        Path defaultConfigurationsPath = tempDir.resolve("default-configurations.json");
        new ObjectMapper().writeValue(defaultConfigurationsPath.toFile(), Collections.emptyList());
        Path resourceFile = tempDir.resolve("custom-list.txt");
        Files.writeString(resourceFile, "||example.com^$csp=script-src 'none'\n");

        Path keyFile = Files.createTempFile(tempDir, "system", ".key");
        Files.deleteIfExists(keyFile);
        SystemKey systemKey = new SystemKey(keyFile.toString());

        DataSource dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getAll(FilterStoreConfiguration.class)).thenReturn(new ArrayList<>());
        AtomicInteger nextId = new AtomicInteger();
        Mockito.when(dataSource.nextId(FilterStoreConfiguration.class)).thenAnswer(invocation -> nextId.incrementAndGet());

        FilterManager filterManager = new FilterManager(defaultConfigurationsPath.toString(), cacheDirectory.toString(),
                ".json.enc", dataSource, new ObjectMapper(), systemKey, tempDir.toString());
        filterManager.init();
        filterManager.addFilter(new FilterStoreConfiguration(null, "custom csp", Category.ADS, false, 0,
                new String[]{resourceFile.toString()}, FilterLearningMode.NONE, FilterDefinitionFormat.EASYLIST,
                false, new String[0], true));

        ContentSecurityPoliciesProcessor realProcessor = new ContentSecurityPoliciesProcessor(filterManager);

        Transaction matchingTransaction = createTransaction("http://example.com/page");
        Assertions.assertTrue(realProcessor.process(matchingTransaction));
        Mockito.verify(matchingTransaction).setHeadersChanged(true);
        Mockito.verify(matchingTransaction.getResponse().headers())
                .set("Content-Security-Policy", "script-src 'none'");

        Transaction nonMatchingTransaction = createTransaction("http://other.example/page");
        Assertions.assertTrue(realProcessor.process(nonMatchingTransaction));
        Mockito.verify(nonMatchingTransaction, Mockito.never()).setHeadersChanged(Mockito.anyBoolean());
        Mockito.verify(nonMatchingTransaction, Mockito.never()).getResponse();
    }

    private Transaction createTransaction(String url) {
        Transaction transaction = Mockito.mock(Transaction.class, Mockito.RETURNS_DEEP_STUBS);
        Session transactionSession = Mockito.mock(Session.class);
        Mockito.when(transactionSession.isPatternFiltersEnabled()).thenReturn(true);
        Mockito.when(transaction.getSession()).thenReturn(transactionSession);
        Mockito.when(transaction.getUrl()).thenReturn(url);
        return transaction;
    }

}
