package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves per-peer routing policies into the client AllowedIPs for the
 * generated WireGuard configuration.
 *
 * FULL_TUNNEL and LAN_ONLY are static policies; CUSTOM uses persisted
 * canonical CIDRs. Invalid legacy stored policies fall back to FULL_TUNNEL.
 *
 * Phase 2a keeps IPv6 routes inert: the active resolver returns only IPv4
 * CIDRs because the IPv6 tunnel, ULA address and NAT66 are Phase 2b. The
 * dual-stack policy including IPv6 CIDRs is available through the
 * ipv6TunnelActive flag so Phase 2b only has to activate it.
 */
public final class WireGuardClientRouteResolver {

    public static final String FULL_TUNNEL_IPV4 = "0.0.0.0/0";
    public static final String FULL_TUNNEL_IPV6 = "::/0";

    private static final List<String> LAN_ONLY_IPV4 = List.of(
            "192.168.0.0/16",
            "172.16.0.0/12",
            "10.0.0.0/8",
            "169.254.0.0/16");

    private static final List<String> LAN_ONLY_IPV6 = List.of(
            "fc00::/7",
            "fe80::/10");

    private WireGuardClientRouteResolver() {
    }

    public static List<String> lanOnlyIpv4Routes() {
        return new ArrayList<>(LAN_ONLY_IPV4);
    }

    public static List<String> lanOnlyIpv6Routes() {
        return new ArrayList<>(LAN_ONLY_IPV6);
    }

    public static List<String> liteAllowedIps() {
        return List.of(FULL_TUNNEL_IPV4);
    }

    /**
     * Resolves the stored peer policy, replacing invalid legacy values with
     * FULL_TUNNEL. IPv6 is not active in Phase 2a.
     */
    public static List<String> resolveAllowedIpsForPeer(WireGuardPeer peer, boolean fullRoutingActive) {
        return resolveAllowedIpsForPeer(peer, fullRoutingActive, false);
    }

    public static List<String> resolveAllowedIpsForPeer(WireGuardPeer peer,
                                                        boolean fullRoutingActive,
                                                        boolean ipv6TunnelActive) {
        if (!fullRoutingActive || peer == null) {
            return liteAllowedIps();
        }
        return resolveAllowedIps(peer.getTunnelMode(), peer.getCustomAllowedIps(), ipv6TunnelActive);
    }

    /**
     * Phase 2a active resolution (IPv4 only).
     */
    public static List<String> resolveAllowedIps(WireGuardTunnelMode mode, List<String> customAllowedIps) {
        return resolveAllowedIps(mode, customAllowedIps, false);
    }

    public static List<String> resolveAllowedIps(WireGuardTunnelMode mode,
                                                 List<String> customAllowedIps,
                                                 boolean ipv6TunnelActive) {
        SanitizedPolicy policy = sanitize(mode, customAllowedIps);
        switch (policy.mode) {
            case FULL_TUNNEL:
                List<String> full = new ArrayList<>();
                full.add(FULL_TUNNEL_IPV4);
                if (ipv6TunnelActive) {
                    full.add(FULL_TUNNEL_IPV6);
                }
                return full;
            case LAN_ONLY:
                List<String> lan = new ArrayList<>(LAN_ONLY_IPV4);
                if (ipv6TunnelActive) {
                    lan.addAll(LAN_ONLY_IPV6);
                }
                return lan;
            case CUSTOM:
                List<String> custom = ipv6TunnelActive
                        ? new ArrayList<>(policy.customAllowedIps)
                        : WireGuardCustomRouteValidator.ipv4Entries(policy.customAllowedIps);
                if (custom.isEmpty()) {
                    return new ArrayList<>(List.of(FULL_TUNNEL_IPV4));
                }
                return custom;
            default:
                return new ArrayList<>(List.of(FULL_TUNNEL_IPV4));
        }
    }

    /**
     * Returns the validated persisted tunnel mode (invalid legacy values read
     * as FULL_TUNNEL).
     */
    public static WireGuardTunnelMode effectiveMode(WireGuardTunnelMode mode, List<String> customAllowedIps) {
        return sanitize(mode, customAllowedIps).mode;
    }

    /**
     * Returns the canonical persisted custom CIDRs for the effective policy
     * (empty unless the effective mode is CUSTOM).
     */
    public static List<String> effectiveCustomAllowedIps(WireGuardTunnelMode mode, List<String> customAllowedIps) {
        SanitizedPolicy policy = sanitize(mode, customAllowedIps);
        return new ArrayList<>(policy.customAllowedIps);
    }

    private static SanitizedPolicy sanitize(WireGuardTunnelMode mode, List<String> customAllowedIps) {
        WireGuardTunnelMode effectiveMode = mode == null ? WireGuardTunnelMode.FULL_TUNNEL : mode;
        List<String> custom = customAllowedIps == null ? List.of() : customAllowedIps;
        if (effectiveMode == WireGuardTunnelMode.CUSTOM) {
            try {
                List<String> normalized = WireGuardCustomRouteValidator.validateAndNormalize(
                        WireGuardTunnelMode.CUSTOM, custom);
                return new SanitizedPolicy(WireGuardTunnelMode.CUSTOM, normalized);
            } catch (IllegalArgumentException e) {
                return new SanitizedPolicy(WireGuardTunnelMode.FULL_TUNNEL, List.of());
            }
        }
        if (!custom.isEmpty()) {
            return new SanitizedPolicy(WireGuardTunnelMode.FULL_TUNNEL, List.of());
        }
        return new SanitizedPolicy(effectiveMode, List.of());
    }

    private static final class SanitizedPolicy {
        private final WireGuardTunnelMode mode;
        private final List<String> customAllowedIps;

        private SanitizedPolicy(WireGuardTunnelMode mode, List<String> customAllowedIps) {
            this.mode = mode;
            this.customAllowedIps = customAllowedIps;
        }
    }
}
