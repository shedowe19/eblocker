package org.eblocker.server.common.network;

import com.google.inject.ImplementedBy;

import java.util.List;

/**
 * Read-only host facts used by the provider preflight. Replaced by mocks in
 * unit tests; never mutates host state.
 */
@ImplementedBy(WireGuardProviderSystemProbeImpl.class)
public interface WireGuardProviderSystemProbe {

    /**
     * Resolves an endpoint host to canonical IPv4/IPv6 literal strings via the
     * system resolver. Returns an empty list when resolution fails.
     */
    List<String> resolveHost(String host);

    /**
     * True when {@code ip route get <address>} selects the WAN interface
     * (never {@code wg1}) for the given literal address.
     */
    boolean isWanRoutable(String address);

    boolean isKernelModuleAvailable();

    boolean areToolsAvailable();
}
