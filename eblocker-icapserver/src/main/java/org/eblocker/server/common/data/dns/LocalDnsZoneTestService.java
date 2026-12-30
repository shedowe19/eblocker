package org.eblocker.server.common.data.dns;

import com.google.common.net.InetAddresses;
import com.google.inject.Singleton;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Singleton
public class LocalDnsZoneTestService {
    public static final int DEFAULT_TIMEOUT_MILLIS = 2000;

    private static final Map<String, Integer> TYPES = new HashMap<>();
    private static final Map<Integer, String> TYPE_NAMES = new HashMap<>();
    private static final Map<Integer, String> RCODE_NAMES = new HashMap<>();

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
        registerType("SVCB", 64);
        registerType("HTTPS", 65);
        registerType("ANY", 255);
        registerType("CAA", 257);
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

    private final int timeoutMillis;

    public LocalDnsZoneTestService() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    LocalDnsZoneTestService(int timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
    }

    public LocalDnsZoneTestResult test(LocalDnsZone rule, String queryName, String queryType) {
        String typeName = queryType == null || queryType.trim().isEmpty()
                ? "A" : queryType.trim().toUpperCase(Locale.ROOT);
        Integer qtype = TYPES.get(typeName);
        if (qtype == null) {
            throw new LocalDnsZoneValidationException(LocalDnsZoneValidator.ERROR_INVALID_QUERY_TYPE,
                    "unsupported DNS query type " + queryType);
        }
        String target = formatTarget(rule);
        long start = System.nanoTime();
        String protocol = "udp";
        try {
            InetSocketAddress socketAddress = toSocketAddress(rule.getTargetAddress(), rule.getPort(), rule.getInterfaceName());
            int id = ThreadLocalRandom.current().nextInt(0x10000);
            byte[] query = buildQuery(id, queryName, qtype);
            byte[] response = exchangeUdp(socketAddress, query, id);
            if (isTruncated(response)) {
                protocol = "tcp";
                response = exchangeTcp(socketAddress, query);
            }
            long latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            ParsedResponse parsed = parseResponse(response, id);
            boolean success = parsed.rcode == 0 || parsed.rcode == 3;
            String status = statusFor(parsed);
            String error = success ? null : parsed.rcodeName.toLowerCase(Locale.ROOT);
            return new LocalDnsZoneTestResult(success, rule.getZone(), queryName, typeName,
                    parsed.rcodeName, parsed.rcode, status, parsed.answers, latency, target, protocol, error);
        } catch (SocketTimeoutException e) {
            return failure(rule, queryName, typeName, target, protocol, start, "timeout", "timeout");
        } catch (InterfaceNotFound e) {
            return failure(rule, queryName, typeName, target, protocol, start, "unreachable", "interface_not_found");
        } catch (InvalidResponse e) {
            return failure(rule, queryName, typeName, target, protocol, start, "error", "invalid_response");
        } catch (IOException e) {
            return failure(rule, queryName, typeName, target, protocol, start, "unreachable", "unreachable");
        }
    }

    private LocalDnsZoneTestResult failure(LocalDnsZone rule, String queryName, String typeName, String target,
                                           String protocol, long start, String status, String error) {
        long latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        return new LocalDnsZoneTestResult(false, rule.getZone(), queryName, typeName,
                null, -1, status, new ArrayList<>(), latency, target, protocol, error);
    }

    private static String statusFor(ParsedResponse parsed) {
        switch (parsed.rcode) {
            case 0:
                return parsed.answers.isEmpty() ? "nodata" : "ok";
            case 3:
                return "nxdomain";
            case 2:
                return "servfail";
            case 5:
                return "refused";
            default:
                return "error";
        }
    }

    private static String formatTarget(LocalDnsZone rule) {
        String target = rule.getTargetAddress();
        if (target.contains(":")) {
            String host = target;
            if (rule.getInterfaceName() != null && !rule.getInterfaceName().isEmpty()) {
                host = host + "%" + rule.getInterfaceName();
            }
            return "[" + host + "]:" + rule.getPort();
        }
        return target + ":" + rule.getPort();
    }

    private InetSocketAddress toSocketAddress(String address, int port, String interfaceName) throws IOException {
        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(address);
        } catch (IllegalArgumentException e) {
            throw new IOException("invalid target address");
        }
        byte[] bytes = parsed.getAddress();
        if (bytes.length == 16) {
            InetAddress effective = parsed;
            if (interfaceName != null && !interfaceName.isEmpty()) {
                NetworkInterface networkInterface = NetworkInterface.getByName(interfaceName);
                if (networkInterface == null) {
                    throw new InterfaceNotFound();
                }
                effective = Inet6Address.getByAddress(null, bytes, networkInterface);
            }
            return new InetSocketAddress(effective, port);
        }
        return new InetSocketAddress(InetAddress.getByAddress(bytes), port);
    }

    private byte[] exchangeUdp(InetSocketAddress address, byte[] query, int id) throws IOException {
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
                    int responseId = ((response.getData()[0] & 0xff) << 8) | (response.getData()[1] & 0xff);
                    if (responseId == id) {
                        byte[] result = new byte[response.getLength()];
                        System.arraycopy(response.getData(), 0, result, 0, response.getLength());
                        return result;
                    }
                }
            }
        }
    }

    private byte[] exchangeTcp(InetSocketAddress address, byte[] query) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(address, timeoutMillis);
            socket.setSoTimeout(timeoutMillis);
            OutputStream out = socket.getOutputStream();
            byte[] length = new byte[]{(byte) (query.length >> 8), (byte) (query.length & 0xff)};
            out.write(length);
            out.write(query);
            out.flush();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            int responseLength = in.readUnsignedShort();
            if (responseLength == 0) {
                throw new InvalidResponse();
            }
            byte[] response = new byte[responseLength];
            in.readFully(response);
            return response;
        }
    }

    private static boolean isTruncated(byte[] response) {
        return response.length >= 4 && (response[2] & 0x02) != 0;
    }

    private static byte[] buildQuery(int id, String name, int qtype) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint16(out, id);
        writeUint16(out, 0x0100);
        writeUint16(out, 1);
        writeUint16(out, 0);
        writeUint16(out, 0);
        writeUint16(out, 1);
        String fqdn = name.endsWith(".") ? name : name + ".";
        if (!fqdn.equals(".")) {
            String[] labels = fqdn.substring(0, fqdn.length() - 1).split("\\.", -1);
            for (String label : labels) {
                byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
                if (bytes.length == 0 || bytes.length > 63) {
                    throw new IOException("invalid query name");
                }
                out.write(bytes.length);
                out.write(bytes);
            }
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
        List<LocalDnsZoneAnswer> answers = new ArrayList<>();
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
            answers.add(new LocalDnsZoneAnswer(owner, TYPE_NAMES.getOrDefault(type, "TYPE" + type), ttl, data));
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
                    sb.append('"').append(new String(msg, pos, len, StandardCharsets.UTF_8).replace("\"", "\\\"")).append('"');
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
                return mname + " " + rname + " " + serial + " " + refresh + " " + retry + " " + expire + " " + minimum;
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

    private static final class ParsedResponse {
        final int rcode;
        final String rcodeName;
        final List<LocalDnsZoneAnswer> answers;

        ParsedResponse(int rcode, String rcodeName, List<LocalDnsZoneAnswer> answers) {
            this.rcode = rcode;
            this.rcodeName = rcodeName;
            this.answers = answers;
        }
    }

    private static final class InvalidResponse extends IOException {
    }

    private static final class InterfaceNotFound extends IOException {
    }
}
