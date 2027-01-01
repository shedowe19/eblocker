package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local Tor TCP egress probe against Tor's loopback HTTPTunnelPort
 * ({@code 127.0.0.1:12347}). Tor's TransPort does not implement HTTP CONNECT
 * (it requires a NAT original destination and resets direct CONNECT
 * attempts); HTTPTunnelPort is Tor's documented HTTP CONNECT listener. It
 * issues a minimal HTTP CONNECT request for the eBlocker-owned IPv4 endpoint
 * only; no payload, no user data and no third-party destinations are
 * involved. A 2xx CONNECT response means the TCP stream is accepted for the
 * Tor path ({@code over_tor}); refused connections, non-2xx responses and
 * timeouts are reported as {@code blocked}; resets/EOF/malformed replies are
 * {@code failed}.
 */
@Singleton
public class TorTcpEgressProbeService {

    public static final String TRANSPORT_HOST = "127.0.0.1";
    public static final int HTTP_TUNNEL_PORT = 12347;
    private static final int MAX_STATUS_LINE_BYTES = 1024;
    private static final Pattern STATUS_LINE =
            Pattern.compile("^HTTP/\\d+(?:\\.\\d+)?\\s+(\\d{3})(?:\\s.*)?$");

    private final String host;
    private final int torPort;

    @Inject
    public TorTcpEgressProbeService() {
        this(TRANSPORT_HOST, HTTP_TUNNEL_PORT);
    }

    public TorTcpEgressProbeService(int tunnelPort) {
        this(TRANSPORT_HOST, tunnelPort);
    }

    public TorTcpEgressProbeService(String host, int torPort) {
        this.host = host != null && !host.isEmpty() ? host : TRANSPORT_HOST;
        this.torPort = torPort;
    }

    public boolean isAvailable() {
        return torPort > 0 && torPort <= 65535;
    }

    public int getPort() {
        return torPort;
    }

    public TorPathProbeService.TcpProbeResult probe(String target, int targetPort, int timeoutMillis) {
        if (!isAvailable()) {
            return new TorPathProbeService.TcpProbeResult(false,
                    TorPathProbeService.OUTCOME_UNSUPPORTED, "trans_port_unavailable");
        }
        if (!TorPathProbeService.TARGET_IPV4.equals(target)
                && !TorPathProbeService.TARGET_IPV6.equals(target)) {
            return new TorPathProbeService.TcpProbeResult(false,
                    TorPathProbeService.OUTCOME_FAILED, "invalid_target");
        }
        int timeout = timeoutMillis > 0
                ? Math.max(50, Math.min(10000, timeoutMillis))
                : (int) TorPathProbeService.clampTimeout(timeoutMillis);
        long deadlineNanos = System.nanoTime() + timeout * 1_000_000L;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, torPort), timeout);
            int readTimeout = remainingMillis(deadlineNanos, timeout);
            socket.setSoTimeout(readTimeout);
            String request = "CONNECT " + target + ":" + targetPort + " HTTP/1.1\r\n"
                    + "Host: " + target + ":" + targetPort + "\r\n\r\n";
            OutputStream output = socket.getOutputStream();
            output.write(request.getBytes(StandardCharsets.US_ASCII));
            output.flush();
            String statusLine = readStatusLine(socket.getInputStream(), deadlineNanos);
            if (statusLine == null) {
                return new TorPathProbeService.TcpProbeResult(false,
                        TorPathProbeService.OUTCOME_FAILED, "invalid_response");
            }
            Matcher matcher = STATUS_LINE.matcher(statusLine.trim());
            if (!matcher.matches()) {
                return new TorPathProbeService.TcpProbeResult(false,
                        TorPathProbeService.OUTCOME_FAILED, "invalid_response");
            }
            int status;
            try {
                status = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                return new TorPathProbeService.TcpProbeResult(false,
                        TorPathProbeService.OUTCOME_FAILED, "invalid_response");
            }
            if (status >= 200 && status < 300) {
                // CONNECT accepted: the stream is tunnelled over Tor. Close
                // cleanly without sending application payload.
                return new TorPathProbeService.TcpProbeResult(true,
                        TorPathProbeService.OUTCOME_OVER_TOR, null);
            }
            return new TorPathProbeService.TcpProbeResult(false,
                    TorPathProbeService.OUTCOME_BLOCKED, "trans_port_rejected");
        } catch (SocketTimeoutException e) {
            return new TorPathProbeService.TcpProbeResult(false,
                    TorPathProbeService.OUTCOME_BLOCKED, "timeout");
        } catch (ConnectException e) {
            return new TorPathProbeService.TcpProbeResult(false,
                    TorPathProbeService.OUTCOME_BLOCKED, "refused");
        } catch (IOException e) {
            return new TorPathProbeService.TcpProbeResult(false,
                    TorPathProbeService.OUTCOME_FAILED, "connection_error");
        }
    }

    private static int remainingMillis(long deadlineNanos, int fallback) {
        long remaining = (deadlineNanos - System.nanoTime()) / 1_000_000L;
        if (remaining <= 0) {
            return 1;
        }
        return (int) Math.max(1L, Math.min(fallback, remaining));
    }

    private static String readStatusLine(InputStream input, long deadlineNanos) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < MAX_STATUS_LINE_BYTES; i++) {
            if (System.nanoTime() >= deadlineNanos) {
                throw new SocketTimeoutException("TransPort response timeout");
            }
            int value = input.read();
            if (value < 0) {
                return line.length() == 0 ? null : line.toString();
            }
            char c = (char) value;
            if (c == '\n') {
                return line.toString();
            }
            if (c != '\r') {
                line.append(c);
            }
        }
        return null;
    }
}
