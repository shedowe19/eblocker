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

class WireGuardRouteSecurityTest {

    private static final String[] WIREGUARD_ROUTES = {
            EblockerHttpsServer.WIREGUARD_STATUS_ROUTE,
            EblockerHttpsServer.WIREGUARD_MODE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PREFLIGHT_ROUTE,
            EblockerHttpsServer.WIREGUARD_ENDPOINT_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_ENDPOINT_PUT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEERS_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEERS_CREATE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEER_DELETE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEER_LAN_ACCESS_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEER_DEVICE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEER_ROUTING_ROUTE,
            EblockerHttpsServer.WIREGUARD_AUTHORIZATION_DEVICES_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_AUTHORIZATION_DEVICE_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_AUTHORIZATION_DEVICE_PUT_ROUTE,
            EblockerHttpsServer.WIREGUARD_AUTHORIZATION_USER_PUT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEER_CLIENT_CONFIG_ROUTE,
            EblockerHttpsServer.WIREGUARD_PEER_QRCODE_ROUTE,
            EblockerHttpsServer.WIREGUARD_RESET_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_STATUS_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILES_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILES_CREATE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILES_IMPORT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_UPDATE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_DELETE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_KEYPAIR_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_ROUTING_GET_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_ROUTING_PUT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_DEVICES_PUT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_ENABLED_PUT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_CLIENT_CONFIG_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PROFILE_QRCODE_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_PREFLIGHT_ROUTE,
            EblockerHttpsServer.WIREGUARD_PROVIDER_RESET_ROUTE
    };

    @Test
    void wireGuardRoutesRequireAdminConsoleAuthentication() {
        for (String route : WIREGUARD_ROUTES) {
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
    void missingTokenIsRejectedWith401ForAllWireGuardRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));
        for (String routeName : WIREGUARD_ROUTES) {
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
    void wrongAppContextIsRejectedWith401ForAllWireGuardRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));
        for (String routeName : WIREGUARD_ROUTES) {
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
            }
        }
    }

    @Test
    void adminTokenIsAcceptedForAllWireGuardRoutes() {
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        SecurityProcessor processor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));
        for (String routeName : WIREGUARD_ROUTES) {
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
