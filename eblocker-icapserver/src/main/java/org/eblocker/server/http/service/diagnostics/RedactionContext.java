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

    // Resolver config names that are ordinary config keywords and must not be
    // replaced in free text (e.g. "default via <gw>" route lines). All other
    // discovered values, including short or common names such as "guest" or
    // "admin", are replaced and verified.
    private static final Set<String> RESOLVER_GENERIC = new HashSet<>(Arrays.asList(
            "default", "local", "auto", "none", "unknown", "other", "system", "public",
            "custom", "secure", "dot", "doh", "plain", "tcp", "udp", "round_robin", "random",
            "doh3", "dns-over-tls", "dns-over-https", "cloudflare", "quad9"));

    // Generic service/directory/resolver/transport/protocol labels that are not
    // identifying on their own (e.g. /etc/openvpn/client, resolver "dhcp"/"tor"/
    // "custom"/"secure"/"dot"/"doh", secure DNS transport/protocol/mode values
    // "plain"/"DOH"/"DOT"/"UDP"/"TCP"/"random"/"round_robin" and built-in provider
    // labels "cloudflare"/"quad9"). They are skipped for discovery and known-text
    // replacement/verification so they cannot trigger substring/raw-copied
    // collisions ("nameservers", "monitor", "torrent", devices vendor/nameSource,
    // transport/protocol/mode/custom-list category fields). Real identities
    // discovered under DEVICE/USER/HOST/SSID/LIST (or a later upgrade) are not
    // affected by this FILE/RESOLVER-only exclusion.
    private static final Set<String> GENERIC_LABELS = new HashSet<>(Arrays.asList(
            "client", "clients", "server", "servers", "dhcp", "tor", "default", "local", "auto",
            "none", "unknown", "other", "system", "public", "private", "keys", "certs", "cert",
            "config", "configs", "openvpn", "easy-rsa", "ta", "ccd", "crl", "issued", "newcerts",
            "pkcs12", "proxy", "dns", "http", "https", "custom", "secure", "dot", "doh", "plain",
            "tcp", "udp", "round_robin", "random", "doh3", "dns-over-tls", "dns-over-https",
            "cloudflare", "quad9"));

    // Pseudo user names emitted by `last` for reboot/shutdown records, not
    // actual login accounts.
    private static final Set<String> PSEUDO_LOGINS = new HashSet<>(Arrays.asList(
            "reboot", "shutdown", "wtmp", "runlevel"));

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
    private final Set<String> emittedTokens = new HashSet<>();
    private final Set<String> strictTokenBoundaryValues = new HashSet<>();
    private final Set<String> knownRawLowerValues = new HashSet<>();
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

    private static String trimHostTrailingDot(Category category, String value) {
        if (category != Category.HOST) {
            return value;
        }
        String result = value;
        while (result.endsWith(".")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    static boolean isAllowedUsername(String value) {
        return value == null || PSEUDO_LOGINS.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    static boolean isGenericLabel(String value) {
        if (value == null) {
            return false;
        }
        String canonical = Normalizer.normalize(value.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return !canonical.isEmpty() && GENERIC_LABELS.contains(canonical);
    }

    private static boolean shouldSkipKnownText(Category category, String raw, String canonical) {
        if (category == Category.USER && isAllowedUsername(raw)) {
            return true;
        }
        if ((category == Category.FILE || category == Category.RESOLVER) && isGenericLabel(raw)) {
            return true;
        }
        return category == Category.RESOLVER && (RESOLVER_GENERIC.contains(canonical)
                || (category == Category.RESOLVER && canonical.matches("[a-z0-9-]{1,2}")));
    }

    private String nextToken(String prefix) {
        return nextToken(prefix, null);
    }

    private String nextToken(String prefix, String forbiddenRawLower) {
        while (true) {
            int index = prefixCounters.merge(prefix, 1, Integer::sum);
            String token = prefix + "-" + index;
            String lower = token.toLowerCase(Locale.ROOT);
            if (forbiddenRawLower != null && lower.equals(forbiddenRawLower)) {
                continue;
            }
            if (knownRawLowerValues.contains(lower) || emittedTokens.contains(token)) {
                continue;
            }
            emittedTokens.add(token);
            return token;
        }
    }

    boolean isEmittedToken(String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        String value = candidate;
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        if ("excluded-secret".equalsIgnoreCase(value)) {
            return true;
        }
        int slash = value.indexOf('/');
        if (slash > 0 && value.substring(slash + 1).matches("\\d{1,3}")) {
            value = value.substring(0, slash);
        }
        return emittedTokens.contains(value);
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
        private final Map<String, Integer> prefixCounters;
        private final int netCounter;
        private final Map<String, String> tokenByKey;
        private final Map<String, String> identityTokens;
        private final Map<String, KnownValue> knownByCanonical;
        private final Map<String, String> macTokens;
        private final Map<String, String> roleTokens;
        private final Map<String, Category> roleCategories;
        private final Map<String, String> addressTokens;
        private final Map<String, String> subnetTokens;
        private final Map<String, Integer> nextHostIndexBySubnet;
        private final Set<String> emittedTokens;
        private final Set<String> strictTokenBoundaryValues;
        private final Set<String> knownRawLowerValues;
        private final Map<String, Integer> snapshot;

        private CounterState(RedactionContext context, Map<String, Integer> snapshot) {
            this.counts = new EnumMap<>(context.counts);
            this.extraCounts = new LinkedHashMap<>(context.extraCounts);
            this.prefixCounters = new HashMap<>(context.prefixCounters);
            this.netCounter = context.netCounter;
            this.tokenByKey = new HashMap<>(context.tokenByKey);
            this.identityTokens = new HashMap<>(context.identityTokens);
            this.knownByCanonical = new LinkedHashMap<>(context.knownByCanonical);
            this.macTokens = new HashMap<>(context.macTokens);
            this.roleTokens = new HashMap<>(context.roleTokens);
            this.roleCategories = new HashMap<>(context.roleCategories);
            this.addressTokens = new HashMap<>(context.addressTokens);
            this.subnetTokens = new HashMap<>(context.subnetTokens);
            this.nextHostIndexBySubnet = new HashMap<>(context.nextHostIndexBySubnet);
            this.emittedTokens = new HashSet<>(context.emittedTokens);
            this.strictTokenBoundaryValues = new HashSet<>(context.strictTokenBoundaryValues);
            this.knownRawLowerValues = new HashSet<>(context.knownRawLowerValues);
            this.snapshot = snapshot;
        }

        Map<String, Integer> snapshot() {
            return snapshot;
        }
    }

    /**
     * Saves all mutable counter and token registry state so a fail-closed
     * section can be rolled back atomically without skipping token numbers or
     * leaving counters out of sync with emitted tokens.
     */
    CounterState saveCounters() {
        return new CounterState(this, counterSnapshot());
    }

    void restoreCounters(CounterState state) {
        if (state == null) {
            return;
        }
        counts.clear();
        counts.putAll(state.counts);
        extraCounts.clear();
        extraCounts.putAll(state.extraCounts);
        prefixCounters.clear();
        prefixCounters.putAll(state.prefixCounters);
        netCounter = state.netCounter;
        tokenByKey.clear();
        tokenByKey.putAll(state.tokenByKey);
        identityTokens.clear();
        identityTokens.putAll(state.identityTokens);
        knownByCanonical.clear();
        knownByCanonical.putAll(state.knownByCanonical);
        macTokens.clear();
        macTokens.putAll(state.macTokens);
        roleTokens.clear();
        roleTokens.putAll(state.roleTokens);
        roleCategories.clear();
        roleCategories.putAll(state.roleCategories);
        addressTokens.clear();
        addressTokens.putAll(state.addressTokens);
        subnetTokens.clear();
        subnetTokens.putAll(state.subnetTokens);
        nextHostIndexBySubnet.clear();
        nextHostIndexBySubnet.putAll(state.nextHostIndexBySubnet);
        emittedTokens.clear();
        emittedTokens.addAll(state.emittedTokens);
        strictTokenBoundaryValues.clear();
        strictTokenBoundaryValues.addAll(state.strictTokenBoundaryValues);
        knownRawLowerValues.clear();
        knownRawLowerValues.addAll(state.knownRawLowerValues);
        sortedReplacements = null;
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
        trimmed = trimHostTrailingDot(category, trimmed);
        if (trimmed.isEmpty()) {
            return raw;
        }
        String canonical = trimmed.toLowerCase(Locale.ROOT);
        knownRawLowerValues.add(canonical);
        String token;
        if (category.reusesIdentity()) {
            token = identityTokens.get(canonical);
            if (token == null) {
                token = nextToken(category.getTokenPrefix(), canonical);
                identityTokens.put(canonical, token);
            }
        } else {
            String key = category.name() + "|" + canonical;
            token = tokenByKey.get(key);
            if (token == null) {
                token = nextToken(category.getTokenPrefix(), canonical);
                tokenByKey.put(key, token);
            }
        }
        tokenByKey.putIfAbsent(category.name() + "|" + canonical, token);
        registerKnown(category, trimmed, canonical, token);
        return token;
    }

    /**
     * Registers the local OS hostname as a known host value with a strict
     * token boundary (so "eblocker" does not rewrite "eblocker-icap" or
     * "eBlockerOS", while syslog prefixes/punctuation/end-of-line still
     * redact). Returns the host token or null for invalid/localhost-like input.
     */
    String registerOsHostname(String hostname) {
        String value = SystemHostname.normalizeCandidate(hostname);
        if (value == null) {
            return null;
        }
        String token = registerStrictOsHostValue(value);
        String shortName = SystemHostname.shortName(value);
        if (shortName != null && !shortName.equalsIgnoreCase(value)) {
            registerStrictOsHostValue(shortName);
        }
        return token;
    }

    private String registerStrictOsHostValue(String value) {
        String token = tokenFor(Category.HOST, value);
        strictTokenBoundaryValues.add(value.toLowerCase(Locale.ROOT));
        return token;
    }

    boolean hasStrictTokenBoundary(String canonical) {
        return canonical != null && strictTokenBoundaryValues.contains(canonical);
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
        trimmed = trimHostTrailingDot(category, trimmed);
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
        boolean skip = shouldSkipKnownText(category, raw, canonical);
        KnownValue existing = knownByCanonical.get(canonical);
        if (existing != null) {
            // Never downgrade a real identity to a skipped generic label; but if a
            // generic FILE/RESOLVER label was seen first, a real identity discovered
            // later (e.g. a device actually named "client") must still be replaced
            // and verified.
            if (existing.isReplaceInText() || existing.isVerify() || skip) {
                return;
            }
        }
        knownRawLowerValues.add(canonical);
        boolean active = !skip;
        knownByCanonical.put(canonical, new KnownValue(category, raw, canonical, token, active, active));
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
            netToken = nextNetToken();
            subnetTokens.put(subnetKey, netToken);
            extraCounts.merge("net", 1, Integer::sum);
        }
        if (networkAddress) {
            token = netToken;
        } else {
            do {
                int hostIndex = nextHostIndexBySubnet.merge(subnetKey, 1, Integer::sum);
                token = netToken + "-host-" + hostIndex;
            } while (knownRawLowerValues.contains(token.toLowerCase(Locale.ROOT))
                    || emittedTokens.contains(token));
        }
        addressTokens.put(key, token);
        emittedTokens.add(token);
        return token;
    }

    private String nextNetToken() {
        while (true) {
            String token = "net-" + (++netCounter);
            String lower = token.toLowerCase(Locale.ROOT);
            if (knownRawLowerValues.contains(lower) || emittedTokens.contains(token)) {
                continue;
            }
            emittedTokens.add(token);
            return token;
        }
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
