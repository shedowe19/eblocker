package org.eblocker.server.common.tor;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorDeviceLeakProbeServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private Device deviceWithIps(String... ips) {
        Device device = new Device();
        device.setId("device-1");
        device.setEnabled(true);
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        device.setIpAddresses(java.util.Arrays.stream(ips).map(IpAddress::parse).toList());
        return device;
    }

    private TorDeviceLeakProbeService service(DeviceService deviceService,
                                              TorDeviceProbeService helper,
                                              String eblockerIp4,
                                              String eblockerIp6,
                                              boolean ipv6Available,
                                              String endpointIp4,
                                              String endpointIp6) {
        TorDeviceLeakProbeService.NetworkContext network = new TorDeviceLeakProbeService.NetworkContext() {
            @Override
            public String eblockerIp4() {
                return eblockerIp4;
            }

            @Override
            public String eblockerIp6() {
                return eblockerIp6;
            }

            @Override
            public boolean ipv6Available() {
                return ipv6Available;
            }
        };
        return service(deviceService, helper, network,
                TorDeviceLeakProbeService.Resolution.of(endpointIp4),
                TorDeviceLeakProbeService.Resolution.of(endpointIp6),
                (eb4, eb6, endpoint4, endpoint6) -> { });
    }

    private TorDeviceLeakProbeService service(DeviceService deviceService,
                                              TorDeviceProbeService helper,
                                              TorDeviceLeakProbeService.NetworkContext network,
                                              TorDeviceLeakProbeService.Resolution endpointIp4,
                                              TorDeviceLeakProbeService.Resolution endpointIp6,
                                              TorDeviceLeakProbeService.TargetAllowlistWriter writer) {
        TorDeviceLeakProbeService.EndpointResolver resolver = new TorDeviceLeakProbeService.EndpointResolver() {
            @Override
            public TorDeviceLeakProbeService.Resolution resolveIpv4() {
                return endpointIp4;
            }

            @Override
            public TorDeviceLeakProbeService.Resolution resolveIpv6() {
                return endpointIp6;
            }
        };
        return new TorDeviceLeakProbeService(deviceService, helper, network, resolver, writer, CLOCK, 500);
    }

    private ProbeControl control() {
        return new ProbeControl(CLOCK, CLOCK.millis() + 30_000);
    }

    @Test
    void mapsDnsAndTcpOutcomesWithDeviceIdentityAndDirectAnswerFlags() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = deviceWithIps("192.168.1.50", "2001:db8::50");
        when(deviceService.getDeviceById("device-1")).thenReturn(device);
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        when(helper.probeV4(eq("192.168.1.50"), eq("192.168.1.1"), eq(53), anyInt(), eq("dns")))
                .thenReturn(new TorDeviceProbeService.HelperResult("answer", 11L,
                        List.of("192.0.2.10"), null, false, 0));
        when(helper.probeV4(eq("192.168.1.50"), eq("192.0.2.10"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(new TorDeviceProbeService.HelperResult("connected", 13L, null, null, false, 0));
        when(helper.probeV6(eq("2001:db8::50"), eq("2001:db8::1"), eq(53), anyInt(), eq("dns")))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused_dns", 5L, null, null, false, 0));
        when(helper.probeV6(eq("2001:db8::50"), eq("2001:db8::20"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(new TorDeviceProbeService.HelperResult("timeout", 501L, null, null, false, 0));

        TorDeviceLeakProbeService service = service(deviceService, helper,
                "192.168.1.1", "2001:db8::1", true, "192.0.2.10", "2001:db8::20");
        TorDeviceLeakProbeService.ProbeOutcome outcome = service.probe("device-1", "strict_abort", control());
        assertTrue(outcome.available);
        assertFalse(outcome.ipv6Unsupported);
        assertEquals(4, outcome.rows.size());

        TorProbeRow dns4 = outcome.rows.get(0);
        assertEquals("strict_abort", dns4.phase);
        assertEquals("device", dns4.scope);
        assertEquals("device_dns", dns4.method);
        assertEquals("ipv4", dns4.family);
        assertEquals("ipv4.eblocker.org", dns4.target);
        assertEquals("direct", dns4.outcome);
        assertTrue(dns4.directAnswer);
        assertEquals(List.of("192.0.2.10"), dns4.addresses);
        assertEquals(11L, dns4.latencyMs);

        TorProbeRow tcp4 = outcome.rows.get(1);
        assertEquals("device_tcp", tcp4.method);
        assertEquals("ipv4", tcp4.family);
        assertEquals("direct", tcp4.outcome);
        assertTrue(tcp4.directAnswer);
        assertEquals(13L, tcp4.latencyMs);

        TorProbeRow dns6 = outcome.rows.get(2);
        assertEquals("device_dns", dns6.method);
        assertEquals("ipv6", dns6.family);
        assertEquals("ipv6.eblocker.org", dns6.target);
        assertEquals("blocked", dns6.outcome);
        assertEquals("refused", dns6.reason);
        assertFalse(dns6.directAnswer);

        TorProbeRow tcp6 = outcome.rows.get(3);
        assertEquals("device_tcp", tcp6.method);
        assertEquals("blocked", tcp6.outcome);
        assertEquals("timeout", tcp6.reason);
        assertFalse(tcp6.directAnswer);
    }

    @Test
    void reportsIpv6UnsupportedRowsWhenNoIpv6OrNoDeviceIpv6() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = deviceWithIps("192.168.1.50");
        when(deviceService.getDeviceById("device-1")).thenReturn(device);
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        when(helper.probeV4(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused_dns", 4L, null, null, false, 0));
        // TCP v4 also returns refused_dns -> mapped failed invalid_response; override specific TCP call.
        when(helper.probeV4(eq("192.168.1.50"), eq("192.0.2.10"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused", 4L, null, null, false, 0));

        TorDeviceLeakProbeService service = service(deviceService, helper,
                "192.168.1.1", "2001:db8::1", true, "192.0.2.10", "2001:db8::20");
        TorDeviceLeakProbeService.ProbeOutcome outcome = service.probe("device-1", "strict_abort", control());
        assertTrue(outcome.available);
        assertTrue(outcome.ipv6Unsupported);
        assertEquals(4, outcome.rows.size());
        assertEquals("blocked", outcome.rows.get(0).outcome);
        assertEquals("blocked", outcome.rows.get(1).outcome);
        for (TorProbeRow row : outcome.rows.subList(2, 4)) {
            assertEquals("unsupported", row.outcome);
            assertEquals("ipv6_unavailable", row.reason);
            assertFalse(row.directAnswer);
            assertEquals("device", row.scope);
            assertEquals("ipv6", row.family);
        }
        verify(helper, never()).probeV6(anyString(), anyString(), anyInt(), anyInt(), anyString());
    }

    @Test
    void helperUnavailableProducesUnsupportedRowsAndNeverInvokesProbe() {
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById("device-1")).thenReturn(deviceWithIps("192.168.1.50"));
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(false);

        TorDeviceLeakProbeService service = service(deviceService, helper,
                "192.168.1.1", "2001:db8::1", true, "192.0.2.10", "2001:db8::20");
        assertFalse(service.isAvailable());
        TorDeviceLeakProbeService.ProbeOutcome outcome = service.probe("device-1", "strict_abort", control());
        assertFalse(outcome.available);
        assertEquals(4, outcome.rows.size());
        for (TorProbeRow row : outcome.rows) {
            assertEquals("unsupported", row.outcome);
            assertEquals("probe_helper_unavailable", row.reason);
            assertEquals("device", row.scope);
            assertFalse(row.directAnswer);
        }
        verify(helper, never()).probeV4(anyString(), anyString(), anyInt(), anyInt(), anyString());
        verify(helper, never()).probeV6(anyString(), anyString(), anyInt(), anyInt(), anyString());
    }

    @Test
    void helperTimeoutCrashMalformedOutputBecomeFailedRows() {
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById("device-1")).thenReturn(deviceWithIps("192.168.1.50", "2001:db8::50"));
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        when(helper.probeV4(eq("192.168.1.50"), eq("192.168.1.1"), eq(53), anyInt(), eq("dns")))
                .thenReturn(TorDeviceProbeService.HelperResult.error("timeout", true, 124));
        when(helper.probeV4(eq("192.168.1.50"), eq("192.0.2.10"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(TorDeviceProbeService.HelperResult.error("helper_failed", false, 3));
        when(helper.probeV6(eq("2001:db8::50"), eq("2001:db8::1"), eq(53), anyInt(), eq("dns")))
                .thenReturn(TorDeviceProbeService.HelperResult.error("invalid_output", false, 0));

        TorDeviceLeakProbeService service = service(deviceService, helper,
                "192.168.1.1", "2001:db8::1", true, "192.0.2.10", "2001:db8::20");
        TorDeviceLeakProbeService.ProbeOutcome outcome = service.probe("device-1", "strict_abort", control());
        assertTrue(outcome.available);
        assertEquals("failed", outcome.rows.get(0).outcome);
        assertEquals("helper_timeout", outcome.rows.get(0).reason);
        assertEquals("failed", outcome.rows.get(1).outcome);
        assertEquals("probe_helper_failed", outcome.rows.get(1).reason);
        assertEquals("failed", outcome.rows.get(2).outcome);
        assertEquals("invalid_output", outcome.rows.get(2).reason);
        assertFalse(outcome.rows.get(0).directAnswer);
    }

    @Test
    void budgetsTimeoutFromProbeControlAndHonorsAbort() {
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById("device-1")).thenReturn(deviceWithIps("192.168.1.50", "2001:db8::50"));
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        AtomicInteger seenTimeout = new AtomicInteger();
        when(helper.probeV4(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenAnswer(inv -> {
                    seenTimeout.set(inv.getArgument(3));
                    return new TorDeviceProbeService.HelperResult("refused_dns", 1L, null, null, false, 0);
                });
        when(helper.probeV6(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(new TorDeviceProbeService.HelperResult("timeout_dns", 1L, null, null, false, 0));
        TorDeviceLeakProbeService service = service(deviceService, helper,
                "192.168.1.1", "2001:db8::1", true, "192.0.2.10", "2001:db8::20");
        ProbeControl shortBudget = new ProbeControl(CLOCK, CLOCK.millis() + 120);
        service.probe("device-1", "strict_abort", shortBudget);
        assertTrue(seenTimeout.get() >= 50 && seenTimeout.get() <= 120, "timeout=" + seenTimeout.get());

        ProbeControl aborted = control();
        aborted.requestAbort("cancel");
        TorDeviceLeakProbeService.ProbeOutcome stopped = service.probe("device-1", "strict_abort", aborted);
        assertEquals(4, stopped.rows.size());
        for (TorProbeRow row : stopped.rows) {
            assertEquals("failed", row.outcome);
            assertEquals("aborted", row.reason);
            assertFalse(row.directAnswer);
        }
        verify(helper, never()).probeV4("192.168.1.50", "192.0.2.10", 443, 120, "tcp");
    }

    @Test
    void localSendErrorsAndUnexpectedDnsAnswersAreFailedNotBlockedEvidence() {
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById("device-1")).thenReturn(deviceWithIps("192.168.1.50", "2001:db8::50"));
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        when(helper.probeV4(eq("192.168.1.50"), eq("192.168.1.1"), eq(53), anyInt(), eq("dns")))
                .thenReturn(new TorDeviceProbeService.HelperResult("no_route", 1L, null, null, false, 0));
        when(helper.probeV4(eq("192.168.1.50"), eq("192.0.2.10"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(new TorDeviceProbeService.HelperResult("send_failed", 1L, null, null, false, 0));
        when(helper.probeV6(eq("2001:db8::50"), eq("2001:db8::1"), eq(53), anyInt(), eq("dns")))
                .thenReturn(new TorDeviceProbeService.HelperResult("unexpected_answer", 1L, null, null, false, 0));
        when(helper.probeV6(eq("2001:db8::50"), eq("2001:db8::20"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(new TorDeviceProbeService.HelperResult("servfail", 1L, null, null, false, 0));

        TorDeviceLeakProbeService service = service(deviceService, helper,
                "192.168.1.1", "2001:db8::1", true, "192.0.2.10", "2001:db8::20");
        TorDeviceLeakProbeService.ProbeOutcome outcome = service.probe("device-1", "strict_abort", control());
        assertEquals("failed", outcome.rows.get(0).outcome);
        assertEquals("no_route", outcome.rows.get(0).reason);
        assertEquals("failed", outcome.rows.get(1).outcome);
        assertEquals("send_failed", outcome.rows.get(1).reason);
        assertEquals("failed", outcome.rows.get(2).outcome);
        assertEquals("unexpected_answer", outcome.rows.get(2).reason);
        assertEquals("failed", outcome.rows.get(3).outcome);
        assertEquals("servfail", outcome.rows.get(3).reason);
        for (TorProbeRow row : outcome.rows) {
            assertNotEquals("blocked", row.outcome);
            assertFalse(row.directAnswer);
        }
    }

    @Test
    void endpointResolutionFailureFailsClosedInsteadOfIpv6Unsupported() {
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById("device-1")).thenReturn(deviceWithIps("192.168.1.50", "2001:db8::50"));
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        when(helper.probeV4(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused_dns", 1L, null, null, false, 0));
        when(helper.probeV4(eq("192.168.1.50"), eq("192.0.2.10"), eq(443), anyInt(), eq("tcp")))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused", 1L, null, null, false, 0));
        when(helper.probeV6(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused_dns", 1L, null, null, false, 0));

        TorDeviceLeakProbeService.NetworkContext network = new TorDeviceLeakProbeService.NetworkContext() {
            @Override
            public String eblockerIp4() {
                return "192.168.1.1";
            }

            @Override
            public String eblockerIp6() {
                return "2001:db8::1";
            }

            @Override
            public boolean ipv6Available() {
                return true;
            }
        };
        TorDeviceLeakProbeService failedService = service(deviceService, helper, network,
                TorDeviceLeakProbeService.Resolution.resolved("192.0.2.10"),
                TorDeviceLeakProbeService.Resolution.failed(),
                (a, b, c, d) -> { });
        TorDeviceLeakProbeService.ProbeOutcome failed = failedService.probe("device-1", "strict_abort", control());
        assertFalse(failed.ipv6Unsupported);
        assertEquals(4, failed.rows.size());
        assertEquals("failed", failed.rows.get(3).outcome);
        assertEquals("endpoint_unresolved", failed.rows.get(3).reason);
        assertEquals("blocked", failed.rows.get(2).outcome);

        TorDeviceLeakProbeService noRecordService = service(deviceService, helper, network,
                TorDeviceLeakProbeService.Resolution.resolved("192.0.2.10"),
                TorDeviceLeakProbeService.Resolution.noRecord(),
                (a, b, c, d) -> { });
        TorDeviceLeakProbeService.ProbeOutcome noRecord = noRecordService.probe("device-1", "strict_abort", control());
        assertTrue(noRecord.ipv6Unsupported);
        assertEquals("unsupported", noRecord.rows.get(2).outcome);
        assertEquals("unsupported", noRecord.rows.get(3).outcome);
        assertEquals("ipv6_unavailable", noRecord.rows.get(2).reason);

        TorDeviceLeakProbeService ipv4FailedService = service(deviceService, helper, network,
                TorDeviceLeakProbeService.Resolution.failed(),
                TorDeviceLeakProbeService.Resolution.resolved("2001:db8::20"),
                (a, b, c, d) -> { });
        TorDeviceLeakProbeService.ProbeOutcome ipv4Failed = ipv4FailedService.probe("device-1", "strict_abort", control());
        assertEquals("failed", ipv4Failed.rows.get(1).outcome);
        assertEquals("endpoint_unresolved", ipv4Failed.rows.get(1).reason);
        assertEquals("blocked", ipv4Failed.rows.get(0).outcome);
    }

    @Test
    void prepareSnapshotsEndpointResolutionAndAllowlistFailureFailsClosed() {
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById("device-1")).thenReturn(deviceWithIps("192.168.1.50", "2001:db8::50"));
        TorDeviceProbeService helper = mock(TorDeviceProbeService.class);
        when(helper.ensureReady()).thenReturn(true);
        when(helper.probeV4(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused_dns", 1L, null, null, false, 0));
        when(helper.probeV6(anyString(), anyString(), anyInt(), anyInt(), anyString()))
                .thenReturn(new TorDeviceProbeService.HelperResult("refused_dns", 1L, null, null, false, 0));
        TorDeviceLeakProbeService.NetworkContext network = new TorDeviceLeakProbeService.NetworkContext() {
            @Override
            public String eblockerIp4() {
                return "192.168.1.1";
            }

            @Override
            public String eblockerIp6() {
                return "2001:db8::1";
            }

            @Override
            public boolean ipv6Available() {
                return true;
            }
        };
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        TorDeviceLeakProbeService.EndpointResolver mutableResolver = new TorDeviceLeakProbeService.EndpointResolver() {
            @Override
            public TorDeviceLeakProbeService.Resolution resolveIpv4() {
                return TorDeviceLeakProbeService.Resolution.resolved("192.0.2.10");
            }

            @Override
            public TorDeviceLeakProbeService.Resolution resolveIpv6() {
                calls.incrementAndGet();
                return TorDeviceLeakProbeService.Resolution.resolved("2001:db8::20");
            }
        };
        java.util.concurrent.atomic.AtomicReference<String> writtenEndpoint = new java.util.concurrent.atomic.AtomicReference<>();
        TorDeviceLeakProbeService service = new TorDeviceLeakProbeService(deviceService, helper, network,
                mutableResolver,
                (eb4, eb6, ep4, ep6) -> writtenEndpoint.set(ep4 + "|" + ep6),
                CLOCK, 500);
        TorDeviceLeakProbeService.PreparedProbe prepared = service.prepare("device-1", "strict_abort");
        assertEquals(1, calls.get());
        assertEquals("192.0.2.10|2001:db8::20", writtenEndpoint.get(),
                "allowlist must be written during prepare before interrupt/helper use");
        TorDeviceLeakProbeService.ProbeOutcome outcome = service.probe(prepared, control());
        assertEquals(1, calls.get(), "probe must use the pre-resolved snapshot");
        assertEquals("192.0.2.10|2001:db8::20", writtenEndpoint.get());
        assertEquals(4, outcome.rows.size());

        TorDeviceLeakProbeService failingAllowlist = new TorDeviceLeakProbeService(deviceService, helper, network,
                mutableResolver,
                (eb4, eb6, ep4, ep6) -> {
                    throw new java.io.IOException("disk full");
                },
                CLOCK, 500);
        TorDeviceLeakProbeService.ProbeOutcome failed = failingAllowlist.probe(
                failingAllowlist.prepare("device-1", "strict_abort"), control());
        assertEquals(4, failed.rows.size());
        for (TorProbeRow row : failed.rows) {
            assertEquals("failed", row.outcome);
            assertEquals("target_allowlist_unavailable", row.reason);
        }
    }

}
