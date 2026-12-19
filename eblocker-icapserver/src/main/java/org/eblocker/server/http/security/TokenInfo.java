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

import com.auth0.jwt.interfaces.Claim;
import com.auth0.jwt.interfaces.DecodedJWT;

import java.util.Map;

public class TokenInfo {

    private final AppContext appContext;

    private final long expiresOn;

    private final long tokenValiditySeconds;

    private final boolean isAuthenticationValid;

    private final long tokenVersion;

    public TokenInfo(AppContext appContext, long expiresOn, long tokenValiditySeconds, boolean authenticationValid) {
        this(appContext, expiresOn, tokenValiditySeconds, authenticationValid, TokenRevocationService.INITIAL_EPOCH);
    }

    public TokenInfo(AppContext appContext, long expiresOn, long tokenValiditySeconds, boolean authenticationValid,
                     long tokenVersion) {
        this.appContext = appContext;
        this.expiresOn = expiresOn;
        this.tokenValiditySeconds = tokenValiditySeconds;
        this.isAuthenticationValid = authenticationValid;
        this.tokenVersion = tokenVersion;
    }

    public TokenInfo(Map<String, Object> claims) {
        appContext = AppContext.nullSafeValue(claims.get("acx").toString());
        expiresOn = claims.get("exp") == null ? 0 : ((Number) claims.get("exp")).longValue();
        long iat = claims.get("iat") == null ? 0 : ((Number) claims.get("iat")).longValue();
        // FIXME: defaults to true, perhaps should default to false?
        isAuthenticationValid = claims.get("aut") == null ? true : ((Boolean) claims.get("aut")).booleanValue();
        Object versionClaim = claims.get(TokenRevocationService.TOKEN_VERSION_CLAIM);
        tokenVersion = versionClaim instanceof Number ? ((Number) versionClaim).longValue() : TokenRevocationService.INITIAL_EPOCH;
        tokenValiditySeconds = expiresOn - iat;
    }

    public TokenInfo(DecodedJWT token) {
        Claim appContextClaim = token.getClaim("acx");
        appContext = AppContext.nullSafeValue(isNullOrMissing(appContextClaim) ? null : appContextClaim.asString());
        expiresOn = token.getExpiresAtAsInstant() == null ? 0 : token.getExpiresAtAsInstant().getEpochSecond();
        long iat = token.getIssuedAtAsInstant() == null ? 0 : token.getIssuedAtAsInstant().getEpochSecond();
        // FIXME: defaults to true, perhaps should default to false?
        Claim authenticationValidClaim = token.getClaim("aut");
        isAuthenticationValid = isNullOrMissing(authenticationValidClaim) || authenticationValidClaim.asBoolean() == null
                ? true
                : authenticationValidClaim.asBoolean();
        Claim versionClaim = token.getClaim(TokenRevocationService.TOKEN_VERSION_CLAIM);
        Long parsedVersion = isNullOrMissing(versionClaim) ? null : versionClaim.asLong();
        tokenVersion = parsedVersion == null ? TokenRevocationService.INITIAL_EPOCH : parsedVersion;
        tokenValiditySeconds = expiresOn - iat;
    }

    private static boolean isNullOrMissing(Claim claim) {
        return claim == null || claim.isMissing() || claim.isNull();
    }

    public AppContext getAppContext() {
        return appContext;
    }

    public long getExpiresOn() {
        return expiresOn;
    }

    public long getTokenValiditySeconds() {
        return tokenValiditySeconds;
    }

    public boolean isAuthenticationValid() {
        return isAuthenticationValid;
    }

    public long getTokenVersion() {
        return tokenVersion;
    }
}
