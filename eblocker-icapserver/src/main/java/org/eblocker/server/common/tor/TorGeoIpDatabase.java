package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Optional;

/**
 * Local Tor GeoIP database lookup for IPv4 and IPv6 addresses. Reads the
 * {@code tor-geoipdb} files ({@code /usr/share/tor/geoip} and
 * {@code /usr/share/tor/geoip6}) whose CSV format is
 * {@code start,end,CC} with sorted ranges. No external lookup is ever made
 * and no data leaves the device.
 */
@Singleton
public class TorGeoIpDatabase {

    private static final Logger log = LoggerFactory.getLogger(TorGeoIpDatabase.class);

    private final Path ipv4Path;
    private final Path ipv6Path;
    private final Object lock = new Object();
    private volatile V4Table v4;
    private volatile V6Table v6;
    private volatile boolean v4Loaded;
    private volatile boolean v6Loaded;

    @Inject
    public TorGeoIpDatabase(@Named("tor.geoip.v4.file") String ipv4Path,
                            @Named("tor.geoip.v6.file") String ipv6Path) {
        this(pathOrNull(ipv4Path), pathOrNull(ipv6Path));
    }

    public TorGeoIpDatabase(Path ipv4Path, Path ipv6Path) {
        this.ipv4Path = ipv4Path;
        this.ipv6Path = ipv6Path;
    }

    private static Path pathOrNull(String value) {
        return value == null || value.trim().isEmpty() ? null : Paths.get(value.trim());
    }

    public Optional<String> lookup(String address) {
        if (address == null || address.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = address.trim();
        Long v4Address = parseIpv4(trimmed);
        if (v4Address != null) {
            return lookupV4(v4Address);
        }
        byte[] v6Address = parseIpv6(trimmed);
        if (v6Address != null) {
            return lookupV6(v6Address);
        }
        return Optional.empty();
    }

    public Optional<String> lookupV4(String address) {
        Long parsed = parseIpv4(address == null ? null : address.trim());
        return parsed == null ? Optional.empty() : lookupV4(parsed);
    }

    public Optional<String> lookupV6(String address) {
        byte[] parsed = parseIpv6(address == null ? null : address.trim());
        return parsed == null ? Optional.empty() : lookupV6(parsed);
    }

    public Optional<String> lookupV4(long address) {
        V4Table table = v4Table();
        if (table == null || table.size == 0) {
            return Optional.empty();
        }
        int low = 0;
        int high = table.size - 1;
        int candidate = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (table.starts[mid] <= address) {
                candidate = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        if (candidate < 0 || address > table.ends[candidate]) {
            return Optional.empty();
        }
        return decodeCountry(table.countries[candidate]);
    }

    public Optional<String> lookupV6(byte[] address) {
        if (address == null || address.length != 16) {
            return Optional.empty();
        }
        V6Table table = v6Table();
        if (table == null || table.size == 0) {
            return Optional.empty();
        }
        long hi = readLong(address, 0);
        long lo = readLong(address, 8);
        int low = 0;
        int high = table.size - 1;
        int candidate = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int cmp = compare128(table.startHi[mid], table.startLo[mid], hi, lo);
            if (cmp <= 0) {
                candidate = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        if (candidate < 0) {
            return Optional.empty();
        }
        if (compare128(hi, lo, table.endHi[candidate], table.endLo[candidate]) > 0) {
            return Optional.empty();
        }
        return decodeCountry(table.countries[candidate]);
    }

    public boolean isV4Available() {
        V4Table table = v4Table();
        return table != null && table.size > 0;
    }

    public boolean isV6Available() {
        V6Table table = v6Table();
        return table != null && table.size > 0;
    }

    private static int compare128(long aHi, long aLo, long bHi, long bLo) {
        int hiCmp = Long.compareUnsigned(aHi, bHi);
        if (hiCmp != 0) {
            return hiCmp;
        }
        return Long.compareUnsigned(aLo, bLo);
    }

    private static long readLong(byte[] bytes, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (bytes[offset + i] & 0xffL);
        }
        return value;
    }

    private V4Table v4Table() {
        if (!v4Loaded) {
            synchronized (lock) {
                if (!v4Loaded) {
                    v4 = loadV4(ipv4Path);
                    v4Loaded = true;
                }
            }
        }
        return v4;
    }

    private V6Table v6Table() {
        if (!v6Loaded) {
            synchronized (lock) {
                if (!v6Loaded) {
                    v6 = loadV6(ipv6Path);
                    v6Loaded = true;
                }
            }
        }
        return v6;
    }

    private static V4Table loadV4(Path path) {
        if (path == null || !Files.isReadable(path)) {
            log.warn("Local IPv4 Tor GeoIP database is not readable: {}", path);
            return new V4Table(0, new long[0], new long[0], new int[0]);
        }
        LongArray starts = new LongArray();
        LongArray ends = new LongArray();
        IntArray countries = new IntArray();
        long previousStart = -1L;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String[] parts = trimmed.split(",");
                if (parts.length != 3) {
                    continue;
                }
                Long start = parseV4RangeEndpoint(parts[0].trim());
                Long end = parseV4RangeEndpoint(parts[1].trim());
                int country = encodeCountry(parts[2].trim());
                if (start == null || end == null || end < start || country == 0) {
                    continue;
                }
                if (start < previousStart) {
                    // Tor's database is sorted; keep a defensive skip for malformed input.
                    continue;
                }
                starts.add(start);
                ends.add(end);
                countries.add(country);
                previousStart = start;
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not load local IPv4 Tor GeoIP database {}: {}", path, e.getClass().getSimpleName());
            return new V4Table(0, new long[0], new long[0], new int[0]);
        }
        return new V4Table(starts.size, starts.toArray(), ends.toArray(), countries.toArray());
    }

    private static V6Table loadV6(Path path) {
        if (path == null || !Files.isReadable(path)) {
            log.warn("Local IPv6 Tor GeoIP database is not readable: {}", path);
            return new V6Table(0, new long[0], new long[0], new long[0], new long[0], new int[0]);
        }
        LongArray startHi = new LongArray();
        LongArray startLo = new LongArray();
        LongArray endHi = new LongArray();
        LongArray endLo = new LongArray();
        IntArray countries = new IntArray();
        long[] previousStart = null;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String[] parts = trimmed.split(",");
                if (parts.length != 3) {
                    continue;
                }
                byte[] start = parseIpv6(parts[0].trim());
                byte[] end = parseIpv6(parts[1].trim());
                int country = encodeCountry(parts[2].trim());
                if (start == null || end == null || country == 0) {
                    continue;
                }
                long sHi = readLong(start, 0);
                long sLo = readLong(start, 8);
                long eHi = readLong(end, 0);
                long eLo = readLong(end, 8);
                if (compare128(eHi, eLo, sHi, sLo) < 0) {
                    continue;
                }
                if (previousStart != null && compare128(sHi, sLo, previousStart[0], previousStart[1]) < 0) {
                    continue;
                }
                startHi.add(sHi);
                startLo.add(sLo);
                endHi.add(eHi);
                endLo.add(eLo);
                countries.add(country);
                previousStart = new long[]{sHi, sLo};
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not load local IPv6 Tor GeoIP database {}: {}", path, e.getClass().getSimpleName());
            return new V6Table(0, new long[0], new long[0], new long[0], new long[0], new int[0]);
        }
        return new V6Table(startHi.size, startHi.toArray(), startLo.toArray(),
                endHi.toArray(), endLo.toArray(), countries.toArray());
    }

    private static Long parseV4RangeEndpoint(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (value.indexOf('.') >= 0) {
            return parseIpv4(value);
        }
        if (!value.chars().allMatch(Character::isDigit) || value.length() > 10) {
            return null;
        }
        try {
            long parsed = Long.parseLong(value);
            return parsed >= 0 && parsed <= 0xffffffffL ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static Long parseIpv4(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        long result = 0;
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3 || !part.chars().allMatch(Character::isDigit)) {
                return null;
            }
            int octet;
            try {
                octet = Integer.parseInt(part);
            } catch (NumberFormatException e) {
                return null;
            }
            if (octet < 0 || octet > 255) {
                return null;
            }
            result = (result << 8) | octet;
        }
        return result & 0xffffffffL;
    }

    public static byte[] parseIpv6(String value) {
        if (value == null || value.isEmpty() || value.indexOf(':') < 0) {
            return null;
        }
        String candidate = value;
        if (candidate.startsWith("[") && candidate.endsWith("]")) {
            candidate = candidate.substring(1, candidate.length() - 1);
        }
        int slash = candidate.indexOf('/');
        if (slash >= 0) {
            candidate = candidate.substring(0, slash);
        }
        int zone = candidate.indexOf('%');
        if (zone >= 0) {
            candidate = candidate.substring(0, zone);
        }
        if (candidate.isEmpty() || candidate.length() > 45) {
            return null;
        }
        String[] halves = candidate.split("::", -1);
        if (halves.length > 2) {
            return null;
        }
        int[] head = parseIpv6Groups(halves[0]);
        if (head == null) {
            return null;
        }
        int[] tail = halves.length == 2 ? parseIpv6Groups(halves[1]) : new int[0];
        if (tail == null) {
            return null;
        }
        if (halves.length == 1 && head.length != 8) {
            return null;
        }
        if (halves.length == 2 && head.length + tail.length >= 8) {
            return null;
        }
        int[] groups = new int[8];
        for (int i = 0; i < head.length; i++) {
            groups[i] = head[i];
        }
        int tailStart = 8 - tail.length;
        for (int i = 0; i < tail.length; i++) {
            groups[tailStart + i] = tail[i];
        }
        byte[] result = new byte[16];
        for (int i = 0; i < 8; i++) {
            result[i * 2] = (byte) ((groups[i] >>> 8) & 0xff);
            result[i * 2 + 1] = (byte) (groups[i] & 0xff);
        }
        return result;
    }

    private static int[] parseIpv6Groups(String part) {
        if (part == null || part.isEmpty()) {
            return new int[0];
        }
        String[] tokens = part.split(":", -1);
        int[] groups = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.isEmpty() || token.length() > 4) {
                if (token.contains(".")) {
                    Long v4 = parseIpv4(token);
                    if (v4 == null || i != tokens.length - 1) {
                        return null;
                    }
                    int[] expanded = new int[tokens.length + 1];
                    System.arraycopy(groups, 0, expanded, 0, i);
                    expanded[i] = (int) ((v4 >>> 16) & 0xffff);
                    expanded[i + 1] = (int) (v4 & 0xffff);
                    return expanded;
                }
                return null;
            }
            try {
                groups[i] = Integer.parseInt(token, 16);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return groups;
    }

    private static int encodeCountry(String value) {
        if (value == null || value.length() != 2) {
            return 0;
        }
        char c0 = Character.toUpperCase(value.charAt(0));
        char c1 = Character.toUpperCase(value.charAt(1));
        if (c0 < 'A' || c0 > 'Z' || c1 < 'A' || c1 > 'Z') {
            return 0;
        }
        return (c0 - 'A' + 1) * 27 + (c1 - 'A' + 1);
    }

    private static Optional<String> decodeCountry(int code) {
        if (code <= 0) {
            return Optional.empty();
        }
        int first = (code / 27) - 1;
        int second = (code % 27) - 1;
        if (first < 0 || first > 25 || second < 0 || second > 25) {
            return Optional.empty();
        }
        return Optional.of(new String(new char[]{
                (char) ('A' + first), (char) ('A' + second)}));
    }

    private static final class V4Table {
        private final int size;
        private final long[] starts;
        private final long[] ends;
        private final int[] countries;

        private V4Table(int size, long[] starts, long[] ends, int[] countries) {
            this.size = size;
            this.starts = starts;
            this.ends = ends;
            this.countries = countries;
        }
    }

    private static final class V6Table {
        private final int size;
        private final long[] startHi;
        private final long[] startLo;
        private final long[] endHi;
        private final long[] endLo;
        private final int[] countries;

        private V6Table(int size, long[] startHi, long[] startLo, long[] endHi, long[] endLo, int[] countries) {
            this.size = size;
            this.startHi = startHi;
            this.startLo = startLo;
            this.endHi = endHi;
            this.endLo = endLo;
            this.countries = countries;
        }
    }

    private static final class LongArray {
        private long[] values = new long[16];
        private int size;

        private void add(long value) {
            if (size == values.length) {
                long[] grow = new long[values.length * 2];
                System.arraycopy(values, 0, grow, 0, size);
                values = grow;
            }
            values[size++] = value;
        }

        private long[] toArray() {
            long[] copy = new long[size];
            System.arraycopy(values, 0, copy, 0, size);
            return copy;
        }
    }

    private static final class IntArray {
        private int[] values = new int[16];
        private int size;

        private void add(int value) {
            if (size == values.length) {
                int[] grow = new int[values.length * 2];
                System.arraycopy(values, 0, grow, 0, size);
                values = grow;
            }
            values[size++] = value;
        }

        private int[] toArray() {
            int[] copy = new int[size];
            System.arraycopy(values, 0, copy, 0, size);
            return copy;
        }
    }

    public static String normalizeCountry(String country) {
        return country == null ? null : country.trim().toUpperCase(Locale.ROOT);
    }
}
