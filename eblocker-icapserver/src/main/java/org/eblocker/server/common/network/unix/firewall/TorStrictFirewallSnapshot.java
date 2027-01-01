package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.tor.TorPathState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Immutable firewall view of strict Tor mode: global Tor path health state,
 * strict device source selectors and eBlocker destination addresses. Built
 * fresh per firewall generation so the first boot generation already sees
 * {@code UNKNOWN} (fail-closed).
 */
public final class TorStrictFirewallSnapshot {

    private final TorPathState state;
    private final List<String> ip4Addresses;
    private final List<String> ip6Addresses;
    private final List<String> macAddresses;
    private final List<String> eblockerIp4;
    private final List<String> eblockerIp6;

    public TorStrictFirewallSnapshot(TorPathState state,
                                     Collection<String> ip4Addresses,
                                     Collection<String> ip6Addresses,
                                     Collection<String> macAddresses,
                                     Collection<String> eblockerIp4,
                                     Collection<String> eblockerIp6) {
        this.state = state != null ? state : TorPathState.UNKNOWN;
        this.ip4Addresses = sorted(ip4Addresses);
        this.ip6Addresses = sorted(ip6Addresses);
        this.macAddresses = sorted(macAddresses);
        this.eblockerIp4 = sorted(eblockerIp4);
        this.eblockerIp6 = sorted(eblockerIp6);
    }

    public static TorStrictFirewallSnapshot empty() {
        return new TorStrictFirewallSnapshot(TorPathState.UNKNOWN,
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList());
    }

    private static List<String> sorted(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return Collections.emptyList();
        }
        TreeSet<String> result = new TreeSet<>();
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                result.add(value.trim());
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    public TorPathState getState() {
        return state;
    }

    public boolean isActive() {
        return state == TorPathState.ACTIVE;
    }

    public List<String> getIp4Addresses() {
        return ip4Addresses;
    }

    public List<String> getStrictIp4() {
        return ip4Addresses;
    }

    public List<String> getStrictIp6() {
        return ip6Addresses;
    }

    public List<String> getStrictMacs() {
        return macAddresses;
    }

    public List<String> getIp6Addresses() {
        return ip6Addresses;
    }

    public List<String> getMacAddresses() {
        return macAddresses;
    }

    public List<String> getEblockerIp4() {
        return eblockerIp4;
    }

    public List<String> getEblockerIp6() {
        return eblockerIp6;
    }

    public boolean hasStrictDevices() {
        return !ip4Addresses.isEmpty() || !ip6Addresses.isEmpty() || !macAddresses.isEmpty();
    }
}
