package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.inject.Inject;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.eblocker.server.common.data.CaOptions;
import org.eblocker.server.common.developer.DeveloperActivationError;
import org.eblocker.server.common.developer.DeveloperActivationException;
import org.eblocker.server.common.developer.DeveloperActivationRequest;
import org.eblocker.server.common.developer.DeveloperCertificateInfo;
import org.eblocker.server.common.developer.DeveloperDebugRequest;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperLogsResponse;
import org.eblocker.server.common.developer.DeveloperModeStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperRootPasswordRequest;
import org.eblocker.server.common.developer.DeveloperServiceStatus;
import org.eblocker.server.common.developer.DeveloperSshKey;
import org.eblocker.server.common.developer.DeveloperSshKeysRequest;
import org.eblocker.server.common.developer.DeveloperSshState;
import org.eblocker.server.common.developer.DeveloperStatus;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.developer.DeveloperTokenException;
import org.eblocker.server.common.developer.DeveloperToolRequest;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.ssl.EblockerCa;
import org.eblocker.server.common.ssl.PkiException;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.controller.DeveloperController;
import org.eblocker.server.common.data.statistic.BlockedDomainsStatisticService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.SecurityService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;

import java.io.IOException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class DeveloperControllerImpl implements DeveloperController {
    @Inject
    private com.google.inject.Provider<org.eblocker.server.common.data.HistoryStatistics> statistics;


    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MIN_LOG_LINES = 50;
    private static final int MAX_LOG_LINES = 500;
    private static final int DEFAULT_LOG_LINES = 200;
    private static final String CLEAR_CERT_CACHE_SCRIPT = "clear_certificate_cache";

    private final DeveloperModeService modeService;
    private final DeveloperPrivilegedService privilegedService;
    private final DeveloperDebugSettings debugSettings;
    private final SquidConfigController squidConfigController;
    private final SslService sslService;
    private final ScriptRunner scriptRunner;
    private final DeveloperDnsQueryService dnsQueryService;
    private final SecurityService securityService;
    private final DeviceService deviceService;
    private final DomainRequestRecorder recorder;
    private final EventService events;
    private final FilterStatisticsService filters;
    private final BlockedDomainsStatisticService blockedDomains;
    private final SquidWarningService warnings;

    @Inject
    public DeveloperControllerImpl(DeveloperModeService modeService,
                                   DeveloperPrivilegedService privilegedService,
                                   DeveloperDebugSettings debugSettings,
                                   SquidConfigController squidConfigController,
                                   SslService sslService,
                                   ScriptRunner scriptRunner,
                                   DeveloperDnsQueryService dnsQueryService,
                                   SecurityService securityService,
                                   DeviceService deviceService,
                                   DomainRequestRecorder recorder,
                                   EventService events,
                                   FilterStatisticsService filters,
                                   BlockedDomainsStatisticService blockedDomains,
                                   SquidWarningService warnings) {
        this.modeService = modeService;
        this.privilegedService = privilegedService;
        this.debugSettings = debugSettings;
        this.squidConfigController = squidConfigController;
        this.sslService = sslService;
        this.scriptRunner = scriptRunner;
        this.dnsQueryService = dnsQueryService;
        this.securityService = securityService;
        this.deviceService = deviceService;
        this.recorder = recorder;
        this.events = events;
        this.filters = filters;
        this.blockedDomains = blockedDomains;
        this.warnings = warnings;
    }

    @Override
    public DeveloperStatus status(Request request, Response response) {
        return buildStatus();
    }

    @Override
    public DeveloperStatus activate(Request request, Response response) {
        DeveloperActivationRequest activationRequest = request.getBodyAs(DeveloperActivationRequest.class);
        String key = activationRequest == null ? null : activationRequest.getKey();
        if (key == null || key.isBlank()) {
            throw new BadRequestException("adminconsole.developer.error.invalidKey");
        }
        try {
            modeService.activate(key);
        } catch (DeveloperActivationException e) {
            throw new BadRequestException(activationErrorKey(e.getError()), e);
        } catch (DeveloperTokenException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidToken", e);
        }
        return buildStatus();
    }

    @Override
    public DeveloperStatus deactivate(Request request, Response response) {
        requireActive();
        modeService.deactivate();
        return buildStatus();
    }

    @Override
    public void setRootPassword(Request request, Response response) {
        requireActive();
        DeveloperRootPasswordRequest passwordRequest = request.getBodyAs(DeveloperRootPasswordRequest.class);
        String password = passwordRequest == null ? null : passwordRequest.getPassword();
        char[] passwordChars = password == null ? new char[0] : password.toCharArray();
        try {
            if (passwordChars.length < MIN_PASSWORD_LENGTH) {
                throw new BadRequestException("adminconsole.developer.error.passwordTooShort");
            }
            try {
                privilegedService.setRootPassword(passwordChars);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("adminconsole.developer.error.invalidPassword", e);
            }
        } finally {
            Arrays.fill(passwordChars, '\0');
        }
        response.setResponseNoContent();
    }

    @Override
    public DeveloperSshState getSshState(Request request, Response response) {
        requireActive();
        return new DeveloperSshState(privilegedService.isSshEnabled());
    }

    @Override
    public DeveloperSshState setSshState(Request request, Response response) {
        requireActive();
        DeveloperSshState sshState = request.getBodyAs(DeveloperSshState.class);
        if (sshState == null || sshState.getEnabled() == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        if (sshState.isEnabled()) {
            if (!privilegedService.isRootPasswordSet() && privilegedService.listSshKeys().isEmpty()) {
                throw new ConflictException("adminconsole.developer.error.credentialsRequired");
            }
            privilegedService.enableSsh();
        } else {
            privilegedService.disableSsh();
        }
        return new DeveloperSshState(privilegedService.isSshEnabled());
    }

    @Override
    public List<DeveloperSshKey> getSshKeys(Request request, Response response) {
        requireActive();
        return privilegedService.listSshKeys();
    }

    @Override
    public List<DeveloperSshKey> setSshKeys(Request request, Response response) {
        requireActive();
        DeveloperSshKeysRequest keysRequest = request.getBodyAs(DeveloperSshKeysRequest.class);
        if (keysRequest == null || keysRequest.getKeys() == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            privilegedService.setSshKeys(keysRequest.getKeys());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidSshKey", e);
        }
        return privilegedService.listSshKeys();
    }

    @Override
    public DeveloperLogsResponse getLogs(Request request, Response response) {
        requireActive();
        Map<String, String> query = request.getQueryStringMap();
        String source = query.get("source");
        if (source == null || source.isBlank()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        int lines = parseLogLines(query.get("lines"));
        int clamped = Math.max(MIN_LOG_LINES, Math.min(MAX_LOG_LINES, lines));
        String text;
        try {
            text = privilegedService.getLogs(source, clamped);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
        return new DeveloperLogsResponse(source, clamped, text);
    }

    private static int parseLogLines(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_LOG_LINES;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
    }

    @Override
    public DeveloperDebugRequest getDebugLogging(Request request, Response response) {
        requireActive();
        return currentDebugFlags();
    }

    @Override
    public DeveloperDebugRequest setDebugLogging(Request request, Response response) {
        requireActive();
        DeveloperDebugRequest requested = request.getBodyAs(DeveloperDebugRequest.class);
        if (requested == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        int provided = 0;
        provided += applyDebugSetting(DeveloperDebugSettings.ICAPSERVER, requested.getIcapserver());
        provided += applyDebugSetting(DeveloperDebugSettings.SQUID, requested.getSquid());
        provided += applyDebugSetting(DeveloperDebugSettings.UNBOUND, requested.getUnbound());
        provided += applyDebugSetting(DeveloperDebugSettings.TLS_FORWARDER, requested.getTlsForwarder());
        provided += applyDebugSetting(DeveloperDebugSettings.QUIC_PROXY, requested.getQuicProxy());
        if (provided == 0) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        return currentDebugFlags();
    }

    private int applyDebugSetting(String service, Boolean requested) {
        if (requested == null) {
            return 0;
        }
        boolean on = requested;
        if (debugSettings.isEnabled(service) != on) {
            debugSettings.setEnabled(service, on);
            if (DeveloperDebugSettings.ICAPSERVER.equals(service)) {
                Configurator.setRootLevel(on ? Level.DEBUG : Level.INFO);
                Configurator.setLevel("org.eclipse.jetty", Level.WARN);
            } else if (DeveloperDebugSettings.SQUID.equals(service)) {
                squidConfigController.updateSquidConfig();
                privilegedService.applyDebug(service, on);
            } else {
                privilegedService.applyDebug(service, on);
            }
        }
        return 1;
    }

    private DeveloperDebugRequest currentDebugFlags() {
        return new DeveloperDebugRequest(
                debugSettings.isEnabled(DeveloperDebugSettings.ICAPSERVER),
                debugSettings.isEnabled(DeveloperDebugSettings.SQUID),
                debugSettings.isEnabled(DeveloperDebugSettings.UNBOUND),
                debugSettings.isEnabled(DeveloperDebugSettings.TLS_FORWARDER),
                debugSettings.isEnabled(DeveloperDebugSettings.QUIC_PROXY));
    }

    @Override
    public List<DeveloperServiceStatus> getServices(Request request, Response response) {
        requireActive();
        return privilegedService.getServices();
    }

    @Override
    public void restartService(Request request, Response response) {
        requireActive();
        String unit = request.getHeader("unit");
        if (unit == null || unit.isBlank()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            privilegedService.restartService(unit);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
        response.setResponseNoContent();
    }

    @Override
    public DeveloperCertificateInfo getCertificates(Request request, Response response) {
        requireActive();
        EblockerCa ca = sslService.getCa();
        if (ca == null) {
            return null;
        }
        return mapCertificate(ca.getCertificate());
    }

    @Override
    public DeveloperCertificateInfo regenerateCa(Request request, Response response) {
        requireActive();
        CaOptions options = sslService.getDefaultCaOptions();
        if (options == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            sslService.generateCa(options);
        } catch (PkiException e) {
            throw new ConflictException("adminconsole.developer.error.caGenerationFailed", e);
        }
        EblockerCa ca = sslService.getCa();
        if (ca == null) {
            return null;
        }
        return mapCertificate(ca.getCertificate());
    }

    private static DeveloperCertificateInfo mapCertificate(X509Certificate certificate) {
        if (certificate == null) {
            return null;
        }
        String fingerprint;
        try {
            fingerprint = prettyPrintHex(DigestUtils.getSha256Digest().digest(certificate.getEncoded()));
        } catch (CertificateEncodingException e) {
            throw new IllegalStateException("Could not encode CA certificate", e);
        }
        return new DeveloperCertificateInfo(
                certificate.getSubjectX500Principal().getName(),
                fingerprint,
                certificate.getSerialNumber().toString(16),
                certificate.getNotBefore().getTime(),
                certificate.getNotAfter().getTime(),
                true);
    }

    private static String prettyPrintHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(':');
            }
            sb.append(String.format("%02X", bytes[i]));
        }
        return sb.toString();
    }

    @Override
    public void clearCertificateCache(Request request, Response response) {
        requireActive();
        try {
            int exitCode = scriptRunner.runScript(CLEAR_CERT_CACHE_SCRIPT);
            if (exitCode != 0) {
                throw new ConflictException("adminconsole.developer.error.cacheClearFailed");
            }
        } catch (IOException e) {
            throw new ConflictException("adminconsole.developer.error.cacheClearFailed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConflictException("adminconsole.developer.error.cacheClearFailed", e);
        }
        response.setResponseNoContent();
    }

    @Inject
    private org.eblocker.server.common.data.HistoryArchive history;

    @Override
    public Map<String, Object> historySettings(Request request, Response response) {
        requireHistoryAdmin(request);
        try {
            Map<String, Object> status = new java.util.LinkedHashMap<>(history.status());
            if (statistics != null) {
                try {
                    status.put("statistics", statistics.get().status());
                } catch (IOException | RuntimeException e) {
                    status.put("statisticsUnavailable", true);
                }
            }
            return status;
        } catch (IOException e) {
            throw new ConflictException("adminconsole.developer.error.historyUnavailable", e);
        }
    }

    @Override
    public Map<String, Object> configureHistory(Request request, Response response) {
        requireHistoryAdmin(request);
        JsonNode body = request.getBodyAs(JsonNode.class);
        if (body == null || !body.isObject()) throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        Map<String, Integer> selected = new java.util.LinkedHashMap<>();
        body.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isInt()) throw new BadRequestException("adminconsole.developer.error.invalidRequest");
            selected.put(entry.getKey(), entry.getValue().intValue());
        });
        try {
            history.configure(selected);
            Map<String, Object> status = new java.util.LinkedHashMap<>(history.status());
            if (statistics != null) {
                try {
                    status.put("statistics", statistics.get().status());
                } catch (IOException | RuntimeException e) {
                    status.put("statisticsUnavailable", true);
                }
            }
            return status;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        } catch (IOException e) {
            throw new ConflictException("adminconsole.developer.error.historyUnavailable", e);
        }
    }

    private void requireHistoryAdmin(Request request) {
        requireActive();
        // SecurityProcessor validates the session. Without a configured password,
        // however, even an ADMINCONSOLE session may be issued anonymously.
        if (request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT) != AppContext.ADMINCONSOLE
                || !securityService.isPasswordRequired()) {
            throw new ForbiddenException("adminconsole.developer.error.adminPasswordRequired");
        }
    }

    private String confirmedDevice(JsonNode body) {
        String deviceId = body == null ? null : body.path("deviceId").textValue();
        if (deviceId == null || !deviceId.matches("device:[a-fA-F0-9]{12}")
                || !deviceId.equals(body.path("confirmedDeviceId").textValue())
                || deviceService.getDeviceById(deviceId) == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        return deviceId;
    }

    @Override
    public void purgeFirewallHistory(Request request, Response response) {
        requireHistoryAdmin(request);
        recorder.purgeHistory(confirmedDevice(request.getBodyAs(JsonNode.class)));
        response.setResponseNoContent();
    }

    @Override
    public void purgeHistory(Request request, Response response) {
        requireHistoryAdmin(request);
        JsonNode body = request.getBodyAs(JsonNode.class);
        String scope = body == null ? null : body.path("scope").textValue();
        if (scope == null || !scope.equals(body.path("confirmedScope").textValue())
                || (!"DEVICE".equals(scope) && (body.has("deviceId") || body.has("confirmedDeviceId")))) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        switch (scope) {
            case "EVENTS" -> events.deleteAllEvents();
            case "HTTPS" -> warnings.clearFailedConnections();
            case "TOTALS" -> {
                filters.resetTotalStatistics();
                blockedDomains.resetStats();
            }
            case "DEVICE" -> blockedDomains.resetStats(confirmedDevice(body));
            default -> throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        response.setResponseNoContent();
    }

    @Override
    public String ping(Request request, Response response) {
        return runDiagnostic("ping", request);
    }

    @Override
    public String traceroute(Request request, Response response) {
        return runDiagnostic("traceroute", request);
    }

    private String runDiagnostic(String kind, Request request) {
        requireActive();
        DeveloperToolRequest toolRequest = request.getBodyAs(DeveloperToolRequest.class);
        String host = toolRequest == null ? null : toolRequest.getHost();
        if (host == null || host.isBlank()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            return privilegedService.runDiag(kind, host);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
    }

    @Override
    public String dnsQuery(Request request, Response response) {
        requireActive();
        DeveloperToolRequest toolRequest = request.getBodyAs(DeveloperToolRequest.class);
        String name = toolRequest == null ? null
                : (toolRequest.getName() != null ? toolRequest.getName() : toolRequest.getHost());
        if (name == null || name.isBlank()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        String type = toolRequest.getType();
        if (type == null || type.isBlank()) {
            type = "A";
        }
        try {
            return dnsQueryService.query(name, type);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
    }

    @Override
    public DeveloperSystemInfo getSystemInfo(Request request, Response response) {
        requireActive();
        return DeveloperSystemInfo.collect();
    }

    private void requireActive() {
        if (!modeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }

    private DeveloperStatus buildStatus() {
        DeveloperModeStatus modeStatus = modeService.getStatus();
        if (!modeService.isActive()) {
            return new DeveloperStatus(false, null,
                    modeStatus == null ? null : modeStatus.getDeviceId(),
                    modeStatus == null ? null : modeStatus.getServerUrl(),
                    false, false, false, 0);
        }
        if (modeStatus == null) {
            return new DeveloperStatus(true, null, null, null, false, false, false, 0);
        }
        List<DeveloperSshKey> sshKeys = privilegedService.listSshKeys();
        int sshKeyCount = sshKeys == null ? 0 : sshKeys.size();
        return new DeveloperStatus(modeStatus.isActive(), modeStatus.getActivatedAt(),
                modeStatus.getDeviceId(), modeStatus.getServerUrl(),
                privilegedService.isSshEnabled(), privilegedService.isSshRunning(),
                privilegedService.isRootPasswordSet(), sshKeyCount);
    }

    private static String activationErrorKey(DeveloperActivationError error) {
        if (error == null) {
            return "adminconsole.developer.error.invalidResponse";
        }
        switch (error) {
            case INVALID_KEY:
                return "adminconsole.developer.error.invalidKey";
            case RATE_LIMITED:
                return "adminconsole.developer.error.rateLimited";
            case SERVER_UNREACHABLE:
                return "adminconsole.developer.error.serverUnreachable";
            case SERVER_ERROR:
                return "adminconsole.developer.error.serverError";
            case INVALID_RESPONSE:
                return "adminconsole.developer.error.invalidResponse";
            default:
                return "adminconsole.developer.error.invalidResponse";
        }
    }
}
