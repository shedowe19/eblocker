package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.network.NetworkServices;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Host-side path probes against eBlocker-owned endpoints
 * ({@code ipv4.eblocker.org}/{@code ipv6.eblocker.org}) only. No user
 * destination data and no external leak-check services are contacted.
 *
 * <p>Scope markers are honest: DNS is probed over Tor's local DNSPort
 * ({@code 127.0.0.1:9053}, {@code scope=tor_path}); TCP-over-Tor is probed via
 * Tor's loopback HTTPTunnelPort CONNECT interface ({@code method=tor_transport},
 * {@code scope=tor_path}) when configured; direct TCP connectivity is probed
 * from the eBlocker host itself ({@code scope=host}). Device-bound egress
 * probing uses the dedicated netns/veth helper in strict-abort mode and is
 * reported separately with {@code scope=device}.</p>
 */
@Singleton
public class TorPathProbeService {

    public static final String TARGET_IPV4 = "ipv4.eblocker.org";
    public static final String TARGET_IPV6 = "ipv6.eblocker.org";
    public static final int PROBE_TCP_PORT = 443;
    public static final String SCOPE_TOR_PATH = "tor_path";
    public static final String SCOPE_HOST = "host";
    public static final String SCOPE_DEVICE = "device";
    public static final String METHOD_TOR_DNS = "tor_dns";
    public static final String METHOD_TOR_TRANSPORT = "tor_transport";
    public static final String METHOD_DIRECT_HOST = "direct_host";
    public static final String METHOD_DEVICE_DNS = "device_dns";
    public static final String METHOD_DEVICE_TCP = "device_tcp";

    public static final String OUTCOME_OVER_TOR = "over_tor";
    public static final String OUTCOME_DIRECT = "direct";
    public static final String OUTCOME_BLOCKED = "blocked";
    public static final String OUTCOME_UNSUPPORTED = "unsupported";
    public static final String OUTCOME_FAILED = "failed";

    public static final long DEFAULT_TIMEOUT_MILLIS = 2000L;
    public static final long MIN_TIMEOUT_MILLIS = 250L;
    public static final long MAX_TIMEOUT_MILLIS = 10000L;

    public interface DnsProbe {
        String query(String name, String type, int timeoutMillis);
    }

    public interface TcpProbe {
        TcpProbeResult connect(String target, int port, String family, int timeoutMillis);
    }

    public interface TorTransportProbe {
        TcpProbeResult connect(String target, int port, int timeoutMillis);
    }

    public static final class TcpProbeResult {
        public final boolean connected;
        public final String outcome;
        public final String reason;

        public TcpProbeResult(boolean connected, String outcome, String reason) {
            this.connected = connected;
            this.outcome = outcome;
            this.reason = reason;
        }
    }

    private final DnsProbe dnsProbe;
    private final TcpProbe tcpProbe;
    private final TorTransportProbe torTransportProbe;
    private final BooleanSupplier ipv6Available;
    private final int timeoutMillis;
    private final Clock clock;

    public TorPathProbeService(@Named("tor.probe.timeout.millis") long timeoutMillis,
                               @Named("tor.dns.port") int torDnsPort,
                               NetworkServices networkServices) {
        this(timeoutMillis, torDnsPort, networkServices, null);
    }

    @Inject
    public TorPathProbeService(@Named("tor.probe.timeout.millis") long timeoutMillis,
                               @Named("tor.dns.port") int torDnsPort,
                               NetworkServices networkServices,
                               TorTcpEgressProbeService tcpEgressProbeService) {
        this(new DefaultDnsProbe(torDnsPort),
                new DefaultTcpProbe((int) clampTimeout(timeoutMillis)),
                tcpEgressProbeService != null && tcpEgressProbeService.isAvailable()
                        ? tcpEgressProbeService::probe : null,
                () -> {
                    try {
                        NetworkConfiguration configuration = networkServices != null
                                ? networkServices.getCurrentNetworkConfiguration() : null;
                        return configuration != null && configuration.isGlobalIp6AddressAvailable();
                    } catch (RuntimeException e) {
                        return false;
                    }
                },
                (int) clampTimeout(timeoutMillis),
                Clock.systemUTC(),
                TARGET_IPV4,
                TARGET_IPV6);
    }

    public TorPathProbeService(DnsProbe dnsProbe,
                               TcpProbe tcpProbe,
                               BooleanSupplier ipv6Available,
                               int timeoutMillis,
                               Clock clock,
                               String targetIpv4,
                               String targetIpv6) {
        this(dnsProbe, tcpProbe, null, ipv6Available, timeoutMillis, clock, targetIpv4, targetIpv6);
    }

    public TorPathProbeService(DnsProbe dnsProbe,
                               TcpProbe tcpProbe,
                               TorTransportProbe torTransportProbe,
                               BooleanSupplier ipv6Available,
                               int timeoutMillis,
                               Clock clock,
                               String targetIpv4,
                               String targetIpv6) {
        this.dnsProbe = dnsProbe;
        this.tcpProbe = tcpProbe;
        this.torTransportProbe = torTransportProbe;
        this.ipv6Available = ipv6Available != null ? ipv6Available : () -> false;
        this.timeoutMillis = (int) clampTimeout(timeoutMillis);
        this.clock = clock != null ? clock : Clock.systemUTC();
        // targetIpv6 is a fixed constant in production; keep constructor symmetrical for tests.
        this.targetOverrides = new String[]{targetIpv4, targetIpv6};
    }

    private final String[] targetOverrides;

    public static long clampTimeout(long value) {
        if (value <= 0) {
            return DEFAULT_TIMEOUT_MILLIS;
        }
        return Math.max(MIN_TIMEOUT_MILLIS, Math.min(MAX_TIMEOUT_MILLIS, value));
    }

    public List<TorProbeRow> probeFamilies(String phase, boolean strictAbort, ProbeControl control) {
        List<TorProbeRow> rows = new ArrayList<>();
        String[] families = {"ipv4", "ipv6"};
        for (String family : families) {
            String target = "ipv4".equals(family) ? targetOverrides[0] : targetOverrides[1];
            boolean familyUnsupported = "ipv6".equals(family) && !ipv6Available.getAsBoolean();
            if (familyUnsupported) {
                rows.add(unsupportedRow(phase, family, target, METHOD_TOR_DNS, SCOPE_TOR_PATH,
                        strictAbort, "ipv6_unavailable"));
                rows.add(unsupportedRow(phase, family, target, METHOD_DIRECT_HOST, SCOPE_HOST,
                        strictAbort, "ipv6_unavailable"));
                continue;
            }
            rows.add(dnsRow(phase, family, target, strictAbort, control));
            if (stop(control)) {
                break;
            }
            rows.add(tcpRow(phase, family, target, strictAbort, control));
            if (stop(control)) {
                break;
            }
        }
        if (torTransportProbe != null && !stop(control)) {
            rows.add(torTransportRow(phase, strictAbort, control));
        }
        return rows;
    }

    private boolean stop(ProbeControl control) {
        return control != null && control.shouldStop();
    }

    private int boundedTimeout(ProbeControl control) {
        long budget = timeoutMillis;
        if (control != null) {
            budget = Math.min(budget, Math.max(1L, control.remainingMillis()));
            budget = Math.min(budget, Math.max(1L, control.remainingHardMillis()));
        }
        return (int) Math.max(50L, Math.min(Integer.MAX_VALUE, budget));
    }

    private TorProbeRow unsupportedRow(String phase, String family, String target, String method,
                                       String scope, boolean strictAbort, String reason) {
        TorProbeRow row = baseRow(phase, family, target, method, scope, strictAbort);
        row.outcome = OUTCOME_UNSUPPORTED;
        row.reason = reason;
        row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
        row.directAnswer = false;
        return row;
    }

    private TorProbeRow stoppedRow(String phase, String family, String target, String method,
                                   String scope, boolean strictAbort, ProbeControl control) {
        TorProbeRow row = baseRow(phase, family, target, method, scope, strictAbort);
        row.outcome = OUTCOME_FAILED;
        String reason = control != null && control.isTimedOut() ? "timeout" : "aborted";
        row.reason = reason;
        row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
        row.directAnswer = false;
        return row;
    }

    private TorProbeRow baseRow(String phase, String family, String target, String method,
                                String scope, boolean strictAbort) {
        TorProbeRow row = new TorProbeRow();
        row.phase = phase;
        row.family = family;
        row.target = target;
        row.method = method;
        row.scope = scope;
        row.at = clock.instant().toString();
        return row;
    }

    private TorProbeRow dnsRow(String phase, String family, String target, boolean strictAbort,
                               ProbeControl control) {
        if (stop(control)) {
            return stoppedRow(phase, family, target, METHOD_TOR_DNS, SCOPE_TOR_PATH, strictAbort, control);
        }
        TorProbeRow row = baseRow(phase, family, target, METHOD_TOR_DNS, SCOPE_TOR_PATH, strictAbort);
        String type = "ipv4".equals(family) ? "A" : "AAAA";
        int queryTimeout = boundedTimeout(control);
        long startNanos = System.nanoTime();
        String output;
        try {
            output = dnsProbe.query(target, type, queryTimeout);
        } catch (RuntimeException e) {
            output = "error: unreachable";
        }
        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        row.durationMs = durationMs;
        row.latencyMs = durationMs;
        applyDnsOutput(row, output, strictAbort);
        return row;
    }

    void applyDnsOutput(TorProbeRow row, String output, boolean strictAbort) {
        String trimmed = output == null ? "" : output.trim();
        List<String> addresses = parseDnsAddresses(trimmed);
        if (!addresses.isEmpty()) {
            row.addresses = addresses;
            if (strictAbort) {
                // Any answer while the Tor path is supposed to be interrupted is
                // reported as an unexpected direct answer, never ignored.
                row.outcome = OUTCOME_DIRECT;
                row.reason = "unexpected_answer";
                row.detailKey = "adminconsole.doctor.tor.probe.detail.unexpected_answer";
                row.directAnswer = true;
            } else {
                row.outcome = OUTCOME_OVER_TOR;
                row.reason = null;
                row.directAnswer = false;
            }
            return;
        }
        if (trimmed.startsWith("error:")) {
            String code = trimmed.substring("error:".length()).trim().toLowerCase(Locale.ROOT);
            String reason;
            if (code.contains("timeout")) {
                reason = "timeout";
            } else if (code.contains("unreachable")) {
                reason = "unreachable";
            } else if (code.contains("servfail")) {
                reason = "servfail";
            } else if (code.contains("refused")) {
                reason = "refused";
            } else if (code.contains("nxdomain")) {
                reason = "nxdomain";
            } else {
                reason = "invalid_response";
            }
            row.reason = reason;
            row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
            if (strictAbort) {
                row.outcome = OUTCOME_BLOCKED;
                row.directAnswer = false;
            } else {
                row.outcome = OUTCOME_FAILED;
                row.directAnswer = false;
            }
            return;
        }
        if (trimmed.isEmpty() || "no records".equalsIgnoreCase(trimmed)) {
            row.outcome = OUTCOME_UNSUPPORTED;
            row.reason = "no_addresses";
            row.detailKey = "adminconsole.doctor.tor.probe.detail.no_addresses";
            row.directAnswer = false;
            return;
        }
        row.outcome = OUTCOME_FAILED;
        row.reason = "invalid_response";
        row.detailKey = "adminconsole.doctor.tor.probe.detail.invalid_response";
        row.directAnswer = false;
    }

    static List<String> parseDnsAddresses(String output) {
        List<String> addresses = new ArrayList<>();
        if (output == null || output.isEmpty()) {
            return addresses;
        }
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("error:")) {
                continue;
            }
            String[] tokens = trimmed.split("\\s+");
            if (tokens.length >= 5 && ("IN".equalsIgnoreCase(tokens[2]) || "IN".equalsIgnoreCase(tokens[1]))) {
                String type = tokens.length >= 5 ? tokens[3] : "";
                if ("A".equalsIgnoreCase(type) || "AAAA".equalsIgnoreCase(type)) {
                    String data = tokens[tokens.length - 1];
                    if (data.matches("[0-9a-fA-F:.]+") && !addresses.contains(data)) {
                        addresses.add(data);
                        if (addresses.size() >= 8) {
                            break;
                        }
                    }
                }
            }
        }
        return addresses;
    }

    private TorProbeRow tcpRow(String phase, String family, String target, boolean strictAbort,
                               ProbeControl control) {
        if (stop(control)) {
            return stoppedRow(phase, family, target, METHOD_DIRECT_HOST, SCOPE_HOST, strictAbort, control);
        }
        TorProbeRow row = baseRow(phase, family, target, METHOD_DIRECT_HOST, SCOPE_HOST, strictAbort);
        long startNanos = System.nanoTime();
        int timeout = boundedTimeout(control);
        TcpProbeResult result;
        try {
            result = tcpProbe.connect(target, PROBE_TCP_PORT, family, timeout);
        } catch (RuntimeException e) {
            result = new TcpProbeResult(false, OUTCOME_FAILED, "probe_error");
        }
        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        row.durationMs = durationMs;
        row.latencyMs = durationMs;
        if (result == null) {
            row.outcome = OUTCOME_FAILED;
            row.reason = "probe_error";
            row.detailKey = "adminconsole.doctor.tor.probe.detail.probe_error";
            row.directAnswer = false;
            return row;
        }
        row.outcome = result.outcome;
        row.reason = result.reason;
        row.detailKey = result.reason != null
                ? "adminconsole.doctor.tor.probe.detail." + result.reason : null;
        row.directAnswer = OUTCOME_DIRECT.equals(result.outcome);
        return row;
    }

    private TorProbeRow torTransportRow(String phase, boolean strictAbort, ProbeControl control) {
        String target = targetOverrides[0];
        if (stop(control)) {
            return stoppedRow(phase, "ipv4", target, METHOD_TOR_TRANSPORT, SCOPE_TOR_PATH, strictAbort, control);
        }
        TorProbeRow row = baseRow(phase, "ipv4", target, METHOD_TOR_TRANSPORT, SCOPE_TOR_PATH, strictAbort);
        long startNanos = System.nanoTime();
        int timeout = boundedTimeout(control);
        TcpProbeResult result;
        try {
            result = torTransportProbe.connect(target, PROBE_TCP_PORT, timeout);
        } catch (RuntimeException e) {
            result = new TcpProbeResult(false, OUTCOME_FAILED, "probe_error");
        }
        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        row.durationMs = durationMs;
        row.latencyMs = durationMs;
        if (result == null) {
            row.outcome = OUTCOME_FAILED;
            row.reason = "probe_error";
            row.detailKey = "adminconsole.doctor.tor.probe.detail.probe_error";
            row.directAnswer = false;
            return row;
        }
        row.outcome = result.outcome;
        row.reason = result.reason;
        row.detailKey = result.reason != null
                ? "adminconsole.doctor.tor.probe.detail." + result.reason : null;
        row.directAnswer = OUTCOME_DIRECT.equals(result.outcome);
        return row;
    }

    /**
     * Real DNS probe against Tor's local DNSPort with a per-call bounded
     * timeout (remaining probe budget).
     */
    public static class DefaultDnsProbe implements DnsProbe {
        private final int port;

        public DefaultDnsProbe(int port) {
            this.port = port;
        }

        @Override
        public String query(String name, String type, int timeoutMillis) {
            DeveloperDnsQueryService service = new DeveloperDnsQueryService(
                    "127.0.0.1", port, Math.max(50, timeoutMillis));
            return service.query(name, type);
        }
    }

    /**
     * Real TCP connect probe from the eBlocker host (no HTTP request, no user
     * data). Connects to eBlocker-owned endpoints only.
     */
    public static class DefaultTcpProbe implements TcpProbe {
        private final int timeoutMillis;

        public DefaultTcpProbe(int timeoutMillis) {
            this.timeoutMillis = timeoutMillis;
        }

        @Override
        public TcpProbeResult connect(String target, int port, String family, int timeoutMillis) {
            int timeout = timeoutMillis > 0 ? timeoutMillis : this.timeoutMillis;
            try {
                InetAddress[] all = InetAddress.getAllByName(target);
                InetAddress selected = null;
                for (InetAddress address : all) {
                    if ("ipv4".equals(family) && address instanceof Inet4Address) {
                        selected = address;
                        break;
                    }
                    if ("ipv6".equals(family) && address instanceof Inet6Address) {
                        selected = address;
                        break;
                    }
                }
                if (selected == null) {
                    return new TcpProbeResult(false, OUTCOME_UNSUPPORTED, "no_address");
                }
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(selected, port), timeout);
                    return new TcpProbeResult(true, OUTCOME_DIRECT, null);
                }
            } catch (UnknownHostException e) {
                return new TcpProbeResult(false, OUTCOME_FAILED, "dns_lookup_failed");
            } catch (SocketTimeoutException e) {
                return new TcpProbeResult(false, OUTCOME_BLOCKED, "timeout");
            } catch (NoRouteToHostException e) {
                return new TcpProbeResult(false, OUTCOME_UNSUPPORTED, "no_route");
            } catch (java.net.ConnectException e) {
                return new TcpProbeResult(false, OUTCOME_BLOCKED, "refused");
            } catch (IOException e) {
                return new TcpProbeResult(false, OUTCOME_FAILED, "connection_error");
            }
        }
    }
}
