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

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.data.dns.DnsCacheFlushResult;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.eblocker.server.common.data.dns.LocalDnsRecord;
import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneRouterSuggestion;
import org.eblocker.server.common.data.dns.LocalDnsZoneStats;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestRequest;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestResult;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestService;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidationException;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidator;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Singleton
public class DnsService {
    private final NetworkServices networkServices;
    private final NetworkStateMachine networkStateMachine;
    private final EblockerDnsServer dnsServer;
    private final DnsStatisticsService dnsStatisticsService;
    private final LocalDnsZoneTestService localDnsZoneTestService;

    public DnsService(NetworkServices networkServices, NetworkStateMachine networkStateMachine,
                      EblockerDnsServer dnsServer, DnsStatisticsService dnsStatisticsService) {
        this(networkServices, networkStateMachine, dnsServer, dnsStatisticsService, new LocalDnsZoneTestService());
    }

    @Inject
    public DnsService(NetworkServices networkServices, NetworkStateMachine networkStateMachine,
                      EblockerDnsServer dnsServer, DnsStatisticsService dnsStatisticsService,
                      LocalDnsZoneTestService localDnsZoneTestService) {
        this.networkServices = networkServices;
        this.networkStateMachine = networkStateMachine;
        this.dnsServer = dnsServer;
        this.dnsStatisticsService = dnsStatisticsService;
        this.localDnsZoneTestService = localDnsZoneTestService != null ? localDnsZoneTestService : new LocalDnsZoneTestService();
    }

    public boolean setStatus(boolean status) {
        NetworkConfiguration configuration = networkServices.getCurrentNetworkConfiguration();
        configuration.setDnsServer(status);
        networkStateMachine.updateConfiguration(configuration);
        return dnsServer.isEnabled();
    }

    public DnsResolvers getDnsResolvers() {
        return dnsServer.getDnsResolvers();
    }

    public DnsResolvers setDnsResolvers(DnsResolvers dnsResolvers) {
        return dnsServer.setDnsResolvers(dnsResolvers);
    }

    public List<LocalDnsRecord> getLocalDnsRecords() {
        return dnsServer.getLocalDnsRecords().stream().filter(r -> !r.isHidden()).collect(Collectors.toList());
    }

    public List<LocalDnsRecord> setLocalDnsRecords(List<LocalDnsRecord> localDnsRecords) {
        return dnsServer.setLocalDnsRecords(localDnsRecords).stream().filter(r -> !r.isHidden()).collect(Collectors.toList());
    }

    public List<LocalDnsZone> getLocalDnsZones() {
        return dnsServer.getLocalDnsZones();
    }

    public List<LocalDnsZone> validateLocalDnsZones(List<LocalDnsZone> zones) {
        return LocalDnsZoneValidator.validateAndNormalize(zones, dnsServer.getOwnIpAddresses());
    }

    public List<LocalDnsZone> setLocalDnsZones(List<LocalDnsZone> localDnsZones) {
        List<LocalDnsZone> before = dnsServer.getLocalDnsZones();
        List<LocalDnsZone> normalized = validateLocalDnsZones(localDnsZones);
        List<LocalDnsZone> saved = dnsServer.setLocalDnsZones(normalized);
        if (!Objects.equals(before, normalized)) {
            dnsStatisticsService.clearLocalDnsZoneStats();
        }
        return saved;
    }

    public List<LocalDnsZoneStats> getLocalDnsZoneStats() {
        List<LocalDnsZone> zones = dnsServer.getLocalDnsZones();
        Map<String, LocalDnsZoneStats> stats = dnsStatisticsService.getLocalDnsZoneStats();
        List<LocalDnsZoneStats> result = new ArrayList<>();
        if (zones == null) {
            return result;
        }
        for (LocalDnsZone zone : zones) {
            String name = zone != null ? zone.getZone() : null;
            if (name == null) {
                continue;
            }
            LocalDnsZoneStats entry = stats != null ? stats.get(name) : null;
            if (entry == null) {
                entry = new LocalDnsZoneStats(name, 0, 0, 0, 0, 0.0, null, 0);
            } else if (entry.getZone() == null) {
                entry.setZone(name);
            }
            result.add(entry);
        }
        return result;
    }

    public LocalDnsZoneRouterSuggestion suggestLocalDnsZoneRouter() {
        String gateway = dnsServer.getDhcpRouterAddress();
        if (gateway == null || gateway.trim().isEmpty()) {
            return new LocalDnsZoneRouterSuggestion(false, null, 53,
                    "LOCAL_ZONE_ROUTER_UNAVAILABLE: no DHCP router address is known");
        }
        try {
            LocalDnsZone draft = new LocalDnsZone(true, "fritz.box", gateway, 53,
                    null, null, false, false);
            LocalDnsZone normalized = LocalDnsZoneValidator.validateAndNormalize(draft, dnsServer.getOwnIpAddresses());
            return new LocalDnsZoneRouterSuggestion(true, normalized.getTargetAddress(), normalized.getPort(), null);
        } catch (IllegalArgumentException e) {
            return new LocalDnsZoneRouterSuggestion(false, gateway.trim(), 53, e.getMessage());
        }
    }

    public LocalDnsZoneTestResult testLocalDnsZone(LocalDnsZoneTestRequest request) {
        if (request == null) {
            throw new LocalDnsZoneValidationException(LocalDnsZoneValidator.ERROR_INVALID_REQUEST,
                    "test request is required");
        }
        String zoneName = LocalDnsZoneValidator.normalizeZone(request.getZone());
        LocalDnsZone rule;
        if (request.getTargetAddress() != null && !request.getTargetAddress().trim().isEmpty()) {
            LocalDnsZone draft = new LocalDnsZone(
                    true,
                    zoneName,
                    request.getTargetAddress(),
                    request.getPort(),
                    null,
                    request.getInterfaceName(),
                    false,
                    false);
            rule = LocalDnsZoneValidator.validateAndNormalize(draft, dnsServer.getOwnIpAddresses());
        } else {
            List<LocalDnsZone> configured = dnsServer.getLocalDnsZones();
            LocalDnsZone found = null;
            if (configured != null) {
                for (LocalDnsZone zone : configured) {
                    if (zone == null || zone.getZone() == null) {
                        continue;
                    }
                    String normalized;
                    try {
                        normalized = LocalDnsZoneValidator.normalizeZone(zone.getZone());
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                    if (normalized.equals(zoneName)) {
                        found = zone;
                        break;
                    }
                }
            }
            if (found == null) {
                throw new LocalDnsZoneValidationException(LocalDnsZoneValidator.ERROR_NOT_FOUND,
                        "no local DNS zone configured for " + zoneName);
            }
            rule = LocalDnsZoneValidator.validateAndNormalize(found, dnsServer.getOwnIpAddresses());
        }
        String queryName = LocalDnsZoneValidator.normalizeQueryName(request.getName());
        if (!LocalDnsZoneValidator.isSubdomain(rule.getZone(), queryName)) {
            throw new LocalDnsZoneValidationException(LocalDnsZoneValidator.ERROR_INVALID_QUERY_NAME,
                    "query name " + queryName + " is not inside zone " + rule.getZone());
        }
        String type = request.getType();
        if (type == null || type.trim().isEmpty()) {
            type = "A";
        }
        return localDnsZoneTestService.test(rule, queryName, type);
    }

    public boolean isEnabled() {
        return dnsServer.isEnabled();
    }

    public DnsCacheFlushResult flushCache() {
        dnsServer.flushCache();
        return DnsCacheFlushResult.requested();
    }

    public DnsCacheInfo getCacheInfo() {
        List<LocalDnsZoneStats> localZones;
        try {
            localZones = getLocalDnsZoneStats();
        } catch (RuntimeException e) {
            localZones = new ArrayList<>();
        }
        ResolverStats upstream = null;
        try {
            String resolver = getDnsResolvers() != null ? getDnsResolvers().getDefaultResolver() : null;
            if (resolver != null) {
                Object stats = getResolverStats(resolver, 24, null);
                if (stats instanceof ResolverStats) {
                    upstream = (ResolverStats) stats;
                }
            }
        } catch (RuntimeException e) {
            upstream = null;
        }
        java.util.Map<String, String> raw = dnsStatisticsService.getCacheStats();
        if (raw == null || raw.isEmpty()) {
            return DnsCacheInfo.unavailable(localZones, upstream);
        }
        long hits = parseLong(raw.get("hits"));
        long misses = parseLong(raw.get("misses"));
        long total = hits + misses;
        Double hitRate = total > 0 ? (hits * 100.0) / total : null;
        return new DnsCacheInfo(
                true,
                hits,
                misses,
                hitRate,
                parseTimestamp(raw.get("window_start")),
                parseTimestamp(raw.get("window_end")),
                parseTimestamp(raw.get("last_flush")),
                parseTimestamp(raw.get("last_restart")),
                parseLong(raw.get("restarts")),
                parseLong(raw.get("flushes")),
                localZones,
                upstream
        );
    }

    private static long parseLong(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Long parseTimestamp(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        long parsed = parseLong(value);
        return parsed > 0 ? parsed : null;
    }

    public Object getResolverStats(String resolver, int hours, String lengthValue) {
        if (lengthValue != null) {
            int length = Integer.parseInt(lengthValue);
            if (length <= 0) {
                throw new IllegalArgumentException("interval length must be positive");
            }
            ZonedDateTime start = ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES).minusHours(hours);
            return dnsStatisticsService.getResolverStatistics(resolver, start.toInstant(), length, ChronoUnit.MINUTES);
        } else {
            return dnsStatisticsService.getResolverStatistics(resolver,
                    ZonedDateTime.now().minusHours(hours).toInstant());
        }
    }
}
