package org.eblocker.server.common.blacklist;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.channel.embedded.EmbeddedChannel;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequestHandlerEventHookTest {

    private DeviceEventRecorder recorder;
    private RequestHandler requestHandler;
    private EmbeddedChannel channel;

    @BeforeEach
    void setUp() {
        recorder = mock(DeviceEventRecorder.class);
        BlockedDomainLog blockedDomainLog = mock(BlockedDomainLog.class);
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId("device:10101099");
        device.setIpAddresses(Collections.singletonList(IpAddress.parse("10.10.10.99")));
        device.setOperatingUser(1);
        when(deviceService.getDeviceByIp(IpAddress.parse("10.10.10.99"))).thenReturn(device);

        DomainBlockingService blockingService = mock(DomainBlockingService.class);
        when(blockingService.isBlocked(any(Device.class), anyString())).thenAnswer(inv -> {
            String domain = inv.getArgument(1);
            boolean blocked = domain.startsWith("www.pouet.net");
            return new DomainBlockingService.Decision(blocked, domain,
                    blocked ? 1 : null, blocked ? 100 : null, 1, blocked ? "target" : null);
        });

        requestHandler = new RequestHandler(blockedDomainLog, blockingService, deviceService,
                mock(FilterStatisticsService.class), mock(DomainRecordingService.class), recorder);
        channel = new EmbeddedChannel(requestHandler);
    }

    @Test
    void blockedRequestEmitsDnsQueryFilterDecisionWithRuleLikeListProfileAndAbort() {
        String response = request("10.10.10.99 http www.pouet.net -");
        assertEquals("OK message=1,100,www.pouet.net,1,target", response);

        verify(recorder).recordDnsQuery("device:10101099", "www.pouet.net", null, "request-handler");
        verify(recorder).recordFilterDecision("device:10101099", "www.pouet.net", "blocked", "list",
                "target", 100, null, 1, "target", "request-handler");
        verify(recorder).recordAbort("device:10101099", "www.pouet.net", "blocked", "request-handler");
    }

    @Test
    void allowedRequestEmitsDnsQueryAndAllowedDecisionWithoutAbort() {
        String response = request("10.10.10.99 http xkcd.org -");
        assertEquals("ERR", response);

        verify(recorder).recordDnsQuery("device:10101099", "xkcd.org", null, "request-handler");
        verify(recorder).recordFilterDecision("device:10101099", "xkcd.org", "allowed", "list",
                null, null, null, null, null, "request-handler");
        verify(recorder, never()).recordAbort(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void recorderFailureDoesNotBreakProxyHelperResponse() {
        doThrow(new RuntimeException("SECRET_FAILURE")).when(recorder)
                .recordDnsQuery(anyString(), anyString(), any(), anyString());
        String response = request("10.10.10.99 http www.pouet.net -");
        assertEquals("OK message=1,100,www.pouet.net,1,target", response);
    }

    @Test
    void hostnameWithPathAndQueryIsSanitizedByRecorderLayer() {
        String response = request("10.10.10.99 http www.pouet.net/SECRET_PATH?token=SECRET_QUERY -");
        assertEquals("OK message=1,100,www.pouet.net/SECRET_PATH?token=SECRET_QUERY,1,target", response);
        verify(recorder).recordDnsQuery("device:10101099",
                "www.pouet.net/SECRET_PATH?token=SECRET_QUERY", null, "request-handler");
    }

    @Test
    void realRecorderStripsHostnamePathQueryFromRequestFixture() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        Clock clock = Clock.fixed(Instant.parse("2026-12-31T09:00:00Z"), ZoneOffset.UTC);
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "request-handler-event-test");
            t.setDaemon(true);
            return t;
        });
        DeviceEventRecorder real = new DeviceEventRecorder(mock(org.eblocker.server.common.diagnostics.DiagnosticRunStore.class),
                mapper, clock, executor, 100, 2097152L, 50, 120L);
        try {
            org.eblocker.server.common.diagnostics.DiagnosticRun run =
                    new org.eblocker.server.common.diagnostics.DiagnosticRun();
            run.setId("run-000000000000000000000002");
            run.setTool("DEVICE_ANALYSIS");
            run.setDeviceId("device:10101099");
            run.setState(org.eblocker.server.common.diagnostics.DiagnosticRunState.RUNNING);
            run.setStartedAt(clock.instant());
            run.setEndsAt(clock.instant().plusSeconds(600));
            run.setExpiresAt(clock.instant().plusSeconds(3660));
            real.onRunStarted(run);

            DeviceService deviceService = mock(DeviceService.class);
            Device device = new Device();
            device.setId("device:10101099");
            device.setIpAddresses(Collections.singletonList(IpAddress.parse("10.10.10.99")));
            device.setOperatingUser(1);
            when(deviceService.getDeviceByIp(IpAddress.parse("10.10.10.99"))).thenReturn(device);
            DomainBlockingService blockingService = mock(DomainBlockingService.class);
            when(blockingService.isBlocked(any(Device.class), anyString())).thenAnswer(inv ->
                    new DomainBlockingService.Decision(true, inv.getArgument(1), 1, 100, 1, "target"));
            RequestHandler handler = new RequestHandler(mock(BlockedDomainLog.class), blockingService,
                    deviceService, mock(FilterStatisticsService.class), mock(DomainRecordingService.class), real);
            EmbeddedChannel embedded = new EmbeddedChannel(handler);
            embedded.writeInbound("10.10.10.99 http tracker.example/SECRET_PATH?token=SECRET_QUERY -");
            embedded.readOutbound();
            embedded.finishAndReleaseAll();

            String json = mapper.writeValueAsString(real.queryEvents(run, 0, null, null, 100).getEvents());
            assertTrue(json.contains("tracker.example"), json);
            assertFalse(json.contains("SECRET_PATH"), json);
            assertFalse(json.contains("SECRET_QUERY"), json);
        } finally {
            real.shutdown();
            executor.shutdownNow();
        }
    }

    private String request(String query) {
        channel.writeInbound(query);
        channel.checkException();
        String response = channel.readOutbound();
        if (response == null) {
            fail("no response");
        }
        return response.substring(0, response.length() - 1);
    }
}
