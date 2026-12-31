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
package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import org.eblocker.server.common.data.dns.DnsCacheFlushResult;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsServerTestRequest;
import org.eblocker.server.common.data.dns.DnsServerTestResult;
import org.eblocker.server.common.data.dns.LocalDnsRecord;
import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneRouterSuggestion;
import org.eblocker.server.common.data.dns.LocalDnsZoneStats;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestRequest;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestResult;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.http.controller.DnsController;
import org.eblocker.server.http.service.DnsServerTestService;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.utils.ControllerUtils;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;

public class DnsControllerImpl implements DnsController {
    @SuppressWarnings("unused")
    private static final Logger log = LoggerFactory.getLogger(DnsControllerImpl.class);

    private final ObjectMapper objectMapper;
    private final DnsService dnsService;
    private final DnsServerTestService dnsServerTestService;

    @Inject
    public DnsControllerImpl(ObjectMapper objectMapper,
                             DnsService dnsService,
                             DnsServerTestService dnsServerTestService) {
        this.objectMapper = objectMapper;
        this.dnsService = dnsService;
        this.dnsServerTestService = dnsServerTestService;
    }

    public DnsResolvers getDnsResolvers(Request request, Response response) {
        return dnsService.getDnsResolvers();
    }

    public DnsResolvers setDnsResolvers(Request request, Response response) {
        try {
            return dnsService.setDnsResolvers(request.getBodyAs(DnsResolvers.class));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    @Override
    public List<LocalDnsRecord> getLocalDnsRecords(Request request, Response response) {
        return dnsService.getLocalDnsRecords();
    }

    @Override
    public List<LocalDnsRecord> setLocalDnsRecords(Request request, Response response) {
        try {
            List<LocalDnsRecord> records = objectMapper.readValue(request.getBodyAsStream(),
                    new TypeReference<List<LocalDnsRecord>>() {
                    });
            return dnsService.setLocalDnsRecords(records);
        } catch (IOException e) {
            throw new BadRequestException("failed to parse body", e);
        }
    }

    @Override
    public List<LocalDnsZone> getLocalDnsZones(Request request, Response response) {
        return dnsService.getLocalDnsZones();
    }

    @Override
    public List<LocalDnsZone> setLocalDnsZones(Request request, Response response) {
        try {
            List<LocalDnsZone> zones = objectMapper.readValue(request.getBodyAsStream(),
                    new TypeReference<List<LocalDnsZone>>() {
                    });
            return dnsService.setLocalDnsZones(zones);
        } catch (IOException e) {
            throw new BadRequestException("LOCAL_ZONE_INVALID_REQUEST: failed to parse body", e);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    @Override
    public List<LocalDnsZoneStats> getLocalDnsZoneStats(Request request, Response response) {
        return dnsService.getLocalDnsZoneStats();
    }

    @Override
    public LocalDnsZoneRouterSuggestion getLocalDnsZoneRouter(Request request, Response response) {
        return dnsService.suggestLocalDnsZoneRouter();
    }

    @Override
    public LocalDnsZoneTestResult testLocalDnsZone(Request request, Response response) {
        LocalDnsZoneTestRequest testRequest;
        try {
            testRequest = request.getBodyAs(LocalDnsZoneTestRequest.class);
        } catch (RuntimeException e) {
            throw new BadRequestException("LOCAL_ZONE_INVALID_REQUEST: failed to parse body", e);
        }
        if (testRequest == null) {
            throw new BadRequestException("LOCAL_ZONE_INVALID_REQUEST: test request is required");
        }
        try {
            return dnsService.testLocalDnsZone(testRequest);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    public boolean getStatus(Request request, Response response) {
        return dnsService.isEnabled();
    }

    public boolean setStatus(Request request, Response response) {
        Boolean status = request.getBodyAs(Boolean.class);
        return dnsService.setStatus(status);
    }

    @Override
    public DnsCacheFlushResult flushCache(Request request, Response response) {
        return dnsService.flushCache();
    }

    @Override
    public DnsCacheInfo getCacheInfo(Request request, Response response) {
        return dnsService.getCacheInfo();
    }

    @Override
    public Object getResolverStats(Request request, Response response) {
        String resolver = ControllerUtils.getQueryParameter(request, "resolver",
                dnsService.getDnsResolvers().getDefaultResolver());
        int hours = Integer.parseInt(ControllerUtils.getQueryParameter(request, "hours", "4"));
        String lengthValue = request.getHeader("length");

        return dnsService.getResolverStats(resolver, hours, lengthValue);
    }

    @Override
    public DnsServerTestResult testDnsResolver(Request request, Response response) {
        DnsServerTestRequest testRequest = request.getBodyAs(DnsServerTestRequest.class);
        if (testRequest == null || testRequest.getServer() == null || testRequest.getServer().trim().isEmpty()) {
            throw new BadRequestException("DNS server address is required.");
        }
        try {
            return dnsServerTestService.test(testRequest.getServer());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid DNS server address.", e);
        }
    }

}
