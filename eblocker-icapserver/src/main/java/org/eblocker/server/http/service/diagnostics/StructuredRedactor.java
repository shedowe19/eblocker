package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Field-aware redaction of structured archive entries (JSON and the
 * custom-list diagnostics TSV) for SUPPORT. Unknown fields are dropped and
 * counted; no original value is copied into the manifest or counters.
 */
final class StructuredRedactor {
    private static final Set<String> DEVICE_NON_PII_FIELDS = new HashSet<>(Arrays.asList(
            "enabled", "paused", "isOnline", "online", "isActive", "isGateway", "isEblocker",
            "isCurrentDevice", "useAnonymizationService", "routeThroughTor", "routedThroughTor", "torStrictMode", "torstrictmode",
            "useVPNProfileID", "filterMode", "filterAdsEnabled", "filterTrackersEnabled",
            "malwareFilterEnabled", "sslEnabled", "sslRecordErrorsEnabled", "domainRecordingEnabled",
            "hasDownloadedRootCA", "iconMode", "iconPosition", "ipAddressFixed", "isVpnClient",
            "messageShowInfo", "messageShowAlert", "showPauseDialog", "showPauseDialogDoNotShowAgain",
            "showDnsFilterInfoDialog", "showBookmarkDialog", "showWelcomePage", "controlBarAutoMode",
            "mobileState", "mobilePrivateNetworkAccess", "eblockerMobileEnabled",
            "areDeviceMessagesSettingsDefault", "nameSource", "vendor", "ipv6Enabled", "isVpnClient",
            "defaultSystemUserMissing", "gateway", "eblocker"));

    private static final List<String> CUSTOM_LIST_COLUMNS = Arrays.asList(
            "id", "name", "type", "category", "format", "enabled", "update_status", "update_error",
            "source_host", "bytes", "lines", "blank_lines", "candidate_rules", "sampled_rules",
            "recognized_sampled_rules", "wildcard_only_lines", "finding", "inspection_error");

    private static final Set<String> CUSTOM_LIST_KNOWN = new HashSet<>(CUSTOM_LIST_COLUMNS);

    private StructuredRedactor() {
    }

    static final class Result {
        private final byte[] content;
        private final boolean changed;
        private final boolean parseError;

        Result(byte[] content, boolean changed) {
            this(content, changed, false);
        }

        Result(byte[] content, boolean changed, boolean parseError) {
            this.content = content;
            this.changed = changed;
            this.parseError = parseError;
        }

        byte[] getContent() {
            return content;
        }

        boolean isChanged() {
            return changed;
        }

        boolean isParseError() {
            return parseError;
        }
    }

    static final class UnparseableException extends RuntimeException {
        UnparseableException(String message) {
            super(message);
        }
    }

    private static Result parseError() {
        return new Result(null, false, true);
    }

    private static JsonNode parse(String text) {
        try {
            return JsonHttpSerializer.standard().getMapper().readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    private static final int MAX_JSON_DEPTH = 64;

    private static boolean tooDeep(JsonNode node, int depth) {
        if (node == null) {
            return false;
        }
        if (depth > MAX_JSON_DEPTH) {
            return true;
        }
        if (node.isObject()) {
            Iterator<JsonNode> elements = node.elements();
            while (elements.hasNext()) {
                if (tooDeep(elements.next(), depth + 1)) {
                    return true;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode element : node) {
                if (tooDeep(element, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static byte[] serialize(JsonNode node) {
        return JsonHttpSerializer.standard().serialize(node);
    }

    static Result redactDevices(byte[] content, RedactionContext ctx) {
        String text = FreeTextRedactor.decode(content);
        JsonNode root = parse(text);
        if (root == null || !root.isArray() || tooDeep(root, 0)) {
            return parseError();
        }
        for (JsonNode device : root) {
            if (!device.isObject()) {
                return parseError();
            }
        }
        ArrayNode output = JsonNodeFactory.instance.arrayNode();
        for (JsonNode device : root) {
            ObjectNode sanitized = JsonNodeFactory.instance.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = device.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                sanitizeDeviceField(field.getKey(), field.getValue(), sanitized, ctx);
            }
            output.add(sanitized);
        }
        return new Result(serialize(output), true);
    }

    private static void sanitizeDeviceField(String name, JsonNode value, ObjectNode out, RedactionContext ctx) {
        String lower = name.toLowerCase(Locale.ROOT);
        switch (lower) {
            case "id":
                putRedactedString(out, name, value, RedactionContext.Category.DEVID, ctx, false);
                return;
            case "name":
            case "userfriendlyname":
                putRedactedString(out, name, value, RedactionContext.Category.DEVICE, ctx, false);
                return;
            case "hostname":
            case "dnsname":
                putRedactedString(out, name, value, RedactionContext.Category.HOST, ctx, true);
                return;
            case "hardwareaddress":
            case "mac":
            case "macaddress":
            case "hwaddress":
                putMacString(out, name, value, ctx, false);
                return;
            case "bssid":
                putMacString(out, name, value, ctx, true);
                return;
            case "ipaddresses":
            case "ipaddress":
            case "ipv4":
            case "ipv4addresses":
            case "ipv6":
            case "ipv6addresses":
            case "addresses":
            case "staticipaddress":
            case "staticipv6address":
            case "lastseenip":
                putIpValue(out, name, value, ctx);
                return;
            case "assigneduser":
            case "operatinguser":
            case "defaultsystemuser":
            case "user":
            case "users":
            case "username":
            case "owner":
                putUserValue(out, name, value, ctx);
                return;
            case "serial":
            case "serialnumber":
            case "deviceserial":
                putRedactedString(out, name, value, RedactionContext.Category.SERIAL, ctx, false);
                return;
            case "vendor":
                if (value.isTextual()) {
                    out.put(name, value.asText());
                } else if (value.isNull()) {
                    out.putNull(name);
                } else {
                    ctx.countFieldsDropped(1);
                }
                return;
            default:
                if (DEVICE_NON_PII_FIELDS.contains(lower) && (value.isBoolean() || value.isNumber() || value.isTextual())) {
                    if (value.isTextual()) {
                        String v = value.asText();
                        if (v.length() <= 64 && v.matches("[A-Za-z0-9_.:+-]+")) {
                            out.put(name, v);
                        } else {
                            ctx.countFieldsDropped(1);
                        }
                    } else {
                        out.set(name, value);
                    }
                } else if (value.isNull() && DEVICE_NON_PII_FIELDS.contains(lower)) {
                    out.putNull(name);
                } else {
                    ctx.countFieldsDropped(1);
                }
        }
    }

    private static void putRedactedString(ObjectNode out, String name, JsonNode value,
                                          RedactionContext.Category category, RedactionContext ctx,
                                          boolean hostTyped) {
        if (value == null || value.isNull()) {
            out.putNull(name);
            return;
        }
        if (!value.isTextual()) {
            if (value.isNumber()) {
                String token = ctx.tokenFor(category, "#" + category.name() + ":" + value.asText());
                ctx.count(category, 1);
                out.put(name, token);
            } else {
                ctx.countFieldsDropped(1);
            }
            return;
        }
        String raw = value.asText();
        if (raw.isEmpty()) {
            out.put(name, raw);
            return;
        }
        if (hostTyped) {
            String token = typedIpOrHost(raw, ctx, true);
            out.put(name, token);
            return;
        }
        String token = ctx.tokenFor(category, raw);
        ctx.count(category, 1);
        out.put(name, token);
    }

    private static void putMacString(ObjectNode out, String name, JsonNode value, RedactionContext ctx, boolean bssid) {
        if (value == null || value.isNull()) {
            out.putNull(name);
            return;
        }
        if (!value.isTextual()) {
            ctx.countFieldsDropped(1);
            return;
        }
        String raw = value.asText();
        if (raw.isEmpty()) {
            out.put(name, raw);
            return;
        }
        String token = ctx.macToken(raw, bssid);
        out.put(name, token);
    }

    private static void putIpValue(ObjectNode out, String name, JsonNode value, RedactionContext ctx) {
        if (value == null || value.isNull()) {
            out.putNull(name);
            return;
        }
        if (value.isTextual()) {
            String raw = value.asText().trim();
            if (raw.isEmpty()) {
                out.put(name, value.asText());
                return;
            }
            out.put(name, typedIpOrHost(raw, ctx, true));
            return;
        }
        if (value.isArray()) {
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            for (JsonNode element : value) {
                if (element == null || element.isNull()) {
                    array.addNull();
                } else if (element.isTextual()) {
                    String raw = element.asText().trim();
                    array.add(raw.isEmpty() ? element.asText() : typedIpOrHost(raw, ctx, true));
                } else if (element.isObject()) {
                    ObjectNode object = JsonNodeFactory.instance.objectNode();
                    Iterator<Map.Entry<String, JsonNode>> fields = element.fields();
                    while (fields.hasNext()) {
                        Map.Entry<String, JsonNode> field = fields.next();
                        String fieldLower = field.getKey().toLowerCase(Locale.ROOT);
                        if (fieldLower.contains("address") || fieldLower.equals("ip")) {
                            putIpValue(object, field.getKey(), field.getValue(), ctx);
                        } else if (fieldLower.equals("interface") || fieldLower.equals("prefixlength")
                                || fieldLower.equals("prefix_length") || fieldLower.equals("type")) {
                            if (field.getValue().isTextual() || field.getValue().isNumber()) {
                                object.set(field.getKey(), field.getValue());
                            } else {
                                ctx.countFieldsDropped(1);
                            }
                        } else {
                            ctx.countFieldsDropped(1);
                        }
                    }
                    array.add(object);
                } else {
                    ctx.countFieldsDropped(1);
                }
            }
            out.set(name, array);
            return;
        }
        if (value.isObject()) {
            ObjectNode object = JsonNodeFactory.instance.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String fieldLower = field.getKey().toLowerCase(Locale.ROOT);
                if (fieldLower.contains("address") || fieldLower.equals("ip")) {
                    putIpValue(object, field.getKey(), field.getValue(), ctx);
                } else {
                    ctx.countFieldsDropped(1);
                }
            }
            out.set(name, object);
            return;
        }
        ctx.countFieldsDropped(1);
    }

    private static void putUserValue(ObjectNode out, String name, JsonNode value, RedactionContext ctx) {
        if (value == null || value.isNull()) {
            out.putNull(name);
            return;
        }
        if (value.isArray()) {
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            for (JsonNode element : value) {
                if (element == null || element.isNull()) {
                    array.addNull();
                } else if (element.isTextual() || element.isNumber()) {
                    String raw = element.asText().trim();
                    if (element.isTextual() && IpAddressUtil.parseIpv4(raw) != null) {
                        array.add(ctx.addressToken(raw, false, null));
                    } else if (element.isTextual() && raw.contains(":") && IpAddressUtil.parseIpv6(raw) != null) {
                        array.add(ctx.addressToken(raw, true, null));
                    } else if (element.isTextual() && IpAddressUtil.canonicalMac(raw) != null) {
                        array.add(ctx.macToken(raw, false));
                    } else {
                        String tokenValue = element.isNumber() || raw.matches("\\d+")
                                ? "#USER:" + raw : element.asText();
                        String token = ctx.tokenFor(RedactionContext.Category.USER, tokenValue);
                        ctx.count(RedactionContext.Category.USER, 1);
                        array.add(token);
                    }
                } else if (element.isObject()) {
                    ObjectNode object = JsonNodeFactory.instance.objectNode();
                    Iterator<Map.Entry<String, JsonNode>> fields = element.fields();
                    while (fields.hasNext()) {
                        Map.Entry<String, JsonNode> field = fields.next();
                        String key = field.getKey().toLowerCase(Locale.ROOT);
                        if (key.equals("name") || key.equals("username") || key.equals("id")) {
                            if (field.getValue().isTextual() || field.getValue().isNumber()) {
                                String raw = field.getValue().asText().trim();
                                String tokenValue = field.getValue().isNumber() || raw.matches("\\d+")
                                        ? "#USER:" + raw : field.getValue().asText();
                                String token = ctx.tokenFor(RedactionContext.Category.USER, tokenValue);
                                ctx.count(RedactionContext.Category.USER, 1);
                                object.put(field.getKey(), token);
                            } else {
                                ctx.countFieldsDropped(1);
                            }
                        } else {
                            ctx.countFieldsDropped(1);
                        }
                    }
                    array.add(object);
                } else {
                    ctx.countFieldsDropped(1);
                }
            }
            out.set(name, array);
            return;
        }
        if (value.isTextual() || value.isNumber()) {
            String raw = value.asText().trim();
            if (value.isTextual()) {
                if (IpAddressUtil.parseIpv4(raw) != null) {
                    out.put(name, ctx.addressToken(raw, false, null));
                    return;
                }
                if (raw.contains(":") && IpAddressUtil.parseIpv6(raw) != null) {
                    out.put(name, ctx.addressToken(raw, true, null));
                    return;
                }
                if (IpAddressUtil.canonicalMac(raw) != null) {
                    out.put(name, ctx.macToken(raw, false));
                    return;
                }
            }
            String tokenValue = value.isNumber() || raw.matches("\\d+")
                    ? "#USER:" + raw : value.asText();
            String token = ctx.tokenFor(RedactionContext.Category.USER, tokenValue);
            ctx.count(RedactionContext.Category.USER, 1);
            out.put(name, token);
            return;
        }
        if (value.isBoolean()) {
            // e.g. legacy flags disguised as user fields: drop instead of leaking semantics
            ctx.countFieldsDropped(1);
            return;
        }
        ctx.countFieldsDropped(1);
    }

    static String typedIpOrHost(String raw, RedactionContext ctx, boolean countHost) {
        String trimmed = raw.trim();
        Integer prefix = null;
        String addressPart = trimmed;
        String prefixPart = null;
        int slash = trimmed.indexOf('/');
        if (slash > 0 && slash < trimmed.length() - 1) {
            String digits = trimmed.substring(slash + 1);
            if (digits.matches("\\d{1,3}")) {
                int parsedPrefix = Integer.parseInt(digits);
                if (parsedPrefix >= 0 && parsedPrefix <= 128) {
                    prefix = parsedPrefix;
                    addressPart = trimmed.substring(0, slash);
                    prefixPart = digits;
                }
            }
        }
        byte[] v4 = IpAddressUtil.parseIpv4(addressPart);
        if (v4 != null) {
            String canonical = IpAddressUtil.canonicalIpv4(v4);
            if (IpAddressUtil.isIpv4Literal(canonical)) {
                return trimmed;
            }
            if (prefix != null && prefix > 32) {
                prefix = null;
                prefixPart = null;
            }
            return ctx.addressToken(addressPart, false, prefix);
        }
        if (addressPart.contains(":")) {
            String noZone = addressPart;
            int zone = noZone.indexOf('%');
            String core = zone >= 0 ? noZone.substring(0, zone) : noZone;
            byte[] v6 = IpAddressUtil.parseIpv6(core);
            if (v6 != null) {
                String canonical = IpAddressUtil.canonicalIpv6(v6);
                if (IpAddressUtil.isIpv6Literal(canonical)) {
                    return trimmed;
                }
                return ctx.addressToken(core, true, prefix);
            }
        }
        if (prefixPart != null) {
            // A trailing /digits on a non-IP value is not a CIDR; fall through to host handling.
            trimmed = raw.trim();
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("tcp://")
                || trimmed.startsWith("udp://") || trimmed.contains("://")) {
            String token = ctx.urlToken(trimmed);
            ctx.count(RedactionContext.Category.URL, 1);
            return token;
        }
        String token = ctx.tokenFor(RedactionContext.Category.HOST, raw);
        if (countHost) {
            ctx.count(RedactionContext.Category.HOST, 1);
        }
        return token;
    }

    static Result redactDnsSettings(byte[] content, RedactionContext ctx) {
        String text = FreeTextRedactor.decode(content);
        JsonNode root = parse(text);
        if (root == null || !root.isObject() || tooDeep(root, 0)) {
            return parseError();
        }
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            JsonNode value = field.getValue();
            switch (name) {
                case "defaultResolver":
                    if (value.isTextual() && !value.asText().isEmpty()) {
                        String token = ctx.tokenFor(RedactionContext.Category.RESOLVER, value.asText());
                        ctx.count(RedactionContext.Category.RESOLVER, 1);
                        output.put(name, token);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "secureDns":
                    if (value.isObject()) {
                        output.set(name, redactSecureDns((ObjectNode) value, ctx));
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "resolverConfigs":
                    if (value.isObject()) {
                        ObjectNode resolvers = JsonNodeFactory.instance.objectNode();
                        Iterator<Map.Entry<String, JsonNode>> entries = value.fields();
                        while (entries.hasNext()) {
                            Map.Entry<String, JsonNode> entry = entries.next();
                            String keyToken = ctx.tokenFor(RedactionContext.Category.RESOLVER, entry.getKey());
                            ctx.count(RedactionContext.Category.RESOLVER, 1);
                            if (entry.getValue().isObject()) {
                                resolvers.set(keyToken, redactResolverConfig((ObjectNode) entry.getValue(), ctx));
                            } else {
                                ctx.countFieldsDropped(1);
                                resolvers.putNull(keyToken);
                            }
                        }
                        output.set(name, resolvers);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "resolverConfigNameByIp":
                    if (value.isObject()) {
                        ObjectNode map = JsonNodeFactory.instance.objectNode();
                        Iterator<Map.Entry<String, JsonNode>> entries = value.fields();
                        while (entries.hasNext()) {
                            Map.Entry<String, JsonNode> entry = entries.next();
                            String key = typedIpOrHost(entry.getKey(), ctx, true);
                            if (entry.getValue().isTextual() && !entry.getValue().asText().isEmpty()) {
                                String valToken = ctx.tokenFor(RedactionContext.Category.RESOLVER, entry.getValue().asText());
                                ctx.count(RedactionContext.Category.RESOLVER, 1);
                                map.put(key, valToken);
                            } else {
                                ctx.countFieldsDropped(1);
                                map.put(key, JsonNodeFactory.instance.nullNode());
                            }
                        }
                        output.set(name, map);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "localDnsRecords":
                    if (value.isArray()) {
                        ArrayNode records = JsonNodeFactory.instance.arrayNode();
                        for (JsonNode record : value) {
                            if (!record.isObject()) {
                                ctx.countFieldsDropped(1);
                                continue;
                            }
                            records.add(redactLocalRecord((ObjectNode) record, ctx));
                        }
                        output.set(name, records);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "localDnsZones":
                    if (value.isArray()) {
                        ArrayNode zones = JsonNodeFactory.instance.arrayNode();
                        for (JsonNode zone : value) {
                            if (!zone.isObject()) {
                                ctx.countFieldsDropped(1);
                                continue;
                            }
                            zones.add(redactLocalZone((ObjectNode) zone, ctx));
                        }
                        output.set(name, zones);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "filteredPeers":
                case "filteredPeersDefaultAllow":
                    if (value.isArray()) {
                        ArrayNode peers = JsonNodeFactory.instance.arrayNode();
                        for (JsonNode peer : value) {
                            if (peer.isTextual()) {
                                peers.add(peerToken(peer.asText(), ctx));
                            } else if (peer.isNull()) {
                                peers.addNull();
                            } else {
                                ctx.countFieldsDropped(1);
                            }
                        }
                        output.set(name, peers);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "accessDeniedIp":
                case "vpnSubnetIp":
                    if (value.isTextual() && !value.asText().isEmpty()) {
                        output.put(name, typedIpOrHost(value.asText(), ctx, true));
                    } else if (value.isNull() || (value.isTextual() && value.asText().isEmpty())) {
                        output.set(name, value);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "vpnSubnetNetmask":
                    if (value.isTextual() || value.isNull()) {
                        output.set(name, value);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                default:
                    ctx.countFieldsDropped(1);
            }
        }
        return new Result(serialize(output), true);
    }

    private static ObjectNode redactSecureDns(ObjectNode secureDns, RedactionContext ctx) {
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = secureDns.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            JsonNode value = field.getValue();
            switch (name) {
                case "provider":
                    if (value.isNull()) {
                        output.putNull(name);
                    } else if (value.isTextual() && !value.asText().isEmpty()) {
                        String token = ctx.tokenFor(RedactionContext.Category.HOST, value.asText());
                        ctx.count(RedactionContext.Category.HOST, 1);
                        output.put(name, token);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "transport":
                case "plainMode":
                case "dotMode":
                case "dohMode":
                    if (value.isTextual() && value.asText().length() <= 64
                            && value.asText().matches("[A-Za-z0-9_.:+-]+")) {
                        output.set(name, value);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "validateDnssec":
                    if (value.isBoolean()) {
                        output.set(name, value);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "plainServers":
                case "dotServers":
                case "dohServers":
                    if (value.isArray()) {
                        ArrayNode servers = JsonNodeFactory.instance.arrayNode();
                        for (JsonNode server : value) {
                            if (server.isTextual() && !server.asText().isEmpty()) {
                                servers.add(typedIpOrHost(server.asText(), ctx, true));
                            } else {
                                ctx.countFieldsDropped(1);
                            }
                        }
                        output.set(name, servers);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                default:
                    ctx.countFieldsDropped(1);
            }
        }
        return output;
    }

    private static ObjectNode redactResolverConfig(ObjectNode config, RedactionContext ctx) {
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = config.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            JsonNode value = field.getValue();
            if ("nameServers".equals(name) && value.isArray()) {
                ArrayNode servers = JsonNodeFactory.instance.arrayNode();
                for (JsonNode server : value) {
                    if (!server.isObject()) {
                        ctx.countFieldsDropped(1);
                        continue;
                    }
                    ObjectNode outServer = JsonNodeFactory.instance.objectNode();
                    Iterator<Map.Entry<String, JsonNode>> serverFields = server.fields();
                    while (serverFields.hasNext()) {
                        Map.Entry<String, JsonNode> serverField = serverFields.next();
                        String key = serverField.getKey();
                        JsonNode val = serverField.getValue();
                        if ("address".equals(key)) {
                            putIpValue(outServer, key, val, ctx);
                        } else if (("protocol".equals(key) || "port".equals(key))
                                && (val.isTextual() || val.isNumber())) {
                            if (val.isTextual() && !val.asText().matches("[A-Za-z0-9_-]{1,16}")) {
                                ctx.countFieldsDropped(1);
                            } else {
                                outServer.set(key, val);
                            }
                        } else {
                            ctx.countFieldsDropped(1);
                        }
                    }
                    servers.add(outServer);
                }
                output.set(name, servers);
            } else if ("options".equals(name) && value.isObject()) {
                ObjectNode options = JsonNodeFactory.instance.objectNode();
                Iterator<Map.Entry<String, JsonNode>> optionFields = value.fields();
                while (optionFields.hasNext()) {
                    Map.Entry<String, JsonNode> option = optionFields.next();
                    String key = option.getKey();
                    JsonNode val = option.getValue();
                    if ("bind_host".equals(key) && val.isTextual() && !val.asText().isEmpty()) {
                        options.put(key, typedIpOrHost(val.asText(), ctx, true));
                    } else if ("order".equals(key) && (val.isTextual() || val.isNumber())) {
                        if (val.isTextual() && !val.asText().matches("[A-Za-z0-9_, -]{1,32}")) {
                            ctx.countFieldsDropped(1);
                        } else {
                            options.set(key, val);
                        }
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                }
                output.set(name, options);
            } else if (value.isNull() && ("nameServers".equals(name) || "options".equals(name))) {
                output.putNull(name);
            } else {
                ctx.countFieldsDropped(1);
            }
        }
        return output;
    }

    private static ObjectNode redactLocalRecord(ObjectNode record, RedactionContext ctx) {
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = record.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            JsonNode value = field.getValue();
            switch (name) {
                case "builtin":
                case "hidden":
                case "enabled":
                    if (value.isBoolean()) {
                        output.set(name, value);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "name":
                    putRedactedString(output, name, value, RedactionContext.Category.HOST, ctx, false);
                    break;
                case "ipAddress":
                case "ip6Address":
                case "vpnIpAddress":
                case "vpnIp6Address":
                    putIpValue(output, name, value, ctx);
                    break;
                default:
                    ctx.countFieldsDropped(1);
            }
        }
        return output;
    }

    private static ObjectNode redactLocalZone(ObjectNode zone, RedactionContext ctx) {
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = zone.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            JsonNode value = field.getValue();
            switch (name) {
                case "enabled":
                case "allowTor":
                case "allowVpn":
                    if (value.isBoolean()) {
                        output.set(name, value);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "port":
                    if (value.isNumber()) {
                        output.set(name, value);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "zone":
                    putRedactedString(output, name, value, RedactionContext.Category.HOST, ctx, false);
                    break;
                case "targetAddress":
                    if (value.isNull()) {
                        output.putNull(name);
                    } else if (value.isTextual() && !value.asText().isEmpty()) {
                        output.put(name, typedIpOrHost(value.asText(), ctx, true));
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "description":
                    if (value.isNull()) {
                        output.putNull(name);
                    } else if (value.isTextual()) {
                        String raw = value.asText();
                        if (raw.isEmpty()) {
                            output.put(name, raw);
                        } else {
                            String token = ctx.tokenFor(RedactionContext.Category.HOST, raw);
                            ctx.count(RedactionContext.Category.HOST, 1);
                            output.put(name, token);
                        }
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                case "interfaceName":
                    if (value.isTextual() && value.asText().length() <= 32
                            && value.asText().matches("[A-Za-z0-9_.:@-]+")) {
                        output.set(name, value);
                    } else if (value.isNull()) {
                        output.putNull(name);
                    } else {
                        ctx.countFieldsDropped(1);
                    }
                    break;
                default:
                    ctx.countFieldsDropped(1);
            }
        }
        return output;
    }

    private static String peerToken(String raw, RedactionContext ctx) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return raw;
        }
        if (IpAddressUtil.canonicalMac(trimmed) != null) {
            return ctx.macToken(trimmed, false);
        }
        if (IpAddressUtil.parseIpv4(trimmed) != null) {
            return ctx.addressToken(trimmed, false, null);
        }
        if (trimmed.contains(":") && IpAddressUtil.parseIpv6(trimmed) != null) {
            return ctx.addressToken(trimmed, true, null);
        }
        if (trimmed.startsWith("device:")) {
            String token = ctx.tokenFor(RedactionContext.Category.DEVID, trimmed);
            ctx.count(RedactionContext.Category.DEVID, 1);
            return token;
        }
        String token = ctx.tokenFor(RedactionContext.Category.HOST, trimmed);
        ctx.count(RedactionContext.Category.HOST, 1);
        return token;
    }

    static Result redactDnsState(byte[] content, RedactionContext ctx) {
        String text = FreeTextRedactor.decode(content);
        JsonNode root = parse(text);
        if (root == null || !root.isObject() || tooDeep(root, 0)) {
            return parseError();
        }
        ObjectNode output = JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            JsonNode value = field.getValue();
            if ("enabled".equals(name) && value.isBoolean()) {
                output.set(name, value);
            } else if ("resolverByDeviceId".equals(name) && value.isObject()) {
                ObjectNode map = JsonNodeFactory.instance.objectNode();
                Iterator<Map.Entry<String, JsonNode>> entries = value.fields();
                while (entries.hasNext()) {
                    Map.Entry<String, JsonNode> entry = entries.next();
                    String keyToken = ctx.tokenFor(RedactionContext.Category.DEVID, entry.getKey());
                    ctx.count(RedactionContext.Category.DEVID, 1);
                    if (entry.getValue().isTextual() && !entry.getValue().asText().isEmpty()) {
                        String valToken = ctx.tokenFor(RedactionContext.Category.RESOLVER, entry.getValue().asText());
                        ctx.count(RedactionContext.Category.RESOLVER, 1);
                        map.put(keyToken, valToken);
                    } else {
                        ctx.countFieldsDropped(1);
                        map.put(keyToken, JsonNodeFactory.instance.nullNode());
                    }
                }
                output.set(name, map);
            } else if (value.isNull() && "resolverByDeviceId".equals(name)) {
                output.putNull(name);
            } else {
                ctx.countFieldsDropped(1);
            }
        }
        return new Result(serialize(output), true);
    }

    static Result redactTasks(byte[] content, RedactionContext ctx) {
        String text = FreeTextRedactor.decode(content);
        JsonNode root = parse(text);
        if (root == null || !(root.isObject() || root.isArray()) || tooDeep(root, 0)) {
            return parseError();
        }
        RedactionContext.CounterState before = ctx.saveCounters();
        try {
            FreeTextRedactor freeText = new FreeTextRedactor(ctx);
            JsonNode sanitized = sanitizeTaskNode(root, ctx, freeText, true, 0);
            return new Result(serialize(sanitized), true);
        } catch (RuntimeException e) {
            ctx.restoreCounters(before);
            return parseError();
        }
    }

    private static final int MAX_TASK_JSON_DEPTH = 64;

    private static JsonNode sanitizeTaskNode(JsonNode node, RedactionContext ctx, FreeTextRedactor freeText,
                                             boolean topLevel, int depth) {
        if (depth > MAX_TASK_JSON_DEPTH) {
            throw new UnparseableException("Task JSON nesting too deep");
        }
        if (node.isObject()) {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String key = field.getKey();
                String outKey = key;
                if (topLevel) {
                    String token = ctx.tokenFor(RedactionContext.Category.HOST, key);
                    ctx.count(RedactionContext.Category.HOST, 1);
                    outKey = token;
                }
                JsonNode value = field.getValue();
                if (value.isTextual()) {
                    out.put(outKey, freeText.redact(value.asText()));
                } else if (value.isObject() || value.isArray()) {
                    out.set(outKey, sanitizeTaskNode(value, ctx, freeText, false, depth + 1));
                } else {
                    out.set(outKey, value);
                }
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            for (JsonNode element : node) {
                if (element.isTextual()) {
                    out.add(freeText.redact(element.asText()));
                } else if (element.isObject() || element.isArray()) {
                    out.add(sanitizeTaskNode(element, ctx, freeText, false, depth + 1));
                } else {
                    out.add(element);
                }
            }
            return out;
        }
        if (node.isTextual()) {
            return JsonNodeFactory.instance.textNode(freeText.redact(node.asText()));
        }
        return node;
    }

    static Result redactCustomLists(byte[] content, RedactionContext ctx) {
        String text = FreeTextRedactor.decode(content);
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        boolean trailingNewline = normalized.endsWith("\n");
        String[] lines = normalized.split("\n", -1);
        int headerIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().isEmpty()) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0) {
            return parseError();
        }
        String[] header = lines[headerIndex].split("\t", -1);
        if (header.length < 2) {
            return parseError();
        }
        List<Integer> keepIndices = new ArrayList<>();
        List<String> keptColumns = new ArrayList<>();
        for (int i = 0; i < header.length; i++) {
            String column = header[i].trim();
            if (CUSTOM_LIST_KNOWN.contains(column)) {
                keepIndices.add(i);
                keptColumns.add(column);
            } else if (column.isEmpty()) {
                return parseError();
            }
        }
        if (keptColumns.size() < 2 || (!keptColumns.contains("name") && !keptColumns.contains("finding")
                && !keptColumns.contains("id"))) {
            return parseError();
        }
        for (int i = headerIndex + 1; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) {
                continue;
            }
            if (lines[i].split("\t", -1).length != header.length) {
                return parseError();
            }
        }
        for (int i = 0; i < header.length; i++) {
            if (!CUSTOM_LIST_KNOWN.contains(header[i].trim())) {
                ctx.countFieldsDropped(1);
            }
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < headerIndex; i++) {
            builder.append(lines[i]).append('\n');
        }
        builder.append(String.join("\t", keptColumns)).append('\n');
        FreeTextRedactor freeText = new FreeTextRedactor(ctx);
        for (int i = headerIndex + 1; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) {
                if (i < lines.length - 1) {
                    builder.append('\n');
                }
                continue;
            }
            String[] parts = lines[i].split("\t", -1);
            for (int c = 0; c < keepIndices.size(); c++) {
                if (c > 0) {
                    builder.append('\t');
                }
                String column = keptColumns.get(c);
                int sourceIndex = keepIndices.get(c);
                String value = sourceIndex < parts.length ? parts[sourceIndex] : "";
                builder.append(redactCustomListValue(column, value, ctx, freeText));
            }
            builder.append('\n');
        }
        String resultText = builder.toString();
        if (!trailingNewline && resultText.endsWith("\n")) {
            resultText = resultText.substring(0, resultText.length() - 1);
        }
        return new Result(resultText.getBytes(StandardCharsets.UTF_8), true);
    }

    private static String redactCustomListValue(String column, String value, RedactionContext ctx,
                                                FreeTextRedactor freeText) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        switch (column) {
            case "name": {
                String token = ctx.tokenFor(RedactionContext.Category.LIST, value);
                ctx.count(RedactionContext.Category.LIST, 1);
                return token;
            }
            case "source_host": {
                if ("invalid URL".equals(value)) {
                    return value;
                }
                String trimmed = value.trim();
                if (IpAddressUtil.parseIpv4(trimmed) != null) {
                    return ctx.addressToken(trimmed, false, null);
                }
                if (trimmed.contains(":") && IpAddressUtil.parseIpv6(trimmed) != null) {
                    return ctx.addressToken(trimmed, true, null);
                }
                String token = ctx.tokenFor(RedactionContext.Category.HOST, value);
                ctx.count(RedactionContext.Category.HOST, 1);
                return token;
            }
            case "update_error":
            case "inspection_error":
                return freeText.redact(value);
            default:
                return value;
        }
    }

}
