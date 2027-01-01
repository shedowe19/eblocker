package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached Tor read model per device (F4/#92). Combines the control-port
 * telemetry (bootstrap, circuit, exit relay/country via the LOCAL GeoIP
 * database, disturbance ring, reconnect failure), configured exit countries,
 * per-device DNS path and strict-mode capability status. Never uses external
 * lookups and never reports a misleading 0 % bootstrap for non-Tor devices.
 */
@Singleton
public class TorStatusService {

    public static final long DEFAULT_CACHE_SECONDS = 3L;
    public static final long MIN_CACHE_SECONDS = 1L;
    public static final long MAX_CACHE_SECONDS = 60L;

    public static final String STATUS_READY = "ready";
    public static final String STATUS_BOOTSTRAPPING = "bootstrapping";
    public static final String STATUS_CIRCUIT_NOT_ESTABLISHED = "circuit_not_established";
    public static final String STATUS_CONTROL_UNAVAILABLE = "control_unavailable";
    public static final String STATUS_UNKNOWN = "unknown";
    public static final String STATUS_TOR_DISABLED = "tor_disabled";
    public static final String STATUS_NOT_ROUTED = "not_routed";
    public static final String STATUS_DEVICE_DISABLED = "device_disabled";

    private final TorControlClient controlClient;
    private final TorController torController;
    private final TorGeoIpDatabase geoIp;
    private final DeviceService deviceService;
    private final EblockerDnsServer dnsServer;
    private final TorDisturbanceRing disturbanceRing;
    private final TorProbeHistory probeHistory;
    private final TorStrictModeService strictModeService;
    private final TorTcpEgressProbeService tcpEgressProbeService;
    private final TorDeviceLeakProbeService deviceLeakProbeService;
    private final Clock clock;
    private final long cacheSeconds;
    private final int torDnsPort;
    private final Map<String, CachedStatus> cache = new ConcurrentHashMap<>();

    public TorStatusService(TorControlClient controlClient,
                            TorController torController,
                            TorGeoIpDatabase geoIp,
                            DeviceService deviceService,
                            EblockerDnsServer dnsServer,
                            TorDisturbanceRing disturbanceRing,
                            TorProbeHistory probeHistory,
                            Clock clock,
                            long cacheSeconds,
                            int torDnsPort) {
        this(controlClient, torController, geoIp, deviceService, dnsServer, disturbanceRing,
                probeHistory, clock, cacheSeconds, torDnsPort, null, null, null);
    }

    public TorStatusService(TorControlClient controlClient,
                            TorController torController,
                            TorGeoIpDatabase geoIp,
                            DeviceService deviceService,
                            EblockerDnsServer dnsServer,
                            TorDisturbanceRing disturbanceRing,
                            TorProbeHistory probeHistory,
                            Clock clock,
                            long cacheSeconds,
                            int torDnsPort,
                            TorStrictModeService strictModeService) {
        this(controlClient, torController, geoIp, deviceService, dnsServer, disturbanceRing,
                probeHistory, clock, cacheSeconds, torDnsPort, strictModeService, null, null);
    }

    @Inject
    public TorStatusService(TorControlClient controlClient,
                            TorController torController,
                            TorGeoIpDatabase geoIp,
                            DeviceService deviceService,
                            EblockerDnsServer dnsServer,
                            TorDisturbanceRing disturbanceRing,
                            TorProbeHistory probeHistory,
                            Clock clock,
                            @Named("tor.status.cache.seconds") long cacheSeconds,
                            @Named("tor.dns.port") int torDnsPort,
                            TorStrictModeService strictModeService,
                            TorTcpEgressProbeService tcpEgressProbeService,
                            TorDeviceLeakProbeService deviceLeakProbeService) {
        this.controlClient = controlClient;
        this.torController = torController;
        this.geoIp = geoIp;
        this.deviceService = deviceService;
        this.dnsServer = dnsServer;
        this.disturbanceRing = disturbanceRing;
        this.probeHistory = probeHistory;
        this.strictModeService = strictModeService;
        this.tcpEgressProbeService = tcpEgressProbeService;
        this.deviceLeakProbeService = deviceLeakProbeService;
        this.clock = clock;
        this.cacheSeconds = clampCacheSeconds(cacheSeconds);
        this.torDnsPort = torDnsPort > 0 ? torDnsPort : 9053;
        if (strictModeService != null) {
            strictModeService.setStatusInvalidator(this::invalidateAll);
        }
    }

    public static long clampCacheSeconds(long value) {
        if (value == 0) {
            return DEFAULT_CACHE_SECONDS;
        }
        return Math.max(MIN_CACHE_SECONDS, Math.min(MAX_CACHE_SECONDS, value));
    }

    public long getCacheSeconds() {
        return cacheSeconds;
    }

    public TorStatusResponse getStatus(String deviceId) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_DEVICE);
        }
        String normalizedId = deviceId.trim();
        Device device = deviceService != null ? deviceService.getDeviceById(normalizedId) : null;
        if (device == null) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_DEVICE);
        }
        long now = clock.millis();
        CachedStatus cached = cache.get(normalizedId);
        if (cached != null && now - cached.cachedAtMillis < cacheSeconds * 1000L) {
            return cached.response;
        }
        TorStatusResponse response = buildStatus(normalizedId, device);
        cache.put(normalizedId, new CachedStatus(now, response));
        return response;
    }

    public void invalidate(String deviceId) {
        if (deviceId != null) {
            cache.remove(deviceId.trim());
        }
    }

    public void invalidateAll() {
        cache.clear();
    }

    private TorStatusResponse buildStatus(String deviceId, Device device) {
        Instant now = clock.instant();
        TorStatusResponse response = new TorStatusResponse();
        response.deviceId = deviceId;
        response.checkedAt = now.toString();
        response.cacheTtlSeconds = cacheSeconds;

        boolean usesTor = device.isEnabled() && device.isUseAnonymizationService() && device.isRoutedThroughTor();
        response.device.id = deviceId;
        response.device.name = device.getName();
        response.device.enabled = device.isEnabled();
        response.device.useAnonymizationService = device.isUseAnonymizationService();
        response.device.routedThroughTor = device.isRoutedThroughTor();
        response.device.usesTor = usesTor;
        response.device.state = deviceState(device, usesTor);

        response.capabilities.pathProbe = true;
        response.capabilities.strictAbortProbe = true;
        response.capabilities.localGeoIp = geoIp != null;
        response.capabilities.controlProtocol = controlClient != null;
        boolean tcpEgressAvailable = tcpEgressProbeService != null && tcpEgressProbeService.isAvailable();
        boolean deviceProbeAvailable = deviceLeakProbeService != null && deviceLeakProbeService.isAvailable();
        response.capabilities.deviceBoundLeakProbe = deviceProbeAvailable;
        response.capabilities.torTcpEgressProbe = tcpEgressAvailable;
        response.capabilities.strictModeEnforcement = strictModeService != null;
        response.notes.add("tls_quic_bypass_not_inspected");
        response.notes.add("ipv6_not_carried_by_tor");
        if (!deviceProbeAvailable) {
            response.notes.add("probes_host_scope_only");
            response.notes.add("device_bound_probe_unavailable");
        }
        if (strictModeService != null) {
            response.notes.add("strict_mode_enforced");
        } else {
            response.notes.add("strict_mode_enforcement_deferred");
        }

        List<String> configuredCountries = configuredCountries();

        TorControlConnectionState connectionState = null;
        boolean controlAvailable = false;
        TorStatusResponse.ActualExit actualExit = new TorStatusResponse.ActualExit();
        Boolean strictNodes = null;
        String exitNodesRaw = null;

        if (usesTor) {
            connectionState = controlClient != null ? controlClient.getConnectionState() : null;
            Optional<TorBootstrapPhase> bootstrapPhase = controlClient != null
                    ? controlClient.getBootstrapPhase() : Optional.empty();
            Optional<Boolean> circuit = controlClient != null
                    ? controlClient.isCircuitEstablished() : Optional.empty();
            TorControlClient.ConfResult strictConf = controlClient != null
                    ? controlClient.getConf("StrictNodes") : null;
            TorControlClient.ConfResult exitConf = controlClient != null
                    ? controlClient.getConf("ExitNodes") : null;
            List<TorCircuitInfo> circuits = controlClient != null
                    ? controlClient.getCircuits() : List.of();

            boolean anyControlReply = bootstrapPhase.isPresent() || circuit.isPresent()
                    || (strictConf != null && strictConf.isSuccess())
                    || (exitConf != null && exitConf.isSuccess());
            controlAvailable = anyControlReply;
            if (connectionState != null && connectionState.getLastError() != null && !anyControlReply) {
                controlAvailable = false;
            }

            fillControl(response.control, connectionState, controlAvailable,
                    controlAvailable ? null : "control_unavailable");
            if (controlAvailable) {
                if (bootstrapPhase.isPresent()) {
                    TorBootstrapPhase phase = bootstrapPhase.get();
                    response.bootstrap.available = true;
                    response.bootstrap.tag = phase.getTag();
                    response.bootstrap.percentage = phase.getPercentage();
                    response.bootstrap.summary = phase.getSummary();
                    response.bootstrap.phase = phase.getRaw();
                } else {
                    response.bootstrap.available = false;
                    response.bootstrap.reason = "bootstrap_phase_unavailable";
                }
                response.circuitEstablished = circuit.orElse(null);
                if (strictConf != null && strictConf.isSuccess()) {
                    strictNodes = strictConf.isPresent() && "1".equals(strictConf.getValue());
                }
                if (exitConf != null && exitConf.isSuccess() && exitConf.isPresent()) {
                    exitNodesRaw = exitConf.getValue();
                }
                actualExit = resolveActualExit(circuits, response.exitNodes.warnings);
            } else {
                response.bootstrap.available = false;
                response.bootstrap.reason = "control_unavailable";
                actualExit.reason = "control_unavailable";
                response.warnings.add("tor_control_unavailable");
            }
            response.status = computeStatus(usesTor, controlAvailable, response.bootstrap,
                    response.circuitEstablished);
        } else {
            response.bootstrap.available = false;
            response.bootstrap.reason = response.device.state;
            actualExit.reason = response.device.state;
            response.control.available = false;
            response.control.reason = response.device.state;
            response.status = response.device.state;
            if (!device.isEnabled()) {
                response.warnings.add("device_disabled");
            } else if (!device.isUseAnonymizationService()) {
                response.warnings.add("tor_disabled");
            } else {
                response.warnings.add("device_not_routed_through_tor");
            }
        }
        response.statusMessageKey = statusMessageKey(response.status);

        response.exitNodes.configuredCountries = configuredCountries;
        response.exitNodes.configuredSource = "tor-controller";
        response.exitNodes.exitNodesRaw = exitNodesRaw;
        response.exitNodes.strictNodes = strictNodes;
        response.exitNodes.actual = actualExit;
        applyExitMismatch(response.exitNodes, configuredCountries);

        fillLatency(response.latency, deviceId);
        fillDisturbance(response.disturbance, connectionState);
        fillDnsPath(response, device, usesTor, configuredCountries, strictNodes, actualExit,
                response.status, controlAvailable);
        fillStrictMode(response.strictMode, device, deviceId, strictNodes, configuredCountries);

        mergeWarnings(response);
        return response;
    }

    private void fillControl(TorStatusResponse.ControlInfo control,
                             TorControlConnectionState state,
                             boolean available,
                             String reason) {
        control.available = available;
        control.reason = reason;
        if (state != null) {
            control.requestConnected = state.isRequestConnected();
            control.eventConnected = state.isEventConnected();
            control.lastAttemptAt = iso(state.getLastAttemptAt());
            control.lastConnectedAt = iso(state.getLastConnectedAt());
            control.lastError = state.getLastError();
            control.lastErrorAt = iso(state.getLastErrorAt());
            control.lastReconnectFailureAt = iso(state.getLastReconnectFailureAt());
            control.lastReconnectFailureReason = state.getLastReconnectFailureReason();
        }
    }

    private String computeStatus(boolean usesTor,
                                 boolean controlAvailable,
                                 TorStatusResponse.Bootstrap bootstrap,
                                 Boolean circuitEstablished) {
        if (!usesTor) {
            return STATUS_NOT_ROUTED;
        }
        if (!controlAvailable) {
            return STATUS_CONTROL_UNAVAILABLE;
        }
        boolean done = bootstrap.available
                && ("done".equalsIgnoreCase(bootstrap.tag)
                || (bootstrap.percentage != null && bootstrap.percentage >= 100));
        if (bootstrap.available && !done) {
            return STATUS_BOOTSTRAPPING;
        }
        if (Boolean.TRUE.equals(circuitEstablished)) {
            return STATUS_READY;
        }
        if (done && Boolean.FALSE.equals(circuitEstablished)) {
            return STATUS_CIRCUIT_NOT_ESTABLISHED;
        }
        if (bootstrap.available && done) {
            return STATUS_CIRCUIT_NOT_ESTABLISHED;
        }
        return STATUS_UNKNOWN;
    }

    private String statusMessageKey(String status) {
        if (status == null) {
            return "adminconsole.doctor.tor.status.unknown";
        }
        switch (status) {
            case STATUS_READY:
                return "adminconsole.doctor.tor.status.ready";
            case STATUS_BOOTSTRAPPING:
                return "adminconsole.doctor.tor.status.bootstrapping";
            case STATUS_CIRCUIT_NOT_ESTABLISHED:
                return "adminconsole.doctor.tor.status.circuitNotEstablished";
            case STATUS_CONTROL_UNAVAILABLE:
                return "adminconsole.doctor.tor.status.controlUnavailable";
            case STATUS_TOR_DISABLED:
                return "adminconsole.doctor.tor.status.torDisabled";
            case STATUS_NOT_ROUTED:
                return "adminconsole.doctor.tor.status.notRouted";
            case STATUS_DEVICE_DISABLED:
                return "adminconsole.doctor.tor.status.deviceDisabled";
            default:
                return "adminconsole.doctor.tor.status.unknown";
        }
    }

    private String deviceState(Device device, boolean usesTor) {
        if (!device.isEnabled()) {
            return STATUS_DEVICE_DISABLED;
        }
        if (!device.isUseAnonymizationService()) {
            return STATUS_TOR_DISABLED;
        }
        if (!device.isRoutedThroughTor()) {
            return STATUS_NOT_ROUTED;
        }
        return "routed";
    }

    private List<String> configuredCountries() {
        Set<String> result = new LinkedHashSet<>();
        if (torController == null) {
            return new ArrayList<>();
        }
        try {
            Set<String> countries = torController.getCurrentExitNodeCountries();
            if (countries != null) {
                for (String country : countries) {
                    if (country == null) {
                        continue;
                    }
                    String normalized = country.trim().toLowerCase(Locale.ROOT);
                    if (!normalized.isEmpty()) {
                        result.add(normalized);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Leave configured list empty; status still reports control/exit state.
        }
        List<String> sorted = new ArrayList<>(result);
        sorted.sort(Comparator.naturalOrder());
        return sorted;
    }

    private TorStatusResponse.ActualExit resolveActualExit(List<TorCircuitInfo> circuits, List<String> warnings) {
        TorStatusResponse.ActualExit actual = new TorStatusResponse.ActualExit();
        TorCircuitInfo chosen = null;
        if (circuits != null) {
            for (TorCircuitInfo circuit : circuits) {
                if (circuit == null) {
                    continue;
                }
                boolean built = "BUILT".equalsIgnoreCase(circuit.getStatus());
                boolean hasExit = circuit.getExitFingerprint() != null;
                if (built && hasExit) {
                    if (chosen == null || "GENERAL".equalsIgnoreCase(circuit.getPurpose())) {
                        chosen = circuit;
                        if ("GENERAL".equalsIgnoreCase(circuit.getPurpose())) {
                            break;
                        }
                    }
                }
            }
        }
        if (chosen == null) {
            actual.reason = "no_built_circuit";
            if (warnings != null) {
                warnings.add("no_circuit");
            }
            return actual;
        }
        actual.circuitId = chosen.getId();
        actual.exitFingerprint = chosen.getExitFingerprint();
        actual.exitNickname = chosen.getExitNickname();
        Optional<TorRelayInfo> relay = controlClient != null
                ? controlClient.getRelayInfo(chosen.getExitFingerprint()) : Optional.empty();
        if (relay.isPresent()) {
            TorRelayInfo info = relay.get();
            if (info.getNickname() != null) {
                actual.exitNickname = info.getNickname();
            }
            actual.exitAddress = info.getAddress();
        }
        if (actual.exitAddress == null) {
            actual.reason = "relay_lookup_failed";
            if (warnings != null) {
                warnings.add("exit_country_unknown");
            }
            return actual;
        }
        if (geoIp == null) {
            actual.reason = "no_local_geoip";
            if (warnings != null) {
                warnings.add("no_local_geoip");
                warnings.add("exit_country_unknown");
            }
            return actual;
        }
        Optional<String> country = geoIp.lookup(actual.exitAddress);
        if (country.isPresent()) {
            actual.country = TorGeoIpDatabase.normalizeCountry(country.get());
            actual.countrySource = "local_geoip";
            actual.reason = null;
        } else {
            boolean available = actual.exitAddress.indexOf(':') >= 0
                    ? geoIp.isV6Available() : geoIp.isV4Available();
            actual.reason = available ? "country_unknown" : "no_local_geoip";
            if (warnings != null) {
                if (!available) {
                    warnings.add("no_local_geoip");
                }
                warnings.add("exit_country_unknown");
            }
        }
        return actual;
    }

    private void applyExitMismatch(TorStatusResponse.ExitNodes exitNodes, List<String> configuredCountries) {
        String actualCountry = exitNodes.actual != null ? exitNodes.actual.country : null;
        boolean restricted = configuredCountries != null && !configuredCountries.isEmpty();
        if (actualCountry == null) {
            exitNodes.mismatch = null;
            if (exitNodes.actual != null && "no_built_circuit".equals(exitNodes.actual.reason)) {
                exitNodes.mismatch = null;
            }
            return;
        }
        if (!restricted) {
            exitNodes.mismatch = Boolean.FALSE;
            return;
        }
        boolean match = false;
        for (String configured : configuredCountries) {
            if (configured != null && configured.equalsIgnoreCase(actualCountry)) {
                match = true;
                break;
            }
        }
        exitNodes.mismatch = !match;
        if (!match) {
            exitNodes.warnings.add("exit_country_mismatch");
        }
    }

    private void fillLatency(TorStatusResponse.Latency latency, String deviceId) {
        TorStatusResponse.LastProbe last = probeHistory != null ? probeHistory.getLast(deviceId) : null;
        if (last == null) {
            latency.measured = false;
            latency.lastProbe = null;
            latency.messageKey = "adminconsole.doctor.tor.latency.notMeasured";
        } else {
            latency.measured = true;
            latency.lastProbe = last;
            latency.messageKey = null;
        }
    }

    private void fillDisturbance(TorStatusResponse.Disturbance disturbance, TorControlConnectionState state) {
        List<TorDisturbanceEvent> events = disturbanceRing != null
                ? disturbanceRing.listRecent() : List.of();
        Instant processStart = disturbanceRing != null
                ? disturbanceRing.getProcessStartAt() : clock.instant();
        if (events != null && !events.isEmpty()) {
            TorDisturbanceEvent newest = events.get(0);
            TorStatusResponse.DisturbanceEventView last = new TorStatusResponse.DisturbanceEventView();
            last.at = iso(newest.getAt());
            last.level = newest.getLevel();
            last.event = newest.getEvent();
            last.message = newest.getMessage();
            disturbance.last = last;
            boolean allSinceStart = true;
            Instant earliest = null;
            for (TorDisturbanceEvent event : events) {
                if (event == null || event.getAt() == null) {
                    continue;
                }
                if (earliest == null || event.getAt().isBefore(earliest)) {
                    earliest = event.getAt();
                }
                if (event.getProcessStartAt() == null
                        || (processStart != null && event.getProcessStartAt().isBefore(processStart))) {
                    allSinceStart = false;
                }
            }
            if (allSinceStart) {
                disturbance.since = iso(processStart);
                disturbance.sinceLabel = "sinceRestart";
            } else {
                disturbance.since = iso(earliest);
                disturbance.sinceLabel = "retained";
            }
        } else {
            disturbance.since = iso(processStart);
            disturbance.sinceLabel = "sinceRestart";
        }
        if (state != null && state.getLastReconnectFailureAt() != null) {
            TorStatusResponse.ReconnectFailure failure = new TorStatusResponse.ReconnectFailure();
            failure.at = iso(state.getLastReconnectFailureAt());
            failure.reason = state.getLastReconnectFailureReason();
            disturbance.lastReconnectFailure = failure;
        }
        disturbance.hasDisturbance = disturbance.last != null || disturbance.lastReconnectFailure != null;
        disturbance.messageKey = disturbance.hasDisturbance
                ? "adminconsole.doctor.tor.disturbance.present"
                : "adminconsole.doctor.tor.disturbance.none";
    }

    private void fillDnsPath(TorStatusResponse response,
                             Device device,
                             boolean usesTor,
                             List<String> configuredCountries,
                             Boolean strictNodes,
                             TorStatusResponse.ActualExit actualExit,
                             String status,
                             boolean controlAvailable) {
        TorStatusResponse.DnsPath path = response.dnsPath;
        String assigned = null;
        String defaultResolver = null;
        boolean dnsEnabled = false;
        try {
            if (dnsServer != null) {
                assigned = dnsServer.getAssignedResolver(response.deviceId);
                defaultResolver = dnsServer.getDefaultResolver();
                dnsEnabled = dnsServer.isEnabled();
            }
        } catch (RuntimeException ignored) {
            // DNS config unavailable: report resolver=unknown instead of failing the read model.
        }
        String effective = assigned != null && !assigned.trim().isEmpty() ? assigned.trim()
                : (defaultResolver != null && !defaultResolver.trim().isEmpty() ? defaultResolver.trim() : null);
        path.assignedResolver = assigned;
        path.defaultResolver = defaultResolver;
        path.resolver = effective != null ? effective : "unknown";
        path.resolverSource = assigned != null && !assigned.trim().isEmpty() ? "device_override" : "default";
        // Only the effective per-device resolver decides the path; an explicit
        // non-Tor device override must not be labelled Tor just because the
        // default resolver is tor.
        boolean resolverTor = "tor".equalsIgnoreCase(effective);
        boolean deviceTor = usesTor;
        path.usesTorResolver = resolverTor;
        path.deviceRoutedThroughTor = deviceTor;
        path.overTor = resolverTor && deviceTor;
        path.mismatch = resolverTor != deviceTor;
        if (deviceTor && !resolverTor) {
            path.warnings.add("dns_not_over_tor");
        }
        if (!deviceTor && resolverTor) {
            path.warnings.add("dns_tor_without_tor_routing");
        }
        path.strictFlags.strictNodes = strictNodes;

        TorStatusResponse.DnsStep deviceStep = new TorStatusResponse.DnsStep();
        deviceStep.id = "device";
        deviceStep.status = response.device.state;
        deviceStep.labelKey = "adminconsole.doctor.tor.dns.step.device." + response.device.state;
        path.steps.add(deviceStep);

        TorStatusResponse.DnsStep dnsStep = new TorStatusResponse.DnsStep();
        dnsStep.id = "eblocker_dns";
        dnsStep.status = dnsEnabled ? "enabled" : "disabled";
        dnsStep.labelKey = "adminconsole.doctor.tor.dns.step.eblockerDns." + dnsStep.status;
        path.steps.add(dnsStep);

        TorStatusResponse.DnsStep resolverStep = new TorStatusResponse.DnsStep();
        resolverStep.id = "resolver";
        resolverStep.status = resolverTor ? "tor" : "upstream";
        resolverStep.resolver = path.resolver;
        resolverStep.labelKey = "adminconsole.doctor.tor.dns.step.resolver." + resolverStep.status;
        path.steps.add(resolverStep);

        TorStatusResponse.DnsStep torDnsStep = new TorStatusResponse.DnsStep();
        torDnsStep.id = "tor_dns_port";
        torDnsStep.status = resolverTor ? "used" : "not_used";
        torDnsStep.port = torDnsPort;
        torDnsStep.labelKey = "adminconsole.doctor.tor.dns.step.torDnsPort." + torDnsStep.status;
        path.steps.add(torDnsStep);

        TorStatusResponse.DnsStep exitStep = new TorStatusResponse.DnsStep();
        exitStep.id = "tor_exit";
        if (!resolverTor || !deviceTor) {
            exitStep.status = "not_used";
        } else if (!controlAvailable) {
            exitStep.status = "unknown";
        } else if (actualExit != null && actualExit.circuitId != null) {
            exitStep.status = "ready";
        } else {
            exitStep.status = "circuit_missing";
        }
        exitStep.labelKey = "adminconsole.doctor.tor.dns.step.torExit." + exitStep.status;
        path.steps.add(exitStep);
    }

    private void fillStrictMode(TorStatusResponse.StrictMode strictMode,
                                Device device,
                                String deviceId,
                                Boolean strictNodes,
                                List<String> configuredCountries) {
        strictMode.deviceId = deviceId;
        strictMode.torStrictNodes = strictNodes;
        strictMode.exitNodesRestricted = configuredCountries != null && !configuredCountries.isEmpty();
        if (strictModeService == null) {
            strictMode.supported = false;
            strictMode.available = false;
            strictMode.enabled = false;
            strictMode.enforced = false;
            strictMode.failClosed = false;
            strictMode.reason = "strict_mode_enforcement_deferred";
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.deferred";
            strictMode.plannedBlocks.add("ipv4");
            strictMode.plannedBlocks.add("ipv6");
            strictMode.plannedBlocks.add("quic");
            strictMode.plannedBlocks.add("lan");
            return;
        }
        strictMode.supported = true;
        boolean usesTor = device.isEnabled() && device.isUseAnonymizationService() && device.isRoutedThroughTor();
        boolean effective = TorStrictModeService.isStrictEffective(device);
        boolean enforced = effective && strictModeService.isEnforcedFor(deviceId);
        strictMode.available = device.isEnabled() && usesTor && strictModeService.isReady();
        strictMode.enabled = effective;
        strictMode.enforced = enforced;
        strictMode.failClosed = enforced;
        if (!effective) {
            strictMode.state = "disabled";
        } else {
            strictMode.state = strictModeService.getState().token();
        }
        if (enforced) {
            strictMode.reason = null;
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.enforced";
        } else if (!device.isTorStrictMode()) {
            strictMode.reason = "strict_disabled";
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.disabled";
        } else if (!device.isEnabled()) {
            strictMode.reason = "device_disabled";
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.deviceDisabled";
        } else if (!usesTor) {
            strictMode.reason = "device_not_using_tor";
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.notRouted";
        } else if (strictModeService.isApplyFailed()) {
            strictMode.reason = "enforcement_failed";
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.enforcementFailed";
        } else {
            strictMode.reason = "enforcement_pending";
            strictMode.noteKey = "adminconsole.doctor.tor.strictMode.enforcementPending";
        }
        strictMode.outageSince = iso(strictModeService.getOutageSince());
        strictMode.lastTransitionAt = iso(strictModeService.getLastTransitionAt());
        strictMode.appliedAt = iso(strictModeService.getAppliedAt());
        strictMode.generation = strictModeService.getGeneration();
        if (enforced) {
            TorPathState appliedState = strictModeService.getAppliedState() != null
                    ? strictModeService.getAppliedState() : strictModeService.getState();
            if (appliedState == TorPathState.ACTIVE) {
                strictMode.blocks.ipv4 = false;
                strictMode.blocks.ipv6 = true;
                strictMode.blocks.quic = true;
                strictMode.blocks.lan = false;
            } else {
                strictMode.blocks.ipv4 = true;
                strictMode.blocks.ipv6 = true;
                strictMode.blocks.quic = true;
                strictMode.blocks.lan = true;
            }
        }
        strictMode.plannedBlocks.clear();
    }

    private void mergeWarnings(TorStatusResponse response) {
        Set<String> merged = new LinkedHashSet<>();
        if (response.warnings != null) {
            merged.addAll(response.warnings);
        }
        if (response.exitNodes != null && response.exitNodes.warnings != null) {
            merged.addAll(response.exitNodes.warnings);
        }
        if (response.dnsPath != null && response.dnsPath.warnings != null) {
            merged.addAll(response.dnsPath.warnings);
        }
        response.warnings = new ArrayList<>(merged);
    }

    private static String iso(Instant instant) {
        return instant != null ? instant.toString() : null;
    }

    private static final class CachedStatus {
        private final long cachedAtMillis;
        private final TorStatusResponse response;

        private CachedStatus(long cachedAtMillis, TorStatusResponse response) {
            this.cachedAtMillis = cachedAtMillis;
            this.response = response;
        }
    }
}
