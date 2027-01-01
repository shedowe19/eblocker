package org.eblocker.server.common.data.wireguard;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable IPv4 CIDR value object. Parsing is strict (dotted-decimal
 * address, slash, prefix length 0-32) and canonicalizes host bits to the
 * network address.
 */
public final class Ipv4Cidr {

    private static final Pattern OCTET = Pattern.compile("(0|[1-9][0-9]{0,2})");
    private static final Pattern PREFIX = Pattern.compile("(0|[1-9][0-9]?)");

    private final int network;
    private final int prefixLength;
    private final String canonical;

    private Ipv4Cidr(int network, int prefixLength) {
        this.network = network;
        this.prefixLength = prefixLength;
        this.canonical = format(network) + "/" + prefixLength;
    }

    public static Ipv4Cidr parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("IPv4 CIDR is required.");
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("IPv4 CIDR is required.");
        }
        String normalized = value;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                throw new IllegalArgumentException("IPv4 CIDR contains invalid characters.");
            }
        }
        int slash = normalized.indexOf('/');
        if (slash <= 0 || slash != normalized.lastIndexOf('/') || slash == normalized.length() - 1) {
            throw new IllegalArgumentException("IPv4 CIDR must contain exactly one prefix length.");
        }
        String addressPart = normalized.substring(0, slash);
        String prefixPart = normalized.substring(slash + 1);
        if (!PREFIX.matcher(prefixPart).matches()) {
            throw new IllegalArgumentException("IPv4 CIDR prefix length is invalid.");
        }
        int prefixLength = Integer.parseInt(prefixPart);
        if (prefixLength < 0 || prefixLength > 32) {
            throw new IllegalArgumentException("IPv4 CIDR prefix length must be between 0 and 32.");
        }
        int address = parseAddress(addressPart);
        int mask = prefixLength == 0 ? 0 : (0xFFFFFFFF << (32 - prefixLength));
        return new Ipv4Cidr(address & mask, prefixLength);
    }

    private static int parseAddress(String addressPart) {
        String[] parts = addressPart.split("\\.", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException("IPv4 CIDR address is invalid.");
        }
        int result = 0;
        for (String part : parts) {
            if (!OCTET.matcher(part).matches()) {
                throw new IllegalArgumentException("IPv4 CIDR address is invalid.");
            }
            int octet = Integer.parseInt(part);
            if (octet < 0 || octet > 255) {
                throw new IllegalArgumentException("IPv4 CIDR address is invalid.");
            }
            result = (result << 8) | octet;
        }
        return result;
    }

    private static String format(int address) {
        return ((address >>> 24) & 0xFF) + "."
                + ((address >>> 16) & 0xFF) + "."
                + ((address >>> 8) & 0xFF) + "."
                + (address & 0xFF);
    }

    public int getPrefixLength() {
        return prefixLength;
    }

    public String getNetworkAddress() {
        return format(network);
    }

    public boolean contains(int address) {
        int mask = prefixLength == 0 ? 0 : (0xFFFFFFFF << (32 - prefixLength));
        return (address & mask) == network;
    }

    public boolean containsAddress(String address) {
        if (address == null) {
            return false;
        }
        try {
            return contains(parseAddress(address.trim()));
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
        if (!(other instanceof Ipv4Cidr)) {
            return false;
        }
        Ipv4Cidr cidr = (Ipv4Cidr) other;
        return network == cidr.network && prefixLength == cidr.prefixLength;
    }

    @Override
    public int hashCode() {
        return Objects.hash(network, prefixLength);
    }
}
