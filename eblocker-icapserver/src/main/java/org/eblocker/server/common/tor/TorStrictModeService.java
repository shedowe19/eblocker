package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.network.unix.firewall.TorStrictFirewallSnapshot;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.startup.SubSystemShutdown;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single source of truth for Tor path health and per-device strict-mode
 * enforcement. Polls the delivered control client, degrades to OUTAGE on the
 * first negative signal (UNKNOWN at boot is fail-closed), recovers only after
 * consecutive healthy polls and applies firewall, DNS blocked mapping, Squid
 * ACL and Go state file in that order before reporting enforced.
 */
@Singleton
@SubSystemService(value = SubSystem.BACKGROUND_TASKS, initPriority = -5, allowUninitializedCalls = true)
public class TorStrictModeService {

    private static final Logger log = LoggerFactory.getLogger(TorStrictModeService.class);
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    public static final String REDIS_KEY = "tor:strict:state";
    public static final long DEFAULT_POLL_SECONDS = 2L;
    public static final long MIN_POLL_SECONDS = 1L;
    public static final long MAX_POLL_SECONDS = 10L;
    public static final long DEFAULT_STABLE_POLLS = 3L;
    public static final long MIN_STABLE_POLLS = 1L;
    public static final long MAX_STABLE_POLLS = 10L;
    public static final long INITIAL_RETRY_MILLIS = 1000L;
    public static final long MAX_RETRY_MILLIS = 5000L;

    private final TorControlClient controlClient;
    private final DeviceService deviceService;
    private final EblockerDnsServer dnsServer;
    private final Provider<NetworkStateMachine> networkStateMachineProvider;
    private final Provider<SquidConfigController> squidConfigControllerProvider;
    private final TorStrictStateFile stateFile;
    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final ScheduledExecutorService scheduler;
    private final long pollSeconds;
    private final long recoveryStablePolls;

    private final Object lock = new Object();
    private volatile TorPathState healthState = TorPathState.UNKNOWN;
    private volatile TorPathState appliedState;
    private volatile boolean applied;
    private volatile boolean applyFailed;
    private volatile String lastApplyFailureReason;
    private volatile long generation;
    private volatile long appliedGeneration;
    private volatile int healthyConsecutivePolls;
    private volatile Instant outageSince;
    private volatile Instant lastTransitionAt;
    private volatile Instant appliedAt;
    private volatile Set<String> appliedStrictDeviceIds = Collections.emptySet();
    private volatile String appliedSignature;
    private volatile long lastRetryDelayMillis;
    private volatile boolean runtimeArtifactsSynced;
    private volatile boolean initialized;
    private volatile Runnable statusInvalidator;

    private ScheduledFuture<?> pollFuture;
    private ScheduledFuture<?> retryFuture;
    private int retryAttempt;
    private final AtomicBoolean eventEvaluationQueued = new AtomicBoolean(false);

    @Inject
    public TorStrictModeService(TorControlClient controlClient,
                                DeviceService deviceService,
                                EblockerDnsServer dnsServer,
                                Provider<NetworkStateMachine> networkStateMachineProvider,
                                Provider<SquidConfigController> squidConfigControllerProvider,
                                TorStrictStateFile stateFile,
                                JedisPool jedisPool,
                                ObjectMapper objectMapper,
                                Clock clock,
                                @Named("tor.strict.poll.seconds") long pollSeconds,
                                @Named("tor.strict.recovery.stable-polls") long recoveryStablePolls,
                                @Named("highPrioScheduledExecutor") ScheduledExecutorService scheduler) {
        this.controlClient = controlClient;
        this.deviceService = deviceService;
        this.dnsServer = dnsServer;
        this.networkStateMachineProvider = networkStateMachineProvider;
        this.squidConfigControllerProvider = squidConfigControllerProvider;
        this.stateFile = stateFile;
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.pollSeconds = clampPollSeconds(pollSeconds);
        this.recoveryStablePolls = clampRecoveryStablePolls(recoveryStablePolls);
        this.scheduler = scheduler;
    }

    public static long clampPollSeconds(long value) {
        if (value == 0) {
            return DEFAULT_POLL_SECONDS;
        }
        return Math.max(MIN_POLL_SECONDS, Math.min(MAX_POLL_SECONDS, value));
    }

    public static long clampRecoveryStablePolls(long value) {
        if (value == 0) {
            return DEFAULT_STABLE_POLLS;
        }
        return Math.max(MIN_STABLE_POLLS, Math.min(MAX_STABLE_POLLS, value));
    }

    public static boolean isStrictEffective(Device device) {
        return device != null
                && device.isEnabled()
                && device.isUseAnonymizationService()
                && device.isRoutedThroughTor()
                && device.isTorStrictMode();
    }

    public long getPollSeconds() {
        return pollSeconds;
    }

    public long getRecoveryStablePolls() {
        return recoveryStablePolls;
    }

    public void setStatusInvalidator(Runnable statusInvalidator) {
        this.statusInvalidator = statusInvalidator;
    }

    public boolean isReady() {
        return true;
    }

    public TorPathState getState() {
        return healthState;
    }

    public TorPathState getAppliedState() {
        return appliedState;
    }

    public boolean isApplied() {
        return applied;
    }

    public boolean isApplyFailed() {
        return applyFailed;
    }

    public String getLastApplyFailureReason() {
        return lastApplyFailureReason;
    }

    public long getGeneration() {
        return generation;
    }

    public long getAppliedGeneration() {
        return appliedGeneration;
    }

    public Instant getOutageSince() {
        return outageSince;
    }

    public Instant getLastTransitionAt() {
        return lastTransitionAt;
    }

    public Instant getAppliedAt() {
        return appliedAt;
    }

    public long getLastRetryDelayMillis() {
        return lastRetryDelayMillis;
    }

    public int getHealthyConsecutivePolls() {
        return healthyConsecutivePolls;
    }

    public boolean isEnforced() {
        return applied && !applyFailed && appliedState == healthState;
    }

    public boolean isEnforcedFor(String deviceId) {
        if (deviceId == null) {
            return false;
        }
        Device device = deviceService != null ? deviceService.getDeviceById(deviceId) : null;
        if (!isStrictEffective(device)) {
            return false;
        }
        if (dnsServer != null) {
            try {
                if (!"tor".equals(effectiveResolver(device))) {
                    return false;
                }
            } catch (RuntimeException e) {
                return false;
            }
        }
        return isEnforced() && appliedStrictDeviceIds.contains(deviceId);
    }

    public boolean isStrictModeEnforced(String deviceId) {
        return isEnforcedFor(deviceId);
    }

    public boolean isStrictModeEnabled(String deviceId) {
        if (deviceId == null) {
            return false;
        }
        Device device = deviceService != null ? deviceService.getDeviceById(deviceId) : null;
        return isStrictEffective(device);
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            if (initialized) {
                return;
            }
            initialized = true;
            if (deviceService != null) {
                deviceService.addListener(new DeviceService.DeviceChangeListener() {
                    @Override
                    public void onChange(Device device) {
                        reconcileOnDeviceChange(device);
                    }

                    @Override
                    public void onDelete(Device device) {
                        reconcileAll("device_delete");
                    }

                    @Override
                    public void onReset(Device device) {
                        reconcileAll("device_reset");
                    }
                });
            }
            if (scheduler != null) {
                pollFuture = scheduler.scheduleWithFixedDelay(this::pollSafe, 0, pollSeconds, TimeUnit.SECONDS);
            }
            if (deviceService != null && collectStrictDevices().isEmpty() && !runtimeArtifactsSynced) {
                reconcileEmptyRuntimeArtifacts();
            }
        }
    }

    @SubSystemShutdown
    public void shutdown() {
        synchronized (lock) {
            if (pollFuture != null) {
                pollFuture.cancel(false);
                pollFuture = null;
            }
            if (retryFuture != null) {
                retryFuture.cancel(false);
                retryFuture = null;
            }
            // Stop scheduling and flush informational runtime state only. Active
            // fail-closed firewall/DNS rules and the state file stay in place.
            writeRuntimeState();
            initialized = false;
        }
    }

    private void pollSafe() {
        try {
            evaluateNow("poll");
        } catch (RuntimeException e) {
            log.warn("Tor strict mode poll failed: {}", e.getClass().getSimpleName());
        }
    }

    public void evaluateNow() {
        evaluateNow("explicit");
    }

    public void evaluateNow(String trigger) {
        synchronized (lock) {
            boolean healthy = checkHealthy();
            updateHealthState(healthy, trigger);
            applyIfNeeded(trigger, false);
        }
    }

    public void reconcileAll(String reason) {
        synchronized (lock) {
            applyIfNeeded(reason, true);
        }
    }

    private void reconcileOnDeviceChange(Device device) {
        if (device == null || deviceService == null) {
            return;
        }
        synchronized (lock) {
            Set<Device> strictDevices = collectStrictDevices();
            if (strictDevices.isEmpty() && (appliedSignature == null || appliedSignature.isEmpty())) {
                return;
            }
            String signature = buildSignature(healthState, strictDevices);
            if (applied && !applyFailed && signature.equals(appliedSignature)) {
                return;
            }
            applyEnforcement("device_change", strictDevices, signature);
        }
    }

    /**
     * Applies a validated strict-mode toggle: persists the flag, normalises
     * the device resolver to {@code tor} on enable and reconciles all
     * enforcement layers.
     */
    public void setStrictMode(Device device, boolean enabled) {
        if (device == null) {
            return;
        }
        device.setTorStrictMode(enabled);
        if (enabled && dnsServer != null) {
            dnsServer.useTorResolver(device);
        }
        if (deviceService != null) {
            deviceService.updateDevice(device);
        }
        reconcileAll(enabled ? "strict_enabled" : "strict_disabled");
    }

    public void onTorEvent(TorDisturbanceEvent event) {
        if (event == null || !isRelevantTorEvent(event)) {
            return;
        }
        if (scheduler == null) {
            evaluateNow("event");
            return;
        }
        if (!eventEvaluationQueued.compareAndSet(false, true)) {
            return;
        }
        try {
            scheduler.execute(() -> {
                eventEvaluationQueued.set(false);
                try {
                    evaluateNow("event");
                } catch (RuntimeException e) {
                    log.warn("Tor strict mode event evaluation failed: {}", e.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException e) {
            eventEvaluationQueued.set(false);
            log.warn("Could not schedule Tor strict mode event evaluation: {}", e.getClass().getSimpleName());
        }
    }

    static boolean isRelevantTorEvent(TorDisturbanceEvent event) {
        String level = event.getLevel() != null ? event.getLevel().toUpperCase(java.util.Locale.ROOT) : "";
        String token = event.getEvent() != null ? event.getEvent().toUpperCase(java.util.Locale.ROOT) : "";
        String message = event.getMessage() != null ? event.getMessage().toUpperCase(java.util.Locale.ROOT) : "";
        if (token.contains("CIRCUIT_NOT_ESTABLISHED") || token.contains("CIRCUIT_CLOSED")
                || token.contains("CIRCUIT_ESTABLISHED") || token.contains("BOOTSTRAP")
                || token.contains("DISABLE_NETWORK") || token.contains("CLOSED")) {
            return true;
        }
        if ("ERR".equals(level) || "WARN".equals(level) || "NOTICE".equals(level)) {
            return true;
        }
        if (message.contains("BOOTSTRAP") || message.contains("CIRCUIT") || message.contains("DISABLE"))
            return true;
        return false;
    }

    boolean checkHealthy() {
        if (controlClient == null) {
            return false;
        }
        try {
            java.util.Optional<TorBootstrapPhase> bootstrap = controlClient.getBootstrapPhase();
            if (bootstrap == null || bootstrap.isEmpty()) {
                return false;
            }
            TorBootstrapPhase phase = bootstrap.get();
            boolean done = "done".equalsIgnoreCase(phase.getTag())
                    || (phase.getPercentage() != null && phase.getPercentage() >= 100);
            if (!done) {
                return false;
            }
            java.util.Optional<Boolean> circuit = controlClient.isCircuitEstablished();
            if (circuit == null || circuit.isEmpty() || !Boolean.TRUE.equals(circuit.get())) {
                return false;
            }
            TorControlClient.ConfResult disableNetwork = controlClient.getConf("DisableNetwork");
            if (disableNetwork == null || !disableNetwork.isSuccess()) {
                return false;
            }
            if (disableNetwork.isPresent() && "1".equals(disableNetwork.getValue())) {
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void updateHealthState(boolean healthy, String trigger) {
        TorPathState previous = healthState;
        Instant now = clock.instant();
        if (previous == TorPathState.UNKNOWN) {
            if (healthy) {
                healthState = TorPathState.ACTIVE;
                healthyConsecutivePolls = (int) recoveryStablePolls;
            } else {
                healthState = TorPathState.OUTAGE;
                healthyConsecutivePolls = 0;
                outageSince = now;
            }
        } else if (previous == TorPathState.ACTIVE) {
            if (healthy) {
                healthyConsecutivePolls = (int) recoveryStablePolls;
            } else {
                healthState = TorPathState.OUTAGE;
                healthyConsecutivePolls = 0;
                outageSince = now;
            }
        } else {
            if (healthy) {
                healthyConsecutivePolls++;
                if (healthyConsecutivePolls >= recoveryStablePolls) {
                    healthState = TorPathState.ACTIVE;
                    healthyConsecutivePolls = (int) recoveryStablePolls;
                }
            } else {
                healthyConsecutivePolls = 0;
            }
        }
        if (healthState != previous) {
            lastTransitionAt = now;
            if (healthState == TorPathState.ACTIVE) {
                outageSince = null;
            }
            AUDIT.info("event=tor_strict_state state={} generation={}", healthState.token(), generation);
            writeRuntimeState();
            invalidateStatus();
        }
    }

    private void applyIfNeeded(String reason, boolean force) {
        Set<Device> strictDevices = collectStrictDevices();
        String signature = buildSignature(healthState, strictDevices);
        boolean noDevices = strictDevices.isEmpty();
        if (noDevices && (appliedSignature == null || appliedSignature.isEmpty())) {
            if (!runtimeArtifactsSynced || applyFailed) {
                reconcileEmptyRuntimeArtifacts();
            }
            return;
        }
        if (!force && !applyFailed && applied) {
            if (signature.equals(appliedSignature)) {
                return;
            }
        }
        applyEnforcement(reason, strictDevices, signature);
    }

    /**
     * Clears persisted runtime artifacts (CoreDNS blocked client list and Go
     * state file) when no strict devices exist, including after a failed
     * disable followed by restart where the in-memory applied signature is
     * unknown/empty.
     */
    private void reconcileEmptyRuntimeArtifacts() {
        try {
            if (dnsServer == null) {
                throw new ApplyFailureException("dns_unavailable");
            }
            if (stateFile == null) {
                throw new ApplyFailureException("state_file_unavailable");
            }
            dnsServer.setStrictTorBlockedIps(Collections.emptyList());
            stateFile.write(generation, healthState, Collections.emptyList());
            appliedSignature = "";
            appliedState = null;
            applied = false;
            appliedStrictDeviceIds = Collections.emptySet();
            applyFailed = false;
            lastApplyFailureReason = null;
            runtimeArtifactsSynced = true;
            writeRuntimeState();
            invalidateStatus();
        } catch (Exception e) {
            String failureReason = e instanceof ApplyFailureException
                    ? ((ApplyFailureException) e).token : "artifact_cleanup_failed";
            applyFailed = true;
            lastApplyFailureReason = failureReason;
            AUDIT.info("event=tor_strict_apply_failed state={} reason={}", healthState.token(), failureReason);
            writeRuntimeState();
            invalidateStatus();
            scheduleRetry();
        }
    }

    private void normalizeResolvers(Set<Device> strictDevices) {
        for (Device device : strictDevices) {
            if (!"tor".equals(effectiveResolver(device))) {
                dnsServer.useTorResolver(device);
            }
        }
    }

    private void verifyResolvers(Set<Device> strictDevices) {
        for (Device device : strictDevices) {
            if (!"tor".equals(effectiveResolver(device))) {
                throw new ApplyFailureException("resolver_not_tor");
            }
        }
    }

    private void applyEnforcement(String reason, Set<Device> strictDevices, String signature) {
        long nextGeneration = generation + 1;
        boolean active = healthState == TorPathState.ACTIVE;
        try {
            if (dnsServer == null) {
                throw new ApplyFailureException("dns_unavailable");
            }
            if (active) {
                // ACTIVE requires a verified Tor resolver before changing rules.
                // This avoids applying active routing while DNS could resolve
                // through a non-Tor resolver.
                normalizeResolvers(strictDevices);
                verifyResolvers(strictDevices);
            }
            NetworkStateMachine stateMachine = networkStateMachineProvider != null
                    ? networkStateMachineProvider.get() : null;
            if (stateMachine == null) {
                throw new ApplyFailureException("firewall_unavailable");
            }
            stateMachine.updateFirewall();

            List<String> blocked = new ArrayList<>();
            if (!active) {
                for (Device device : strictDevices) {
                    for (IpAddress address : device.getIpAddresses()) {
                        String ip = address.toString();
                        if (!blocked.contains(ip)) {
                            blocked.add(ip);
                        }
                    }
                }
            }
            Collections.sort(blocked);
            RuntimeException failClosedDnsFailure = null;
            try {
                dnsServer.setStrictTorBlockedIps(blocked);
            } catch (RuntimeException e) {
                if (active) {
                    throw e;
                }
                // Fail-closed firewall/state-file layers still apply below.
                failClosedDnsFailure = e;
            }

            SquidConfigController squid = squidConfigControllerProvider != null
                    ? squidConfigControllerProvider.get() : null;
            if (squid == null) {
                throw new ApplyFailureException("squid_unavailable");
            }
            if (!squid.ensureTorClientAclUpToDate()) {
                throw new ApplyFailureException("squid_acl_reload_failed");
            }

            if (stateFile == null) {
                throw new ApplyFailureException("state_file_unavailable");
            }
            List<TorStrictStateFile.StrictDevice> stateFileDevices = new ArrayList<>();
            for (Device device : strictDevices) {
                List<String> ip4 = new ArrayList<>();
                List<String> ip6 = new ArrayList<>();
                for (IpAddress address : device.getIpAddresses()) {
                    if (address.isIpv4()) {
                        ip4.add(address.toString());
                    } else {
                        ip6.add(address.toString());
                    }
                }
                Collections.sort(ip4);
                Collections.sort(ip6);
                stateFileDevices.add(new TorStrictStateFile.StrictDevice(device.getId(), ip4, ip6));
            }
            stateFile.write(nextGeneration, healthState, stateFileDevices);

            if (!active) {
                // OUTAGE/UNKNOWN fail-closed firewall, DNS blocked view (when
                // writable) and state file are already in place even if the
                // resolver cannot be normalized. Still require both
                // normalization and verification before reporting enforced.
                normalizeResolvers(strictDevices);
                verifyResolvers(strictDevices);
                if (failClosedDnsFailure != null) {
                    throw failClosedDnsFailure;
                }
            }

            // Resolver normalization may have changed the device state; verify
            // and record the post-apply signature so enforced implies verified
            // DNS-over-Tor mapping and failure cannot leave a stale signature.
            String verifiedSignature = buildSignature(healthState, strictDevices);
            verifyResolvers(strictDevices);

            generation = nextGeneration;
            appliedGeneration = nextGeneration;
            appliedState = healthState;
            applied = !strictDevices.isEmpty();
            applyFailed = false;
            lastApplyFailureReason = null;
            appliedAt = clock.instant();
            appliedSignature = verifiedSignature;
            Set<String> ids = new LinkedHashSet<>();
            for (Device device : strictDevices) {
                ids.add(device.getId());
            }
            appliedStrictDeviceIds = Collections.unmodifiableSet(ids);
            runtimeArtifactsSynced = true;
            retryAttempt = 0;
            cancelRetry();
            AUDIT.info("event=tor_strict_state state={} generation={}", healthState.token(), generation);
            writeRuntimeState();
            invalidateStatus();
        } catch (Exception e) {
            String failureReason = e instanceof ApplyFailureException
                    ? ((ApplyFailureException) e).token : "apply_failed";
            applied = false;
            if ("resolver_not_tor".equals(failureReason)) {
                applyFailed = false;
            } else {
                applyFailed = true;
            }
            lastApplyFailureReason = failureReason;
            AUDIT.info("event=tor_strict_apply_failed state={} reason={}", healthState.token(), failureReason);
            log.warn("Tor strict mode enforcement apply failed ({}): {}", reason, failureReason);
            writeRuntimeState();
            invalidateStatus();
            scheduleRetry();
        }
    }

    private void scheduleRetry() {
        long delay = lastRetryDelayMillis();
        lastRetryDelayMillis = delay;
        if (scheduler == null) {
            return;
        }
        if (retryFuture != null) {
            retryFuture.cancel(false);
        }
        try {
            retryFuture = scheduler.schedule(() -> {
                synchronized (lock) {
                    try {
                        applyIfNeeded("retry", true);
                    } catch (RuntimeException e) {
                        log.warn("Tor strict mode apply retry failed: {}", e.getClass().getSimpleName());
                    }
                }
            }, delay, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            log.warn("Could not schedule Tor strict mode apply retry: {}", e.getClass().getSimpleName());
        }
    }

    private long lastRetryDelayMillis() {
        long delay = INITIAL_RETRY_MILLIS;
        for (int i = 0; i < retryAttempt; i++) {
            delay = Math.min(MAX_RETRY_MILLIS, delay * 2);
        }
        retryAttempt = Math.min(retryAttempt + 1, 8);
        return delay;
    }

    private void cancelRetry() {
        if (retryFuture != null) {
            retryFuture.cancel(false);
            retryFuture = null;
        }
    }

    private Set<Device> collectStrictDevices() {
        Set<Device> result = new java.util.TreeSet<>(java.util.Comparator
                .comparing((Device d) -> d.getHardwareAddress(), java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()))
                .thenComparing(Device::getId, java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())));
        if (deviceService == null) {
            return result;
        }
        Collection<Device> devices = deviceService.getDevices(false);
        if (devices == null) {
            return result;
        }
        for (Device device : devices) {
            if (isStrictEffective(device)) {
                result.add(device);
            }
        }
        return result;
    }

    private String buildSignature(TorPathState state, Set<Device> devices) {
        if (devices == null || devices.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(state.token());
        for (Device device : devices) {
            sb.append('|').append(device.getId()).append(':');
            List<String> ips = new ArrayList<>();
            if (device.getIpAddresses() != null) {
                for (IpAddress ip : device.getIpAddresses()) {
                    ips.add(ip.toString());
                }
            }
            Collections.sort(ips);
            sb.append(String.join(",", ips));
            sb.append(':').append(device.getHardwareAddress());
            sb.append(":res=").append(resolverToken(device));
        }
        return sb.toString();
    }

    private String effectiveResolver(Device device) {
        if (dnsServer == null || device == null || device.getId() == null) {
            return null;
        }
        String assigned = dnsServer.getAssignedResolver(device.getId());
        if (assigned != null && !assigned.trim().isEmpty()) {
            return assigned.trim();
        }
        String defaultResolver = dnsServer.getDefaultResolver();
        return defaultResolver != null && !defaultResolver.trim().isEmpty()
                ? defaultResolver.trim() : null;
    }

    private String resolverToken(Device device) {
        if (dnsServer == null || device == null || device.getId() == null) {
            return "missing";
        }
        try {
            String effective = effectiveResolver(device);
            return effective == null ? "missing" : effective;
        } catch (RuntimeException e) {
            return "error";
        }
    }

    public TorStrictFirewallSnapshot buildFirewallSnapshot(Collection<Device> devices,
                                                           Collection<String> eblockerIp4,
                                                           Collection<String> eblockerIp6) {
        return buildFirewallSnapshot(healthState, devices, eblockerIp4, eblockerIp6);
    }

    /**
     * Builds the immutable firewall view for an explicit state. Also used by
     * NetworkServicesUnix as fail-closed fallback (UNKNOWN) if the strict
     * service is not injected, so a wiring regression cannot silently render
     * no strict rules while reporting enforced.
     */
    public static TorStrictFirewallSnapshot buildFirewallSnapshot(TorPathState state,
                                                                  Collection<Device> devices,
                                                                  Collection<String> eblockerIp4,
                                                                  Collection<String> eblockerIp6) {
        List<String> ip4 = new ArrayList<>();
        List<String> ip6 = new ArrayList<>();
        List<String> macs = new ArrayList<>();
        if (devices != null) {
            for (Device device : devices) {
                if (!isStrictEffective(device) || device.isGateway() || device.isEblocker()) {
                    continue;
                }
                if (device.getIpAddresses() != null) {
                    for (IpAddress address : device.getIpAddresses()) {
                        if (address.isIpv4()) {
                            if (!ip4.contains(address.toString())) {
                                ip4.add(address.toString());
                            }
                        } else {
                            if (!ip6.contains(address.toString())) {
                                ip6.add(address.toString());
                            }
                        }
                    }
                }
                String mac = device.getHardwareAddress();
                if (mac != null && !macs.contains(mac)) {
                    macs.add(mac);
                }
            }
        }
        return new TorStrictFirewallSnapshot(state != null ? state : TorPathState.UNKNOWN,
                ip4, ip6, macs, eblockerIp4, eblockerIp6);
    }

    private void writeRuntimeState() {
        if (jedisPool == null) {
            return;
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("v", 1);
        root.put("state", healthState.token());
        root.put("generation", generation);
        root.put("updatedAt", clock.instant().toString());
        if (outageSince != null) {
            root.put("outageSince", outageSince.toString());
        }
        if (lastTransitionAt != null) {
            root.put("lastTransitionAt", lastTransitionAt.toString());
        }
        root.put("reason", lastApplyFailureReason != null ? lastApplyFailureReason : healthState.token());
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.set(REDIS_KEY, objectMapper.writeValueAsString(root));
        } catch (Exception e) {
            log.warn("Could not store Tor strict runtime state: {}", e.getClass().getSimpleName());
        }
    }

    private void invalidateStatus() {
        Runnable invalidator = statusInvalidator;
        if (invalidator != null) {
            try {
                invalidator.run();
            } catch (RuntimeException ignored) {
                // Status cache invalidation is best effort.
            }
        }
    }

    private static final class ApplyFailureException extends RuntimeException {
        private final String token;

        private ApplyFailureException(String token) {
            super(token);
            this.token = token;
        }
    }
}
