/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.dns.DnsCacheFlushResult;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsServerTestRequest;
import org.eblocker.server.common.data.dns.DnsServerTestResult;
import org.eblocker.server.http.service.DnsServerTestService;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DnsControllerImplTest {
    private DnsService dnsService;
    private DnsServerTestService dnsServerTestService;
    private DnsControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    void setUp() {
        dnsService = Mockito.mock(DnsService.class);
        dnsServerTestService = Mockito.mock(DnsServerTestService.class);
        controller = new DnsControllerImpl(Mockito.mock(ObjectMapper.class), dnsService, dnsServerTestService);
        request = Mockito.mock(Request.class);
        response = new Response();
    }

    @Test
    void setDnsResolversRejectsInvalidSecureDnsConfigWithBadRequest() {
        DnsResolvers resolvers = new DnsResolvers();
        when(request.getBodyAs(DnsResolvers.class)).thenReturn(resolvers);
        when(dnsService.setDnsResolvers(resolvers)).thenThrow(new IllegalArgumentException("Invalid DoH URL"));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.setDnsResolvers(request, response));

        assertEquals("Invalid DoH URL", exception.getMessage());
        assertEquals(400, exception.getHttpStatus().code());
        assertTrue(exception.getCause() instanceof IllegalArgumentException);
        verify(dnsService).setDnsResolvers(resolvers);
    }

    @Test
    void setDnsResolversDelegatesValidConfig() {
        DnsResolvers resolvers = new DnsResolvers();
        DnsResolvers saved = new DnsResolvers();
        when(request.getBodyAs(DnsResolvers.class)).thenReturn(resolvers);
        when(dnsService.setDnsResolvers(resolvers)).thenReturn(saved);

        assertSame(saved, controller.setDnsResolvers(request, response));
        verify(dnsService).setDnsResolvers(resolvers);
    }

    @Test
    void testDnsResolverRejectsMissingPayload() {
        when(request.getBodyAs(DnsServerTestRequest.class)).thenReturn(null);

        assertThrows(BadRequestException.class, () -> controller.testDnsResolver(request, response));
        verifyNoInteractions(dnsServerTestService);
    }

    @Test
    void testDnsResolverRejectsBlankServer() {
        when(request.getBodyAs(DnsServerTestRequest.class)).thenReturn(new DnsServerTestRequest("   "));

        assertThrows(BadRequestException.class, () -> controller.testDnsResolver(request, response));
        verifyNoInteractions(dnsServerTestService);
    }

    @Test
    void testDnsResolverRejectsInvalidAddress() {
        when(request.getBodyAs(DnsServerTestRequest.class)).thenReturn(new DnsServerTestRequest("invalid"));
        when(dnsServerTestService.test("invalid")).thenThrow(new IllegalArgumentException("bad"));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.testDnsResolver(request, response));
        assertTrue(exception.getCause() instanceof IllegalArgumentException);
    }

    @Test
    void flushCacheReturnsRequestedResultUntilDnsServiceConfirms() {
        DnsCacheFlushResult requested = DnsCacheFlushResult.requested();
        when(dnsService.flushCache()).thenReturn(requested);

        DnsCacheFlushResult result = controller.flushCache(request, response);

        assertSame(requested, result);
        assertTrue(result.isRequested());
        assertEquals(false, result.isConfirmed());
        verify(dnsService).flushCache();
    }

    @Test
    void getCacheInfoDelegatesToService() {
        DnsCacheInfo info = DnsCacheInfo.unavailable(java.util.Collections.emptyList(), null);
        when(dnsService.getCacheInfo()).thenReturn(info);
        assertSame(info, controller.getCacheInfo(request, response));
    }

    @Test
    void testDnsResolverDelegatesValidRequest() {
        DnsServerTestResult expected = new DnsServerTestResult(true, 5, null);
        when(request.getBodyAs(DnsServerTestRequest.class)).thenReturn(new DnsServerTestRequest("9.9.9.9"));
        when(dnsServerTestService.test("9.9.9.9")).thenReturn(expected);

        assertSame(expected, controller.testDnsResolver(request, response));
        verify(dnsServerTestService).test("9.9.9.9");
    }
}
