package org.eblocker.server.http.service.diagnostics;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretGuardTest {
    private static final String SYSTEM_TOKEN = "eyJhbGciOiJIUzI1NiJ9.SYSTEMTOKENPAYLOAD.SYSTEMTOKENSIG";

    private String sanitize(String input) {
        return sanitize(input, null);
    }

    private String sanitize(String input, String token) {
        SecretGuard.Result result = SecretGuard.sanitize(input.getBytes(StandardCharsets.UTF_8), token);
        return new String(result.getContent(), StandardCharsets.UTF_8);
    }

    @Test
    void redactsPemPrivateKeyBlocks() {
        String pem = "-----BEGIN RSA PRIVATE KEY-----\n"
                + "MIIEowIBAAKCAQEAEBMARK-PRIVATE-KEY-MATERIAL\n"
                + "c2VjcmV0LWtleS1tYXRlcmlhbA==\n"
                + "-----END RSA PRIVATE KEY-----\n";
        String input = "before\n" + pem + "after\n";
        SecretGuard.Result result = SecretGuard.sanitize(input.getBytes(StandardCharsets.UTF_8), null);
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertFalse(output.contains("EBMARK-PRIVATE-KEY-MATERIAL"));
        assertFalse(output.contains("BEGIN RSA PRIVATE KEY"));
        assertFalse(output.contains("c2VjcmV0LWtleS1tYXRlcmlhbA"));
        assertTrue(output.contains("[excluded-secret]"));
        assertTrue(output.contains("before"));
        assertTrue(output.contains("after"));
        assertEquals(1, result.getRedactions());
    }

    @Test
    void redactsOpenVpnStaticKeyAndUnclosedBlocks() {
        String staticKey = "-----BEGIN OpenVPN Static key V1-----\n"
                + "EBMARK-STATIC-KEY-MATERIAL\n"
                + "-----END OpenVPN Static key V1-----";
        String output = sanitize("x " + staticKey + " y");
        assertFalse(output.contains("EBMARK-STATIC-KEY-MATERIAL"));
        assertFalse(output.contains("Static key V1"));
        assertTrue(output.contains("[excluded-secret]"));

        String unclosed = "log\n-----BEGIN PRIVATE KEY-----\nEBMARK-UNCLOSED-KEY\nmore";
        String unclosedOutput = sanitize(unclosed);
        assertFalse(unclosedOutput.contains("EBMARK-UNCLOSED-KEY"));
        assertTrue(unclosedOutput.contains("[excluded-secret]"));
        assertTrue(unclosedOutput.startsWith("log\n"));
    }

    @Test
    void redactsAuthorizationBearerTokens() {
        String output = sanitize("Authorization: Bearer EBMARK-BEARER-TOKEN\nGET / HTTP/1.1");
        assertFalse(output.contains("EBMARK-BEARER-TOKEN"));
        assertTrue(output.contains("Authorization: Bearer [excluded-secret]"));
        assertEquals(output, sanitize(output));

        String lowercase = sanitize("authorization: bearer EBMARK-LOWER-BEARER");
        assertFalse(lowercase.contains("EBMARK-LOWER-BEARER"));
        assertTrue(lowercase.contains("[excluded-secret]"));
    }

    @Test
    void redactsJwtShapedStrings() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.EBMARKJWT.c2lnbmF0dXJl";
        String output = sanitize("token in text " + jwt + " end");
        assertFalse(output.contains("EBMARKJWT"));
        assertFalse(output.contains(jwt));
        assertTrue(output.contains("[excluded-secret]"));
        assertTrue(output.contains("token in text"));
    }

    @Test
    void redactsCredentialAssignments() {
        String[] secrets = {
                "password=EBMARK-PW-1",
                "passwd=EBMARK-PW-2",
                "token=EBMARK-TOKEN-3",
                "api_key=EBMARK-APIKEY-4",
                "psk=EBMARK-PSK-5",
                "secret=EBMARK-SECRET-6",
                "\"password\": \"EBMARK-JSON-PW-7\"",
                "Password: 'EBMARK-QUOTED-PW-8'",
                "API_KEY=EBMARK-APIKEY-9",
                "access_token=EBMARK-ACCESS-10"
        };
        for (String line : secrets) {
            String output = sanitize("prefix " + line + " suffix");
            assertFalse(output.contains("EBMARK-"), line + " -> " + output);
            assertTrue(output.contains("[excluded-secret]"), line + " -> " + output);
            assertTrue(output.startsWith("prefix "), output);
            assertTrue(output.endsWith(" suffix"), output);
        }
    }

    @Test
    void redactsWifiPskFields() {
        String[] lines = {
                "wpa-psk=\"EBMARK-WPA-PSK-1\"",
                "wifi_psk=EBMARK-WIFI-PSK-2",
                "wpa_passphrase=EBMARK-PASSPHRASE-3",
                "pre-shared-key: EBMARK-PSK-4",
                "preshared_key=EBMARK-PSK-5"
        };
        for (String line : lines) {
            String output = sanitize(line);
            assertFalse(output.contains("EBMARK-"), line + " -> " + output);
            assertTrue(output.contains("[excluded-secret]"), line + " -> " + output);
        }
    }

    @Test
    void redactsSystemTokenLiterally() {
        String token = "---UNIT-TEST-TOKEN-42---";
        SecretGuard.Result result = SecretGuard.sanitize(
                ("args: report " + token + " 10.0.0.1").getBytes(StandardCharsets.UTF_8), token);
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertFalse(output.contains(token));
        assertTrue(output.contains("[excluded-secret]"));
        assertTrue(output.contains("args: report"));
        assertEquals(1, result.getRedactions());
        assertEquals(0, SecretGuard.sanitize(output, token).getRedactions());
    }

    @Test
    void redactsLicenseAndRegistrationSecrets() {
        String[] lines = {
                "license_key=EBMARK-LICENSE-KEY-1",
                "licenseKey: EBMARK-LICENSE-KEY-2",
                "\"registration_secret\": \"EBMARK-REG-SECRET-3\"",
                "deviceRegistrationKey=EBMARK-DEV-REG-KEY-4",
                "system_token=EBMARK-SYS-TOKEN-5"
        };
        for (String line : lines) {
            String output = sanitize(line);
            assertFalse(output.contains("EBMARK-"), line + " -> " + output);
            assertTrue(output.contains("[excluded-secret]"), line + " -> " + output);
        }
    }

    @Test
    void redactsDeviceAndLicenseCredentialsAndBasicAuthorization() {
        String[] lines = {
                "deviceCredentials=EBMARK-DEV-CRED-1",
                "licenseCredentials=EBMARK-LIC-CRED-2",
                "keyStorePassword=EBMARK-KEYSTORE-PW-3",
                "api_secret=EBMARK-API-SECRET-4",
                "Authorization: Basic EBMARK-BASIC-TOKEN"
        };
        for (String line : lines) {
            String output = sanitize(line);
            assertFalse(output.contains("EBMARK-"), line + " -> " + output);
            assertTrue(output.contains("[excluded-secret]"), line + " -> " + output);
        }
    }

    @Test
    void identifiesKeyMaterialFileNamesAndContent() {
        assertTrue(SecretGuard.isKeyMaterialFileName("server.key"));
        assertTrue(SecretGuard.isKeyMaterialFileName("dir/client.PEM"));
        assertTrue(SecretGuard.isKeyMaterialFileName("cert.p12"));
        assertTrue(SecretGuard.isKeyMaterialFileName("nested/device-key.txt"));
        assertFalse(SecretGuard.isKeyMaterialFileName("eblocker-status.log"));
        assertFalse(SecretGuard.isKeyMaterialFileName("keyboard.txt"));

        String pemOnly = "  -----BEGIN PRIVATE KEY-----\nEBMARK-KEY\n-----END PRIVATE KEY-----\n  ";
        assertTrue(SecretGuard.isEntirelyKeyMaterial(pemOnly.getBytes(StandardCharsets.UTF_8)));
        assertFalse(SecretGuard.isEntirelyKeyMaterial(("log line\n" + pemOnly).getBytes(StandardCharsets.UTF_8)));
        assertFalse(SecretGuard.isEntirelyKeyMaterial("normal log\n".getBytes(StandardCharsets.UTF_8)));
        assertTrue(SecretGuard.isKeyMaterialEntry("readme.key", "not a key at all".getBytes(StandardCharsets.UTF_8)));
        assertTrue(SecretGuard.isKeyMaterialEntry("some.log", pemOnly.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void retainsNoMatchedTextInOutputAndIsIdempotent() {
        String input = "line1 Authorization: Bearer EBMARK-BEARER-X\n"
                + "line2 password=EBMARK-PASSWORD-Y\n"
                + "line3 eyJhbGciOiJIUzI1NiJ9.EBMARK-JWT-Z.sig\n"
                + "line4 -----BEGIN PRIVATE KEY-----\\nEBMARK-PEM-W\\n-----END PRIVATE KEY-----\n"
                + "line5 token=EBMARK-SYSTEM-TOKEN\n";
        SecretGuard.Result result = SecretGuard.sanitize(input.getBytes(StandardCharsets.UTF_8), "EBMARK-SYSTEM-TOKEN");
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        for (String secret : new String[]{"EBMARK-BEARER-X", "EBMARK-PASSWORD-Y", "EBMARK-JWT-Z", "EBMARK-PEM-W",
                "EBMARK-SYSTEM-TOKEN"}) {
            assertFalse(output.contains(secret), secret);
            assertFalse(result.toString().contains(secret), secret);
        }
        assertTrue(result.getRedactions() >= 5);
        SecretGuard.Result second = SecretGuard.sanitize(result.getContent(), "EBMARK-SYSTEM-TOKEN");
        assertEquals(0, second.getRedactions());
    }

    @Test
    void sanitizesBinaryContentWithoutLosingBytes() {
        byte[] prefix = new byte[]{0x00, 0x01, (byte) 0xff};
        byte[] secret = "password=EBMARK-BIN-SECRET\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] suffix = new byte[]{(byte) 0xfe, 0x02};
        byte[] input = new byte[prefix.length + secret.length + suffix.length];
        System.arraycopy(prefix, 0, input, 0, prefix.length);
        System.arraycopy(secret, 0, input, prefix.length, secret.length);
        System.arraycopy(suffix, 0, input, prefix.length + secret.length, suffix.length);

        SecretGuard.Result result = SecretGuard.sanitize(input, null);
        byte[] output = result.getContent();
        assertEquals(1, result.getRedactions());
        assertEquals(0x00, output[0]);
        assertEquals(0x01, output[1]);
        assertEquals((byte) 0xff, output[2]);
        String trailer = new String(output, output.length - 3, 3, StandardCharsets.ISO_8859_1);
        assertEquals('\n', trailer.charAt(0));
        assertEquals((byte) 0xfe, (byte) trailer.charAt(1));
        assertEquals(0x02, (byte) trailer.charAt(2));
        assertFalse(new String(output, StandardCharsets.ISO_8859_1).contains("EBMARK-BIN-SECRET"));
    }
}
