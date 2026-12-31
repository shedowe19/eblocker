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
import org.eblocker.server.common.data.wireguard.WireGuardPeer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Renders WireGuard client configuration from persisted peer and endpoint
 * data. Phase 2a is IPv4-only: no DNS directive, no IPv6 address and no IPv6
 * AllowedIPs. FULL applies the per-peer routing policy for IPv4; LITE always
 * renders 0.0.0.0/0 and leaves stored routing policies inactive. DNS push,
 * IPv6 address/AllowedIPs and MTU 1280 are Phase 2b. The returned
 * configuration/QR contains the peer private key and must only be served with
 * Cache-Control: no-store.
 */
@Singleton
public class WireGuardClientConfigurationService {

    static final int WIREGUARD_ENDPOINT_PORT = 51820;

    /** WireGuard default IPv4 MTU effective in Phase 2a (Lite and Full). */
    public static final int DEFAULT_MTU = 1420;

    /** Dual-stack MTU seam for Phase 2b; not applied in Phase 2a. */
    public static final int FULL_IPV6_MTU = 1280;

    private static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");
    private static final Pattern PEER_ADDRESS = Pattern.compile(
            "^10\\.13\\.13\\.([2-9]|[1-9][0-9]|1[0-9][0-9]|2[0-4][0-9]|25[0-4])/32$");

    private final DataSource dataSource;
    private final DynDnsService dynDnsService;
    private final WireGuardServerControlService controlService;
    private final Supplier<WireGuardExperimentMode> modeSupplier;

    @Inject
    public WireGuardClientConfigurationService(DataSource dataSource,
                                               DynDnsService dynDnsService,
                                               WireGuardServerControlService controlService,
                                               WireGuardServerService serverService) {
        this(dataSource, dynDnsService, controlService, serverService::getMode);
    }

    public WireGuardClientConfigurationService(DataSource dataSource,
                                               DynDnsService dynDnsService,
                                               WireGuardServerControlService controlService) {
        this(dataSource, dynDnsService, controlService, () -> WireGuardExperimentMode.LITE);
    }

    WireGuardClientConfigurationService(DataSource dataSource,
                                        DynDnsService dynDnsService,
                                        WireGuardServerControlService controlService,
                                        Supplier<WireGuardExperimentMode> modeSupplier) {
        this.dataSource = dataSource;
        this.dynDnsService = dynDnsService;
        this.controlService = controlService;
        this.modeSupplier = modeSupplier == null ? () -> WireGuardExperimentMode.LITE : modeSupplier;
    }

    public String renderClientConfig(int peerId) {
        WireGuardPeer peer = dataSource.get(WireGuardPeer.class, peerId);
        if (peer == null) {
            throw new IllegalArgumentException("WireGuard peer not found.");
        }
        validatePeer(peer);
        String serverPublicKey = controlService.getPublicKey();
        if (!isValidWireGuardKey(serverPublicKey)) {
            throw new IllegalStateException("WireGuard server public key is invalid.");
        }
        String endpointHost = resolveEndpointHost();
        List<String> allowedIps = resolveAllowedIps(peer);
        if (allowedIps.isEmpty()) {
            throw new IllegalStateException("WireGuard peer routing produced no active routes.");
        }

        return "[Interface]\n"
                + "PrivateKey = " + peer.getPrivateKey() + "\n"
                + "Address = " + peer.getAllowedIp() + "\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + serverPublicKey + "\n"
                + "PresharedKey = " + peer.getPresharedKey() + "\n"
                + "Endpoint = " + endpointHost + ":" + WIREGUARD_ENDPOINT_PORT + "\n"
                + "AllowedIPs = " + String.join(", ", allowedIps) + "\n"
                + "PersistentKeepalive = 25\n";
    }

    /**
     * Effective AllowedIPs for the current experiment mode. Phase 2a keeps
     * IPv6 routes inactive for every mode.
     */
    public List<String> resolveAllowedIps(WireGuardPeer peer) {
        WireGuardExperimentMode mode = modeSupplier.get();
        boolean fullRouting = mode == WireGuardExperimentMode.FULL;
        return WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, fullRouting);
    }

    /**
     * Effective client/server MTU currently rendered/configured. Phase 2a is
     * IPv4-only and keeps the WireGuard default 1420; Phase 2b switches to
     * 1280 with the dual-stack tunnel.
     */
    public int getEffectiveMtu() {
        return DEFAULT_MTU;
    }

    /**
     * Phase 2a never pushes DNS; Full DNS push is Phase 2b.
     */
    public boolean isDnsPushActive() {
        return false;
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
