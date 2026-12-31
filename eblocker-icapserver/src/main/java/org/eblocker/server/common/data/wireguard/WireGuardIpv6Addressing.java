package org.eblocker.server.common.data.wireguard;

import com.google.common.net.InetAddresses;

import java.net.InetAddress;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure helpers for the Full mode IPv6 tunnel addressing scheme.
 *
 * The per-install ULA prefix is a local-use /64 from {@code fd00::/8}
 * ({@code fd} set), generated once by the root helper and persisted in
 * {@code /etc/wireguard/wg0.ip6}. The server uses {@code <ula>::1/64}; each
 * peer uses {@code <ula>::<n>/128} with the same host number {@code n} as its
 * IPv4 tunnel address {@code 10.13.13.n/32} (n = 2..254).
 */
public final class WireGuardIpv6Addressing {

    public static final int ULA_PREFIX_LENGTH = 64;
    public static final int SERVER_HOST = 1;
    public static final int FIRST_PEER_HOST = 2;
    public static final int LAST_PEER_HOST = 254;

    private static final Pattern IPV4_PEER = Pattern.compile(
            "^10\\.13\\.13\\.([2-9]|[1-9][0-9]|1[0-9]{2}|2[0-4][0-9]|25[0-4])/32$");

    private WireGuardIpv6Addressing() {
    }

    /**
     * Parses and validates a persisted ULA /64 prefix. Requires a canonical
     * unique-local prefix with the locally assigned {@code fd} bit set.
     */
    public static Ipv6Cidr parseUlaPrefix(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard IPv6 ULA prefix is required.");
        }
        String trimmed = value.trim();
        if (!trimmed.equals(value)) {
            throw new IllegalArgumentException("WireGuard IPv6 ULA prefix must not contain whitespace.");
        }
        Ipv6Cidr cidr = Ipv6Cidr.parse(trimmed);
        if (cidr.getPrefixLength() != ULA_PREFIX_LENGTH) {
            throw new IllegalArgumentException("WireGuard IPv6 ULA prefix must be a /64.");
        }
        byte[] network = parseBytes(cidr.getNetworkAddress());
        int slash = trimmed.indexOf('/');
        byte[] supplied = parseBytes(trimmed.substring(0, slash));
        for (int i = 0; i < supplied.length; i++) {
            if (supplied[i] != network[i]) {
                throw new IllegalArgumentException("WireGuard IPv6 ULA prefix must be in network form.");
            }
        }
        if ((network[0] & 0xFF) != 0xFD) {
            throw new IllegalArgumentException("WireGuard IPv6 ULA prefix must use fd00::/8.");
        }
        return cidr;
    }

    public static boolean isValidUlaPrefix(String value) {
        try {
            parseUlaPrefix(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static String canonicalUlaPrefix(String value) {
        return parseUlaPrefix(value).toString();
    }

    public static String serverAddress(String ulaPrefix) {
        return address(ulaPrefix, SERVER_HOST);
    }

    public static String serverAddressCidr(String ulaPrefix) {
        return serverAddress(ulaPrefix) + "/" + ULA_PREFIX_LENGTH;
    }

    public static String peerAddress(String ulaPrefix, int host) {
        if (host < FIRST_PEER_HOST || host > LAST_PEER_HOST) {
            throw new IllegalArgumentException("WireGuard IPv6 peer host number must be between 2 and 254.");
        }
        return address(ulaPrefix, host);
    }

    public static String peerAddressCidr(String ulaPrefix, int host) {
        return peerAddress(ulaPrefix, host) + "/128";
    }

    private static String address(String ulaPrefix, int host) {
        Ipv6Cidr cidr = parseUlaPrefix(ulaPrefix);
        byte[] bytes = parseBytes(cidr.getNetworkAddress());
        bytes[15] = (byte) host;
        try {
            return InetAddresses.toAddrString(InetAddress.getByAddress(bytes));
        } catch (Exception e) {
            throw new IllegalArgumentException("Could not build WireGuard IPv6 address.", e);
        }
    }

    /**
     * Returns the host number of a canonical {@code 10.13.13.n/32} peer
     * address, or -1 if the address is not a valid peer tunnel address.
     */
    public static int ipv4PeerHost(String allowedIp) {
        if (allowedIp == null) {
            return -1;
        }
        Matcher matcher = IPV4_PEER.matcher(allowedIp);
        if (!matcher.matches()) {
            return -1;
        }
        return Integer.parseInt(matcher.group(1));
    }

    public static boolean isValidIpv4PeerAddress(String allowedIp) {
        return ipv4PeerHost(allowedIp) >= 0;
    }

    /**
     * True when the given value is the canonical /128 peer address matching
     * the ULA prefix and the IPv4 peer host number.
     */
    public static boolean isPeerIpv6For(String ipv6Cidr, String ulaPrefix, int host) {
        if (ipv6Cidr == null || host < FIRST_PEER_HOST || host > LAST_PEER_HOST) {
            return false;
        }
        try {
            return peerAddressCidr(ulaPrefix, host).equals(ipv6Cidr);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static boolean isPeerIpv6ForIpv4(String ipv6Cidr, String ulaPrefix, String allowedIpv4) {
        int host = ipv4PeerHost(allowedIpv4);
        return host >= 0 && isPeerIpv6For(ipv6Cidr, ulaPrefix, host);
    }

    /**
     * Extracts the /64 network prefix from a canonical peer /128 address.
     */
    public static String ulaPrefixFromPeerCidr(String peerCidr) {
        if (peerCidr == null || peerCidr.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard IPv6 peer address is required.");
        }
        Ipv6Cidr cidr = Ipv6Cidr.parse(peerCidr);
        if (cidr.getPrefixLength() != 128) {
            throw new IllegalArgumentException("WireGuard IPv6 peer address must be a /128.");
        }
        byte[] bytes = parseBytes(cidr.getNetworkAddress());
        for (int i = 8; i < bytes.length; i++) {
            bytes[i] = 0;
        }
        try {
            String network = InetAddresses.toAddrString(InetAddress.getByAddress(bytes));
            return canonicalUlaPrefix(network + "/64");
        } catch (Exception e) {
            throw new IllegalArgumentException("Could not derive WireGuard IPv6 ULA prefix.", e);
        }
    }

    private static byte[] parseBytes(String address) {
        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(address);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid WireGuard IPv6 address.", e);
        }
        byte[] bytes = parsed.getAddress();
        if (bytes == null || bytes.length != 16) {
            throw new IllegalArgumentException("Invalid WireGuard IPv6 address.");
        }
        return bytes;
    }
}
