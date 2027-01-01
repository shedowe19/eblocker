package org.eblocker.server.common.tor;

import java.util.ArrayList;
import java.util.List;

/**
 * Read model for {@code GET /api/adminconsole/doctor/tor/status}. All
 * timestamps are ISO-8601 UTC strings; missing data is stated explicitly with
 * stable reason/warning tokens instead of fabricated values (never a
 * misleading 0 % bootstrap for non-Tor devices).
 */
public class TorStatusResponse {

    public String deviceId;
    public String checkedAt;
    public long cacheTtlSeconds;
    public DeviceInfo device = new DeviceInfo();
    public String status;
    public String statusMessageKey;
    public Bootstrap bootstrap = new Bootstrap();
    public Boolean circuitEstablished;
    public ControlInfo control = new ControlInfo();
    public ExitNodes exitNodes = new ExitNodes();
    public Latency latency = new Latency();
    public Disturbance disturbance = new Disturbance();
    public DnsPath dnsPath = new DnsPath();
    public StrictMode strictMode = new StrictMode();
    public Capabilities capabilities = new Capabilities();
    public List<String> notes = new ArrayList<>();
    public List<String> warnings = new ArrayList<>();

    public static class DeviceInfo {
        public String id;
        public String name;
        public boolean enabled;
        public boolean useAnonymizationService;
        public boolean routedThroughTor;
        public boolean usesTor;
        public String state;
    }

    public static class Bootstrap {
        public boolean available;
        public String tag;
        public Integer percentage;
        public String summary;
        public String phase;
        public String reason;
    }

    public static class ControlInfo {
        public boolean available;
        public String reason;
        public boolean requestConnected;
        public boolean eventConnected;
        public String lastAttemptAt;
        public String lastConnectedAt;
        public String lastError;
        public String lastErrorAt;
        public String lastReconnectFailureAt;
        public String lastReconnectFailureReason;
    }

    public static class ExitNodes {
        public List<String> configuredCountries = new ArrayList<>();
        public String configuredSource;
        public String exitNodesRaw;
        public Boolean strictNodes;
        public ActualExit actual = new ActualExit();
        public Boolean mismatch;
        public List<String> warnings = new ArrayList<>();
    }

    public static class ActualExit {
        public String circuitId;
        public String exitFingerprint;
        public String exitNickname;
        public String exitAddress;
        public String country;
        public String countrySource;
        public String reason;
    }

    public static class Latency {
        public boolean measured;
        public LastProbe lastProbe;
        public String messageKey;
    }

    public static class LastProbe {
        public String at;
        public Long latencyMs;
        public String target;
        public String family;
        public String method;
        public String outcome;
        public Boolean success;
        public String runId;
    }

    public static class Disturbance {
        public boolean hasDisturbance;
        public DisturbanceEventView last;
        public ReconnectFailure lastReconnectFailure;
        public String since;
        public String sinceLabel;
        public String messageKey;
    }

    public static class DisturbanceEventView {
        public String at;
        public String level;
        public String event;
        public String message;
    }

    public static class ReconnectFailure {
        public String at;
        public String reason;
    }

    public static class DnsPath {
        public String resolver;
        public String defaultResolver;
        public String assignedResolver;
        public String resolverSource;
        public boolean usesTorResolver;
        public boolean deviceRoutedThroughTor;
        public boolean overTor;
        public List<DnsStep> steps = new ArrayList<>();
        public boolean mismatch;
        public List<String> warnings = new ArrayList<>();
        public DnsStrictFlags strictFlags = new DnsStrictFlags();
    }

    public static class DnsStep {
        public String id;
        public String status;
        public String labelKey;
        public String resolver;
        public Integer port;
    }

    public static class DnsStrictFlags {
        public Boolean strictNodes;
    }

    public static class StrictMode {
        public String deviceId;
        public boolean supported;
        public boolean available;
        public boolean enabled;
        public boolean enforced;
        public boolean failClosed;
        public String reason;
        public String noteKey;
        public String state;
        public String outageSince;
        public String lastTransitionAt;
        public String appliedAt;
        public Long generation;
        public Boolean torStrictNodes;
        public boolean exitNodesRestricted;
        public Blocks blocks = new Blocks();
        public List<String> plannedBlocks = new ArrayList<>();
    }

    public static class Blocks {
        public boolean ipv4;
        public boolean ipv6;
        public boolean quic;
        public boolean lan;
    }

    public static class Capabilities {
        public boolean pathProbe;
        public boolean strictAbortProbe;
        public boolean localGeoIp;
        public boolean controlProtocol;
        public boolean deviceBoundLeakProbe;
        public boolean torTcpEgressProbe;
        public boolean strictModeEnforcement;
    }
}
