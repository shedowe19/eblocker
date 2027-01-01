package org.eblocker.server.common.developer;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Sends strict, single-question DNS queries to the local device resolver and
 * formats the answer records as plain text for the Developer Mode tools UI.
 */
@Singleton
public class DeveloperDnsQueryService {

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 5300;
    public static final int DEFAULT_TIMEOUT_MILLIS = 2000;

    private static final Map<String, Integer> TYPES = new HashMap<>();
    private static final Map<Integer, String> TYPE_NAMES = new HashMap<>();
    private static final Map<Integer, String> RCODE_NAMES = new HashMap<>();
    private static final Pattern LABEL_PATTERN =
            Pattern.compile("[A-Za-z0-9_](?:[A-Za-z0-9_-]{0,61}[A-Za-z0-9_])?");

    static {
        registerType("A", 1);
        registerType("NS", 2);
        registerType("CNAME", 5);
        registerType("SOA", 6);
        registerType("PTR", 12);
        registerType("MX", 15);
        registerType("TXT", 16);
        registerType("AAAA", 28);
        registerType("SRV", 33);
        RCODE_NAMES.put(0, "NOERROR");
        RCODE_NAMES.put(1, "FORMERR");
        RCODE_NAMES.put(2, "SERVFAIL");
        RCODE_NAMES.put(3, "NXDOMAIN");
        RCODE_NAMES.put(4, "NOTIMP");
        RCODE_NAMES.put(5, "REFUSED");
    }

    private static void registerType(String name, int code) {
        TYPES.put(name, code);
        TYPE_NAMES.put(code, name);
    }

    private final String host;
    private final int port;
    private final int timeoutMillis;

    @Inject
    public DeveloperDnsQueryService() {
        this(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_TIMEOUT_MILLIS);
    }

    public DeveloperDnsQueryService(int port) {
        this(DEFAULT_HOST, port, DEFAULT_TIMEOUT_MILLIS);
    }

    public DeveloperDnsQueryService(String host, int port, int timeoutMillis) {
        this.host = host;
        this.port = port;
        this.timeoutMillis = timeoutMillis;
    }

    /**
     * Resolves a single record type against the local resolver.
     *
     * @return plain-text records ({@code owner ttl IN TYPE data}) or an error line
     * @throws IllegalArgumentException for invalid query names or types
     */
    public String query(String name, String type) {
        String normalizedName = validateName(name);
        String typeName = type == null || type.trim().isEmpty()
                ? "A" : type.trim().toUpperCase(Locale.ROOT);
        if (!typeName.equals(type) && type != null && !type.trim().equals(type)) {
            // surrounding whitespace is not accepted for a strict API
            throw new IllegalArgumentException("Invalid DNS query type");
        }
        Integer qtype = TYPES.get(typeName);
        if (qtype == null || !isSupportedType(typeName)) {
            throw new IllegalArgumentException("Unsupported DNS query type");
        }
        int id = ThreadLocalRandom.current().nextInt(0x10000);
        try {
            byte[] query = buildQuery(id, normalizedName, qtype);
            byte[] response = exchangeUdp(query, id);
            ParsedResponse parsed = parseResponse(response, id);
            if (parsed.rcode != 0) {
                return "error: " + parsed.rcodeName;
            }
            if (parsed.answers.isEmpty()) {
                return "no records";
            }
            StringBuilder sb = new StringBuilder();
            for (Answer answer : parsed.answers) {
                sb.append(answer.owner).append(' ')
                        .append(answer.ttl).append(" IN ")
                        .append(answer.type).append(' ')
                        .append(answer.data).append('\n');
            }
            return sb.toString();
        } catch (SocketTimeoutException e) {
            return "error: timeout";
        } catch (InvalidResponse e) {
            return "error: invalid response";
        } catch (IOException e) {
            return "error: unreachable";
        }
    }

    private static boolean isSupportedType(String typeName) {
        switch (typeName) {
            case "A":
            case "AAAA":
            case "CNAME":
            case "MX":
            case "TXT":
            case "NS":
                return true;
            default:
                return false;
        }
    }

    /**
     * Validates a single DNS query name and returns it without a trailing dot.
     *
     * @throws IllegalArgumentException for empty, oversized or syntactically invalid names
     */
    public static String validateName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("Invalid DNS query name");
        }
        String normalized = name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
        if (normalized.isEmpty() || normalized.length() > 253) {
            throw new IllegalArgumentException("Invalid DNS query name");
        }
        String[] labels = normalized.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63 || !LABEL_PATTERN.matcher(label).matches()) {
                throw new IllegalArgumentException("Invalid DNS query name");
            }
        }
        return normalized;
    }

    private byte[] exchangeUdp(byte[] query, int id) throws IOException {
        InetSocketAddress address = new InetSocketAddress(InetAddress.getByName(host), port);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(address);
            socket.setSoTimeout(timeoutMillis);
            socket.send(new DatagramPacket(query, query.length));
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
            byte[] buffer = new byte[65535];
            while (true) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new SocketTimeoutException("timeout");
                }
                socket.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
                DatagramPacket response = new DatagramPacket(buffer, buffer.length);
                socket.receive(response);
                if (response.getLength() >= 2) {
                    int responseId = ((response.getData()[0] & 0xff) << 8)
                            | (response.getData()[1] & 0xff);
                    if (responseId == id) {
                        byte[] result = new byte[response.getLength()];
                        System.arraycopy(response.getData(), 0, result, 0, response.getLength());
                        return result;
                    }
                }
            }
        }
    }

    private static byte[] buildQuery(int id, String name, int qtype) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint16(out, id);
        writeUint16(out, 0x0100);
        writeUint16(out, 1);
        writeUint16(out, 0);
        writeUint16(out, 0);
        writeUint16(out, 1);
        for (String label : name.split("\\.", -1)) {
            byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
            if (bytes.length == 0 || bytes.length > 63) {
                throw new IOException("invalid query name");
            }
            out.write(bytes.length);
            out.write(bytes);
        }
        out.write(0);
        writeUint16(out, qtype);
        writeUint16(out, 1);
        // EDNS0 OPT record advertising a 4096 byte UDP payload size.
        out.write(0);
        writeUint16(out, 41);
        writeUint16(out, 4096);
        writeUint32(out, 0);
        writeUint16(out, 0);
        return out.toByteArray();
    }

    private static void writeUint16(ByteArrayOutputStream out, int value) {
        out.write((value >> 8) & 0xff);
        out.write(value & 0xff);
    }

    private static void writeUint32(ByteArrayOutputStream out, long value) {
        out.write((int) ((value >> 24) & 0xff));
        out.write((int) ((value >> 16) & 0xff));
        out.write((int) ((value >> 8) & 0xff));
        out.write((int) (value & 0xff));
    }

    private static ParsedResponse parseResponse(byte[] msg, int expectedId) throws InvalidResponse {
        if (msg.length < 12) {
            throw new InvalidResponse();
        }
        int id = readUint16(msg, 0);
        int flags = readUint16(msg, 2);
        if (id != expectedId || (flags & 0x8000) == 0) {
            throw new InvalidResponse();
        }
        int rcode = flags & 0x0f;
        int qdcount = readUint16(msg, 4);
        int ancount = readUint16(msg, 6);
        int offset = 12;
        int[] next = new int[1];
        for (int i = 0; i < qdcount; i++) {
            decodeName(msg, offset, next);
            offset = next[0];
            if (offset + 4 > msg.length) {
                throw new InvalidResponse();
            }
            offset += 4;
        }
        List<Answer> answers = new ArrayList<>();
        for (int i = 0; i < ancount; i++) {
            String owner = decodeName(msg, offset, next);
            offset = next[0];
            if (offset + 10 > msg.length) {
                throw new InvalidResponse();
            }
            int type = readUint16(msg, offset);
            offset += 2;
            offset += 2; // class
            long ttl = readUint32(msg, offset);
            offset += 4;
            int rdlength = readUint16(msg, offset);
            offset += 2;
            if (offset + rdlength > msg.length) {
                throw new InvalidResponse();
            }
            String data = formatRdata(msg, offset, rdlength, type);
            answers.add(new Answer(owner, TYPE_NAMES.getOrDefault(type, "TYPE" + type), ttl, data));
            offset += rdlength;
        }
        return new ParsedResponse(rcode, RCODE_NAMES.getOrDefault(rcode, "RCODE" + rcode), answers);
    }

    private static String formatRdata(byte[] msg, int offset, int length, int type) throws InvalidResponse {
        int end = offset + length;
        switch (type) {
            case 1: // A
                if (length != 4) {
                    throw new InvalidResponse();
                }
                try {
                    byte[] ip = new byte[4];
                    System.arraycopy(msg, offset, ip, 0, 4);
                    return InetAddress.getByAddress(ip).getHostAddress();
                } catch (IOException e) {
                    throw new InvalidResponse();
                }
            case 28: // AAAA
                if (length != 16) {
                    throw new InvalidResponse();
                }
                try {
                    byte[] ip = new byte[16];
                    System.arraycopy(msg, offset, ip, 0, 16);
                    return InetAddress.getByAddress(ip).getHostAddress();
                } catch (IOException e) {
                    throw new InvalidResponse();
                }
            case 2: // NS
            case 5: // CNAME
            case 12: // PTR
                return decodeName(msg, offset, new int[1]);
            case 15: { // MX
                if (length < 3) {
                    throw new InvalidResponse();
                }
                int preference = readUint16(msg, offset);
                String exchange = decodeName(msg, offset + 2, new int[1]);
                return preference + " " + exchange;
            }
            case 16: { // TXT
                StringBuilder sb = new StringBuilder();
                int pos = offset;
                while (pos < end) {
                    int len = msg[pos++] & 0xff;
                    if (pos + len > end) {
                        throw new InvalidResponse();
                    }
                    if (sb.length() > 0) {
                        sb.append(' ');
                    }
                    sb.append('"').append(new String(msg, pos, len, StandardCharsets.UTF_8)
                            .replace("\"", "\\\"")).append('"');
                    pos += len;
                }
                return sb.toString();
            }
            case 6: { // SOA
                int[] next = new int[1];
                String mname = decodeName(msg, offset, next);
                int pos = next[0];
                String rname = decodeName(msg, pos, next);
                pos = next[0];
                if (pos + 20 > end) {
                    throw new InvalidResponse();
                }
                long serial = readUint32(msg, pos);
                long refresh = readUint32(msg, pos + 4);
                long retry = readUint32(msg, pos + 8);
                long expire = readUint32(msg, pos + 12);
                long minimum = readUint32(msg, pos + 16);
                return mname + " " + rname + " " + serial + " " + refresh + " "
                        + retry + " " + expire + " " + minimum;
            }
            case 33: { // SRV
                if (length < 7) {
                    throw new InvalidResponse();
                }
                int priority = readUint16(msg, offset);
                int weight = readUint16(msg, offset + 2);
                int port = readUint16(msg, offset + 4);
                String target = decodeName(msg, offset + 6, new int[1]);
                return priority + " " + weight + " " + port + " " + target;
            }
            default:
                return hex(msg, offset, length);
        }
    }

    private static String decodeName(byte[] msg, int offset, int[] nextOut) throws InvalidResponse {
        StringBuilder sb = new StringBuilder();
        int pos = offset;
        int jumps = 0;
        boolean jumped = false;
        int endPos = offset;
        while (true) {
            if (pos >= msg.length) {
                throw new InvalidResponse();
            }
            int len = msg[pos] & 0xff;
            if (len == 0) {
                if (!jumped) {
                    endPos = pos + 1;
                }
                break;
            }
            if ((len & 0xc0) == 0xc0) {
                if (pos + 1 >= msg.length) {
                    throw new InvalidResponse();
                }
                if (!jumped) {
                    endPos = pos + 2;
                }
                int pointer = ((len & 0x3f) << 8) | (msg[pos + 1] & 0xff);
                if (pointer >= msg.length || ++jumps > 128) {
                    throw new InvalidResponse();
                }
                pos = pointer;
                jumped = true;
                continue;
            }
            if ((len & 0xc0) != 0 || pos + 1 + len > msg.length) {
                throw new InvalidResponse();
            }
            sb.append(new String(msg, pos + 1, len, StandardCharsets.US_ASCII));
            sb.append('.');
            pos += 1 + len;
        }
        if (sb.length() == 0) {
            sb.append('.');
        }
        nextOut[0] = endPos;
        return sb.toString();
    }

    private static String hex(byte[] msg, int offset, int length) {
        StringBuilder sb = new StringBuilder(length * 2);
        for (int i = 0; i < length; i++) {
            sb.append(String.format("%02x", msg[offset + i] & 0xff));
        }
        return sb.toString();
    }

    private static int readUint16(byte[] msg, int offset) {
        return ((msg[offset] & 0xff) << 8) | (msg[offset + 1] & 0xff);
    }

    private static long readUint32(byte[] msg, int offset) {
        return ((long) (msg[offset] & 0xff) << 24)
                | ((long) (msg[offset + 1] & 0xff) << 16)
                | ((long) (msg[offset + 2] & 0xff) << 8)
                | (msg[offset + 3] & 0xff);
    }

    private static final class Answer {
        private final String owner;
        private final String type;
        private final long ttl;
        private final String data;

        private Answer(String owner, String type, long ttl, String data) {
            this.owner = owner;
            this.type = type;
            this.ttl = ttl;
            this.data = data;
        }
    }

    private static final class ParsedResponse {
        private final int rcode;
        private final String rcodeName;
        private final List<Answer> answers;

        private ParsedResponse(int rcode, String rcodeName, List<Answer> answers) {
            this.rcode = rcode;
            this.rcodeName = rcodeName;
            this.answers = answers;
        }
    }

    private static final class InvalidResponse extends IOException {
    }
}
