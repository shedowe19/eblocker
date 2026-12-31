package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.common.network.unix.EblockerDnsServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Renders WireGuard client configuration from persisted peer and endpoint
 * data. Lite renders IPv4 only (no DNS, no IPv6 address, no MTU line). Full
 * renders the dual-stack tunnel: IPv6 address, IPv6 AllowedIPs, MTU 1280 and,
 * for FULL_TUNNEL only when the eBlocker DNS server is enabled,
 * {@code DNS = <ula>::1, 10.13.13.1}. The returned configuration/QR contains
 * the peer private key and must only be served with Cache-Control: no-store.
 */
@Singleton
public class WireGuardClientConfigurationService {

    static final int WIREGUARD_ENDPOINT_PORT = 51820;
    static final String IPV4_DNS_SERVER = "10.13.13.1";

    /** WireGuard default IPv4 MTU effective in Lite. */
    public static final int DEFAULT_MTU = 1420;

    /** Dual-stack MTU effective in Full (IPv6 minimum). */
    public static final int FULL_IPV6_MTU = 1280;

    private static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");
    private static final Pattern PEER_ADDRESS = Pattern.compile(
            "^10\\.13\\.13\\.([2-9]|[1-9][0-9]|1[0-9][0-9]|2[0-4][0-9]|25[0-4])/32$");

    private final DataSource dataSource;
    private final DynDnsService dynDnsService;
    private final WireGuardServerControlService controlService;
    private final Supplier<WireGuardExperimentMode> modeSupplier;
    private final BooleanSupplier dnsEnabledSupplier;

    @Inject
    public WireGuardClientConfigurationService(DataSource dataSource,
                                               DynDnsService dynDnsService,
                                               WireGuardServerControlService controlService,
                                               WireGuardServerService serverService,
                                               EblockerDnsServer eblockerDnsServer) {
        this(dataSource, dynDnsService, controlService, serverService::getMode,
                () -> eblockerDnsServer != null && eblockerDnsServer.isEnabled());
    }

    public WireGuardClientConfigurationService(DataSource dataSource,
                                               DynDnsService dynDnsService,
                                               WireGuardServerControlService controlService) {
        this(dataSource, dynDnsService, controlService, () -> WireGuardExperimentMode.LITE, () -> true);
    }

    WireGuardClientConfigurationService(DataSource dataSource,
                                        DynDnsService dynDnsService,
                                        WireGuardServerControlService controlService,
                                        Supplier<WireGuardExperimentMode> modeSupplier) {
        this(dataSource, dynDnsService, controlService, modeSupplier, () -> true);
    }

    WireGuardClientConfigurationService(DataSource dataSource,
                                        DynDnsService dynDnsService,
                                        WireGuardServerControlService controlService,
                                        Supplier<WireGuardExperimentMode> modeSupplier,
                                        BooleanSupplier dnsEnabledSupplier) {
        this.dataSource = dataSource;
        this.dynDnsService = dynDnsService;
        this.controlService = controlService;
        this.modeSupplier = modeSupplier == null ? () -> WireGuardExperimentMode.LITE : modeSupplier;
        this.dnsEnabledSupplier = dnsEnabledSupplier == null ? () -> true : dnsEnabledSupplier;
    }

    public String renderClientConfig(int peerId) {
        WireGuardPeer peer = dataSource.get(WireGuardPeer.class, peerId);
        if (peer == null) {
            throw new IllegalArgumentException("WireGuard peer not found.");
        }
        validatePeer(peer);
        WireGuardExperimentMode mode = modeSupplier.get();
        boolean full = mode == WireGuardExperimentMode.FULL;
        String ulaPrefix = full ? resolveAndValidateUla(peer) : null;
        String serverPublicKey = controlService.getPublicKey();
        if (!isValidWireGuardKey(serverPublicKey)) {
            throw new IllegalStateException("WireGuard server public key is invalid.");
        }
        String endpointHost = resolveEndpointHost();
        List<String> allowedIps = resolveAllowedIps(peer);
        if (allowedIps.isEmpty()) {
            throw new IllegalStateException("WireGuard peer routing produced no active routes.");
        }

        StringBuilder config = new StringBuilder();
        config.append("[Interface]\n")
                .append("PrivateKey = ").append(peer.getPrivateKey()).append('\n')
                .append("Address = ").append(peer.getAllowedIp());
        if (full) {
            config.append(", ").append(peer.getAllowedIp6());
        }
        config.append('\n');

        WireGuardTunnelMode effectiveMode = WireGuardClientRouteResolver.effectiveMode(
                peer.getTunnelMode(), peer.getCustomAllowedIps());
        if (full && effectiveMode == WireGuardTunnelMode.FULL_TUNNEL && isDnsPushActive()) {
            config.append("DNS = ")
                    .append(WireGuardIpv6Addressing.serverAddress(ulaPrefix))
                    .append(", ").append(IPV4_DNS_SERVER)
                    .append('\n');
        }
        if (full) {
            config.append("MTU = ").append(FULL_IPV6_MTU).append('\n');
        }

        config.append('\n')
                .append("[Peer]\n")
                .append("PublicKey = ").append(serverPublicKey).append('\n')
                .append("PresharedKey = ").append(peer.getPresharedKey()).append('\n')
                .append("Endpoint = ").append(WireGuardEndpointValidator.formatEndpointHost(endpointHost))
                .append(':').append(WIREGUARD_ENDPOINT_PORT).append('\n')
                .append("AllowedIPs = ").append(String.join(", ", allowedIps)).append('\n')
                .append("PersistentKeepalive = 25\n");
        return config.toString();
    }

    /**
     * Effective AllowedIPs for the current experiment mode: Full includes the
     * active dual-stack IPv6 routes, Lite stays IPv4-only.
     */
    public List<String> resolveAllowedIps(WireGuardPeer peer) {
        WireGuardExperimentMode mode = modeSupplier.get();
        boolean full = mode == WireGuardExperimentMode.FULL;
        return WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, full, full);
    }

    /**
     * Effective MTU rendered/configured: 1420 in Lite, 1280 in Full.
     */
    public int getEffectiveMtu() {
        return modeSupplier.get() == WireGuardExperimentMode.FULL ? FULL_IPV6_MTU : DEFAULT_MTU;
    }

    /**
     * DNS is pushed only in Full while the eBlocker DNS server is enabled.
     */
    public boolean isDnsPushActive() {
        return modeSupplier.get() == WireGuardExperimentMode.FULL && dnsEnabledSupplier.getAsBoolean();
    }

    public byte[] renderClientConfigQrPng(int peerId) {
        String configuration = renderClientConfig(peerId);
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.MARGIN, 1);
        try {
            BitMatrix matrix = new QRCodeWriter().encode(configuration, BarcodeFormat.QR_CODE,
                    360, 360, hints);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", output);
            return output.toByteArray();
        } catch (WriterException | IOException e) {
            throw new IllegalStateException("Could not render WireGuard client configuration QR code.", e);
        }
    }

    public WireGuardEndpointConfig getEndpointConfig() {
        WireGuardEndpointConfig config = dataSource.get(WireGuardEndpointConfig.class);
        return config == null ? new WireGuardEndpointConfig() : config;
    }

    public WireGuardEndpointConfig setEndpointConfig(WireGuardEndpointConfig config) {
        WireGuardEndpointConfig normalized = WireGuardEndpointValidator.normalize(config);
        WireGuardEndpointConfig saved;
        try {
            saved = dataSource.save(normalized);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Could not persist WireGuard endpoint.", e);
        }
        if (saved == null) {
            throw new IllegalStateException("Could not persist WireGuard endpoint.");
        }
        return normalized;
    }

    String resolveEndpointHost() {
        WireGuardEndpointConfig config = dataSource.get(WireGuardEndpointConfig.class);
        if (config == null || config.getType() == null) {
            throw new IllegalStateException("WireGuard endpoint is not configured.");
        }
        if (config.getType() == WireGuardEndpointType.EBLOCKER_DYN_DNS) {
            if (!dynDnsService.isEnabled()) {
                throw new IllegalStateException("eBlocker DynDNS is not enabled.");
            }
            String hostname = dynDnsService.getHostname();
            if (hostname == null || !WireGuardEndpointValidator.isValidDomainName(hostname)) {
                throw new IllegalStateException("eBlocker DynDNS hostname is not available.");
            }
            return hostname;
        }
        try {
            return WireGuardEndpointValidator.requireValidHost(config.getHost(), config.getType());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Configured WireGuard endpoint is invalid.", e);
        }
    }

    private String resolveAndValidateUla(WireGuardPeer peer) {
        String ula;
        try {
            ula = controlService.getUlaPrefix();
        } catch (RuntimeException e) {
            throw new IllegalStateException("WireGuard server IPv6 ULA prefix is unavailable.", e);
        }
        if (ula == null) {
            throw new IllegalStateException("WireGuard server IPv6 ULA prefix is unavailable.");
        }
        final String canonicalUla;
        try {
            canonicalUla = WireGuardIpv6Addressing.canonicalUlaPrefix(ula);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("WireGuard server IPv6 ULA prefix is invalid.", e);
        }
        String allowedIp6 = peer.getAllowedIp6();
        if (allowedIp6 == null || allowedIp6.trim().isEmpty()) {
            throw new IllegalStateException("WireGuard peer IPv6 address is invalid.");
        }
        if (!WireGuardIpv6Addressing.isPeerIpv6ForIpv4(allowedIp6, canonicalUla, peer.getAllowedIp())) {
            throw new IllegalStateException("WireGuard peer IPv6 address does not match the server ULA prefix.");
        }
        return canonicalUla;
    }

    private void validatePeer(WireGuardPeer peer) {
        if (!isValidWireGuardKey(peer.getPrivateKey())) {
            throw new IllegalStateException("WireGuard peer private key is invalid.");
        }
        if (!isValidWireGuardKey(peer.getPresharedKey())) {
            throw new IllegalStateException("WireGuard peer preshared key is invalid.");
        }
        if (peer.getAllowedIp() == null || !PEER_ADDRESS.matcher(peer.getAllowedIp()).matches()) {
            throw new IllegalStateException("WireGuard peer address is invalid.");
        }
    }

    private boolean isValidWireGuardKey(String key) {
        return key != null && WIREGUARD_KEY.matcher(key).matches();
    }
}
