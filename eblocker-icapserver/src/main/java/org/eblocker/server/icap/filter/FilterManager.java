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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.json.JSONCryptoHandler;
import org.eblocker.crypto.keys.KeyWrapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.icap.filter.csv.CSVLineParser;
import org.eblocker.server.icap.filter.easylist.EasyListLineParser;
import org.eblocker.server.icap.filter.learning.AsynchronousLearningFilter;
import org.eblocker.server.icap.filter.learning.NotLearningFilter;
import org.eblocker.server.icap.filter.learning.SynchronousLearningFilter;
import org.eblocker.server.icap.filter.url.UrlFilter;
import org.eblocker.server.icap.filter.url.UrlLineParser;
import org.eblocker.server.icap.resources.EblockerResource;
import org.eblocker.server.icap.resources.ResourceHandler;
import org.eblocker.server.icap.resources.SimpleResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Singleton
@SubSystemService(SubSystem.ICAP_SERVER)
public class FilterManager {
    private static final Logger log = LoggerFactory.getLogger(FilterManager.class);

    private static final Filter NULL_FILTER = new NullFilter(FilterPriority.LOWEST);

    private final String defaultFilterStoreConfigurations;
    private final Path cacheDirectory;
    private final String fileSuffix;
    private final DataSource dataSource;
    private final ObjectMapper objectMapper;
    private final KeyWrapper systemKey;
    private final Path tmpDir;
    private final FatalErrorHandler fatalErrorHandler;

    private volatile List<FilterStoreConfiguration> configurations = new ArrayList<>();
    private volatile Cache cache = new Cache(); //NOSONAR: copy-on-write
    private volatile boolean initializedFromDisk = false;

    public FilterManager(@Named("filterStore.default.config") String defaultFilterStoreConfigurations,
                         @Named("filterStore.cache.directory") String cacheDirectory,
                         @Named("filterStore.cache.file.suffix") String fileSuffix,
                         DataSource dataSource,
                         ObjectMapper objectMapper,
                         @Named("systemKey") KeyWrapper systemKey,
                         @Named("tmpDir") String tmpDir) {
        this(defaultFilterStoreConfigurations, cacheDirectory, fileSuffix, dataSource, objectMapper, systemKey, tmpDir, FatalErrorHandler.noOp());
    }

    @Inject
    public FilterManager(@Named("filterStore.default.config") String defaultFilterStoreConfigurations,
                         @Named("filterStore.cache.directory") String cacheDirectory,
                         @Named("filterStore.cache.file.suffix") String fileSuffix,
                         DataSource dataSource,
                         ObjectMapper objectMapper,
                         @Named("systemKey") KeyWrapper systemKey,
                         @Named("tmpDir") String tmpDir,
                         FatalErrorHandler fatalErrorHandler) {
        this.defaultFilterStoreConfigurations = defaultFilterStoreConfigurations;
        this.cacheDirectory = Paths.get(cacheDirectory);
        this.fileSuffix = fileSuffix;
        this.dataSource = dataSource;
        this.objectMapper = objectMapper;
        this.systemKey = systemKey;
        this.tmpDir = Paths.get(tmpDir);
        this.fatalErrorHandler = fatalErrorHandler != null ? fatalErrorHandler : FatalErrorHandler.noOp();
    }

    @SubSystemInit
    public void init() {
        List<FilterStoreConfiguration> loaded = dataSource.getAll(FilterStoreConfiguration.class);
        configurations = loaded != null ? loaded : new ArrayList<>();
        checkAndApplyDefaultConfigurationUpdates();
        load();
    }

    public Filter getFilter(Category category) {
        Cache current = this.cache;
        if (current == null || category == null) {
            return NULL_FILTER;
        }
        return current.filterByCategory.getOrDefault(category, NULL_FILTER);
    }

    public FilterStore getFilterStore(int id) {
        Cache current = this.cache;
        if (current == null) {
            return null;
        }
        return current.storeById.get(id);
    }

    public List<FilterStoreConfiguration> getFilterConfigurations() {
        return configurations;
    }

    public FilterStoreConfiguration getFilterStoreConfigurationById(int id) {
        return configurations.stream()
                .filter(c -> c.getId() != null && id == c.getId())
                .findAny()
                .orElse(null);
    }

    /** Returns the enabled list whose rule made the decision, if known. */
    public String getSourceName(Filter decider) {
        if (decider == null || cache == null || decider.getDefinition() == null) {
            return null;
        }
        for (FilterStoreConfiguration configuration : configurations) {
            FilterStore store = cache.storeById.get(configuration.getId());
            if (configuration.isEnabled() && store != null
                    && store.get(decider.getDefinition()) == decider) {
                return configuration.getName();
            }
        }
        return null;
    }

    public synchronized FilterStoreConfiguration addFilter(FilterStoreConfiguration configuration) {
        int id = dataSource.nextId(FilterStoreConfiguration.class);
        FilterStoreConfiguration addedConfiguration = new FilterStoreConfiguration(id,
                configuration.getName(),
                configuration.getCategory(),
                false,
                configuration.getVersion(),
                configuration.getResources(),
                configuration.getLearningMode(),
                configuration.getFormat(),
                configuration.isLearnForAllDomains(),
                configuration.getRuleFilters(),
                configuration.isEnabled());

        FilterStore store;
        try {
            store = createFilterStoreStrict(addedConfiguration);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to load custom filter " + addedConfiguration.getName(), e);
        }

        List<FilterStoreConfiguration> newConfigurations = new ArrayList<>(configurations);
        newConfigurations.add(addedConfiguration);
        Map<Integer, FilterStore> storeById = new HashMap<>(cache.storeById);
        storeById.put(addedConfiguration.getId(), store);
        updateCache(newConfigurations, c -> storeById.get(c.getId()));

        // make new filter visible (and permanent)
        configurations = newConfigurations;
        dataSource.save(addedConfiguration, addedConfiguration.getId());
        return addedConfiguration;
    }

    /**
     * Updates a filter configuration.
     * <p>
     * !! ONLY SUPPORTS ENABLE/DISABLE CURRENTLY !!
     */
    public synchronized FilterStoreConfiguration updateFilter(FilterStoreConfiguration configuration) {
        int index = indexOfConfiguration(configuration.getId());
        if (index == -1) {
            return null;
        }

        List<FilterStoreConfiguration> updatedConfigurations = new ArrayList<>(configurations);
        FilterStoreConfiguration storedConfiguration = updatedConfigurations.get(index);
        FilterStoreConfiguration updatedConfiguration = new FilterStoreConfiguration(
                storedConfiguration.getId(),
                storedConfiguration.getName(),
                storedConfiguration.getCategory(),
                storedConfiguration.isBuiltin(),
                storedConfiguration.getVersion(),
                storedConfiguration.getResources(),
                storedConfiguration.getLearningMode(),
                storedConfiguration.getFormat(),
                storedConfiguration.isLearnForAllDomains(),
                storedConfiguration.getRuleFilters(),
                configuration.isEnabled());
        updatedConfigurations.set(index, updatedConfiguration);
        updateCache(updatedConfigurations, c -> cache.storeById.get(c.getId()));

        // make update configuration visible
        configurations = updatedConfigurations;
        dataSource.save(updatedConfiguration, updatedConfiguration.getId());
        return updatedConfiguration;
    }

    /** Reparse a custom pattern list before changing its persisted format or active rules. */
    public synchronized boolean changeCustomFilterFormat(int id, FilterDefinitionFormat format) throws IOException {
        int index = indexOfConfiguration(id);
        if (index < 0 || configurations.get(index).isBuiltin()) {
            throw new IOException("custom filter " + id + " does not exist");
        }
        FilterStoreConfiguration previous = configurations.get(index);
        if (previous.getFormat() == format) {
            return false;
        }
        String[] names = previous.getResources();
        List<EblockerResource> resources = filterResources(names);
        if (names == null || names.length == 0 || resources.size() != names.length) {
            throw new IOException("missing source for custom filter " + id);
        }
        if (format == FilterDefinitionFormat.URL) {
            try {
                validateUrlListSyntax(resources);
            } catch (IOException e) {
                throw new IOException("custom filter " + id + " (" + previous.getName() + "): " + e.getMessage(), e);
            }
        }

        List<Filter> filters;
        try {
            filters = filterRules(parseFilterDefinitions(getParser(format), resources), previous.getRuleFilters());
        } catch (RuntimeException e) {
            throw new IOException("cannot parse custom filter " + id + " as " + format, e);
        }
        if (filters.isEmpty()) {
            throw new IOException("custom filter " + id + " has no usable " + format + " rules");
        }

        FilterStore replacement = new FilterStore(createContainer(previous));
        try {
            replacement.update(filters);
        } catch (RuntimeException e) {
            throw new IOException("cannot build custom filter " + id + " as " + format, e);
        }
        FilterStoreConfiguration updated = new FilterStoreConfiguration(id, previous.getName(), previous.getCategory(),
                false, previous.getVersion(), previous.getResources(), previous.getLearningMode(), format,
                previous.isLearnForAllDomains(), previous.getRuleFilters(), previous.isEnabled());
        Path cachePath = getPath(previous);
        Path staged = Files.createTempFile(cacheDirectory, "eblocker-format-", ".tmp");
        Path backup = null;
        boolean replaced = false;
        boolean configurationWriteAttempted = false;
        boolean cacheRollbackFailed = false;
        try {
            try (OutputStream out = Files.newOutputStream(staged)) {
                CryptoService cryptoService = CryptoServiceFactory.getInstance().setKey(systemKey.get()).build();
                JSONCryptoHandler.encrypt(replacement, cryptoService, out);
            }
            if (Files.exists(cachePath)) {
                backup = Files.createTempFile(cacheDirectory, "eblocker-previous-format-", ".tmp");
                Files.copy(cachePath, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(staged, cachePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            replaced = true;
            List<FilterStoreConfiguration> next = new ArrayList<>(configurations);
            next.set(index, updated);
            configurationWriteAttempted = true;
            dataSource.save(updated, id);
            Map<Integer, FilterStore> stores = new HashMap<>(cache.storeById);
            stores.put(id, replacement);
            updateCache(next, c -> stores.get(c.getId()));
            configurations = next;
            return true;
        } catch (IOException | CryptoException | RuntimeException failure) {
            IOException reported = new IOException("failed to change custom filter " + id + " to " + format, failure);
            if (replaced) {
                try {
                    if (backup != null) {
                        Files.move(backup, cachePath, StandardCopyOption.REPLACE_EXISTING);
                        backup = null;
                    } else {
                        Files.deleteIfExists(cachePath);
                    }
                } catch (IOException rollbackFailure) {
                    cacheRollbackFailed = true;
                    reported.addSuppressed(rollbackFailure);
                    log.error("failed to restore cache for custom filter {}; recovery copy at {}", id, backup, rollbackFailure);
                }
            }
            if (configurationWriteAttempted) {
                try {
                    dataSource.save(previous, id);
                } catch (RuntimeException rollbackFailure) {
                    reported.addSuppressed(rollbackFailure);
                }
            }
            throw reported;
        } finally {
            try {
                Files.deleteIfExists(staged);
                if (backup != null && !cacheRollbackFailed) Files.deleteIfExists(backup);
            } catch (IOException cleanupFailure) {
                log.warn("could not remove temporary format-change file for filter {}", id, cleanupFailure);
            }
        }
    }

    public synchronized void removeFilter(int id) {
        int i = indexOfConfiguration(id);
        if (i == -1) {
            return;
        }

        FilterStoreConfiguration configuration = configurations.get(i);
        if (configuration.isBuiltin()) {
            throw new IllegalArgumentException("can not delete builtin filter");
        }

        List<FilterStoreConfiguration> newConfigurations = new ArrayList<>(configurations);
        newConfigurations.remove(i);
        updateCache(newConfigurations, c -> cache.storeById.get(c.getId()));

        // make update visible
        configurations = newConfigurations;
        dataSource.delete(FilterStoreConfiguration.class, id);
    }

    private int indexOfConfiguration(int id) {
        for (int i = 0; i < configurations.size(); ++i) {
            Integer existingId = configurations.get(i).getId();
            if (existingId != null && existingId == id) {
                return i;
            }
        }
        return -1;
    }

    private synchronized void load() {
        updateCache(configurations, this::loadOrCreate);
        this.initializedFromDisk = true;
    }

    private synchronized void updateCache(List<FilterStoreConfiguration> configurations, Function<FilterStoreConfiguration, FilterStore> storeLoader) {
        Cache cache = new Cache();
        Map<Category, List<Filter>> filtersByCategory = new EnumMap<>(Category.class);
        List<Filter> customCspFilters = new ArrayList<>();
        for (FilterStoreConfiguration configuration : configurations) {
            FilterStore filterStore = storeLoader.apply(configuration);
            if (filterStore == null) {
                filterStore = createFilterStore(configuration);
            }
            cache.storeById.put(configuration.getId(), filterStore);
            if (configuration.isEnabled()) {
                if (filterStore.getFilter() != null) {
                    filtersByCategory.computeIfAbsent(configuration.getCategory(), k -> new ArrayList<>()).add(filterStore.getFilter());
                }
                if (!configuration.isBuiltin() && configuration.getCategory() != Category.CONTENT_SECURITY_POLICIES) {
                    for (Filter filter : filterStore.getFilters()) {
                        if (filter instanceof UrlFilter && ((UrlFilter) filter).getContentSecurityPolicies() != null) {
                            customCspFilters.add(filter);
                        }
                    }
                }
            }
        }
        if (!customCspFilters.isEmpty()) {
            filtersByCategory.computeIfAbsent(Category.CONTENT_SECURITY_POLICIES, k -> new ArrayList<>()).addAll(customCspFilters);
        }
        for (Map.Entry<Category, List<Filter>> e : filtersByCategory.entrySet()) {
            if (e.getValue().size() > 1) {
                cache.filterByCategory.put(e.getKey(), new FilterList(e.getValue()));
            } else {
                cache.filterByCategory.put(e.getKey(), e.getValue().get(0));
            }
        }

        // make loaded filter stores atomically available to update threads
        this.cache = cache;
    }

    public synchronized void update() {
        for (FilterStoreConfiguration configuration : configurations) {
            FilterStore filterStore = cache.storeById.get(configuration.getId());
            if (filterStore == null) {
                filterStore = loadOrCreate(configuration);
                cache.storeById.put(configuration.getId(), filterStore);
            }
            try {
                update(filterStore, configuration);
            } catch (Exception e) {
                log.error("Cannot update current filter configuration: {} ({})", configuration.getId(), configuration.getName(), e);
            } catch (Error e) {
                fatalErrorHandler.onFatalError("FilterManager.update-" + configuration.getId(), e);
                throw e;
            }
        }
        updateCache(configurations, c -> cache.storeById.get(c.getId()));
    }

    /** Refresh exactly one custom list, reporting load and cache errors to its update task. */
    public synchronized void refreshCustomFilter(int id) throws IOException {
        FilterStoreConfiguration configuration = getFilterStoreConfigurationById(id);
        if (configuration == null || configuration.isBuiltin()) {
            throw new IOException("custom filter " + id + " does not exist");
        }
        if (cache.storeById.get(id) == null) {
            throw new IOException("filter store " + id + " is unavailable");
        }
        List<EblockerResource> resources = requireResources(configuration);
        List<Filter> filters = filterRules(parseFilterDefinitions(getParser(configuration.getFormat()), resources), configuration.getRuleFilters());
        FilterStore replacement = new FilterStore(createContainer(configuration));
        replacement.update(filters);
        saveStrict(replacement, configuration);
        updateCache(configurations, c -> c.getId() == id ? replacement : cache.storeById.get(c.getId()));
    }

    private synchronized void save() {
        for (FilterStoreConfiguration configuration : configurations) {
            FilterStore filterStore = cache.storeById.get(configuration.getId());
            if (filterStore == null) {
                continue;
            }
            try {
                save(filterStore, configuration);
            } catch (Exception e) {
                log.error("Cannot save current filter configuration: {} ({})", configuration.getId(), configuration.getName(), e);
            } catch (Error e) {
                fatalErrorHandler.onFatalError("FilterManager.save-" + configuration.getId(), e);
                throw e;
            }
        }
    }

    private void checkAndApplyDefaultConfigurationUpdates() {
        Map<Integer, FilterStoreConfiguration> defaultConfigurationsById = loadDefaultConfigurations();

        for (ListIterator<FilterStoreConfiguration> i = configurations.listIterator(); i.hasNext(); ) {
            FilterStoreConfiguration configuration = i.next();
            if (configuration.isBuiltin()) {
                int id = configuration.getId();
                FilterStoreConfiguration defaultConfiguration = defaultConfigurationsById.remove(id);
                if (defaultConfiguration == null) {
                    log.debug("removing obsolete configuration id: {} key: {} name: {}", id, configuration.getId(), configuration.getName());
                    dataSource.delete(FilterStoreConfiguration.class, id);
                    i.remove();
                    deleteCachedStore(configuration);
                } else if (configuration.getVersion() < defaultConfiguration.getVersion()) {
                    log.debug("updating default configuration");
                    dataSource.save(defaultConfiguration, id);
                    i.set(defaultConfiguration);
                    deleteCachedStore(configuration);
                }
            }
        }

        for (FilterStoreConfiguration configuration : defaultConfigurationsById.values()) {
            log.debug("inserting new default configuration id: {} key: {} name: {}", configuration.getId(), configuration.getId(), configuration.getName());
            dataSource.save(configuration, configuration.getId());
            configurations.add(configuration);
        }
    }

    private void deleteCachedStore(FilterStoreConfiguration configuration) {
        try {
            Files.deleteIfExists(getPath(configuration));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete filter store", e);
        }
    }

    private Map<Integer, FilterStoreConfiguration> loadDefaultConfigurations() {
        try (InputStream in = ResourceHandler.getInputStream(new SimpleResource(defaultFilterStoreConfigurations))) {
            List<FilterStoreConfiguration> configurations = objectMapper.readValue(in, new TypeReference<List<FilterStoreConfiguration>>() {
            });
            return configurations.stream().collect(Collectors.toMap(FilterStoreConfiguration::getId, Function.identity()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private FilterStore loadOrCreate(FilterStoreConfiguration configuration) {
        FilterStore filterStore = load(configuration);
        return filterStore != null ? filterStore : createFilterStore(configuration);
    }

    private FilterStore load(FilterStoreConfiguration configuration) {
        Path path = getPath(configuration);
        if (!path.toFile().exists()) {
            return null;
        }
        try (InputStream in = Files.newInputStream(path)) {
            CryptoService cryptoService = CryptoServiceFactory.getInstance().setKey(systemKey.get()).build();
            return JSONCryptoHandler.decrypt(FilterStore.class, cryptoService, in);
        } catch (CryptoException | IOException e) {
            log.error("failed to load {}", configuration.getId(), e);
            return null;
        }
    }

    private void save(FilterStore filterStore, FilterStoreConfiguration configuration) {
        try {
            saveStrict(filterStore, configuration);
        } catch (Exception e) {
            log.error("Failed to save id: {} name: {}", configuration.getId(), configuration.getName(), e);
        }
    }

    private void saveStrict(FilterStore filterStore, FilterStoreConfiguration configuration) throws IOException {
        Path tempFile = Files.createTempFile(tmpDir, "eblocker-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(tempFile)) {
                CryptoService cryptoService = CryptoServiceFactory.getInstance().setKey(systemKey.get()).build();
                JSONCryptoHandler.encrypt(filterStore, cryptoService, out);
            }
            Files.move(tempFile, getPath(configuration), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (CryptoException e) {
            throw new IOException("failed to encrypt filter cache " + configuration.getId(), e);
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    private Path getPath(FilterStoreConfiguration configuration) {
        Integer id = configuration.getId();
        if (id == null) {
            String msg = "Cannot create path in cache directory for FilterStoreConfiguration without ID";
            log.error(msg);
            throw new EblockerException(msg);
        }
        return cacheDirectory.resolve(id + fileSuffix);
    }

    private FilterStore createFilterStore(FilterStoreConfiguration configuration) {
        FilterStore filterStore = new FilterStore(createContainer(configuration));
        update(filterStore, configuration);
        save(filterStore, configuration);
        return filterStore;
    }

    private FilterStore createFilterStoreStrict(FilterStoreConfiguration configuration) throws IOException {
        FilterStore filterStore = new FilterStore(createContainer(configuration));
        List<EblockerResource> resources = requireResources(configuration);
        List<Filter> filters = filterRules(parseFilterDefinitions(getParser(configuration.getFormat()), resources), configuration.getRuleFilters());
        filterStore.update(filters);
        saveStrict(filterStore, configuration);
        return filterStore;
    }

    private List<EblockerResource> requireResources(FilterStoreConfiguration configuration) throws IOException {
        String[] names = configuration.getResources();
        if (names == null || names.length == 0) {
            throw new IOException("filter " + configuration.getId() + " has no resources");
        }
        List<EblockerResource> resources = filterResources(names);
        if (resources.size() != names.length) {
            throw new IOException("filter " + configuration.getId() + " has missing resources");
        }
        return resources;
    }

    private FilterDomainContainer createContainer(FilterStoreConfiguration configuration) {
        FilterDomainContainer container;
        switch (configuration.getLearningMode()) {
            case ASYNCHRONOUS:
                container = new AsynchronousLearningFilter(configuration.isLearnForAllDomains());
                break;
            case SYNCHRONOUS:
                container = new SynchronousLearningFilter(configuration.isLearnForAllDomains());
                break;
            default:
                container = new NotLearningFilter();
        }
        return container;
    }

    private void update(FilterStore filterStore, FilterStoreConfiguration configuration) {
        List<EblockerResource> existingResources = filterResources(configuration.getResources());
        if (existingResources.isEmpty()) {
            log.info("No resources available to update filter {}", configuration.getId());
            return;
        }

        if (!updateNecessary(filterStore.getLastUpdate(), existingResources)) {
            log.info("Newer filter definitions are not yet available for filter {}", configuration.getId());
            return;
        }

        try {
            long start = System.currentTimeMillis();
            FilterParser parser = getParser(configuration.getFormat());
            List<Filter> filters = parseFilterDefinitions(parser, existingResources);
            long splitParse = System.currentTimeMillis();
            filters = filterRules(filters, configuration.getRuleFilters());
            long splitFilter = System.currentTimeMillis();
            filterStore.update(filters);
            long stop = System.currentTimeMillis();
            log.debug("updated filter {} in {}ms (parsing: {}ms, filtering: {}, store: {}ms)", configuration.getId(), stop - start, splitParse - start, splitFilter - splitParse, stop - splitFilter);
        } catch (IOException | RuntimeException e) {
            log.error("failed to update filter {}", configuration.getId(), e);
        } catch (Error e) {
            fatalErrorHandler.onFatalError("FilterManager.updateStore-" + configuration.getId(), e);
            throw e;
        }
    }

    private List<EblockerResource> filterResources(String[] resources) {
        if (resources == null || resources.length == 0) {
            return Collections.emptyList();
        }
        Map<Boolean, List<EblockerResource>> resourceExists = Stream.of(resources)
                .map(SimpleResource::new)
                .collect(Collectors.partitioningBy(ResourceHandler::exists));
        resourceExists.get(false).forEach(resource -> log.error("missing filter resource: {}", resource));
        return resourceExists.get(true);
    }

    private void validateUrlListSyntax(List<EblockerResource> resources) throws IOException {
        for (EblockerResource resource : resources) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    ResourceHandler.getInputStream(resource), StandardCharsets.UTF_8))) {
                String line;
                long lineNumber = 0;
                while ((line = reader.readLine()) != null) {
                    lineNumber++;
                    String value = line.trim();
                    if (value.isEmpty() || value.startsWith("#")) {
                        continue;
                    }
                    if (value.contains("://") && !value.startsWith("http://") && !value.startsWith("https://")) {
                        throw new IOException("URL list contains a non-HTTP URL at line " + lineNumber);
                    }
                    try {
                        URI uri = new URI(value.startsWith("http://") || value.startsWith("https://")
                                ? value : "http://" + value);
                        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) {
                            throw new IOException("URL list contains a non-URL rule at line " + lineNumber);
                        }
                    } catch (URISyntaxException e) {
                        throw new IOException("URL list contains a non-URL rule at line " + lineNumber, e);
                    }
                }
            }
        }
    }

    private List<Filter> filterRules(List<Filter> filters, String[] ruleFilters) {
        if (ruleFilters == null || ruleFilters.length == 0) {
            return filters;
        }
        Predicate<Filter> cspPredicate = fad -> fad instanceof UrlFilter && ((UrlFilter) fad).getContentSecurityPolicies() != null;
        List<Predicate<Filter>> predicates = new ArrayList<>();
        for (String rule : ruleFilters) {
            if ("csp".equals(rule)) {
                predicates.add(cspPredicate);
            } else if ("!csp".equals(rule)) {
                predicates.add(fad -> !cspPredicate.test(fad));
            }
        }

        Predicate<Filter> predicate = predicates.stream().reduce(Predicate::and).orElse(t -> true);
        return filters.stream().filter(predicate).collect(Collectors.toList());
    }

    private boolean updateNecessary(Date lastUpdate, List<EblockerResource> resourcesxs) {
        if (lastUpdate == null) {
            return true;
        }
        return resourcesxs.stream().map(ResourceHandler::getDate).filter(lastUpdate::before).findAny().isPresent();
    }

    private FilterParser getParser(FilterDefinitionFormat format) throws IOException {
        switch (format) {
            case EASYLIST:
                return new FilterParser(EasyListLineParser::new);
            case CSV:
                return new FilterParser(CSVLineParser::new);
            case URL:
                return new FilterParser(UrlLineParser::new);
            default:
                throw new IOException("unknown filter format " + format.name());
        }
    }

    private List<Filter> parseFilterDefinitions(FilterParser parser, List<EblockerResource> resources) throws IOException {
        List<Filter> filters = new ArrayList<>();
        for (EblockerResource resource : resources) {
            try (InputStream inputStream = ResourceHandler.getInputStream(resource)) {
                filters.addAll(parser.parse(inputStream));
            }
        }
        return filters;
    }

    public Runnable getFilterStoreUpdater() {
        return () -> {
            try {
                if (!initializedFromDisk) {
                    log.info("Loading filter stores from disk...");
                    load();
                } else {
                    log.info("Saving current filter configuration to disk ...");
                    save();
                    log.info("... saving done.");
                }
                log.info("Updating current filter configuration from provided filter lists ...");
                update();
                log.info("... updating done.");
            } catch (RuntimeException e) {
                log.error("Filter store updater failed", e);
            } catch (Error e) {
                fatalErrorHandler.onFatalError("FilterManager.filterStoreUpdater", e);
                throw e;
            }
        };
    }

    public Runnable getAsynchronousLearnersUpdater() {
        return () -> {
            Cache currentCache = this.cache;
            List<FilterStoreConfiguration> currentConfigs = this.configurations;
            if (currentCache == null || currentConfigs == null) {
                return;
            }
            for (FilterStoreConfiguration configuration : currentConfigs) {
                if (FilterLearningMode.ASYNCHRONOUS != configuration.getLearningMode()) {
                    continue;
                }
                FilterStore store = currentCache.storeById.get(configuration.getId());
                if (store == null) {
                    continue;
                }
                FilterDomainContainer filter = store.getFilter();
                if (!(filter instanceof Runnable)) {
                    continue;
                }
                try {
                    ((Runnable) filter).run();
                } catch (RuntimeException e) {
                    log.error("Asynchronous learner update failed for filter {} ({})", configuration.getId(), configuration.getName(), e);
                } catch (Error e) {
                    fatalErrorHandler.onFatalError("FilterManager.asyncLearner-" + configuration.getId(), e);
                    throw e;
                }
            }
        };
    }

    private static class Cache {
        Map<Integer, FilterStore> storeById = new HashMap<>();
        Map<Category, Filter> filterByCategory = new EnumMap<>(Category.class);
    }
}
