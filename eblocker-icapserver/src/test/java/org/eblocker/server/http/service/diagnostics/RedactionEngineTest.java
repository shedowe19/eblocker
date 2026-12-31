package org.eblocker.server.http.service.diagnostics;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedactionEngineTest {

    private static String redact(String text, RedactionContext context) {
        return new FreeTextRedactor(context).redact(text);
    }

    @Test
    void redactsAllIpv6FormsConsistentlyAndStripsZones() {
        RedactionContext context = new RedactionContext();
        String input = "a 2001:db8:102:304::5a\n"
                + "b 2001:0db8:0102:0304:0000:0000:0000:005a\n"
                + "c 2001:DB8:0102:0304:0000:0000:0000:005A\n"
                + "d [2001:db8:102:304::5a]:443\n"
                + "e fe80::1%eth0\n"
                + "f ::ffff:203.0.113.17\n"
                + "g 2001:db8:102:304::5a/64\n"
                + "h 64:ff9b::203.0.113.18\n"
                + "lit :: and ::1 and fe80:0:0:0:0:0:0:1%eth0\n";
        String output = redact(input, context);
        assertFalse(output.contains("2001:db8:102:304::5a"));
        assertFalse(output.toLowerCase().contains("2001:0db8"));
        assertFalse(output.contains("2001:DB8"));
        assertFalse(output.contains("fe80::1"));
        assertFalse(output.contains("%eth0"));
        assertFalse(output.contains("203.0.113.17"));
        assertFalse(output.contains("203.0.113.18"));
        assertFalse(output.contains("ffff"));
        assertFalse(output.contains("64:ff9b"));
        assertTrue(output.contains("::"));
        assertTrue(output.contains("::1"));

        Matcher matcher = Pattern.compile("net-\\d+-host-\\d+").matcher(output);
        String first = null;
        int sameCount = 0;
        while (matcher.find()) {
            String token = matcher.group();
            if (first == null) {
                first = token;
            }
            if (token.equals(first)) {
                sameCount++;
            }
        }
        assertNotNull(first);
        assertTrue(sameCount >= 5, "same IPv6 value should reuse token: " + output);
        assertTrue(output.contains("[" + first + "]:443"), output);
        assertTrue(output.contains(first + "/64"), output);
        assertTrue(context.counterSnapshot().get("ipv6") >= 8);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "x", false).isEmpty(), output);
    }

    @Test
    void groupsIpv4BySubnetAndKeepsLiterals() {
        RedactionContext context = new RedactionContext();
        String input = "a 203.0.113.17\nb 203.0.113.23\nc 198.51.100.23\nd 203.0.113.17/24\n"
                + "e 203.0.113.0/24\nf 255.255.255.0\ng 0.0.0.0\nh 127.0.0.1\ni 255.255.255.255\n";
        String output = redact(input, context);
        assertFalse(output.contains("203.0.113.17"));
        assertFalse(output.contains("203.0.113.23"));
        assertFalse(output.contains("198.51.100.23"));
        assertFalse(output.contains("203.0.113.0"));
        assertTrue(output.contains("255.255.255.0"));
        assertTrue(output.contains("0.0.0.0"));
        assertTrue(output.contains("127.0.0.1"));
        assertTrue(output.contains("255.255.255.255"));

        Matcher matcher = Pattern.compile("net-(\\d+)-host-(\\d+)").matcher(output);
        String tokenA = null;
        String tokenB = null;
        String tokenC = null;
        String tokenD = null;
        String tokenE = null;
        while (matcher.find()) {
            String token = matcher.group();
            if (tokenA == null) tokenA = token;
            else if (tokenB == null) tokenB = token;
            else if (tokenC == null) tokenC = token;
            else if (tokenD == null) tokenD = token;
            else if (tokenE == null) tokenE = token;
        }
        assertNotNull(tokenA);
        assertNotNull(tokenB);
        assertNotNull(tokenD);
        assertFalse(tokenA.equals(tokenB), "distinct hosts must get distinct tokens");
        assertEquals(tokenA.substring(0, tokenA.indexOf("-host-")),
                tokenB.substring(0, tokenB.indexOf("-host-")),
                "same subnet must share net token");
        assertFalse(tokenA.substring(0, tokenA.indexOf("-host-"))
                        .equals(tokenC.substring(0, tokenC.indexOf("-host-"))),
                "different subnets must not share net token");
        assertEquals(tokenA, tokenD, "same value reuses token");
        assertTrue(output.contains(tokenA + "/24"), output);
        String netA = tokenA.substring(0, tokenA.indexOf("-host-"));
        assertTrue(output.contains(netA + "/24"), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "x", false).isEmpty(), output);
    }

    @Test
    void redactsMacAndBssidFormatsConsistently() {
        RedactionContext context = new RedactionContext();
        String input = "m1 02:1A:2B:3C:4D:5E\nm2 02-1a-2b-3c-4d-5e\nm3 021a.2b3c.4d5e\n"
                + "BSSID 02:aa:bb:cc:dd:ee\nap mac 02-aa-bb-cc-dd-ee\n";
        String output = redact(input, context);
        assertFalse(output.toLowerCase().contains("02:1a:2b"));
        assertFalse(output.toLowerCase().contains("02-1a-2b"));
        assertFalse(output.toLowerCase().contains("021a.2b3c"));
        assertFalse(output.toLowerCase().contains("02:aa:bb"));
        assertFalse(output.toLowerCase().contains("02-aa-bb"));
        Matcher mac = Pattern.compile("mac-\\d+").matcher(output);
        String firstMac = null;
        int macCount = 0;
        while (mac.find()) {
            if (firstMac == null) firstMac = mac.group();
            if (firstMac.equals(mac.group())) macCount++;
        }
        assertNotNull(firstMac);
        assertEquals(3, macCount, output);
        Matcher bssid = Pattern.compile("bssid-\\d+").matcher(output);
        assertTrue(bssid.find());
        String firstBssid = bssid.group();
        assertEquals(2, output.split(firstBssid, -1).length - 1, output);
        assertTrue(context.counterSnapshot().get("mac") >= 3);
        assertTrue(context.counterSnapshot().get("bssid") >= 1);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "x", false).isEmpty(), output);
    }

    @Test
    void redactsUrlsEmailsHostsSsidsAndUsernames() {
        RedactionContext context = new RedactionContext();
        String device = context.tokenFor(RedactionContext.Category.DEVICE, "EBMARK-Device-Laptop-Alice");
        assertEquals("device-1", device);
        FreeTextRedactor redactor = new FreeTextRedactor(context);
        String input = "url https://user:EBMARK-PASS@EBMARK-url.example/EBMARK-path?q=EBMARK-query#EBMARK-frag end\n"
                + "mail EBMARK-User-Bob@EBMARK-mail.example done\n"
                + "host EBMARK-target.example and my.eblocker.org and eblocker-system.log\n"
                + "wifi SSID='EBMARK-WLAN-7' and ssid=EBMARK-WLAN-8\n"
                + "dev EBMARK-Device-Laptop-Alice\n"
                + "home /home/EBMARK-User-Bob user for user EBMARK-User-Bob USER=EBMARK-User-Bob\n";
        String output = redactor.redact(input);
        for (String raw : new String[]{"EBMARK-PASS", "EBMARK-url", "EBMARK-path", "EBMARK-query", "EBMARK-frag",
                "EBMARK-mail", "EBMARK-target", "EBMARK-WLAN-7", "EBMARK-WLAN-8", "EBMARK-Device",
                "/home/EBMARK-User", "for user EBMARK", "USER=EBMARK"}) {
            assertFalse(output.contains(raw), raw + " leaked in " + output);
        }
        assertTrue(output.contains("url-1"), output);
        assertTrue(output.contains("email-1"), output);
        assertTrue(output.contains("host-1"), output);
        assertTrue(output.contains("my.eblocker.org"), output);
        assertTrue(output.contains("eblocker-system.log"), output);
        assertTrue(output.contains("ssid-1"), output);
        assertTrue(output.contains("ssid-2"), output);
        assertTrue(output.contains("device-1"), output);
        assertTrue(output.contains("/home/user-1"), output);
        // Same e-mail local/user value: users in both contexts should map to one token
        assertTrue(output.contains("user-1"), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "log", false).isEmpty(), output);
    }

    @Test
    void emailReusesExistingUserTokenForConsistentRegistration() {
        RedactionContext context = new RedactionContext();
        String userToken = context.tokenFor(RedactionContext.Category.USER, "EBMARK-User-Bob@EBMARK-mail.example");
        context.count(RedactionContext.Category.USER, 1);
        String output = redact("mail EBMARK-User-Bob@EBMARK-mail.example", context);
        assertEquals("mail " + userToken, output);
        assertFalse(output.contains("email-1"));
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "log", false).isEmpty(), output);
    }

    @Test
    void lastLoginOutputRedactsUserAndHost() {
        RedactionContext context = new RedactionContext();
        FreeTextRedactor redactor = new FreeTextRedactor(context);
        String input = "EBMARK-User-Bob pts/0 EBMARK-laptop-alice Thu Dec 31 12:00 still logged in\n"
                + "root     tty1                      Thu Dec 31 11:00 - 11:30  (00:30)\n"
                + "reboot   system boot 6.1.0-eblocker Thu Dec 31 10:00 still running\n";
        String output = redactor.redactLast(input);
        assertFalse(output.contains("EBMARK-User-Bob"));
        assertFalse(output.contains("EBMARK-laptop-alice"));
        assertTrue(output.contains("user-1"), output);
        assertTrue(output.contains("host-1"), output);
        assertFalse(output.contains("root"), output);
        assertTrue(output.contains("user-2"), output);
        assertTrue(output.contains("reboot"), output);
        assertFalse(output.contains("6.1.0-eblocker"), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "last.txt", false).isEmpty(), output);
    }

    @Test
    void knownDeviceNamesAndIdsAreConsistentInFreeText() {
        RedactionContext context = new RedactionContext();
        String dev = context.tokenFor(RedactionContext.Category.DEVICE, "EBMARK-Device-Laptop-Alice");
        String id = context.tokenFor(RedactionContext.Category.DEVID, "EBMARK-DEV-001");
        String serial = context.tokenFor(RedactionContext.Category.SERIAL, "EBMARK-SERIAL-001");
        String output = new FreeTextRedactor(context).redact(
                "device EBMARK-Device-Laptop-Alice id EBMARK-DEV-001 serial EBMARK-SERIAL-001\n"
                        + "json {\"deviceId\":\"EBMARK-DEV-001\",\"deviceName\":\"EBMARK-Device-Laptop-Alice\","
                        + "\"serial\":\"EBMARK-SERIAL-001\"}");
        assertFalse(output.contains("EBMARK-"));
        assertTrue(output.contains(dev), output);
        assertTrue(output.contains(id), output);
        assertTrue(output.contains(serial), output);
        assertTrue(output.contains("\"deviceId\":\"" + id + "\""), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "log", true).isEmpty(), output);
    }

    @Test
    void residualScannerDetectsLeaksWithoutEchoingValues() {
        RedactionContext context = new RedactionContext();
        String token = context.tokenFor(RedactionContext.Category.HOST, "EBMARK-target.example");
        FreeTextRedactor redactor = new FreeTextRedactor(context);
        Set<String> clean = redactor.findResidualCategories("host " + token + " and 127.0.0.1 and my.eblocker.org", "x", true);
        assertTrue(clean.isEmpty(), clean.toString());
        Set<String> dirty = redactor.findResidualCategories(
                "host EBMARK-target.example ip 203.0.113.17 mac 02:1a:2b:3c:4d:5e mail a@b.example "
                        + "url https://x.example/p user /home/alice", "x", true);
        assertTrue(dirty.contains("ipv4"));
        assertTrue(dirty.contains("mac"));
        assertTrue(dirty.contains("email"));
        assertTrue(dirty.contains("url"));
        assertTrue(dirty.contains("host"));
        assertTrue(dirty.contains("user"));
        assertTrue(dirty.contains("known_value"));
        for (String category : dirty) {
            assertFalse(category.contains("EBMARK"));
            assertFalse(category.contains("203.0.113.17"));
        }
    }

    @Test
    void knownValuesFollowedByPunctuationAndGenericNamesAreReplacedAndVerified() {
        RedactionContext context = new RedactionContext();
        String dev = context.tokenFor(RedactionContext.Category.DEVICE, "EBMARK-Device-Laptop-Alice");
        String host = context.tokenFor(RedactionContext.Category.HOST, "EBMARK-laptop-alice");
        String guest = context.tokenFor(RedactionContext.Category.DEVICE, "guest");
        String admin = context.tokenFor(RedactionContext.Category.HOST, "admin");
        String input = "EBMARK-laptop-alice: kernel: device EBMARK-Device-Laptop-Alice. "
                + "EBMARK-laptop-alice_eth0 EBMARK-Device-Laptop-Alice-suffix, EBMARK-laptop-alice; "
                + "login guest: and host admin. and (guest) [admin]";
        String output = redact(input, context);
        for (String raw : new String[]{"EBMARK-laptop-alice", "EBMARK-Device-Laptop-Alice",
                "guest:", "guest)", "admin.", "admin]"}) {
            assertFalse(output.contains(raw), raw + " leaked in " + output);
        }
        assertTrue(output.contains(host + ":"), output);
        assertTrue(output.contains(dev + "."), output);
        assertTrue(output.contains(host + "_eth0"), output);
        assertTrue(output.contains(dev + "-suffix"), output);
        assertTrue(output.contains(guest + ":"), output);
        assertTrue(output.contains(admin + "."), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "journal_catalog.log", true).isEmpty(),
                output);
        // Deliberately unredacted output is caught by the independent verifier.
        RedactionVerifier.Result unredacted = RedactionVerifier.check("journal_catalog.log",
                "Dec 31 EBMARK-laptop-alice: kernel: guest.".getBytes(StandardCharsets.UTF_8),
                DiagnosticsProfile.SUPPORT, context, "TOKEN", true);
        assertFalse(unredacted.isClean());
        assertTrue(unredacted.getCategories().contains("known_value"));
        // Verifier now uses the same word-boundary semantics as the redactor: a known
        // value inside a longer alphanumeric word is not a leak (avoids over-withholding),
        // while punctuation/underscore boundaries are still caught.
        RedactionVerifier.Result insideWord = RedactionVerifier.check("log",
                "prefixguest_suffix".getBytes(StandardCharsets.UTF_8),
                DiagnosticsProfile.SUPPORT, context, "TOKEN", true);
        assertTrue(insideWord.isClean(), insideWord.getCategories().toString());
        RedactionVerifier.Result punctBoundary = RedactionVerifier.check("log",
                "guest_suffix".getBytes(StandardCharsets.UTF_8),
                DiagnosticsProfile.SUPPORT, context, "TOKEN", true);
        assertFalse(punctBoundary.isClean());
        assertTrue(punctBoundary.getCategories().contains("known_value"));
    }

    @Test
    void fqdnDetectionCoversLocaldomainNetworkNumericLabelsAndPathsAfterSlash() {
        RedactionContext context = new RedactionContext();
        String input = "host EBMARK-target.localdomain connected, host EBMARK-target.network connected, "
                + "host EBMARK-target.example2 connected, /tmp/EBMARK-target.example/x and /www.example.com/path, "
                + "keep /etc/eblocker-device.properties, eblocker-icap.service, manifest.json, README.txt, "
                + "my.eblocker.org and version 4.6.14";
        String output = redact(input, context);
        for (String leaked : new String[]{"EBMARK-target.localdomain", "EBMARK-target.network",
                "EBMARK-target.example2", "EBMARK-target.example", "www.example.com", "localdomain"}) {
            assertFalse(output.contains(leaked), leaked + " leaked in " + output);
        }
        assertTrue(output.contains("/etc/eblocker-device.properties"), output);
        assertTrue(output.contains("eblocker-icap.service"), output);
        assertTrue(output.contains("manifest.json"), output);
        assertTrue(output.contains("README.txt"), output);
        assertTrue(output.contains("my.eblocker.org"), output);
        assertTrue(output.contains("4.6.14"), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "log", true).isEmpty(), output);
        // The independent verifier must catch these raw forms without any known values registered.
        RedactionContext empty = new RedactionContext();
        for (String raw : new String[]{"EBMARK-target.localdomain", "EBMARK-target.network",
                "EBMARK-target.example2", "/tmp/EBMARK-target.example/x", "/www.example.com/path"}) {
            RedactionVerifier.Result result = RedactionVerifier.check("log",
                    ("host " + raw + " connected").getBytes(StandardCharsets.UTF_8),
                    DiagnosticsProfile.SUPPORT, empty, "TOKEN", true);
            assertFalse(result.isClean(), raw + " was not detected: " + result.getCategories());
            assertTrue(result.getCategories().contains("host"), raw + " -> " + result.getCategories());
        }
    }

    @Test
    void unquotedSsidIsRedactedAndVerified() {
        RedactionContext context = new RedactionContext();
        String output = redact("wlan0: authenticated with EBMARK-WLAN-7 (SSID EBMARK-WLAN-7) and wlan1: SSID HomeNet.",
                context);
        assertFalse(output.contains("EBMARK-WLAN-7"), output);
        assertFalse(output.contains("HomeNet"), output);
        assertTrue(output.contains("SSID ssid-2."), output);
        assertFalse(output.contains("HomeNet"), output);
        assertTrue(output.contains("ssid-1"), output);
        assertTrue(output.contains("ssid-2"), output);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "log", true).isEmpty(), output);
        RedactionVerifier.Result raw = RedactionVerifier.check("log",
                "wlan0: SSID EBMARK-WLAN-7".getBytes(StandardCharsets.UTF_8),
                DiagnosticsProfile.SUPPORT, new RedactionContext(), "TOKEN", true);
        assertFalse(raw.isClean());
        assertTrue(raw.getCategories().contains("ssid"));
    }

    @Test
    void structuredCidrAndTrailingDotHostsUseConsistentTokens() {
        RedactionContext context = new RedactionContext();
        String json = "[{\"ipAddresses\":[\"203.0.113.17/32\",\"203.0.113.0/24\",\"2001:db8:102:304::/64\"],"
                + "\"hostname\":\"EBMARK-target.example.\"}]";
        StructuredRedactor.Result result = StructuredRedactor.redactDevices(
                json.getBytes(StandardCharsets.UTF_8), context);
        assertFalse(result.isParseError());
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertFalse(output.contains("203.0.113"), output);
        assertFalse(output.contains("2001:db8"), output);
        assertTrue(output.contains("net-"), output);
        assertTrue(output.contains("/32"), output);
        assertTrue(output.contains("/24"), output);
        assertTrue(output.contains("/64"), output);
        assertTrue(output.contains("\"hostname\":\"host-1\""), output);
        String free = redact("host EBMARK-target.example: connected", context);
        assertTrue(free.contains("host-1"), free);
        assertFalse(free.contains("EBMARK-target.example"), free);
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output + " " + free, "log", true).isEmpty(),
                output + " " + free);
    }

    @Test
    void reviewerProbeCasesAreAllRedactedAndVerifyClean() {
        RedactionContext context = new RedactionContext();
        context.tokenFor(RedactionContext.Category.DEVICE, "EBMARK-Device-Laptop-Alice");
        context.tokenFor(RedactionContext.Category.HOST, "EBMARK-laptop-alice");
        String[][] cases = {
                {"Dec 31 12:00:00 EBMARK-Device-Laptop-Alice: kernel: hello", "EBMARK-Device-Laptop-Alice"},
                {"The device name is EBMARK-Device-Laptop-Alice.", "EBMARK-Device-Laptop-Alice"},
                {"device (EBMARK-Device-Laptop-Alice) connected", "EBMARK-Device-Laptop-Alice"},
                {"id EBMARK-Device-Laptop-Alice_x connected", "EBMARK-Device-Laptop-Alice"},
                {"id EBMARK-Device-Laptop-Alice-suffix connected", "EBMARK-Device-Laptop-Alice"},
                {"Dec 31 12:00:00 EBMARK-laptop-alice: hello", "EBMARK-laptop-alice"},
                {"from EBMARK-laptop-alice. next", "EBMARK-laptop-alice"},
                {"from EBMARK-laptop-alice, next", "EBMARK-laptop-alice"},
                {"from \"EBMARK-laptop-alice\" next", "EBMARK-laptop-alice"},
                {"wlan0: authenticated with EBMARK-WLAN-7 (SSID EBMARK-WLAN-7)", "EBMARK-WLAN-7"},
                {"wlan0: SSID=EBMARK-WLAN-7", "EBMARK-WLAN-7"},
                {"host EBMARK-target.localdomain connected", "EBMARK-target.localdomain"},
                {"host EBMARK-target.network connected", "EBMARK-target.network"},
                {"host EBMARK-target.example. connected", "EBMARK-target.example"},
                {"host EBMARK-TARGET.EXAMPLE connected", "EBMARK-TARGET.EXAMPLE"},
                {"host EBMARK-target.example2 connected", "EBMARK-target.example2"},
                {"GET https://user:pass@EBMARK-url.example/EBMARK-path?q=1 HTTP/1.1", "EBMARK-url.example"},
                {"from <EBMARK-User-Bob@EBMARK-mail.example>", "EBMARK-mail.example"},
                {"connect [2001:db8:102:304::5a%eth0]:8080 ok", "2001:db8:102:304::5a"},
                {"addr 203.0.113.17, ok", "203.0.113.17"},
                {"addr x203.0.113.17_y", "203.0.113.17"},
                {"from 203.0.113.17:4567", "203.0.113.17"},
                {"from 203.0.113.017", "203.0.113.017"},
                {"mac 02:1a:2b:3c:4d:5e:foo", "02:1a:2b:3c:4d:5e"},
                {"/home/EBMARK-User-Bob/.ssh/id_rsa", "EBMARK-User-Bob"},
                {"https://[2001:db8::1]/path", "2001:db8::1"}
        };
        for (String[] testCase : cases) {
            String output = redact(testCase[0], context);
            assertFalse(output.toLowerCase().contains(testCase[1].toLowerCase()),
                    testCase[0] + " leaked " + testCase[1] + " -> " + output);
            Set<String> residual = new FreeTextRedactor(context).findResidualCategories(output, "log", true);
            assertTrue(residual.isEmpty(), testCase[0] + " residual " + residual + " -> " + output);
        }
    }

    @Test
    void malformedStructuredEntriesAreRejectedFailClosed() {
        RedactionContext context = new RedactionContext();
        byte[] truncated = "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-Laptop-Alice\""
                .getBytes(StandardCharsets.UTF_8);
        assertTrue(StructuredRedactor.redactDevices(truncated, context).isParseError());
        assertTrue(StructuredRedactor.redactDevices("{}".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactDevices("[1]".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactDnsSettings("not json".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactDnsSettings("[]".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactDnsState("{".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactTasks("not-json".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactTasks("".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactCustomLists("not-a-tsv".getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(StructuredRedactor.redactCustomLists("id\tname\n1\tEBMARK-List\textra\n"
                .getBytes(StandardCharsets.UTF_8), context).isParseError());
        StringBuilder deep = new StringBuilder("{\"task\":");
        for (int i = 0; i < 200; i++) {
            deep.append("[");
        }
        deep.append("\"EBMARK-deep\"");
        for (int i = 0; i < 200; i++) {
            deep.append("]");
        }
        deep.append("}");
        assertTrue(StructuredRedactor.redactTasks(deep.toString().getBytes(StandardCharsets.UTF_8), context).isParseError());
        assertTrue(context.verifiableKnownValues().isEmpty(), "failed parses must not register values");
    }

    @Test
    void rollbackRestoresCountersAndTokenStateAtomically() {
        RedactionContext context = new RedactionContext();
        RedactionContext.CounterState before = context.saveCounters();
        assertNotNull(context.addressToken("203.0.113.17", false, null));
        assertNotNull(context.macToken("02:1a:2b:3c:4d:5e", false));
        context.tokenFor(RedactionContext.Category.DEVICE, "EBMARK-Device-Failed");
        context.count(RedactionContext.Category.DEVICE, 1);
        assertFalse(context.counterSnapshot().get("ipv4") == 0);
        assertFalse(context.verifiableKnownValues().isEmpty());

        context.restoreCounters(before);
        assertTrue(context.nonzeroCounters().isEmpty(), context.nonzeroCounters().toString());
        assertTrue(context.verifiableKnownValues().isEmpty());
        assertEquals("net-1-host-1", context.addressToken("198.51.100.23", false, null));
        assertEquals("device-1", context.tokenFor(RedactionContext.Category.DEVICE, "EBMARK-Device-Other"));
        assertEquals("mac-1", context.macToken("02:1a:2b:3c:4d:5f", false));
        Map<String, Integer> counts = context.counterSnapshot();
        assertEquals(1, counts.get("net"));
        assertEquals(1, counts.get("ipv4"));
        assertEquals(1, counts.get("mac"));
        assertEquals(0, counts.get("device"));
        assertEquals(0, counts.get("url"));
    }

    @Test
    void verifierDetectsResidualSecretsAndPiiFailClosed() {
        RedactionContext context = new RedactionContext();
        String systemToken = "EBMARK-SYSTEM-TOKEN";
        String leakedSecret = "2026-12-31 ERROR password=EBMARK-PASSWORD-9f3a\n";
        RedactionVerifier.Result secretDetail = RedactionVerifier.check("eblocker-system.log",
                leakedSecret.getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.DETAIL,
                context, systemToken, false);
        assertFalse(secretDetail.isClean());
        assertTrue(secretDetail.getCategories().contains("secrets"));
        RedactionVerifier.Result secretSupport = RedactionVerifier.check("eblocker-system.log",
                leakedSecret.getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT,
                context, systemToken, true);
        assertFalse(secretSupport.isClean());

        String leakedPii = "host 203.0.113.17 mac 02:1a:2b:3c:4d:5e user /home/alice\n";
        RedactionVerifier.Result piiSupport = RedactionVerifier.check("journal_catalog.log",
                leakedPii.getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT,
                context, systemToken, true);
        assertFalse(piiSupport.isClean());
        assertTrue(piiSupport.getCategories().contains("ipv4"));
        assertTrue(piiSupport.getCategories().contains("mac"));
        assertTrue(piiSupport.getCategories().contains("user"));
        RedactionVerifier.Result piiDetail = RedactionVerifier.check("journal_catalog.log",
                leakedPii.getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.DETAIL,
                context, systemToken, true);
        assertTrue(piiDetail.isClean(), "DETAIL allows raw PII but not secrets");

        String clean = "host net-1-host-1 mac mac-1 user user-1 literal 127.0.0.1 ::1\n";
        assertTrue(RedactionVerifier.check("journal_catalog.log",
                clean.getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT,
                context, systemToken, true).isClean());
    }

    @Test
    void quotedSsidVariantsAreRedacted() {
        RedactionContext context = new RedactionContext();
        String output = redact("ssid 'EBMARK-WLAN-1' and SSID \"EBMARK-WLAN-2\" and wpa_ssid=EBMARK-WLAN-3", context);
        assertFalse(output.contains("EBMARK-WLAN"));
        assertTrue(output.contains("ssid-1"));
        assertTrue(output.contains("ssid-3"));
        assertTrue(new FreeTextRedactor(context).findResidualCategories(output, "log", false).isEmpty(), output);
    }

    @Test
    void logCuratorCapsAt500AndSelectsSeverityAndDropsSecretLines() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 700; i++) {
            if (i == 3) {
                builder.append("line ").append(i).append(" ERROR early problem\n");
            } else if (i == 650) {
                builder.append("line ").append(i).append(" password=EBMARK-PASSWORD-SECRET\n");
            } else {
                builder.append("line ").append(i).append(" INFO normal\n");
            }
        }
        LogCurator.Result result = LogCurator.curate(builder.toString().getBytes(StandardCharsets.UTF_8),
                "---TOKEN---", true, 500);
        assertEquals(700, result.getOriginalLines());
        assertEquals(500, result.getLineLimit());
        assertEquals("tail+severity", result.getCuration());
        assertTrue(result.isTruncated());
        assertEquals(1, result.getSecretRedactions());
        String text = result.getText();
        assertFalse(text.contains("EBMARK-PASSWORD-SECRET"));
        assertTrue(text.contains("line 3 ERROR early problem"));
        assertTrue(text.contains("line 699 INFO normal"));
        assertFalse(text.contains("line 199 INFO normal"));
        long lines = text.lines().count();
        assertTrue(lines <= 500, "lines " + lines);
        assertFalse(text.contains("\n\n"));

        LogCurator.Result tail = LogCurator.curate(builder.toString().getBytes(StandardCharsets.UTF_8),
                "---TOKEN---", false, 500);
        assertEquals("tail", tail.getCuration());
        assertFalse(tail.getText().contains("line 3 ERROR early problem"));
        assertEquals(0, tail.getText().split("password=", -1).length - 1);
        assertEquals(1, tail.getSecretRedactions());
    }

    @Test
    void structuredDevicesDropsUnknownFieldsAndRedactsKnownFields() throws Exception {
        RedactionContext context = new RedactionContext();
        String json = "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-Laptop-Alice\","
                + "\"enabled\":true,\"paused\":false,\"isOnline\":true,\"vendor\":\"Acme\","
                + "\"hardwareAddress\":\"02:1a:2b:3c:4d:5e\",\"ipAddresses\":[\"203.0.113.17\",\"2001:db8::5a\"],"
                + "\"assignedUser\":7,\"serial\":\"EBMARK-SERIAL-001\",\"secretExtra\":\"EBMARK-UNKNOWN-FIELD\"}]";
        StructuredRedactor.Result result = StructuredRedactor.redactDevices(
                json.getBytes(StandardCharsets.UTF_8), context);
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertFalse(output.contains("EBMARK-"));
        assertFalse(output.contains("203.0.113.17"));
        assertFalse(output.contains("2001:db8::5a"));
        assertFalse(output.contains("02:1a:2b:3c:4d:5e"));
        assertTrue(output.contains("\"id\":\"devid-1\""), output);
        assertTrue(output.contains("\"name\":\"device-1\""), output);
        assertTrue(output.contains("\"enabled\":true"));
        assertTrue(output.contains("\"vendor\":\"Acme\""));
        assertTrue(output.contains("\"assignedUser\":\"user-1\""), output);
        assertTrue(output.contains("\"serial\":\"serial-1\""), output);
        assertTrue(output.contains("\"hardwareAddress\":\"mac-1\""), output);
        assertFalse(output.contains("secretExtra"));
        assertTrue(context.counterSnapshot().get("fields_dropped") >= 1);
    }

    @Test
    void structuredDnsSettingsAndStateRedactEveryIdentifier() throws Exception {
        RedactionContext context = new RedactionContext();
        String settings = "{\"defaultResolver\":\"EBMARK-Resolver\","
                + "\"secureDns\":{\"transport\":\"DOH\",\"provider\":\"EBMARK-Provider\","
                + "\"dohServers\":[\"https://EBMARK-doh.example/dns-query\",\"203.0.113.53\"],"
                + "\"unknownSecure\":\"EBMARK-SEC\"},"
                + "\"resolverConfigs\":{\"EBMARK-Resolver\":{\"nameServers\":[{\"protocol\":\"UDP\","
                + "\"address\":\"203.0.113.53\",\"port\":53}],\"options\":{\"bind_host\":\"10.11.12.13\"}},"
                + "\"unknownField\":1},"
                + "\"resolverConfigNameByIp\":{\"203.0.113.53\":\"EBMARK-Resolver\"},"
                + "\"localDnsRecords\":[{\"builtin\":false,\"hidden\":false,\"name\":\"EBMARK-record.example\","
                + "\"ipAddress\":\"203.0.113.17\",\"ip6Address\":\"2001:db8::5a\"}],"
                + "\"localDnsZones\":[{\"enabled\":true,\"zone\":\"EBMARK-zone.example\","
                + "\"targetAddress\":\"203.0.113.18\",\"description\":\"EBMARK-zone-description\","
                + "\"port\":53,\"interfaceName\":\"eth0\"}],"
                + "\"filteredPeers\":[\"02:1a:2b:3c:4d:5e\",\"203.0.113.17\",\"device:021a2b3c4d5e\"],"
                + "\"accessDeniedIp\":\"203.0.113.99\",\"vpnSubnetIp\":\"10.77.88.0\","
                + "\"vpnSubnetNetmask\":\"255.255.255.0\",\"raw\":\"EBMARK-RAW\"}";
        StructuredRedactor.Result result = StructuredRedactor.redactDnsSettings(
                settings.getBytes(StandardCharsets.UTF_8), context);
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertFalse(output.contains("EBMARK-"), output);
        for (String ip : new String[]{"203.0.113", "10.11.12.13", "10.77.88.0", "2001:db8"}) {
            assertFalse(output.contains(ip), ip + " in " + output);
        }
        assertFalse(output.contains("02:1a:2b"));
        assertTrue(output.contains("\"defaultResolver\":\"resolver-1\""), output);
        assertTrue(output.contains("\"accessDeniedIp\":\"net-"), output);
        assertTrue(output.contains("255.255.255.0"), output);
        assertTrue(context.counterSnapshot().get("fields_dropped") >= 3);

        String state = "{\"enabled\":true,\"resolverByDeviceId\":{\"device:021a2b3c4d5e\":\"EBMARK-Resolver\"}}";
        String stateOut = new String(StructuredRedactor.redactDnsState(
                state.getBytes(StandardCharsets.UTF_8), context).getContent(), StandardCharsets.UTF_8);
        assertFalse(stateOut.contains("EBMARK"));
        assertFalse(stateOut.contains("021a2b3c4d5e"));
        assertTrue(stateOut.contains("\"enabled\":true"));
    }

    @Test
    void structuredCustomListRedactsNameHostAndErrors() {
        RedactionContext context = new RedactionContext();
        String tsv = "id\tname\ttype\tcategory\tformat\tenabled\tupdate_status\tupdate_error\tsource_host\tbytes\tlines\tblank_lines\tcandidate_rules\tsampled_rules\trecognized_sampled_rules\twildcard_only_lines\tfinding\tinspection_error\n"
                + "1013\tEBMARK-List-Name\tPATTERN\tADS\tEASYLIST\ttrue\tREADY\tupdate failed for EBMARK-target.example\tEBMARK-list-source.example\t10\t5\t1\t3\t0\t0\t1\tUNIVERSAL_RULE\t\n";
        StructuredRedactor.Result result = StructuredRedactor.redactCustomLists(
                tsv.getBytes(StandardCharsets.UTF_8), context);
        String output = new String(result.getContent(), StandardCharsets.UTF_8);
        assertFalse(output.contains("EBMARK-"), output);
        assertTrue(output.contains("\tlist-1\t"), output);
        assertTrue(output.matches("(?s).*\thost-\\d+\t.*"), output);
        assertTrue(output.contains("\tUNIVERSAL_RULE\t"));
        assertTrue(output.contains("1013\t"));
    }

    @Test
    void ipv4LiteralHandlingAndCidr() {
        RedactionContext context = new RedactionContext();
        assertEquals("0.0.0.0", context.addressToken("0.0.0.0", false, null));
        assertEquals("127.0.0.1", context.addressToken("127.0.0.1", false, null));
        assertEquals("::", context.addressToken("::", true, null));
        assertEquals("::1", context.addressToken("::1", true, null));
        String cidr = context.addressToken("203.0.113.0", false, 24);
        assertTrue(cidr.endsWith("/24"), cidr);
        assertFalse(cidr.contains("203.0.113.0"));
        String host = context.addressToken("203.0.113.17", false, null);
        assertTrue(host.startsWith(cidr.substring(0, cidr.indexOf('/')) + "-host-"), host + " vs " + cidr);
        assertEquals(host, context.addressToken("203.0.113.17", false, null));
    }

    @Test
    void gatewayClientAndDnsRoleTokensAreConsistent() {
        RedactionContext context = new RedactionContext();
        assertNotNull(context.registerAddressRole("10.11.12.13", RedactionContext.Category.CLIENT));
        assertNotNull(context.registerAddressRole("10.11.12.1", RedactionContext.Category.GATEWAY));
        assertNotNull(context.registerAddressRole("10.11.12.53", RedactionContext.Category.DNS));
        String output = new RedactorWithContext(context).redact(
                "Created by: 10.11.12.13\nGateway: 10.11.12.1\nnameserver 10.11.12.53\n"
                        + "default via 10.11.12.1 dev eth0\nhost 10.11.12.53\nother 10.11.12.99\n");
        assertTrue(output.contains("Created by: client-1"), output);
        assertTrue(output.contains("Gateway: gw-1"), output);
        assertTrue(output.contains("nameserver dns-1"), output);
        assertTrue(output.contains("default via gw-1"), output);
        assertTrue(output.contains("host dns-1"), output);
        assertTrue(output.matches("(?s).*net-\\d+-host-\\d+.*"), output);
        assertFalse(output.contains("10.11.12."), output);
    }

    private static final class RedactorWithContext {
        private final RedactionContext context;

        private RedactorWithContext(RedactionContext context) {
            this.context = context;
        }

        private String redact(String input) {
            return new FreeTextRedactor(context).redact(input);
        }
    }
}
