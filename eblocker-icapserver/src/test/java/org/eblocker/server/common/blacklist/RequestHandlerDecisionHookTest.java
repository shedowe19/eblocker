package org.eblocker.server.common.blacklist;

import io.netty.channel.embedded.EmbeddedChannel;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RequestHandlerDecisionHookTest {

    private static final String DEVICE_ID = "device:10101099";
    private static final String CLIENT_IP = "10.10.10.99";

    private Device device;
    private DomainBlockingService blockingService;
    private DeviceEventRecorder eventRecorder;
    private FilterDecisionRecorder decisionRecorder;
    private RequestHandler handler;
    private EmbeddedChannel channel;

    @BeforeEach
    void setUp() {
        device = new Device();
        device.setId(DEVICE_ID);
        device.setIpAddresses(Collections.singletonList(IpAddress.parse(CLIENT_IP)));
        device.setOperatingUser(1);
        device.setDomainRecordingEnabled(true);

        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceByIp(IpAddress.parse(CLIENT_IP))).thenReturn(device);
        blockingService = mock(DomainBlockingService.class);
        eventRecorder = mock(DeviceEventRecorder.class);
        decisionRecorder = mock(FilterDecisionRecorder.class);
        handler = new RequestHandler(mock(BlockedDomainLog.class), blockingService, deviceService,
                mock(FilterStatisticsService.class), mock(DomainRecordingService.class),
                eventRecorder, decisionRecorder);
        channel = new EmbeddedChannel(handler);
    }

    @Test
    void dnsListBlockRecordsDnsLayerAndNullRuleIdNotRedirectTargetIp() {
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(true, "www.pouet.net", 1, 100, 1,
                        "10.10.10.1", "list", null, null));

        String response = request("10.10.10.99 dns www.pouet.net -");
        assertEquals("OK message=1,100,www.pouet.net,1,10.10.10.1", response);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.pouet.net"),
                org.mockito.ArgumentMatchers.eq("DNS"), org.mockito.ArgumentMatchers.eq("blocked"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("request-handler"));
        DeviceEventRule rule = ruleCaptor.getValue();
        assertEquals("list", rule.getType());
        assertNull(rule.getRuleId());
        assertEquals(100, rule.getListId());
        assertEquals(1, rule.getProfileId());

        // #99 run-scoped recorder receives exactly one decision without target-as-ruleId.
        verify(eventRecorder, times(1)).recordDnsQuery(DEVICE_ID, "www.pouet.net", null, "request-handler");
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.pouet.net", "blocked",
                "list", null, 100, null, 1, "10.10.10.1", "request-handler");
        verify(eventRecorder, times(1)).recordAbort(DEVICE_ID, "www.pouet.net", "blocked", "request-handler");
    }

    @Test
    void aclCentralAllowRecordsAclLayerAndCentralProvenance() {
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(false, "central.example", 2, null, 1,
                        null, "central", "42", "DEVICE", "central.example"));

        String response = request("10.10.10.99 http central.example -");
        assertEquals("ERR", response);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("central.example"),
                org.mockito.ArgumentMatchers.eq("ACL"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.eq("DEVICE"),
                org.mockito.ArgumentMatchers.eq("request-handler"));
        assertEquals("central", ruleCaptor.getValue().getType());
        assertEquals("42", ruleCaptor.getValue().getRuleId());
        assertEquals("central.example", ruleCaptor.getValue().getListName());
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "central.example", "allowed",
                "central", "42", null, "central.example", 2, null, "request-handler");
        verify(eventRecorder, never()).recordAbort(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void leadingDotHostnameFilterDomainIsForwardedToRecordersWhichNormalizeIt() {
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(true, ".list-alpha.example", 1, 100, 1,
                        "target", "list", null, null));

        String response = request("10.10.10.99 dns list-alpha.example -");
        assertEquals("OK message=1,100,.list-alpha.example,1,target", response);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq(".list-alpha.example"),
                org.mockito.ArgumentMatchers.eq("DNS"), org.mockito.ArgumentMatchers.eq("blocked"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("request-handler"));
        assertEquals("list", ruleCaptor.getValue().getType());
        assertNull(ruleCaptor.getValue().getRuleId());
        assertEquals(100, ruleCaptor.getValue().getListId());
        verify(eventRecorder, times(1)).recordDnsQuery(DEVICE_ID, ".list-alpha.example", null, "request-handler");
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, ".list-alpha.example", "blocked",
                "list", null, 100, null, 1, "target", "request-handler");
        verify(eventRecorder, times(1)).recordAbort(DEVICE_ID, ".list-alpha.example", "blocked",
                "request-handler");
    }

    @Test
    void temporaryExceptionRecordsExceptionProvenanceAndAclLayerForHttps() {
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(false, "exempt.example", null, null, 1,
                        null, "exception", "exc-42", null));

        request("10.10.10.99 https - exempt.example");

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("exempt.example"),
                org.mockito.ArgumentMatchers.eq("ACL"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("request-handler"));
        assertEquals("exception", ruleCaptor.getValue().getType());
        assertEquals("exc-42", ruleCaptor.getValue().getRuleId());
    }

    @Test
    void recordingDisabledSkipsPersistentDecisionButKeepsRunScopedEvent() {
        device.setDomainRecordingEnabled(false);
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(true, "www.pouet.net", 1, 100, 1,
                        "target", "list", null, null));

        request("10.10.10.99 http www.pouet.net -");

        verifyNoInteractions(decisionRecorder);
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.pouet.net", "blocked",
                "list", null, 100, null, 1, "target", "request-handler");
    }

    @Test
    void decisionRecorderFailureIsFailOpenAndDoesNotDuplicateRunEvents() {
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(true, "www.pouet.net", 1, 100, 1,
                        "target", "list", null, null));
        doThrow(new RuntimeException("SECRET_DECISION_FAILURE")).when(decisionRecorder)
                .recordDecision(anyString(), anyString(), anyString(), anyString(), any(), any(), anyString());

        String response = request("10.10.10.99 http www.pouet.net -");
        assertEquals("OK message=1,100,www.pouet.net,1,target", response);
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.pouet.net", "blocked",
                "list", null, 100, null, 1, "target", "request-handler");
    }

    private String request(String line) {
        channel.writeInbound(line);
        channel.checkException();
        String response = channel.readOutbound();
        return response.substring(0, response.length() - 1);
    }
}
