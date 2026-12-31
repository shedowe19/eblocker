/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.crypto.pki.CertificateAndKey;
import org.eblocker.server.common.data.CaOptions;
import org.eblocker.server.common.data.Certificate;
import org.eblocker.server.common.data.DashboardSslStatus;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserProfileModule;
import org.eblocker.server.common.data.UserProfileModule.InternetAccessRestrictionMode;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.session.UserAgentInfo;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.ssl.EblockerCa;
import org.eblocker.server.common.ssl.PkiException;
import org.eblocker.server.common.ssl.SslCertificateClientInstallationTracker;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.ssl.SslTestUtils;
import org.eblocker.server.common.transaction.TransactionIdentifier;
import org.eblocker.server.http.controller.impl.SSLControllerImpl.SslState;
import org.eblocker.server.http.model.SslWhitelistEntryDto;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.service.AutoTrustAppService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.FailedConnectionSuggestionService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.SSLWhitelistService;
import org.eblocker.server.http.service.UserAgentService;
import org.eblocker.server.http.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.io.IOException;
import java.math.BigInteger;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import javax.security.auth.x500.X500Principal;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

public class SSLControllerImplTest {
    private SSLControllerImpl controller;
    private SslService sslService;
    private SSLWhitelistService whitelistDomainStore;
    private SslCertificateClientInstallationTracker tracker;
    private DeviceService deviceService;
    private SessionStore sessionStore;
    private PageContextStore pageContextStore;
    private UserService userService;
    private ParentalControlService parentalControlService;
    private SquidWarningService squidWarningService;
    private FailedConnectionSuggestionService failedConnectionSuggestionService;
    private NetworkStateMachine networkStateMachine;
    private CertificateAndKey unitTestCaCertificateAndKey;
    private UserAgentService userAgentService;
    private AutoTrustAppService autoTrustAppService;
    private static ObjectMapper objectMapper;

    @BeforeEach
    public void setUp() throws Exception {
        sslService = Mockito.mock(SslService.class);
        whitelistDomainStore = Mockito.mock(SSLWhitelistService.class);
        tracker = Mockito.mock(SslCertificateClientInstallationTracker.class);
        deviceService = Mockito.mock(DeviceService.class);
        sessionStore = Mockito.mock(SessionStore.class);
        pageContextStore = Mockito.mock(PageContextStore.class);
        userService = Mockito.mock(UserService.class);
        parentalControlService = Mockito.mock(ParentalControlService.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        squidWarningService = Mockito.mock(SquidWarningService.class);
        failedConnectionSuggestionService = Mockito.mock(FailedConnectionSuggestionService.class);
        userAgentService = Mockito.mock(UserAgentService.class);
        autoTrustAppService = Mockito.mock(AutoTrustAppService.class);

        objectMapper = new ObjectMapper();

        controller = new SSLControllerImpl(
                sslService,
                whitelistDomainStore,
                tracker,
                deviceService,
                sessionStore,
                pageContextStore,
                userService,
                parentalControlService,
                squidWarningService,
                failedConnectionSuggestionService,
                networkStateMachine,
                objectMapper,
                userAgentService,
                autoTrustAppService
        );

        // load unit test ca
        unitTestCaCertificateAndKey = SslTestUtils.loadCertificateAndKey(SslTestUtils.CA_RESOURCE, SslTestUtils.UNIT_TEST_CA_PASSWORD);
    }

    @AfterEach
    public void tearDown() {
    }

    @Test
    public void testAreCertificatesReadyCertificatesReady() {
        // Certificates are ready
        when(sslService.getCa()).thenReturn(new EblockerCa(null));
        // Call to controller
        assertTrue(controller.areCertificatesReady(null, null));
        // Verify
        Mockito.verify(sslService).getCa();
    }

    @Test
    public void testAreCertificatesReadyCertificatesNotReady() {
        // Certificates are not ready
        when(sslService.getCa()).thenReturn(null);
        // Call to controller
        assertFalse(controller.areCertificatesReady(null, null));
        // Verify
        Mockito.verify(sslService).getCa();
    }

    @Test
    public void testSetSslStateEnabledNoCaOptions() throws IOException, PkiException {
        // State: enabled, no CaOptions
        SslState newState = new SslState();
        newState.setEnabled(true);
        newState.setCaOptions(null);
        // Request containing new state
        Request request = Mockito.mock(Request.class);
        when(request.getBodyAs(any())).thenReturn(newState);
        // Actual call to controller
        controller.setSSLState(request, null);
        // Verify
        Mockito.verify(sslService).enableSsl();
        Mockito.verify(sslService, never()).generateCa(any());
        Mockito.verify(sslService, never()).disableSsl();
    }

    @Test
    public void testSetSslStateEnabledCaOptionsGiven() throws PkiException, IOException {
        // State: enabled, CaOptions given
        SslState newStateWithOptions = new SslState();
        newStateWithOptions.setEnabled(true);
        newStateWithOptions.setCaOptions(new CaOptions());
        // Request containing new state
        Request request = Mockito.mock(Request.class);
        when(request.getBodyAs(any())).thenReturn(newStateWithOptions);
        // Actual call to controller
        controller.setSSLState(request, null);
        // Verify
        Mockito.verify(sslService).enableSsl();
        Mockito.verify(sslService).generateCa(any());
        Mockito.verify(sslService, never()).disableSsl();
    }

    @Test
    public void testSetSslStateDisabled() throws IOException, PkiException {
        // State: disabled
        SslState newStateDisabled = new SslState();
        newStateDisabled.setEnabled(false);
        newStateDisabled.setCaOptions(null);
        // Request containing new state
        Request request = Mockito.mock(Request.class);
        when(request.getBodyAs(any())).thenReturn(newStateDisabled);
        // Actual call to controller
        controller.setSSLState(request, null);
        // Verify
        Mockito.verify(sslService, never()).enableSsl();
        Mockito.verify(sslService, never()).generateCa(any());
        Mockito.verify(sslService).disableSsl();
    }

    @Test
    public void testGetSslState() {
        when(sslService.isSslEnabled()).thenReturn(true);
        // Call to controller
        assertTrue(controller.getSSLState(null, null));
        // Verify
        Mockito.verify(sslService).isSslEnabled();
    }

    @Test
    public void testRemoveWhitelistedUrl() throws Exception {
        String url = "www.value.url";
        Map<String, String> map = new HashMap<String, String>();
        map.put("name", "value-name");
        map.put("url", url);
        // Request containing URL
        Request request = Mockito.mock(Request.class);
        when(request.getBodyAs(any())).thenReturn(map);
        // Actual call to controller
        controller.removeWhitelistedUrl(request, null);
        // Verify
        Mockito.verify(whitelistDomainStore).removeDomain(url);
    }

    @Test
    public void testAddUrlToWhitelist() {
        String[] domains = new String[]{ "www.value.url", "api.value.url" };
        String label = "name of url";

        SslWhitelistEntryDto entry = new SslWhitelistEntryDto(label, Arrays.asList(domains));

        // Request containing URL
        Request request = Mockito.mock(Request.class);
        when(request.getBodyAs(SslWhitelistEntryDto.class)).thenReturn(entry);

        // Actual call to controller
        controller.addUrlToSSLWhitelist(request, null);

        // Verify
        Mockito.verify(whitelistDomainStore).addDomain(domains[0], label);
        Mockito.verify(whitelistDomainStore).addDomain(domains[1], label);
    }

    @Test
    public void testMarkCertificateStatus() {
        String deviceId = "device:11:22:33:44:55:66";
        String userAgent = "Mozilla Firefox";
        String serialNumber = "42";
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request containing data
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        when(request.getHeader(eq("User-Agent"))).thenReturn(userAgent);
        when(request.getHeader(eq("serialNumber"))).thenReturn(serialNumber);
        // Session handling
        Session session = Mockito.mock(Session.class);
        when(session.getDeviceId()).thenReturn(deviceId);
        when(sessionStore.getSession(any())).thenReturn(session);
        // Response
        Response response = Mockito.mock(Response.class);
        // Actual call to controller
        controller.markCertificateStatus(request, response);
        // Verify
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(request).getHeader(eq("User-Agent"));
        Mockito.verify(request).getHeader(eq("serialNumber"));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(tracker)
                .markCertificateAsInstalled(eq(deviceId), eq(userAgent), eq(new BigInteger(serialNumber)), eq(false));
        Mockito.verify(response).addHeader(eq("Access-Control-Allow-Origin"), eq("*"));
        Mockito.verify(response).setResponseCode(eq(HttpResponseStatus.NO_CONTENT.code()));
    }

    @Test
    public void testMarkCertificateStatusRequestCorrupted() {
        String deviceId = "device:11:22:33:44:55:66";
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request containing the data contains corrupted/incomplete data
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        when(request.getHeader(eq("User-Agent"))).thenReturn(null);
        when(request.getHeader(eq("serialNumber"))).thenReturn(null);
        // Session handling
        Session session = Mockito.mock(Session.class);
        when(session.getDeviceId()).thenReturn(deviceId);
        when(sessionStore.getSession(any())).thenReturn(session);
        // Response
        Response response = Mockito.mock(Response.class);
        // Actual call to controller
        Assertions.assertThrows(BadRequestException.class, () -> controller.markCertificateStatus(request, null));
        // Verify
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(request).getHeader(eq("User-Agent"));
        Mockito.verify(request).getHeader(eq("serialNumber"));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verifyNoInteractions(tracker, response);
    }

    @Test
    public void testMarkCertificateStatusRejectsInvalidSerialNumbers() {
        String deviceId = "device:11:22:33:44:55:66";
        String userAgent = "Mozilla Firefox";
        for (String serialNumber : Arrays.asList(null, "", "   ", "undefined", "UNDEFINED", "null", "abc", "12x", "-1", "1.5", "0")) {
            TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
            Request request = Mockito.mock(Request.class);
            when(request.getAttachment(eq("transactionIdentifier"))).thenReturn(txId);
            when(request.getHeader(eq("User-Agent"))).thenReturn(userAgent);
            when(request.getHeader(eq("serialNumber"))).thenReturn(serialNumber);
            Session session = Mockito.mock(Session.class);
            when(session.getDeviceId()).thenReturn(deviceId);
            when(sessionStore.getSession(any())).thenReturn(session);
            Response response = Mockito.mock(Response.class);

            Assertions.assertThrows(BadRequestException.class,
                    () -> controller.markCertificateStatus(request, response),
                    "serial header: " + serialNumber);
            Mockito.verifyNoInteractions(tracker, response);
        }
    }

    @Test
    public void testMarkCertificateStatusRejectsMissingDeviceOrUserAgent() {
        for (String deviceId : Arrays.asList(null, "", "   ")) {
            TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
            Request request = Mockito.mock(Request.class);
            when(request.getAttachment(eq("transactionIdentifier"))).thenReturn(txId);
            when(request.getHeader(eq("User-Agent"))).thenReturn("Mozilla Firefox");
            when(request.getHeader(eq("serialNumber"))).thenReturn("42");
            Session session = Mockito.mock(Session.class);
            when(session.getDeviceId()).thenReturn(deviceId);
            when(sessionStore.getSession(any())).thenReturn(session);
            Response response = Mockito.mock(Response.class);

            Assertions.assertThrows(BadRequestException.class,
                    () -> controller.markCertificateStatus(request, response),
                    "device id: " + deviceId);
            Mockito.verifyNoInteractions(tracker, response);
        }
        for (String userAgent : Arrays.asList(null, "", "   ")) {
            TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
            Request request = Mockito.mock(Request.class);
            when(request.getAttachment(eq("transactionIdentifier"))).thenReturn(txId);
            when(request.getHeader(eq("User-Agent"))).thenReturn(userAgent);
            when(request.getHeader(eq("serialNumber"))).thenReturn("42");
            Session session = Mockito.mock(Session.class);
            when(session.getDeviceId()).thenReturn("device:11:22:33:44:55:66");
            when(sessionStore.getSession(any())).thenReturn(session);
            Response response = Mockito.mock(Response.class);

            Assertions.assertThrows(BadRequestException.class,
                    () -> controller.markCertificateStatus(request, response),
                    "user agent: " + userAgent);
            Mockito.verifyNoInteractions(tracker, response);
        }
    }

    @Test
    public void testCreateNewRootCertificateFails() throws PkiException {
        // CA Options
        CaOptions caOptions = Mockito.mock(CaOptions.class);
        // Request
        Request request = Mockito.mock(Request.class);
        when(request.getBodyAs(any())).thenReturn(caOptions);
        // SSL Service
        doThrow(new PkiException("exception")).when(sslService).generateCa(any());
        // Call to controller
        boolean exceptionCatched = false;
        try {
            controller.createNewRootCA(request, null);
            // Exception expected
            assertTrue(false);
        } catch (Exception e) {
            exceptionCatched = true;
        }
        assertTrue(exceptionCatched);
        Mockito.verify(request).getBodyAs(eq(CaOptions.class));
        Mockito.verify(sslService).generateCa(any(CaOptions.class));
    }

    @Test
    public void testGetDefaultCaOptions() {
        // Call to controller
        controller.getDefaultCaOptions(null, null);
        // Verify
        Mockito.verify(sslService).getDefaultCaOptions();
    }

    @Test
    public void testGetRootCaCertificate() {
        // CA
        EblockerCa ca = Mockito.mock(EblockerCa.class);
        when(ca.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        // SSL service
        when(sslService.getCa()).thenReturn(ca);
        // Call to controller
        Certificate result = controller.getRootCaCertificate(null, null);
        // Verify
        Mockito.verify(sslService, times(2)).getCa();
        Mockito.verify(ca).getCertificate();
        assertEquals("/CN=unit-test-root",
                result.getDistinguishedName().toString());
        assertEquals(new BigInteger("113402347514200015148051599106157440534"), result.getSerialNumber());
        Assertions.assertTrue(result.getNotAfter().after(new Date()));
        Assertions.assertTrue(result.getNotBefore().before(new Date()));
        // Fingerprint not tested
    }

    @Test
    public void testGetRootCertificateNotFound() {
        when(sslService.getCa()).thenReturn(null);
        // Call to controller
        Certificate result = controller.getRootCaCertificate(null, null);
        // Verify
        assertEquals(null, result);
        Mockito.verify(sslService).getCa();
    }

    @Test
    public void testGetRenewalCertificate() throws CertificateEncodingException {
        // CA
        EblockerCa ca = Mockito.mock(EblockerCa.class);
        when(ca.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        // SSL service
        when(sslService.getRenewalCa()).thenReturn(ca);
        // Call to controller
        Certificate result = controller.getRenewalCertificate();
        // Verify
        Mockito.verify(sslService, times(2)).getRenewalCa();
        Mockito.verify(ca).getCertificate();
        assertEquals("/CN=unit-test-root",
                result.getDistinguishedName().toString());
        assertEquals(new BigInteger("113402347514200015148051599106157440534"), result.getSerialNumber());
        Assertions.assertTrue(result.getNotAfter().after(new Date()));
        Assertions.assertTrue(result.getNotBefore().before(new Date()));
        // Fingerprint not tested
    }

    @Test
    public void publicDownloadWhileDeviceLearningIsPendingDoesNotChangeAnyDevice() throws Exception {
        EblockerCa ca = Mockito.mock(EblockerCa.class);
        when(ca.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        when(sslService.getCa()).thenReturn(ca);
        when(sslService.getRenewalCa()).thenReturn(ca);
        when(sessionStore.getSession(any())).thenThrow(new SessionStore.UnknownDeviceException());
        Request request = Mockito.mock(Request.class);
        Response response = Mockito.mock(Response.class);
        assertPublicCertificate(controller.getCACertificateByteStream(request, response));
        assertPublicCertificate(controller.getCACertificateByteStreamForFirefox(request, response));
        assertPublicCertificate(controller.getRenewalCertificateByteStreamForFirefox(request, response));
        Mockito.verifyNoInteractions(deviceService, networkStateMachine);
    }

    private void assertPublicCertificate(io.netty.buffer.ByteBuf bytes) throws Exception {
        try {
            String pem = bytes.toString(java.nio.charset.StandardCharsets.US_ASCII);
            assertFalse(pem.contains("PRIVATE KEY"));
            assertEquals(unitTestCaCertificateAndKey.getCertificate(),
                    java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(
                            new io.netty.buffer.ByteBufInputStream(bytes)));
        } finally {
            bytes.release();
        }
    }

    @Test
    public void knownCertificateClientStillGetsDeviceActivation() throws Exception {
        EblockerCa ca = Mockito.mock(EblockerCa.class);
        when(ca.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        when(sslService.getCa()).thenReturn(ca);
        Session session = Mockito.mock(Session.class);
        when(sessionStore.getSession(any())).thenReturn(session);
        when(session.getDeviceId()).thenReturn("client");
        Device device = new Device();
        device.setOperatingUser(5);
        device.setSslEnabled(false);
        when(deviceService.getDeviceById("client")).thenReturn(device);
        UserModule user = Mockito.mock(UserModule.class);
        when(userService.getUserById(5)).thenReturn(user);
        when(user.getAssociatedProfileId()).thenReturn(7);
        when(parentalControlService.getProfile(7)).thenReturn(Mockito.mock(UserProfileModule.class));
        assertPublicCertificate(controller.getCACertificateByteStream(
                Mockito.mock(Request.class), Mockito.mock(Response.class)));
        assertTrue(device.isSslEnabled());
        Mockito.verify(deviceService).updateDevice(device);
        Mockito.verify(networkStateMachine).deviceStateChanged(device);
    }

    @Test
    public void unexpectedSessionErrorsAreNotIgnored() {
        when(sslService.getCa()).thenReturn(Mockito.mock(EblockerCa.class));
        when(sessionStore.getSession(any())).thenThrow(new IllegalStateException());
        Assertions.assertThrows(IllegalStateException.class, () -> controller.getCACertificateByteStream(
                Mockito.mock(Request.class), Mockito.mock(Response.class)));
    }

    @Test
    public void testFirefoxCertificateDownloadWithoutCaReturnsNotFoundInsteadOfServerError() throws IOException {
        when(sslService.getCa()).thenReturn(null);
        Request request = Mockito.mock(Request.class);
        Response response = Mockito.mock(Response.class);

        Assertions.assertThrows(NotFoundException.class,
                () -> controller.getCACertificateByteStreamForFirefox(request, response));
    }

    @Test
    public void testFirefoxRenewalCertificateDownloadWithoutRenewalCaReturnsNotFoundInsteadOfServerError() throws IOException {
        when(sslService.getRenewalCa()).thenReturn(null);
        Request request = Mockito.mock(Request.class);
        Response response = Mockito.mock(Response.class);

        Assertions.assertThrows(NotFoundException.class,
                () -> controller.getRenewalCertificateByteStreamForFirefox(request, response));
    }

    @Test
    public void testGetRenewalCertificateNotFound() {
        when(sslService.getRenewalCa()).thenReturn(null);
        // Call to controller
        Certificate result = controller.getRenewalCertificate();
        // Verify
        assertEquals(null, result);
        Mockito.verify(sslService).getRenewalCa();
    }

    @Test
    public void testGetDeviceStatusDeviceFound() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // Device
        Device device = new Device();
        device.setSslEnabled(true);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(device);
        // Actual call to controller
        assertTrue(controller.getDeviceStatus(request, null));
        // Verify
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
    }

    @Test
    public void testGetDeviceStatusDeviceNotFound() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // Device service
        // Device service does not know about the device
        when(deviceService.getDeviceById(deviceId)).thenReturn(null);
        // Actual call to controller
        boolean exceptionCatched = false;
        try {
            controller.getDeviceStatus(request, null);
            // Exception expected
            assertTrue(false);
        } catch (Exception e) {
            exceptionCatched = true;
        }
        // Verify
        assertTrue(exceptionCatched);
        Mockito.verify(deviceService).getDeviceById(deviceId);
    }

    @Test
    public void testSetDeviceStatus() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        boolean newSslState = true;
        when(request.getBodyAs(any())).thenReturn(newSslState);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // User Module
        int userModuleId = 23;
        int associatedProfileId = 1337;
        UserModule user = new UserModule(
                userModuleId,
                associatedProfileId,
                "userName",
                "userNameKey",
                null, null,
                false,
                null,
                Collections.emptyMap(),
                null, null, null);
        // User Profile Module
        int userProfileModuleId = 24;
        UserProfileModule profile = new UserProfileModule(
                userProfileModuleId,
                "userProfileModuleName",
                "userProfileModuleDescription",
                "userProfileModuleNameKey",
                "userProfileModuleDescriptionKey",
                false,
                false,
                Collections.emptySet(),
                Collections.emptySet(),
                InternetAccessRestrictionMode.WHITELIST,
                Collections.emptySet(),
                Collections.emptyMap(),
                null,
                false,
                null);
        profile.setControlmodeMaxUsage(false);
        profile.setControlmodeTime(false);
        profile.setControlmodeUrls(false);
        // Device
        Device device = new Device();
        device.setSslEnabled(false);
        device.setOperatingUser(userModuleId);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(device);
        // User service
        when(userService.getUserById(eq(userModuleId))).thenReturn(user);
        // Parental Control Service
        when(parentalControlService.getProfile(eq(associatedProfileId))).thenReturn(profile);
        // Actual call to controller
        assertTrue(controller.setDeviceStatus(request, null));
        // Verify
        Mockito.verify(request).getBodyAs(any());
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
        Mockito.verify(userService).getUserById(eq(userModuleId));
        Mockito.verify(parentalControlService).getProfile(eq(associatedProfileId));
        assertTrue(device.isSslEnabled());
        Mockito.verify(deviceService).updateDevice(eq(device));
        Mockito.verify(networkStateMachine).deviceStateChanged(device);
    }

    @Test
    public void testSetDeviceStatusDeviceNotFound() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        boolean newSslState = true;
        when(request.getBodyAs(any())).thenReturn(newSslState);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(null);
        // Actual call to controller
        boolean exceptionCatched = false;
        try {
            controller.setDeviceStatus(request, null);
            // Exception expected
            assertTrue(false);
        } catch (Exception e) {
            exceptionCatched = true;
        }
        // Verify
        assertTrue(exceptionCatched);
        Mockito.verify(request).getBodyAs(any());
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
        Mockito.verifyNoInteractions(userService, parentalControlService);
        Mockito.verify(deviceService, never()).updateDevice(any());
    }

    @Test
    public void testSetDeviceStatusUserNotFound() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        boolean newSslState = true;
        when(request.getBodyAs(any())).thenReturn(newSslState);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // User Profile Module
        int userProfileModuleId = 24;
        UserProfileModule profile = new UserProfileModule(
                userProfileModuleId,
                "userProfileModuleName",
                "userProfileModuleDescription",
                "userProfileModuleNameKey",
                "userProfileModuleDescriptionKey",
                false,
                false,
                Collections.emptySet(),
                Collections.emptySet(),
                InternetAccessRestrictionMode.WHITELIST,
                Collections.emptySet(),
                Collections.emptyMap(),
                null,
                false,
                null);
        profile.setControlmodeMaxUsage(false);
        profile.setControlmodeTime(false);
        profile.setControlmodeUrls(false);
        // Device
        Device device = new Device();
        device.setSslEnabled(false);
        int userModuleId = 23;
        device.setOperatingUser(userModuleId);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(device);
        // User service
        when(userService.getUserById(eq(userModuleId))).thenReturn(null);
        // Actual call to controller
        boolean exceptionCatched = false;
        try {
            assertTrue(controller.setDeviceStatus(request, null));
            // Exception expected
            assertTrue(false);
        } catch (Exception e) {
            exceptionCatched = true;
        }
        // Verify
        assertTrue(exceptionCatched);
        Mockito.verify(request).getBodyAs(any());
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
        Mockito.verify(userService).getUserById(eq(userModuleId));
        assertFalse(device.isSslEnabled());
        Mockito.verify(deviceService, never()).updateDevice(eq(device));
    }

    @Test
    public void testSetDeviceStatusUserProfileNotFound() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        boolean newSslState = true;
        when(request.getBodyAs(any())).thenReturn(newSslState);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // User Module
        int userModuleId = 23;
        int associatedProfileId = 1337;
        UserModule user = new UserModule(
                userModuleId,
                associatedProfileId,
                "userName",
                "userNameKey",
                null, null,
                false,
                null,
                Collections.emptyMap(),
                null,
                null,
                null);
        // Device
        Device device = new Device();
        device.setSslEnabled(false);
        device.setOperatingUser(userModuleId);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(device);
        // User service
        when(userService.getUserById(eq(userModuleId))).thenReturn(user);
        // Parental Control Service
        when(parentalControlService.getProfile(eq(associatedProfileId))).thenReturn(null);
        // Actual call to controller
        boolean exceptionCatched = false;
        try {
            assertTrue(controller.setDeviceStatus(request, null));
            // Exception expected
            assertTrue(false);
        } catch (Exception e) {
            exceptionCatched = true;
        }
        // Verify
        assertTrue(exceptionCatched);
        Mockito.verify(request).getBodyAs(any());
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
        Mockito.verify(userService).getUserById(eq(userModuleId));
        Mockito.verify(parentalControlService).getProfile(eq(associatedProfileId));

        assertFalse(device.isSslEnabled());
        Mockito.verify(deviceService, never()).updateDevice(eq(device));
    }

    @Test
    public void testSetDeviceStatusDeviceParentalControlRestricted() {
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        boolean newSslState = true;
        when(request.getBodyAs(any())).thenReturn(newSslState);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // User Module
        int userModuleId = 23;
        int associatedProfileId = 1337;
        UserModule user = new UserModule(
                userModuleId,
                associatedProfileId,
                "userName",
                "userNameKey",
                null, null,
                false,
                null,
                Collections.emptyMap(),
                null,
                null,
                null);
        // User Profile Module
        int userProfileModuleId = 24;
        UserProfileModule profile = new UserProfileModule(
                userProfileModuleId,
                "userProfileModuleName",
                "userProfileModuleDescription",
                "userProfileModuleNameKey",
                "userProfileModuleDescriptionKey",
                false,
                false,
                Collections.emptySet(),
                Collections.emptySet(),
                InternetAccessRestrictionMode.WHITELIST,
                Collections.emptySet(),
                Collections.emptyMap(),
                null,
                false,
                null);
        profile.setControlmodeMaxUsage(true);
        profile.setControlmodeTime(true);
        profile.setControlmodeUrls(true);
        // Device
        Device device = new Device();
        device.setSslEnabled(false);
        device.setOperatingUser(userModuleId);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(device);
        // User service
        when(userService.getUserById(eq(userModuleId))).thenReturn(user);
        // Parental Control Service
        when(parentalControlService.getProfile(eq(associatedProfileId))).thenReturn(profile);
        // Actual call to controller
        assertTrue(controller.setDeviceStatus(request, null));
        // Verify
        Mockito.verify(request).getBodyAs(any());
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
        Mockito.verify(userService).getUserById(eq(userModuleId));
        Mockito.verify(parentalControlService).getProfile(eq(associatedProfileId));

        assertTrue(device.isSslEnabled());
        Mockito.verify(deviceService).updateDevice(eq(device));
    }

    @Test
    public void testGetSslDashboardStatus() {
        // Specific settings of mocks
        // SSL service
        boolean globalSslState = true;
        when(sslService.isSslEnabled()).thenReturn(globalSslState);
        // Transaction Identifier
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        // Request
        Request request = Mockito.mock(Request.class);
        String txIdKey = "transactionIdentifier";
        when(request.getAttachment(eq(txIdKey))).thenReturn(txId);
        boolean newSslState = true;
        when(request.getBodyAs(any())).thenReturn(newSslState);
        // Session
        Session session = Mockito.mock(Session.class);
        String deviceId = "device:00:11:22:33:44:55";
        when(session.getDeviceId()).thenReturn(deviceId);
        when(session.getUserAgentInfo()).thenReturn(UserAgentInfo.OTHER_BROWSER);
        String userAgent = "Mozilla Firefox";
        when(session.getUserAgent()).thenReturn(userAgent);
        // Session store
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        // Device
        Device device = new Device();
        boolean deviceSslEnabled = true;
        device.setSslEnabled(deviceSslEnabled);
        // Device service
        when(deviceService.getDeviceById(eq(deviceId))).thenReturn(device);
        // Actual call to controller
        DashboardSslStatus result = controller.getSslDashboardStatus(request, null);
        // Verify
        Mockito.verify(sslService).isSslEnabled();
        assertEquals(globalSslState, result.getGlobalSslStatus());
        Mockito.verify(request).getAttachment(eq(txIdKey));
        Mockito.verify(sessionStore).getSession(eq(txId));
        Mockito.verify(session).getDeviceId();
        Mockito.verify(deviceService).getDeviceById(eq(deviceId));
        assertEquals(deviceSslEnabled, result.getDeviceSslStatus());
        // No CA certificate is available in this setup, so no background check must be requested.
        assertFalse(result.isExecuteSslBackgroundCheck());
        assertFalse(result.isCurrentCertificateAvailable());
        assertFalse(result.isRenewalCertificateAvailable());
        Assertions.assertNull(result.getRootCertSerialNumber());
        Assertions.assertNull(result.getRenewalCertSerialNumber());
    }

    @Test
    public void testGetSslDashboardStatusWithoutCaSkipsBackgroundCheck() {
        when(sslService.isSslEnabled()).thenReturn(true);
        when(sslService.getCa()).thenReturn(null);
        when(sslService.getRenewalCa()).thenReturn(null);
        Request request = mockDashboardRequest("device:00:11:22:33:44:55", "Mozilla Firefox");
        Device device = new Device();
        device.setSslEnabled(true);
        when(deviceService.getDeviceById(eq("device:00:11:22:33:44:55"))).thenReturn(device);

        DashboardSslStatus result = controller.getSslDashboardStatus(request, null);

        assertFalse(result.isExecuteSslBackgroundCheck());
        assertFalse(result.isCurrentCertificateAvailable());
        assertFalse(result.isRenewalCertificateAvailable());
        Assertions.assertNull(result.getRootCertSerialNumber());
        Assertions.assertNull(result.getRenewalCertSerialNumber());
    }

    @Test
    public void testGetSslDashboardStatusWithOneCaRunsBackgroundCheck() {
        when(sslService.isSslEnabled()).thenReturn(true);
        EblockerCa currentCa = Mockito.mock(EblockerCa.class);
        when(currentCa.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        when(sslService.getCa()).thenReturn(currentCa);
        when(sslService.getRenewalCa()).thenReturn(null);
        Request request = mockDashboardRequest("device:00:11:22:33:44:55", "Mozilla Firefox");
        when(tracker.isCaCertificateInstalled(any(), any())).thenReturn(SslCertificateClientInstallationTracker.Status.NOT_INSTALLED);
        Device device = new Device();
        device.setSslEnabled(true);
        when(deviceService.getDeviceById(eq("device:00:11:22:33:44:55"))).thenReturn(device);

        DashboardSslStatus result = controller.getSslDashboardStatus(request, null);

        assertTrue(result.isExecuteSslBackgroundCheck());
        assertTrue(result.isCurrentCertificateAvailable());
        assertFalse(result.isRenewalCertificateAvailable());
        assertEquals("113402347514200015148051599106157440534", result.getRootCertSerialNumber());
        Assertions.assertNull(result.getRenewalCertSerialNumber());
    }

    @Test
    public void testGetSslDashboardStatusWithTwoCAsRunsBackgroundCheckForBoth() throws Exception {
        when(sslService.isSslEnabled()).thenReturn(true);
        EblockerCa currentCa = Mockito.mock(EblockerCa.class);
        when(currentCa.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        X509Certificate renewalCert = Mockito.mock(X509Certificate.class);
        when(renewalCert.getSubjectDN()).thenReturn(new X500Principal("CN=renewal-ca"));
        when(renewalCert.getSerialNumber()).thenReturn(new BigInteger("987654321"));
        when(renewalCert.getNotAfter()).thenReturn(new Date(System.currentTimeMillis() + 86_400_000L));
        when(renewalCert.getNotBefore()).thenReturn(new Date(System.currentTimeMillis() - 86_400_000L));
        when(renewalCert.getEncoded()).thenReturn(new byte[]{1, 2, 3});
        EblockerCa renewalCa = Mockito.mock(EblockerCa.class);
        when(renewalCa.getCertificate()).thenReturn(renewalCert);
        when(sslService.getCa()).thenReturn(currentCa);
        when(sslService.getRenewalCa()).thenReturn(renewalCa);
        Request request = mockDashboardRequest("device:00:11:22:33:44:55", "Mozilla Firefox");
        when(tracker.isCaCertificateInstalled(any(), any())).thenReturn(SslCertificateClientInstallationTracker.Status.NOT_INSTALLED);
        when(tracker.isFutureCaCertificateInstalled(any(), any())).thenReturn(SslCertificateClientInstallationTracker.Status.NOT_INSTALLED);
        Device device = new Device();
        device.setSslEnabled(true);
        when(deviceService.getDeviceById(eq("device:00:11:22:33:44:55"))).thenReturn(device);

        DashboardSslStatus result = controller.getSslDashboardStatus(request, null);

        assertTrue(result.isExecuteSslBackgroundCheck());
        assertTrue(result.isCurrentCertificateAvailable());
        assertTrue(result.isRenewalCertificateAvailable());
        assertEquals("113402347514200015148051599106157440534", result.getRootCertSerialNumber());
        assertEquals("987654321", result.getRenewalCertSerialNumber());
    }

    @Test
    public void testGetSslDashboardStatusWithoutDeviceSkipsBackgroundCheck() {
        when(sslService.isSslEnabled()).thenReturn(true);
        EblockerCa currentCa = Mockito.mock(EblockerCa.class);
        when(currentCa.getCertificate()).thenReturn(unitTestCaCertificateAndKey.getCertificate());
        when(sslService.getCa()).thenReturn(currentCa);
        when(sslService.getRenewalCa()).thenReturn(null);
        Request request = mockDashboardRequest("device:00:11:22:33:44:55", "Mozilla Firefox");
        when(tracker.isCaCertificateInstalled(any(), any())).thenReturn(SslCertificateClientInstallationTracker.Status.NOT_INSTALLED);
        when(deviceService.getDeviceById(eq("device:00:11:22:33:44:55"))).thenReturn(null);

        DashboardSslStatus result = controller.getSslDashboardStatus(request, null);

        assertTrue(result.isCurrentCertificateAvailable());
        assertFalse(result.isExecuteSslBackgroundCheck());
    }

    private Request mockDashboardRequest(String deviceId, String userAgent) {
        TransactionIdentifier txId = Mockito.mock(TransactionIdentifier.class);
        Request request = Mockito.mock(Request.class);
        when(request.getAttachment(eq("transactionIdentifier"))).thenReturn(txId);
        Session session = Mockito.mock(Session.class);
        when(session.getDeviceId()).thenReturn(deviceId);
        when(session.getUserAgent()).thenReturn(userAgent);
        when(session.getUserAgentInfo()).thenReturn(UserAgentInfo.OTHER_BROWSER);
        when(sessionStore.getSession(eq(txId))).thenReturn(session);
        return request;
    }
}
