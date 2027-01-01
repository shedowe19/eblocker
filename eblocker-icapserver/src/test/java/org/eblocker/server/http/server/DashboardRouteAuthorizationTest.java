/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.server;

import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.RouteMapping;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DashboardRouteAuthorizationTest {

    @Test
    public void dashboardRoutesWithDeviceOrUserParametersAreFlagged() {
        EblockerHttpsServer httpsServer = createServer();
        RouteMapping mapping = httpsServer.getWebServer().buildRouteMapping();
        List<Route> routes = allRoutes(mapping);
        List<String> violations = new ArrayList<>();
        for (Route route : routes) {
            String name = route.getName();
            if (name == null || !name.startsWith("dashboard.")) {
                continue;
            }
            String pattern = route.getPattern();
            if (pattern.contains("{deviceId}") && !route.isFlagged(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID)) {
                violations.add(name + " (" + pattern + ") is missing VERIFY_DEVICE_ID");
            }
            if (pattern.contains("{userId}") && !route.isFlagged(DashboardAuthorizationProcessor.VERIFY_USER_ID)) {
                violations.add(name + " (" + pattern + ") is missing VERIFY_USER_ID");
            }
            if (pattern.contains("{device}")) {
                violations.add(name + " (" + pattern + ") still uses unrouted {device} parameter");
            }
        }
        assertTrue(violations.isEmpty(), "Dashboard route authorization violations: " + violations);
    }

    @Test
    public void diagnosticToolRoutesAreAdminConsoleScopedAndMethodBound() {
        EblockerHttpsServer httpsServer = createServer();
        List<Route> routes = allRoutes(httpsServer.getWebServer().buildRouteMapping());

        assertDiagnosticRoute(routes, HttpMethod.GET, "adminconsole.diagnosticTools.tools.route",
                "/api/adminconsole/diagnostic-tools/tools");
        assertDiagnosticRoute(routes, HttpMethod.GET, "adminconsole.diagnosticTools.runs.get.route",
                "/api/adminconsole/diagnostic-tools/runs");
        assertDiagnosticRoute(routes, HttpMethod.POST, "adminconsole.diagnosticTools.runs.start.route",
                "/api/adminconsole/diagnostic-tools/runs");
        assertDiagnosticRoute(routes, HttpMethod.GET, "adminconsole.diagnosticTools.runs.one.route",
                "/api/adminconsole/diagnostic-tools/runs/{id}");
        assertDiagnosticRoute(routes, HttpMethod.POST, "adminconsole.diagnosticTools.runs.end.route",
                "/api/adminconsole/diagnostic-tools/runs/{id}/end");
        assertDiagnosticRoute(routes, HttpMethod.POST, "adminconsole.diagnosticTools.runs.cancel.route",
                "/api/adminconsole/diagnostic-tools/runs/{id}/cancel");
        assertDiagnosticRoute(routes, HttpMethod.GET, "adminconsole.diagnosticTools.runs.markers.get.route",
                "/api/adminconsole/diagnostic-tools/runs/{id}/markers");
        assertDiagnosticRoute(routes, HttpMethod.POST, "adminconsole.diagnosticTools.runs.markers.add.route",
                "/api/adminconsole/diagnostic-tools/runs/{id}/markers");
        assertDiagnosticRoute(routes, HttpMethod.GET, "adminconsole.diagnosticTools.runs.events.route",
                "/api/adminconsole/diagnostic-tools/runs/{id}/events");
        assertDiagnosticRoute(routes, HttpMethod.GET, "adminconsole.diagnosticTools.audit.route",
                "/api/adminconsole/diagnostic-tools/audit");
    }

    private static void assertDiagnosticRoute(List<Route> routes, HttpMethod method, String name, String pattern) {
        Route route = findRoute(routes, method, name);
        assertNotNull(route, "missing diagnostic route " + name);
        assertEquals(pattern, route.getPattern(), "unexpected pattern for " + name);
        assertTrue(route.getName().startsWith("adminconsole."), "route must be adminconsole scoped: " + name);
    }

    @Test
    public void crossDeviceAndCrossUserDashboardRoutesAreFlagged() {
        EblockerHttpsServer httpsServer = createServer();
        List<Route> routes = allRoutes(httpsServer.getWebServer().buildRouteMapping());

        assertFlagged(routes, HttpMethod.GET, "dashboard.parentalcontrol.usage.by.id",
                DashboardAuthorizationProcessor.VERIFY_USER_ID);
        assertFlagged(routes, HttpMethod.GET, "dashboard.parentalcontrol.usage.by.id",
                DashboardAuthorizationProcessor.ALLOW_PARENT_CHILD_ACCESS);
        assertFlagged(routes, HttpMethod.POST, "dashboard.users.changePin.route",
                DashboardAuthorizationProcessor.VERIFY_USER_ID);
        assertFlagged(routes, HttpMethod.GET, "dashboard.vpn.server.filename.get",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        assertFlagged(routes, HttpMethod.GET, "dashboard.vpn.server.certificates.downloadClientConf.get",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        assertFlagged(routes, HttpMethod.GET, "dashboard.vpn.getVpnStatusByDevice.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        assertFlagged(routes, HttpMethod.PUT, "dashboard.vpn.setVpnDeviceStatus.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        assertFlagged(routes, HttpMethod.GET, "dashboard.useragent.getCloakedUserAgentByDeviceId.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        assertFlagged(routes, HttpMethod.GET, "dashboard.useragent.getCloakedUserAgentByDeviceId.route",
                DashboardAuthorizationProcessor.VERIFY_USER_ID);
        assertFlagged(routes, HttpMethod.PUT, "dashboard.useragent.setCloakedUserAgentByDeviceId.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        assertFlagged(routes, HttpMethod.PUT, "dashboard.useragent.setCloakedUserAgentByDeviceId.route",
                DashboardAuthorizationProcessor.VERIFY_USER_ID);
        assertFlagged(routes, HttpMethod.PUT, "dashboard.device.update",
                DashboardAuthorizationProcessor.DENY_CHILD_ACCESS);
    }

    @Test
    public void profileDashboardRoutesVerifyProfileOwnership() {
        EblockerHttpsServer httpsServer = createServer();
        List<Route> routes = allRoutes(httpsServer.getWebServer().buildRouteMapping());

        assertFlagged(routes, HttpMethod.POST, "dashboard.userprofile.set.maxusage.route",
                DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        assertFlagged(routes, HttpMethod.POST, "dashboard.userprofile.set.contentfilter.route",
                DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        assertFlagged(routes, HttpMethod.POST, "dashboard.userprofile.set.internetaccess.route",
                DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        assertFlagged(routes, HttpMethod.GET, "dashboard.userprofile.get.internetaccess.route",
                DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
        assertFlagged(routes, HttpMethod.POST, "dashboard.userprofile.set.bonustime.route",
                DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        assertFlagged(routes, HttpMethod.DELETE, "dashboard.userprofile.delete.bonustime.route",
                DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        assertFlagged(routes, HttpMethod.GET, "dashboard.parentalcontrol.get.profiles.route",
                DashboardAuthorizationProcessor.VERIFY_REQUESTING_DEVICE);
    }

    @Test
    public void globalDashboardOperationsRequireAdminOrDeviceScope() {
        EblockerHttpsServer httpsServer = createServer();
        List<Route> routes = allRoutes(httpsServer.getWebServer().buildRouteMapping());

        assertFlagged(routes, HttpMethod.POST, "dashboard.whitelist.set.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_SSL_ENABLED);
        assertFlagged(routes, HttpMethod.PUT, "dashboard.tor.getNewTorIdentity.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_TOR_ENABLED);
        assertFlagged(routes, HttpMethod.PUT, "controlbar.tor.getNewTorIdentity.route",
                DashboardAuthorizationProcessor.VERIFY_DEVICE_TOR_ENABLED);
        assertFlagged(routes, HttpMethod.GET, "dashboard.vpn.server.certificates.get",
                DashboardAuthorizationProcessor.VERIFY_REQUESTING_DEVICE);

        // Global admin-only mutations moved out of the non-admin dashboard namespace.
        assertNull(findRoute(routes, HttpMethod.POST, "dashboard.vpn.server.status.set"));
        assertNull(findRoute(routes, HttpMethod.DELETE, "dashboard.vpn.server.status.delete"));
        assertNull(findRoute(routes, HttpMethod.DELETE, "dashboard.totalStats.route.delete"));
        for (String name : new String[] {
                "admindashboard.vpn.server.status.set",
                "admindashboard.vpn.server.status.delete",
                "admindashboard.totalStats.route.delete" }) {
            Route route = findRoute(routes, name.endsWith("set") ? HttpMethod.POST : HttpMethod.DELETE, name);
            assertNotNull(route, "Route not found: " + name);
            assertTrue(AppContext.ADMINDASHBOARD.isValidContextFor(name));
            assertFalse(AppContext.DASHBOARD.isValidContextFor(name));
            assertFalse(AppContext.PUBLIC.isValidContextFor(name));
        }

        // Per-user whitelist routes must require a dashboard/admin dashboard token, not be public.
        for (String name : new String[] {
                "dashboard.domain.whitelist.get.route",
                "dashboard.domain.whitelist.set.route",
                "dashboard.domain.whitelist.update.route" }) {
            Route route = routes.stream().filter(r -> name.equals(r.getName())).findFirst().orElse(null);
            assertNotNull(route, "Route not found: " + name);
            assertTrue(AppContext.DASHBOARD.isValidContextFor(name));
            assertFalse(AppContext.PUBLIC.isValidContextFor(name));
        }
        assertNull(routes.stream().filter(r -> "public.whitelist.get.route".equals(r.getName())).findFirst().orElse(null));
        assertNull(routes.stream().filter(r -> "public.whitelist.set.route".equals(r.getName())).findFirst().orElse(null));
        assertNull(routes.stream().filter(r -> "public.whitelist.update.route".equals(r.getName())).findFirst().orElse(null));
    }

    private static void assertFlagged(List<Route> routes, HttpMethod method, String name, String flag) {
        Route route = findRoute(routes, method, name);
        assertNotNull(route, "Route not found: " + method + " " + name);
        assertTrue(route.isFlagged(flag), "Route " + name + " should be flagged with " + flag);
    }

    private static Route findRoute(List<Route> routes, HttpMethod method, String name) {
        return routes.stream()
                .filter(route -> sameMethod(route, method) && name.equals(route.getName()))
                .findFirst()
                .orElse(null);
    }

    private static boolean sameMethod(Route route, HttpMethod method) {
        return route.getMethod() == method || route.getMethod().equals(method);
    }

    private static List<Route> allRoutes(RouteMapping mapping) {
        List<Route> routes = new ArrayList<>();
        for (HttpMethod method : new HttpMethod[]{ HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE }) {
            routes.addAll(mapping.getRoutesFor(method));
        }
        return routes;
    }

    private EblockerHttpsServer createServer() {
        return new EblockerHttpsServer(
                8080,
                8443,
                false,
                1024 * 1024,
                Mockito.mock(SecurityProcessor.class),
                Mockito.mock(DashboardAuthorizationProcessor.class),
                Mockito.mock(StartupStatusReporter.class),
                Mockito.mock(BaseURLs.class),
                Mockito.mock(StaticFileController.class),
                Mockito.mock(DiagnosticsReportController.class),
                Mockito.mock(SystemStatusController.class),
                Mockito.mock(SSLContextHandler.class),
                Mockito.mock(AnonymousController.class),
                Mockito.mock(AppWhitelistModuleController.class),
                Mockito.mock(AuthenticationController.class),
                Mockito.mock(ControlBarController.class),
                Mockito.mock(SplashController.class),
                Mockito.mock(DeviceController.class),
                Mockito.mock(DeviceRegistrationController.class),
                Mockito.mock(DeveloperController.class),
                Mockito.mock(DeveloperConsoleController.class),
                Mockito.mock(DeveloperConsoleService.class),
                Mockito.mock(DnsController.class),
                Mockito.mock(DomainWhiteListController.class),
                Mockito.mock(EventController.class),
                Mockito.mock(FactoryResetController.class),
                Mockito.mock(FeatureToggleController.class),
                Mockito.mock(FilterController.class),
                Mockito.mock(MessageCenterController.class),
                Mockito.mock(NetworkController.class),
                Mockito.mock(OpenVpnController.class),
                Mockito.mock(OpenVpnServerController.class),
                Mockito.mock(PageContextController.class),
                Mockito.mock(ParentalControlController.class),
                Mockito.mock(ParentalControlFilterListsController.class),
                Mockito.mock(RecordingController.class),
                Mockito.mock(RedirectController.class),
                Mockito.mock(ReminderController.class),
                Mockito.mock(RestoreFromBackupController.class),
                Mockito.mock(SSLController.class),
                Mockito.mock(SettingsController.class),
                Mockito.mock(SetupWizardController.class),
                Mockito.mock(TimestampController.class),
                Mockito.mock(TimezoneController.class),
                Mockito.mock(TransactionRecorderController.class),
                Mockito.mock(UpdateController.class),
                Mockito.mock(UserAgentController.class),
                Mockito.mock(UserController.class),
                Mockito.mock(ProductMigrationController.class),
                Mockito.mock(DashboardCardController.class),
                Mockito.mock(CustomerInfoController.class),
                Mockito.mock(FeatureController.class),
                Mockito.mock(MobileConnectionCheckController.class),
                Mockito.mock(MobileDnsCheckController.class),
                Mockito.mock(TosController.class),
                Mockito.mock(FilterStatisticsController.class),
                Mockito.mock(ConfigurationBackupController.class),
                Mockito.mock(CustomDomainFilterConfigController.class),
                Mockito.mock(CentralDomainRuleController.class),
                Mockito.mock(TasksController.class),
                Mockito.mock(ConnectionCheckController.class),
                Mockito.mock(BlockerController.class),
                Mockito.mock(DomainRecorderController.class),
                Mockito.mock(DoctorController.class),
                Mockito.mock(DiagnosticToolsController.class),
                Mockito.mock(org.eblocker.server.http.controller.StatisticsController.class),
                Mockito.mock(WireGuardServerController.class)
        );
    }
}
