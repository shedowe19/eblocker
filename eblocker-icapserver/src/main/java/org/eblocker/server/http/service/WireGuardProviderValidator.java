package org.eblocker.server.http.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.wireguard.Ipv4Cidr;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.http.model.WireGuardProviderFieldError;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict parser and validator for provider profiles. Handles canonical JSON
 * bodies (64 KiB limit, unknown/duplicate keys rejected, secret mask handling)
 * and canonicalizes/validates all profile fields within the design limits.
 * Pure unit of logic: no persistence, no helper calls.
 */
@com.google.inject.Singleton
public final class WireGuardProviderValidator {

    public static final int MAX_BODY_BYTES = 64 * 1024;
    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_DESCRIPTION_LENGTH = 256;
    public static final int MAX_ADDRESSES = 8;
    public static final int MAX_DNS_SERVERS = 4;
    public static final int MAX_PEERS = 8;
    public static final int MIN_MTU = 1280;
    public static final int MAX_MTU = 1500;
    public static final int DEFAULT_MTU_IPV4 = 1420;
    public static final int DEFAULT_MTU_IPV6 = 1280;
    public static final String SECRET_MASK = "************";

    public static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");

    private static final Set<String> TOP_LEVEL_KEYS = Set.of(
            "name", "description", "privateKey", "addresses", "dnsServers", "dnsMode",
            "mtu", "routingMode", "customAllowedIps", "killSwitch", "deviceIds", "peers",
            "acceptDnsLeak", "clearPresharedKey", "force");
    private static final Set<String> PEER_KEYS = Set.of(
            "publicKey", "presharedKey", "clearPresharedKey", "endpoint", "port",
            "persistentKeepalive");

    private static final List<String> LAN_ONLY_IPV4 = List.of(
            "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16");
    private static final List<String> LAN_ONLY_IPV6 = List.of("fc00::/7", "fe80::/10");

    private final ObjectMapper strictMapper;

    public WireGuardProviderValidator() {
        JsonFactory factory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        this.strictMapper = new ObjectMapper(factory)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public static final class ParsedProfile {
        private final WireGuardProviderProfile profile;
        private final boolean force;

        ParsedProfile(WireGuardProviderProfile profile, boolean force) {
            this.profile = profile;
            this.force = force;
        }

        public WireGuardProviderProfile getProfile() {
            return profile;
        }

        public boolean isForce() {
            return force;
        }
    }

    public ParsedProfile parseProfileJson(byte[] body, WireGuardProviderProfile existing) {
        List<WireGuardProviderFieldError> errors = new ArrayList<>();
        if (body == null || body.length == 0) {
            errors.add(new WireGuardProviderFieldError("body", null, "body_empty", "Request body is required."));
            throw new WireGuardProviderValidationException(errors);
        }
        if (body.length > MAX_BODY_BYTES) {
            errors.add(new WireGuardProviderFieldError("body", null, "body_too_large",
                    "Request body exceeds " + MAX_BODY_BYTES + " bytes."));
            throw new WireGuardProviderValidationException(errors);
        }
        JsonNode root;
        try {
            root = strictMapper.readTree(body);
        } catch (Exception e) {
            errors.add(new WireGuardProviderFieldError("body", null, "invalid_json",
                    "Request body is not valid JSON."));
            throw new WireGuardProviderValidationException(errors);
        }
        if (root == null || !root.isObject()) {
            errors.add(new WireGuardProviderFieldError("body", null, "invalid_json",
                    "Request body must be a JSON object."));
            throw new WireGuardProviderValidationException(errors);
        }
        Iterator<String> fieldNames = root.fieldNames();
        while (fieldNames.hasNext()) {
            String key = fieldNames.next();
            if (!TOP_LEVEL_KEYS.contains(key)) {
                errors.add(new WireGuardProviderFieldError(key, null, "unknown_field",
                        "Unknown field."));
            }
        }

        WireGuardProviderProfile candidate = new WireGuardProviderProfile();
        if (existing != null) {
            candidate.setId(existing.getId());
            candidate.setEnabled(existing.isEnabled());
        }

        boolean force = false;
        JsonNode forceNode = root.get("force");
        if (forceNode != null && !forceNode.isNull()) {
            if (forceNode.isBoolean()) {
                force = forceNode.asBoolean();
            } else {
                errors.add(new WireGuardProviderFieldError("force", null, "invalid_type",
                        "force must be a boolean."));
            }
        }
        boolean clearAllPreshared = false;
        JsonNode clearPskNode = root.get("clearPresharedKey");
        if (clearPskNode != null && !clearPskNode.isNull()) {
            if (clearPskNode.isBoolean()) {
                clearAllPreshared = clearPskNode.asBoolean();
            } else {
                errors.add(new WireGuardProviderFieldError("clearPresharedKey", null, "invalid_type",
                        "clearPresharedKey must be a boolean."));
            }
        }

        candidate.setName(textOrNull(root, "name", errors));
        candidate.setDescription(textOrNull(root, "description", errors));
        if (candidate.getName() != null) {
            candidate.setName(candidate.getName().trim());
        }
        if (candidate.getDescription() == null) {
            candidate.setDescription("");
        }

        candidate.setAddresses(stringList(root, "addresses", errors));
        if (root.has("addresses") && !root.get("addresses").isNull() && !root.get("addresses").isArray()) {
            errors.add(new WireGuardProviderFieldError("addresses", null, "invalid_type",
                    "addresses must be an array of strings."));
        }
        candidate.setDnsServers(stringList(root, "dnsServers", errors));
        if (root.has("dnsServers") && !root.get("dnsServers").isNull() && !root.get("dnsServers").isArray()) {
            errors.add(new WireGuardProviderFieldError("dnsServers", null, "invalid_type",
                    "dnsServers must be an array of strings."));
        }

        String dnsModeText = textOrNull(root, "dnsMode", errors);
        if (dnsModeText != null && !dnsModeText.trim().isEmpty()) {
            try {
                candidate.setDnsMode(WireGuardProviderDnsMode.parse(dnsModeText));
            } catch (IllegalArgumentException e) {
                errors.add(new WireGuardProviderFieldError("dnsMode", null, "invalid_dns_mode",
                        "Invalid DNS mode."));
            }
        }

        if (root.has("mtu") && !root.get("mtu").isNull()) {
            JsonNode mtuNode = root.get("mtu");
            if (mtuNode.isIntegralNumber()) {
                candidate.setMtu(mtuNode.asInt());
            } else {
                errors.add(new WireGuardProviderFieldError("mtu", null, "invalid_mtu",
                        "MTU must be an integer between 1280 and 1500."));
            }
        }

        String routingText = textOrNull(root, "routingMode", errors);
        if (routingText != null && !routingText.trim().isEmpty()) {
            try {
                candidate.setRoutingMode(WireGuardProviderRoutingMode.parse(routingText));
            } catch (IllegalArgumentException e) {
                errors.add(new WireGuardProviderFieldError("routingMode", null, "invalid_routing_mode",
                        "Invalid routing mode."));
            }
        }
        candidate.setCustomAllowedIps(stringList(root, "customAllowedIps", errors));
        if (root.has("customAllowedIps") && !root.get("customAllowedIps").isNull()
                && !root.get("customAllowedIps").isArray()) {
            errors.add(new WireGuardProviderFieldError("customAllowedIps", null, "invalid_type",
                    "customAllowedIps must be an array of strings."));
        }
        candidate.setKillSwitch(boolOrDefault(root, "killSwitch", true, errors));
        candidate.setAcceptDnsLeak(boolOrDefault(root, "acceptDnsLeak", false, errors));

        List<String> deviceIds = stringList(root, "deviceIds", errors);
        if (root.has("deviceIds") && !root.get("deviceIds").isNull() && !root.get("deviceIds").isArray()) {
            errors.add(new WireGuardProviderFieldError("deviceIds", null, "invalid_type",
                    "deviceIds must be an array of strings."));
        }
        Set<String> deviceIdSet = new LinkedHashSet<>();
        for (String deviceId : deviceIds) {
            if (deviceId != null) {
                deviceIdSet.add(deviceId.trim());
            }
        }
        candidate.setDeviceIds(deviceIdSet);

        // Secrets: mask/omitted keeps existing, new replaces, PSK clear flag removes.
        String privateKeyText = textOrNull(root, "privateKey", errors);
        if (privateKeyText != null) {
            if (SECRET_MASK.equals(privateKeyText)) {
                if (existing != null && existing.getPrivateKey() != null) {
                    candidate.setPrivateKey(existing.getPrivateKey());
                    candidate.setPublicKey(existing.getPublicKey());
                } else {
                    errors.add(new WireGuardProviderFieldError("privateKey", null,
                            "masked_secret_without_existing",
                            "Private key placeholder is only valid when updating an existing profile."));
                }
            } else {
                candidate.setPrivateKey(privateKeyText);
            }
        } else if (existing != null && existing.getPrivateKey() != null) {
            candidate.setPrivateKey(existing.getPrivateKey());
            candidate.setPublicKey(existing.getPublicKey());
        }

        List<WireGuardProviderPeer> peers = parsePeers(root, existing, clearAllPreshared, errors);
        candidate.setPeers(peers);

        if (errors.isEmpty()) {
            validateModel(candidate, existing == null, errors);
        }
        if (!errors.isEmpty()) {
            throw new WireGuardProviderValidationException(errors);
        }
        return new ParsedProfile(candidate, force);
    }

    private List<WireGuardProviderPeer> parsePeers(JsonNode root, WireGuardProviderProfile existing,
                                                   boolean clearAllPreshared,
                                                   List<WireGuardProviderFieldError> errors) {
        List<WireGuardProviderPeer> result = new ArrayList<>();
        JsonNode peersNode = root.get("peers");
        if (peersNode == null || peersNode.isNull()) {
            errors.add(new WireGuardProviderFieldError("peers", null, "peers_required",
                    "At least one peer is required."));
            return result;
        }
        if (!peersNode.isArray()) {
            errors.add(new WireGuardProviderFieldError("peers", null, "invalid_type",
                    "peers must be an array."));
            return result;
        }
        if (peersNode.size() < 1 || peersNode.size() > MAX_PEERS) {
            errors.add(new WireGuardProviderFieldError("peers", null, "peer_count_invalid",
                    "A profile must contain between 1 and " + MAX_PEERS + " peers."));
        }
        Set<String> seenPublicKeys = new HashSet<>();
        int index = 0;
        for (JsonNode peerNode : peersNode) {
            String prefix = "peers[" + index + "]";
            index++;
            if (peerNode == null || !peerNode.isObject()) {
                errors.add(new WireGuardProviderFieldError(prefix, null, "invalid_type",
                        "Peer must be an object."));
                continue;
            }
            Iterator<String> names = peerNode.fieldNames();
            while (names.hasNext()) {
                String key = names.next();
                if (!PEER_KEYS.contains(key)) {
                    errors.add(new WireGuardProviderFieldError(prefix + "." + key, null, "unknown_field",
                            "Unknown peer field."));
                }
            }
            WireGuardProviderPeer peer = new WireGuardProviderPeer();
            String publicKey = textOrNull(peerNode, "publicKey", errors, prefix + ".");
            peer.setPublicKey(publicKey);
            if (publicKey != null && !seenPublicKeys.add(publicKey)) {
                errors.add(new WireGuardProviderFieldError(prefix + ".publicKey", null, "duplicate_public_key",
                        "Duplicate peer public key."));
            }

            boolean peerClear = boolOrDefault(peerNode, "clearPresharedKey", false, errors, prefix + ".");
            boolean clear = clearAllPreshared || peerClear;
            WireGuardProviderPeer existingPeer = findExistingPeer(existing, publicKey);
            String existingPsk = existingPeer == null ? null : existingPeer.getPresharedKey();
            JsonNode pskNode = peerNode.get("presharedKey");
            if (pskNode != null && !pskNode.isNull()) {
                if (!pskNode.isTextual()) {
                    errors.add(new WireGuardProviderFieldError(prefix + ".presharedKey", null, "invalid_type",
                            "presharedKey must be a string."));
                } else {
                    String psk = pskNode.asText();
                    if (SECRET_MASK.equals(psk)) {
                        if (clear) {
                            peer.setPresharedKey(null);
                        } else if (existingPsk == null) {
                            errors.add(new WireGuardProviderFieldError(prefix + ".presharedKey", null,
                                    "masked_secret_without_existing",
                                    "Preshared key placeholder is only valid when the peer already has a preshared key."));
                        } else {
                            peer.setPresharedKey(existingPsk);
                        }
                    } else {
                        if (clear) {
                            errors.add(new WireGuardProviderFieldError(prefix + ".presharedKey", null,
                                    "conflicting_secret_clear",
                                    "Cannot set and clear the preshared key at the same time."));
                        }
                        peer.setPresharedKey(psk);
                    }
                }
            } else {
                peer.setPresharedKey(clear ? null : existingPsk);
            }

            String endpoint = textOrNull(peerNode, "endpoint", errors, prefix + ".");
            peer.setEndpoint(endpoint);
            if (!peerNode.has("port") || peerNode.get("port").isNull()) {
                errors.add(new WireGuardProviderFieldError(prefix + ".port", null, "invalid_port",
                        "Endpoint port is required."));
            } else if (peerNode.get("port").isIntegralNumber()) {
                peer.setPort(peerNode.get("port").asInt());
            } else {
                errors.add(new WireGuardProviderFieldError(prefix + ".port", null, "invalid_port",
                        "Endpoint port must be an integer."));
            }
            if (peerNode.has("persistentKeepalive") && !peerNode.get("persistentKeepalive").isNull()) {
                if (peerNode.get("persistentKeepalive").isIntegralNumber()) {
                    peer.setPersistentKeepalive(peerNode.get("persistentKeepalive").asInt());
                } else {
                    errors.add(new WireGuardProviderFieldError(prefix + ".persistentKeepalive", null,
                            "invalid_keepalive", "PersistentKeepalive must be an integer."));
                }
            } else {
                peer.setPersistentKeepalive(25);
            }
            result.add(peer);
        }
        return result;
    }

    private WireGuardProviderPeer findExistingPeer(WireGuardProviderProfile existing, String publicKey) {
        if (existing == null || publicKey == null) {
            return null;
        }
        for (WireGuardProviderPeer peer : existing.getPeers()) {
            if (publicKey.equals(peer.getPublicKey())) {
                return peer;
            }
        }
        return null;
    }

    /**
     * Validates and canonicalizes a provider profile model in place. Returns
     * all field errors; never throws for validation problems.
     */
    public List<WireGuardProviderFieldError> validateModel(WireGuardProviderProfile profile,
                                                           boolean allowMissingPrivateKey) {
        List<WireGuardProviderFieldError> errors = new ArrayList<>();
        validateModel(profile, allowMissingPrivateKey, errors);
        return errors;
    }

    public void validateModel(WireGuardProviderProfile profile, boolean allowMissingPrivateKey,
                              List<WireGuardProviderFieldError> errors) {
        if (profile == null) {
            errors.add(new WireGuardProviderFieldError("profile", null, "profile_required",
                    "Profile is required."));
            return;
        }
        if (profile.getName() == null || profile.getName().trim().isEmpty()) {
            errors.add(new WireGuardProviderFieldError("name", null, "name_required",
                    "Profile name is required."));
        } else if (profile.getName().length() > MAX_NAME_LENGTH) {
            errors.add(new WireGuardProviderFieldError("name", null, "name_too_long",
                    "Profile name exceeds " + MAX_NAME_LENGTH + " characters."));
        } else if (hasControlCharacters(profile.getName())) {
            errors.add(new WireGuardProviderFieldError("name", null, "name_invalid",
                    "Profile name must not contain control characters."));
        }
        String description = profile.getDescription() == null ? "" : profile.getDescription();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            errors.add(new WireGuardProviderFieldError("description", null, "description_too_long",
                    "Description exceeds " + MAX_DESCRIPTION_LENGTH + " characters."));
        } else if (hasControlCharacters(description)) {
            errors.add(new WireGuardProviderFieldError("description", null, "description_invalid",
                    "Description must not contain control characters."));
        }

        if (profile.getPrivateKey() == null) {
            if (!allowMissingPrivateKey) {
                errors.add(new WireGuardProviderFieldError("privateKey", null, "private_key_required",
                        "Private key is required."));
            }
        } else if (!WIREGUARD_KEY.matcher(profile.getPrivateKey()).matches()) {
            errors.add(new WireGuardProviderFieldError("privateKey", null, "invalid_key",
                    "Invalid WireGuard key."));
        }
        if (profile.getPublicKey() != null && !WIREGUARD_KEY.matcher(profile.getPublicKey()).matches()) {
            errors.add(new WireGuardProviderFieldError("publicKey", null, "invalid_key",
                    "Invalid WireGuard key."));
        }

        List<String> addresses = new ArrayList<>();
        Set<String> seenAddresses = new HashSet<>();
        int maxAddresses = profile.getAddresses().size();
        if (maxAddresses == 0) {
            errors.add(new WireGuardProviderFieldError("addresses", null, "addresses_required",
                    "At least one tunnel address is required."));
        } else if (maxAddresses > MAX_ADDRESSES) {
            errors.add(new WireGuardProviderFieldError("addresses", null, "addresses_too_many",
                    "At most " + MAX_ADDRESSES + " tunnel addresses are supported."));
        }
        int addrIndex = 0;
        for (String raw : profile.getAddresses()) {
            String field = "addresses[" + addrIndex + "]";
            addrIndex++;
            String canonical = canonicalizeTunnelAddress(raw, field, errors);
            if (canonical != null && seenAddresses.add(canonical)) {
                addresses.add(canonical);
            }
        }
        profile.setAddresses(addresses);

        List<String> dnsServers = new ArrayList<>();
        Set<String> seenDns = new HashSet<>();
        if (profile.getDnsServers().size() > MAX_DNS_SERVERS) {
            errors.add(new WireGuardProviderFieldError("dnsServers", null, "dns_servers_too_many",
                    "At most " + MAX_DNS_SERVERS + " DNS servers are supported."));
        }
        int dnsIndex = 0;
        for (String raw : profile.getDnsServers()) {
            String field = "dnsServers[" + dnsIndex + "]";
            dnsIndex++;
            String canonical = canonicalizeDnsServer(raw, field, errors);
            if (canonical != null && seenDns.add(canonical)) {
                dnsServers.add(canonical);
            }
        }
        profile.setDnsServers(dnsServers);

        WireGuardProviderDnsMode dnsMode = profile.getDnsMode();
        if (dnsMode == null) {
            dnsMode = dnsServers.isEmpty() ? WireGuardProviderDnsMode.DEFAULT : WireGuardProviderDnsMode.PROFILE;
        }
        if (dnsMode == WireGuardProviderDnsMode.PROFILE && dnsServers.isEmpty()) {
            errors.add(new WireGuardProviderFieldError("dnsServers", null, "dns_servers_required",
                    "PROFILE DNS mode requires at least one DNS server."));
        }
        if (dnsMode == WireGuardProviderDnsMode.DEFAULT && !dnsServers.isEmpty()) {
            errors.add(new WireGuardProviderFieldError("dnsMode", null, "dns_mode_inconsistent",
                    "DEFAULT DNS mode must not carry profile DNS servers."));
        }
        profile.setDnsMode(dnsMode);

        if (profile.getMtu() != null) {
            int mtu = profile.getMtu();
            if (mtu < MIN_MTU || mtu > MAX_MTU) {
                errors.add(new WireGuardProviderFieldError("mtu", null, "mtu_out_of_range",
                        "MTU must be between " + MIN_MTU + " and " + MAX_MTU + "."));
            }
        }

        WireGuardProviderRoutingMode routingMode = profile.getRoutingMode();
        if (routingMode == null) {
            routingMode = WireGuardProviderRoutingMode.FULL_TUNNEL;
        }
        profile.setRoutingMode(routingMode);
        List<String> customInput = profile.getCustomAllowedIps();
        List<String> customCanonical = new ArrayList<>();
        if (routingMode == WireGuardProviderRoutingMode.CUSTOM) {
            customCanonical = validateCustomRoutes(customInput, errors);
        } else if (!customInput.isEmpty()) {
            errors.add(new WireGuardProviderFieldError("customAllowedIps", null, "custom_routes_not_allowed",
                    "customAllowedIps must be empty unless routingMode is CUSTOM."));
        }
        profile.setCustomAllowedIps(customCanonical);

        List<WireGuardProviderPeer> peers = new ArrayList<>();
        Set<String> peerKeys = new HashSet<>();
        if (profile.getPeers().size() < 1 || profile.getPeers().size() > MAX_PEERS) {
            errors.add(new WireGuardProviderFieldError("peers", null, "peer_count_invalid",
                    "A profile must contain between 1 and " + MAX_PEERS + " peers."));
        }
        int peerIndex = 0;
        for (WireGuardProviderPeer peer : profile.getPeers()) {
            String prefix = "peers[" + peerIndex + "]";
            peerIndex++;
            if (peer == null) {
                errors.add(new WireGuardProviderFieldError(prefix, null, "peer_required",
                        "Peer is required."));
                continue;
            }
            if (peer.getPublicKey() == null || !WIREGUARD_KEY.matcher(peer.getPublicKey()).matches()) {
                errors.add(new WireGuardProviderFieldError(prefix + ".publicKey", null, "invalid_key",
                        "Invalid WireGuard key."));
            } else if (!peerKeys.add(peer.getPublicKey())) {
                errors.add(new WireGuardProviderFieldError(prefix + ".publicKey", null, "duplicate_public_key",
                        "Duplicate peer public key."));
            }
            if (peer.getPresharedKey() != null
                    && !WIREGUARD_KEY.matcher(peer.getPresharedKey()).matches()) {
                errors.add(new WireGuardProviderFieldError(prefix + ".presharedKey", null, "invalid_key",
                        "Invalid WireGuard key."));
            }
            try {
                String endpoint = WireGuardEndpointValidator.requireValidHost(peer.getEndpoint(),
                        WireGuardEndpointType.FIXED_IP);
                peer.setEndpoint(endpoint);
            } catch (IllegalArgumentException e) {
                errors.add(new WireGuardProviderFieldError(prefix + ".endpoint", null, "invalid_endpoint",
                        "Invalid endpoint host."));
            }
            if (peer.getPort() < 1 || peer.getPort() > 65535) {
                errors.add(new WireGuardProviderFieldError(prefix + ".port", null, "invalid_port",
                        "Endpoint port must be between 1 and 65535."));
            }
            if (peer.getPersistentKeepalive() < 0 || peer.getPersistentKeepalive() > 65535) {
                errors.add(new WireGuardProviderFieldError(prefix + ".persistentKeepalive", null,
                        "invalid_keepalive", "PersistentKeepalive must be between 0 and 65535."));
            }
            peers.add(peer);
        }
        profile.setPeers(peers);

        Set<String> deviceIds = new LinkedHashSet<>();
        for (String deviceId : profile.getDeviceIds()) {
            if (deviceId == null || deviceId.trim().isEmpty()) {
                errors.add(new WireGuardProviderFieldError("deviceIds", null, "invalid_device_id",
                        "Device id must not be empty."));
            } else if (hasControlCharacters(deviceId)) {
                errors.add(new WireGuardProviderFieldError("deviceIds", null, "invalid_device_id",
                        "Device id must not contain control characters."));
            } else {
                deviceIds.add(deviceId.trim());
            }
        }
        profile.setDeviceIds(deviceIds);
    }

    private List<String> validateCustomRoutes(List<String> input, List<WireGuardProviderFieldError> errors) {
        List<String> raw = input == null ? List.of() : input;
        if (raw.isEmpty()) {
            errors.add(new WireGuardProviderFieldError("customAllowedIps", null, "custom_routes_required",
                    "CUSTOM routing requires at least one CIDR."));
            return new ArrayList<>();
        }
        if (raw.size() > WireGuardCustomRouteValidator.MAX_ENTRIES) {
            errors.add(new WireGuardProviderFieldError("customAllowedIps", null, "custom_routes_too_many",
                    "CUSTOM routing supports at most " + WireGuardCustomRouteValidator.MAX_ENTRIES + " entries."));
            return new ArrayList<>();
        }
        long totalChars = 0;
        Set<String> canonical = new LinkedHashSet<>();
        int index = 0;
        for (String entry : raw) {
            String field = "customAllowedIps[" + index + "]";
            index++;
            if (entry == null) {
                errors.add(new WireGuardProviderFieldError(field, null, "invalid_cidr",
                        "CIDR must not be null."));
                continue;
            }
            totalChars += entry.length();
            if (totalChars > WireGuardCustomRouteValidator.MAX_INPUT_CHARS) {
                errors.add(new WireGuardProviderFieldError("customAllowedIps", null, "custom_routes_too_long",
                        "CUSTOM routing exceeds " + WireGuardCustomRouteValidator.MAX_INPUT_CHARS
                                + " input characters."));
                return new ArrayList<>();
            }
            if (hasControlCharacters(entry)) {
                errors.add(new WireGuardProviderFieldError(field, null, "invalid_cidr",
                        "CIDR must not contain control characters."));
                continue;
            }
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                errors.add(new WireGuardProviderFieldError(field, null, "invalid_cidr",
                        "CIDR must not be empty."));
                continue;
            }
            try {
                canonical.add(WireGuardCustomRouteValidator.canonicalize(trimmed));
            } catch (IllegalArgumentException e) {
                errors.add(new WireGuardProviderFieldError(field, null, "invalid_cidr",
                        "Invalid IPv4 or IPv6 CIDR."));
            }
        }
        if (canonical.contains("0.0.0.0/0")) {
            errors.add(new WireGuardProviderFieldError("customAllowedIps", null, "ambiguous_full_tunnel",
                    "0.0.0.0/0 is only valid in FULL_TUNNEL routing mode."));
        }
        return new ArrayList<>(canonical);
    }

    public String canonicalizeTunnelAddress(String raw, String field,
                                            List<WireGuardProviderFieldError> errors) {
        if (raw == null) {
            errors.add(new WireGuardProviderFieldError(field, null, "invalid_address",
                    "Tunnel address must not be null."));
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || hasControlCharacters(trimmed) || trimmed.chars().anyMatch(Character::isWhitespace)) {
            errors.add(new WireGuardProviderFieldError(field, null, "invalid_address",
                    "Tunnel address must not contain whitespace or control characters."));
            return null;
        }
        try {
            if (trimmed.indexOf(':') >= 0) {
                Ipv6Cidr cidr = Ipv6Cidr.parse(trimmed);
                if (cidr.getPrefixLength() != 128) {
                    errors.add(new WireGuardProviderFieldError(field, null, "host_prefix_required",
                            "IPv6 tunnel address must use a /128 host prefix."));
                    return null;
                }
                String address = cidr.getNetworkAddress();
                if (isUnsupportedIpv6Host(address)) {
                    errors.add(new WireGuardProviderFieldError(field, null, "unsupported_address",
                            "Tunnel address must not be unspecified, loopback, link-local or multicast."));
                    return null;
                }
                return address + "/128";
            }
            Ipv4Cidr cidr = Ipv4Cidr.parse(trimmed);
            if (cidr.getPrefixLength() != 32) {
                errors.add(new WireGuardProviderFieldError(field, null, "host_prefix_required",
                        "IPv4 tunnel address must use a /32 host prefix."));
                return null;
            }
            String address = cidr.getNetworkAddress();
            if (isUnsupportedIpv4Host(address)) {
                errors.add(new WireGuardProviderFieldError(field, null, "unsupported_address",
                        "Tunnel address must not be unspecified, loopback, link-local, multicast or broadcast."));
                return null;
            }
            return address + "/32";
        } catch (IllegalArgumentException e) {
            errors.add(new WireGuardProviderFieldError(field, null, "invalid_address",
                    "Invalid tunnel address."));
            return null;
        }
    }

    public String canonicalizeDnsServer(String raw, String field,
                                        List<WireGuardProviderFieldError> errors) {
        if (raw == null) {
            errors.add(new WireGuardProviderFieldError(field, null, "invalid_dns_server",
                    "DNS server must not be null."));
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || hasControlCharacters(trimmed)
                || trimmed.chars().anyMatch(Character::isWhitespace)
                || trimmed.indexOf('/') >= 0 || trimmed.indexOf('%') >= 0
                || trimmed.indexOf('[') >= 0 || trimmed.indexOf(']') >= 0) {
            errors.add(new WireGuardProviderFieldError(field, null, "invalid_dns_server",
                    "DNS server must be an IPv4 or IPv6 literal without prefix or zone id."));
            return null;
        }
        try {
            if (trimmed.indexOf(':') >= 0) {
                return Ipv6Cidr.parse(trimmed + "/128").getNetworkAddress();
            }
            return Ipv4Cidr.parse(trimmed + "/32").getNetworkAddress();
        } catch (IllegalArgumentException e) {
            errors.add(new WireGuardProviderFieldError(field, null, "invalid_dns_server",
                    "DNS server must be an IPv4 or IPv6 literal."));
            return null;
        }
    }

    private boolean isUnsupportedIpv4Host(String address) {
        return address.equals("0.0.0.0")
                || address.startsWith("127.")
                || address.startsWith("169.254.")
                || address.equals("255.255.255.255")
                || isIpv4MulticastOrReserved(address);
    }

    private boolean isIpv4MulticastOrReserved(String address) {
        String[] parts = address.split("\\.");
        if (parts.length != 4) {
            return true;
        }
        try {
            int first = Integer.parseInt(parts[0]);
            return first >= 224;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private boolean isUnsupportedIpv6Host(String address) {
        return address.equals("::") || address.equals("::1")
                || address.startsWith("fe8") || address.startsWith("fe9")
                || address.startsWith("fea") || address.startsWith("feb")
                || address.startsWith("ff");
    }

    private boolean hasControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    public static int effectiveMtu(WireGuardProviderProfile profile) {
        if (profile == null) {
            return DEFAULT_MTU_IPV4;
        }
        if (profile.getMtu() != null) {
            return profile.getMtu();
        }
        return hasIpv6Address(profile) || hasIpv6DefaultRoute(profile) ? DEFAULT_MTU_IPV6 : DEFAULT_MTU_IPV4;
    }

    public static boolean hasIpv6Address(WireGuardProviderProfile profile) {
        if (profile == null) {
            return false;
        }
        for (String address : profile.getAddresses()) {
            if (address != null && address.indexOf(':') >= 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasIpv6DefaultRoute(WireGuardProviderProfile profile) {
        if (profile == null) {
            return false;
        }
        if (profile.getRoutingMode() == WireGuardProviderRoutingMode.FULL_TUNNEL) {
            return hasIpv6Address(profile);
        }
        if (profile.getRoutingMode() == WireGuardProviderRoutingMode.CUSTOM) {
            for (String cidr : profile.getCustomAllowedIps()) {
                if ("::/0".equals(cidr)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static List<String> effectiveAllowedIps(WireGuardProviderProfile profile) {
        List<String> result = new ArrayList<>();
        if (profile == null) {
            return result;
        }
        WireGuardProviderRoutingMode mode = profile.getRoutingMode();
        boolean ipv6 = hasIpv6Address(profile);
        if (mode == WireGuardProviderRoutingMode.FULL_TUNNEL) {
            result.add("0.0.0.0/0");
            if (ipv6) {
                result.add("::/0");
            }
        } else if (mode == WireGuardProviderRoutingMode.LAN_ONLY) {
            result.addAll(LAN_ONLY_IPV4);
            if (ipv6) {
                result.addAll(LAN_ONLY_IPV6);
            }
        } else {
            result.addAll(profile.getCustomAllowedIps());
        }
        return result;
    }

    public static List<String> effectiveIpv4AllowedIps(WireGuardProviderProfile profile) {
        List<String> result = new ArrayList<>();
        for (String cidr : effectiveAllowedIps(profile)) {
            if (cidr != null && cidr.indexOf(':') < 0) {
                result.add(cidr);
            }
        }
        return result;
    }

    public static List<String> effectiveIpv6AllowedIps(WireGuardProviderProfile profile) {
        List<String> result = new ArrayList<>();
        for (String cidr : effectiveAllowedIps(profile)) {
            if (cidr != null && cidr.indexOf(':') >= 0) {
                result.add(cidr);
            }
        }
        return result;
    }

    public static boolean hasIpv6RuntimeRequirement(WireGuardProviderProfile profile) {
        if (profile == null) {
            return false;
        }
        if (hasIpv6Address(profile)) {
            return true;
        }
        for (String cidr : effectiveAllowedIps(profile)) {
            if (cidr != null && cidr.indexOf(':') >= 0) {
                return true;
            }
        }
        return false;
    }

    public static String formatEndpoint(WireGuardProviderPeer peer) {
        if (peer == null) {
            return null;
        }
        String host = peer.getEndpoint();
        if (host != null && host.indexOf(':') >= 0) {
            host = "[" + host + "]";
        }
        return host + ":" + peer.getPort();
    }

    public static List<String> lanOnlyIpv4() {
        return new ArrayList<>(LAN_ONLY_IPV4);
    }

    public static List<String> lanOnlyIpv6() {
        return new ArrayList<>(LAN_ONLY_IPV6);
    }

    private static String textOrNull(JsonNode node, String field, List<WireGuardProviderFieldError> errors) {
        return textOrNull(node, field, errors, "");
    }

    private static String textOrNull(JsonNode node, String field, List<WireGuardProviderFieldError> errors,
                                     String prefix) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            errors.add(new WireGuardProviderFieldError(prefix + field, null, "invalid_type",
                    field + " must be a string."));
            return null;
        }
        return value.asText();
    }

    private static boolean boolOrDefault(JsonNode node, String field, boolean defaultValue,
                                         List<WireGuardProviderFieldError> errors) {
        return boolOrDefault(node, field, defaultValue, errors, "");
    }

    private static boolean boolOrDefault(JsonNode node, String field, boolean defaultValue,
                                         List<WireGuardProviderFieldError> errors, String prefix) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        if (!value.isBoolean()) {
            errors.add(new WireGuardProviderFieldError(prefix + field, null, "invalid_type",
                    field + " must be a boolean."));
            return defaultValue;
        }
        return value.asBoolean();
    }

    private static List<String> stringList(JsonNode node, String field,
                                           List<WireGuardProviderFieldError> errors) {
        List<String> result = new ArrayList<>();
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return result;
        }
        if (!value.isArray()) {
            return result;
        }
        int index = 0;
        for (JsonNode element : value) {
            if (element == null || !element.isTextual()) {
                errors.add(new WireGuardProviderFieldError(field + "[" + index + "]", null, "invalid_type",
                        field + " entries must be strings."));
            } else {
                result.add(element.asText());
            }
            index++;
        }
        return result;
    }

    public static boolean isValidWireGuardKey(String key) {
        return key != null && WIREGUARD_KEY.matcher(key).matches();
    }

    public static String normalizeEndpointHost(String host) {
        return WireGuardEndpointValidator.requireValidHost(host, WireGuardEndpointType.FIXED_IP)
                .toLowerCase(Locale.ROOT);
    }
}
