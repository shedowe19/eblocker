package org.eblocker.server.http.service.diagnostics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Per-report redaction registry. Holds the (category, canonical value) ->
 * pseudonym token mapping, the subnet grouping for IP addresses (Q4) and the
 * redaction counters. Tokens are deterministic in first-appearance order. The
 * registry lives in memory only for the duration of a job and is never written
 * to the archive, manifest, README or logs.
 */
final class RedactionContext {
    enum Category {
        URL("url", "url"),
        IPV6("ip6", "ipv6"),
        IPV4("ip", "ipv4"),
        MAC("mac", "mac"),
        BSSID("bssid", "bssid"),
        EMAIL("email", "email"),
        HOST("host", "host"),
        DEVICE("device", "device"),
        USER("user", "user"),
        SSID("ssid", "ssid"),
        SERIAL("serial", "serial"),
        DEVID("devid", "devid"),
        CLIENT("client", "client"),
        GATEWAY("gw", "gateway"),
        DNS("dns", "dns"),
        RESOLVER("resolver", "resolver"),
        LIST("list", "list"),
        FILE("file", "file");

        private final String tokenPrefix;
        private final String counterKey;

        Category(String tokenPrefix, String counterKey) {
            this.tokenPrefix = tokenPrefix;
            this.counterKey = counterKey;
        }

        String getTokenPrefix() {
            return tokenPrefix;
        }

        String getCounterKey() {
            return counterKey;
        }

        boolean reusesIdentity() {
            return this == DEVICE || this == HOST || this == USER || this == EMAIL || this == SSID;
        }
    }

    static final List<String> COUNTER_KEYS = Collections.unmodifiableList(Arrays.asList(
            "url", "ipv6", "ipv4", "net", "mac", "bssid", "email", "host", "device", "user", "ssid",
            "serial", "devid", "client", "gateway", "dns", "resolver", "list", "file",
            "fields_dropped", "secrets"));

    static final String COUNTER_FIELDS_DROPPED = "fields_dropped";
    static final String COUNTER_SECRETS = "secrets";

    private static final Set<String> GENERIC_VALUES = new HashSet<>(Arrays.asList(
            "default", "local", "localhost", "auto", "none", "unknown", "other", "invalid",
            "null", "true", "false", "public", "system", "private", "guest", "admin",
            "root", "reboot", "shutdown", "wtmp", "runlevel", "daemon", "sync", "nobody", "login"));

    private static final Set<String> USER_LITERAL_ALLOWLIST = new HashSet<>(Arrays.asList(
            "root", "reboot", "shutdown", "wtmp", "runlevel", "daemon", "sync", "nobody", "login", "system"));

    static final class KnownValue {
        private final Category category;
        private final String raw;
        private final String canonical;
        private final String token;
        private final boolean replaceInText;
        private final boolean verify;

        private KnownValue(Category category, String raw, String canonical, String token,
                           boolean replaceInText, boolean verify) {
            this.category = category;
            this.raw = raw;
            this.canonical = canonical;
            this.token = token;
            this.replaceInText = replaceInText;
            this.verify = verify;
        }

        Category getCategory() {
            return category;
        }

        String getRaw() {
            return raw;
        }

        String getCanonical() {
            return canonical;
        }

        String getToken() {
            return token;
        }

        boolean isReplaceInText() {
            return replaceInText;
        }

        boolean isVerify() {
            return verify;
        }
    }

    private final Map<String, String> tokenByKey = new HashMap<>();
    private final Map<String, String> identityTokens = new HashMap<>();
    private final Map<String, KnownValue> knownByCanonical = new LinkedHashMap<>();
    private final Map<String, String> macTokens = new HashMap<>();
    private final Map<String, String> roleTokens = new HashMap<>();
    private final Map<String, Category> roleCategories = new HashMap<>();
    private final Map<String, String> addressTokens = new HashMap<>();
    private final Map<String, String> subnetTokens = new HashMap<>();
    private final Map<String, Integer> nextHostIndexBySubnet = new HashMap<>();
    private final Map<String, Integer> prefixCounters = new HashMap<>();
    private final EnumMap<Category, Integer> counts = new EnumMap<>(Category.class);
    private final Map<String, Integer> extraCounts = new LinkedHashMap<>();
    private List<KnownValue> sortedReplacements;
    private int netCounter;

    RedactionContext() {
        for (Category category : Category.values()) {
            counts.put(category, 0);
        }
        extraCounts.put("net", 0);
        extraCounts.put(COUNTER_FIELDS_DROPPED, 0);
        extraCounts.put(COUNTER_SECRETS, 0);
    }

    private static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return Normalizer.normalize(raw.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    static boolean isAllowedUsername(String value) {
        return value == null || USER_LITERAL_ALLOWLIST.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isGeneric(String canonical) {
        return canonical.length() < 2 || GENERIC_VALUES.contains(canonical);
    }

    private String nextToken(String prefix) {
        int index = prefixCounters.merge(prefix, 1, Integer::sum);
        return prefix + "-" + index;
    }

    void count(Category category, int amount) {
        if (amount > 0) {
            counts.merge(category, amount, Integer::sum);
        }
    }

    void countFieldsDropped(int amount) {
        if (amount > 0) {
            extraCounts.merge(COUNTER_FIELDS_DROPPED, amount, Integer::sum);
        }
    }

    void addSecrets(int amount) {
        if (amount > 0) {
            extraCounts.merge(COUNTER_SECRETS, amount, Integer::sum);
        }
    }

    int getSecrets() {
        return extraCounts.getOrDefault(COUNTER_SECRETS, 0);
    }

    void addCounts(Map<String, Integer> target) {
        Map<String, Integer> snapshot = counterSnapshot();
        for (Map.Entry<String, Integer> entry : snapshot.entrySet()) {
            if (entry.getValue() > 0) {
                target.merge(entry.getKey(), entry.getValue(), Integer::sum);
            }
        }
    }

    Map<String, Integer> counterSnapshot() {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String key : COUNTER_KEYS) {
            result.put(key, 0);
        }
        for (Category category : Category.values()) {
            result.put(category.getCounterKey(), counts.getOrDefault(category, 0));
        }
        for (Map.Entry<String, Integer> entry : extraCounts.entrySet()) {
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    static final class CounterState {
        private final EnumMap<Category, Integer> counts;
        private final Map<String, Integer> extraCounts;
        private final Map<String, Integer> snapshot;

        private CounterState(EnumMap<Category, Integer> counts, Map<String, Integer> extraCounts,
                             Map<String, Integer> snapshot) {
            this.counts = counts;
            this.extraCounts = extraCounts;
            this.snapshot = snapshot;
        }

        Map<String, Integer> snapshot() {
            return snapshot;
        }
    }

    CounterState saveCounters() {
        return new CounterState(new EnumMap<>(counts), new LinkedHashMap<>(extraCounts), counterSnapshot());
    }

    void restoreCounters(CounterState state) {
        if (state == null) {
            return;
        }
        counts.clear();
        counts.putAll(state.counts);
        extraCounts.clear();
        extraCounts.putAll(state.extraCounts);
    }

    Map<String, Integer> nonzeroCounters() {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : counterSnapshot().entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                result.put(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    String tokenFor(Category category, String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty()) {
            return raw;
        }
        String canonical = trimmed.toLowerCase(Locale.ROOT);
        String token;
        if (category.reusesIdentity()) {
            token = identityTokens.get(canonical);
            if (token == null) {
                token = nextToken(category.getTokenPrefix());
                identityTokens.put(canonical, token);
            }
        } else {
            String key = category.name() + "|" + canonical;
            token = tokenByKey.get(key);
            if (token == null) {
                token = nextToken(category.getTokenPrefix());
                tokenByKey.put(key, token);
            }
        }
        tokenByKey.putIfAbsent(category.name() + "|" + canonical, token);
        registerKnown(category, trimmed, canonical, token);
        return token;
    }

    /**
     * Returns a token for a value already known in another identity category
     * (for example a registered e-mail used as registration user), or null.
     */
    String existingIdentityToken(String raw) {
        String canonical = normalize(raw);
        return identityTokens.get(canonical);
    }

    void registerKnownValue(Category category, String raw) {
        if (raw == null) {
            return;
        }
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty()) {
            return;
        }
        String canonical = trimmed.toLowerCase(Locale.ROOT);
        String token = category.reusesIdentity() ? identityTokens.get(canonical) : tokenByKey.get(category.name() + "|" + canonical);
        if (token == null) {
            return;
        }
        registerKnown(category, trimmed, canonical, token);
    }

    private void registerKnown(Category category, String raw, String canonical, String token) {
        if (knownByCanonical.containsKey(canonical)) {
            return;
        }
        boolean generic = isGeneric(canonical) || (category == Category.USER && isAllowedUsername(raw));
        boolean numericOnly = canonical.matches("\\d+");
        boolean replace = !generic && !numericOnly && raw.length() >= 2;
        boolean verify = !generic && !numericOnly && raw.length() >= 3;
        knownByCanonical.put(canonical, new KnownValue(category, raw, canonical, token, replace, verify));
        sortedReplacements = null;
    }

    void registerMacKnown(String raw, String canonicalHex, String token) {
        registerKnownValue(Category.MAC, raw);
        if (canonicalHex != null) {
            String colon = IpAddressUtil.formatMacColon(canonicalHex);
            if (colon != null) {
                registerKnownValue(Category.MAC, colon);
            }
        }
    }

    void registerAddressKnown(String rawCanonical) {
        if (rawCanonical == null) {
            return;
        }
        Category category = rawCanonical.contains(":") ? Category.IPV6 : Category.IPV4;
        String canonical = rawCanonical.toLowerCase(Locale.ROOT);
        String token = addressTokens.getOrDefault((category == Category.IPV6 ? "v6:" : "v4:") + canonical, "");
        registerKnown(category, rawCanonical, canonical, token);
    }

    List<KnownValue> replaceableKnownValues() {
        if (sortedReplacements == null) {
            List<KnownValue> list = new ArrayList<>();
            for (KnownValue value : knownByCanonical.values()) {
                if (value.isReplaceInText()) {
                    list.add(value);
                }
            }
            list.sort(Comparator.comparingInt((KnownValue value) -> value.getRaw().length()).reversed()
                    .thenComparing(KnownValue::getRaw));
            sortedReplacements = Collections.unmodifiableList(list);
        }
        return sortedReplacements;
    }

    List<KnownValue> verifiableKnownValues() {
        List<KnownValue> list = new ArrayList<>();
        for (KnownValue value : knownByCanonical.values()) {
            if (value.isVerify()) {
                list.add(value);
            }
        }
        return list;
    }

    // ---- IP address pseudonymization with subnet grouping (Q4) ----

    String registerAddressRole(String raw, Category roleCategory) {
        byte[] bytes;
        boolean v6;
        String canonical;
        byte[] v4 = IpAddressUtil.parseIpv4(stripPrefix(raw));
        if (v4 != null) {
            bytes = v4;
            v6 = false;
            canonical = IpAddressUtil.canonicalIpv4(v4);
            if (IpAddressUtil.isIpv4Literal(canonical)) {
                return null;
            }
        } else {
            v6 = true;
            bytes = IpAddressUtil.parseIpv6(stripPrefix(raw));
            if (bytes == null) {
                return null;
            }
            canonical = IpAddressUtil.canonicalIpv6(bytes);
            if (IpAddressUtil.isIpv6Literal(canonical)) {
                return null;
            }
        }
        String key = (v6 ? "v6:" : "v4:") + canonical;
        String existing = roleTokens.get(key);
        if (existing != null) {
            return existing;
        }
        String token = nextToken(roleCategory.getTokenPrefix());
        roleTokens.put(key, token);
        roleCategories.put(key, roleCategory);
        registerKnown(roleCategory, canonical, canonical.toLowerCase(Locale.ROOT), token);
        return token;
    }

    private static String stripPrefix(String raw) {
        if (raw == null) {
            return null;
        }
        int slash = raw.indexOf('/');
        return slash >= 0 ? raw.substring(0, slash) : raw;
    }

    private String roleToken(String key) {
        return roleTokens.get(key);
    }

    private Category roleCategory(String key) {
        return roleCategories.get(key);
    }

    String addressToken(String rawAddress, boolean ipv6, Integer prefix) {
        if (rawAddress == null) {
            return null;
        }
        byte[] bytes;
        String canonical;
        if (ipv6) {
            bytes = IpAddressUtil.parseIpv6(stripPrefix(rawAddress));
            if (bytes == null) {
                return rawAddress;
            }
            canonical = IpAddressUtil.canonicalIpv6(bytes);
            if (IpAddressUtil.isIpv6Literal(canonical)) {
                return rawAddress;
            }
        } else {
            bytes = IpAddressUtil.parseIpv4(stripPrefix(rawAddress));
            if (bytes == null) {
                return rawAddress;
            }
            canonical = IpAddressUtil.canonicalIpv4(bytes);
            if (IpAddressUtil.isIpv4Literal(canonical)) {
                return rawAddress;
            }
        }
        String key = (ipv6 ? "v6:" : "v4:") + canonical;
        String role = roleToken(key);
        if (role != null) {
            count(roleCategory(key), 1);
            registerKnownAddress(ipv6, canonical, bytes, key, role);
            return withPrefix(role, prefix);
        }
        String token = addressTokens.get(key);
        if (token == null) {
            token = assignAddressToken(bytes, ipv6, prefix, key, canonical);
        }
        count(ipv6 ? Category.IPV6 : Category.IPV4, 1);
        registerKnownAddress(ipv6, canonical, bytes, key, token);
        return withPrefix(token, prefix);
    }

    private String assignAddressToken(byte[] bytes, boolean ipv6, Integer prefix, String key, String canonical) {
        String token;
        boolean networkAddress = prefix != null
                && (ipv6 ? IpAddressUtil.isIpv6NetworkAddress(bytes, prefix)
                : IpAddressUtil.isIpv4NetworkAddress(bytes, prefix));
        String subnetKey = ipv6 ? IpAddressUtil.ipv6SubnetKey(bytes) : IpAddressUtil.ipv4SubnetKey(bytes);
        String netToken = subnetTokens.get(subnetKey);
        if (netToken == null) {
            netToken = "net-" + (++netCounter);
            subnetTokens.put(subnetKey, netToken);
            extraCounts.merge("net", 1, Integer::sum);
        }
        if (networkAddress) {
            token = netToken;
        } else {
            int hostIndex = nextHostIndexBySubnet.merge(subnetKey, 1, Integer::sum);
            token = netToken + "-host-" + hostIndex;
        }
        addressTokens.put(key, token);
        return token;
    }

    private void registerKnownAddress(boolean ipv6, String canonical, byte[] bytes, String key, String token) {
        if (!knownByCanonical.containsKey(canonical.toLowerCase(Locale.ROOT))) {
            registerKnown(ipv6 ? Category.IPV6 : Category.IPV4, canonical, canonical.toLowerCase(Locale.ROOT), token);
        }
    }

    private static String withPrefix(String token, Integer prefix) {
        return prefix == null ? token : token + "/" + prefix;
    }

    String macToken(String rawMac, boolean bssid) {
        String canonical = IpAddressUtil.canonicalMac(rawMac);
        if (canonical == null) {
            return rawMac;
        }
        String token = macTokens.get(canonical);
        if (token == null) {
            Category category = bssid ? Category.BSSID : Category.MAC;
            token = nextToken(category.getTokenPrefix());
            macTokens.put(canonical, token);
            tokenByKey.putIfAbsent(category.name() + "|" + canonical, token);
            registerKnown(category, rawMac.trim(), canonical, token);
            String colon = IpAddressUtil.formatMacColon(canonical);
            if (colon != null) {
                registerKnown(category, colon, canonical, token);
            }
        }
        count(bssid ? Category.BSSID : Category.MAC, 1);
        return token;
    }

    String urlToken(String url) {
        return tokenFor(Category.URL, url);
    }
}
