package org.eblocker.server.common.tor;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorPathProbeServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private TorPathProbeService service(TorPathProbeService.DnsProbe dns, TorPathProbeService.TcpProbe tcp,
                                        boolean ipv6Available) {
        return new TorPathProbeService(dns, tcp, () -> ipv6Available, 500, CLOCK,
                "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private ProbeControl control() {
        return new ProbeControl(CLOCK, CLOCK.millis() + 30_000);
    }

    @Test
    void classifiesOverTorDirectBlockedUnsupportedAndFailedRows() {
        TorPathProbeService.DnsProbe dns = (name, type, timeout) -> {
            if ("ipv4.eblocker.org".equals(name) && "A".equals(type)) {
                return "ipv4.eblocker.org. 60 IN A 192.0.2.10\n";
            }
            if ("ipv6.eblocker.org".equals(name) && "AAAA".equals(type)) {
                return "ipv6.eblocker.org. 60 IN AAAA 2001:db8::10\n";
            }
            return "error: timeout";
        };
        TorPathProbeService.TcpProbe tcp = (target, port, family, timeout) -> {
            if ("ipv4".equals(family)) {
                return new TorPathProbeService.TcpProbeResult(true, "direct", null);
            }
            return new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout");
        };
        TorPathProbeService service = service(dns, tcp, true);
        List<TorProbeRow> rows = service.probeFamilies("path", false, control());
        assertEquals(4, rows.size());

        TorProbeRow ipv4Tor = rows.get(0);
        assertEquals("ipv4", ipv4Tor.family);
        assertEquals("tor_dns", ipv4Tor.method);
        assertEquals("tor_path", ipv4Tor.scope);
        assertEquals("over_tor", ipv4Tor.outcome);
        assertEquals(List.of("192.0.2.10"), ipv4Tor.addresses);
        assertFalse(ipv4Tor.directAnswer);
        assertNotNull(ipv4Tor.latencyMs);

        TorProbeRow ipv4Direct = rows.get(1);
        assertEquals("direct_host", ipv4Direct.method);
        assertEquals("host", ipv4Direct.scope);
        assertEquals("direct", ipv4Direct.outcome);
        assertTrue(ipv4Direct.directAnswer);

        TorProbeRow ipv6Tor = rows.get(2);
        assertEquals("over_tor", ipv6Tor.outcome);
        assertEquals(List.of("2001:db8::10"), ipv6Tor.addresses);

        TorProbeRow ipv6Direct = rows.get(3);
        assertEquals("blocked", ipv6Direct.outcome);
        assertEquals("timeout", ipv6Direct.reason);
    }

    @Test
    void reportsIpv6UnsupportedWhenUnavailableAndDnsFailures() {
        TorPathProbeService service = service((name, type, timeout) -> "error: unreachable",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "unsupported", "no_address"),
                false);
        List<TorProbeRow> rows = service.probeFamilies("path", false, control());
        assertEquals(4, rows.size());
        assertEquals("failed", rows.get(0).outcome);
        assertEquals("unreachable", rows.get(0).reason);
        assertEquals("unsupported", rows.get(1).outcome);
        assertEquals("unsupported", rows.get(2).outcome);
        assertEquals("ipv6_unavailable", rows.get(2).reason);
        assertEquals("tor_dns", rows.get(2).method);
        assertEquals("unsupported", rows.get(3).outcome);
    }

    @Test
    void strictAbortTreatsAnyTorDnsAnswerAsUnexpectedDirectAnswerAndErrorsAsBlocked() {
        TorPathProbeService.DnsProbe answering = (name, type, timeout) -> "2001:db8::1 60 IN AAAA 2001:db8::1\n";
        TorPathProbeService service = service(answering,
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(true, "direct", null),
                true);
        List<TorProbeRow> rows = service.probeFamilies("strict_abort", true, control());
        TorProbeRow ipv6Tor = rows.get(2);
        assertEquals("strict_abort", ipv6Tor.phase);
        assertEquals("direct", ipv6Tor.outcome);
        assertTrue(ipv6Tor.directAnswer);
        assertEquals("unexpected_answer", ipv6Tor.reason);

        TorPathProbeService blocked = service((name, type, timeout) -> "error: timeout",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                true);
        List<TorProbeRow> blockedRows = blocked.probeFamilies("strict_abort", true, control());
        assertEquals("blocked", blockedRows.get(0).outcome);
        assertFalse(blockedRows.get(0).directAnswer);
        assertEquals("timeout", blockedRows.get(0).reason);
    }

    @Test
    void respectsAbortAndTimeoutBetweenProbes() {
        AtomicBoolean aborted = new AtomicBoolean(false);
        ProbeControl control = new ProbeControl(CLOCK, CLOCK.millis() + 30_000);
        control.requestAbort("cancel");
        TorPathProbeService service = service((name, type, timeout) -> "1.0.0.0 60 IN A 192.0.2.1\n",
                (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(true, "direct", null),
                true);
        List<TorProbeRow> rows = service.probeFamilies("path", false, control);
        assertEquals(1, rows.size());
        assertEquals("failed", rows.get(0).outcome);
        assertEquals("aborted", rows.get(0).reason);
    }

    @Test
    void passesRemainingProbeBudgetToDnsAndTcpProbes() {
        int[] dnsTimeout = new int[1];
        int[] tcpTimeout = new int[1];
        TorPathProbeService service = new TorPathProbeService((name, type, timeout) -> {
            dnsTimeout[0] = timeout;
            return "error: timeout";
        }, (target, port, family, timeout) -> {
            tcpTimeout[0] = timeout;
            return new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout");
        }, () -> true, 2000, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
        ProbeControl control = new ProbeControl(CLOCK, CLOCK.millis() + 300);
        service.probeFamilies("path", false, control);
        assertTrue(dnsTimeout[0] >= 50 && dnsTimeout[0] <= 300, "dns timeout=" + dnsTimeout[0]);
        assertTrue(tcpTimeout[0] >= 50 && tcpTimeout[0] <= 300, "tcp timeout=" + tcpTimeout[0]);
    }

    @Test
    void parsesDnsOutputAndClampsTimeout() {
        assertEquals(List.of("192.0.2.1", "2001:db8::1"), TorPathProbeService.parseDnsAddresses(
                "example.com. 60 IN A 192.0.2.1\nexample.com. 60 IN AAAA 2001:db8::1\n"));
        assertTrue(TorPathProbeService.parseDnsAddresses("no records").isEmpty());
        assertTrue(TorPathProbeService.parseDnsAddresses("error: timeout").isEmpty());
        assertEquals(2000L, TorPathProbeService.clampTimeout(-1));
        assertEquals(250L, TorPathProbeService.clampTimeout(10));
        assertEquals(10000L, TorPathProbeService.clampTimeout(999999));
    }
}
