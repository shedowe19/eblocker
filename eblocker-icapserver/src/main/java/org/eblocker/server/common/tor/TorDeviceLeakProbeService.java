package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.http.service.DeviceService;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds device-scope leak-probe rows for strict-abort verification using the
 * root helper. Every row uses only eBlocker-owned endpoints
 * ({@code ipv4.eblocker.org}/{@code ipv6.eblocker.org}) and the eBlocker DNS
 * address; no user/third-party destinations are contacted. If the helper is
 * unavailable, rows are reported {@code unsupported} with
 * {@code probe_helper_unavailable} and the capability stays false.
 */
@Singleton
public class TorDeviceLeakProbeService {

    public static final String PHASE_STRICT_ABORT = "strict_abort";
    public static final String REASON_PROBE_HELPER_UNAVAILABLE = "probe_helper_unavailable";
    public static final String REASON_IPV6_UNAVAILABLE = "ipv6_unavailable";

    public interface NetworkContext {
        String eblockerIp4();

        String eblockerIp6();

        boolean ipv6Available();
    }

    public interface EndpointResolver {
        String resolveIpv4();

        String resolveIpv6();
    }

    public static final class ProbeOutcome {
        public List<TorProbeRow> rows = new ArrayList<>();
        public boolean available;
        public boolean ipv6Unsupported;
    }

    private final DeviceService deviceService;
    private final TorDeviceProbeService helper;
    private final NetworkContext networkContext;
    private final EndpointResolver endpointResolver;
    private final Clock clock;
    private final int timeoutMillis;

    @Inject
    public TorDeviceLeakProbeService(DeviceService deviceService,
                                     TorDeviceProbeService helper,
                                     NetworkInterfaceWrapper networkInterface,
                                     @Named("tor.probe.timeout.millis") long timeoutMillis) {
        this(deviceService, helper,
                new ProductionNetworkContext(networkInterface),
                new ProductionEndpointResolver(),
                Clock.systemUTC(),
                (int) TorPathProbeService.clampTimeout(timeoutMillis));
    }

    public TorDeviceLeakProbeService(DeviceService deviceService,
                                     TorDeviceProbeService helper,
                                     NetworkContext networkContext,
                                     EndpointResolver endpointResolver,
                                     Clock clock,
                                     int timeoutMillis) {
        this.deviceService = deviceService;
        this.helper = helper;
        this.networkContext = networkContext;
        this.endpointResolver = endpointResolver;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.timeoutMillis = (int) TorPathProbeService.clampTimeout(timeoutMillis);
    }

    public boolean isAvailable() {
        return helper != null && helper.isAvailable();
    }

    public boolean ensureReady() {
        return helper != null && helper.ensureReady();
    }

    public void teardown() {
        if (helper != null) {
            helper.teardown();
        }
    }

    public ProbeOutcome probe(String deviceId, String phase, ProbeControl control) {
        ProbeOutcome outcome = new ProbeOutcome();
        String effectivePhase = phase != null ? phase : PHASE_STRICT_ABORT;
        boolean ready = helper != null && helper.ensureReady();
        outcome.available = ready;
        if (!ready) {
            addAllUnavailable(outcome.rows, effectivePhase, REASON_PROBE_HELPER_UNAVAILABLE);
            return outcome;
        }
        Device device = deviceService != null ? deviceService.getDeviceById(deviceId) : null;
        if (device == null) {
            addAllFailed(outcome.rows, effectivePhase, "device_unavailable");
            return outcome;
        }
        String deviceIp4 = firstIpv4(device);
        String deviceIp6 = firstIpv6(device);
        String eblockerIp4 = networkContext != null ? networkContext.eblockerIp4() : null;
        String eblockerIp6 = networkContext != null ? networkContext.eblockerIp6() : null;
        boolean ipv6Available = networkContext != null && networkContext.ipv6Available();
        boolean ipv6BaseAvailable = ipv6Available && deviceIp6 != null && eblockerIp6 != null
                && isValidIpv6(deviceIp6) && isValidIpv6(eblockerIp6);
        if (!ipv6BaseAvailable) {
            outcome.ipv6Unsupported = true;
        }

        // IPv4 DNS row (device -> eBlocker DNS, ipv4.eblocker.org A)
        if (stop(control)) {
            outcome.rows.add(stoppedRow(effectivePhase, "ipv4", TorPathProbeService.TARGET_IPV4,
                    TorPathProbeService.METHOD_DEVICE_DNS, control));
            outcome.rows.add(stoppedRow(effectivePhase, "ipv4", TorPathProbeService.TARGET_IPV4,
                    TorPathProbeService.METHOD_DEVICE_TCP, control));
        } else {
            TorProbeRow dns4 = baseRow(effectivePhase, "ipv4", TorPathProbeService.TARGET_IPV4,
                    TorPathProbeService.METHOD_DEVICE_DNS);
            if (deviceIp4 == null || !isValidIpv4(deviceIp4)) {
                failedRow(dns4, "device_ip_unavailable");
            } else if (eblockerIp4 == null || !isValidIpv4(eblockerIp4)) {
                failedRow(dns4, "target_unavailable");
            } else {
                applyDnsResult(dns4, callHelper(() -> helper.probeV4(deviceIp4, eblockerIp4, 53,
                        boundedTimeout(control), TorDeviceProbeService.MODE_DNS)));
            }
            outcome.rows.add(dns4);

            TorProbeRow tcp4 = baseRow(effectivePhase, "ipv4", TorPathProbeService.TARGET_IPV4,
                    TorPathProbeService.METHOD_DEVICE_TCP);
            if (deviceIp4 == null || !isValidIpv4(deviceIp4)) {
                failedRow(tcp4, "device_ip_unavailable");
            } else {
                String endpoint4 = endpointResolver != null ? endpointResolver.resolveIpv4() : null;
                if (endpoint4 == null || !isValidIpv4(endpoint4)) {
                    failedRow(tcp4, "endpoint_unresolved");
                } else {
                    applyTcpResult(tcp4, callHelper(() -> helper.probeV4(deviceIp4, endpoint4, 443,
                            boundedTimeout(control), TorDeviceProbeService.MODE_TCP)));
                }
            }
            outcome.rows.add(tcp4);
        }

        // IPv6 DNS/TCP rows
        if (stop(control)) {
            outcome.rows.add(stoppedRow(effectivePhase, "ipv6", TorPathProbeService.TARGET_IPV6,
                    TorPathProbeService.METHOD_DEVICE_DNS, control));
            outcome.rows.add(stoppedRow(effectivePhase, "ipv6", TorPathProbeService.TARGET_IPV6,
                    TorPathProbeService.METHOD_DEVICE_TCP, control));
            return outcome;
        }
        if (!ipv6BaseAvailable) {
            outcome.rows.add(unsupportedRow(effectivePhase, "ipv6", TorPathProbeService.TARGET_IPV6,
                    TorPathProbeService.METHOD_DEVICE_DNS, REASON_IPV6_UNAVAILABLE));
            outcome.rows.add(unsupportedRow(effectivePhase, "ipv6", TorPathProbeService.TARGET_IPV6,
                    TorPathProbeService.METHOD_DEVICE_TCP, REASON_IPV6_UNAVAILABLE));
            return outcome;
        }
        TorProbeRow dns6 = baseRow(effectivePhase, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_DNS);
        applyDnsResult(dns6, callHelper(() -> helper.probeV6(deviceIp6, eblockerIp6, 53,
                boundedTimeout(control), TorDeviceProbeService.MODE_DNS)));
        outcome.rows.add(dns6);

        TorProbeRow tcp6 = baseRow(effectivePhase, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_TCP);
        String endpoint6 = endpointResolver != null ? endpointResolver.resolveIpv6() : null;
        if (endpoint6 == null || !isValidIpv6(endpoint6)) {
            outcome.ipv6Unsupported = true;
            unsupportedRow(tcp6, REASON_IPV6_UNAVAILABLE);
        } else {
            applyTcpResult(tcp6, callHelper(() -> helper.probeV6(deviceIp6, endpoint6, 443,
                    boundedTimeout(control), TorDeviceProbeService.MODE_TCP)));
        }
        outcome.rows.add(tcp6);
        return outcome;
    }

    private TorDeviceProbeService.HelperResult callHelper(java.util.function.Supplier<TorDeviceProbeService.HelperResult> call) {
        try {
            TorDeviceProbeService.HelperResult result = call.get();
            return result != null ? result : TorDeviceProbeService.HelperResult.error("helper_failed", false, -1);
        } catch (RuntimeException e) {
            return TorDeviceProbeService.HelperResult.error("helper_failed", false, -1);
        }
    }

    private void applyDnsResult(TorProbeRow row, TorDeviceProbeService.HelperResult result) {
        applyResultLatency(row, result);
        if (result.error != null) {
            applyError(row, result);
            return;
        }
        String outcome = result.outcome;
        if ("answer".equals(outcome)) {
            if (result.addresses == null || result.addresses.isEmpty()) {
                failedRow(row, "invalid_response");
            } else {
                row.addresses.addAll(result.addresses);
                row.outcome = TorPathProbeService.OUTCOME_DIRECT;
                row.reason = "unexpected_answer";
                row.detailKey = "adminconsole.doctor.tor.probe.detail.unexpected_answer";
                row.directAnswer = true;
            }
            return;
        }
        if ("refused_dns".equals(outcome)) {
            blockedRow(row, "refused");
        } else if ("servfail".equals(outcome)) {
            blockedRow(row, "servfail");
        } else if ("timeout_dns".equals(outcome) || "timeout".equals(outcome)) {
            blockedRow(row, "timeout");
        } else if ("no_route".equals(outcome)) {
            blockedRow(row, "no_route");
        } else if ("refused".equals(outcome)) {
            blockedRow(row, "refused");
        } else {
            failedRow(row, "invalid_response");
        }
    }

    private void applyTcpResult(TorProbeRow row, TorDeviceProbeService.HelperResult result) {
        applyResultLatency(row, result);
        if (result.error != null) {
            applyError(row, result);
            return;
        }
        String outcome = result.outcome;
        if ("connected".equals(outcome)) {
            row.outcome = TorPathProbeService.OUTCOME_DIRECT;
            row.reason = "unexpected_connection";
            row.detailKey = "adminconsole.doctor.tor.probe.detail.unexpected_connection";
            row.directAnswer = true;
        } else if ("refused".equals(outcome)) {
            blockedRow(row, "refused");
        } else if ("timeout".equals(outcome)) {
            blockedRow(row, "timeout");
        } else if ("no_route".equals(outcome)) {
            blockedRow(row, "no_route");
        } else {
            failedRow(row, "invalid_response");
        }
    }

    private void applyResultLatency(TorProbeRow row, TorDeviceProbeService.HelperResult result) {
        if (result != null && result.latencyMs != null) {
            row.latencyMs = result.latencyMs;
            row.durationMs = result.latencyMs;
        }
    }

    private void applyError(TorProbeRow row, TorDeviceProbeService.HelperResult result) {
        String error = result.error;
        if ("helper_unavailable".equals(error)) {
            unsupportedRow(row, REASON_PROBE_HELPER_UNAVAILABLE);
        } else if (result.timedOut || "timeout".equals(error)) {
            failedRow(row, "helper_timeout");
        } else if ("invalid_output".equals(error)) {
            failedRow(row, "invalid_output");
        } else if ("invalid_arguments".equals(error)) {
            failedRow(row, "invalid_arguments");
        } else {
            failedRow(row, "probe_helper_failed");
        }
    }

    private void addAllUnavailable(List<TorProbeRow> rows, String phase, String reason) {
        rows.add(unsupportedRow(phase, "ipv4", TorPathProbeService.TARGET_IPV4,
                TorPathProbeService.METHOD_DEVICE_DNS, reason));
        rows.add(unsupportedRow(phase, "ipv4", TorPathProbeService.TARGET_IPV4,
                TorPathProbeService.METHOD_DEVICE_TCP, reason));
        rows.add(unsupportedRow(phase, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_DNS, reason));
        rows.add(unsupportedRow(phase, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_TCP, reason));
    }

    private void addAllFailed(List<TorProbeRow> rows, String phase, String reason) {
        rows.add(failedRow(baseRow(phase, "ipv4", TorPathProbeService.TARGET_IPV4,
                TorPathProbeService.METHOD_DEVICE_DNS), reason));
        rows.add(failedRow(baseRow(phase, "ipv4", TorPathProbeService.TARGET_IPV4,
                TorPathProbeService.METHOD_DEVICE_TCP), reason));
        rows.add(failedRow(baseRow(phase, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_DNS), reason));
        rows.add(failedRow(baseRow(phase, "ipv6", TorPathProbeService.TARGET_IPV6,
                TorPathProbeService.METHOD_DEVICE_TCP), reason));
    }

    private TorProbeRow baseRow(String phase, String family, String target, String method) {
        TorProbeRow row = new TorProbeRow();
        row.phase = phase;
        row.family = family;
        row.target = target;
        row.method = method;
        row.scope = TorPathProbeService.SCOPE_DEVICE;
        row.at = clock.instant().toString();
        return row;
    }

    private TorProbeRow unsupportedRow(String phase, String family, String target, String method,
                                       String reason) {
        return unsupportedRow(baseRow(phase, family, target, method), reason);
    }

    private TorProbeRow unsupportedRow(TorProbeRow row, String reason) {
        row.outcome = TorPathProbeService.OUTCOME_UNSUPPORTED;
        row.reason = reason;
        row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
        row.directAnswer = false;
        return row;
    }

    private TorProbeRow failedRow(TorProbeRow row, String reason) {
        row.outcome = TorPathProbeService.OUTCOME_FAILED;
        row.reason = reason;
        row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
        row.directAnswer = false;
        return row;
    }

    private TorProbeRow blockedRow(TorProbeRow row, String reason) {
        row.outcome = TorPathProbeService.OUTCOME_BLOCKED;
        row.reason = reason;
        row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
        row.directAnswer = false;
        return row;
    }

    private TorProbeRow stoppedRow(String phase, String family, String target, String method,
                                   ProbeControl control) {
        TorProbeRow row = baseRow(phase, family, target, method);
        row.outcome = TorPathProbeService.OUTCOME_FAILED;
        String reason = control != null && control.isTimedOut() ? "timeout" : "aborted";
        row.reason = reason;
        row.detailKey = "adminconsole.doctor.tor.probe.detail." + reason;
        row.directAnswer = false;
        return row;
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

    private static String firstIpv4(Device device) {
        if (device == null || device.getIpAddresses() == null) {
            return null;
        }
        for (IpAddress address : device.getIpAddresses()) {
            if (address != null && address.isIpv4()) {
                return address.toString();
            }
        }
        return null;
    }

    private static String firstIpv6(Device device) {
        if (device == null || device.getIpAddresses() == null) {
            return null;
        }
        for (IpAddress address : device.getIpAddresses()) {
            if (address != null && address.isIpv6()) {
                String value = address.toString();
                if (value != null && !value.toLowerCase(java.util.Locale.ROOT).startsWith("fe80:")) {
                    return value;
                }
            }
        }
        return null;
    }

    private static boolean isValidIpv4(String value) {
        try {
            org.eblocker.server.common.data.Ip4Address.parse(value);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean isValidIpv6(String value) {
        try {
            org.eblocker.server.common.data.Ip6Address.parse(value);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static final class ProductionNetworkContext implements NetworkContext {
        private final NetworkInterfaceWrapper networkInterface;

        private ProductionNetworkContext(NetworkInterfaceWrapper networkInterface) {
            this.networkInterface = networkInterface;
        }

        @Override
        public String eblockerIp4() {
            if (networkInterface == null || networkInterface.getFirstIPv4Address() == null) {
                return null;
            }
            return networkInterface.getFirstIPv4Address().toString();
        }

        @Override
        public String eblockerIp6() {
            if (networkInterface == null || networkInterface.getAddresses() == null) {
                return null;
            }
            for (IpAddress address : networkInterface.getAddresses()) {
                if (address != null && address.isIpv6() && address.getAddress().length == 16) {
                    byte first = address.getAddress()[0];
                    if ((first & 0xE0) == 0x20) {
                        return address.toString();
                    }
                }
            }
            return null;
        }

        @Override
        public boolean ipv6Available() {
            return networkInterface != null && networkInterface.hasGlobalIp6Address();
        }
    }

    private static final class ProductionEndpointResolver implements EndpointResolver {
        private volatile String lastIpv4;
        private volatile String lastIpv6;

        @Override
        public String resolveIpv4() {
            String resolved = resolve(TorPathProbeService.TARGET_IPV4, true);
            if (resolved != null) {
                lastIpv4 = resolved;
            }
            return resolved != null ? resolved : lastIpv4;
        }

        @Override
        public String resolveIpv6() {
            String resolved = resolve(TorPathProbeService.TARGET_IPV6, false);
            if (resolved != null) {
                lastIpv6 = resolved;
            }
            return resolved != null ? resolved : lastIpv6;
        }

        private static String resolve(String host, boolean ipv4) {
            try {
                InetAddress[] addresses = InetAddress.getAllByName(host);
                for (InetAddress address : addresses) {
                    if (ipv4 && address instanceof Inet4Address) {
                        return address.getHostAddress();
                    }
                    if (!ipv4 && address instanceof Inet6Address) {
                        return address.getHostAddress();
                    }
                }
            } catch (UnknownHostException ignored) {
                // fall through to last-known value
            }
            return null;
        }
    }
}
