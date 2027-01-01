package org.eblocker.server.common.tor;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorStatusServiceTest {

    @TempDir
    Path tempDir;

    private MutableClock clock;
    private TorControlClient control;
    private TorController torController;
    private TorGeoIpDatabase geoIp;
    private DeviceService deviceService;
    private EblockerDnsServer dnsServer;
    private TorDisturbanceRing ring;
    private TorProbeHistory history;
    private Device device;
    private TorStatusService service;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(Instant.parse("2027-01-01T10:00:00Z"));
        control = mock(TorControlClient.class);
        torController = mock(TorController.class);
        deviceService = mock(DeviceService.class);
        dnsServer = mock(EblockerDnsServer.class);
        ring = mock(TorDisturbanceRing.class);
        history = new TorProbeHistory();

        Path v4 = tempDir.resolve("geoip");
        Files.writeString(v4, "3405803776,3405804031,DE\n");
        Path v6 = tempDir.resolve("geoip6");
        Files.writeString(v6, "2a02:8100::,2a02:8100:ffff:ffff:ffff:ffff:ffff:ffff,DE\n");
        geoIp = new TorGeoIpDatabase(v4, v6);

        device = new Device();
        device.setId("device-1");
        device.setName("Laptop");
        device.setEnabled(true);
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        when(deviceService.getDeviceById("device-1")).thenReturn(device);

        when(torController.getCurrentExitNodeCountries()).thenReturn(Set.of("DE", "nl"));
        when(dnsServer.getAssignedResolver("device-1")).thenReturn(null);
        when(dnsServer.getDefaultResolver()).thenReturn("tor");
        when(dnsServer.isEnabled()).thenReturn(true);
        when(ring.listRecent()).thenReturn(List.of());
        when(ring.getProcessStartAt()).thenReturn(Instant.parse("2027-01-01T09:00:00Z"));

        when(control.getConnectionState()).thenReturn(connectedState());
        when(control.getBootstrapPhase()).thenReturn(Optional.of(
                new TorBootstrapPhase("NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"", "done", 100, "Done", null)));
        when(control.isCircuitEstablished()).thenReturn(Optional.of(Boolean.TRUE));
        TorControlClient.ConfResult strict = new TorControlClient.ConfResult(true, true, "1");
        when(control.getConf("StrictNodes")).thenReturn(strict);
        when(control.getConf("ExitNodes")).thenReturn(new TorControlClient.ConfResult(true, true, "{de},{nl}"));
        when(control.getCircuits()).thenReturn(List.of(new TorCircuitInfo("12", "BUILT",
                "$ABCDEF0123456789ABCDEF0123456789ABCDEF01~exit1",
                "ABCDEF0123456789ABCDEF0123456789ABCDEF01", "exit1", "GENERAL")));
        when(control.getRelayInfo("ABCDEF0123456789ABCDEF0123456789ABCDEF01"))
                .thenReturn(Optional.of(new TorRelayInfo("exit1", "ABCDEF0123456789ABCDEF0123456789ABCDEF01", "203.0.113.10")));

        service = new TorStatusService(control, torController, geoIp, deviceService, dnsServer,
                ring, history, clock, 3L, 9053);
    }

    private TorControlConnectionState connectedState() {
        return new TorControlConnectionState(true, true, clock.instant(), clock.instant(), clock.instant(),
                null, null, null, null);
    }

    @Test
    void mapsReadyStateBootstrapExitLocalGeoIpDnsPathStrictAndCapabilities() {
        TorStatusResponse status = service.getStatus("device-1");
        assertEquals("device-1", status.deviceId);
        assertEquals("ready", status.status);
        assertEquals("adminconsole.doctor.tor.status.ready", status.statusMessageKey);
        assertTrue(status.device.usesTor);
        assertEquals("routed", status.device.state);
        assertTrue(status.bootstrap.available);
        assertEquals("done", status.bootstrap.tag);
        assertEquals(100, status.bootstrap.percentage);
        assertEquals(Boolean.TRUE, status.circuitEstablished);

        assertEquals(List.of("de", "nl"), status.exitNodes.configuredCountries);
        assertEquals("{de},{nl}", status.exitNodes.exitNodesRaw);
        assertEquals(Boolean.TRUE, status.exitNodes.strictNodes);
        assertEquals("12", status.exitNodes.actual.circuitId);
        assertEquals("ABCDEF0123456789ABCDEF0123456789ABCDEF01", status.exitNodes.actual.exitFingerprint);
        assertEquals("exit1", status.exitNodes.actual.exitNickname);
        assertEquals("203.0.113.10", status.exitNodes.actual.exitAddress);
        assertEquals("DE", status.exitNodes.actual.country);
        assertEquals("local_geoip", status.exitNodes.actual.countrySource);
        assertEquals(Boolean.FALSE, status.exitNodes.mismatch);
        assertTrue(status.exitNodes.warnings.isEmpty());

        assertFalse(status.latency.measured);
        assertEquals("adminconsole.doctor.tor.latency.notMeasured", status.latency.messageKey);

        assertFalse(status.disturbance.hasDisturbance);
        assertEquals("sinceRestart", status.disturbance.sinceLabel);
        assertEquals("2027-01-01T09:00:00Z", status.disturbance.since);

        assertTrue(status.dnsPath.overTor);
        assertTrue(status.dnsPath.usesTorResolver);
        assertEquals("tor", status.dnsPath.resolver);
        assertEquals("default", status.dnsPath.resolverSource);
        assertFalse(status.dnsPath.mismatch);
        assertEquals(List.of("device", "eblocker_dns", "resolver", "tor_dns_port", "tor_exit"),
                status.dnsPath.steps.stream().map(s -> s.id).toList());
        assertEquals("tor", status.dnsPath.steps.get(2).status);
        assertEquals(9053, status.dnsPath.steps.get(3).port);
        assertEquals("ready", status.dnsPath.steps.get(4).status);
        assertEquals(Boolean.TRUE, status.dnsPath.strictFlags.strictNodes);

        assertFalse(status.strictMode.supported);
        assertFalse(status.strictMode.enforced);
        assertFalse(status.strictMode.enabled);
        assertEquals("strict_mode_enforcement_deferred", status.strictMode.reason);
        assertEquals(Boolean.TRUE, status.strictMode.torStrictNodes);
        assertEquals(List.of("ipv4", "ipv6", "quic", "lan"), status.strictMode.plannedBlocks);

        assertTrue(status.capabilities.pathProbe);
        assertTrue(status.capabilities.strictAbortProbe);
        assertTrue(status.capabilities.localGeoIp);
        assertTrue(status.capabilities.controlProtocol);
        assertFalse(status.capabilities.deviceBoundLeakProbe);
        assertFalse(status.capabilities.torTcpEgressProbe);
        assertFalse(status.capabilities.strictModeEnforcement);
        assertTrue(status.notes.contains("tls_quic_bypass_not_inspected"));
        assertTrue(status.warnings.isEmpty());
    }

    @Test
    void strictModeFieldsReflectRealServiceStatesAndCapabilities() {
        TorStrictModeService strict = mock(TorStrictModeService.class);
        when(strict.isReady()).thenReturn(true);
        when(strict.getState()).thenReturn(TorPathState.ACTIVE);
        when(strict.getAppliedState()).thenReturn(TorPathState.ACTIVE);
        when(strict.getGeneration()).thenReturn(7L);
        when(strict.getOutageSince()).thenReturn(null);
        when(strict.getLastTransitionAt()).thenReturn(clock.instant());
        when(strict.getAppliedAt()).thenReturn(clock.instant());
        when(strict.isEnforcedFor("device-1")).thenReturn(false);
        TorStatusService withStrict = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053, strict);

        TorStatusResponse disabled = withStrict.getStatus("device-1");
        assertTrue(disabled.strictMode.supported);
        assertTrue(disabled.strictMode.available);
        assertFalse(disabled.strictMode.enabled);
        assertFalse(disabled.strictMode.enforced);
        assertFalse(disabled.strictMode.failClosed);
        assertEquals("disabled", disabled.strictMode.state);
        assertEquals("strict_disabled", disabled.strictMode.reason);
        assertTrue(disabled.strictMode.plannedBlocks.isEmpty());
        assertEquals(7L, disabled.strictMode.generation);
        assertTrue(disabled.capabilities.strictModeEnforcement);
        assertTrue(disabled.notes.contains("strict_mode_enforced"));
        assertFalse(disabled.notes.contains("strict_mode_enforcement_deferred"));

        device.setTorStrictMode(true);
        when(strict.isEnforcedFor("device-1")).thenReturn(false);
        withStrict.invalidate("device-1");
        TorStatusResponse pending = withStrict.getStatus("device-1");
        assertTrue(pending.strictMode.enabled);
        assertFalse(pending.strictMode.enforced);
        assertFalse(pending.strictMode.failClosed);
        assertEquals("active", pending.strictMode.state);
        assertEquals("enforcement_pending", pending.strictMode.reason);
        assertFalse(pending.strictMode.blocks.ipv4);
        assertFalse(pending.strictMode.blocks.ipv6);
        assertFalse(pending.strictMode.blocks.quic);
        assertFalse(pending.strictMode.blocks.lan);

        when(strict.isEnforcedFor("device-1")).thenReturn(true);
        withStrict.invalidate("device-1");
        TorStatusResponse active = withStrict.getStatus("device-1");
        assertTrue(active.strictMode.enforced);
        assertTrue(active.strictMode.failClosed);
        assertNull(active.strictMode.reason);
        assertFalse(active.strictMode.blocks.ipv4);
        assertTrue(active.strictMode.blocks.ipv6);
        assertTrue(active.strictMode.blocks.quic);
        assertFalse(active.strictMode.blocks.lan);

        when(strict.getState()).thenReturn(TorPathState.OUTAGE);
        when(strict.getAppliedState()).thenReturn(TorPathState.OUTAGE);
        when(strict.getOutageSince()).thenReturn(clock.instant().minusSeconds(2));
        withStrict.invalidate("device-1");
        TorStatusResponse outage = withStrict.getStatus("device-1");
        assertTrue(outage.strictMode.enforced);
        assertTrue(outage.strictMode.failClosed);
        assertNull(outage.strictMode.reason);
        assertEquals("outage", outage.strictMode.state);
        assertNotNull(outage.strictMode.outageSince);
        assertTrue(outage.strictMode.blocks.ipv4);
        assertTrue(outage.strictMode.blocks.ipv6);
        assertTrue(outage.strictMode.blocks.quic);
        assertTrue(outage.strictMode.blocks.lan);

        when(strict.getState()).thenReturn(TorPathState.OUTAGE);
        when(strict.isEnforcedFor("device-1")).thenReturn(false);
        when(strict.isApplyFailed()).thenReturn(true);
        withStrict.invalidate("device-1");
        TorStatusResponse failed = withStrict.getStatus("device-1");
        assertFalse(failed.strictMode.enforced);
        assertEquals("enforcement_failed", failed.strictMode.reason);
        assertFalse(failed.strictMode.failClosed);

        when(strict.isApplyFailed()).thenReturn(false);
        device.setEnabled(false);
        withStrict.invalidate("device-1");
        TorStatusResponse deviceDisabled = withStrict.getStatus("device-1");
        assertFalse(deviceDisabled.strictMode.enabled);
        assertEquals("disabled", deviceDisabled.strictMode.state);
        assertEquals("device_disabled", deviceDisabled.strictMode.reason);
        assertFalse(deviceDisabled.strictMode.available);

        device.setEnabled(true);
        device.setUseAnonymizationService(false);
        withStrict.invalidate("device-1");
        TorStatusResponse notRouted = withStrict.getStatus("device-1");
        assertFalse(notRouted.strictMode.enabled);
        assertEquals("device_not_using_tor", notRouted.strictMode.reason);
    }

    @Test
    void flagsExitCountryMismatchAndUnknownCountry() {
        when(torController.getCurrentExitNodeCountries()).thenReturn(Set.of("fr"));
        TorStatusResponse mismatch = service.getStatus("device-1");
        assertEquals(Boolean.TRUE, mismatch.exitNodes.mismatch);
        assertTrue(mismatch.exitNodes.warnings.contains("exit_country_mismatch"));
        assertTrue(mismatch.warnings.contains("exit_country_mismatch"));

        Path emptyV4 = tempDir.resolve("empty-geoip");
        TorGeoIpDatabase emptyGeo = new TorGeoIpDatabase(emptyV4, emptyV4);
        TorStatusService unknownService = new TorStatusService(control, torController, emptyGeo, deviceService,
                dnsServer, ring, history, clock, 3L, 9053);
        TorStatusResponse unknown = unknownService.getStatus("device-1");
        assertNull(unknown.exitNodes.actual.country);
        assertEquals("no_local_geoip", unknown.exitNodes.actual.reason);
        assertNull(unknown.exitNodes.mismatch);
        assertTrue(unknown.exitNodes.warnings.contains("exit_country_unknown"));
        assertTrue(unknown.exitNodes.warnings.contains("no_local_geoip"));
    }

    @Test
    void reportsControlUnavailableBootstrappingAndCircuitMissing() {
        when(control.getBootstrapPhase()).thenReturn(Optional.empty());
        when(control.isCircuitEstablished()).thenReturn(Optional.empty());
        when(control.getConf("StrictNodes")).thenReturn(new TorControlClient.ConfResult(false, false, null));
        when(control.getConf("ExitNodes")).thenReturn(new TorControlClient.ConfResult(false, false, null));
        when(control.getCircuits()).thenReturn(List.of());
        when(control.getConnectionState()).thenReturn(new TorControlConnectionState(
                false, false, clock.instant(), null, null, "control_unavailable", clock.instant(),
                clock.instant(), "control_unavailable"));

        TorStatusResponse unavailable = service.getStatus("device-1");
        assertEquals("control_unavailable", unavailable.status);
        assertFalse(unavailable.control.available);
        assertEquals("control_unavailable", unavailable.control.reason);
        assertFalse(unavailable.bootstrap.available);
        assertEquals("control_unavailable", unavailable.bootstrap.reason);
        assertNull(unavailable.bootstrap.percentage);
        assertTrue(unavailable.warnings.contains("tor_control_unavailable"));
        assertEquals("control_unavailable", unavailable.exitNodes.actual.reason,
                "non-empty actual exit reason must survive into exitNodes.actual");
        assertNull(unavailable.exitNodes.actual.circuitId);
        assertNull(unavailable.exitNodes.actual.exitFingerprint);
        assertNull(unavailable.exitNodes.actual.exitAddress);
        assertNull(unavailable.exitNodes.actual.country);
        assertEquals("unknown", unavailable.dnsPath.steps.get(4).status);
        assertFalse(unavailable.control.eventConnected);

        when(control.getConnectionState()).thenReturn(connectedState());
        when(control.getBootstrapPhase()).thenReturn(Optional.of(
                new TorBootstrapPhase("NOTICE BOOTSTRAP PROGRESS=25 TAG=loading_descriptors SUMMARY=\"Loading\"",
                        "loading_descriptors", 25, "Loading", null)));
        when(control.isCircuitEstablished()).thenReturn(Optional.of(Boolean.FALSE));
        when(control.getConf("StrictNodes")).thenReturn(new TorControlClient.ConfResult(true, true, "1"));
        when(control.getConf("ExitNodes")).thenReturn(new TorControlClient.ConfResult(true, false, null));
        TorStatusResponse bootstrapping = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053).getStatus("device-1");
        assertEquals("bootstrapping", bootstrapping.status);
        assertEquals(25, bootstrapping.bootstrap.percentage);
        assertEquals(Boolean.FALSE, bootstrapping.circuitEstablished);
        assertTrue(bootstrapping.exitNodes.warnings.contains("no_circuit"));
        assertEquals("circuit_missing", bootstrapping.dnsPath.steps.get(4).status);

        when(control.getBootstrapPhase()).thenReturn(Optional.of(
                new TorBootstrapPhase("NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"", "done", 100, "Done", null)));
        when(control.isCircuitEstablished()).thenReturn(Optional.of(Boolean.FALSE));
        TorStatusResponse noCircuit = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053).getStatus("device-1");
        assertEquals("circuit_not_established", noCircuit.status);
    }

    @Test
    void statesDisabledAndNotRoutedHonestlyNeverZeroPercent() {
        when(dnsServer.getDefaultResolver()).thenReturn("custom");
        device.setUseAnonymizationService(false);
        TorStatusResponse disabled = service.getStatus("device-1");
        assertEquals("tor_disabled", disabled.status);
        assertFalse(disabled.device.usesTor);
        assertFalse(disabled.bootstrap.available);
        assertNull(disabled.bootstrap.percentage);
        assertEquals("tor_disabled", disabled.bootstrap.reason);
        assertTrue(disabled.warnings.contains("tor_disabled"));
        assertEquals("tor_disabled", disabled.exitNodes.actual.reason,
                "non-routed/disabled status must keep the device-state actual reason");
        assertNull(disabled.exitNodes.actual.circuitId);
        assertNull(disabled.exitNodes.actual.exitFingerprint);
        assertNull(disabled.exitNodes.actual.exitNickname);
        assertNull(disabled.exitNodes.actual.exitAddress);
        assertNull(disabled.exitNodes.actual.country);
        assertNull(disabled.exitNodes.actual.countrySource);
        assertEquals(List.of("de", "nl"), disabled.exitNodes.configuredCountries,
                "configured intent is still shown for a Tor-disabled device");
        assertEquals("tor-controller", disabled.exitNodes.configuredSource);
        assertNull(disabled.exitNodes.mismatch);
        assertFalse(disabled.dnsPath.overTor);
        assertFalse(disabled.dnsPath.mismatch);

        when(dnsServer.getDefaultResolver()).thenReturn("tor");
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(false);
        TorStatusResponse notRouted = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053).getStatus("device-1");
        assertEquals("not_routed", notRouted.status);
        assertFalse(notRouted.bootstrap.available);
        assertNull(notRouted.bootstrap.percentage);
        assertEquals("not_routed", notRouted.bootstrap.reason);
        assertTrue(notRouted.warnings.contains("device_not_routed_through_tor"));
        assertTrue(notRouted.warnings.contains("dns_tor_without_tor_routing"));
        assertTrue(notRouted.dnsPath.mismatch);
        assertEquals("not_routed", notRouted.exitNodes.actual.reason);
        assertNull(notRouted.exitNodes.actual.circuitId);
        assertNull(notRouted.exitNodes.actual.exitAddress);
        assertNull(notRouted.exitNodes.actual.country);
        assertEquals(List.of("de", "nl"), notRouted.exitNodes.configuredCountries);
        assertNull(notRouted.exitNodes.mismatch);
        verify(control, times(0)).getBootstrapPhase();

        device.setEnabled(false);
        TorStatusResponse deviceDisabled = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053).getStatus("device-1");
        assertEquals("device_disabled", deviceDisabled.status);
        assertTrue(deviceDisabled.warnings.contains("device_disabled"));
        assertEquals("device_disabled", deviceDisabled.exitNodes.actual.reason);
        assertNull(deviceDisabled.exitNodes.actual.circuitId);
        assertNull(deviceDisabled.exitNodes.actual.country);
        assertEquals(List.of("de", "nl"), deviceDisabled.exitNodes.configuredCountries);
    }

    @Test
    void flagsDnsPathMismatchForTorDeviceWithUpstreamResolver() {
        when(dnsServer.getAssignedResolver("device-1")).thenReturn("custom");
        when(dnsServer.getDefaultResolver()).thenReturn("custom");
        TorStatusResponse status = service.getStatus("device-1");
        assertTrue(status.dnsPath.deviceRoutedThroughTor);
        assertFalse(status.dnsPath.usesTorResolver);
        assertFalse(status.dnsPath.overTor);
        assertTrue(status.dnsPath.mismatch);
        assertEquals("custom", status.dnsPath.resolver);
        assertEquals("device_override", status.dnsPath.resolverSource);
        assertTrue(status.dnsPath.warnings.contains("dns_not_over_tor"));
        assertEquals("upstream", status.dnsPath.steps.get(2).status);
        assertEquals("not_used", status.dnsPath.steps.get(3).status);
        assertEquals("not_used", status.dnsPath.steps.get(4).status);
    }

    @Test
    void explicitNonTorDeviceOverrideStaysNonTorWhenDefaultResolverIsTor() {
        when(dnsServer.getAssignedResolver("device-1")).thenReturn("custom");
        when(dnsServer.getDefaultResolver()).thenReturn("tor");
        TorStatusResponse status = service.getStatus("device-1");
        assertEquals("custom", status.dnsPath.resolver);
        assertEquals("tor", status.dnsPath.defaultResolver);
        assertEquals("device_override", status.dnsPath.resolverSource);
        assertFalse(status.dnsPath.usesTorResolver,
                "explicit non-Tor device override must not be labelled Tor just because default resolver is tor");
        assertTrue(status.dnsPath.deviceRoutedThroughTor);
        assertFalse(status.dnsPath.overTor);
        assertTrue(status.dnsPath.mismatch);
        assertTrue(status.dnsPath.warnings.contains("dns_not_over_tor"));
        assertEquals("upstream", status.dnsPath.steps.get(2).status);
        assertEquals("custom", status.dnsPath.steps.get(2).resolver);
        assertEquals("not_used", status.dnsPath.steps.get(3).status);
        assertEquals("not_used", status.dnsPath.steps.get(4).status);
    }

    @Test
    void mapsDisturbanceRingScopeAndReconnectFailureAndLastProbe() {
        Instant start = Instant.parse("2027-01-01T09:00:00Z");
        TorDisturbanceEvent newest = new TorDisturbanceEvent(Instant.parse("2027-01-01T09:55:00Z"),
                "WARN", "CIRCUIT_FAILED", "circuit failed", start);
        when(ring.listRecent()).thenReturn(List.of(newest));
        TorStatusResponse status = service.getStatus("device-1");
        assertTrue(status.disturbance.hasDisturbance);
        assertEquals("sinceRestart", status.disturbance.sinceLabel);
        assertEquals("2027-01-01T09:00:00Z", status.disturbance.since);
        assertEquals("WARN", status.disturbance.last.level);
        assertEquals("CIRCUIT_FAILED", status.disturbance.last.event);
        assertEquals("adminconsole.doctor.tor.disturbance.present", status.disturbance.messageKey);

        TorDisturbanceEvent older = new TorDisturbanceEvent(Instant.parse("2027-01-01T08:55:00Z"),
                "NOTICE", "OLD", "old", Instant.parse("2027-01-01T08:00:00Z"));
        when(ring.listRecent()).thenReturn(List.of(newest, older));
        clock.advanceSeconds(4);
        when(control.getConnectionState()).thenReturn(new TorControlConnectionState(
                true, false, clock.instant(), clock.instant(), clock.instant(), "eof", clock.instant(),
                clock.instant(), "eof"));
        TorStatusResponse retained = service.getStatus("device-1");
        assertEquals("retained", retained.disturbance.sinceLabel);
        assertEquals("2027-01-01T08:55:00Z", retained.disturbance.since);
        assertNotNull(retained.disturbance.lastReconnectFailure);
        assertEquals("eof", retained.disturbance.lastReconnectFailure.reason);
        assertTrue(retained.control.lastError != null);

        TorStatusResponse.LastProbe probe = new TorStatusResponse.LastProbe();
        probe.at = "2027-01-01T10:00:00Z";
        probe.latencyMs = 42L;
        probe.target = "ipv4.eblocker.org";
        probe.family = "ipv4";
        probe.method = "tor_dns";
        probe.outcome = "over_tor";
        probe.success = true;
        probe.runId = "run-1";
        history.record("device-1", probe);
        clock.advanceSeconds(4);
        TorStatusResponse withProbe = service.getStatus("device-1");
        assertTrue(withProbe.latency.measured);
        assertEquals(42L, withProbe.latency.lastProbe.latencyMs);
        assertEquals("ipv4.eblocker.org", withProbe.latency.lastProbe.target);
        assertNull(withProbe.latency.messageKey);
    }

    @Test
    void cachesStatusForConfiguredSecondsAndInvalidates() {
        TorStatusResponse first = service.getStatus("device-1");
        clock.advanceSeconds(2);
        TorStatusResponse second = service.getStatus("device-1");
        assertTrue(first == second);
        verify(control, times(1)).getBootstrapPhase();

        clock.advanceSeconds(2);
        TorStatusResponse third = service.getStatus("device-1");
        assertFalse(first == third);
        verify(control, times(2)).getBootstrapPhase();

        service.invalidate("device-1");
        service.getStatus("device-1");
        verify(control, times(3)).getBootstrapPhase();
    }

    @Test
    void validatesDeviceAndCacheClamp() {
        assertThrows(org.eblocker.server.http.web.exception.BadRequestException.class,
                () -> service.getStatus("unknown"));
        assertThrows(org.eblocker.server.http.web.exception.BadRequestException.class,
                () -> service.getStatus(" "));
        assertEquals(1L, TorStatusService.clampCacheSeconds(-5));
        assertEquals(3L, TorStatusService.clampCacheSeconds(0));
        assertEquals(60L, TorStatusService.clampCacheSeconds(999));
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void probeCapabilitiesAndNotesReflectRealHelperReadiness() {
        TorTcpEgressProbeService tcpEgress = mock(TorTcpEgressProbeService.class);
        TorDeviceLeakProbeService deviceLeak = mock(TorDeviceLeakProbeService.class);
        when(tcpEgress.isAvailable()).thenReturn(true);
        when(deviceLeak.isAvailable()).thenReturn(true);
        TorStrictModeService strict = mock(TorStrictModeService.class);
        when(strict.isReady()).thenReturn(true);
        when(strict.getState()).thenReturn(TorPathState.ACTIVE);
        when(strict.getAppliedState()).thenReturn(TorPathState.ACTIVE);
        TorStatusService ready = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053, strict, tcpEgress, deviceLeak);
        TorStatusResponse readyStatus = ready.getStatus("device-1");
        assertTrue(readyStatus.capabilities.deviceBoundLeakProbe);
        assertTrue(readyStatus.capabilities.torTcpEgressProbe);
        assertFalse(readyStatus.notes.contains("probes_host_scope_only"));
        assertFalse(readyStatus.notes.contains("device_bound_probe_unavailable"));
        assertTrue(readyStatus.notes.contains("strict_mode_enforced"));

        when(tcpEgress.isAvailable()).thenReturn(false);
        when(deviceLeak.isAvailable()).thenReturn(false);
        TorStatusService legacy = new TorStatusService(control, torController, geoIp, deviceService,
                dnsServer, ring, history, clock, 3L, 9053, null, tcpEgress, deviceLeak);
        TorStatusResponse unavailableStatus = legacy.getStatus("device-1");
        assertFalse(unavailableStatus.capabilities.deviceBoundLeakProbe);
        assertFalse(unavailableStatus.capabilities.torTcpEgressProbe);
        assertTrue(unavailableStatus.notes.contains("probes_host_scope_only"));
        assertTrue(unavailableStatus.notes.contains("device_bound_probe_unavailable"));
    }

}
