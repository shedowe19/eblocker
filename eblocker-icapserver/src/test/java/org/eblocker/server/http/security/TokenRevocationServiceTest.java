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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.http.service.EmbeddedRedisServiceTestBase;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenRevocationServiceTest extends EmbeddedRedisServiceTestBase {

    private static final String HTTPS_URL = "https://test.eblocker.com";

    @TempDir
    Path tempDir;

    private BaseURLs baseURLs;

    @Override
    protected void doSetup() {
        super.doSetup();
        baseURLs = Mockito.mock(BaseURLs.class);
        Mockito.when(baseURLs.getHttpsURL()).thenReturn(HTTPS_URL);
    }

    @Test
    void revocationRejectsOldTokensPersistsAndAcceptsNewTokens() {
        TokenRevocationService firstService = new TokenRevocationService(dataSource);
        assertEquals(0L, firstService.getCurrentEpoch());
        Path secretFile = tempDir.resolve("jwt-signing.key");
        JsonWebTokenHandler firstHandler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString(), firstService);

        JsonWebToken oldToken = firstHandler.generateToken(true, AppContext.ADMINCONSOLE, 300, true);
        TokenInfo oldInfo = firstHandler.verifyToken(oldToken.getToken());
        assertEquals(0L, oldInfo.getTokenVersion());

        assertEquals(1L, firstService.revokeAll());
        assertEquals(1L, dataSource.getTokenRevocationEpoch());
        assertUnauthorizedInvalid(() -> firstHandler.verifyToken(oldToken.getToken()));

        JsonWebToken newToken = firstHandler.generateToken(true, AppContext.DASHBOARD, 300, true);
        TokenInfo newInfo = firstHandler.verifyToken(newToken.getToken());
        assertEquals(1L, newInfo.getTokenVersion());

        // Simulate restart: a new service instance loads the persisted epoch from Redis.
        TokenRevocationService restartedService = new TokenRevocationService(dataSource);
        assertEquals(1L, restartedService.getCurrentEpoch());
        JsonWebTokenHandler restartedHandler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString(), restartedService);
        assertUnauthorizedInvalid(() -> restartedHandler.verifyToken(oldToken.getToken()));
        assertEquals(1L, restartedHandler.verifyToken(newToken.getToken()).getTokenVersion());

        assertEquals(2L, restartedService.revokeAll());
        assertEquals(2L, dataSource.getTokenRevocationEpoch());
        assertEquals(2L, new TokenRevocationService(dataSource).getCurrentEpoch());
        assertUnauthorizedInvalid(() -> restartedHandler.verifyToken(newToken.getToken()));
    }

    @Test
    void legacyTokenWithoutVersionClaimIsTreatedAsEpochZero() throws Exception {
        TokenRevocationService service = new TokenRevocationService(dataSource);
        Path secretFile = tempDir.resolve("legacy-jwt-signing.key");
        JsonWebTokenHandler handler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString(), service);

        byte[] key = HexFormat.of().parseHex(Files.readString(secretFile, StandardCharsets.UTF_8).trim());
        long now = Instant.now().getEpochSecond();
        String legacyToken = JWT.create()
                .withIssuer(HTTPS_URL)
                .withAudience(HTTPS_URL)
                .withIssuedAt(new Date(now * 1000L))
                .withExpiresAt(new Date((now + 300) * 1000L))
                .withClaim("acx", AppContext.ADMINCONSOLE.name())
                .withClaim("aut", true)
                .sign(Algorithm.HMAC256(key));

        TokenInfo info = handler.verifyToken(legacyToken);
        assertEquals(0L, info.getTokenVersion());

        service.revokeAll();
        assertUnauthorizedInvalid(() -> handler.verifyToken(legacyToken));
    }

    @Test
    void systemAndSquidErrorTokensAreExemptFromRevocation() {
        TokenRevocationService service = new TokenRevocationService(dataSource);
        Path secretFile = tempDir.resolve("exempt-jwt-signing.key");
        JsonWebTokenHandler handler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString(), service);

        JsonWebToken systemToken = handler.generateSystemToken();
        JsonWebToken squidToken = handler.generateSquidToken();
        JsonWebToken userToken = handler.generateToken(true, AppContext.ADMINCONSOLE, 300, true);

        assertEquals(AppContext.SYSTEM, handler.verifyToken(systemToken.getToken()).getAppContext());
        assertEquals(AppContext.SQUID_ERROR, handler.verifyToken(squidToken.getToken()).getAppContext());
        assertEquals(1L, service.revokeAll());

        assertEquals(AppContext.SYSTEM, handler.verifyToken(systemToken.getToken()).getAppContext());
        assertEquals(AppContext.SQUID_ERROR, handler.verifyToken(squidToken.getToken()).getAppContext());
        assertUnauthorizedInvalid(() -> handler.verifyToken(userToken.getToken()));
        assertTrue(service.isExempt(AppContext.SYSTEM));
        assertTrue(service.isExempt(AppContext.SQUID_ERROR));
    }

    private void assertUnauthorizedInvalid(Runnable action) {
        UnauthorizedException exception = assertThrows(UnauthorizedException.class, action::run);
        assertEquals("error.token.invalid", exception.getMessage());
    }
}
