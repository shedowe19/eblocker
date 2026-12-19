/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.security;

import io.netty.handler.codec.http.HttpHeaderNames;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.eblocker.server.http.web.Route;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class SecurityProcessorTest {
    private JsonWebTokenHandler tokenHandler;
    private TokenRevocationService tokenRevocationService;
    private SecurityProcessor processor;
    private Request request;
    private Route route;

    @BeforeEach
    public void setUp() {
        tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        tokenRevocationService = new TokenRevocationService(null);
        processor = new SecurityProcessor(tokenHandler, tokenRevocationService);
        request = Mockito.mock(Request.class);
        route = Mockito.mock(Route.class);
        Mockito.when(request.getResolvedRoute()).thenReturn(route);
    }

    @Test
    public void testPublic() {
        Mockito.when(route.getName()).thenReturn("public.something");
        processor.process(request);
    }

    @Test
    public void noToken() {
        assertThrows(UnauthorizedException.class, () -> {
            Mockito.when(route.getName()).thenReturn("adminconsole.something");
            processor.process(request);
        });
    }

    @Test
    public void badToken() {
        assertThrows(UnauthorizedException.class, () -> {
            Mockito.when(route.getName()).thenReturn("adminconsole.something");
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("my token");
            processor.process(request);
        });
    }

    @Test
    public void validToken() {
        Mockito.when(route.getName()).thenReturn("adminconsole.something");
        Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer 1234");
        Mockito.when(tokenHandler.verifyToken("1234")).thenReturn(createTokenInfo(true));
        processor.process(request);
        Mockito.verify(tokenHandler).verifyToken("1234");
    }

    @Test
    public void invalidToken() {
        assertThrows(UnauthorizedException.class, () -> {
            Mockito.when(route.getName()).thenReturn("adminconsole.something");
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer 666");
            Mockito.when(tokenHandler.verifyToken("666")).thenThrow(new UnauthorizedException());
            processor.process(request);
        });
    }

    @Test
    public void unauthenticatedTokenNoAuthenticationRequired() {
        Mockito.when(route.getName()).thenReturn("adminconsole.something");
        Mockito.when(route.isFlagged(SecurityProcessor.NO_AUTHENTICATION_REQUIRED)).thenReturn(true);
        Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer 1234");
        Mockito.when(tokenHandler.verifyToken("1234")).thenReturn(createTokenInfo(false));
        processor.process(request);
        Mockito.verify(tokenHandler).verifyToken("1234");
    }

    @Test
    public void unauthenticatedTokenAuthenticationRequired() {
        assertThrows(UnauthorizedException.class, () -> {
            Mockito.when(route.getName()).thenReturn("adminconsole.something");
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer 1234");
            Mockito.when(tokenHandler.verifyToken("1234")).thenReturn(createTokenInfo(false));
            processor.process(request);
            Mockito.verify(tokenHandler).verifyToken("1234");
        });
    }

    @Test
    public void renewalRoutesAttachVerifiedToken() {
        assertRenewalAttachesToken("adminconsole.authentication.renew.route", AppContext.ADMINCONSOLE);
        assertRenewalAttachesToken("admindashboard.authentication.renew.route", AppContext.ADMINDASHBOARD);
    }

    private void assertRenewalAttachesToken(String routeName, AppContext appContext) {
        Request renewalRequest = Mockito.mock(Request.class);
        Route renewalRoute = Mockito.mock(Route.class);
        Mockito.when(renewalRequest.getResolvedRoute()).thenReturn(renewalRoute);
        Mockito.when(renewalRoute.getName()).thenReturn(routeName);
        Mockito.when(renewalRequest.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer 1234");
        TokenInfo tokenInfo = new TokenInfo(appContext, 1000L, 1000L, true);
        Mockito.when(tokenHandler.verifyToken("1234")).thenReturn(tokenInfo);
        processor.process(renewalRequest);
        Mockito.verify(renewalRequest).putAttachment("jwt", tokenInfo);
    }

    @Test
    public void consoleTokenCanAccessAdminAndDashboardRoutes() {
        tokenRevocationService.revokeAll();
        for (String routeName : new String[]{"adminconsole.something", "admindashboard.something", "dashboard.something"}) {
            Request consoleRequest = Mockito.mock(Request.class);
            Route consoleRoute = Mockito.mock(Route.class);
            Mockito.when(consoleRequest.getResolvedRoute()).thenReturn(consoleRoute);
            Mockito.when(consoleRoute.getName()).thenReturn(routeName);
            Mockito.when(consoleRequest.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer console-token");
            TokenInfo tokenInfo = createTokenInfo(AppContext.CONSOLE, true, 1L);
            Mockito.when(tokenHandler.verifyToken("console-token")).thenReturn(tokenInfo);

            processor.process(consoleRequest);

            Mockito.verify(consoleRequest).putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, AppContext.CONSOLE);
        }
    }

    @Test
    public void consoleTokenIsRejectedOnUnrelatedRoutes() {
        tokenRevocationService.revokeAll();
        for (String routeName : new String[]{"controlbar.something", "ssl.failed.connections.get",
                "errorpageExclusive.whitelist.set.route", "system"}) {
            Request consoleRequest = Mockito.mock(Request.class);
            Route consoleRoute = Mockito.mock(Route.class);
            Mockito.when(consoleRequest.getResolvedRoute()).thenReturn(consoleRoute);
            Mockito.when(consoleRoute.getName()).thenReturn(routeName);
            Mockito.when(consoleRequest.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer console-token");
            Mockito.when(tokenHandler.verifyToken("console-token"))
                    .thenReturn(createTokenInfo(AppContext.CONSOLE, true, 1L));

            UnauthorizedException exception = assertThrows(UnauthorizedException.class,
                    () -> processor.process(consoleRequest));
            assertTrue(exception.getMessage().equals("error.token.invalidContext"));
        }
        // Public routes never evaluate a CONSOLE token; AppContextTest asserts CONSOLE does not match public.* routes.
    }

    @Test
    public void revokedTokenIsRejected() {
        tokenRevocationService.revokeAll();
        Mockito.when(route.getName()).thenReturn("adminconsole.something");
        Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer old-token");
        Mockito.when(tokenHandler.verifyToken("old-token")).thenReturn(createTokenInfo(AppContext.ADMINCONSOLE, true, 0L));

        UnauthorizedException exception = assertThrows(UnauthorizedException.class, () -> processor.process(request));
        assertTrue(exception.getMessage().equals("error.token.invalid"));
    }

    @Test
    public void tokenWithCurrentVersionIsAccepted() {
        tokenRevocationService.revokeAll();
        Mockito.when(route.getName()).thenReturn("adminconsole.something");
        Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer new-token");
        Mockito.when(tokenHandler.verifyToken("new-token")).thenReturn(createTokenInfo(AppContext.ADMINCONSOLE, true, 1L));

        processor.process(request);

        Mockito.verify(request).putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, AppContext.ADMINCONSOLE);
    }

    @Test
    public void revokedTokenCannotRenew() {
        tokenRevocationService.revokeAll();
        Mockito.when(route.getName()).thenReturn("adminconsole.authentication.renew.route");
        Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer old-token");
        Mockito.when(tokenHandler.verifyToken("old-token")).thenReturn(createTokenInfo(AppContext.ADMINCONSOLE, true, 0L));

        UnauthorizedException exception = assertThrows(UnauthorizedException.class, () -> processor.process(request));
        assertTrue(exception.getMessage().equals("error.token.invalid"));
        Mockito.verify(request, Mockito.never()).putAttachment(Mockito.eq("jwt"), Mockito.any());
    }

    @Test
    public void exemptSystemAndSquidErrorTokensAreAcceptedAfterRevocation() {
        tokenRevocationService.revokeAll();

        Mockito.when(route.getName()).thenReturn("adminconsole.something");
        Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer system-token");
        Mockito.when(tokenHandler.verifyToken("system-token")).thenReturn(createTokenInfo(AppContext.SYSTEM, true, 0L));
        processor.process(request);
        Mockito.verify(request).putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, AppContext.SYSTEM);

        Request squidRequest = Mockito.mock(Request.class);
        Route squidRoute = Mockito.mock(Route.class);
        Mockito.when(squidRequest.getResolvedRoute()).thenReturn(squidRoute);
        Mockito.when(squidRoute.getName()).thenReturn("errorpageExclusive.whitelist.set.route");
        Mockito.when(squidRequest.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer squid-token");
        Mockito.when(tokenHandler.verifyToken("squid-token")).thenReturn(createTokenInfo(AppContext.SQUID_ERROR, true, 0L));
        processor.process(squidRequest);
        Mockito.verify(squidRequest).putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, AppContext.SQUID_ERROR);
    }

    @Test
    public void authorizationHeaderValueIsNotLogged() {
        Logger logger = (Logger) LogManager.getLogger(SecurityProcessor.class);
        Configuration configuration = logger.getContext().getConfiguration();
        LoggerConfig loggerConfig = configuration.getLoggerConfig(logger.getName());
        Level previousLevel = loggerConfig.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        loggerConfig.addAppender(appender, Level.DEBUG, null);
        loggerConfig.setLevel(Level.DEBUG);
        logger.getContext().updateLoggers();

        try {
            Mockito.when(route.getName()).thenReturn("adminconsole.something");
            String secretToken = "super-secret-token-value";
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn("Bearer " + secretToken);
            Mockito.when(tokenHandler.verifyToken(secretToken)).thenReturn(createTokenInfo(true));
            processor.process(request);

            String rawSecret = "RawSecretWithoutBearerPrefix";
            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn(rawSecret);
            try {
                processor.process(request);
            } catch (UnauthorizedException expected) {
                // expected
            }

            Mockito.when(request.getHeader(HttpHeaderNames.AUTHORIZATION.toString())).thenReturn(null);
            try {
                processor.process(request);
            } catch (UnauthorizedException expected) {
                // expected
            }
        } finally {
            loggerConfig.removeAppender(appender.getName());
            appender.stop();
            loggerConfig.setLevel(previousLevel);
            logger.getContext().updateLoggers();
        }

        assertFalse(appender.getMessages().isEmpty());
        for (String message : appender.getMessages()) {
            assertFalse(message.contains("super-secret-token-value"));
            assertFalse(message.contains("RawSecretWithoutBearerPrefix"));
        }
        assertTrue(appender.getMessages().stream().anyMatch(message -> message.contains("adminconsole.something")));
    }

    private static class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new ArrayList<>();

        private CapturingAppender() {
            super("capturing", null, PatternLayout.newBuilder().withPattern("%m").build(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLoggerName().equals(SecurityProcessor.class.getName())) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }

        private List<String> getMessages() {
            return messages;
        }
    }

    private TokenInfo createTokenInfo(boolean authenticated) {
        return createTokenInfo(AppContext.ADMINCONSOLE, authenticated, 0L);
    }

    private TokenInfo createTokenInfo(AppContext appContext, boolean authenticated, long tokenVersion) {
        return new TokenInfo(appContext, 1000L, 1000L, authenticated, tokenVersion);
    }
}
