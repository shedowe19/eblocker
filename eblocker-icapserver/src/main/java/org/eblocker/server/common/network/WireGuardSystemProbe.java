package org.eblocker.server.common.network;

import com.google.inject.ImplementedBy;

/**
 * Read-only host facts for the WireGuard preflight report. Kept behind an
 * interface so preflight logic is testable without touching host network
 * configuration.
 */
@ImplementedBy(WireGuardSystemProbeImpl.class)
public interface WireGuardSystemProbe {

    boolean isIpv4DefaultRoutePresent();

    boolean isIpv6ForwardingEnabled();

    boolean isIp6TablesNatAvailable();

    boolean isWireGuardConfigDirPresent();

    /**
     * Reads the persisted ULA /64 prefix from /etc/wireguard/wg0.ip6 without
     * modifying it. Returns null when missing or unreadable.
     */
    String readWireGuardIpv6Prefix();

    /**
     * True when the local eBlocker DNS listener on port 5300 accepts TCP
     * connections.
     */
    boolean isLocalDnsListenerReachable();
}
