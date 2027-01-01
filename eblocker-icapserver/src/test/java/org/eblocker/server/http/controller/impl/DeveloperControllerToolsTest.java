package org.eblocker.server.http.controller.impl;

import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;
import org.eblocker.server.common.data.CaOptions;
import org.eblocker.server.common.developer.DeveloperCertificateInfo;
import org.eblocker.server.common.developer.DeveloperDebugRequest;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperLogsResponse;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperServiceStatus;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.ssl.EblockerCa;
import org.eblocker.server.common.ssl.PkiException;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.ssl.SslTestUtils;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.data.statistic.BlockedDomainsStatisticService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.http.security.SecurityService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class DeveloperControllerToolsTest {

    private DeveloperModeService modeService;
    private DeveloperPrivilegedService privilegedService;
    private DeveloperDebugSettings debugSettings;
    private SquidConfigController squidConfigController;
    private SslService sslService;
    private ScriptRunner scriptRunner;
    private DeveloperDnsQueryService dnsQueryService;
    private DeveloperControllerImpl controller;
    private final Map<String, Boolean> debugState = new HashMap<>();
    private EblockerCa eblockerCa;

    @BeforeEach
    void setUp() throws Exception {
        modeService = Mockito.mock(DeveloperModeService.class);
        privilegedService = Mockito.mock(DeveloperPrivilegedService.class);
        debugSettings = Mockito.mock(DeveloperDebugSettings.class);
        squidConfigController = Mockito.mock(SquidConfigController.class);
        sslService = Mockito.mock(SslService.class);
        scriptRunner = Mockito.mock(ScriptRunner.class);
        dnsQueryService = Mockito.mock(DeveloperDnsQueryService.class);
        when(debugSettings.isEnabled(anyString())).thenAnswer(
                invocation -> Boolean.TRUE.equals(debugState.get(invocation.getArgument(0))));
        doAnswer(invocation -> {
            debugState.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(debugSettings).setEnabled(anyString(), anyBoolean());

        eblockerCa = new EblockerCa(SslTestUtils.loadCertificateAndKey(
                SslTestUtils.CA_RESOURCE, SslTestUtils.UNIT_TEST_CA_PASSWORD));
        controller = new DeveloperControllerImpl(modeService, privilegedService, debugSettings,
                squidConfigController, sslService, scriptRunner, dnsQueryService,
                Mockito.mock(SecurityService.class), Mockito.mock(DeviceService.class),
                Mockito.mock(DomainRequestRecorder.class), Mockito.mock(EventService.class),
                Mockito.mock(FilterStatisticsService.class), Mockito.mock(BlockedDomainsStatisticService.class),
                Mockito.mock(SquidWarningService.class));
    }

    @AfterEach
    void resetLogLevel() {
        Configurator.setRootLevel(Level.INFO);
    }

    private static Request request(HttpMethod method, String uri, String body) {
        return ControllerTestUtils.createRequest(body, method, uri);
    }

    private static void assertForbidden(org.junit.jupiter.api.function.Executable executable) {
        ForbiddenException exception = assertThrows(ForbiddenException.class, executable);
        assertEquals("adminconsole.developer.error.inactive", exception.getMessage());
    }

    private static void assertBadRequest(org.junit.jupiter.api.function.Executable executable) {
        BadRequestException exception = assertThrows(BadRequestException.class, executable);
        assertEquals("adminconsole.developer.error.invalidRequest", exception.getMessage());
    }

    @Test
    void allRoutesAreForbiddenWhenInactive() {
        when(modeService.isActive()).thenReturn(false);

        assertForbidden(() -> controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=system&lines=100", ""),
                new Response()));
        assertForbidden(() -> controller.getDebugLogging(
                request(HttpMethod.GET, "/api/adminconsole/developer/debug-logging", ""), new Response()));
        assertForbidden(() -> controller.setDebugLogging(
                request(HttpMethod.PUT, "/api/adminconsole/developer/debug-logging", "{\"squid\":true}"),
                new Response()));
        assertForbidden(() -> controller.getServices(
                request(HttpMethod.GET, "/api/adminconsole/developer/services", ""), new Response()));
        assertForbidden(() -> {
            Request restart = request(HttpMethod.POST,
                    "/api/adminconsole/developer/services/squid/restart", "");
            restart.addRouteParameter("unit", "squid");
            controller.restartService(restart, new Response());
        });
        assertForbidden(() -> controller.getCertificates(
                request(HttpMethod.GET, "/api/adminconsole/developer/certificates", ""), new Response()));
        assertForbidden(() -> controller.regenerateCa(
                request(HttpMethod.POST, "/api/adminconsole/developer/certificates/ca", ""), new Response()));
        assertForbidden(() -> controller.clearCertificateCache(
                request(HttpMethod.POST, "/api/adminconsole/developer/certificates/cache/clear", ""),
                new Response()));
        assertForbidden(() -> controller.ping(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/ping", "{\"host\":\"1.2.3.4\"}"),
                new Response()));
        assertForbidden(() -> controller.traceroute(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/traceroute", "{\"host\":\"1.2.3.4\"}"),
                new Response()));
        assertForbidden(() -> controller.dnsQuery(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/dns",
                        "{\"name\":\"example.com\",\"type\":\"A\"}"), new Response()));
        assertForbidden(() -> controller.getSystemInfo(
                request(HttpMethod.GET, "/api/adminconsole/developer/system", ""), new Response()));

        verifyNoInteractions(privilegedService, debugSettings, squidConfigController, sslService,
                scriptRunner, dnsQueryService);
    }

    @Test
    void logsDelegatesAndClampsLines() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.getLogs("system", 50)).thenReturn("line-1\nline-2\n");
        when(privilegedService.getLogs("system", 500)).thenReturn("big\n");
        when(privilegedService.getLogs("system", 200)).thenReturn("default\n");

        DeveloperLogsResponse clampedLow = controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=system&lines=10", ""),
                new Response());
        assertEquals("system", clampedLow.getSource());
        assertEquals(50, clampedLow.getLines());
        assertEquals("line-1\nline-2\n", clampedLow.getText());

        DeveloperLogsResponse clampedHigh = controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=system&lines=9999", ""),
                new Response());
        assertEquals(500, clampedHigh.getLines());
        assertEquals("big\n", clampedHigh.getText());

        DeveloperLogsResponse defaults = controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=system", ""),
                new Response());
        assertEquals(200, defaults.getLines());
        assertEquals("default\n", defaults.getText());

        verify(privilegedService).getLogs("system", 50);
        verify(privilegedService).getLogs("system", 500);
        verify(privilegedService).getLogs("system", 200);
    }

    @Test
    void logsRejectsInvalidSourceAndLines() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.getLogs("unknown", 100))
                .thenThrow(new IllegalArgumentException("Invalid log source"));

        assertBadRequest(() -> controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=unknown&lines=100", ""),
                new Response()));
        assertBadRequest(() -> controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=system&lines=abc", ""),
                new Response()));
        assertBadRequest(() -> controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?lines=100", ""),
                new Response()));
        assertBadRequest(() -> controller.getLogs(
                request(HttpMethod.GET, "/api/adminconsole/developer/logs?source=&lines=100", ""),
                new Response()));
    }

    @Test
    void debugLoggingGetReturnsPersistedFlags() {
        when(modeService.isActive()).thenReturn(true);
        debugState.put("icapserver", true);
        debugState.put("squid", true);
        debugState.put("unbound", false);
        debugState.put("tlsForwarder", true);
        debugState.put("quicProxy", false);

        DeveloperDebugRequest flags = controller.getDebugLogging(
                request(HttpMethod.GET, "/api/adminconsole/developer/debug-logging", ""), new Response());

        assertTrue(flags.getIcapserver());
        assertTrue(flags.getSquid());
        assertFalse(flags.getUnbound());
        assertTrue(flags.getTlsForwarder());
        assertFalse(flags.getQuicProxy());
    }

    @Test
    void debugLoggingSetUpdatesOnlyChangedFlagsAndAppliesInOrder() {
        when(modeService.isActive()).thenReturn(true);
        Response response = new Response();

        DeveloperDebugRequest flags = controller.setDebugLogging(
                request(HttpMethod.PUT, "/api/adminconsole/developer/debug-logging",
                        "{\"squid\":true,\"unbound\":true,\"tlsForwarder\":false,\"quicProxy\":false}"),
                response);

        assertTrue(flags.getSquid());
        assertTrue(flags.getUnbound());
        assertFalse(flags.getIcapserver());
        assertFalse(flags.getTlsForwarder());
        assertFalse(flags.getQuicProxy());

        InOrder order = Mockito.inOrder(debugSettings, squidConfigController, privilegedService);
        order.verify(debugSettings).setEnabled("squid", true);
        order.verify(squidConfigController).updateSquidConfig();
        order.verify(privilegedService).applyDebug("squid", true);
        order.verify(debugSettings).setEnabled("unbound", true);
        order.verify(privilegedService).applyDebug("unbound", true);

        verify(debugSettings, never()).setEnabled("icapserver", true);
        verify(debugSettings, never()).setEnabled("tlsForwarder", true);
        verify(debugSettings, never()).setEnabled("tlsForwarder", false);
        verify(debugSettings, never()).setEnabled("quicProxy", false);
        verify(privilegedService, never()).applyDebug("icapserver", true);
        verify(privilegedService, never()).applyDebug("tls-forwarder", true);
        verify(privilegedService, never()).applyDebug("quic-proxy", false);
    }

    @Test
    void debugLoggingSetTogglesIcapserverRootLogLevel() {
        when(modeService.isActive()).thenReturn(true);

        controller.setDebugLogging(
                request(HttpMethod.PUT, "/api/adminconsole/developer/debug-logging", "{\"icapserver\":true}"),
                new Response());
        verify(debugSettings).setEnabled("icapserver", true);
        assertEquals(Level.DEBUG, LogManager.getRootLogger().getLevel());
        verifyNoInteractions(privilegedService, squidConfigController);

        controller.setDebugLogging(
                request(HttpMethod.PUT, "/api/adminconsole/developer/debug-logging", "{\"icapserver\":false}"),
                new Response());
        verify(debugSettings).setEnabled("icapserver", false);
        assertEquals(Level.INFO, LogManager.getRootLogger().getLevel());
    }

    @Test
    void debugLoggingSetRejectsEmptyBody() {
        when(modeService.isActive()).thenReturn(true);

        assertBadRequest(() -> controller.setDebugLogging(
                request(HttpMethod.PUT, "/api/adminconsole/developer/debug-logging", ""), new Response()));
        assertBadRequest(() -> controller.setDebugLogging(
                request(HttpMethod.PUT, "/api/adminconsole/developer/debug-logging", "{}"), new Response()));
        verifyNoInteractions(debugSettings, privilegedService, squidConfigController);
    }

    @Test
    void servicesListAndRestartDelegate() {
        when(modeService.isActive()).thenReturn(true);
        List<DeveloperServiceStatus> services = List.of(
                new DeveloperServiceStatus("icapserver", "active", "running", 1));
        when(privilegedService.getServices()).thenReturn(services);

        List<DeveloperServiceStatus> result = controller.getServices(
                request(HttpMethod.GET, "/api/adminconsole/developer/services", ""), new Response());
        assertEquals(services, result);

        Response response = new Response();
        Request restart = request(HttpMethod.POST,
                "/api/adminconsole/developer/services/squid/restart", "");
        restart.addRouteParameter("unit", "squid");
        controller.restartService(restart, response);
        verify(privilegedService).restartService("squid");
        assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
    }

    @Test
    void restartRejectsMissingOrInvalidUnit() {
        when(modeService.isActive()).thenReturn(true);
        Mockito.doThrow(new IllegalArgumentException("Invalid service unit"))
                .when(privilegedService).restartService("bad");

        assertBadRequest(() -> controller.restartService(
                request(HttpMethod.POST, "/api/adminconsole/developer/services/bad/restart", ""),
                new Response()));
        Request bad = request(HttpMethod.POST, "/api/adminconsole/developer/services/bad/restart", "");
        bad.addRouteParameter("unit", "bad");
        assertBadRequest(() -> controller.restartService(bad, new Response()));
        assertBadRequest(() -> controller.restartService(
                request(HttpMethod.POST, "/api/adminconsole/developer/services//restart", ""),
                new Response()));
    }

    @Test
    void certificatesMapsCaFields() throws Exception {
        when(modeService.isActive()).thenReturn(true);
        when(sslService.getCa()).thenReturn(eblockerCa);

        DeveloperCertificateInfo info = controller.getCertificates(
                request(HttpMethod.GET, "/api/adminconsole/developer/certificates", ""), new Response());

        X509Certificate cert = eblockerCa.getCertificate();
        assertEquals(cert.getSubjectX500Principal().getName(), info.getSubject());
        assertEquals(sha256Fingerprint(cert), info.getSha256Fingerprint());
        assertEquals(cert.getSerialNumber().toString(16), info.getSerial());
        assertEquals(cert.getNotBefore().getTime(), info.getNotBefore());
        assertEquals(cert.getNotAfter().getTime(), info.getNotAfter());
        assertTrue(info.isPemAvailable());
    }

    @Test
    void certificatesWithoutCaReturnNull() {
        when(modeService.isActive()).thenReturn(true);
        when(sslService.getCa()).thenReturn(null);

        assertNull(controller.getCertificates(
                request(HttpMethod.GET, "/api/adminconsole/developer/certificates", ""), new Response()));
    }

    @Test
    void regenerateCaUsesDefaultOptionsAndReturnsUpdatedInfo() throws Exception {
        when(modeService.isActive()).thenReturn(true);
        CaOptions defaultOptions = new CaOptions();
        when(sslService.getDefaultCaOptions()).thenReturn(defaultOptions);
        when(sslService.getCa()).thenReturn(eblockerCa);

        DeveloperCertificateInfo info = controller.regenerateCa(
                request(HttpMethod.POST, "/api/adminconsole/developer/certificates/ca", ""), new Response());

        verify(sslService).generateCa(defaultOptions);
        assertEquals(eblockerCa.getCertificate().getSubjectX500Principal().getName(), info.getSubject());
        assertTrue(info.isPemAvailable());
    }

    @Test
    void regenerateCaMapsPkiFailureToConflict() {
        when(modeService.isActive()).thenReturn(true);
        CaOptions defaultOptions = new CaOptions();
        when(sslService.getDefaultCaOptions()).thenReturn(defaultOptions);
        try {
            Mockito.doThrow(new PkiException("boom")).when(sslService).generateCa(defaultOptions);
        } catch (PkiException e) {
            throw new RuntimeException(e);
        }

        ConflictException exception = assertThrows(ConflictException.class,
                () -> controller.regenerateCa(
                        request(HttpMethod.POST, "/api/adminconsole/developer/certificates/ca", ""),
                        new Response()));
        assertEquals("adminconsole.developer.error.caGenerationFailed", exception.getMessage());
    }

    @Test
    void clearCertificateCacheRunsExistingScript() throws Exception {
        when(modeService.isActive()).thenReturn(true);
        when(scriptRunner.runScript("clear_certificate_cache")).thenReturn(0);
        Response response = new Response();

        controller.clearCertificateCache(
                request(HttpMethod.POST, "/api/adminconsole/developer/certificates/cache/clear", ""), response);

        verify(scriptRunner).runScript("clear_certificate_cache");
        assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
    }

    @Test
    void clearCertificateCacheMapsFailureToConflict() throws Exception {
        when(modeService.isActive()).thenReturn(true);
        when(scriptRunner.runScript("clear_certificate_cache")).thenReturn(1);

        ConflictException exception = assertThrows(ConflictException.class,
                () -> controller.clearCertificateCache(
                        request(HttpMethod.POST, "/api/adminconsole/developer/certificates/cache/clear", ""),
                        new Response()));
        assertEquals("adminconsole.developer.error.cacheClearFailed", exception.getMessage());
    }

    @Test
    void pingAndTracerouteDelegateAndValidateHost() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.runDiag("ping", "1.2.3.4")).thenReturn("PING 1.2.3.4\n");
        when(privilegedService.runDiag("traceroute", "example.com")).thenReturn("TRACE example.com\n");
        when(privilegedService.runDiag("ping", "bad host"))
                .thenThrow(new IllegalArgumentException("Invalid host"));

        assertEquals("PING 1.2.3.4\n", controller.ping(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/ping", "{\"host\":\"1.2.3.4\"}"),
                new Response()));
        assertEquals("TRACE example.com\n", controller.traceroute(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/traceroute",
                        "{\"host\":\"example.com\"}"), new Response()));
        assertBadRequest(() -> controller.ping(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/ping", "{}"), new Response()));
        assertBadRequest(() -> controller.ping(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/ping", ""), new Response()));
        assertBadRequest(() -> controller.ping(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/ping", "{\"host\":\"bad host\"}"),
                new Response()));
        verify(privilegedService).runDiag("ping", "1.2.3.4");
        verify(privilegedService).runDiag("traceroute", "example.com");
    }

    @Test
    void dnsToolDelegatesWithOptionalTypeAndValidatesInput() {
        when(modeService.isActive()).thenReturn(true);
        when(dnsQueryService.query("example.com", "AAAA")).thenReturn("example.com. 300 IN AAAA 2001:db8::1\n");
        when(dnsQueryService.query("example.com", "A")).thenReturn("example.com. 300 IN A 1.2.3.4\n");
        when(dnsQueryService.query("bad name", "A")).thenThrow(new IllegalArgumentException("Invalid name"));

        assertEquals("example.com. 300 IN AAAA 2001:db8::1\n", controller.dnsQuery(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/dns",
                        "{\"name\":\"example.com\",\"type\":\"AAAA\"}"), new Response()));
        assertEquals("example.com. 300 IN A 1.2.3.4\n", controller.dnsQuery(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/dns",
                        "{\"name\":\"example.com\"}"), new Response()));
        assertBadRequest(() -> controller.dnsQuery(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/dns", "{}"), new Response()));
        assertBadRequest(() -> controller.dnsQuery(
                request(HttpMethod.POST, "/api/adminconsole/developer/tools/dns",
                        "{\"name\":\"bad name\",\"type\":\"A\"}"), new Response()));
        verify(dnsQueryService).query("example.com", "AAAA");
        verify(dnsQueryService).query("example.com", "A");
    }

    @Test
    void systemInfoReturnsExpectedFields() {
        when(modeService.isActive()).thenReturn(true);

        DeveloperSystemInfo info = controller.getSystemInfo(
                request(HttpMethod.GET, "/api/adminconsole/developer/system", ""), new Response());

        assertNotNull(info);
        assertTrue(info.getUptimeSeconds() >= 0);
        assertTrue(info.getProcessors() > 0);
        assertTrue(info.getMemoryTotalBytes() > 0);
        assertTrue(info.getMemoryAvailableBytes() >= 0);
        assertTrue(info.getDiskTotalBytes() >= 0);
        assertNotNull(info.getInterfaces());
        assertNotNull(info.getRoutes());
        assertFalse(info.getDiskPath() == null || info.getDiskPath().isEmpty());
    }

    private static String sha256Fingerprint(X509Certificate cert) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digest.length; i++) {
            if (i > 0) {
                sb.append(':');
            }
            sb.append(String.format("%02X", digest[i]));
        }
        return sb.toString();
    }
}
