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

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.network.BaseURLs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.eblocker.server.http.web.exception.UnauthorizedException;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Date;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.when;

public class JsonWebTokenHandlerTest {

    private static final String HTTPS_URL = "my-https-url";

    private BaseURLs baseURLs;

    @TempDir
    Path tempDir;

    @BeforeEach
    public void init() {
        baseURLs = Mockito.mock(BaseURLs.class);
        when(baseURLs.getHttpsURL()).thenReturn(HTTPS_URL);
    }

    @Test
    public void test() {
        AppContext appContext = AppContext.CONSOLE;
        long validity = 3600;
        Date now = new Date();
        long expectedExpiry = now.getTime() / 1000L + validity;

        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(
                600,
                600,
                baseURLs
        );

        JsonWebToken jsonWebToken = jsonWebTokenHandler.generateToken(true, appContext, validity, true);

        assertNotNull(jsonWebToken);
        assertFalse(jsonWebToken.getToken().isEmpty());
        assertEquals(appContext, jsonWebToken.getAppContext());
        assertEquals(true, jsonWebToken.isPasswordRequired());
        // This test method should not take more than 5 seconds...
        assertTrue(Math.abs(expectedExpiry - jsonWebToken.getExpiresOn()) < 5);

        DecodedJWT decodedJWT = JWT.decode(jsonWebToken.getToken());
        assertEquals("HS256", decodedJWT.getAlgorithm());
        assertEquals(HTTPS_URL, decodedJWT.getIssuer());
        assertEquals(HTTPS_URL, decodedJWT.getAudience().get(0));
        assertEquals(appContext.name(), decodedJWT.getClaim("acx").asString());
        assertTrue(decodedJWT.getClaim("aut").asBoolean());
        assertEquals(0L, decodedJWT.getClaim("tv").asLong());
        assertEquals(jsonWebToken.getExpiresOn(), decodedJWT.getExpiresAtAsInstant().getEpochSecond());
        assertNotNull(decodedJWT.getIssuedAtAsInstant());
        assertEquals(validity, decodedJWT.getExpiresAtAsInstant().getEpochSecond()
                - decodedJWT.getIssuedAtAsInstant().getEpochSecond());

        TokenInfo tokenInfo = jsonWebTokenHandler.verifyToken(jsonWebToken.getToken());

        assertNotNull(tokenInfo);
        assertEquals(appContext, tokenInfo.getAppContext());
        assertEquals(validity, tokenInfo.getTokenValiditySeconds());
        assertEquals(0L, tokenInfo.getTokenVersion());
        // This test method should not take more than 5 seconds...
        assertTrue(Math.abs(expectedExpiry - tokenInfo.getExpiresOn()) < 5);

    }

    @Test
    public void testTokenVersionClaimAndRevocation() {
        TokenRevocationService revocationService = new TokenRevocationService(Mockito.mock(DataSource.class));
        revocationService.revokeAll();
        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(
                600,
                600,
                baseURLs,
                null,
                revocationService
        );

        JsonWebToken jsonWebToken = jsonWebTokenHandler.generateToken(true, AppContext.ADMINCONSOLE, 300, true);
        DecodedJWT decodedJWT = JWT.decode(jsonWebToken.getToken());
        assertEquals(1L, decodedJWT.getClaim("tv").asLong());
        TokenInfo tokenInfo = jsonWebTokenHandler.verifyToken(jsonWebToken.getToken());
        assertEquals(1L, tokenInfo.getTokenVersion());

        revocationService.revokeAll();
        assertUnauthorizedException("error.token.invalid", () -> jsonWebTokenHandler.verifyToken(jsonWebToken.getToken()));
    }

    @Test
    public void testAuthenticationInvalidAndPasswordNotRequired() {
        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(600, 600, baseURLs);
        JsonWebToken jsonWebToken = jsonWebTokenHandler.generateToken(false, AppContext.DASHBOARD, 300, false);

        assertFalse(jsonWebToken.isPasswordRequired());
        TokenInfo tokenInfo = jsonWebTokenHandler.verifyToken(jsonWebToken.getToken());
        assertEquals(AppContext.DASHBOARD, tokenInfo.getAppContext());
        assertFalse(tokenInfo.isAuthenticationValid());
        assertEquals(300, tokenInfo.getTokenValiditySeconds());
    }

    @Test
    public void testExpiredTokenIsInvalid() {
        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(600, 600, baseURLs);
        JsonWebToken jsonWebToken = jsonWebTokenHandler.generateToken(true, AppContext.CONSOLE, -10, true);

        assertUnauthorizedException("error.token.invalid", () -> jsonWebTokenHandler.verifyToken(jsonWebToken.getToken()));
    }

    @Test
    public void testTokenFromDifferentSecretIsInvalid() {
        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(600, 600, baseURLs);
        JsonWebTokenHandler otherJsonWebTokenHandler = new JsonWebTokenHandler(600, 600, baseURLs);
        JsonWebToken jsonWebToken = otherJsonWebTokenHandler.generateToken(true, AppContext.CONSOLE, 300, true);

        assertUnauthorizedException("error.token.invalid", () -> jsonWebTokenHandler.verifyToken(jsonWebToken.getToken()));
    }

    @Test
    public void testTamperedTokenIsInvalid() {
        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(600, 600, baseURLs);
        JsonWebToken jsonWebToken = jsonWebTokenHandler.generateToken(true, AppContext.CONSOLE, 300, true);
        String token = jsonWebToken.getToken();
        // Change the first character of the signature: the last base64url character
        // has unused padding bits, so changing it may decode to the same signature bytes.
        int signatureStart = token.lastIndexOf('.') + 1;
        char replacement = token.charAt(signatureStart) == 'A' ? 'B' : 'A';
        String tamperedToken = token.substring(0, signatureStart) + replacement
                + token.substring(signatureStart + 1);

        assertUnauthorizedException("error.token.invalid", () -> jsonWebTokenHandler.verifyToken(tamperedToken));
    }

    @Test
    public void testCorruptToken() {
        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(600, 600, baseURLs);

        assertUnauthorizedException("error.token.corrupt", () -> jsonWebTokenHandler.verifyToken("not-a-jwt"));
        assertUnauthorizedException("error.token.corrupt", () -> jsonWebTokenHandler.verifyToken(""));
        assertUnauthorizedException("error.token.corrupt", () -> jsonWebTokenHandler.verifyToken(null));
    }

    private void assertUnauthorizedException(String expectedMessage, Runnable action) {
        try {
            action.run();
            fail("Expected UnauthorizedException");
        } catch (UnauthorizedException e) {
            assertEquals(expectedMessage, e.getMessage());
        }
    }

    @Test
    public void testSpecialTokens() {
        long systemTokenValidity = 1234L;
        long squidTokenValidity = 5678L;

        JsonWebTokenHandler jsonWebTokenHandler = new JsonWebTokenHandler(
                squidTokenValidity,
                systemTokenValidity,
                baseURLs
        );

        JsonWebToken jsonWebToken = jsonWebTokenHandler.generateSystemToken();
        TokenInfo tokenInfo = jsonWebTokenHandler.verifyToken(jsonWebToken.getToken());

        assertEquals(AppContext.SYSTEM, tokenInfo.getAppContext());
        assertEquals(systemTokenValidity, tokenInfo.getTokenValiditySeconds());

        jsonWebToken = jsonWebTokenHandler.generateSquidToken();
        tokenInfo = jsonWebTokenHandler.verifyToken(jsonWebToken.getToken());

        assertEquals(AppContext.SQUID_ERROR, tokenInfo.getAppContext());
        assertEquals(squidTokenValidity, tokenInfo.getTokenValiditySeconds());
    }

    @Test
    public void testPersistedSecretSurvivesRestart() throws Exception {
        Path secretFile = tempDir.resolve("keys/jwt-signing.key");
        JsonWebTokenHandler firstHandler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString());
        JsonWebToken token = firstHandler.generateSquidToken();

        assertTrue(Files.isRegularFile(secretFile));
        String storedHex = Files.readString(secretFile, StandardCharsets.UTF_8).trim();
        assertEquals(64, storedHex.length());
        assertEquals(32, HexFormat.of().parseHex(storedHex).length);

        JsonWebTokenHandler restartedHandler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString());
        TokenInfo tokenInfo = restartedHandler.verifyToken(token.getToken());
        assertEquals(AppContext.SQUID_ERROR, tokenInfo.getAppContext());
    }

    @Test
    public void testPersistedSecretFileUsesOwnerOnlyPermissionsWhenPosixSupported() throws Exception {
        Path secretFile = tempDir.resolve("jwt-signing.key");
        new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString());

        if (Files.getFileAttributeView(secretFile, PosixFileAttributeView.class) != null) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(secretFile));
        }
    }

    @Test
    public void testCorruptOrEmptySecretFileIsRotatedWithWarning() throws Exception {
        assertSecretFileIsRotated("not-valid-hex");
        assertSecretFileIsRotated("");
        assertSecretFileIsRotated("00112233");
    }

    private void assertSecretFileIsRotated(String invalidContent) throws Exception {
        Path secretFile = Files.createTempFile(tempDir, "jwt", ".key");
        Files.writeString(secretFile, invalidContent, StandardCharsets.UTF_8);

        JsonWebTokenHandler handler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString());
        JsonWebToken token = handler.generateSquidToken();

        String storedHex = Files.readString(secretFile, StandardCharsets.UTF_8).trim();
        assertEquals(64, storedHex.length());
        assertEquals(32, HexFormat.of().parseHex(storedHex).length);
        assertFalse(storedHex.equals(invalidContent));

        JsonWebTokenHandler restartedHandler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString());
        assertEquals(AppContext.SQUID_ERROR, restartedHandler.verifyToken(token.getToken()).getAppContext());
    }

    @Test
    public void testFallsBackToInMemorySecretWhenFileCannotBeWritten() throws Exception {
        File blocker = Files.createFile(tempDir.resolve("not-a-directory")).toFile();
        Path secretFile = blocker.toPath().resolve("nested/jwt-signing.key");

        JsonWebTokenHandler handler = new JsonWebTokenHandler(600, 600, baseURLs, secretFile.toString());
        JsonWebToken token = handler.generateSquidToken();

        assertEquals(AppContext.SQUID_ERROR, handler.verifyToken(token.getToken()).getAppContext());
        assertFalse(Files.exists(secretFile));
    }

    @Test
    public void testNoConfiguredSecretPathUsesEphemeralKey() {
        JsonWebTokenHandler first = new JsonWebTokenHandler(600, 600, baseURLs, null);
        JsonWebTokenHandler second = new JsonWebTokenHandler(600, 600, baseURLs, "   ");
        JsonWebToken token = first.generateSystemToken();

        assertEquals(AppContext.SYSTEM, first.verifyToken(token.getToken()).getAppContext());
        assertUnauthorizedException("error.token.invalid", () -> second.verifyToken(token.getToken()));
    }
}
