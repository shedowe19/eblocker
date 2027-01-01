/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.squid;

import org.eblocker.server.common.blacklist.DomainBlockingService;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.HistoryArchive;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.SSLWhitelistUrl;
import org.eblocker.server.http.service.AppModuleService;
import org.eblocker.server.http.service.AutoTrustAppService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class AutoTrustAppResetEvidenceTest {

    private static final String DEVICE_ID = "device:9c8306f4eb24";
    private static final int AUTO_TRUST_APP_MODULE_ID = 9997;
    private static final String CONNECTION_RESET = "SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5+errno=104:system call failure";
    private static final String SSL_ERROR_SYSCALL = "SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5:system call failure";

    @Mock
    private DataSource dataSource;
    @Mock
    private DeviceService deviceService;
    @Mock
    private ScheduledExecutorService executorService;
    @Mock
    private SquidCacheLogReader cacheLogReader;
    @Mock
    private SquidConfigController squidConfigController;
    @Mock
    private AppModuleService appModuleService;
    @Mock
    private DomainBlockingService domainBlockingService;
    @Mock
    private AppWhitelistModule autoTrustAppModule;

    private SquidWarningService squidWarningService;
    private AutoTrustAppService autoTrustAppService;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);

        Device device = new Device();
        device.setId(DEVICE_ID);
        device.setEnabled(true);
        device.setSslEnabled(true);
        device.setSslRecordErrorsEnabled(true);
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);

        when(dataSource.get(FailedConnectionsEntity.class))
                .thenAnswer(invocation -> new FailedConnectionsEntity(new ArrayList<>()));
        when(dataSource.save(any(FailedConnectionsEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(cacheLogReader.pollFailedConnections()).thenReturn(Collections.emptyList());
        when(domainBlockingService.isDomainBlockedByMalwareAdsTrackersFilters(any()))
                .thenReturn(new DomainBlockingService.Decision(false, null, 0, 0, 0, null));

        when(autoTrustAppModule.getId()).thenReturn(AUTO_TRUST_APP_MODULE_ID);
        when(autoTrustAppModule.getWhitelistedDomains()).thenReturn(new ArrayList<>());
        when(appModuleService.getAutoSslAppModule()).thenReturn(autoTrustAppModule);

        squidWarningService = new SquidWarningService(
                7,
                "ssl:5:unexpected-eof",
                97,
                10,
                10,
                Clock.systemDefaultZone(),
                dataSource,
                deviceService,
                executorService,
                cacheLogReader,
                squidConfigController,
                org.mockito.Mockito.mock(HistoryArchive.class)
        );
        autoTrustAppService = new AutoTrustAppService(squidWarningService, appModuleService, domainBlockingService, deviceService);
    }

    @Test
    public void repeatedConnectionResetsInSameSecondWhitelistTwitchHost() {
        Instant now = Instant.now();
        when(cacheLogReader.pollFailedConnections()).thenReturn(Arrays.asList(
                logEntry(now, CONNECTION_RESET, "gql.twitch.tv"),
                logEntry(now, CONNECTION_RESET, "gql.twitch.tv")
        ));

        squidWarningService.updatedFailedConnections();

        verify(appModuleService).addDomainsToModule(whitelistUrls("gql.twitch.tv"), AUTO_TRUST_APP_MODULE_ID);
    }

    @Test
    public void repeatedSyscallErrorsInSameSecondWhitelistTwitchPlaylistHost() {
        Instant now = Instant.now();
        when(cacheLogReader.pollFailedConnections()).thenReturn(Arrays.asList(
                logEntry(now, SSL_ERROR_SYSCALL, "euc13.playlist.ttvnw.net"),
                logEntry(now, SSL_ERROR_SYSCALL, "euc13.playlist.ttvnw.net")
        ));

        squidWarningService.updatedFailedConnections();

        verify(appModuleService).addDomainsToModule(whitelistUrls("euc13.playlist.ttvnw.net"), AUTO_TRUST_APP_MODULE_ID);
    }

    @Test
    public void singleConnectionResetDoesNotWhitelistTwitchHost() {
        when(cacheLogReader.pollFailedConnections()).thenReturn(Collections.singletonList(
                logEntry(Instant.now(), CONNECTION_RESET, "assets.twitch.tv")
        ));

        squidWarningService.updatedFailedConnections();

        verify(appModuleService, never()).addDomainsToModule(any(), anyInt());
    }

    @Test
    public void repeatedResetsOutsideWindowDoNotWhitelistTwitchHost() {
        Instant now = Instant.now();
        when(cacheLogReader.pollFailedConnections()).thenReturn(Arrays.asList(
                logEntry(now.minusSeconds(31 * 60), CONNECTION_RESET, "trowel.twitch.tv"),
                logEntry(now, CONNECTION_RESET, "trowel.twitch.tv")
        ));

        squidWarningService.updatedFailedConnections();

        verify(appModuleService, never()).addDomainsToModule(any(), anyInt());
    }

    @Test
    public void repeatedBadCertificateInSameSecondDoesNotCountAsTlsResetEvidence() {
        Instant now = Instant.now();
        when(cacheLogReader.pollFailedConnections()).thenReturn(Arrays.asList(
                logEntry(now, "SQUID_TLS_ERR_ACCEPT+TLS_LIB_ERR=A000412+TLS_IO_ERR=1:failure", "foo.com"),
                logEntry(now, "SQUID_TLS_ERR_ACCEPT+TLS_LIB_ERR=A000412+TLS_IO_ERR=1:failure", "foo.com")
        ));

        squidWarningService.updatedFailedConnections();

        verify(appModuleService, never()).addDomainsToModule(any(), anyInt());
    }

    @Test
    public void repeatedResetsStillHonorBlockedDomainGuardAndPurge() {
        when(autoTrustAppModule.getWhitelistedDomains())
                .thenReturn(new ArrayList<>(Collections.singletonList("tracker.example")));
        when(domainBlockingService.isDomainBlockedByMalwareAdsTrackersFilters("tracker.example"))
                .thenReturn(new DomainBlockingService.Decision(true, null, 0, 0, 0, null));
        when(domainBlockingService.isDomainBlockedByMalwareAdsTrackersFilters("ads.example"))
                .thenReturn(new DomainBlockingService.Decision(true, null, 0, 0, 0, null));
        when(domainBlockingService.isDomainBlockedByMalwareAdsTrackersFilters("gql.twitch.tv"))
                .thenReturn(new DomainBlockingService.Decision(false, null, 0, 0, 0, null));

        Instant now = Instant.now();
        when(cacheLogReader.pollFailedConnections()).thenReturn(Arrays.asList(
                logEntry(now, CONNECTION_RESET, "gql.twitch.tv"),
                logEntry(now, CONNECTION_RESET, "gql.twitch.tv"),
                logEntry(now, CONNECTION_RESET, "ads.example"),
                logEntry(now, CONNECTION_RESET, "ads.example")
        ));

        squidWarningService.updatedFailedConnections();

        verify(autoTrustAppModule).setWhitelistedDomains(Collections.emptyList());
        verify(appModuleService).update(autoTrustAppModule, AUTO_TRUST_APP_MODULE_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SSLWhitelistUrl>> captor = ArgumentCaptor.forClass(List.class);
        verify(appModuleService).addDomainsToModule(captor.capture(), eq(AUTO_TRUST_APP_MODULE_ID));
        assertEquals(1, captor.getValue().size());
        assertEquals("gql.twitch.tv", captor.getValue().get(0).getUrl());
    }

    private FailedConnectionLogEntry logEntry(Instant instant, String error, String sni) {
        return new FailedConnectionLogEntry(instant, error, DEVICE_ID, null, sni, null);
    }

    private List<SSLWhitelistUrl> whitelistUrls(String... domains) {
        return Arrays.stream(domains).map(d -> new SSLWhitelistUrl("", d)).toList();
    }
}
