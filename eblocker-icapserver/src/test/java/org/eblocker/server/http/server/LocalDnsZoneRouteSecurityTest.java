package org.eblocker.server.http.server;

import io.netty.handler.codec.http.HttpHeaderNames;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalDnsZoneRouteSecurityTest {

    private static final String[] LOCAL_ZONE_ROUTES = {
            EblockerHttpsServer.LOCAL_ZONES_GET_ROUTE,
            EblockerHttpsServer.LOCAL_ZONES_SET_ROUTE,
            EblockerHttpsServer.LOCAL_ZONES_TEST_ROUTE,
            EblockerHttpsServer.LOCAL_ZONES_STATS_ROUTE,
            EblockerHttpsServer.LOCAL_ZONES_ROUTER_ROUTE
    };

    @Test
    void localZoneRoutesRequireAdminConsoleAuthentication() {
        for (String route : LOCAL_ZONE_ROUTES) {
            assertTrue(route.startsWith("adminconsole."), route);
            assertTrue(AppContext.ADMINCONSOLE.isValidContextFor(route), route);
            assertTrue(AppContext.CONSOLE.isValidContextFor(route), route);
            assertFalse(AppContext.PUBLIC.isValidContextFor(route), route);
            assertFalse(AppContext.DASHBOARD.isValidContextFor(route), route);
            assertFalse(AppContext.ADMINDASHBOARD.isValidContextFor(route), route);
            assertFalse(AppContext.CONTROLBAR.isValidContextFor(route), route);
            assertFalse(AppContext.SQUID_ERROR.isValidContextFor(route), route);
        }
    }

    @Test
    void wrongAppContextIsRejectedWithPlatformUnauthorizedError() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        TokenRevocationService revocationService = new TokenRevocationService(null);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, revocationService);

        for (String routeName : LOCAL_ZONE_ROUTES) {
            for (AppContext context : new AppContext[]{AppContext.DASHBOARD, AppContext.ADMINDASHBOARD,
                    AppContext.CONTROLBAR, AppContext.PUBLIC}) {
                Request request = Mockito.mock(Request.class);
                Route route = Mockito.mock(Route.class);
                Mockito.when(request.getResolvedRoute()).thenReturn(route);
                Mockito.when(route.getName()).thenReturn(routeName);
                Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer wrong-context");
                Mockito.when(tokenHandler.verifyToken("wrong-context"))
                        .thenReturn(new TokenInfo(context, 1000L, 1000L, true));

                UnauthorizedException exception = assertThrows(UnauthorizedException.class,
                        () -> processor.process(request), routeName + " / " + context);
                assertEquals(401, exception.getHttpStatus().code());
                assertEquals("error.token.invalidContext", exception.getMessage());
                Mockito.verify(request, Mockito.never())
                        .putAttachment(Mockito.eq(SecurityProcessor.APP_CONTEXT_ATTACHMENT), Mockito.any());
            }
        }
    }

    @Test
    void adminContextIsAcceptedForAllLocalZoneRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        TokenRevocationService revocationService = new TokenRevocationService(null);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, revocationService);

        for (String routeName : LOCAL_ZONE_ROUTES) {
            Request request = Mockito.mock(Request.class);
            Route route = Mockito.mock(Route.class);
            Mockito.when(request.getResolvedRoute()).thenReturn(route);
            Mockito.when(route.getName()).thenReturn(routeName);
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer admin-token");
            Mockito.when(tokenHandler.verifyToken("admin-token"))
                    .thenReturn(new TokenInfo(AppContext.ADMINCONSOLE, 1000L, 1000L, true));

            processor.process(request);

            Mockito.verify(request).putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, AppContext.ADMINCONSOLE);
        }
    }
}
