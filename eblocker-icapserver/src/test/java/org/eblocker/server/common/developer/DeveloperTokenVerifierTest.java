package org.eblocker.server.common.developer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class DeveloperTokenVerifierTest {

    private static final String KID = "1";
    private static final String DEVICE_ID = "11111111-2222-3333-4444-555555555555";
    private static final long IAT = 1767225600L;
    private static final String JTI = "0123456789abcdef0123456789abcdef";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private KeyPair keyPair;
    private PrivateKey otherPrivateKey;
    private DeveloperTokenVerifier verifier;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
        keyPair = generator.generateKeyPair();
        otherPrivateKey = generator.generateKeyPair().getPrivate();
        verifier = new DeveloperTokenVerifier(Map.of(KID, keyPair.getPublic()));
    }

    private static String base64Url(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    private String payloadJson(int v, String kid, String deviceId, long iat, String jti) throws Exception {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("v", v);
        claims.put("kid", kid);
        claims.put("deviceId", deviceId);
        claims.put("iat", iat);
        claims.put("jti", jti);
        return objectMapper.writeValueAsString(claims);
    }

    private String sign(PrivateKey key, String payloadPart, boolean padSignature) throws Exception {
        String signingInput = "eb1." + payloadPart;
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(key);
        signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        String signaturePart = base64Url(signature.sign());
        if (padSignature) {
            signaturePart += "=";
        }
        return signingInput + "." + signaturePart;
    }

    private String sign(PrivateKey key, String payloadJson) throws Exception {
        return sign(key, base64Url(payloadJson.getBytes(StandardCharsets.UTF_8)), false);
    }

    private String validToken() throws Exception {
        return sign(keyPair.getPrivate(), payloadJson(1, KID, DEVICE_ID, IAT, JTI));
    }

    @Test
    void verifiesValidToken() throws Exception {
        DeveloperTokenClaims claims = verifier.verify(validToken(), DEVICE_ID);

        assertEquals(1, claims.getV());
        assertEquals(KID, claims.getKid());
        assertEquals(DEVICE_ID, claims.getDeviceId());
        assertEquals(IAT, claims.getIat());
        assertEquals(JTI, claims.getJti());
    }

    @Test
    void rejectsWrongDeviceId() throws Exception {
        assertThrows(DeveloperTokenException.class,
                () -> verifier.verify(validToken(), "99999999-2222-3333-4444-555555555555"));
        assertThrows(DeveloperTokenException.class,
                () -> verifier.verify(validToken(), null));
    }

    @Test
    void rejectsTamperedPayload() throws Exception {
        String[] parts = validToken().split("\\.");
        String tamperedPayload = base64Url(payloadJson(1, KID, DEVICE_ID, IAT, "tampered").getBytes(StandardCharsets.UTF_8));
        String tampered = parts[0] + "." + tamperedPayload + "." + parts[2];

        assertThrows(DeveloperTokenException.class, () -> verifier.verify(tampered, DEVICE_ID));
    }

    @Test
    void rejectsTamperedSignature() throws Exception {
        String[] parts = validToken().split("\\.");
        byte[] signature = Base64.getUrlDecoder().decode(parts[2]);
        signature[0] ^= 0x01;
        String tampered = parts[0] + "." + parts[1] + "." + base64Url(signature);

        assertThrows(DeveloperTokenException.class, () -> verifier.verify(tampered, DEVICE_ID));
    }

    @Test
    void rejectsSignatureFromOtherKey() throws Exception {
        String token = sign(otherPrivateKey, payloadJson(1, KID, DEVICE_ID, IAT, JTI));

        assertThrows(DeveloperTokenException.class, () -> verifier.verify(token, DEVICE_ID));
    }

    @Test
    void rejectsUnknownKid() throws Exception {
        String token = sign(keyPair.getPrivate(), payloadJson(1, "2", DEVICE_ID, IAT, JTI));

        assertThrows(DeveloperTokenException.class, () -> verifier.verify(token, DEVICE_ID));
    }

    @Test
    void rejectsUnsupportedVersion() throws Exception {
        String token = sign(keyPair.getPrivate(), payloadJson(2, KID, DEVICE_ID, IAT, JTI));

        assertThrows(DeveloperTokenException.class, () -> verifier.verify(token, DEVICE_ID));
    }

    @Test
    void rejectsMalformedTokens() throws Exception {
        String valid = validToken();
        String[] parts = valid.split("\\.");
        String payloadPart = base64Url(payloadJson(1, KID, DEVICE_ID, IAT, JTI).getBytes(StandardCharsets.UTF_8));
        String paddedPayloadToken = sign(keyPair.getPrivate(), payloadPart + "=", false);
        String paddedSignatureToken = sign(keyPair.getPrivate(), payloadPart, true);
        String wrongPrefixToken = "eb2." + payloadPart + "." + parts[2];
        String nonJsonToken = sign(keyPair.getPrivate(), base64Url("not json".getBytes(StandardCharsets.UTF_8)), false);
        String standardBase64Token = null;
        for (int i = 0; i < 128 && standardBase64Token == null; i++) {
            String variedJti = JTI.substring(0, JTI.length() - 2) + String.format("%02x", i);
            String token = sign(keyPair.getPrivate(), payloadJson(1, KID, DEVICE_ID, IAT, variedJti));
            String mutated = token.replace('-', '+').replace('_', '/');
            if (!mutated.equals(token)) {
                standardBase64Token = mutated;
            }
        }
        assertNotNull(standardBase64Token, "could not generate a token containing base64url-specific characters");

        String[] badTokens = {
                null,
                "",
                "eb1",
                "eb1.",
                "eb1..",
                "eb1." + payloadPart,
                valid + ".extra",
                "eb1.@@@.@@@",
                paddedPayloadToken,
                paddedSignatureToken,
                wrongPrefixToken,
                nonJsonToken,
                standardBase64Token
        };

        for (String token : badTokens) {
            assertThrows(DeveloperTokenException.class, () -> verifier.verify(token, DEVICE_ID),
                    "expected failure for token " + token);
        }
    }

    @Test
    void defaultConstructorLoadsProductionPublicKey() throws Exception {
        DeveloperTokenVerifier production = new DeveloperTokenVerifier();
        DeveloperTokenVerifier explicit = new DeveloperTokenVerifier("/developer/developer-signing-public.pem");

        assertThrows(DeveloperTokenException.class, () -> production.verify(validToken(), DEVICE_ID));
        assertThrows(DeveloperTokenException.class, () -> explicit.verify(validToken(), DEVICE_ID));
    }

    @Test
    void missingPublicKeyResourceFailsFast() {
        assertThrows(IllegalStateException.class,
                () -> new DeveloperTokenVerifier("/developer/missing-signing-public.pem"));
    }
}
