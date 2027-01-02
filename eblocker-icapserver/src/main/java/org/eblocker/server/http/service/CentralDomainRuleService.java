package org.eblocker.server.http.service;

import com.google.common.net.InetAddresses;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.model.CentralDomainRuleUndoResponse;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.model.CentralDomainRulesConfig;
import org.eblocker.server.http.model.CustomDomainFilterConfig;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.IDN;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * Stores administrator-defined central domain rules and resolves them for devices.
 *
 * <p>Central rules are evaluated outside the PRO-gated ad/tracker list branch and take precedence
 * over local custom allow/block lists (including local lists of a device's operating user and
 * user-list scoped rules that cover several devices). Malware and parental-control filtering stay
 * active and are not bypassed by a central allow rule.</p>
 */
@Singleton
public class CentralDomainRuleService {
    private static final Logger log = LoggerFactory.getLogger(CentralDomainRuleService.class);
    private static final Pattern LABEL_PATTERN = Pattern.compile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final Pattern SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*://.*");

    private final DataSource dataSource;
    private final DeviceService deviceService;
    private final UserService userService;
    private final CustomDomainFilterConfigService customDomainFilterConfigService;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private volatile CentralDomainRulesConfig config;
    private final Object lookupLock = new Object();

    public record ResolvedRule(String domain, CentralDomainRule.Action action, boolean includeSubdomains,
                               Integer id, CentralDomainRule.Scope scope) {
        public ResolvedRule(String domain, CentralDomainRule.Action action, boolean includeSubdomains) {
            this(domain, action, includeSubdomains, null, null);
        }
    }

    public record LocalAllowMatch(String domain, Integer userId, String userName, Integer whitelistId,
                                  List<String> deviceIds) {
    }

    /**
     * Finds local (user-scoped) custom allowlist entries that cover the given
     * host for the supplied devices. Used read-only for suggestions metadata.
     */
    public List<LocalAllowMatch> findLocalAllows(String host, Collection<String> deviceIds) {
        String normalizedHost = normalizeMatchDomain(host);
        if (normalizedHost == null) {
            return Collections.emptyList();
        }
        Map<Integer, List<String>> devicesByOperatingUser = new LinkedHashMap<>();
        if (deviceIds != null) {
            for (String deviceId : deviceIds) {
                Device device = findDevice(deviceId);
                if (device == null) {
                    continue;
                }
                Integer operatingUser = device.getOperatingUser();
                if (operatingUser == null || operatingUser <= 0) {
                    continue;
                }
                devicesByOperatingUser.computeIfAbsent(operatingUser, key -> new ArrayList<>()).add(device.getId());
            }
        }
        List<LocalAllowMatch> matches = new ArrayList<>();
        for (Map.Entry<Integer, List<String>> entry : devicesByOperatingUser.entrySet()) {
            int localUserId = entry.getKey();
            CustomDomainFilterConfig localConfig;
            try {
                localConfig = customDomainFilterConfigService.getCustomDomainFilterConfig(localUserId);
            } catch (RuntimeException e) {
                log.warn("Failed to read local domain filter for user {}", localUserId, e);
                continue;
            }
            if (localConfig == null || localConfig.getWhitelistedDomains() == null) {
                continue;
            }
            for (String rawEntry : localConfig.getWhitelistedDomains()) {
                String normalizedEntry = localNormalize(rawEntry);
                if (normalizedEntry == null) {
                    continue;
                }
                if (domainsOverlap(normalizedHost, false, normalizedEntry, true)) {
                    UserModule localUser = userService.getUserById(localUserId);
                    String userName = localUser != null
                            ? (localUser.getName() != null ? localUser.getName() : localUser.getNameKey())
                            : null;
                    Integer whitelistId = localUser != null ? localUser.getCustomWhitelistId() : null;
                    matches.add(new LocalAllowMatch(normalizedEntry, localUserId, userName, whitelistId,
                            new ArrayList<>(entry.getValue())));
                    break;
                }
            }
        }
        return matches;
    }

    @Inject
    public CentralDomainRuleService(DataSource dataSource,
                                    DeviceService deviceService,
                                    UserService userService,
                                    CustomDomainFilterConfigService customDomainFilterConfigService) {
        this.dataSource = dataSource;
        this.deviceService = deviceService;
        this.userService = userService;
        this.customDomainFilterConfigService = customDomainFilterConfigService;
    }

    public void addListener(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    private CentralDomainRulesConfig currentConfig() {
        CentralDomainRulesConfig local = config;
        if (local != null) {
            return local;
        }
        synchronized (lookupLock) {
            if (config == null) {
                CentralDomainRulesConfig loaded;
                try {
                    loaded = dataSource.get(CentralDomainRulesConfig.class);
                } catch (RuntimeException e) {
                    log.error("Failed to load central domain rules", e);
                    loaded = null;
                }
                config = loaded != null ? normalizeLoaded(loaded) : new CentralDomainRulesConfig();
            }
            return config;
        }
    }

    private CentralDomainRulesConfig normalizeLoaded(CentralDomainRulesConfig loaded) {
        int maxId = 0;
        for (CentralDomainRule rule : loaded.getRules()) {
            if (rule != null && rule.getId() != null) {
                maxId = Math.max(maxId, rule.getId());
            }
        }
        if (loaded.getNextRuleId() <= maxId) {
            loaded.setNextRuleId(maxId + 1);
        }
        return loaded;
    }

    private void saveAndPublish(CentralDomainRulesConfig updated) {
        CentralDomainRulesConfig saved = dataSource.save(updated);
        config = saved != null ? saved : updated;
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                log.warn("Central domain rule listener failed", e);
            }
        }
    }

    public static String normalizeDomain(String input) {
        if (input == null) {
            throw new BadRequestException("DOMAIN_REQUIRED");
        }
        String value = input.trim();
        if (value.isEmpty()) {
            throw new BadRequestException("DOMAIN_REQUIRED");
        }
        if (value.chars().anyMatch(Character::isWhitespace)) {
            throw new BadRequestException("INVALID_DOMAIN");
        }
        if (SCHEME_PATTERN.matcher(value).matches()) {
            try {
                URI uri = URI.create(value);
                value = uri.getHost();
                if (value == null) {
                    String authority = uri.getRawAuthority();
                    if (authority != null) {
                        int at = authority.lastIndexOf('@');
                        if (at >= 0) {
                            authority = authority.substring(at + 1);
                        }
                        if (authority.indexOf(':') >= 0 && !authority.startsWith("[")) {
                            authority = authority.substring(0, authority.indexOf(':'));
                        }
                        value = authority;
                    }
                }
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("INVALID_DOMAIN");
            }
            if (value == null || value.isEmpty()) {
                throw new BadRequestException("INVALID_DOMAIN");
            }
        }
        if (value.indexOf('/') >= 0 || value.indexOf('?') >= 0 || value.indexOf('#') >= 0
                || value.indexOf('@') >= 0 || value.indexOf(':') >= 0
                || value.indexOf('*') >= 0) {
            throw new BadRequestException("INVALID_DOMAIN");
        }
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.isEmpty() || value.startsWith(".") || value.contains("..")) {
            throw new BadRequestException("INVALID_DOMAIN");
        }
        String ascii;
        try {
            ascii = IDN.toASCII(value, IDN.ALLOW_UNASSIGNED);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("INVALID_DOMAIN");
        }
        String normalized = ascii.toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 253) {
            throw new BadRequestException("INVALID_DOMAIN");
        }
        if (InetAddresses.isInetAddress(normalized)) {
            throw new BadRequestException("INVALID_DOMAIN");
        }
        String[] labels = normalized.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63 || !LABEL_PATTERN.matcher(label).matches()) {
                throw new BadRequestException("INVALID_DOMAIN");
            }
        }
        return normalized;
    }

    private static String normalizeMatchDomain(String domain) {
        if (domain == null) {
            return null;
        }
        String value = domain.trim();
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.isEmpty()) {
            return null;
        }
        try {
            return value.toLowerCase(Locale.ROOT);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<Device> allDevices() {
        Collection<Device> devices = deviceService.getDevices(false);
        if (devices == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(devices);
    }

    private Device findDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return null;
        }
        Device device = deviceService.getDeviceById(deviceId);
        if (device != null) {
            return device;
        }
        for (Device candidate : allDevices()) {
            if (Objects.equals(candidate.getId(), deviceId)) {
                return candidate;
            }
        }
        return null;
    }

    private List<CentralDomainRulePreview.AffectedDevice> resolveAffectedDevices(CentralDomainRule rule) {
        if (rule == null || rule.getScope() == null) {
            return Collections.emptyList();
        }
        List<CentralDomainRulePreview.AffectedDevice> affected = new ArrayList<>();
        if (rule.getScope() == CentralDomainRule.Scope.DEVICE) {
            Device device = findDevice(rule.getDeviceId());
            if (device != null) {
                affected.add(toAffectedDevice(device, Collections.singletonList("DEVICE")));
            }
            return affected;
        }
        Integer userId = rule.getUserId();
        if (userId == null) {
            return Collections.emptyList();
        }
        for (Device device : allDevices()) {
            List<String> matchedBy = new ArrayList<>();
            if (Objects.equals(device.getOperatingUser(), userId)) {
                matchedBy.add("OPERATING_USER");
            }
            if (Objects.equals(device.getAssignedUser(), userId)) {
                matchedBy.add("ASSIGNED_USER");
            }
            if (!matchedBy.isEmpty()) {
                affected.add(toAffectedDevice(device, matchedBy));
            }
        }
        affected.sort(deviceComparator());
        return affected;
    }

    private Comparator<CentralDomainRulePreview.AffectedDevice> deviceComparator() {
        return Comparator
                .comparing((CentralDomainRulePreview.AffectedDevice d) -> d.getName() != null ? d.getName() : "", String.CASE_INSENSITIVE_ORDER)
                .thenComparing(d -> d.getId() != null ? d.getId() : "");
    }

    private CentralDomainRulePreview.AffectedDevice toAffectedDevice(Device device, List<String> matchedBy) {
        CentralDomainRulePreview.AffectedDevice result = new CentralDomainRulePreview.AffectedDevice();
        result.setId(device.getId());
        result.setName(device.getName());
        result.setAssignedUser(device.getAssignedUser());
        result.setOperatingUser(device.getOperatingUser());
        result.setEnabled(device.isEnabled());
        result.setPaused(device.isPaused());
        result.setFilterMode(device.getFilterMode() != null ? device.getFilterMode().name() : null);
        result.setFilterAdsEnabled(device.isFilterAdsEnabled());
        result.setFilterTrackersEnabled(device.isFilterTrackersEnabled());
        result.setMalwareFilterEnabled(device.isMalwareFilterEnabled());
        result.setSslEnabled(device.isSslEnabled());
        result.setMatchedBy(matchedBy);
        return result;
    }

    private Set<String> affectedDeviceIds(CentralDomainRule rule) {
        Set<String> ids = new LinkedHashSet<>();
        for (CentralDomainRulePreview.AffectedDevice device : resolveAffectedDevices(rule)) {
            if (device.getId() != null) {
                ids.add(device.getId());
            }
        }
        return ids;
    }

    private static boolean isSubdomainOf(String domain, String parent) {
        return domain.length() > parent.length()
                && domain.endsWith(parent)
                && domain.charAt(domain.length() - parent.length() - 1) == '.';
    }

    private static boolean domainsOverlap(String domainA, boolean includeSubdomainsA, String domainB, boolean includeSubdomainsB) {
        if (domainA == null || domainB == null) {
            return false;
        }
        if (domainA.equals(domainB)) {
            return true;
        }
        if (includeSubdomainsA && isSubdomainOf(domainB, domainA)) {
            return true;
        }
        return includeSubdomainsB && isSubdomainOf(domainA, domainB);
    }

    private static boolean sameTarget(CentralDomainRule rule, CentralDomainRule.Scope scope, String deviceId, Integer userId) {
        if (rule.getScope() != scope) {
            return false;
        }
        if (scope == CentralDomainRule.Scope.DEVICE) {
            return Objects.equals(rule.getDeviceId(), deviceId);
        }
        return Objects.equals(rule.getUserId(), userId);
    }

    private static String localNormalize(String entry) {
        if (entry == null) {
            return null;
        }
        String value = entry.trim();
        while (value.startsWith(".")) {
            value = value.substring(1);
        }
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.isEmpty() ? null : value.toLowerCase(Locale.ROOT);
    }

    private CentralDomainRulePreview buildPreview(String domain,
                                                  CentralDomainRule.Action action,
                                                  boolean includeSubdomains,
                                                  CentralDomainRule.Scope scope,
                                                  String deviceId,
                                                  Integer userId,
                                                  Integer excludeRuleId) {
        CentralDomainRulePreview preview = new CentralDomainRulePreview();
        preview.setDomain(domain);
        preview.setAction(action);
        preview.setIncludeSubdomains(includeSubdomains);
        preview.setScope(scope);
        preview.setDeviceId(scope == CentralDomainRule.Scope.DEVICE ? deviceId : null);
        preview.setUserId(scope == CentralDomainRule.Scope.USER ? userId : null);

        CentralDomainRule candidate = new CentralDomainRule(null, domain, action, includeSubdomains, scope,
                scope == CentralDomainRule.Scope.DEVICE ? deviceId : null,
                scope == CentralDomainRule.Scope.USER ? userId : null, null);
        List<CentralDomainRulePreview.AffectedDevice> affected = resolveAffectedDevices(candidate);
        if (affected.isEmpty()) {
            if (scope == CentralDomainRule.Scope.DEVICE) {
                throw new BadRequestException("DEVICE_NOT_FOUND");
            }
            throw new BadRequestException("NO_DEVICES_FOR_USER");
        }
        preview.setAffectedDevices(affected);
        Set<String> newDeviceIds = new LinkedHashSet<>();
        for (CentralDomainRulePreview.AffectedDevice device : affected) {
            if (device.getId() != null) {
                newDeviceIds.add(device.getId());
            }
        }

        List<CentralDomainRulePreview.Conflict> conflicts = new ArrayList<>();
        CentralDomainRulesConfig snapshot = currentConfig();
        for (CentralDomainRule existing : snapshot.getRules()) {
            if (existing == null || Objects.equals(existing.getId(), excludeRuleId)) {
                continue;
            }
            if (!domainsOverlap(domain, includeSubdomains, existing.getDomain(), existing.isIncludeSubdomains())) {
                continue;
            }
            Set<String> overlappingDevices = new LinkedHashSet<>(affectedDeviceIds(existing));
            overlappingDevices.retainAll(newDeviceIds);
            if (overlappingDevices.isEmpty()) {
                continue;
            }
            if (existing.getAction() == action) {
                boolean duplicate = Objects.equals(existing.getDomain(), domain)
                        && existing.isIncludeSubdomains() == includeSubdomains
                        && sameTarget(existing, scope, deviceId, userId);
                conflicts.add(new CentralDomainRulePreview.Conflict(
                        duplicate ? CentralDomainRulePreview.Conflict.Type.DUPLICATE
                                : CentralDomainRulePreview.Conflict.Type.SAME_ACTION_OVERLAP,
                        existing.getDomain(),
                        existing.getAction(),
                        existing.getId(),
                        existing.getScope(),
                        existing.getDeviceId(),
                        existing.getUserId(),
                        null,
                        null,
                        !duplicate,
                        duplicate,
                        new ArrayList<>(overlappingDevices)));
            } else {
                conflicts.add(new CentralDomainRulePreview.Conflict(
                        CentralDomainRulePreview.Conflict.Type.OPPOSITE_CENTRAL,
                        existing.getDomain(),
                        existing.getAction(),
                        existing.getId(),
                        existing.getScope(),
                        existing.getDeviceId(),
                        existing.getUserId(),
                        null,
                        null,
                        true,
                        false,
                        new ArrayList<>(overlappingDevices)));
            }
        }

        addLocalCounterConflicts(conflicts, domain, action, includeSubdomains, affected);
        preview.setConflicts(conflicts);
        boolean blocked = conflicts.stream().anyMatch(CentralDomainRulePreview.Conflict::isBlocking);
        boolean requiresConfirmation = conflicts.stream().anyMatch(CentralDomainRulePreview.Conflict::isRequiresConfirmation);
        preview.setBlocked(blocked);
        preview.setRequiresConfirmation(requiresConfirmation && !blocked);

        List<CentralDomainRulePreview.ProtectionRequirement> protections = new ArrayList<>();
        protections.add(new CentralDomainRulePreview.ProtectionRequirement("CENTRAL_OVERRIDES_LOCAL", null, null));
        protections.add(new CentralDomainRulePreview.ProtectionRequirement("MALWARE_PARENTAL_UNCHANGED", null, null));
        for (CentralDomainRulePreview.AffectedDevice device : affected) {
            if (!device.isEnabled()) {
                protections.add(new CentralDomainRulePreview.ProtectionRequirement("DEVICE_DISABLED", device.getId(), device.getName()));
            }
            if (device.isPaused()) {
                protections.add(new CentralDomainRulePreview.ProtectionRequirement("DEVICE_PAUSED", device.getId(), device.getName()));
            }
            if (action == CentralDomainRule.Action.BLOCK && !device.isSslEnabled()) {
                protections.add(new CentralDomainRulePreview.ProtectionRequirement("HTTPS_NOT_ENABLED", device.getId(), device.getName()));
            }
        }
        preview.setProtectionRequirements(protections);
        return preview;
    }

    private void addLocalCounterConflicts(List<CentralDomainRulePreview.Conflict> conflicts,
                                          String domain,
                                          CentralDomainRule.Action action,
                                          boolean includeSubdomains,
                                          List<CentralDomainRulePreview.AffectedDevice> affected) {
        Map<Integer, List<String>> deviceIdsByOperatingUser = new LinkedHashMap<>();
        for (CentralDomainRulePreview.AffectedDevice device : affected) {
            Integer operatingUser = device.getOperatingUser();
            if (operatingUser == null) {
                continue;
            }
            deviceIdsByOperatingUser.computeIfAbsent(operatingUser, key -> new ArrayList<>()).add(device.getId());
        }
        for (Map.Entry<Integer, List<String>> entry : deviceIdsByOperatingUser.entrySet()) {
            int localUserId = entry.getKey();
            CustomDomainFilterConfig localConfig;
            try {
                localConfig = customDomainFilterConfigService.getCustomDomainFilterConfig(localUserId);
            } catch (RuntimeException e) {
                log.warn("Failed to read local domain filter for user {}", localUserId, e);
                continue;
            }
            if (localConfig == null) {
                continue;
            }
            Set<String> counterEntries = action == CentralDomainRule.Action.BLOCK
                    ? localConfig.getWhitelistedDomains()
                    : localConfig.getBlacklistedDomains();
            if (counterEntries == null) {
                continue;
            }
            UserModule localUser = userService.getUserById(localUserId);
            String localUserName = null;
            if (localUser != null) {
                localUserName = localUser.getName() != null ? localUser.getName() : localUser.getNameKey();
            }
            String conflictDomain = null;
            for (String counterEntry : counterEntries) {
                String normalizedEntry = localNormalize(counterEntry);
                if (normalizedEntry == null) {
                    continue;
                }
                if (domainsOverlap(domain, includeSubdomains, normalizedEntry, true)) {
                    conflictDomain = normalizedEntry;
                    conflicts.add(new CentralDomainRulePreview.Conflict(
                            action == CentralDomainRule.Action.BLOCK
                                    ? CentralDomainRulePreview.Conflict.Type.LOCAL_ALLOW
                                    : CentralDomainRulePreview.Conflict.Type.LOCAL_BLOCK,
                            conflictDomain,
                            action == CentralDomainRule.Action.BLOCK
                                    ? CentralDomainRule.Action.ALLOW
                                    : CentralDomainRule.Action.BLOCK,
                            null,
                            CentralDomainRule.Scope.USER,
                            null,
                            localUserId,
                            localUserId,
                            localUserName,
                            true,
                            false,
                            new ArrayList<>(entry.getValue())));
                    break;
                }
            }
        }
    }

    private void validateRequest(CentralDomainRuleRequest request) {
        if (request == null) {
            throw new BadRequestException("REQUEST_REQUIRED");
        }
        if (request.getAction() == null) {
            throw new BadRequestException("ACTION_REQUIRED");
        }
        if (request.getScope() == null) {
            if (request.getDeviceId() != null && !request.getDeviceId().isBlank()) {
                request.setScope(CentralDomainRule.Scope.DEVICE);
            } else {
                throw new BadRequestException("SCOPE_REQUIRED");
            }
        }
        if (request.getScope() == CentralDomainRule.Scope.DEVICE) {
            if (request.getDeviceId() == null || request.getDeviceId().isBlank()) {
                throw new BadRequestException("DEVICE_REQUIRED");
            }
            if (findDevice(request.getDeviceId()) == null) {
                throw new BadRequestException("DEVICE_NOT_FOUND");
            }
        } else {
            if (request.getUserId() == null && request.getDeviceId() != null && !request.getDeviceId().isBlank()) {
                Device device = findDevice(request.getDeviceId());
                if (device != null) {
                    request.setUserId(device.getOperatingUser() != 0 ? device.getOperatingUser() : device.getAssignedUser());
                }
            }
            if (request.getUserId() == null) {
                throw new BadRequestException("USER_REQUIRED");
            }
            if (userService.getUserById(request.getUserId()) == null) {
                throw new BadRequestException("USER_NOT_FOUND");
            }
        }
    }

    public CentralDomainRulePreview preview(CentralDomainRuleRequest request) {
        validateRequest(request);
        String domain = normalizeDomain(request.getDomain());
        return buildPreview(domain, request.getAction(), request.isIncludeSubdomains(), request.getScope(),
                request.getDeviceId(), request.getUserId(), null);
    }

    public synchronized CentralDomainRuleView apply(CentralDomainRuleRequest request) {
        validateRequest(request);
        String domain = normalizeDomain(request.getDomain());
        CentralDomainRulePreview preview = buildPreview(domain, request.getAction(), request.isIncludeSubdomains(),
                request.getScope(), request.getDeviceId(), request.getUserId(), null);
        if (preview.isBlocked()) {
            throw new ConflictException("DUPLICATE_RULE");
        }
        if (preview.isRequiresConfirmation() && !request.isConfirmConflict()) {
            throw new ConflictException("CONFLICT_CONFIRMATION_REQUIRED");
        }

        Set<Integer> replacedIds = new LinkedHashSet<>();
        for (CentralDomainRulePreview.Conflict conflict : preview.getConflicts()) {
            if (conflict.getType() == CentralDomainRulePreview.Conflict.Type.OPPOSITE_CENTRAL
                    && conflict.getRuleId() != null) {
                replacedIds.add(conflict.getRuleId());
            }
        }

        CentralDomainRulesConfig updated = currentConfig().copy();
        List<CentralDomainRule> replaced = new ArrayList<>();
        List<CentralDomainRule> remaining = new ArrayList<>();
        for (CentralDomainRule existing : updated.getRules()) {
            if (existing != null && replacedIds.contains(existing.getId())) {
                replaced.add(existing.snapshotWithoutHistory());
            } else {
                remaining.add(existing);
            }
        }
        int id = updated.getNextRuleId();
        updated.setNextRuleId(id + 1);
        CentralDomainRule created = new CentralDomainRule(id, domain, request.getAction(), request.isIncludeSubdomains(),
                request.getScope(),
                request.getScope() == CentralDomainRule.Scope.DEVICE ? request.getDeviceId() : null,
                request.getScope() == CentralDomainRule.Scope.USER ? request.getUserId() : null,
                Instant.now().toString());
        created.setReplacedRules(replaced);
        remaining.add(created);
        updated.setRules(remaining);
        saveAndPublish(updated);

        CentralDomainRule stored = findRule(currentConfig(), id);
        return buildView(currentConfig(), stored);
    }

    public synchronized CentralDomainRuleView delete(int ruleId) {
        CentralDomainRulesConfig snapshot = currentConfig();
        CentralDomainRule existing = findRule(snapshot, ruleId);
        if (existing == null) {
            throw new NotFoundException("RULE_NOT_FOUND");
        }
        CentralDomainRuleView removedView = buildView(snapshot, existing);
        CentralDomainRulesConfig updated = snapshot.copy();
        List<CentralDomainRule> remaining = new ArrayList<>();
        for (CentralDomainRule rule : updated.getRules()) {
            if (rule != null && !Objects.equals(rule.getId(), ruleId)) {
                remaining.add(rule);
            }
        }
        updated.setRules(remaining);
        saveAndPublish(updated);
        return removedView;
    }

    public synchronized CentralDomainRuleUndoResponse undo(int ruleId) {
        CentralDomainRulesConfig snapshot = currentConfig();
        CentralDomainRule existing = findRule(snapshot, ruleId);
        if (existing == null) {
            throw new NotFoundException("RULE_NOT_FOUND");
        }
        CentralDomainRulesConfig updated = snapshot.copy();
        List<CentralDomainRule> remaining = new ArrayList<>();
        for (CentralDomainRule rule : updated.getRules()) {
            if (rule != null && !Objects.equals(rule.getId(), ruleId)) {
                remaining.add(rule);
            }
        }
        Set<Integer> existingIds = new HashSet<>();
        for (CentralDomainRule rule : remaining) {
            if (rule != null && rule.getId() != null) {
                existingIds.add(rule.getId());
            }
        }
        List<CentralDomainRule> restored = new ArrayList<>();
        for (CentralDomainRule replaced : existing.getReplacedRules()) {
            if (replaced == null) {
                continue;
            }
            CentralDomainRule copy = replaced.snapshotWithoutHistory();
            if (copy.getId() == null || existingIds.contains(copy.getId())) {
                copy.setId(updated.getNextRuleId());
                updated.setNextRuleId(updated.getNextRuleId() + 1);
            }
            existingIds.add(copy.getId());
            remaining.add(copy);
            restored.add(copy);
        }
        updated.setRules(remaining);
        saveAndPublish(updated);

        CentralDomainRulesConfig saved = currentConfig();
        List<CentralDomainRuleView> restoredViews = new ArrayList<>();
        for (CentralDomainRule rule : restored) {
            CentralDomainRule stored = findRule(saved, rule.getId());
            if (stored != null) {
                restoredViews.add(buildView(saved, stored));
            }
        }
        return new CentralDomainRuleUndoResponse(ruleId, restoredViews);
    }

    public synchronized List<CentralDomainRuleView> listRules() {
        CentralDomainRulesConfig snapshot = currentConfig();
        List<CentralDomainRuleView> views = new ArrayList<>();
        for (CentralDomainRule rule : snapshot.getRules()) {
            if (rule != null) {
                views.add(buildView(snapshot, rule));
            }
        }
        views.sort(Comparator.comparing((CentralDomainRuleView v) -> v.getRule().getId() != null ? v.getRule().getId() : 0));
        return views;
    }

    private CentralDomainRule findRule(CentralDomainRulesConfig snapshot, int ruleId) {
        for (CentralDomainRule rule : snapshot.getRules()) {
            if (rule != null && Objects.equals(rule.getId(), ruleId)) {
                return rule;
            }
        }
        return null;
    }

    private CentralDomainRuleView buildView(CentralDomainRulesConfig snapshot, CentralDomainRule rule) {
        List<CentralDomainRulePreview.AffectedDevice> affected = resolveAffectedDevices(rule);
        List<CentralDomainRulePreview.Conflict> conflicts = new ArrayList<>();
        Set<String> deviceIds = new LinkedHashSet<>();
        for (CentralDomainRulePreview.AffectedDevice device : affected) {
            if (device.getId() != null) {
                deviceIds.add(device.getId());
            }
        }
        for (CentralDomainRule other : snapshot.getRules()) {
            if (other == null || Objects.equals(other.getId(), rule.getId())) {
                continue;
            }
            if (other.getAction() != rule.getAction()
                    && domainsOverlap(rule.getDomain(), rule.isIncludeSubdomains(), other.getDomain(), other.isIncludeSubdomains())) {
                Set<String> overlap = new LinkedHashSet<>(affectedDeviceIds(other));
                overlap.retainAll(deviceIds);
                if (!overlap.isEmpty()) {
                    conflicts.add(new CentralDomainRulePreview.Conflict(
                            CentralDomainRulePreview.Conflict.Type.OPPOSITE_CENTRAL,
                            other.getDomain(), other.getAction(), other.getId(), other.getScope(),
                            other.getDeviceId(), other.getUserId(), null, null, true, false,
                            new ArrayList<>(overlap)));
                }
            }
        }
        addLocalCounterConflicts(conflicts, rule.getDomain(), rule.getAction(),
                rule.isIncludeSubdomains(), affected);
        return new CentralDomainRuleView(rule.copyWithHistory(), affected, conflicts,
                rule.getReplacedRules() != null && !rule.getReplacedRules().isEmpty());
    }

    public List<ResolvedRule> resolveRulesForDevice(Device device) {
        if (device == null) {
            return Collections.emptyList();
        }
        List<ResolvedRule> result = new ArrayList<>();
        List<CentralDomainRule> snapshotRules = new ArrayList<>(currentConfig().getRules());
        List<CentralDomainRule> ordered = new ArrayList<>();
        for (CentralDomainRule rule : snapshotRules) {
            if (rule != null && rule.getDomain() != null && rule.getAction() != null) {
                ordered.add(rule);
            }
        }
        ordered.sort(Comparator.comparing((CentralDomainRule r) -> r.getId() != null ? r.getId() : 0));
        for (CentralDomainRule rule : ordered) {
            if (rule.getScope() == CentralDomainRule.Scope.DEVICE) {
                if (Objects.equals(rule.getDeviceId(), device.getId())) {
                    result.add(toResolvedRule(rule));
                }
            } else if (rule.getScope() == CentralDomainRule.Scope.USER) {
                Integer userId = rule.getUserId();
                if (userId != null
                        && (Objects.equals(userId, device.getOperatingUser()) || Objects.equals(userId, device.getAssignedUser()))) {
                    result.add(toResolvedRule(rule));
                }
            }
        }
        return result;
    }

    public List<ResolvedRule> resolveRulesForUser(Integer userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<ResolvedRule> result = new ArrayList<>();
        List<CentralDomainRule> ordered = new ArrayList<>(currentConfig().getRules());
        ordered.sort(Comparator.comparing((CentralDomainRule r) -> r.getId() != null ? r.getId() : 0));
        for (CentralDomainRule rule : ordered) {
            if (rule != null && rule.getScope() == CentralDomainRule.Scope.USER
                    && Objects.equals(rule.getUserId(), userId)
                    && rule.getDomain() != null && rule.getAction() != null) {
                result.add(toResolvedRule(rule));
            }
        }
        return result;
    }

    private ResolvedRule toResolvedRule(CentralDomainRule rule) {
        return new ResolvedRule(rule.getDomain(), rule.getAction(), rule.isIncludeSubdomains(),
                rule.getId(), rule.getScope());
    }

    /**
     * Returns all currently configured central rules as lightweight resolved
     * references, including id and scope, for read-time rule verification.
     */
    public List<ResolvedRule> resolveAllRules() {
        List<ResolvedRule> result = new ArrayList<>();
        for (CentralDomainRule rule : currentConfig().getRules()) {
            if (rule != null && rule.getDomain() != null && rule.getAction() != null) {
                result.add(toResolvedRule(rule));
            }
        }
        return result;
    }

    public CentralDomainRule.Action evaluateForDevice(Device device, String domain) {
        return evaluate(resolveRulesForDevice(device), domain);
    }

    public CentralDomainRule.Action evaluateForUser(Integer userId, String domain) {
        return evaluate(resolveRulesForUser(userId), domain);
    }

    public CentralDomainRule.Action evaluateForSession(String deviceId, Integer userId, String domain) {
        ResolvedRule match = matchForSession(deviceId, userId, domain);
        return match != null ? match.action() : null;
    }

    /**
     * Returns the most specific matching central rule for the session device
     * and user, including id/scope for decision provenance, or null.
     */
    public ResolvedRule matchForSession(String deviceId, Integer userId, String domain) {
        Device device = findDevice(deviceId);
        List<ResolvedRule> rules = new ArrayList<>(resolveRulesForDevice(device));
        if (!rules.isEmpty() && device != null) {
            return match(rules, domain);
        }
        if (device == null && userId != null) {
            rules.addAll(resolveRulesForUser(userId));
            return match(rules, domain);
        }
        if (userId != null) {
            Set<String> seen = new HashSet<>();
            for (ResolvedRule rule : rules) {
                seen.add(rule.domain() + "|" + rule.action() + "|" + rule.includeSubdomains());
            }
            for (ResolvedRule rule : resolveRulesForUser(userId)) {
                if (seen.add(rule.domain() + "|" + rule.action() + "|" + rule.includeSubdomains())) {
                    rules.add(rule);
                }
            }
        }
        return match(rules, domain);
    }

    public static CentralDomainRule.Action evaluate(List<ResolvedRule> rules, String domain) {
        ResolvedRule match = match(rules, domain);
        return match != null ? match.action() : null;
    }

    /**
     * Returns the most specific matching central rule, including id/scope for
     * decision provenance, or null when no rule matches.
     */
    public static ResolvedRule match(List<ResolvedRule> rules, String domain) {
        if (rules == null || rules.isEmpty()) {
            return null;
        }
        String normalized = normalizeMatchDomain(domain);
        if (normalized == null) {
            return null;
        }
        ResolvedRule best = null;
        for (ResolvedRule rule : rules) {
            if (rule == null || rule.domain() == null || rule.action() == null) {
                continue;
            }
            boolean matches = normalized.equals(rule.domain())
                    || (rule.includeSubdomains() && isSubdomainOf(normalized, rule.domain()));
            if (!matches) {
                continue;
            }
            if (best == null || isMoreSpecific(rule, best)) {
                best = rule;
            }
        }
        return best;
    }

    private static boolean isMoreSpecific(ResolvedRule candidate, ResolvedRule current) {
        if (candidate.domain().length() != current.domain().length()) {
            return candidate.domain().length() > current.domain().length();
        }
        if (candidate.includeSubdomains() != current.includeSubdomains()) {
            return !candidate.includeSubdomains();
        }
        if (candidate.action() != current.action()) {
            return candidate.action() == CentralDomainRule.Action.BLOCK;
        }
        return false;
    }
}
