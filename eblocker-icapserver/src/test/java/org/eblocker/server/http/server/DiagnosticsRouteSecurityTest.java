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

class DiagnosticsRouteSecurityTest {
    private static final String[] DIAGNOSTICS_ROUTES = {
            EblockerHttpsServer.DIAGNOSTICS_REPORT_CREATE_ROUTE,
            EblockerHttpsServer.DIAGNOSTICS_REPORT_STATUS_ROUTE,
            EblockerHttpsServer.DIAGNOSTICS_REPORT_CANCEL_ROUTE,
            EblockerHttpsServer.DIAGNOSTICS_PREVIEW_ROUTE,
            EblockerHttpsServer.DIAGNOSTICS_REPORT_DOWNLOAD_ROUTE
    };

    @Test
    void diagnosticsRoutesRequireAdminConsoleAuthentication() {
        for (String route : DIAGNOSTICS_ROUTES) {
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
    void missingTokenIsRejectedWith401ForAllDiagnosticsRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        for (String routeName : DIAGNOSTICS_ROUTES) {
            Request request = Mockito.mock(Request.class);
            Route route = Mockito.mock(Route.class);
            Mockito.when(request.getResolvedRoute()).thenReturn(route);
            Mockito.when(route.getName()).thenReturn(routeName);
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn(null);

            UnauthorizedException exception = assertThrows(UnauthorizedException.class,
                    () -> processor.process(request), routeName);
            assertEquals(401, exception.getHttpStatus().code());
            assertEquals("error.token.none", exception.getMessage());
        }
    }

    @Test
    void wrongAppContextIsRejectedWith401ForAllDiagnosticsRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        for (String routeName : DIAGNOSTICS_ROUTES) {
            for (AppContext context : new AppContext[]{AppContext.DASHBOARD, AppContext.ADMINDASHBOARD,
                    AppContext.CONTROLBAR, AppContext.PUBLIC}) {
                Request request = Mockito.mock(Request.class);
                Route route = Mockito.mock(Route.class);
                Mockito.when(request.getResolvedRoute()).thenReturn(route);
                Mockito.when(route.getName()).thenReturn(routeName);
                Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString()))
                        .thenReturn("Bearer wrong-context");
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
    void adminTokenIsAcceptedForAllDiagnosticsRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        for (String routeName : DIAGNOSTICS_ROUTES) {
            Request request = Mockito.mock(Request.class);
            Route route = Mockito.mock(Route.class);
            Mockito.when(request.getResolvedRoute()).thenReturn(route);
            Mockito.when(route.getName()).thenReturn(routeName);
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString()))
                    .thenReturn("Bearer admin-token");
            Mockito.when(tokenHandler.verifyToken("admin-token"))
                    .thenReturn(new TokenInfo(AppContext.ADMINCONSOLE, 1000L, 1000L, true));

            processor.process(request);

            Mockito.verify(request).putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, AppContext.ADMINCONSOLE);
        }
    }
}
