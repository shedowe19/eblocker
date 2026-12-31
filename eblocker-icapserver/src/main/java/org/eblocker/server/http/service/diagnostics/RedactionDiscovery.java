package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic pre-scan of structured/status sources before redaction. It
 * registers identities (device names, hostnames, users, IDs, resolver names,
 * list names, ...) so that free-text passes in any entry reuse the same
 * tokens and never leak a known raw value.
 */
final class RedactionDiscovery {
    private static final Pattern CREATED_BY = Pattern.compile("(?im)^\\s*Created by:\\s*(\\S+)");
    private static final Pattern GATEWAY = Pattern.compile("(?im)^\\s*Gateway:\\s*(\\S+)");
    private static final Pattern NAMESERVER = Pattern.compile("(?im)^\\s*nameserver\\s+([0-9A-Fa-f:.]+)");
    private static final Pattern SEARCH_DOMAIN = Pattern.compile("(?im)^\\s*(?:search|domain)\\s+(.+)$");
    private static final Pattern OPENVPN_HEADER = Pattern.compile("(?im)^.*OpenVPN server directory.*$");
    private static final Pattern SECTION_SEPARATOR = Pattern.compile("^#{5,}");
    private static final Pattern LS_LINE = Pattern.compile("^[-dlcbps][rwxStTs-]{9}[.+@]?\\s+.*");
    private static final Pattern DIRECTORY_HEADER = Pattern.compile("^\\s*(/etc/openvpn/\\S*):\\s*$");
    private static final Pattern CLIENT_HOSTNAME = Pattern.compile("(?i)client-hostname\\s+\"([^\"]*)\"");
    private static final Pattern DHCP_UID = Pattern.compile("(?i)\\buid\\s+\"([^\"]*)\"");

    private RedactionDiscovery() {
    }

    static void discover(Map<String, byte[]> entries, String clientIp, RedactionContext ctx) {
        discover(entries, clientIp, null, ctx);
    }

    static void discover(Map<String, byte[]> entries, String clientIp, String osHostname,
                         RedactionContext ctx) {
        // Register OS hostname first so every subsequent token allocation avoids
        // raw token-shaped hostnames (e.g. device-1/client-1/host-1/net-1).
        discoverOsHostname(osHostname, ctx);
        if (clientIp != null && !clientIp.trim().isEmpty()) {
            ctx.registerAddressRole(clientIp.trim(), RedactionContext.Category.CLIENT);
        }
        String status = text(entries.get("eblocker-status.log"));
        if (status != null) {
            discoverStatus(status, ctx);
        }
        discoverDevices(text(entries.get("devices.json")), ctx);
        discoverDnsSettings(text(entries.get("dns-settings.json")), ctx);
        discoverDnsState(text(entries.get("dns-state.json")), ctx);
        discoverDhcpLeases(text(entries.get("dhcpd.leases")), ctx);
        discoverCustomLists(text(entries.get("custom-list-diagnostics.tsv")), ctx);
        discoverLastLogins(text(entries.get("last.txt")), ctx);
    }

    private static void discoverOsHostname(String osHostname, RedactionContext ctx) {
        if (osHostname != null) {
            ctx.registerOsHostname(osHostname);
        }
    }

    private static String text(byte[] content) {
        if (content == null || content.length == 0) {
            return null;
        }
        return FreeTextRedactor.decode(content);
    }

    private static void discoverStatus(String text, RedactionContext ctx) {
        registerAddressFrom(text, CREATED_BY, RedactionContext.Category.CLIENT, ctx);
        registerAddressFrom(text, GATEWAY, RedactionContext.Category.GATEWAY, ctx);
        Matcher ns = NAMESERVER.matcher(text);
        while (ns.find()) {
            ctx.registerAddressRole(ns.group(1), RedactionContext.Category.DNS);
        }
        Matcher search = SEARCH_DOMAIN.matcher(text);
        while (search.find()) {
            for (String domain : search.group(1).trim().split("\\s+")) {
                if (!domain.isEmpty()) {
                    ctx.tokenFor(RedactionContext.Category.HOST, domain);
                }
            }
        }
        registerKeyed(text, "deviceRegisteredBy|registeredBy|registered_by", RedactionContext.Category.USER, ctx);
        registerKeyed(text, "deviceId|device_id|registrationId|registration_id|registrationIdentifier",
                RedactionContext.Category.DEVID, ctx);
        registerKeyed(text, "registrationCpuSerial|cpuSerial|serialNumber|serial_number|deviceSerial|serial",
                RedactionContext.Category.SERIAL, ctx);
        registerKeyed(text, "deviceName|device_name", RedactionContext.Category.DEVICE, ctx);
        discoverOpenvpnListing(text, ctx);
    }

    private static void registerAddressFrom(String text, Pattern pattern, RedactionContext.Category category,
                                            RedactionContext ctx) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(1).trim();
            int colon = value.lastIndexOf(':');
            // strip trailing port for IPv4 values only; IPv6 addresses contain multiple colons
            ctx.registerAddressRole(value, category);
        }
    }

    private static void registerKeyed(String text, String keys, RedactionContext.Category category,
                                      RedactionContext ctx) {
        Pattern pattern = Pattern.compile("(?i)(\\b(?:" + keys + ")\\b[\"']?\\s*[:=]\\s*)"
                + "(?:\"([^\"]*)\"|'([^']*)'|([^\\s,;}\\]\"']+))");
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(2) != null ? matcher.group(2)
                    : (matcher.group(3) != null ? matcher.group(3) : matcher.group(4));
            if (value == null) {
                continue;
            }
            String trimmed = value.trim();
            if (trimmed.isEmpty() || FreeTextRedactor.isTokenValue(trimmed)) {
                continue;
            }
            if (category == RedactionContext.Category.USER && RedactionContext.isAllowedUsername(trimmed)) {
                continue;
            }
            if (category == RedactionContext.Category.HOST && RedactionContext.isAllowedUsername(trimmed)) {
                continue;
            }
            ctx.tokenFor(category, trimmed);
        }
    }

    private static void discoverOpenvpnListing(String text, RedactionContext ctx) {
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int headerIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            if (OPENVPN_HEADER.matcher(lines[i]).find()) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0) {
            return;
        }
        for (int i = headerIndex + 1; i < lines.length; i++) {
            String line = lines[i];
            if (SECTION_SEPARATOR.matcher(line.trim()).find()) {
                break;
            }
            Matcher dir = DIRECTORY_HEADER.matcher(line);
            if (dir.matches()) {
                String path = dir.group(1);
                String relative = path.substring("/etc/openvpn/".length());
                for (String part : relative.split("/")) {
                    if (!part.isEmpty() && !part.equals(".") && !part.equals("..")
                            && !RedactionContext.isGenericLabel(part)) {
                        ctx.tokenFor(RedactionContext.Category.FILE, part);
                    }
                }
                continue;
            }
            if (LS_LINE.matcher(line).matches()) {
                String trimmed = line.trim();
                String[] tokens = trimmed.split("\\s+");
                if (tokens.length > 0) {
                    String name = tokens[tokens.length - 1];
                    if (!name.isEmpty() && !name.equals(".") && !name.equals("..") && !name.contains("->")
                            && !RedactionContext.isGenericLabel(name)) {
                        ctx.tokenFor(RedactionContext.Category.FILE, name);
                    }
                }
            }
        }
    }

    private static void discoverDevices(String text, RedactionContext ctx) {
        if (text == null) {
            return;
        }
        JsonNode root = parse(text);
        if (root == null || !root.isArray()) {
            return;
        }
        for (JsonNode device : root) {
            if (!device.isObject()) {
                continue;
            }
            registerText(device, "name", RedactionContext.Category.DEVICE, ctx);
            registerText(device, "userFriendlyName", RedactionContext.Category.DEVICE, ctx);
            registerText(device, "hostname", RedactionContext.Category.HOST, ctx);
            registerText(device, "hostName", RedactionContext.Category.HOST, ctx);
            registerText(device, "dnsName", RedactionContext.Category.HOST, ctx);
            registerText(device, "id", RedactionContext.Category.DEVID, ctx);
            registerText(device, "serial", RedactionContext.Category.SERIAL, ctx);
            registerText(device, "serialNumber", RedactionContext.Category.SERIAL, ctx);
            registerUserValues(device.get("assignedUser"), ctx);
            registerUserValues(device.get("operatingUser"), ctx);
            registerUserValues(device.get("user"), ctx);
            registerUserValues(device.get("users"), ctx);
            registerUserValues(device.get("userName"), ctx);
            registerUserValues(device.get("owner"), ctx);
        }
    }

    private static void registerUserValues(JsonNode node, RedactionContext ctx) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isTextual()) {
            String raw = node.asText().trim();
            if (!raw.isEmpty() && !FreeTextRedactor.isTokenValue(raw)
                    && !RedactionContext.isAllowedUsername(raw)
                    && IpAddressUtil.parseIpv4(raw) == null
                    && IpAddressUtil.parseIpv6(raw) == null
                    && IpAddressUtil.canonicalMac(raw) == null) {
                ctx.tokenFor(RedactionContext.Category.USER, raw);
            }
            return;
        }
        if (node.isArray()) {
            for (JsonNode element : node) {
                registerUserValues(element, ctx);
            }
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String key = field.getKey().toLowerCase(java.util.Locale.ROOT);
                if (key.equals("name") || key.equals("username") || key.equals("id")) {
                    registerUserValues(field.getValue(), ctx);
                }
            }
        }
    }

    private static void discoverLastLogins(String text, RedactionContext ctx) {
        if (text == null) {
            return;
        }
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] parts = line.trim().split("\\s+");
            if (parts.length == 0) {
                continue;
            }
            String user = parts[0];
            if (RedactionContext.isAllowedUsername(user)) {
                continue;
            }
            if (!FreeTextRedactor.isTokenValue(user)) {
                ctx.tokenFor(RedactionContext.Category.USER, user);
            }
            if (parts.length >= 3) {
                String source = parts[2];
                if (!source.startsWith(":") && !source.startsWith("-")
                        && !source.matches("(?i)(mon|tue|wed|thu|fri|sat|sun|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)")
                        && (source.contains(".") || source.contains("-"))
                        && IpAddressUtil.parseIpv4(source) == null && IpAddressUtil.parseIpv6(source) == null
                        && !FreeTextRedactor.isTokenValue(source)) {
                    ctx.tokenFor(RedactionContext.Category.HOST, source);
                }
            }
        }
    }

    private static void registerResolver(String value, RedactionContext ctx) {
        if (value == null) {
            return;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || FreeTextRedactor.isTokenValue(trimmed)
                || RedactionContext.isGenericLabel(trimmed)) {
            return;
        }
        ctx.tokenFor(RedactionContext.Category.RESOLVER, trimmed);
    }

    private static void registerText(JsonNode node, String field, RedactionContext.Category category,
                                     RedactionContext ctx) {
        JsonNode value = node.get(field);
        if (value != null && value.isTextual()) {
            String raw = value.asText().trim();
            if (!raw.isEmpty() && !FreeTextRedactor.isTokenValue(raw)) {
                if (category == RedactionContext.Category.USER && RedactionContext.isAllowedUsername(raw)) {
                    return;
                }
                ctx.tokenFor(category, raw);
            }
        }
    }

    private static void discoverDnsSettings(String text, RedactionContext ctx) {
        if (text == null) {
            return;
        }
        JsonNode root = parse(text);
        if (root == null || !root.isObject()) {
            return;
        }
        JsonNode defaultResolver = root.get("defaultResolver");
        if (defaultResolver != null && defaultResolver.isTextual()) {
            registerResolver(defaultResolver.asText(), ctx);
        }
        JsonNode resolverConfigs = root.get("resolverConfigs");
        if (resolverConfigs != null && resolverConfigs.isObject()) {
            Iterator<String> names = resolverConfigs.fieldNames();
            while (names.hasNext()) {
                registerResolver(names.next(), ctx);
            }
        }
        JsonNode nameByIp = root.get("resolverConfigNameByIp");
        if (nameByIp != null && nameByIp.isObject()) {
            Iterator<JsonNode> values = nameByIp.elements();
            while (values.hasNext()) {
                JsonNode value = values.next();
                if (value.isTextual()) {
                    registerResolver(value.asText(), ctx);
                }
            }
        }
        JsonNode records = root.get("localDnsRecords");
        if (records != null && records.isArray()) {
            for (JsonNode record : records) {
                if (record.isObject()) {
                    registerText(record, "name", RedactionContext.Category.HOST, ctx);
                }
            }
        }
        JsonNode zones = root.get("localDnsZones");
        if (zones != null && zones.isArray()) {
            for (JsonNode zone : zones) {
                if (zone.isObject()) {
                    registerText(zone, "zone", RedactionContext.Category.HOST, ctx);
                }
            }
        }
    }

    private static void discoverDnsState(String text, RedactionContext ctx) {
        if (text == null) {
            return;
        }
        JsonNode root = parse(text);
        if (root == null || !root.isObject()) {
            return;
        }
        JsonNode map = root.get("resolverByDeviceId");
        if (map != null && map.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> entries = map.fields();
            while (entries.hasNext()) {
                Map.Entry<String, JsonNode> entry = entries.next();
                if (!entry.getKey().isEmpty()) {
                    ctx.tokenFor(RedactionContext.Category.DEVID, entry.getKey());
                }
                if (entry.getValue().isTextual()) {
                    registerResolver(entry.getValue().asText(), ctx);
                }
            }
        }
    }

    private static void discoverDhcpLeases(String text, RedactionContext ctx) {
        if (text == null) {
            return;
        }
        Matcher host = CLIENT_HOSTNAME.matcher(text);
        while (host.find()) {
            String value = host.group(1).trim();
            if (!value.isEmpty() && !FreeTextRedactor.isTokenValue(value)) {
                ctx.tokenFor(RedactionContext.Category.HOST, value);
            }
        }
        Matcher uid = DHCP_UID.matcher(text);
        while (uid.find()) {
            String value = uid.group(1).trim();
            if (!value.isEmpty() && !FreeTextRedactor.isTokenValue(value)) {
                ctx.tokenFor(RedactionContext.Category.DEVID, value);
            }
        }
    }

    private static void discoverCustomLists(String text, RedactionContext ctx) {
        if (text == null) {
            return;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        String[] header = null;
        int headerIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().isEmpty()) {
                header = lines[i].split("\t", -1);
                headerIndex = i;
                break;
            }
        }
        if (header == null) {
            return;
        }
        int nameIndex = -1;
        int sourceIndex = -1;
        for (int i = 0; i < header.length; i++) {
            String column = header[i].trim();
            if ("name".equals(column)) {
                nameIndex = i;
            } else if ("source_host".equals(column)) {
                sourceIndex = i;
            }
        }
        if (nameIndex < 0 && sourceIndex < 0) {
            return;
        }
        for (int i = headerIndex + 1; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) {
                continue;
            }
            String[] parts = lines[i].split("\t", -1);
            if (nameIndex >= 0 && nameIndex < parts.length && !parts[nameIndex].isEmpty()) {
                ctx.tokenFor(RedactionContext.Category.LIST, parts[nameIndex]);
            }
            if (sourceIndex >= 0 && sourceIndex < parts.length) {
                String host = parts[sourceIndex].trim();
                if (!host.isEmpty() && !"invalid URL".equals(host)
                        && IpAddressUtil.parseIpv4(host) == null && IpAddressUtil.parseIpv6(host) == null) {
                    ctx.tokenFor(RedactionContext.Category.HOST, host);
                }
            }
        }
    }

    private static JsonNode parse(String text) {
        try {
            return JsonHttpSerializer.standard().getMapper().readTree(text);
        } catch (Exception e) {
            return null;
        }
    }
}
