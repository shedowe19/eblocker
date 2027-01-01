package org.eblocker.server.common.network.unix;

import org.eblocker.server.common.Environment;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.unix.firewall.TableGeneratorIp4;
import org.eblocker.server.common.network.unix.firewall.TorStrictFirewallSnapshot;
import org.eblocker.server.common.tor.TorPathState;
import org.eblocker.server.http.service.ParentalControlAccessRestrictionsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

class FirewallConfigurationTorStrictTest {

    @TempDir
    Path tempDir;

    private FirewallConfigurationIp4 configuration;
    private Device strictDevice;

    @BeforeEach
    void setUp() {
        NetworkConfiguration networkConfiguration = Mockito.mock(NetworkConfiguration.class);
        when(networkConfiguration.getIpAddress()).thenReturn("192.168.0.10");
        when(networkConfiguration.getGateway()).thenReturn("192.168.0.1");
        when(networkConfiguration.getNetworkMask()).thenReturn("255.255.255.0");
        when(networkConfiguration.getVpnIpAddress()).thenReturn(null);
        NetworkServices networkServices = Mockito.mock(NetworkServices.class);
        when(networkServices.getCurrentNetworkConfiguration()).thenReturn(networkConfiguration);
        ParentalControlAccessRestrictionsService restrictions =
                Mockito.mock(ParentalControlAccessRestrictionsService.class);
        Mockito.when(restrictions.isAccessPermitted(Mockito.any())).thenReturn(true);
        Environment environment = Mockito.mock(Environment.class);
        Mockito.when(environment.isServer()).thenReturn(false);
        TableGeneratorIp4 generator = new TableGeneratorIp4("eth0", "tun33", "10.8.0.0", "255.255.255.0",
                3128, 3130, 3140, 13, 3000, 3443, "169.254.93.109", 3003, 3004,
                "169.254.94.109", "malware", 1194, 5300, 12346, 9053, 256);
        configuration = new FirewallConfigurationIp4(
                tempDir.resolve("firewall.conf").toString(),
                tempDir.resolve("firewall.conf.delta").toString(),
                generator, networkServices, restrictions, environment);

        strictDevice = new Device();
        strictDevice.setId("device:112233445566");
        strictDevice.setEnabled(true);
        strictDevice.setUseAnonymizationService(true);
        strictDevice.setRouteThroughTor(true);
        strictDevice.setTorStrictMode(true);
        strictDevice.setIpAddresses(List.of(Ip4Address.parse("192.168.0.50")));
    }

    private Set<Device> devices() {
        return new HashSet<>(Set.of(strictDevice));
    }

    private TorStrictFirewallSnapshot snapshot(TorPathState state) {
        return new TorStrictFirewallSnapshot(state,
                List.of("192.168.0.50"), List.of(), List.of("11:22:33:44:55:66"),
                List.of("192.168.0.10"), List.of());
    }

    @Test
    void deltaIsEmptyOnRepeatAndApplyFailureKeepsActiveTables() throws Exception {
        Path full = tempDir.resolve("firewall.conf");
        Path delta = tempDir.resolve("firewall.conf.delta");
        configuration.setTorStrictState(snapshot(TorPathState.OUTAGE));
        assertTrue(configuration.enable(devices(), new HashSet<>(), true, true, true, false, true, () -> true));
        assertTrue(Files.readString(full).contains(":TOR-STRICT -"));
        assertTrue(Files.readString(full).contains("-j TOR-STRICT"));

        assertTrue(configuration.enable(devices(), new HashSet<>(), true, true, true, false, true, () -> true));
        assertFalse(Files.readString(delta).contains("TOR-STRICT"), "identical generation produces no strict delta");

        // Failed apply must not advance activeTables: the next successful apply
        // diffs against the last successfully applied tables.
        configuration.setTorStrictState(snapshot(TorPathState.ACTIVE));
        assertFalse(configuration.enable(devices(), new HashSet<>(), true, true, true, false, true, () -> false));
        assertTrue(Files.readString(delta).contains("TOR-STRICT"));
        assertTrue(configuration.enable(devices(), new HashSet<>(), true, true, true, false, true, () -> true));
        assertTrue(Files.readString(delta).contains("--dport 443"), Files.readString(delta));
    }

    @Test
    void chainAndJumpAreRemovedWhenNoStrictDevicesRemain() throws Exception {
        Path full = tempDir.resolve("firewall.conf");
        Path delta = tempDir.resolve("firewall.conf.delta");
        configuration.setTorStrictState(snapshot(TorPathState.OUTAGE));
        assertTrue(configuration.enable(devices(), new HashSet<>(), true, true, true, false, true, () -> true));
        assertTrue(Files.readString(full).contains(":TOR-STRICT"));

        configuration.setTorStrictState(TorStrictFirewallSnapshot.empty());
        assertTrue(configuration.enable(new HashSet<>(), new HashSet<>(), true, true, true, false, true, () -> true));
        String deltaContent = Files.readString(delta);
        assertTrue(deltaContent.contains("-D PREROUTING 1"), deltaContent);
        assertTrue(deltaContent.contains("-F TOR-STRICT"), deltaContent);
        assertTrue(deltaContent.contains("-X TOR-STRICT"), deltaContent);
        assertFalse(Files.readString(full).contains("TOR-STRICT"));
    }
}
