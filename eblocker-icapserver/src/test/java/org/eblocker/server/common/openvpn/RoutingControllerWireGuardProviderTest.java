package org.eblocker.server.common.openvpn;

import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoutingControllerWireGuardProviderTest {

    private static final String RECONFIGURE_TABLES = "reconfigureTables";
    private static final String RECONFIGURE_POLICY = "reconfigurePolicy";
    private static final String PROVIDER_ROUTES = "wireguard_provider_routes";

    @TempDir
    Path tempDir;

    private Path rtTablesFile;
    private Path rtTablesResult;
    private ScriptRunner scriptRunner;
    private RoutingController routingController;

    @BeforeEach
    void setUp() throws Exception {
        rtTablesFile = tempDir.resolve("rt_tables");
        Files.writeString(rtTablesFile, "255 local\n", StandardCharsets.UTF_8);
        rtTablesResult = tempDir.resolve("rt_tables.result");
        scriptRunner = Mockito.mock(ScriptRunner.class);
        when(scriptRunner.runScript(any(String.class), any(String[].class))).thenReturn(0);
        when(scriptRunner.runScript(any(String.class))).thenReturn(0);
        routingController = new RoutingController(rtTablesFile.toString(), rtTablesResult.toString(),
                "openvpn", 100, 1, 9, RECONFIGURE_TABLES, RECONFIGURE_POLICY,
                "setClientRoute", "setClientRouteIp6", "clearClientRoute", scriptRunner);
    }

    @Test
    void providerRoutesSharePoolButUseWireguardTablePrefixAndRules() throws Exception {
        Integer openvpnRoute = routingController.createRoute();
        Integer providerRoute = routingController.createWireGuardProviderRoute();
        assertEquals(1, openvpnRoute);
        assertEquals(2, providerRoute);
        assertEquals(List.of(2), routingController.getAllocatedProviderRoutes());

        String tables = Files.readString(rtTablesResult, StandardCharsets.UTF_8);
        assertTrue(tables.contains("101  openvpn1"), tables);
        assertTrue(tables.contains("102  wireguard2"), tables);

        verify(scriptRunner, Mockito.times(2)).runScript(RECONFIGURE_POLICY,
                "-4", "openvpn", "100", "1");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY,
                "-4", "wireguard", "100", "2");
        verify(scriptRunner, Mockito.times(2)).runScript(RECONFIGURE_POLICY,
                "-6", "openvpn", "100", "1");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY,
                "-6", "wireguard", "100", "2");

        routingController.setWireGuardProviderRoutes(2, "wg1", List.of("0.0.0.0/0"));
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{
                "--offset", "100", "set", "2", "wg1", "0.0.0.0/0"});

        routingController.deleteWireGuardProviderRoute(2);
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{"--offset", "100", "clear", "2"});
        assertEquals(List.of(), routingController.getAllocatedProviderRoutes());
        String afterDelete = Files.readString(rtTablesResult, StandardCharsets.UTF_8);
        assertTrue(afterDelete.contains("101  openvpn1"), afterDelete);
        assertFalse(afterDelete.contains("wireguard2"), afterDelete);
        // OpenVPN route is still allocated and not released.
        routingController.deleteRoute(1);
        assertTrue(routingController.getAllocatedProviderRoutes().isEmpty());
    }

    @Test
    void rejectsInvalidProviderRouteArgumentsAndNeverTouchesOpenVpnAllocation() {
        Integer providerRoute = routingController.createWireGuardProviderRoute();
        assertEquals(1, providerRoute);

        assertThrows(IllegalArgumentException.class,
                () -> routingController.setWireGuardProviderRoutes(99, "wg1", List.of("0.0.0.0/0")));
        assertThrows(IllegalArgumentException.class,
                () -> routingController.setWireGuardProviderRoutes(1, "eth0", List.of("0.0.0.0/0")));
        assertThrows(IllegalArgumentException.class,
                () -> routingController.setWireGuardProviderRoutes(1, "wg1", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> routingController.setWireGuardProviderRoutes(1, "wg1", List.of("0.0.0.0/0; rm -rf /")));
        assertThrows(IllegalArgumentException.class, () -> routingController.clearWireGuardProviderRoutes(0));
        assertThrows(IllegalArgumentException.class, () -> routingController.clearWireGuardProviderRoutes(255));

        routingController.deleteRoute(providerRoute);
        assertTrue(routingController.getAllocatedProviderRoutes().contains(providerRoute));
    }

    @Test
    void cleanupAndReleaseOnlyRemoveWireguardPrefixRulesAndTables() throws Exception {
        Integer openvpnRoute = routingController.createRoute();
        Integer providerRoute = routingController.createWireGuardProviderRoute();
        Mockito.clearInvocations(scriptRunner);

        routingController.cleanupStaleWireGuardProviderRoutes();
        verify(scriptRunner).runScript(PROVIDER_ROUTES, "--offset", "100", "cleanup");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-4", "wireguard", "100");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-6", "wireguard", "100");
        Mockito.verify(scriptRunner, Mockito.never()).runScript(RECONFIGURE_POLICY,
                "-4", "openvpn", "100");

        Mockito.clearInvocations(scriptRunner);
        routingController.releaseAllWireGuardProviderRoutes();
        assertTrue(routingController.getAllocatedProviderRoutes().isEmpty());
        verify(scriptRunner).runScript(PROVIDER_ROUTES, "--offset", "100", "cleanup");
        String tables = Files.readString(rtTablesResult, StandardCharsets.UTF_8);
        assertTrue(tables.contains("101  openvpn1"), tables);
        assertFalse(tables.contains("wireguard"), tables);
        // OpenVPN route still deletable/releasable.
        routingController.deleteRoute(openvpnRoute);
        assertTrue(routingController.hasAvailableRoute());
    }

    @Test
    void deletingLastProviderRouteCleansWireguardPrefixPolicyRules() throws Exception {
        Integer providerRoute = routingController.createWireGuardProviderRoute();
        assertEquals(1, providerRoute);
        Mockito.clearInvocations(scriptRunner);

        routingController.deleteWireGuardProviderRoute(providerRoute);
        // Explicit deterministic priority deletion works even after rt_tables
        // no longer resolves wireguard<id> to a table name.
        verify(scriptRunner).runScript(RECONFIGURE_POLICY,
                new String[]{"-4", "--delete-prefs", "100", "1"});
        verify(scriptRunner).runScript(RECONFIGURE_POLICY,
                new String[]{"-6", "--delete-prefs", "100", "1"});
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{"--offset", "100", "clear", "1"});
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-4", "wireguard", "100");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-6", "wireguard", "100");
        assertEquals(List.of(), routingController.getAllocatedProviderRoutes());
        String tables = Files.readString(rtTablesResult, StandardCharsets.UTF_8);
        assertFalse(tables.contains("wireguard"), tables);
    }

    @Test
    void constructorRecordsStaleWireguardRoutesAndCleanupDeletesExplicitPrefs() throws Exception {
        Path rtTables = tempDir.resolve("rt_tables_stale");
        Files.writeString(rtTables,
                "255 local\n# do not edit this or below this line - generated by icapserver\n"
                        + "101  openvpn1\n105  wireguard5\n",
                StandardCharsets.UTF_8);
        RoutingController controller = new RoutingController(rtTables.toString(),
                tempDir.resolve("rt_tables_stale.result").toString(),
                "openvpn", 100, 1, 9, RECONFIGURE_TABLES, RECONFIGURE_POLICY,
                "setClientRoute", "setClientRouteIp6", "clearClientRoute", scriptRunner);
        Mockito.clearInvocations(scriptRunner);

        controller.cleanupStaleWireGuardProviderRoutes(List.of(7));
        verify(scriptRunner).runScript(RECONFIGURE_POLICY,
                new String[]{"-4", "--delete-prefs", "100", "5", "7"});
        verify(scriptRunner).runScript(RECONFIGURE_POLICY,
                new String[]{"-6", "--delete-prefs", "100", "5", "7"});
        verify(scriptRunner).runScript(PROVIDER_ROUTES, "--offset", "100", "cleanup");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-4", "wireguard", "100");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-6", "wireguard", "100");

        // Stale ids are consumed; a second cleanup without extra ids only runs
        // the name-based prefix reconciliation (no --delete-prefs call).
        Mockito.clearInvocations(scriptRunner);
        controller.cleanupStaleWireGuardProviderRoutes();
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-4", "wireguard", "100");
        verify(scriptRunner).runScript(RECONFIGURE_POLICY, "-6", "wireguard", "100");
        Mockito.verify(scriptRunner, Mockito.times(2)).runScript(Mockito.eq(RECONFIGURE_POLICY),
                Mockito.any(String[].class));
        verify(scriptRunner).runScript(PROVIDER_ROUTES, "--offset", "100", "cleanup");
    }

    @Test
    void providerDnsPolicyRulesUseDnsSetAndClearCommands() throws Exception {
        Integer providerRoute = routingController.createWireGuardProviderRoute();
        assertEquals(1, providerRoute);

        routingController.setWireGuardProviderDnsRules(providerRoute,
                List.of("10.0.0.53", "2001:db8::53"));
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{
                "--offset", "100", "dns-set", "1", "10.0.0.53", "2001:db8::53"});
        routingController.setWireGuardProviderDnsRules(providerRoute, List.of());
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{"--offset", "100", "dns-set", "1"});
        routingController.clearWireGuardProviderDnsRules(providerRoute);
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{"--offset", "100", "dns-clear", "1"});

        assertThrows(IllegalArgumentException.class,
                () -> routingController.setWireGuardProviderDnsRules(99, List.of("10.0.0.53")));
        assertThrows(IllegalArgumentException.class,
                () -> routingController.setWireGuardProviderDnsRules(providerRoute, List.of("10.0.0.53; rm -rf /")));
        assertThrows(IllegalArgumentException.class,
                () -> routingController.clearWireGuardProviderDnsRules(0));

        when(scriptRunner.runScript(eq(PROVIDER_ROUTES), any(String[].class))).thenReturn(3);
        assertThrows(IllegalStateException.class,
                () -> routingController.setWireGuardProviderDnsRules(providerRoute, List.of("10.0.0.53")));
        assertThrows(IllegalStateException.class,
                () -> routingController.clearWireGuardProviderDnsRules(providerRoute));
    }

    @Test
    void scriptFailuresForProviderRoutesAreReported() throws Exception {
        routingController.createWireGuardProviderRoute();
        when(scriptRunner.runScript(eq(PROVIDER_ROUTES), any(String[].class))).thenReturn(3);
        assertThrows(IllegalStateException.class,
                () -> routingController.setWireGuardProviderRoutes(1, "wg1", List.of("10.0.0.0/8")));
        assertThrows(IllegalStateException.class, () -> routingController.clearWireGuardProviderRoutes(1));
    }

    @Test
    void passesConfiguredRouteTableOffsetToProviderRoutesHelper() throws Exception {
        RoutingController controller = new RoutingController(rtTablesFile.toString(),
                rtTablesResult.toString(), "openvpn", "wireguard", 120, 1, 9, RECONFIGURE_TABLES,
                RECONFIGURE_POLICY, "setClientRoute", "setClientRouteIp6", "clearClientRoute",
                PROVIDER_ROUTES, scriptRunner);
        Integer providerRoute = controller.createWireGuardProviderRoute();
        assertEquals(1, providerRoute);
        controller.setWireGuardProviderRoutes(providerRoute, "wg1", List.of("10.0.0.0/8"));
        controller.setWireGuardProviderDnsRules(providerRoute, List.of("10.0.0.53"));
        controller.clearWireGuardProviderDnsRules(providerRoute);
        controller.clearWireGuardProviderRoutes(providerRoute);
        controller.cleanupStaleWireGuardProviderRoutes();

        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{
                "--offset", "120", "set", "1", "wg1", "10.0.0.0/8"});
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{
                "--offset", "120", "dns-set", "1", "10.0.0.53"});
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{
                "--offset", "120", "dns-clear", "1"});
        verify(scriptRunner).runScript(PROVIDER_ROUTES, new String[]{
                "--offset", "120", "clear", "1"});
        verify(scriptRunner).runScript(PROVIDER_ROUTES, "--offset", "120", "cleanup");
    }

    @Test
    void skipsRouteIdsWhoseNumericTableCollidesWithReservedSystemTables() throws Exception {
        RoutingController controller = new RoutingController(rtTablesFile.toString(),
                rtTablesResult.toString(), "openvpn", "wireguard", 100, 152, 156, RECONFIGURE_TABLES,
                RECONFIGURE_POLICY, "setClientRoute", "setClientRouteIp6", "clearClientRoute",
                PROVIDER_ROUTES, scriptRunner);
        // offset 100 + ids 153/154/155 maps to reserved tables 253/254/255.
        assertEquals(152, controller.createWireGuardProviderRoute());
        assertEquals(156, controller.createWireGuardProviderRoute());
        org.junit.jupiter.api.Assertions.assertNull(controller.createWireGuardProviderRoute());
        assertEquals(List.of(152, 156), controller.getAllocatedProviderRoutes());
    }

    @Test
    void detectsStaleWireguardTablesInRtTables() throws Exception {
        Files.writeString(rtTablesFile, "255 local\n101  openvpn1\n105  wireguard5\n", StandardCharsets.UTF_8);
        routingController = new RoutingController(rtTablesFile.toString(), rtTablesResult.toString(),
                "openvpn", 100, 1, 9, RECONFIGURE_TABLES, RECONFIGURE_POLICY,
                "setClientRoute", "setClientRouteIp6", "clearClientRoute", scriptRunner);
        assertTrue(routingController.hasStaleWireGuardProviderTables());
        Integer route = routingController.createWireGuardProviderRoute();
        // Newly allocated route is 1, stale wireguard5 remains detected.
        assertEquals(1, route);
        assertTrue(routingController.hasStaleWireGuardProviderTables());
        routingController.deleteWireGuardProviderRoute(route);
        Files.writeString(rtTablesFile, "255 local\n105  wireguard5\n", StandardCharsets.UTF_8);
        assertTrue(routingController.hasStaleWireGuardProviderTables());
    }
}
