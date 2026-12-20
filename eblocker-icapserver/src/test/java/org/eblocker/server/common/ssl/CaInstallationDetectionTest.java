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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.ssl;

import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.UserAgentInfo;
import org.eblocker.server.icap.transaction.Injections;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.processor.InsertClientSslCheckProcessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.math.BigInteger;
import java.security.cert.X509Certificate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class CaInstallationDetectionTest {

    private static final String SSL_TEST_TEMPLATE = "classpath:html-inlays/js/ssl-test.js";

    private static EblockerCa mockCa(BigInteger serial) {
        EblockerCa ca = mock(EblockerCa.class);
        X509Certificate cert = mock(X509Certificate.class);
        when(cert.getSerialNumber()).thenReturn(serial);
        when(ca.getCertificate()).thenReturn(cert);
        return ca;
    }

    private static SslService mockSslService(BigInteger currentSerial, BigInteger renewalSerial) {
        SslService sslService = mock(SslService.class);
        if (currentSerial != null) {
            EblockerCa ca = mockCa(currentSerial);
            when(sslService.isCaAvailable()).thenReturn(true);
            when(sslService.getCa()).thenReturn(ca);
        }
        if (renewalSerial != null) {
            EblockerCa renewalCa = mockCa(renewalSerial);
            when(sslService.isRenewalCaAvailable()).thenReturn(true);
            when(sslService.getRenewalCa()).thenReturn(renewalCa);
        }
        return sslService;
    }

    private static SslService.SslStateListener captureListener(SslService sslService) {
        ArgumentCaptor<SslService.SslStateListener> captor = ArgumentCaptor.forClass(SslService.SslStateListener.class);
        verify(sslService).addListener(captor.capture());
        return captor.getValue();
    }

    private static InsertClientSslCheckProcessor createProcessor(SslService sslService, SslCertificateClientInstallationTracker tracker) {
        BaseURLs baseURLs = mock(BaseURLs.class);
        when(baseURLs.selectURLForPage(anyString())).thenReturn("https://eblocker.box");
        NetworkInterfaceWrapper networkInterface = mock(NetworkInterfaceWrapper.class);
        Ip4Address ip = mock(Ip4Address.class);
        when(ip.toString()).thenReturn("192.168.50.250");
        when(networkInterface.getFirstIPv4Address()).thenReturn(ip);
        return new InsertClientSslCheckProcessor(
                SSL_TEST_TEMPLATE, 8443, 8444, baseURLs, networkInterface, sslService, tracker);
    }

    private static Transaction mockTransaction(Session session, String url) {
        Injections injections = mock(Injections.class);
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getContentType()).thenReturn("text/html; charset=utf-8");
        when(tx.getSession()).thenReturn(session);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getBaseUrl()).thenReturn(url);
        when(tx.getInjections()).thenReturn(injections);
        return tx;
    }

    private static Session mockSession(String deviceId, String userAgent) {
        Session session = mock(Session.class);
        UserAgentInfo uaInfo = mock(UserAgentInfo.class);
        when(uaInfo.isMsie()).thenReturn(false);
        when(uaInfo.isBrowser()).thenReturn(true);
        when(session.getUserAgentInfo()).thenReturn(uaInfo);
        when(session.getDeviceId()).thenReturn(deviceId);
        when(session.getUserAgent()).thenReturn(userAgent);
        return session;
    }

    @Test
    public void decryptedHttpsProofOverridesFalseNegativeProbeAndResetsOnCaRotation() {
        BigInteger serialV1 = BigInteger.valueOf(1001L);
        BigInteger serialV2 = BigInteger.valueOf(2002L);
        SslService sslService = mockSslService(serialV1, null);

        SslCertificateClientInstallationTracker tracker = new SslCertificateClientInstallationTracker(sslService);
        SslService.SslStateListener listener = captureListener(sslService);
        listener.onInit(true);

        assertEquals(SslCertificateClientInstallationTracker.Status.UNKNOWN,
                tracker.isCaCertificateInstalled("dev-1", "Chrome/130"));

        tracker.markCurrentCaObservedInHttpsTraffic("dev-1", "Chrome/130");
        assertEquals(SslCertificateClientInstallationTracker.Status.INSTALLED,
                tracker.isCaCertificateInstalled("dev-1", "Chrome/130"));

        // False-negative report from PNA/CSP-blocked ssl-test.js must NOT flip it back
        tracker.markCertificateAsInstalled("dev-1", "Chrome/130", serialV1, false);
        assertEquals(SslCertificateClientInstallationTracker.Status.INSTALLED,
                tracker.isCaCertificateInstalled("dev-1", "Chrome/130"));

        // Rotating to a genuinely new CA serial clears prior proof
        EblockerCa caV2 = mockCa(serialV2);
        when(sslService.getCa()).thenReturn(caV2);
        listener.onCaChange();

        assertEquals(SslCertificateClientInstallationTracker.Status.UNKNOWN,
                tracker.isCaCertificateInstalled("dev-1", "Chrome/130"));
    }

    @Test
    public void decryptedHttpsResponseSkipsInjectingSslCheckScript() {
        BigInteger serialV1 = BigInteger.valueOf(3003L);
        SslService sslService = mockSslService(serialV1, null);
        SslCertificateClientInstallationTracker tracker = new SslCertificateClientInstallationTracker(sslService);
        captureListener(sslService).onInit(true);

        InsertClientSslCheckProcessor processor = createProcessor(sslService, tracker);
        Session session = mockSession("dev-android", "Chrome/130 Mobile");
        Transaction tx = mockTransaction(session, "https://example.com/");

        processor.process(tx);

        assertEquals(SslCertificateClientInstallationTracker.Status.INSTALLED,
                tracker.isCaCertificateInstalled("dev-android", "Chrome/130 Mobile"));
        verify(tx.getInjections(), never()).inject(anyString());
    }

    @Test
    public void httpResponseStillInjectsCurrentCaProbeWithoutHttpsVerification() {
        BigInteger serialV1 = BigInteger.valueOf(3503L);
        SslService sslService = mockSslService(serialV1, null);
        SslCertificateClientInstallationTracker tracker = new SslCertificateClientInstallationTracker(sslService);
        captureListener(sslService).onInit(true);

        InsertClientSslCheckProcessor processor = createProcessor(sslService, tracker);
        Session session = mockSession("dev-http", "Chrome/130");
        Transaction tx = mockTransaction(session, "http://example.com/");

        processor.process(tx);

        assertEquals(SslCertificateClientInstallationTracker.Status.UNKNOWN,
                tracker.isCaCertificateInstalled("dev-http", "Chrome/130"));
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(tx.getInjections()).inject(captor.capture());
        String script = captor.getValue();
        assertTrue(script.contains("testCurrentParam = 'true'"), script);
        assertTrue(script.contains("testRenewalParam = 'false'"), script);
    }

    @Test
    public void renewalProbeDoesNotReprobeAlreadyVerifiedCurrentCa() {
        BigInteger serialCurrent = BigInteger.valueOf(4004L);
        BigInteger serialRenewal = BigInteger.valueOf(5005L);
        SslService sslService = mockSslService(serialCurrent, serialRenewal);
        SslCertificateClientInstallationTracker tracker = new SslCertificateClientInstallationTracker(sslService);
        captureListener(sslService).onInit(true);

        InsertClientSslCheckProcessor processor = createProcessor(sslService, tracker);
        Session session = mockSession("dev-renewal", "Chrome/130");
        Transaction tx = mockTransaction(session, "https://example.com/");

        processor.process(tx);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(tx.getInjections()).inject(captor.capture());
        String script = captor.getValue();
        assertTrue(script.contains("testCurrentParam = 'false'"), script);
        assertTrue(script.contains("testRenewalParam = 'true'"), script);
        assertTrue(script.contains("https://192.168.50.250:8443/dev-renewal"), script);
        assertTrue(script.contains("https://192.168.50.250:8444/dev-renewal"), script);
        assertFalse(script.contains("@TEST_"), script);
    }
}
