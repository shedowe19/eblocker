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

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.handler.codec.http.HttpHeaderNames;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.eblocker.server.http.web.Preprocessor;
import org.eblocker.server.http.web.Route;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Singleton
public class SecurityProcessor implements Preprocessor {
    private static final Logger LOG = LoggerFactory.getLogger(SecurityProcessor.class);

    public static final String NO_AUTHENTICATION_REQUIRED = "NO_AUTHENTICATION_REQUIRED";
    public static final String APP_CONTEXT_ATTACHMENT = "appContext";

    private static final String AUTHN_PREFIX = "Bearer ";

    private final JsonWebTokenHandler tokenHandler;
    private final TokenRevocationService tokenRevocationService;

    public SecurityProcessor(JsonWebTokenHandler tokenHandler) {
        this(tokenHandler, resolveRevocationService(tokenHandler));
    }

    @Inject
    public SecurityProcessor(JsonWebTokenHandler tokenHandler, TokenRevocationService tokenRevocationService) {
        this.tokenHandler = tokenHandler;
        this.tokenRevocationService = tokenRevocationService != null
                ? tokenRevocationService
                : new TokenRevocationService(null);
    }

    private static TokenRevocationService resolveRevocationService(JsonWebTokenHandler tokenHandler) {
        if (tokenHandler == null) {
            return new TokenRevocationService(null);
        }
        TokenRevocationService revocationService = tokenHandler.getTokenRevocationService();
        return revocationService != null ? revocationService : new TokenRevocationService(null);
    }

    @Override
    public void process(Request request) {
        Route route = request.getResolvedRoute();
        String routeName = route.getName();
        if (routeName == null) {
            LOG.warn("Request without route name: {}", request.getPath());
            routeName = "unknown";
        }

        if (AppContext.PUBLIC.isValidContextFor(routeName)) {
            LOG.debug("Request for PUBLIC resource {} - no authn needed", request.getPath());
            request.putAttachment(APP_CONTEXT_ATTACHMENT, AppContext.PUBLIC);
            return;
        }

        String authnHeader = request.getHeader(HttpHeaderNames.AUTHORIZATION.toString());
        if (authnHeader == null || !authnHeader.startsWith(AUTHN_PREFIX)) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Request for resource {} comes without valid authentication header (header present: {})", routeName, authnHeader != null);
            }
            throw new UnauthorizedException("error.token.none");
        }
        LOG.debug("Found valid authentication header for resource {}", routeName);

        TokenInfo tokenInfo = tokenHandler.verifyToken(authnHeader.substring(AUTHN_PREFIX.length()));
        try {
            tokenRevocationService.validateToken(tokenInfo);
        } catch (UnauthorizedException e) {
            LOG.warn("Rejected revoked authentication token for resource {} in context {}",
                    routeName, tokenInfo.getAppContext().name());
            throw e;
        }

        if (!route.isFlagged(NO_AUTHENTICATION_REQUIRED) && !tokenInfo.isAuthenticationValid()) {
            LOG.warn("Need password to process request for resource {} in context {}", routeName, tokenInfo.getAppContext().name());
            throw new UnauthorizedException("error.credentials.invalid");
        }

        if (!tokenInfo.getAppContext().isValidContextFor(routeName)) {
            LOG.warn("Request for resource {} not allowed in context {}", routeName, tokenInfo.getAppContext().name());
            throw new UnauthorizedException("error.token.invalidContext");
        }

        // Store app context for further processors
        request.putAttachment(APP_CONTEXT_ATTACHMENT, tokenInfo.getAppContext());

        if (routeName.equals("adminconsole.authentication.renew.route")
                || routeName.equals("admindashboard.authentication.renew.route")) {
            LOG.debug("Request for renewal of authn token");
            request.putAttachment("jwt", tokenInfo);
        }

        LOG.debug("Valid authn token found for {}", request.getPath());
    }

}
