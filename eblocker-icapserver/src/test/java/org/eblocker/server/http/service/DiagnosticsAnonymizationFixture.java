package org.eblocker.server.http.service;

import org.eblocker.server.common.blocker.Category;
import org.eblocker.server.common.blocker.ExternalDefinition;
import org.eblocker.server.common.blocker.Format;
import org.eblocker.server.common.blocker.Type;
import org.eblocker.server.common.blocker.UpdateInterval;
import org.eblocker.server.common.blocker.UpdateStatus;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.events.Event;
import org.eblocker.server.common.data.events.EventType;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.util.FileUtils;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.JsonWebToken;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportBuilder;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.service.diagnostics.PreviewResponse;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * P4 (#103) synthetic diagnostics fixture. Generates a collect-script-like
 * tree, structured JSON documents, events, custom lists and system log from
 * code using only TEST-NET/documentation values and unique EBMARK markers.
 * No realistic logs, real keys or customer data are stored in the repository.
 */
final class DiagnosticsAnonymizationFixture {
    static final String REPORT_FILE = "eblocker-diagnostics-report.zip";
    static final String REPORT_CREATE_SCRIPT = "generate_report";
    static final String SYSTEM_TOKEN = "EBMARK-SYSTEM-TOKEN";

    // Admin client IP
    static final String CLIENT_IP = "192.0.2.250";
    static final String OS_HOSTNAME = "fixture-os-host";

    // IPv4
    static final String GATEWAY = "10.77.88.1";
    static final String DNS_SERVER = "10.77.88.53";
    static final String LAN_HOST_IP = "10.77.88.20";
    static final String EXTRA_LAN_IP = "10.77.88.99";
    static final String LAN_SUBNET = "10.77.88.0";
    static final String IP1 = "203.0.113.17";
    static final String IP2 = "203.0.113.23";
    static final String IP3 = "198.51.100.23";
    static final String NAT64_EMBEDDED_IPV4 = "203.0.113.18";

    // IPv6 forms
    static final String IPV6_1 = "2001:db8:102:304::5a";
    static final String IPV6_FULL = "2001:0db8:0102:0304:0000:0000:0000:005a";
    static final String IPV6_UPPER = "2001:0DB8:0102:0304:0000:0000:0000:005A";
    static final String IPV6_UPPER_SHORT_PREFIX = "2001:DB8:0102:0304:0000:0000:0000:005A";
    static final String IPV6_ZONE = "fe80::1%eth0";
    static final String IPV6_MAPPED = "::ffff:203.0.113.17";
    static final String IPV6_NAT64 = "64:ff9b::203.0.113.18";

    // MAC / BSSID
    static final String MAC1 = "02:1a:2b:3c:4d:5e";
    static final String MAC1_DASH = "02-1A-2B-3C-4D-5E";
    static final String MAC1_DOTTED = "021a.2b3c.4d5e";
    static final String MAC2 = "02:1a:2b:3c:4d:5f";
    static final String BSSID = "02:aa:bb:cc:dd:ee";

    // Names / identifiers / DNS targets / URLs
    static final String DEVICE1 = "EBMARK-Device-Laptop-Alice";
    static final String DEVICE2 = "EBMARK-Device-Phone-Bob";
    static final String HOST1 = "EBMARK-laptop-alice";
    static final String HOST2 = "EBMARK-phone-bob";
    static final String USER1 = "EBMARK-User-Bob";
    static final String USER2 = "EBMARK-User-Carol";
    static final String SSID = "EBMARK-WLAN-7";
    static final String LIST = "EBMARK-List-Name";
    static final String SOURCE_HOST = "EBMARK-list-source.example";
    static final String SERIAL = "EBMARK-SERIAL-001";
    static final String DEVID = "EBMARK-DEV-001";
    static final String DEVID2 = "EBMARK-DEV-002";
    static final String REGISTRAR = "EBMARK-REGISTRAR";
    static final String HOST_TARGET = "EBMARK-target.example";
    static final String HOST_SEARCH = "EBMARK-dns-search.example";
    static final String HOST_ZONE = "EBMARK-zone.example";
    static final String URL = "https://EBMARK-url.example/EBMARK-path?q=EBMARK-query";
    static final String EMAIL = "EBMARK-User-Bob@EBMARK-mail.example";
    static final String RESOLVER = "EBMARK-Resolver";
    static final String RESOLVER2 = "EBMARK-Resolver-2";
    static final String PROVIDER = "EBMARK-Provider";
    static final String FILE1 = "EBMARK-client-1.ovpn";
    static final String FILE2 = "EBMARK-ta.key";
    static final String DHCP_UID = "EBMARK-DHCP-UID-1";
    static final String TASK1 = "EBMARK-Task-1";
    static final String TASK2 = "EBMARK-Task-2";
    static final String ZONE_DESCRIPTION = "EBMARK-zone-description";

    // Secrets (must vanish in every profile)
    static final String SECRET_PASSWORD = "EBMARK-PASSWORD-9f3a";
    static final String SECRET_PASSWORD_2 = "EBMARK-PASSWORD-XYZ";
    static final String SECRET_PW = "EBMARK-PW";
    static final String SECRET_BEARER = "EBMARK-BEARER-TOKEN";
    static final String SECRET_JWT = "eyJhbGciOiJIUzI1NiJ9.EBMARKJWT.c2lnbmF0dXJl";
    static final String SECRET_PEM_MATERIAL = "EBMARK-PRIVATE-KEY-MATERIAL";
    static final String SECRET_STATIC_KEY_MATERIAL = "EBMARK-STATIC-KEY-MATERIAL";
    static final String SECRET_PSK = "EBMARK-PSK-7";
    static final String SECRET_LICENSE_KEY = "EBMARK-LICENSE-KEY-2";
    static final String SECRET_KEY_FILE_MATERIAL = "EBMARK-KEY-FILE-MATERIAL";
    static final String SECRET_ONLY_PEM_MATERIAL = "EBMARK-ONLY-PEM-MATERIAL";
    static final String SECRET_DEVICE_CREDENTIAL = "EBMARK-DEVICE-CREDENTIAL";
    static final String SECRET_LICENSE_CREDENTIAL = "EBMARK-LICENSE-CREDENTIAL";
    static final String SECRET_JOURNAL_TOKEN = "EBMARK-JOURNAL-TOKEN";
    static final String SECRET_EVENT_PASSWORD = "EBMARK-EVENT-PASSWORD";

    // Unclassified entry payload marker
    static final String UNCLASSIFIED_MARKER = "EBMARK-UNKNOWN-DATA";
    static final String UNCLASSIFIED_RAW_MARKER = "RAW-UNKNOWN-MARKER-42";
    static final String SYSSTAT_MARKER = "EBMARK-SYSSTAT-RAW";

    static final String[] ALLOWLISTED_REMNANTS = {
            "eBlockerOS 4.6.14", "4.6.14", "arm64", "eblocker-icap.service", "squid.service",
            "my.eblocker.org", "heap arena(s)", "UNIVERSAL_RULE"
    };

    private DiagnosticsAnonymizationFixture() {
    }

    /**
     * Entries written by the collect script (mimics scripts/diagnostics-report output tree).
     */
    static List<DiagnosticsReportBuilder.RawEntry> scriptEntries() {
        List<DiagnosticsReportBuilder.RawEntry> entries = new ArrayList<>();
        entries.add(entry("eblocker-status.log", statusLog()));
        entries.add(entry("devices.json", devicesJson()));
        entries.add(entry("dns-settings.json", dnsSettingsJson()));
        entries.add(entry("dns-state.json", dnsStateJson()));
        entries.add(entry("iptables.txt", iptables()));
        entries.add(entry("ip6tables.txt", ip6tables()));
        entries.add(entry("dhcpd.leases", dhcpdLeases()));
        entries.add(entry("journal_catalog.log", journal()));
        entries.add(entry("last.txt", lastLogins()));
        entries.add(entry("openvpn.log", openvpnLog()));
        entries.add(entry("certificate-validator.log", certificateValidatorLog()));
        entries.add(entry("filter-service-warnings.log", filterServiceWarnings()));
        entries.add(entry("dns-service-errors.log", dnsServiceErrors()));
        entries.add(entry("known-filter-failures.log", knownFilterFailures()));
        entries.add(entry("known-application-failures.log", knownApplicationFailures()));
        entries.add(entry("filter-runtime-status.txt", filterRuntimeStatus()));
        entries.add(entry("install-eblocker-updates.log", installUpdatesLog()));
        entries.add(entry("install-eblocker-updates.errors.log", "update error " + IP2 + " " + USER1 + "\n"));
        entries.add(entry("recover-eblocker-updates.log", "recover " + DEVICE1 + " " + MAC2 + "\n"));
        entries.add(entry("recover-eblocker-updates.errors.log", "recover error " + HOST1 + "\n"));
        entries.add(entry("apt/history.log", aptHistory()));
        entries.add(entry("apt/term.log", "Terminal log " + HOST1 + " " + IP2 + " " + USER1 + "\n"));
        entries.add(new DiagnosticsReportBuilder.RawEntry("apt/term.log.1.gz",
                new byte[]{0x1f, (byte) 0x8b, 0x08, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x03, 0x00}));
        entries.add(entry("sysstat/sa01", SYSSTAT_MARKER + " " + IP1 + "\n"));
        entries.add(entry("tasks-stats.json", tasksStatsJson()));
        entries.add(entry("tasks-log.json", tasksLogJson()));
        entries.add(entry("network-packet-info.log", "Ip:\n    1 total packets received\n"));
        entries.add(entry("unknown.bin", UNCLASSIFIED_RAW_MARKER + " " + UNCLASSIFIED_MARKER + " " + IP1 + "\n"));
        entries.add(entry("private.key",
                "-----BEGIN PRIVATE KEY-----\n" + SECRET_KEY_FILE_MATERIAL + "\n-----END PRIVATE KEY-----\n"));
        entries.add(entry("only-pem.log",
                "-----BEGIN PRIVATE KEY-----\n" + SECRET_ONLY_PEM_MATERIAL + "\n-----END PRIVATE KEY-----\n"));
        return entries;
    }

    /**
     * Full raw archive input including entries added by DiagnosticsReportService in production.
     * Useful for direct DiagnosticsReportBuilder tests.
     */
    static List<DiagnosticsReportBuilder.RawEntry> rawEntries() {
        List<DiagnosticsReportBuilder.RawEntry> entries = new ArrayList<>(scriptEntries());
        entries.add(entry("eblocker-system.log", systemLog()));
        entries.add(entry("events.log", eventsLog()));
        entries.add(entry("netty-pool.txt", "heap arena(s): 1\ndirect arena(s): 1\nchunkSize: 16777216\n"));
        entries.add(entry("custom-list-diagnostics.tsv", customListDiagnosticsTsv()));
        return entries;
    }

    static List<Event> events() {
        List<Event> events = new ArrayList<>();
        Event started = new Event();
        started.setType(EventType.ICAP_SERVER_STARTED);
        started.setTimestamp(Instant.parse("2026-12-31T12:00:00Z"));
        started.setEventDetails(Collections.emptyMap());
        events.add(started);

        Map<String, String> details = new LinkedHashMap<>();
        details.put("userName", USER1);
        details.put("deviceName", DEVICE1);
        details.put("ip", IP1);
        details.put("url", URL);
        details.put("password", SECRET_EVENT_PASSWORD);
        Event changed = new Event();
        changed.setType(EventType.ADMIN_PASSWORD_CHANGED_BY_USER);
        changed.setTimestamp(Instant.parse("2026-12-31T12:01:00Z"));
        changed.setEventDetails(details);
        events.add(changed);
        return events;
    }

    static String eventsLog() {
        StringBuilder builder = new StringBuilder();
        for (Event event : events()) {
            builder.append(event.toString()).append('\n');
        }
        return builder.toString();
    }

    static ExternalDefinition fixtureDefinition(Path listFile) {
        return new ExternalDefinition(1013, LIST, "", Category.ADS, Type.PATTERN, 1002, Format.EASYLIST,
                "https://" + SOURCE_HOST + "/private/list.txt", UpdateInterval.DAILY, UpdateStatus.READY,
                "update failed for " + HOST_TARGET, listFile.toString(), true, "blacklist");
    }

    static String customListDiagnosticsTsv() {
        return "id\tname\ttype\tcategory\tformat\tenabled\tupdate_status\tupdate_error\tsource_host\tbytes\tlines\t"
                + "blank_lines\tcandidate_rules\tsampled_rules\trecognized_sampled_rules\twildcard_only_lines\t"
                + "finding\tinspection_error\n"
                + "1013\t" + LIST + "\tPATTERN\tADS\tEASYLIST\ttrue\tREADY\tupdate failed for " + HOST_TARGET
                + "\t" + SOURCE_HOST + "\t10\t5\t1\t3\t0\t0\t1\tUNIVERSAL_RULE\t\n";
    }

    static DiagnosticsReportBuilder.RawEntry entry(String path, String content) {
        return new DiagnosticsReportBuilder.RawEntry(path, content.getBytes(StandardCharsets.UTF_8));
    }

    // ---- raw fixture documents ----

    private static String statusLog() {
        return "#################################\n"
                + "Automated eBlocker diagnostics report\n"
                + "eBlockerOS 4.6.14\n"
                + "Date: 2026-12-31\n"
                + "Uptime: 12:00:00 up 3 days, 2:10, 1 user, load average: 0.10, 0.20, 0.30\n"
                + "Created by: " + CLIENT_IP + "\n"
                + "#################################\n"
                + "List of services running:\n"
                + "#################################\n"
                + "● eblocker-icap.service - eBlocker ICAP Server\n"
                + "     Active: active (running) since Thu 2026-12-31 09:00:00 UTC\n"
                + "● squid.service - Squid Web Proxy\n"
                + "     Active: inactive (dead)\n"
                + "#################################\n"
                + "System status:\n"
                + "#################################\n"
                + "RAM:\n"
                + "MemTotal:        2048000 kB\n"
                + "MemFree:          512000 kB\n"
                + "MemAvailable:    1024000 kB\n"
                + "#################################\n"
                + "Partitions and disk usage:\n"
                + "#################################\n"
                + "Filesystem      Size  Used Avail Use% Mounted on\n"
                + "/dev/root        14G  5.0G  9.0G  36% /\n"
                + "/dev/mmcblk0p1  100M   10M   90M  10% /boot\n"
                + "Timezone:\n"
                + "Europe/Berlin\n"
                + "#################################\n"
                + "Network status:\n"
                + "#################################\n"
                + "Network state: {\"automatic\":true,\"dhcp\":true}\n"
                + "ifconfig eth0:\n"
                + "eth0      Link encap:Ethernet  HWaddr " + MAC1 + "\n"
                + "          inet addr:" + LAN_HOST_IP + "  Bcast:10.77.88.255  Mask:255.255.255.0\n"
                + "          inet6 addr: " + IPV6_1 + "/64 Scope:Global\n"
                + "          inet6 addr: " + IPV6_ZONE + " Scope:Link\n"
                + "          UP BROADCAST RUNNING MULTICAST  MTU:1500\n"
                + "ip a:\n"
                + "2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 state UP\n"
                + "    link/ether " + MAC1_DASH + " brd ff:ff:ff:ff:ff:ff\n"
                + "    inet " + LAN_HOST_IP + "/24 scope global eth0\n"
                + "    inet6 " + IPV6_FULL + "/64 scope global\n"
                + "    inet6 " + IPV6_UPPER + "/64 scope global\n"
                + "    inet6 " + IPV6_MAPPED + "/128 scope global\n"
                + "    inet6 " + IPV6_NAT64 + "/96 scope global\n"
                + "#################################\n"
                + "ip route show:\n"
                + "default via " + GATEWAY + " dev eth0\n"
                + LAN_SUBNET + "/24 dev eth0 proto kernel scope link src " + LAN_HOST_IP + "\n"
                + "#################################\n"
                + "ip -6 route show:\n"
                + "default via fe80::1 dev eth0\n"
                + "2001:db8:102:304::/64 dev eth0 proto kernel\n"
                + "#################################\n"
                + "Last DHCP event:\n"
                + "{\"ip\":\"" + IP1 + "\",\"mac\":\"" + MAC1_DOTTED + "\",\"hostname\":\"" + HOST1 + "\"}\n"
                + "#################################\n"
                + "Gateway: " + GATEWAY + "\n"
                + "#################################\n"
                + "DNS-Server: # Generated by resolvconf\n"
                + "nameserver " + DNS_SERVER + "\n"
                + "search " + HOST_SEARCH + " example.org\n"
                + "#################################\n"
                + "Traceroute to my.eblocker.org:\n"
                + " 1  " + GATEWAY + "  0.5 ms\n"
                + " 2  " + IP3 + "  1.5 ms\n"
                + "#################################\n"
                + "Network configuration:\n"
                + "{\"automatic\":true,\"dhcp\":true,\"ip\":\"" + LAN_HOST_IP + "\"}\n"
                + "Network IPv6 configuration:\n"
                + "{\"ip6\":\"" + IPV6_1 + "\",\"enabled\":true}\n"
                + "#################################\n"
                + "Updates: \n"
                + "#################################\n"
                + "Installed eBlockerOS version: {\"version\":\"4.6.14\",\"name\":\"eBlockerOS\"}\n"
                + "#################################\n"
                + "Registration status: \n"
                + "{\"registrationState\":\"REGISTERED\",\"deviceId\":\"" + DEVID + "\","
                + "\"deviceName\":\"" + DEVICE1 + "\",\"deviceRegisteredBy\":\"" + REGISTRAR + "\","
                + "\"licenseType\":\"LIFETIME\",\"localMode\":false,"
                + "\"productInfo\":{\"productName\":\"eBlocker\"}}\n"
                + "#################################\n"
                + "TLS: \n"
                + "#################################\n"
                + "TLS support enabled: true\n"
                + "#################################\n"
                + "Anonymization settings:\n"
                + "#################################\n"
                + "WebRTC blocking enabled: true\n"
                + "Do Not Track setting: false\n"
                + "#################################\n"
                + "eblocker-device.properties:\n"
                + "registrationState=REGISTERED\n"
                + "registrationCpuSerial=" + SERIAL + "\n"
                + "deviceId=" + DEVID + "\n"
                + "deviceName=" + DEVICE1 + "\n"
                + "deviceRegisteredBy=" + REGISTRAR + "\n"
                + "licenseType=LIFETIME\n"
                + "deviceCredentials=" + SECRET_DEVICE_CREDENTIAL + "\n"
                + "licenseCredentials=" + SECRET_LICENSE_CREDENTIAL + "\n"
                + "architecture=arm64\n"
                + "wifi=true\n"
                + "#################################\n"
                + "OpenVPN server directory (/etc/openvpn):\n"
                + "/etc/openvpn/:\n"
                + "/etc/openvpn/client/:\n"
                + "/etc/openvpn/server/:\n"
                + "total 8\n"
                + "-rw------- 1 root root 1234 Dec 31 12:00 " + FILE1 + "\n"
                + "-rw------- 1 root root  512 Dec 31 12:00 " + FILE2 + "\n"
                + "#################################\n"
                + "Squid status:\n"
                + "● squid.service - Squid Web Proxy\n"
                + "     Active: active (running)\n"
                + "password=" + SECRET_PASSWORD + "\n"
                + "password=" + SECRET_PW + "\n"
                + "licenseKey=" + SECRET_LICENSE_KEY + "\n"
                + "Authorization: Bearer " + SECRET_BEARER + "\n"
                + "jwt: " + SECRET_JWT + "\n"
                + "-----BEGIN RSA PRIVATE KEY-----\n"
                + SECRET_PEM_MATERIAL + "\n"
                + "-----END RSA PRIVATE KEY-----\n"
                + "-----BEGIN OPENVPN STATIC KEY-----\n"
                + SECRET_STATIC_KEY_MATERIAL + "\n"
                + "-----END OPENVPN STATIC KEY-----\n"
                + "system token: " + SYSTEM_TOKEN + "\n"
                + "extra line with mac " + BSSID + " and bssid " + BSSID + " and mac " + MAC1_DOTTED + "\n";
    }

    private static String devicesJson() {
        return "[{\"id\":\"" + DEVID + "\",\"name\":\"" + DEVICE1 + "\","
                + "\"hostname\":\"" + HOST1 + "\",\"vendor\":\"Acme\",\"enabled\":true,\"paused\":false,"
                + "\"isOnline\":true,\"hardwareAddress\":\"" + MAC1 + "\","
                + "\"ipAddresses\":[\"" + IP1 + "\",\"" + IPV6_1 + "\",\"" + IPV6_MAPPED + "\"],"
                + "\"assignedUser\":\"" + USER1 + "\",\"serial\":\"" + SERIAL + "\","
                + "\"unknownDeviceField\":\"EBMARK-UNKNOWN-DEVICE-FIELD\"},"
                + "{\"id\":\"" + DEVID2 + "\",\"name\":\"" + DEVICE2 + "\",\"hostname\":\"" + HOST2 + "\","
                + "\"enabled\":true,\"paused\":true,\"isOnline\":false,\"vendor\":\"Acme\","
                + "\"hardwareAddress\":\"" + MAC2 + "\",\"ipAddresses\":[\"" + IP2 + "\",\"" + IP3 + "\",\""
                + EXTRA_LAN_IP + "\"],"
                + "\"assignedUser\":7,\"unknownFlag\":true}]";
    }

    private static String dnsSettingsJson() {
        return "{\"defaultResolver\":\"" + RESOLVER + "\","
                + "\"secureDns\":{\"transport\":\"DOH\",\"provider\":\"" + PROVIDER + "\","
                + "\"dohServers\":[\"" + URL + "\",\"" + DNS_SERVER + "\"],\"unknownSecure\":\"EBMARK-SEC\"},"
                + "\"resolverConfigs\":{\"" + RESOLVER + "\":{\"nameServers\":[{\"protocol\":\"UDP\","
                + "\"address\":\"" + DNS_SERVER + "\",\"port\":53}],\"options\":{\"bind_host\":\"" + LAN_HOST_IP + "\"}},"
                + "\"" + RESOLVER2 + "\":{\"nameServers\":[{\"protocol\":\"TCP\",\"address\":\"" + IPV6_1 + "\",\"port\":853}]}},"
                + "\"resolverConfigNameByIp\":{\"" + DNS_SERVER + "\":\"" + RESOLVER + "\"},"
                + "\"localDnsRecords\":[{\"builtin\":false,\"hidden\":false,\"name\":\"" + HOST_TARGET + "\","
                + "\"ipAddress\":\"" + IP1 + "\",\"ip6Address\":\"" + IPV6_1 + "\",\"vpnIpAddress\":null},"
                + "{\"builtin\":true,\"hidden\":false,\"name\":\"" + HOST1 + "\",\"ipAddress\":\"" + LAN_HOST_IP + "\"}],"
                + "\"localDnsZones\":[{\"enabled\":true,\"zone\":\"" + HOST_ZONE + "\","
                + "\"targetAddress\":\"" + IP3 + "\",\"description\":\"" + ZONE_DESCRIPTION + "\","
                + "\"port\":53,\"interfaceName\":\"eth0\",\"allowTor\":false,\"allowVpn\":true}],"
                + "\"filteredPeers\":[\"" + MAC1 + "\",\"" + IP1 + "\",\"device:021a2b3c4d5e\"],"
                + "\"filteredPeersDefaultAllow\":[],\"accessDeniedIp\":\"" + IP2 + "\","
                + "\"vpnSubnetIp\":\"" + LAN_SUBNET + "\",\"vpnSubnetNetmask\":\"255.255.255.0\",\"raw\":\"EBMARK-RAW\"}";
    }

    private static String dnsStateJson() {
        return "{\"enabled\":true,\"resolverByDeviceId\":{\"" + DEVID + "\":\"" + RESOLVER + "\"}}";
    }

    private static String iptables() {
        return "*filter\n:INPUT ACCEPT [0:0]\n"
                + "-A INPUT -s " + IP1 + " -m mac --mac-source " + MAC1 + " -j ACCEPT\n"
                + "-A INPUT -s 203.0.113.0/24 -d " + IP2 + " -j ACCEPT\n"
                + "-A INPUT -s " + EXTRA_LAN_IP + " -j ACCEPT\n"
                + "-A FORWARD -s " + GATEWAY + " -j DROP\nCOMMIT\n";
    }

    private static String ip6tables() {
        return "*filter\n:INPUT ACCEPT [0:0]\n"
                + "-A INPUT -s " + IPV6_1 + "/64 -j ACCEPT\n"
                + "-A INPUT -s " + IPV6_FULL + " -j ACCEPT\n"
                + "-A INPUT -s " + IPV6_UPPER + " -j ACCEPT\n"
                + "-A INPUT -s " + IPV6_UPPER_SHORT_PREFIX + " -j ACCEPT\n"
                + "-A INPUT -s " + IPV6_ZONE + " -j ACCEPT\n"
                + "-A INPUT -s " + IPV6_NAT64 + " -j ACCEPT\nCOMMIT\n";
    }

    private static String dhcpdLeases() {
        return "lease " + IP1 + " {\n"
                + "  starts 2026/12/31 12:00:00;\n"
                + "  hardware ethernet " + MAC1 + ";\n"
                + "  client-hostname \"" + HOST1 + "\";\n"
                + "  uid \"" + DHCP_UID + "\";\n}\n";
    }

    private static String journal() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 650; i++) {
            if (i == 0) {
                builder.append("Dec 31 host ERROR early ").append(DEVICE1).append(' ').append(HOST_TARGET).append('\n');
            } else if (i == 20) {
                builder.append("Dec 31 host INFO old token=").append(SECRET_JOURNAL_TOKEN).append('\n');
            } else if (i == 300) {
                builder.append("Dec 31 host INFO password=").append(SECRET_PASSWORD_2).append('\n');
            } else if (i == 639) {
                builder.append("Dec 31 host squid[123]: GET ").append(URL).append(" from ").append(IP1)
                        .append(" user ").append(USER1).append(" device ").append(DEVICE1).append('\n');
            } else if (i == 640) {
                builder.append("Dec 31 host INFO pii ").append(IP1).append(' ').append(IP2).append(' ').append(IP3)
                        .append(' ').append(IPV6_FULL).append(' ').append(IPV6_UPPER)
                        .append(' ').append(IPV6_UPPER_SHORT_PREFIX).append(' ').append(IPV6_1)
                        .append(' ').append(EXTRA_LAN_IP).append('\n');
            } else if (i == 641) {
                builder.append("Dec 31 host INFO pii [").append(IPV6_1).append("]:443 ")
                        .append(IPV6_ZONE).append(' ').append(IPV6_MAPPED).append(' ').append(IPV6_NAT64)
                        .append(' ').append(IPV6_1).append("/64\n");
            } else if (i == 642) {
                builder.append("Dec 31 host INFO mac ").append(MAC1).append(' ').append(MAC1_DASH).append(' ')
                        .append(MAC1_DOTTED).append(' ').append(MAC2).append(' ').append("BSSID=").append(BSSID)
                        .append(" SSID='").append(SSID).append("'\n");
            } else if (i == 643) {
                builder.append("Dec 31 host INFO net ").append(URL).append(' ').append(EMAIL).append(' ')
                        .append(HOST_TARGET).append(' ').append(HOST_SEARCH).append(' ').append(SOURCE_HOST).append('\n');
            } else if (i == 644) {
                builder.append("Dec 31 host INFO user ").append(USER1).append(" for user ").append(USER1)
                        .append(" USER=").append(USER1).append(" /home/").append(USER1).append('\n');
            } else if (i == 645) {
                builder.append("Dec 31 host INFO pii ").append(DEVICE1).append(' ').append(DEVICE2).append(' ')
                        .append(HOST1).append(' ').append(LIST).append(' ').append(RESOLVER).append(' ')
                        .append("serial=").append(SERIAL).append(" deviceId=").append(DEVID).append('\n');
            } else if (i == 646) {
                builder.append("Dec 31 host INFO secrets Authorization: Bearer ").append(SECRET_BEARER)
                        .append(" jwt ").append(SECRET_JWT).append(" psk=").append(SECRET_PSK).append('\n');
            } else if (i == 647) {
                builder.append("Dec 31 host openvpn /etc/openvpn/").append(FILE1).append(" CN=").append(USER1)
                        .append(" from ").append(IP1).append('\n');
            } else if (i == 648) {
                builder.append("Dec 31 host INFO dhcp client-hostname \"").append(HOST1).append("\" uid \"")
                        .append(DHCP_UID).append("\"\n");
            } else if (i == 649) {
                builder.append("Dec 31 host INFO squid ").append(URL).append(' ').append(IP3)
                        .append(" for user ").append(USER2).append('\n');
            } else {
                builder.append("Dec 31 host INFO filler line ").append(i).append('\n');
            }
        }
        return builder.toString();
    }

    private static String lastLogins() {
        return USER1 + " pts/0 " + IP1 + " Thu Dec 31 12:00 still logged in\n"
                + USER1 + " pts/1 " + HOST1 + " Thu Dec 31 11:00 - 11:30 (00:30)\n"
                + "root     tty1                      Thu Dec 31 10:00 - 10:30 (00:30)\n"
                + "reboot   system boot 6.1.0-eblocker  Thu Dec 31 09:00 still running\n";
    }

    private static String openvpnLog() {
        return "Dec 31 12:00:00 host openvpn[123]: " + USER1 + " authenticated from " + IP1
                + " via " + IPV6_1 + " file /etc/openvpn/" + FILE1 + " url " + URL + "\n"
                + "Dec 31 12:00:01 host openvpn[123]: peer [" + IPV6_1 + "]:443 zone "
                + IPV6_ZONE + " device " + DEVICE1 + " mac " + MAC1 + "\n";
    }

    private static String certificateValidatorLog() {
        return "Dec 31 12:00:00 certvalidator: cert for " + HOST_TARGET
                + " from " + IP2 + " user " + USER1 + "\n";
    }

    private static String filterServiceWarnings() {
        return "Dec 31 12:00:00 warn " + DEVICE1 + " " + IP1 + " " + HOST_TARGET + "\n"
                + "Dec 31 12:00:01 warn second line SSID='" + SSID + "'\n"
                + "2026-12-31T12:00:02 warn Basic authentication. Bearer token.\n"
                + "2026-12-31T12:00:03 warn Basic misconfiguration. Bearer authorization-header.\n"
                + "2026-12-31T12:00:04 warn nameservers monitor factor torrent dhcp tor client server\n";
    }

    private static String dnsServiceErrors() {
        return "2026-12-31T12:00:00.123Z " + OS_HOSTNAME + " eblocker-coredns[57132]: [ERROR] lookup "
                + HOST_TARGET + " via " + IP1 + "\n"
                + "2026-12-31T12:00:01.987654321Z " + OS_HOSTNAME + " eblocker-coredns[57132]: [ERROR] timeout "
                + IPV6_1 + " host " + HOST1 + "\n";
    }

    private static String knownFilterFailures() {
        return "Dec 31 12:00:00 filter failure " + URL + " " + IP1 + "\n";
    }

    private static String knownApplicationFailures() {
        return "Dec 31 12:00:00 app failure " + USER1 + " " + MAC1 + "\n";
    }

    private static String filterRuntimeStatus() {
        return "UTC: 2026-12-31T12:00:00Z\nICAP JVM flags: -Xmx512m\n"
                + "Device detection Redis subscribers: " + HOST1 + "\n";
    }

    private static String installUpdatesLog() {
        return "update from " + URL + " host " + HOST_TARGET + " " + IP1 + "\n";
    }

    private static String aptHistory() {
        StringBuilder apt = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            apt.append("2026-12-31 apt line ").append(i);
            if (i == 0) {
                apt.append(" ERROR apt failure ").append(DEVICE1).append(' ').append(URL);
            }
            if (i == 590) {
                apt.append(" host ").append(HOST_TARGET).append(' ').append(IP1).append(" user ").append(USER1);
            }
            apt.append('\n');
        }
        return apt.toString();
    }

    private static String tasksStatsJson() {
        return "{\"" + TASK1 + "\":{\"success\":true,\"duration\":5},"
                + "\"" + TASK2 + "\":{\"success\":false,\"error\":\"failed " + URL + " " + IP1 + "\"}}";
    }

    private static String tasksLogJson() {
        return "{\"" + TASK2 + "\":[{\"success\":false,\"error\":\"failed for "
                + DEVICE1 + " " + IP2 + "\",\"startTime\":1}]}";
    }

    static String systemLog() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 650; i++) {
            if (i == 0) {
                builder.append("2026-12-31 ERROR early system ").append(DEVICE1).append(' ').append(IP1).append('\n');
            } else if (i == 5) {
                builder.append("2026-12-31 WARN warn system ").append(HOST_TARGET).append('\n');
            } else if (i == 300) {
                builder.append("2026-12-31 INFO password=").append(SECRET_PASSWORD_2).append('\n');
            } else if (i == 610) {
                builder.append("2026-12-31 INFO system token ").append(SYSTEM_TOKEN).append('\n');
            } else if (i == 620) {
                builder.append("2026-12-31 INFO licenseKey=").append(SECRET_LICENSE_KEY).append('\n');
            } else if (i == 640) {
                builder.append("2026-12-31 INFO system pii ").append(USER1).append(' ').append(URL).append(' ')
                        .append(IP2).append(' ').append(IPV6_1).append('\n');
            } else if (i == 641) {
                builder.append("2026-12-31 INFO system mac ").append(MAC1).append(' ').append(MAC1_DASH)
                        .append(' ').append(MAC1_DOTTED).append(" BSSID=").append(BSSID)
                        .append(" SSID=").append(SSID).append(" device=").append(DEVICE2).append('\n');
            } else if (i == 642) {
                builder.append("2026-12-31 INFO system ipv6 [").append(IPV6_1).append("]:443 ")
                        .append(IPV6_ZONE).append(' ').append(IPV6_MAPPED).append(' ').append(IPV6_FULL)
                        .append(' ').append(IPV6_UPPER).append(' ').append(IPV6_UPPER_SHORT_PREFIX)
                        .append(' ').append(IPV6_NAT64).append(' ')
                        .append(IPV6_1).append("/64\n");
            } else if (i == 643) {
                builder.append("2026-12-31 INFO system ids ").append(SERIAL).append(' ').append(DEVID)
                        .append(' ').append(REGISTRAR).append(' ').append(SOURCE_HOST).append(' ')
                        .append(LIST).append(' ').append(HOST_SEARCH).append(' ').append(HOST_ZONE)
                        .append(' ').append(EMAIL).append(" Authorization: Bearer ").append(SECRET_BEARER)
                        .append('\n');
            } else {
                builder.append("2026-12-31 INFO filler system line ").append(i).append('\n');
            }
        }
        return builder.toString();
    }

    // ---- live service harness ----

    /**
     * Mocks ScriptRunner, EventService, DataSource, JsonWebTokenHandler and the
     * executor, wiring the fixture into a real DiagnosticsReportService.
     */
    static final class Context implements AutoCloseable {
        private final Path tmpDir;
        private final Path systemLogPath;
        private final Path listFile;
        private final ScheduledExecutorService executorService;
        private final ScriptRunner scriptRunner;
        private final JsonWebTokenHandler tokenHandler;
        private final EventService eventService;
        private final DataSource dataSource;
        private final MutableClock clock;
        private final DiagnosticsReportService reportService;
        private final List<DiagnosticsReportBuilder.RawEntry> extraScriptEntries = new ArrayList<>();

        Context() throws IOException, InterruptedException {
            tmpDir = Files.createTempDirectory("diag-p4-fixture-");
            systemLogPath = Files.createTempFile("diag-p4-system", ".log");
            Files.writeString(systemLogPath, systemLog(), StandardCharsets.UTF_8);
            listFile = tmpDir.resolve("fixture-list.txt");
            Files.writeString(listFile, "! title\n*\n*$document\n", StandardCharsets.UTF_8);

            executorService = Mockito.mock(ScheduledExecutorService.class);
            scriptRunner = Mockito.mock(ScriptRunner.class);
            tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
            Mockito.when(tokenHandler.generateSystemToken())
                    .thenReturn(new JsonWebToken(SYSTEM_TOKEN, AppContext.SYSTEM, Long.MAX_VALUE, false));
            eventService = Mockito.mock(EventService.class);
            Mockito.when(eventService.getEvents()).thenAnswer(invocation -> events());
            dataSource = Mockito.mock(DataSource.class);
            Mockito.when(dataSource.getAll(ExternalDefinition.class))
                    .thenReturn(List.of(fixtureDefinition(listFile)));
            clock = new MutableClock(Instant.parse("2026-12-31T12:00:00.123456789Z"));

            Mockito.when(scriptRunner.runScript(Mockito.eq(REPORT_CREATE_SCRIPT), Mockito.anyString(),
                    Mockito.eq(SYSTEM_TOKEN), Mockito.eq(CLIENT_IP))).thenAnswer(invocation -> {
                Path outputDir = Paths.get((String) invocation.getArgument(1));
                List<DiagnosticsReportBuilder.RawEntry> entries = new ArrayList<>(scriptEntries());
                entries.addAll(extraScriptEntries);
                for (DiagnosticsReportBuilder.RawEntry entry : entries) {
                    Path target = outputDir.resolve(entry.getRelativePath());
                    if (target.getParent() != null) {
                        Files.createDirectories(target.getParent());
                    }
                    Files.write(target, entry.getContent());
                }
                return 0;
            });

            reportService = new DiagnosticsReportService(REPORT_FILE, REPORT_CREATE_SCRIPT, executorService,
                    scriptRunner, tokenHandler, tmpDir.toString(), systemLogPath.toString(), eventService,
                    dataSource, clock, () -> OS_HOSTNAME);
        }

        void addExtraScriptEntry(String path, String content) {
            extraScriptEntries.add(entry(path, content));
        }

        DiagnosticsReportService service() {
            return reportService;
        }

        ScriptRunner scriptRunner() {
            return scriptRunner;
        }

        JsonWebTokenHandler tokenHandler() {
            return tokenHandler;
        }

        EventService eventService() {
            return eventService;
        }

        DataSource dataSource() {
            return dataSource;
        }

        ScheduledExecutorService executorService() {
            return executorService;
        }

        Path tmpDir() {
            return tmpDir;
        }

        Runnable startAndCapture(DiagnosticsProfile profile) throws IOException {
            Mockito.clearInvocations(executorService);
            reportService.startGeneration(CLIENT_IP, profile);
            ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
            Mockito.verify(executorService).execute(runnableCaptor.capture());
            return runnableCaptor.getValue();
        }

        PreviewResponse generateToPreview(DiagnosticsProfile profile) throws IOException {
            Runnable runnable = startAndCapture(profile);
            runnable.run();
            if (reportService.getStatus().getState() != DiagnosticsJobState.FINISHED) {
                throw new AssertionError("job did not finish: " + reportService.getStatus().getState()
                        + " error=" + reportService.getStatus().getError());
            }
            return reportService.getPreview();
        }

        byte[] downloadCurrent() throws IOException {
            DiagnosticsReportStatus status = reportService.getStatus();
            return reportService.downloadReport(status.getJobId());
        }

        void advanceClock(Duration duration) {
            clock.advance(duration);
        }

        List<Path> diagnosticDirs() throws IOException {
            try (Stream<Path> stream = Files.list(tmpDir)) {
                return stream.filter(p -> {
                    String name = p.getFileName().toString();
                    return name.startsWith("diag-job-") || name.startsWith("diag-raw-");
                }).collect(Collectors.toList());
            }
        }

        @Override
        public void close() throws IOException {
            Files.deleteIfExists(systemLogPath);
            if (Files.exists(tmpDir)) {
                FileUtils.deleteDirectory(tmpDir);
            }
        }
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
