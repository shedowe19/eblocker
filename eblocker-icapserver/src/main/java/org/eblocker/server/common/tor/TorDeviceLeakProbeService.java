package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.http.service.DeviceService;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds device-scope leak-probe rows for strict-abort verification using the
 * root helper. Every row uses only eBlocker-owned endpoints
 * ({@code ipv4.eblocker.org}/{@code ipv6.eblocker.org}) and the eBlocker DNS
 * address; no user/third-party destinations are contacted. Endpoint literals
 * are resolved and snapshotted before Tor is interrupted; local
 * send/route/setup failures are never counted as valid blocked evidence.
 */
@Singleton
public class TorDeviceLeakProbeService {

    public static final String PHASE_STRICT_ABORT = "strict_abort";
    public static final String REASON_PROBE_HELPER_UNAVAILABLE = "probe_helper_unavailable";
    public static final String REASON_IPV6_UNAVAILABLE = "ipv6_unavailable";
    public static final String TARGETS_FILE_PATH = "/opt/eblocker-icap/network/tor-probe-targets.json";

    public interface NetworkContext {
        String eblockerIp4();

        String eblockerIp6();

        boolean ipv6Available();
    }

    public static final class Resolution {
        public final String address;
        public final boolean noRecord;
        public final boolean failed;

        private Resolution(String address, boolean noRecord, boolean failed) {
            this.address = address;
            this.noRecord = noRecord;
            this.failed = failed;
        }

        public static Resolution resolved(String address) {
            return new Resolution(address, false, false);
        }

        public static Resolution noRecord() {
            return new Resolution(null, true, false);
        }

        public static Resolution failed() {
            return new Resolution(null, false, true);
        }

        public static Resolution of(String address) {
            return address == null || address.isEmpty() ? failed() : resolved(address);
        }
    }

    public interface EndpointResolver {
        Resolution resolveIpv4();

        Resolution resolveIpv6();
    }

    public interface TargetAllowlistWriter {
        void write(String eblockerIp4, String eblockerIp6,
                   String endpointIpv4, String endpointIpv6) throws IOException;
    }

    public static final class PreparedProbe {
        public final String deviceId;
        public final String phase;
        public final boolean devicePresent;
        public final String deviceIp4;
        public final String deviceIp6;
        public final String eblockerIp4;
        public final String eblockerIp6;
        public final boolean ipv6Available;
        public final Resolution endpoint4;
        public final Resolution endpoint6;
        public final boolean allowlistReady;

        private PreparedProbe(String deviceId, String phase, boolean devicePresent,
                              String deviceIp4, String deviceIp6,
                              String eblockerIp4, String eblockerIp6, boolean ipv6Available,
                              Resolution endpoint4, Resolution endpoint6, boolean allowlistReady) {
            this.deviceId = deviceId;
            this.phase = phase;
            this.devicePresent = devicePresent;
            this.deviceIp4 = deviceIp4;
            this.deviceIp6 = deviceIp6;
            this.eblockerIp4 = eblockerIp4;
            this.eblockerIp6 = eblockerIp6;
            this.ipv6Available = ipv6Available;
            this.endpoint4 = endpoint4 != null ? endpoint4 : Resolution.failed();
            this.endpoint6 = endpoint6 != null ? endpoint6 : Resolution.failed();
            this.allowlistReady = allowlistReady;
        }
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
    private final TargetAllowlistWriter allowlistWriter;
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
                new FileTargetAllowlistWriter(Paths.get(TARGETS_FILE_PATH)),
                Clock.systemUTC(),
                (int) TorPathProbeService.clampTimeout(timeoutMillis));
    }

    public TorDeviceLeakProbeService(DeviceService deviceService,
                                     TorDeviceProbeService helper,
                                     NetworkContext networkContext,
                                     EndpointResolver endpointResolver,
                                     Clock clock,
                                     int timeoutMillis) {
        this(deviceService, helper, networkContext, endpointResolver,
                (eblockerIp4, eblockerIp6, endpointIpv4, endpointIpv6) -> { },
                clock, timeoutMillis);
    }

    public TorDeviceLeakProbeService(DeviceService deviceService,
                                     TorDeviceProbeService helper,
                                     NetworkContext networkContext,
                                     EndpointResolver endpointResolver,
                                     TargetAllowlistWriter allowlistWriter,
                                     Clock clock,
                                     int timeoutMillis) {
        this.deviceService = deviceService;
        this.helper = helper;
        this.networkContext = networkContext;
        this.endpointResolver = endpointResolver;
        this.allowlistWriter = allowlistWriter;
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

    public PreparedProbe prepare(String deviceId, String phase) {
        String effectivePhase = phase != null ? phase : PHASE_STRICT_ABORT;
        Device device = deviceService != null ? deviceService.getDeviceById(deviceId) : null;
        Resolution ep4 = endpointResolver != null ? endpointResolver.resolveIpv4() : Resolution.failed();
        Resolution ep6 = endpointResolver != null ? endpointResolver.resolveIpv6() : Resolution.failed();
        String eblockerIp4 = networkContext != null ? networkContext.eblockerIp4() : null;
        String eblockerIp6 = networkContext != null ? networkContext.eblockerIp6() : null;
        boolean allowlistReady = true;
        if (allowlistWriter != null) {
            try {
                allowlistWriter.write(eblockerIp4, eblockerIp6, ep4.address, ep6.address);
            } catch (IOException | RuntimeException e) {
                allowlistReady = false;
            }
        }
        return new PreparedProbe(deviceId, effectivePhase, device != null,
                firstIpv4(device), firstIpv6(device),
                eblockerIp4, eblockerIp6,
                networkContext != null && networkContext.ipv6Available(),
                ep4, ep6, allowlistReady);
    }

    public ProbeOutcome probe(String deviceId, String phase, ProbeControl control) {
        return probe(prepare(deviceId, phase), control);
    }

    public ProbeOutcome probe(PreparedProbe prepared, ProbeControl control) {
        ProbeOutcome outcome = new ProbeOutcome();
        String effectivePhase = prepared != null && prepared.phase != null
                ? prepared.phase : PHASE_STRICT_ABORT;
        boolean ready = helper != null && helper.ensureReady();
        outcome.available = ready;
        if (!ready) {
            addAllUnavailable(outcome.rows, effectivePhase, REASON_PROBE_HELPER_UNAVAILABLE);
            return outcome;
        }
        if (prepared == null || !prepared.devicePresent) {
            addAllFailed(outcome.rows, effectivePhase, "device_unavailable");
            return outcome;
        }
        if (!prepared.allowlistReady) {
            addAllFailed(outcome.rows, effectivePhase, "target_allowlist_unavailable");
            return outcome;
        }
        String deviceIp4 = prepared.deviceIp4;
        String deviceIp6 = prepared.deviceIp6;
        String eblockerIp4 = prepared.eblockerIp4;
        String eblockerIp6 = prepared.eblockerIp6;
        Resolution ep4 = prepared.endpoint4 != null ? prepared.endpoint4 : Resolution.failed();
        Resolution ep6 = prepared.endpoint6 != null ? prepared.endpoint6 : Resolution.failed();
        boolean ipv6BaseAvailable = prepared.ipv6Available && deviceIp6 != null && eblockerIp6 != null
                && isValidIpv6(deviceIp6) && isValidIpv6(eblockerIp6);
        boolean ipv6NoRecord = ipv6BaseAvailable && ep6.noRecord;
        boolean ipv6Unsupported = !ipv6BaseAvailable || ipv6NoRecord;
        if (ipv6Unsupported) {
            outcome.ipv6Unsupported = true;
        }
        // IPv4 DNS row (device -> eBlocker DNS, ipv4.eblocker.org A) + TCP row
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
            } else if (ep4.failed || ep4.noRecord || ep4.address == null || !isValidIpv4(ep4.address)) {
                failedRow(tcp4, "endpoint_unresolved");
            } else {
                applyTcpResult(tcp4, callHelper(() -> helper.probeV4(deviceIp4, ep4.address, 443,
                        boundedTimeout(control), TorDeviceProbeService.MODE_TCP)));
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
        if (ipv6Unsupported) {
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
        if (ep6.failed || ep6.address == null || !isValidIpv6(ep6.address)) {
            // Endpoint lookup failure after pre-resolution is a failed probe,
            // never a silent ipv6Unsupported skip.
            failedRow(tcp6, "endpoint_unresolved");
        } else {
            applyTcpResult(tcp6, callHelper(() -> helper.probeV6(deviceIp6, ep6.address, 443,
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
        } else if ("timeout_dns".equals(outcome)) {
            blockedRow(row, "timeout");
        } else {
            // Unexpected/incomplete answers, SERVFAIL, local send/no-route
            // errors and helper failures are never valid blocked evidence.
            String reason = sanitizeReason(outcome);
            failedRow(row, reason);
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
        } else {
            failedRow(row, sanitizeReason(outcome));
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
        } else if ("helper_failed".equals(error)) {
            failedRow(row, "probe_helper_failed");
        } else {
            failedRow(row, sanitizeReason(error));
        }
    }

    private static String sanitizeReason(String value) {
        if (value == null) {
            return "probe_helper_failed";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9_]", "_");
        if (normalized.isEmpty()) {
            return "probe_helper_failed";
        }
        return normalized.length() > 40 ? normalized.substring(0, 40) : normalized;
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

    private static final class FileTargetAllowlistWriter implements TargetAllowlistWriter {
        private final Path path;
        private final ObjectMapper objectMapper = new ObjectMapper();

        private FileTargetAllowlistWriter(Path path) {
            this.path = path;
        }

        @Override
        public void write(String eblockerIp4, String eblockerIp6,
                          String endpointIpv4, String endpointIpv6) throws IOException {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("v", 1);
            root.put("eblockerIp4", eblockerIp4 != null ? eblockerIp4 : "");
            root.put("eblockerIp6", eblockerIp6 != null ? eblockerIp6 : "");
            root.put("endpointIpv4", endpointIpv4 != null ? endpointIpv4 : "");
            root.put("endpointIpv6", endpointIpv6 != null ? endpointIpv6 : "");
            byte[] content = objectMapper.writeValueAsBytes(root);
            Path parent = path.toAbsolutePath().getParent();
            if (parent == null) {
                throw new IOException("allowlist parent unavailable");
            }
            Path temp = Files.createTempFile(parent, "." + path.getFileName().toString() + ".", ".tmp");
            try {
                Files.write(temp, content);
                try {
                    Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
                } catch (UnsupportedOperationException ignored) {
                    // non-POSIX filesystem
                }
                try {
                    Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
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
        public Resolution resolveIpv4() {
            Resolution resolution = resolve(TorPathProbeService.TARGET_IPV4, true, lastIpv4);
            if (!resolution.failed && !resolution.noRecord && resolution.address != null) {
                lastIpv4 = resolution.address;
            }
            return resolution;
        }

        @Override
        public Resolution resolveIpv6() {
            Resolution resolution = resolve(TorPathProbeService.TARGET_IPV6, false, lastIpv6);
            if (!resolution.failed && !resolution.noRecord && resolution.address != null) {
                lastIpv6 = resolution.address;
            }
            return resolution;
        }

        private static Resolution resolve(String host, boolean ipv4, String cached) {
            try {
                InetAddress[] addresses = InetAddress.getAllByName(host);
                for (InetAddress address : addresses) {
                    if (ipv4 && address instanceof Inet4Address) {
                        return Resolution.resolved(address.getHostAddress());
                    }
                    if (!ipv4 && address instanceof Inet6Address) {
                        return Resolution.resolved(address.getHostAddress());
                    }
                }
                return Resolution.noRecord();
            } catch (UnknownHostException e) {
                if (cached != null && !cached.isEmpty()) {
                    return Resolution.resolved(cached);
                }
                return Resolution.failed();
            }
        }
    }
}
