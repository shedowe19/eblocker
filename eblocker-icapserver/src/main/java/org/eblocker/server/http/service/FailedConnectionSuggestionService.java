/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.service;

import com.google.inject.Inject;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.squid.FailedConnection;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.util.IpUtils;
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.eblocker.server.http.ssl.SslActiveTest;
import org.eblocker.server.http.ssl.SslDomainSuggestion;
import org.eblocker.server.http.ssl.SslExceptionHostValidator;
import org.eblocker.server.http.ssl.SslExistingRule;
import org.eblocker.server.http.ssl.SslModuleSuggestion;
import org.eblocker.server.http.ssl.SslSuggestionDevice;
import org.eblocker.server.http.ssl.Suggestions;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class FailedConnectionSuggestionService {

    private final SquidWarningService squidWarningService;
    private final AppModuleService appModuleService;
    private final DeviceService deviceService;
    private SslExceptionService sslExceptionService;
    private CentralDomainRuleService centralDomainRuleService;

    @Inject
    FailedConnectionSuggestionService(SquidWarningService squidWarningService,
                                      AppModuleService appModuleService,
                                      DeviceService deviceService) {

        this.squidWarningService = squidWarningService;
        this.appModuleService = appModuleService;
        this.deviceService = deviceService;
    }

    @Inject(optional = true)
    public void setSslExceptionService(SslExceptionService sslExceptionService) {
        this.sslExceptionService = sslExceptionService;
    }

    @Inject(optional = true)
    public void setCentralDomainRuleService(CentralDomainRuleService centralDomainRuleService) {
        this.centralDomainRuleService = centralDomainRuleService;
    }

    public Suggestions getFailedConnectionsByAppModules() {
        List<FailedConnection> failedConnections = filterDisabledDevices(squidWarningService.updatedFailedConnections());

        Map<AppWhitelistModule, List<FailedConnection>> connectionsByAppModule = createConnectionsByAppModule(failedConnections);

        addSslErrorsCollectingApp(connectionsByAppModule, failedConnections);

        Map<String, FailedConnection> domains = createDomainSuggestions(connectionsByAppModule);
        Map<Integer, FailedConnection> modules = createModuleSuggestions(connectionsByAppModule);

        return new Suggestions(domains, modules);
    }

    private Map<AppWhitelistModule, List<FailedConnection>> createConnectionsByAppModule(List<FailedConnection> failedConnections) {
        AppWhitelistModule autoSslAppModule = appModuleService.getAutoSslAppModule();
        List<AppWhitelistModule> appModules = appModuleService.getAll().stream()
                .filter(appModule -> !appModule.equals(autoSslAppModule))
                .collect(Collectors.toList());
        return failedConnections.stream()
                .map(fc -> new Tuple<>(findAppModules(appModules, fc.getDomains()), fc))
                .flatMap(this::flatModules)
                .collect(Collectors.groupingBy(t -> t.u, Collectors.mapping(t -> t.v, Collectors.toList())))
                .entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().orElse(null), Map.Entry::getValue));
    }

    private Stream<Tuple<Optional<AppWhitelistModule>, FailedConnection>> flatModules(Tuple<List<AppWhitelistModule>, FailedConnection> t) {
        if (t.u.isEmpty()) {
            return Stream.of(new Tuple<>(Optional.empty(), t.v));
        } else {
            return t.u.stream().map(u -> new Tuple<>(Optional.of(u), t.v));
        }
    }

    private void addSslErrorsCollectingApp(Map<AppWhitelistModule, List<FailedConnection>> connectionsByAppModule, List<FailedConnection> failedConnections) {
        AppWhitelistModule sslErrorsCollectingApp = appModuleService.getAutoSslAppModule();

        if (sslErrorsCollectingApp != null && !sslErrorsCollectingApp.isEnabled()) {
            List<String> whitelistedDomains = sslErrorsCollectingApp.getWhitelistedDomains();
            List<FailedConnection> sslErrorCollectingAppFailedCollections = failedConnections.stream()
                    .filter(fc -> fc.getDomains().stream().anyMatch(whitelistedDomains::contains))
                    .collect(Collectors.toList());
            if (!sslErrorCollectingAppFailedCollections.isEmpty()) {
                connectionsByAppModule.put(sslErrorsCollectingApp, sslErrorCollectingAppFailedCollections);
            }
        }
    }

    private Map<String, FailedConnection> createDomainSuggestions(Map<AppWhitelistModule, List<FailedConnection>> connectionsByAppModule) {
        List<FailedConnection> failedConnections = connectionsByAppModule.get(null);
        if (failedConnections == null) {
            return Collections.emptyMap();
        }

        Map<String, FailedConnection> merged = failedConnections.stream()
                .flatMap(c -> c.getDomains().stream().map(d -> new Tuple<>(d, c)))
                .map(t -> new Tuple<>(t.u, new FailedConnection(t.v.getDeviceIds(), Collections.singletonList(t.u),
                        t.v.getErrors(), t.v.getLastOccurrence(), t.v.getOccurrences(), t.v.getTotalCount(),
                        t.v.getFirstOccurrence())))
                .collect(Collectors.groupingBy(
                        t -> t.u,
                        Collectors.mapping(
                                t -> t.v,
                                Collectors.collectingAndThen(Collectors.toList(), this::mergeFailedConnections))));
        Map<String, FailedConnection> result = new LinkedHashMap<>();
        for (Map.Entry<String, FailedConnection> entry : merged.entrySet()) {
            result.put(entry.getKey(), enrichDomain(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    private FailedConnection mergeFailedConnections(List<FailedConnection> failedConnections) {
        Instant lastOccurrence = Instant.ofEpochMilli(0);
        Instant firstOccurrence = null;
        int totalCount = 0;
        Set<String> deviceIds = new TreeSet<>();
        Set<String> domains = new TreeSet<>();
        Set<String> errors = new TreeSet<>();
        List<Instant> occurrences = new ArrayList<>();
        for (FailedConnection connection : failedConnections) {
            if (connection.getLastOccurrence() != null && lastOccurrence.isBefore(connection.getLastOccurrence())) {
                lastOccurrence = connection.getLastOccurrence();
            }
            if (connection.getFirstOccurrence() != null
                    && (firstOccurrence == null || connection.getFirstOccurrence().isBefore(firstOccurrence))) {
                firstOccurrence = connection.getFirstOccurrence();
            }
            totalCount += Math.max(connection.getTotalCount(), connection.getOccurrences().size());
            deviceIds.addAll(connection.getDeviceIds() == null ? Collections.emptyList() : connection.getDeviceIds());
            domains.addAll(connection.getDomains() == null ? Collections.emptyList() : connection.getDomains());
            errors.addAll(connection.getErrors() == null ? Collections.emptyList() : connection.getErrors());
            if (connection.getOccurrences() != null) {
                occurrences.addAll(connection.getOccurrences());
            }
        }
        if (lastOccurrence.equals(Instant.ofEpochMilli(0)) && firstOccurrence == null) {
            lastOccurrence = null;
        }
        if (firstOccurrence == null) {
            firstOccurrence = lastOccurrence;
        }
        return new FailedConnection(new ArrayList<>(deviceIds), new ArrayList<>(domains), new ArrayList<>(errors),
                lastOccurrence, occurrences, totalCount, firstOccurrence);
    }

    private Map<Integer, FailedConnection> createModuleSuggestions(Map<AppWhitelistModule, List<FailedConnection>> connectionsByAppModule) {
        Map<Integer, FailedConnection> result = new LinkedHashMap<>();
        connectionsByAppModule.entrySet().stream()
                .filter(e -> e.getKey() != null)
                .filter(m -> !m.getKey().isEnabled() && !m.getKey().isHidden())
                .forEach(e -> {
                    AppWhitelistModule module = e.getKey();
                    FailedConnection merged = mergeFailedConnections(e.getValue());
                    result.put(module.getId(), enrichModule(module, merged));
                });
        return result;
    }

    private SslDomainSuggestion enrichDomain(String domain, FailedConnection connection) {
        String normalized = domain;
        try {
            normalized = SslExceptionHostValidator.normalize(domain, true).host();
        } catch (RuntimeException ignored) {
            // persisted malformed domains still render with raw value
        }
        String kind = SslExceptionHostValidator.isIpLiteral(normalized)
                ? SslExceptionHostValidator.KIND_IP : SslExceptionHostValidator.KIND_HOST;
        List<SslSuggestionDevice> devices = suggestionDevices(connection.getDeviceIds());
        List<String> categories = AutoTrustAppService.errorCategories(connection.getErrors());
        List<SslExistingRule> rules = existingRulesFor(normalized, connection.getDeviceIds(), null);
        SslActiveTest activeTest = sslExceptionService == null ? null
                : sslExceptionService.getActiveTestForHost(normalized);
        boolean dismissed = sslExceptionService != null
                && sslExceptionService.isDismissed(normalized, connection.getLastOccurrence());
        return new SslDomainSuggestion(connection.getDeviceIds(), connection.getDomains(), connection.getErrors(),
                connection.getLastOccurrence(), connection.getOccurrences(), connection.getTotalCount(),
                connection.getFirstOccurrence(), normalized, kind, devices, categories, rules, activeTest, dismissed);
    }

    private SslModuleSuggestion enrichModule(AppWhitelistModule module, FailedConnection connection) {
        List<SslSuggestionDevice> devices = suggestionDevices(connection.getDeviceIds());
        List<String> categories = AutoTrustAppService.errorCategories(connection.getErrors());
        List<SslExistingRule> rules = new ArrayList<>();
        Set<String> seenRules = new LinkedHashSet<>();
        for (String domain : connection.getDomains()) {
            String normalized = domain;
            try {
                normalized = SslExceptionHostValidator.normalize(domain, true).host();
            } catch (RuntimeException ignored) {
                // keep raw
            }
            for (SslExistingRule rule : existingRulesFor(normalized, connection.getDeviceIds(), module.getId())) {
                String key = rule.getType() + "|" + rule.getId() + "|" + rule.getName();
                if (seenRules.add(key)) {
                    rules.add(rule);
                }
            }
        }
        String key = "module:" + module.getId();
        boolean dismissed = sslExceptionService != null
                && sslExceptionService.isDismissed(key, connection.getLastOccurrence());
        return new SslModuleSuggestion(connection.getDeviceIds(), connection.getDomains(), connection.getErrors(),
                connection.getLastOccurrence(), connection.getOccurrences(), connection.getTotalCount(),
                connection.getFirstOccurrence(), module.getId(), module.getName(), module.isEnabled(),
                devices, categories, rules, dismissed);
    }

    private List<SslSuggestionDevice> suggestionDevices(List<String> deviceIds) {
        if (deviceIds == null) {
            return new ArrayList<>();
        }
        List<SslSuggestionDevice> result = new ArrayList<>();
        for (String id : deviceIds) {
            Device device = id == null ? null : deviceService.getDeviceById(id);
            if (device == null) {
                result.add(new SslSuggestionDevice(id, id,
                        device != null && device.isSslEnabled(),
                        device != null && device.isSslRecordErrorsEnabled()));
            } else {
                result.add(new SslSuggestionDevice(device.getId(),
                        device.getName() != null ? device.getName() : device.getId(),
                        device.isSslEnabled(), device.isSslRecordErrorsEnabled()));
            }
        }
        return result;
    }

    private List<SslExistingRule> existingRulesFor(String host, List<String> deviceIds, Integer excludeModuleId) {
        List<SslExistingRule> rules = new ArrayList<>();
        if (host == null) {
            return rules;
        }
        if (sslExceptionService != null) {
            for (SslExactException exact : sslExceptionService.getEnabledExactExceptions()) {
                if (exact != null && exact.isEnabled() && host.equals(exact.getHost())) {
                    Map<String, Object> target = new LinkedHashMap<>();
                    target.put("state", "sslexceptions");
                    target.put("id", exact.getId());
                    target.put("host", exact.getHost());
                    SslExistingRule rule = new SslExistingRule(SslExistingRule.HTTPS_EXACT, exact.getId(),
                            exact.getLabel() != null ? exact.getLabel() : exact.getHost(), true, false, target);
                    rules.add(rule);
                }
            }
        }
        List<AppWhitelistModule> modules = appModuleService == null ? Collections.emptyList() : appModuleService.getAll();
        if (modules != null) {
            int userWebsiteModuleId = appModuleService.getUserAppModuleId();
            for (AppWhitelistModule module : modules) {
                if (module == null || !module.isEnabled() || module.getId() == null) {
                    continue;
                }
                if (excludeModuleId != null && excludeModuleId.equals(module.getId())) {
                    continue;
                }
                boolean domainMatch = module.getWhitelistedDomains() != null
                        && module.getWhitelistedDomains().stream().anyMatch(w -> UrlUtils.isSameDomain(w, host));
                boolean ipMatch = module.getWhitelistedIPs() != null
                        && module.getWhitelistedIPs().stream().anyMatch(ip -> ipMatches(ip, host));
                if (!domainMatch && !ipMatch) {
                    continue;
                }
                String type = module.getId() == userWebsiteModuleId
                        ? SslExistingRule.HTTPS_TRUSTED_WEBSITE : SslExistingRule.HTTPS_APP;
                Map<String, Object> target = new LinkedHashMap<>();
                target.put("state", "trustedappsdetails");
                target.put("id", module.getId());
                SslExistingRule rule = new SslExistingRule(type, module.getId(), module.getName(), true,
                        domainMatch, target);
                rule.setHidden(module.isHidden());
                rules.add(rule);
            }
        }
        if (centralDomainRuleService != null) {
            try {
                for (CentralDomainRuleView view : centralDomainRuleService.listRules()) {
                    if (view == null || view.getRule() == null) {
                        continue;
                    }
                    CentralDomainRule rule = view.getRule();
                    if (rule.getAction() != CentralDomainRule.Action.ALLOW || rule.getDomain() == null) {
                        continue;
                    }
                    boolean matches = host.equals(rule.getDomain())
                            || (rule.isIncludeSubdomains() && host.endsWith("." + rule.getDomain()));
                    if (!matches) {
                        continue;
                    }
                    Map<String, Object> target = new LinkedHashMap<>();
                    target.put("state", "centraldomainrules");
                    target.put("id", rule.getId());
                    target.put("domain", rule.getDomain());
                    SslExistingRule existing = new SslExistingRule(SslExistingRule.DNS_CENTRAL_ALLOW,
                            rule.getId(), rule.getDomain(), true, rule.isIncludeSubdomains(), target);
                    rules.add(existing);
                }
                for (CentralDomainRuleService.LocalAllowMatch match
                        : centralDomainRuleService.findLocalAllows(host, deviceIds)) {
                    Map<String, Object> target = new LinkedHashMap<>();
                    target.put("state", "devicesrules");
                    target.put("userId", match.userId());
                    target.put("domain", match.domain());
                    if (deviceIds != null && !deviceIds.isEmpty()) {
                        target.put("deviceId", deviceIds.get(0));
                    }
                    SslExistingRule existing = new SslExistingRule(SslExistingRule.DNS_LOCAL_ALLOW,
                            match.whitelistId() != null ? match.whitelistId() : match.userId(),
                            match.userName() != null ? match.userName() : match.domain(), true, true, target);
                    rules.add(existing);
                }
            } catch (RuntimeException ignored) {
                // Read-only suggestion metadata must not break the SSL errors endpoint.
            }
        }
        return rules;
    }

    private boolean ipMatches(String whitelistedIp, String host) {
        if (whitelistedIp == null || host == null) {
            return false;
        }
        String entry = whitelistedIp.trim();
        if (entry.equalsIgnoreCase(host)) {
            return true;
        }
        if (!IpUtils.isIPAddress(host) && !host.contains(":")) {
            return false;
        }
        return false;
    }

    private List<FailedConnection> filterDisabledDevices(List<FailedConnection> failedConnections) {
        Predicate<String> activeDevice = id -> {
            Device device = deviceService.getDeviceById(id);
            return device != null && device.isEnabled() && device.isSslEnabled() && device.isSslRecordErrorsEnabled();
        };

        return failedConnections.stream()
                .map(c -> {
                    List<String> activeDeviceIds = c.getDeviceIds().stream().filter(activeDevice).collect(Collectors.toList());
                    return activeDeviceIds.equals(c.getDeviceIds()) ? c
                            : new FailedConnection(activeDeviceIds, c.getDomains(), c.getErrors(), c.getLastOccurrence(),
                            c.getOccurrences(), c.getTotalCount(), c.getFirstOccurrence());
                })
                .filter(c -> !c.getDeviceIds().isEmpty())
                .collect(Collectors.toList());
    }

    private List<AppWhitelistModule> findAppModules(List<AppWhitelistModule> appModules, List<String> domains) {
        Predicate<String> whitelistsAnyDomain = whitelistedDomain -> domains.stream().anyMatch(domain -> UrlUtils.isSameDomain(whitelistedDomain, domain));
        return appModules.stream()
                .filter(module -> module.getWhitelistedDomains().stream().anyMatch(whitelistsAnyDomain))
                .collect(Collectors.toList());
    }

    private static class Tuple<U, V> {
        U u;
        V v;

        public Tuple(U u, V v) {
            this.u = u;
            this.v = v;
        }

        @Override
        public String toString() {
            return "(" + u.toString() + ", " + v.toString() + ")";
        }
    }
}
