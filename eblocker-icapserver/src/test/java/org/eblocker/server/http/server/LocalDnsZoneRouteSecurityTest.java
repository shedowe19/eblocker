package org.eblocker.server.http.server;

import org.eblocker.server.http.security.AppContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalDnsZoneRouteSecurityTest {

    @Test
    void localZoneRoutesRequireAdminConsoleAuthentication() {
        String[] routes = {
                EblockerHttpsServer.LOCAL_ZONES_GET_ROUTE,
                EblockerHttpsServer.LOCAL_ZONES_SET_ROUTE,
                EblockerHttpsServer.LOCAL_ZONES_TEST_ROUTE,
                EblockerHttpsServer.LOCAL_ZONES_STATS_ROUTE,
                EblockerHttpsServer.LOCAL_ZONES_ROUTER_ROUTE
        };
        for (String route : routes) {
            assertTrue(route.startsWith("adminconsole."), route);
            assertTrue(AppContext.ADMINCONSOLE.isValidContextFor(route), route);
            assertTrue(AppContext.CONSOLE.isValidContextFor(route), route);
            assertFalse(AppContext.PUBLIC.isValidContextFor(route), route);
            assertFalse(AppContext.DASHBOARD.isValidContextFor(route), route);
            assertFalse(AppContext.CONTROLBAR.isValidContextFor(route), route);
        }
    }
}
