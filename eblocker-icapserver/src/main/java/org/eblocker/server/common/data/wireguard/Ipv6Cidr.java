package org.eblocker.server.common.data.wireguard;

import com.google.common.net.InetAddresses;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable IPv6 CIDR value object. Parsing is literal-only (no DNS, no zone
 * identifiers, no brackets), accepts prefix lengths 0-128 and canonicalizes
 * host bits plus RFC 5952 textual form (lowercase, longest zero run compressed).
 */
public final class Ipv6Cidr {

    private static final Pattern PREFIX = Pattern.compile("(0|[1-9][0-9]{0,2})");
    private static final int BYTE_LENGTH = 16;
    private static final int BIT_LENGTH = 128;

    private final byte[] network;
    private final int prefixLength;
    private final String canonical;

    private Ipv6Cidr(byte[] network, int prefixLength) {
        this.network = network;
        this.prefixLength = prefixLength;
        this.canonical = format(network) + "/" + prefixLength;
    }

    public static Ipv6Cidr parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("IPv6 CIDR is required.");
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("IPv6 CIDR is required.");
        }
        String normalized = value;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                throw new IllegalArgumentException("IPv6 CIDR contains invalid characters.");
            }
        }
        if (normalized.indexOf('%') >= 0 || normalized.indexOf('[') >= 0 || normalized.indexOf(']') >= 0) {
            throw new IllegalArgumentException("IPv6 CIDR must not contain zone identifiers or brackets.");
        }
        int slash = normalized.indexOf('/');
        if (slash <= 0 || slash != normalized.lastIndexOf('/') || slash == normalized.length() - 1) {
            throw new IllegalArgumentException("IPv6 CIDR must contain exactly one prefix length.");
        }
        String addressPart = normalized.substring(0, slash);
        String prefixPart = normalized.substring(slash + 1);
        if (!PREFIX.matcher(prefixPart).matches()) {
            throw new IllegalArgumentException("IPv6 CIDR prefix length is invalid.");
        }
        int prefixLength = Integer.parseInt(prefixPart);
        if (prefixLength < 0 || prefixLength > BIT_LENGTH) {
            throw new IllegalArgumentException("IPv6 CIDR prefix length must be between 0 and 128.");
        }
        byte[] bytes = parseAddress(addressPart);
        return new Ipv6Cidr(mask(bytes, prefixLength), prefixLength);
    }

    private static byte[] parseAddress(String addressPart) {
        if (addressPart.indexOf(':') < 0) {
            throw new IllegalArgumentException("IPv6 CIDR address is invalid.");
        }
        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(addressPart);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("IPv6 CIDR address is invalid.", e);
        }
        if (!(parsed instanceof Inet6Address)) {
            throw new IllegalArgumentException("IPv6 CIDR address is invalid.");
        }
        byte[] bytes = parsed.getAddress();
        if (bytes == null || bytes.length != BYTE_LENGTH) {
            throw new IllegalArgumentException("IPv6 CIDR address is invalid.");
        }
        return bytes;
    }

    private static byte[] mask(byte[] address, int prefixLength) {
        byte[] result = Arrays.copyOf(address, BYTE_LENGTH);
        int fullBytes = prefixLength / 8;
        int remainingBits = prefixLength % 8;
        if (remainingBits > 0) {
            int keepMask = 0xFF << (8 - remainingBits);
            result[fullBytes] = (byte) (result[fullBytes] & keepMask);
            fullBytes++;
        }
        for (int i = fullBytes; i < BYTE_LENGTH; i++) {
            result[i] = 0;
        }
        return result;
    }

    private static String format(byte[] bytes) {
        int[] groups = new int[8];
        for (int i = 0; i < groups.length; i++) {
            groups[i] = ((bytes[i * 2] & 0xFF) << 8) | (bytes[i * 2 + 1] & 0xFF);
        }
        int bestStart = -1;
        int bestLength = 0;
        int currentStart = -1;
        int currentLength = 0;
        for (int i = 0; i < groups.length; i++) {
            if (groups[i] == 0) {
                if (currentStart < 0) {
                    currentStart = i;
                    currentLength = 1;
                } else {
                    currentLength++;
                }
                if (currentLength > bestLength) {
                    bestStart = currentStart;
                    bestLength = currentLength;
                }
            } else {
                currentStart = -1;
                currentLength = 0;
            }
        }
        if (bestLength < 2) {
            bestStart = -1;
            bestLength = 0;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < groups.length; i++) {
            if (i == bestStart) {
                out.append("::");
                i += bestLength - 1;
            } else {
                if (i > 0 && out.length() > 0 && out.charAt(out.length() - 1) != ':') {
                    out.append(':');
                }
                out.append(Integer.toHexString(groups[i]));
            }
        }
        return out.toString();
    }

    public int getPrefixLength() {
        return prefixLength;
    }

    public String getNetworkAddress() {
        return format(network);
    }

    /**
     * Returns true when the two prefixes share at least one address.
     */
    public boolean overlaps(Ipv6Cidr other) {
        if (other == null) {
            return false;
        }
        int sharedBits = Math.min(prefixLength, other.prefixLength);
        int fullBytes = sharedBits / 8;
        int remainingBits = sharedBits % 8;
        for (int i = 0; i < fullBytes; i++) {
            if (network[i] != other.network[i]) {
                return false;
            }
        }
        if (remainingBits > 0) {
            int mask = (0xFF << (8 - remainingBits)) & 0xFF;
            return (network[fullBytes] & mask) == (other.network[fullBytes] & mask);
        }
        return true;
    }

    /**
     * Returns true when the literal IPv6 address is inside this prefix.
     */
    public boolean containsAddress(String address) {
        if (address == null) {
            return false;
        }
        try {
            byte[] bytes = parseAddress(address.trim());
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (network[i] != bytes[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (network[fullBytes] & mask) == (bytes[fullBytes] & mask);
            }
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public String toString() {
        return canonical;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Ipv6Cidr)) {
            return false;
        }
        Ipv6Cidr cidr = (Ipv6Cidr) other;
        return prefixLength == cidr.prefixLength && Arrays.equals(network, cidr.network);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(network) + prefixLength;
    }
}
