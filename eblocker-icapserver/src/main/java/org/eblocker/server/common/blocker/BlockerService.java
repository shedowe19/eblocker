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

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Class for managing user-defined blockers. It also enables/disables built-in blockers.
 *
 * User-defined blockers are stored as {@link ExternalDefinition} objects.
 */
@Singleton
@SubSystemService(SubSystem.SERVICES)
public class BlockerService {

    private static final Logger log = LoggerFactory.getLogger(BlockerService.class);

    private final Path localStoragePath;
    private final BlockerIdTypeIdCache idCache;
    private final DataSource dataSource;
    private final DomainBlockerService domainBlockerService;
    private final PatternBlockerService patternBlockerService;
    private final ScheduledExecutorService executorService;
    private final UpdateTaskFactory updateTaskFactory;

    @Inject
    public BlockerService(@Named("blocker.localStorage.path") String localStoragePath,
                          BlockerIdTypeIdCache idCache,
                          DataSource dataSource,
                          DomainBlockerService domainBlockerService,
                          PatternBlockerService patternBlockerService,
                          @Named("lowPrioScheduledExecutor") ScheduledExecutorService executorService,
                          UpdateTaskFactory updateTaskFactory) {
        this.localStoragePath = Paths.get(localStoragePath);
        this.idCache = idCache;
        this.dataSource = dataSource;
        this.domainBlockerService = domainBlockerService;
        this.patternBlockerService = patternBlockerService;
        this.executorService = executorService;
        this.updateTaskFactory = updateTaskFactory;
    }

    @SubSystemInit
    public void init() {
        List<ExternalDefinition> definitions = dataSource.getAll(ExternalDefinition.class);
        List<Integer> updateDelayed = new ArrayList<>();
        for (ExternalDefinition definition : definitions) {
            if (definition.getUpdateStatus() == UpdateStatus.INITIAL_UPDATE_DELAYED) {
                log.info("resuming update: {}", definition.getId());
                updateDelayed.add(definition.getId());
            } else if (definition.getUpdateStatus() == UpdateStatus.INITIAL_UPDATE) {
                log.warn("interrupted update: {}", definition.getId());
                definition.setUpdateStatus(UpdateStatus.INITIAL_UPDATE_FAILED);
                definition.setUpdateError("initial update interrupted");
                dataSource.save(definition, definition.getId());
            } else if (definition.getUpdateStatus() == UpdateStatus.UPDATE) {
                log.warn("interrupted update: {}", definition.getId());
                definition.setUpdateStatus(UpdateStatus.UPDATE_FAILED);
                definition.setUpdateError("update interrupted");
                dataSource.save(definition, definition.getId());
            } else if (definition.getUpdateStatus() == UpdateStatus.READY
                    && definition.getType() == Type.PATTERN
                    && definition.getFormat() == Format.EASYLIST
                    && definition.getUrl() != null
                    && definition.getFile() != null
                    && hasUnexpandedInclude(Paths.get(definition.getFile()))) {
                log.info("scheduling !#include expansion update for pattern list {} ({})", definition.getId(), definition.getName());
                updateDelayed.add(definition.getId());
            }
        }
        if (updateDelayed.size() > 0) {
            List<UpdateTask> updateTasks = updateDelayed.stream()
                    .map(id -> updateTaskFactory.create(id))
                    .collect(Collectors.toList());
            executorService.submit(() -> {
                updateTasks.forEach(UpdateTask::run);
            });
        }
    }

    private static boolean hasUnexpandedInclude(Path file) {
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try (java.io.BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("!#include ") || line.startsWith("!#include\t")) {
                    return true;
                }
            }
        } catch (IOException e) {
            log.debug("Could not inspect {} for !#include directives", file, e);
        }
        return false;
    }

    /**
     * Returns all Blockers.
     *
     * A side effect of this method is that the shared BlockerIdTypeIdCache is filled,
     * so blocker IDs can be resolved back to TypeIds.
     * @return list of blockers
     */
    public List<Blocker> getBlockers() {
        return getBlockers(true);
    }

    /**
     * Returns all Blockers, optionally omitting the content of user-defined lists.
     * Omitting content avoids reading and serializing potentially large filter files
     * for status polling requests.
     */
    public List<Blocker> getBlockers(boolean includeContent) {
        List<ExternalDefinition> definitions = dataSource.getAll(ExternalDefinition.class);
        Map<TypeId, ExternalDefinition> definitionByTypeId = definitions.stream()
                .filter(definition -> definition.getReferenceId() != null)
                .collect(Collectors.toMap(definition -> new TypeId(definition.getType(), definition.getReferenceId()), Function.identity()));

        List<Blocker> blockers = new ArrayList<>();
        blockers.addAll(getPendingFilters(definitions, includeContent));
        definitions.stream()
                .filter(definition -> definition.getType() == Type.CONTENT && definition.getReferenceId() != null)
                .map(definition -> BlockerUtils.mapDefinition(definition, null, definition.isEnabled(), includeContent))
                .forEach(blockers::add);
        blockers.addAll(domainBlockerService.getDomainFilters(definitionByTypeId, includeContent));
        blockers.addAll(patternBlockerService.getPatternFilters(definitionByTypeId));
        blockers.add(patternBlockerService.getMalwareUrlFilter());
        blockers.add(patternBlockerService.getContentFilter());
        return blockers;
    }

    /**
     * Resolves the Blocker API id exposed by {@link #getBlockers()} for an
     * underlying filter-list reference: {@code Type.DOMAIN} + domain filter
     * metadata id, {@code Type.PATTERN} + {@code FilterStoreConfiguration} id,
     * {@code Type.CONTENT} definitions/built-in, or the built-in
     * {@code Type.MALWARE_URL} filter reference.
     *
     * <p>ExternalDefinition-backed domain, pattern and content lists resolve to
     * the definition id; built-in lists resolve to the process-local
     * {@link BlockerIdTypeIdCache} pseudo id exactly as {@link #getBlockers()}
     * assigns it. {@code MALWARE_URL} only exposes the built-in reference, so
     * stray malware definitions never produce a dangling Blocker API id. Unknown
     * or unexposed lists return {@code null}.</p>
     */
    public Integer resolveBlockerId(TypeId typeId) {
        return resolveBlockerId(typeId, getDefinitionsByTypeId());
    }

    /**
     * Returns a lookup function backed by a single ExternalDefinition snapshot,
     * so callers resolving many list references avoid rescanning definitions per
     * item. The id cache mapping stays stable within the process.
     */
    public Function<TypeId, Integer> blockerIdLookup() {
        Map<TypeId, ExternalDefinition> definitionsByTypeId = getDefinitionsByTypeId();
        return typeId -> resolveBlockerId(typeId, definitionsByTypeId);
    }

    private Map<TypeId, ExternalDefinition> getDefinitionsByTypeId() {
        Map<TypeId, ExternalDefinition> definitionsByTypeId = new HashMap<>();
        List<ExternalDefinition> definitions = dataSource.getAll(ExternalDefinition.class);
        if (definitions != null) {
            for (ExternalDefinition definition : definitions) {
                if (definition == null || definition.getType() == null || definition.getReferenceId() == null) {
                    continue;
                }
                definitionsByTypeId.putIfAbsent(
                        new TypeId(definition.getType(), definition.getReferenceId()), definition);
            }
        }
        return definitionsByTypeId;
    }

    private Integer resolveBlockerId(TypeId typeId, Map<TypeId, ExternalDefinition> definitionsByTypeId) {
        if (typeId == null || typeId.getType() == null) {
            return null;
        }
        Type type = typeId.getType();
        int referenceId = typeId.getId();
        switch (type) {
            case DOMAIN:
                if (!domainBlockerService.hasDomainFilter(referenceId)) {
                    return null;
                }
                ExternalDefinition domainDefinition = definitionsByTypeId.get(typeId);
                if (domainDefinition != null) {
                    return domainDefinition.getId();
                }
                return domainBlockerService.isBlockerMappable(referenceId) ? idCache.getId(typeId) : null;
            case PATTERN:
                if (!patternBlockerService.hasPatternFilter(referenceId)) {
                    return null;
                }
                ExternalDefinition patternDefinition = definitionsByTypeId.get(typeId);
                if (patternDefinition != null) {
                    return patternDefinition.getId();
                }
                return patternBlockerService.isBlockerMappable(referenceId) ? idCache.getId(typeId) : null;
            case MALWARE_URL:
                return referenceId == 0 ? idCache.getId(typeId) : null;
            case CONTENT:
                ExternalDefinition definition = definitionsByTypeId.get(typeId);
                if (definition != null) {
                    return definition.getId();
                }
                return referenceId == 0 ? idCache.getId(typeId) : null;
            default:
                return null;
        }
    }

    /**
     * Create new Blocker in asynchronous mode.
     * Filter processing (including downloading) is done in the background
     * via an UpdateTask.
     */
    public Blocker createBlocker(Blocker blocker) {
        return createBlocker(blocker, false);
    }

    /**
     * Create new Blocker in synchronous mode.
     * Filter processing is done immediately.
     *
     * If the blocker has a URL, an empty list is processed
     * and the download is delayed until the next restart,
     * because downloading large lists with millions of domains
     * and creating the filters could take a few minutes.
     */
    public Blocker createBlockerSynchronously(Blocker blocker) {
        return createBlocker(blocker, true);
    }

    private Blocker createBlocker(Blocker blocker, boolean synchronously) {
        validateParentalControlNameUnique(blocker.getName(), blocker.getCategory(), blocker.getFilterType(), null);
        int id = dataSource.nextId(ExternalDefinition.class);

        UpdateStatus updateStatus = UpdateStatus.NEW;
        String error = null;
        Path path = localStoragePath.resolve(id + ":" + blocker.getType());
        String blockerContent = blocker.getContent();
        String blockerUrl = blocker.getUrl();
        if (synchronously && blockerUrl != null) {
            // Delay download until next restart. Set empty list for now.
            blockerContent = "";
            blockerUrl = null;
        }
        if (blockerContent != null) {
            try {
                Files.write(path, blockerContent.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                log.error("Failed to write blocker {} content", id, e);
                error = e.getMessage();
                updateStatus = UpdateStatus.INITIAL_UPDATE_FAILED;
            }
        }

        ExternalDefinition definition = new ExternalDefinition(id,
                BlockerUtils.firstValue(blocker.getName()),
                BlockerUtils.firstValue(blocker.getDescription()),
                blocker.getCategory(),
                blocker.getCategory() == Category.CONTENT ? Type.CONTENT : BlockerUtils.mapBlockerType(blocker.getType()),
                null,
                blocker.getFormat(),
                blockerUrl,
                blocker.getUpdateInterval(),
                updateStatus,
                error,
                path.toString(),
                true,
                blocker.getFilterType());
        dataSource.save(definition, id);

        UpdateTask updateTask = updateTaskFactory.create(id);
        if (synchronously) {
            updateTask.run();
            // Prepare for download after next restart
            if (blocker.getUrl() != null) {
                // Reload definition to preserve the referenceId:
                definition = dataSource.get(ExternalDefinition.class, id);
                definition.setUrl(blocker.getUrl());
                definition.setUpdateStatus(UpdateStatus.INITIAL_UPDATE_DELAYED);
                dataSource.save(definition, id);
            }
        } else {
            executorService.submit(updateTask);
        }
        return BlockerUtils.mapDefinition(definition, null, true);
    }

    public Blocker updateBlocker(Blocker blocker) {
        ExternalDefinition definition = dataSource.get(ExternalDefinition.class, blocker.getId());
        if (definition == null) {
            TypeId typeId = idCache.getTypeId(blocker.getId());
            if (typeId == null) {
                return null;
            }

            switch (typeId.getType()) {
                case DOMAIN:
                    return domainBlockerService.enableDomainFilter(typeId.getId(), null, blocker.isEnabled());
                case PATTERN:
                    return patternBlockerService.enablePatternFilter(typeId.getId(), null, blocker.isEnabled());
                case MALWARE_URL:
                    return patternBlockerService.enableMalwareUrlFilter(blocker.isEnabled());
                case CONTENT:
                    return patternBlockerService.enableContentFilter(blocker.isEnabled());
                default:
                    throw new IllegalArgumentException("unknown type " + typeId.getType());
            }
        }

        Type expectedType = blocker.getCategory() == Category.CONTENT ? Type.CONTENT : BlockerUtils.mapBlockerType(blocker.getType());
        if (expectedType != definition.getType()) {
            throw new UnsupportedOperationException("can not change blocker type");
        }

        if (blocker.getCategory() != definition.getCategory()) {
            throw new UnsupportedOperationException("can not change blocker category");
        }

        if (blocker.getName() != null) {
            validateParentalControlNameUnique(blocker.getName(), definition.getCategory(), definition.getFilterType(), definition.getId());
        }

        Format format = blocker.getFormat();
        String url = blocker.getUrl();
        String name = BlockerUtils.firstValue(blocker.getName());
        String description = BlockerUtils.firstValue(blocker.getDescription());
        boolean needsUpdate = format != definition.getFormat() || blocker.getContent() != null || !Objects.equals(url, definition.getUrl());

        if (blocker.getContent() != null && url == null) {
            // Validate inline content on a staged copy before replacing the installed list.
            // Otherwise a rejected edit would overwrite the previous list and lose it.
            ExternalDefinition candidate = new ExternalDefinition(definition.getId(), name, description,
                    definition.getCategory(), definition.getType(), definition.getReferenceId(), format, null,
                    blocker.getUpdateInterval(), UpdateStatus.UPDATE, null, definition.getFile(),
                    blocker.isEnabled(), definition.getFilterType());
            replaceInlineContent(candidate, blocker.getContent());
        }

        definition.setName(name);
        definition.setDescription(description);
        definition.setFormat(format);
        definition.setUrl(url);
        definition.setUpdateInterval(blocker.getUpdateInterval());
        definition.setEnabled(blocker.isEnabled());

        if (blocker.getContent() != null && url != null) {
            try {
                Files.write(Paths.get(definition.getFile()), blocker.getContent().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                log.error("Failed to write blocker {} content", definition.getId(), e);
                definition.setUpdateStatus(UpdateStatus.INITIAL_UPDATE_FAILED);
                definition.setUpdateError(e.getMessage());
                needsUpdate = false;
            }
        }

        if (needsUpdate) {
            definition.setUpdateStatus(UpdateStatus.INITIAL_UPDATE); // TODO: not quite right, it is not already updating
            definition.setUpdateError(null);
        }
        dataSource.save(definition, definition.getId());

        if (needsUpdate) {
            executorService.submit(updateTaskFactory.create(definition.getId()));
        }

        if (definition.getReferenceId() == null) {
            return BlockerUtils.mapDefinition(definition, null, definition.isEnabled());
        }

        if (definition.getType() == Type.DOMAIN) {
            return domainBlockerService.enableDomainFilter(definition.getReferenceId(), definition, definition.isEnabled());
        }
        if (definition.getType() == Type.CONTENT) {
            if (!needsUpdate) patternBlockerService.refreshContentFilter();
            return BlockerUtils.mapDefinition(definition, null, definition.isEnabled());
        }

        return patternBlockerService.enablePatternFilter(definition.getReferenceId(), definition, definition.isEnabled());
    }

    private void replaceInlineContent(ExternalDefinition candidate, String content) {
        Path target = Paths.get(candidate.getFile());
        Path staged = null;
        try {
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            staged = Files.createTempFile(parent, "eblocker-inline-", ".tmp");
            Files.writeString(staged, content, StandardCharsets.UTF_8);
            new BlockerListValidator().validate(candidate, staged);
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            staged = null;
        } catch (IOException | RuntimeException e) {
            throw new BadRequestException("Invalid list content: " + e.getMessage(), e);
        } finally {
            if (staged != null) {
                try {
                    Files.deleteIfExists(staged);
                } catch (IOException e) {
                    log.warn("Could not remove staged inline list {}", staged, e);
                }
            }
        }
    }

    private void validateParentalControlNameUnique(Map<String, String> name, Category category, String filterType, Integer excludeId) {
        if (category != Category.PARENTAL_CONTROL || name == null) {
            return;
        }
        Set<String> normalizedNames = name.values().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (normalizedNames.isEmpty()) {
            return;
        }
        String effectiveFilterType = filterType != null ? filterType : "blacklist";
        boolean duplicate = getBlockers(false).stream()
                .filter(existing -> existing.getCategory() == Category.PARENTAL_CONTROL)
                .filter(existing -> effectiveFilterType.equals(existing.getFilterType() != null ? existing.getFilterType() : "blacklist"))
                .filter(existing -> excludeId == null || !excludeId.equals(existing.getId()))
                .flatMap(existing -> existing.getName() == null ? Stream.empty() : existing.getName().values().stream())
                .filter(Objects::nonNull)
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .anyMatch(normalizedNames::contains);
        if (duplicate) {
            throw new ConflictException("Name of filter list must be unique");
        }
    }

    public void deleteBlocker(int id) {
        ExternalDefinition definition = dataSource.get(ExternalDefinition.class, id);
        if (definition == null) {
            return;
        }

        // First delete the actual filter and afterwards the definition.
        // This at least ensures users see the deletion has no effect and the
        // filter does not stay activated unseen.
        if (definition.getReferenceId() != null) {
            if (definition.getType() == Type.DOMAIN) {
                domainBlockerService.deleteFilter(definition.getReferenceId());
            } else if (definition.getType() != Type.CONTENT) {
                patternBlockerService.deleteFilter(definition.getReferenceId());
            }
        }

        dataSource.delete(ExternalDefinition.class, id);
        if (definition.getType() == Type.CONTENT) patternBlockerService.refreshContentFilter();
        try {
            Files.deleteIfExists(Paths.get(definition.getFile()));
        } catch (IOException e) {
            log.warn("failed to delete filter {} source: {}", definition.getId(), definition.getFile(), e);
        }
    }

    public void update() {
        // tasks are not scheduled individually to avoid blocking the scheduler for other tasks
        List<UpdateTask> tasks = dataSource.getAll(ExternalDefinition.class)
                .stream()
                .filter(definition -> definition.getReferenceId() != null)
                .filter(definition -> definition.getUpdateInterval() == UpdateInterval.DAILY)
                .filter(definition -> definition.getUpdateStatus() == UpdateStatus.READY || definition.getUpdateStatus() == UpdateStatus.UPDATE_FAILED)
                .map(ExternalDefinition::getId)
                .map(updateTaskFactory::create)
                .collect(Collectors.toList());

        long start = System.currentTimeMillis();
        log.info("Updating {} custom blockers", tasks.size());
        for (UpdateTask task : tasks) {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.error("Scheduled blocker update task failed", e);
            } catch (Error e) {
                log.error("Fatal error in scheduled blocker update task", e);
                throw e;
            }
        }
        long elapsed = System.currentTimeMillis() - start;
        log.info("Updating {} blockers finished in {}ms", tasks.size(), elapsed);
    }

    private List<Blocker> getPendingFilters(List<ExternalDefinition> externalDefinitions, boolean includeContent) {
        return externalDefinitions.stream()
                .filter(definition -> definition.getReferenceId() == null)
                .map(definition -> BlockerUtils.mapDefinition(definition, null, true, includeContent))
                .collect(Collectors.toList());
    }


}
