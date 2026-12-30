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
package org.eblocker.server.common.squid;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SquidStaticConfigTest {

    @Test
    public void icapTimeoutsAreConfiguredWithoutChangingFailurePolicy() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.static");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.static");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertTrue(config.contains("\nicap_connect_timeout 3 seconds\n"), "icap_connect_timeout 3 seconds must be configured");
        assertTrue(config.contains("\nicap_io_timeout 5 seconds\n"), "icap_io_timeout 5 seconds must be configured");
        assertTrue(config.contains("\nicap_service eblocker_reqmod  reqmod_precache  0 icap://127.0.0.1:1344/request\n"));
        assertTrue(config.contains("\nicap_service eblocker_respmod respmod_precache 0 icap://127.0.0.1:1344/response\n"));
        assertTrue(config.contains("\nacl allowed_reqmod_method method GET POST HEAD PUT DELETE PATCH OPTIONS\n"),
                "REQMOD must allow HEAD and REST/API methods");
        assertTrue(config.contains("\nadaptation_access eblocker_reqmod deny !allowed_reqmod_method\n"),
                "REQMOD must use the extended method ACL");
        assertTrue(config.contains("\nadaptation_access eblocker_respmod deny !allowed_method\n"),
                "RESPMOD method ACL must remain unchanged");
        assertFalse(config.contains("bypass=on"), "ICAP bypass must not be enabled");
    }

    @Test
    public void ftpGatewayIsDisabledInStaticConfig() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.static");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.static");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertFalse(config.contains("\nacl Safe_ports port 21 "),
                "port 21 must not be a Safe_ports entry (blocks ftp:// URLs to port 21)");
        assertTrue(config.contains("\nacl ftp_proto proto FTP\n"),
                "ftp_proto ACL must block FTP protocol requests regardless of port");
        int denyFtp = config.indexOf("\nhttp_access deny ftp_proto\n");
        assertTrue(denyFtp >= 0, "http_access deny ftp_proto must be configured");
        int denyNotSafePorts = config.indexOf("\nhttp_access deny !Safe_ports\n");
        assertTrue(denyNotSafePorts > denyFtp, "ftp_proto deny must precede other access rules");
        int allowLocalhost = config.indexOf("\nhttp_access allow localhost\n");
        int allowLocalnet = config.indexOf("\nhttp_access allow localnet\n");
        assertTrue(allowLocalhost > denyFtp && allowLocalnet > denyFtp,
                "ftp_proto deny must precede all allow rules");
        assertEquals(-1, config.indexOf("http_access allow ftp"), "no rule may allow ftp_proto");
    }

    @Test
    public void downloadGatingAclsExistAndAreOnlyEnabledDynamically() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.static");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.static");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertTrue(config.contains("\nacl html_response rep_mime_type \"/etc/squid/mimetypes\"\n"));
        assertTrue(config.contains("\nadaptation_access eblocker_respmod allow html_response\n"),
                "HTML RESPMOD allow rule must remain unchanged");
        assertTrue(config.contains("\nacl missing_content_type rep_mime_type ^$\n"),
                "missing Content-Type must be matchable as empty response MIME type using an unquoted regex");
        assertFalse(config.contains("rep_mime_type \"^$\""),
                "quoted ^$ is interpreted by Squid as a file path and produces an empty ACL");
        assertTrue(config.contains("\nacl content_disposition_attachment rep_header Content-Disposition -i ^[[:space:]]*attachment\n"),
                "attachment responses must be matchable regardless of Content-Type");
        assertTrue(config.contains("\nacl download_response any-of missing_content_type content_disposition_attachment download_extension\n"),
                "download gate must combine missing type, attachment disposition and dangerous URL suffix");
        for (String line : config.split("\n")) {
            if (line.startsWith("acl ") && line.contains(" rep_mime_type \"")) {
                assertEquals("acl html_response rep_mime_type \"/etc/squid/mimetypes\"", line,
                        "only the mimetypes file ACL may use a quoted rep_mime_type value");
            }
        }

        int extLineStart = config.indexOf("\nacl download_extension urlpath_regex -i ");
        assertTrue(extLineStart >= 0, "dangerous/archive download URL suffix ACL must be configured");
        int extLineEnd = config.indexOf('\n', extLineStart + 1);
        String extLine = config.substring(extLineStart + 1, extLineEnd);
        assertTrue(extLine.contains("([?/]|$)"), "URL suffix ACL must anchor on path end/query/segment boundary");
        for (String extension : new String[]{"exe", "com", "zip", "rar", "7z", "tar", "gz", "pdf", "docx", "xlsx", "pptx", "jar", "apk", "hta"}) {
            assertTrue(extLine.contains(extension), "missing download URL extension " + extension);
        }

        assertFalse(config.contains("adaptation_access eblocker_respmod allow download_response"),
                "download gate allow rule must be generated dynamically only while download protection is active");
        assertFalse(config.contains("adaptation_access eblocker_respmod allow missing_content_type"),
                "missing Content-Type must not bypass the download protection mode switch");
        assertFalse(config.contains("adaptation_access eblocker_respmod allow !"),
                "no negated RESPMOD allow rule may be active in the static config");
    }

    @Test
    public void versionStringIsSuppressed() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.static");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.static");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertTrue(config.contains("\nhttpd_suppress_version_string on\n"),
                "Squid must not disclose its version string");
        assertTrue(config.contains("\nreply_header_access Server deny all\n"),
                "Squid Server response header must be stripped (Squid 7.8 may keep the version there)");
    }

    @Test
    public void cachePeerAndIcpGuardsRemainDisabled() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.static");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.static");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertFalse(config.matches("(?s).*\\n\\s*cache_peer\\s+.*"),
                "cache_peer must stay absent (CVE-2026-50012 cache digest threat model)");
        assertFalse(config.matches("(?s).*\\n\\s*icp_port\\s+.*"),
                "icp_port must stay unset/disabled (ICP CVEs are not reachable in the eBlocker config)");
        assertTrue(config.contains("\ncache deny all\n"));
    }

    @Test
    public void sslTemplateHasDedicatedMacSslPortWithoutRemovingSslclientsProtection() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.ssl.template");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.ssl.template");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        Properties properties = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("configuration.properties")) {
            assertTrue(in != null, "configuration.properties must be on the test classpath");
            properties.load(in);
        }
        String macPort = properties.getProperty("proxyHTTPSMacPort");
        assertEquals("3132", macPort, "proxyHTTPSMacPort must be configured as 3132");
        assertEquals("3130", properties.getProperty("proxyHTTPSPort"), "legacy IP/mobile SSL port must remain 3130");

        String legacyPort = "https_port 3130 ssl-bump intercept generate-host-certificates=on dynamic_cert_mem_cache_size=4MB cert=/opt/eblocker-icap/keys/ssl/eblocker.cert key=/opt/eblocker-icap/keys/ssl/eblocker.key";
        String macSslPort = "https_port " + macPort + " ssl-bump intercept generate-host-certificates=on dynamic_cert_mem_cache_size=4MB cert=/opt/eblocker-icap/keys/ssl/eblocker.cert key=/opt/eblocker-icap/keys/ssl/eblocker.key name=macssl";
        assertTrue(config.contains(legacyPort), "legacy SSL bump port 3130 must remain unchanged");
        assertTrue(config.contains(macSslPort), "dedicated MAC-bump SSL port 3132 name=macssl must be configured");
        assertTrue(config.contains("\nacl sslclients src \"/etc/squid/sslclients\"\n"),
                "per-IP sslclients ACL must remain for the legacy port");
        assertTrue(config.contains("\nacl macsslport myportname macssl\n"));
        assertTrue(config.contains("\nacl ipv4clients src ipv4\n"),
                "IPv4 direct connections must not be bumped on the MAC-bump port");
        assertTrue(config.contains("\nssl_bump splice localhost\n"));
        assertTrue(config.contains("\nssl_bump splice macsslport ipv4clients\n"));
        assertTrue(config.contains("\nssl_bump splice !sslclients !macsslport\n"),
                "sslclients protection must stay active for all ports except the dedicated MAC-bump port");
        assertFalse(config.contains("\nssl_bump splice !sslclients\n"),
                "blanket sslclients safeguard must not be removed");
        assertTrue(config.contains("\nssl_bump splice disabledClients !XForwardForDstDomain !XForwardForDst\n"));
        assertTrue(config.contains("\nssl_bump splice SSL_test_ports\n"));
        assertTrue(config.contains("\nssl_bump splice sslwhitelist !parentalcontrolfilter\n"));
        assertTrue(config.contains("\nssl_bump splice sslwhitelist parentalcontrolfilter !domainblacklist\n"));
        assertTrue(config.contains("\nssl_bump splice ipwhitelist # do this before step1: looking for SNI may already break the handshake\n"));
        assertTrue(config.contains("\nssl_bump peek step1 all # only peek at step 1 to find the SNI in the client hello message (needed for sslwhitelist)\n"));
        assertTrue(config.trim().endsWith("ssl_bump bump # the default"), "default bump must remain the final ssl_bump rule");

        int peek = config.indexOf("ssl_bump peek step1 all");
        int macIpv4Splice = config.indexOf("ssl_bump splice macsslport ipv4clients");
        int sslClientsSplice = config.indexOf("ssl_bump splice !sslclients !macsslport");
        int disabledSplice = config.indexOf("ssl_bump splice disabledClients");
        int whitelistSplice = config.indexOf("ssl_bump splice sslwhitelist");
        int defaultBump = config.lastIndexOf("ssl_bump bump");
        assertTrue(peek < macIpv4Splice && macIpv4Splice < sslClientsSplice && sslClientsSplice < disabledSplice
                && disabledSplice < whitelistSplice && whitelistSplice < defaultBump,
                "ssl_bump rules must keep the safe evaluation order");
    }

    @Test
    public void macSslPortSplicesOnlyIpv4Clients() throws IOException {
        Path path = Paths.get("src/main/package/conf/squid.ssl.template");
        if (!Files.exists(path)) {
            path = Paths.get("eblocker-icapserver/src/main/package/conf/squid.ssl.template");
        }
        String config = Files.readString(path, StandardCharsets.UTF_8);

        assertTrue(config.contains("\nacl ipv4clients src ipv4\n"),
                "the MAC-bump port's IPv4-only splice ACL must use Squid's 'ipv4' keyword");
        assertFalse(config.contains("acl ipv4clients src 0.0.0.0/0"),
                "Squid treats legacy 0.0.0.0/0 as 'all' (including IPv6), which splices IPv6 MAC-redirected traffic uninspected");
        assertTrue(config.contains("\nssl_bump splice macsslport ipv4clients\n"));
    }
}
