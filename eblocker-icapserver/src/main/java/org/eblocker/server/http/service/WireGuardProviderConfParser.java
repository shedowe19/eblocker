package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.http.model.WireGuardProviderFieldError;
import org.eblocker.server.http.model.WireGuardProviderImportWarning;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strict line-based parser for pasted/uploaded wg-quick style {@code .conf}
 * files. No shell, eval or includes. Accepts only {@code [Interface]} and
 * {@code [Peer]} with a strict key allowlist; hooks and setup keys
 * (PreUp/PostUp/PreDown/PostDown/Table/SaveConfig/FwMark) are rejected.
 * Produces a secret-free-safe draft profile plus line/field errors and
 * warnings; callers build previews without secrets.
 */
@com.google.inject.Singleton
public final class WireGuardProviderConfParser {

    public static final int MAX_CONF_BYTES = 64 * 1024;
    public static final int MAX_LINES = 500;
    private static final String DEFAULT_NAME = "Imported WireGuard profile";

    private final WireGuardProviderValidator validator;

    @com.google.inject.Inject
    public WireGuardProviderConfParser(WireGuardProviderValidator validator) {
        this.validator = validator;
    }

    public static final class ParsedConf {
        private final boolean valid;
        private final WireGuardProviderProfile profile;
        private final List<WireGuardProviderFieldError> errors;
        private final List<WireGuardProviderImportWarning> warnings;

        ParsedConf(boolean valid, WireGuardProviderProfile profile,
                   List<WireGuardProviderFieldError> errors,
                   List<WireGuardProviderImportWarning> warnings) {
            this.valid = valid;
            this.profile = profile;
            this.errors = errors;
            this.warnings = warnings;
        }

        public boolean isValid() {
            return valid;
        }

        public WireGuardProviderProfile getProfile() {
            return profile;
        }

        public List<WireGuardProviderFieldError> getErrors() {
            return errors;
        }

        public List<WireGuardProviderImportWarning> getWarnings() {
            return warnings;
        }
    }

    private static final class PeerState {
        WireGuardProviderPeer peer;
        List<String> allowedIps;
        int allowedIpsLine;
        boolean seenPublicKey;
        boolean seenEndpoint;
        boolean seenAllowedIps;
        boolean seenKeepalive;
    }

    public ParsedConf parse(byte[] body, String requestedName) {
        List<WireGuardProviderFieldError> errors = new ArrayList<>();
        List<WireGuardProviderImportWarning> warnings = new ArrayList<>();
        String name = requestedName == null || requestedName.trim().isEmpty()
                ? DEFAULT_NAME : requestedName.trim();

        if (body == null || body.length == 0) {
            errors.add(new WireGuardProviderFieldError("body", null, "body_empty",
                    "Configuration body is required."));
            return new ParsedConf(false, null, errors, warnings);
        }
        if (body.length > MAX_CONF_BYTES) {
            errors.add(new WireGuardProviderFieldError("body", null, "body_too_large",
                    "Configuration exceeds " + MAX_CONF_BYTES + " bytes."));
            return new ParsedConf(false, null, errors, warnings);
        }
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(body)).toString();
        } catch (CharacterCodingException e) {
            errors.add(new WireGuardProviderFieldError("body", null, "invalid_encoding",
                    "Configuration must be valid UTF-8 text."));
            return new ParsedConf(false, null, errors, warnings);
        }
        String[] lines = text.split("\n", -1);
        if (lines.length > MAX_LINES) {
            errors.add(new WireGuardProviderFieldError("body", null, "too_many_lines",
                    "Configuration exceeds " + MAX_LINES + " lines."));
            return new ParsedConf(false, null, errors, warnings);
        }

        String section = null;
        boolean seenInterface = false;
        int interfaceLine = 0;
        Map<String, Integer> interfaceKeys = new HashMap<>();
        Map<String, String> interfaceValues = new HashMap<>();
        List<PeerState> peers = new ArrayList<>();
        PeerState currentPeer = null;
        Set<String> peerKeys = null;

        for (int i = 0; i < lines.length; i++) {
            int lineNo = i + 1;
            String rawLine = lines[i];
            if (rawLine.endsWith("\r")) {
                rawLine = rawLine.substring(0, rawLine.length() - 1);
            }
            if (hasControlCharacters(rawLine)) {
                errors.add(new WireGuardProviderFieldError("body", lineNo, "control_character",
                        "Line contains control characters."));
                continue;
            }
            String line = stripInlineComment(rawLine).trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                String sectionName = line.substring(1, line.length() - 1).trim();
                if ("Interface".equals(sectionName)) {
                    if (seenInterface) {
                        errors.add(new WireGuardProviderFieldError("interface", lineNo, "duplicate_section",
                                "Duplicate [Interface] section."));
                        section = "Interface";
                    } else {
                        seenInterface = true;
                        interfaceLine = lineNo;
                        section = "Interface";
                    }
                    currentPeer = null;
                    peerKeys = null;
                } else if ("Peer".equals(sectionName)) {
                    if (!seenInterface) {
                        errors.add(new WireGuardProviderFieldError("peer", lineNo, "missing_section",
                                "[Peer] must follow [Interface]."));
                    }
                    if (peers.size() >= WireGuardProviderValidator.MAX_PEERS + 1) {
                        errors.add(new WireGuardProviderFieldError("peers", lineNo, "peer_count_invalid",
                                "At most " + WireGuardProviderValidator.MAX_PEERS + " peers are supported."));
                    }
                    currentPeer = new PeerState();
                    currentPeer.peer = new WireGuardProviderPeer();
                    currentPeer.peer.setPersistentKeepalive(0);
                    peers.add(currentPeer);
                    peerKeys = new HashSet<>();
                    section = "Peer";
                } else {
                    errors.add(new WireGuardProviderFieldError("section", lineNo, "unknown_section",
                            "Unknown section."));
                    section = "Unknown";
                    currentPeer = null;
                    peerKeys = null;
                }
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                errors.add(new WireGuardProviderFieldError("line", lineNo, "invalid_line",
                        "Expected Key = Value."));
                continue;
            }
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if (key.isEmpty() || value.isEmpty()) {
                errors.add(new WireGuardProviderFieldError("line", lineNo, "invalid_line",
                        "Expected non-empty Key = Value."));
                continue;
            }
            if (section == null) {
                errors.add(new WireGuardProviderFieldError(key, lineNo, "missing_section",
                        "Key appears before any section."));
                continue;
            }
            if ("Interface".equals(section)) {
                if (!isInterfaceKey(key)) {
                    errors.add(new WireGuardProviderFieldError("interface." + key, lineNo,
                            "unsupported_key", "Unsupported key."));
                    continue;
                }
                if (interfaceKeys.put(key, lineNo) != null) {
                    errors.add(new WireGuardProviderFieldError("interface." + key, lineNo, "duplicate_key",
                            "Duplicate key."));
                    continue;
                }
                interfaceValues.put(key, value);
            } else if ("Peer".equals(section)) {
                if (currentPeer == null) {
                    continue;
                }
                if (!isPeerKey(key)) {
                    errors.add(new WireGuardProviderFieldError("peer." + key, lineNo, "unsupported_key",
                            "Unsupported key."));
                    continue;
                }
                if (!peerKeys.add(key)) {
                    errors.add(new WireGuardProviderFieldError("peer." + key, lineNo, "duplicate_key",
                            "Duplicate key."));
                    continue;
                }
                parsePeerKey(currentPeer, key, value, lineNo, errors, warnings);
            }
        }

        if (!seenInterface) {
            errors.add(new WireGuardProviderFieldError("interface", null, "interface_required",
                    "[Interface] section is required."));
        }

        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setName(name);
        profile.setDescription("");

        String privateKey = interfaceValues.get("PrivateKey");
        if (privateKey == null) {
            if (interfaceKeys.get("PrivateKey") == null) {
                errors.add(new WireGuardProviderFieldError("interface.PrivateKey", null, "private_key_required",
                        "PrivateKey is required."));
            }
        } else {
            if (!WireGuardProviderValidator.isValidWireGuardKey(privateKey)) {
                errors.add(new WireGuardProviderFieldError("interface.PrivateKey",
                        interfaceKeys.get("PrivateKey"), "invalid_key", "Invalid WireGuard key."));
            }
            profile.setPrivateKey(privateKey);
        }

        String addressValue = interfaceValues.get("Address");
        List<String> addresses = new ArrayList<>();
        if (addressValue == null) {
            errors.add(new WireGuardProviderFieldError("interface.Address",
                    interfaceKeys.get("Address"), "addresses_required", "Address is required."));
        } else {
            for (String part : addressValue.split(",", -1)) {
                String canonical = validator.canonicalizeTunnelAddress(part.trim(), "interface.Address", errors);
                if (canonical != null && !addresses.contains(canonical)) {
                    addresses.add(canonical);
                }
            }
        }
        profile.setAddresses(addresses);

        List<String> dnsServers = new ArrayList<>();
        if (interfaceValues.containsKey("DNS")) {
            for (String part : interfaceValues.get("DNS").split(",", -1)) {
                String canonical = validator.canonicalizeDnsServer(part.trim(), "interface.DNS", errors);
                if (canonical != null && !dnsServers.contains(canonical)) {
                    dnsServers.add(canonical);
                }
            }
        }
        profile.setDnsServers(dnsServers);
        profile.setDnsMode(dnsServers.isEmpty() ? WireGuardProviderDnsMode.DEFAULT : WireGuardProviderDnsMode.PROFILE);

        if (interfaceValues.containsKey("MTU")) {
            Integer mtu = parseInteger(interfaceValues.get("MTU"));
            if (mtu == null) {
                errors.add(new WireGuardProviderFieldError("interface.MTU", interfaceKeys.get("MTU"),
                        "invalid_mtu", "MTU must be an integer between 1280 and 1500."));
            } else {
                if (mtu < WireGuardProviderValidator.MIN_MTU || mtu > WireGuardProviderValidator.MAX_MTU) {
                    errors.add(new WireGuardProviderFieldError("interface.MTU", interfaceKeys.get("MTU"),
                            "mtu_out_of_range", "MTU must be between 1280 and 1500."));
                }
                profile.setMtu(mtu);
            }
        }
        if (interfaceValues.containsKey("ListenPort")) {
            Integer listenPort = parseInteger(interfaceValues.get("ListenPort"));
            if (listenPort == null || listenPort < 1 || listenPort > 65535) {
                errors.add(new WireGuardProviderFieldError("interface.ListenPort",
                        interfaceKeys.get("ListenPort"), "invalid_listen_port",
                        "ListenPort must be a port number; it is ignored by the provider."));
            }
            warnings.add(new WireGuardProviderImportWarning("listen_port_ignored",
                    interfaceKeys.get("ListenPort"), "interface.ListenPort",
                    "ListenPort is ignored: the provider does not open an inbound listener."));
        }

        List<WireGuardProviderPeer> peerList = new ArrayList<>();
        List<String> firstAllowed = null;
        int firstAllowedLine = 0;
        int peerIndex = 0;
        for (PeerState state : peers) {
            String prefix = "peers[" + peerIndex + "]";
            peerIndex++;
            if (!state.seenPublicKey) {
                errors.add(new WireGuardProviderFieldError(prefix + ".PublicKey", null, "public_key_required",
                        "PublicKey is required."));
            }
            if (!state.seenEndpoint) {
                errors.add(new WireGuardProviderFieldError(prefix + ".Endpoint", null, "endpoint_required",
                        "Endpoint is required."));
            }
            if (!state.seenKeepalive) {
                warnings.add(new WireGuardProviderImportWarning("persistent_keepalive_zero", null,
                        prefix + ".PersistentKeepalive",
                        "PersistentKeepalive was absent and defaults to 0; failure detection relies on traffic and interface state."));
            }
            if (!state.seenAllowedIps) {
                errors.add(new WireGuardProviderFieldError(prefix + ".AllowedIPs", null, "allowed_ips_required",
                        "AllowedIPs is required."));
            } else if (state.allowedIps != null) {
                if (firstAllowed == null) {
                    firstAllowed = state.allowedIps;
                    firstAllowedLine = state.allowedIpsLine;
                } else if (!sameCidrSet(firstAllowed, state.allowedIps)) {
                    errors.add(new WireGuardProviderFieldError(prefix + ".AllowedIPs", state.allowedIpsLine,
                            "inconsistent_allowed_ips",
                            "All peers must declare the same AllowedIPs."));
                }
            }
            peerList.add(state.peer);
        }
        if (peers.isEmpty()) {
            errors.add(new WireGuardProviderFieldError("peers", null, "peers_required",
                    "At least one [Peer] section is required."));
        }
        if (peers.size() > WireGuardProviderValidator.MAX_PEERS) {
            errors.add(new WireGuardProviderFieldError("peers", null, "peer_count_invalid",
                    "At most " + WireGuardProviderValidator.MAX_PEERS + " peers are supported."));
        }
        profile.setPeers(peerList);

        if (firstAllowed != null) {
            inferRouting(profile, firstAllowed, firstAllowedLine, errors);
            if (errors.isEmpty() && !WireGuardProviderValidator.hasIpv6Address(profile)) {
                boolean hasIpv6Allowed = false;
                for (String cidr : firstAllowed) {
                    if (cidr != null && cidr.indexOf(':') >= 0) {
                        hasIpv6Allowed = true;
                        break;
                    }
                }
                if (hasIpv6Allowed) {
                    errors.add(new WireGuardProviderFieldError("peers[0].AllowedIPs", firstAllowedLine,
                            "ipv6_runtime_deferred",
                            "IPv6 AllowedIPs require an IPv6 tunnel address; IPv6 provider runtime is deferred to Phase 3b."));
                }
            }
        }

        if (errors.isEmpty()) {
            validator.validateModel(profile, false, errors);
        }
        boolean valid = errors.isEmpty();
        return new ParsedConf(valid, profile, errors, warnings);
    }

    private void parsePeerKey(PeerState state, String key, String value, int line,
                              List<WireGuardProviderFieldError> errors,
                              List<WireGuardProviderImportWarning> warnings) {
        switch (key) {
            case "PublicKey":
                state.seenPublicKey = true;
                if (!WireGuardProviderValidator.isValidWireGuardKey(value)) {
                    errors.add(new WireGuardProviderFieldError("peer.PublicKey", line, "invalid_key",
                            "Invalid WireGuard key."));
                }
                state.peer.setPublicKey(value);
                break;
            case "PresharedKey":
                if (!WireGuardProviderValidator.isValidWireGuardKey(value)) {
                    errors.add(new WireGuardProviderFieldError("peer.PresharedKey", line, "invalid_key",
                            "Invalid WireGuard key."));
                }
                state.peer.setPresharedKey(value);
                break;
            case "Endpoint":
                parseEndpoint(state, value, line, errors);
                break;
            case "AllowedIPs": {
                state.seenAllowedIps = true;
                state.allowedIpsLine = line;
                List<String> allowed = new ArrayList<>();
                Set<String> seen = new LinkedHashSet<>();
                boolean allowedError = false;
                for (String part : value.split(",", -1)) {
                    String token = part.trim();
                    if (token.isEmpty()) {
                        errors.add(new WireGuardProviderFieldError("peer.AllowedIPs", line, "invalid_allowed_ips",
                                "AllowedIPs contains an empty entry."));
                        allowedError = true;
                        continue;
                    }
                    if (hasControlCharacters(token)) {
                        errors.add(new WireGuardProviderFieldError("peer.AllowedIPs", line, "invalid_allowed_ips",
                                "AllowedIPs contains control characters."));
                        allowedError = true;
                        continue;
                    }
                    try {
                        String canonical = WireGuardCustomRouteValidator.canonicalize(token);
                        if (seen.add(canonical)) {
                            allowed.add(canonical);
                        }
                    } catch (IllegalArgumentException e) {
                        errors.add(new WireGuardProviderFieldError("peer.AllowedIPs", line, "invalid_allowed_ips",
                                "AllowedIPs contains an invalid CIDR."));
                        allowedError = true;
                    }
                }
                if (!allowedError) {
                    if (allowed.isEmpty()) {
                        errors.add(new WireGuardProviderFieldError("peer.AllowedIPs", line, "invalid_allowed_ips",
                                "AllowedIPs requires at least one CIDR."));
                    }
                    state.allowedIps = allowed;
                }
                break;
            }
            case "PersistentKeepalive": {
                state.seenKeepalive = true;
                Integer keepalive = parseInteger(value);
                if (keepalive == null || keepalive < 0 || keepalive > 65535) {
                    errors.add(new WireGuardProviderFieldError("peer.PersistentKeepalive", line,
                            "invalid_keepalive", "PersistentKeepalive must be between 0 and 65535."));
                } else {
                    state.peer.setPersistentKeepalive(keepalive);
                    if (keepalive == 0) {
                        warnings.add(new WireGuardProviderImportWarning("persistent_keepalive_zero", line,
                                "peer.PersistentKeepalive",
                                "PersistentKeepalive is 0; failure detection relies on traffic and interface state."));
                    }
                }
                break;
            }
            default:
                errors.add(new WireGuardProviderFieldError("peer." + key, line, "unsupported_key",
                        "Unsupported key."));
        }
    }

    private void parseEndpoint(PeerState state, String value, int line,
                               List<WireGuardProviderFieldError> errors) {
        state.seenEndpoint = true;
        String host;
        String portText;
        if (value.startsWith("[")) {
            int closing = value.indexOf(']');
            if (closing <= 1 || closing + 2 > value.length() || value.charAt(closing + 1) != ':') {
                errors.add(new WireGuardProviderFieldError("peer.Endpoint", line, "invalid_endpoint",
                        "Endpoint must be host:port or [IPv6]:port."));
                return;
            }
            host = value.substring(1, closing);
            portText = value.substring(closing + 2);
        } else {
            int colon = value.lastIndexOf(':');
            if (colon <= 0 || colon == value.length() - 1) {
                errors.add(new WireGuardProviderFieldError("peer.Endpoint", line, "invalid_endpoint",
                        "Endpoint must be host:port or [IPv6]:port."));
                return;
            }
            host = value.substring(0, colon);
            portText = value.substring(colon + 1);
            if (host.indexOf(':') >= 0) {
                errors.add(new WireGuardProviderFieldError("peer.Endpoint", line, "invalid_endpoint",
                        "IPv6 endpoints must be bracketed."));
                return;
            }
        }
        if (!portText.matches("[0-9]{1,5}")) {
            errors.add(new WireGuardProviderFieldError("peer.Endpoint", line, "invalid_endpoint",
                    "Endpoint port is invalid."));
            return;
        }
        int port = Integer.parseInt(portText);
        if (port < 1 || port > 65535) {
            errors.add(new WireGuardProviderFieldError("peer.Endpoint", line, "invalid_endpoint",
                    "Endpoint port must be between 1 and 65535."));
            return;
        }
        try {
            String normalizedHost = WireGuardProviderValidator.normalizeEndpointHost(host);
            state.peer.setEndpoint(normalizedHost);
            state.peer.setPort(port);
        } catch (IllegalArgumentException e) {
            errors.add(new WireGuardProviderFieldError("peer.Endpoint", line, "invalid_endpoint",
                    "Endpoint host is invalid."));
        }
    }

    private void inferRouting(WireGuardProviderProfile profile, List<String> allowed, int line,
                              List<WireGuardProviderFieldError> errors) {
        Set<String> set = new LinkedHashSet<>(allowed);
        if (set.contains("0.0.0.0/0")) {
            if (set.size() == 1 || (set.size() == 2 && set.contains("::/0"))) {
                profile.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
                profile.setCustomAllowedIps(new ArrayList<>());
                return;
            }
            errors.add(new WireGuardProviderFieldError("peers[0].AllowedIPs", line, "ambiguous_full_tunnel",
                    "0.0.0.0/0 combined with specific CIDRs is ambiguous."));
            return;
        }
        Set<String> lanV4 = new HashSet<>(WireGuardProviderValidator.lanOnlyIpv4());
        Set<String> lanV4V6 = new HashSet<>(lanV4);
        lanV4V6.addAll(WireGuardProviderValidator.lanOnlyIpv6());
        if (set.equals(lanV4) || set.equals(lanV4V6)) {
            profile.setRoutingMode(WireGuardProviderRoutingMode.LAN_ONLY);
            profile.setCustomAllowedIps(new ArrayList<>());
            return;
        }
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(new ArrayList<>(set));
    }

    private static boolean sameCidrSet(List<String> a, List<String> b) {
        if (a == null || b == null) {
            return false;
        }
        return new HashSet<>(a).equals(new HashSet<>(b));
    }

    private static boolean isInterfaceKey(String key) {
        return "PrivateKey".equals(key) || "Address".equals(key) || "DNS".equals(key)
                || "MTU".equals(key) || "ListenPort".equals(key);
    }

    private static boolean isPeerKey(String key) {
        return "PublicKey".equals(key) || "PresharedKey".equals(key) || "Endpoint".equals(key)
                || "AllowedIPs".equals(key) || "PersistentKeepalive".equals(key);
    }

    private static Integer parseInteger(String value) {
        if (value == null || !value.matches("-?[0-9]{1,9}")) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean hasControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String stripInlineComment(String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '#' || c == ';') && i > 0 && Character.isWhitespace(line.charAt(i - 1))) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /**
     * Serializes a provider profile as a canonical wg-quick configuration
     * including private and preshared keys. Callers must only serve the
     * result with {@code Cache-Control: no-store} and never log it.
     */
    public static String renderCanonicalConfig(WireGuardProviderProfile profile) {
        StringBuilder config = new StringBuilder();
        config.append("[Interface]\n");
        config.append("PrivateKey = ").append(profile.getPrivateKey()).append('\n');
        config.append("Address = ").append(String.join(", ", profile.getAddresses())).append('\n');
        if (!profile.getDnsServers().isEmpty()) {
            config.append("DNS = ").append(String.join(", ", profile.getDnsServers())).append('\n');
        }
        config.append("MTU = ").append(WireGuardProviderValidator.effectiveMtu(profile)).append('\n');
        List<String> allowedIps = WireGuardProviderValidator.effectiveAllowedIps(profile);
        for (WireGuardProviderPeer peer : profile.getPeers()) {
            config.append('\n');
            config.append("[Peer]\n");
            config.append("PublicKey = ").append(peer.getPublicKey()).append('\n');
            if (peer.getPresharedKey() != null && !peer.getPresharedKey().isEmpty()) {
                config.append("PresharedKey = ").append(peer.getPresharedKey()).append('\n');
            }
            config.append("Endpoint = ").append(WireGuardProviderValidator.formatEndpoint(peer)).append('\n');
            config.append("AllowedIPs = ").append(String.join(", ", allowedIps)).append('\n');
            if (peer.getPersistentKeepalive() > 0) {
                config.append("PersistentKeepalive = ").append(peer.getPersistentKeepalive()).append('\n');
            }
        }
        return config.toString();
    }
}
