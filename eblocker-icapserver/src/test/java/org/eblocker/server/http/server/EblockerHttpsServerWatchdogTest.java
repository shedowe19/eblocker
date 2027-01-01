/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.http.server;

import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.KeyStore;
import java.security.SecureRandom;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class EblockerHttpsServerWatchdogTest {

    @Test
    void unexpectedHttpChannelCloseEscalates() throws Throwable {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerHttpsServer server = createServer(fatalErrorHandler, Mockito.mock(SSLContextHandler.class));
        try {
            server.run();
            WebServer.BoundConnector httpChannel = getChannel(server, "httpChannel");
            assertNotNull(httpChannel);

            httpChannel.close();

            Mockito.verify(fatalErrorHandler)
                    .onFatalError("HTTP server channel closed unexpectedly", null);
        } finally {
            server.stop();
        }
        Mockito.verifyNoMoreInteractions(fatalErrorHandler);
    }

    @Test
    void gracefulShutdownDoesNotEscalate() throws Throwable {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerHttpsServer server = createServer(fatalErrorHandler, Mockito.mock(SSLContextHandler.class));
        try {
            server.run();
        } finally {
            server.stop();
        }

        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    @Test
    void expectedHttpsUnbindingAndRebindDoNotEscalate() throws Throwable {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        SSLContextHandler sslContextHandler = Mockito.mock(SSLContextHandler.class);
        EblockerHttpsServer server = createServer(fatalErrorHandler, sslContextHandler);
        ArgumentCaptor<SSLContextHandler.SslContextChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(SSLContextHandler.SslContextChangeListener.class);
        Mockito.verify(sslContextHandler).addContextChangeListener(listenerCaptor.capture());
        Mockito.when(sslContextHandler.getSSLContext()).thenReturn(serverSslContext());
        try {
            server.run();

            listenerCaptor.getValue().onEnable();
            assertNull(getChannel(server, "httpsChannel"),
                    "HTTPS rebind must be deferred so the current response can be written");
            assertNotNull(waitForChannel(server, "httpsChannel"));

            listenerCaptor.getValue().onDisable();
            assertNull(getChannel(server, "httpsChannel"));

            listenerCaptor.getValue().onEnable();
            assertNull(getChannel(server, "httpsChannel"));
            assertNotNull(waitForChannel(server, "httpsChannel"));
        } finally {
            server.stop();
        }

        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    @Test
    void httpsContextUpdateKeepsExistingConnectorOpen() throws Throwable {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        SSLContextHandler sslContextHandler = Mockito.mock(SSLContextHandler.class);
        EblockerHttpsServer server = createServer(fatalErrorHandler, sslContextHandler);
        ArgumentCaptor<SSLContextHandler.SslContextChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(SSLContextHandler.SslContextChangeListener.class);
        Mockito.verify(sslContextHandler).addContextChangeListener(listenerCaptor.capture());
        Mockito.when(sslContextHandler.getSSLContext()).thenReturn(serverSslContext());
        try {
            server.run();
            listenerCaptor.getValue().onEnable();
            WebServer.BoundConnector channel = waitForChannel(server, "httpsChannel");
            assertNotNull(channel);

            listenerCaptor.getValue().onEnable();
            Thread.sleep(EblockerHttpsServer.SSL_CONTEXT_UPDATE_DELAY_MS + 200);

            assertSame(channel, getChannel(server, "httpsChannel"),
                    "SSL context refresh must update the running connector instead of unbinding it");
            Mockito.verify(sslContextHandler, Mockito.times(2)).getSSLContext();
        } finally {
            server.stop();
        }
        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    @Test
    void stopCancelsPendingDeferredHttpsRebind() throws Throwable {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        SSLContextHandler sslContextHandler = Mockito.mock(SSLContextHandler.class);
        EblockerHttpsServer server = createServer(fatalErrorHandler, sslContextHandler);
        ArgumentCaptor<SSLContextHandler.SslContextChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(SSLContextHandler.SslContextChangeListener.class);
        Mockito.verify(sslContextHandler).addContextChangeListener(listenerCaptor.capture());
        Mockito.when(sslContextHandler.getSSLContext()).thenReturn(serverSslContext());

        server.run();
        listenerCaptor.getValue().onEnable();
        server.stop();
        Thread.sleep(EblockerHttpsServer.SSL_CONTEXT_UPDATE_DELAY_MS + 200);

        assertNull(getChannel(server, "httpsChannel"));
        Mockito.verify(sslContextHandler, Mockito.never()).getSSLContext();
        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    private WebServer.BoundConnector waitForChannel(EblockerHttpsServer server, String fieldName) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        WebServer.BoundConnector channel = getChannel(server, fieldName);
        while (channel == null && System.nanoTime() < deadline) {
            Thread.sleep(20);
            channel = getChannel(server, fieldName);
        }
        return channel;
    }

    private EblockerHttpsServer createServer(FatalErrorHandler fatalErrorHandler,
                                             SSLContextHandler sslContextHandler) {
        return new EblockerHttpsServer(
                0,
                0,
                false,
                1024 * 1024,
                Mockito.mock(SecurityProcessor.class),
                Mockito.mock(DashboardAuthorizationProcessor.class),
                Mockito.mock(StartupStatusReporter.class),
                Mockito.mock(BaseURLs.class),
                Mockito.mock(StaticFileController.class),
                Mockito.mock(DiagnosticsReportController.class),
                Mockito.mock(SystemStatusController.class),
                sslContextHandler,
                Mockito.mock(AnonymousController.class),
                Mockito.mock(AppWhitelistModuleController.class),
                Mockito.mock(AuthenticationController.class),
                Mockito.mock(ControlBarController.class),
                Mockito.mock(SplashController.class),
                Mockito.mock(DeviceController.class),
                Mockito.mock(DeviceRegistrationController.class),
                Mockito.mock(DeveloperController.class),
                Mockito.mock(DeveloperConsoleController.class),
                Mockito.mock(DeveloperConsoleService.class),
                Mockito.mock(DnsController.class),
                Mockito.mock(DomainWhiteListController.class),
                Mockito.mock(EventController.class),
                Mockito.mock(FactoryResetController.class),
                Mockito.mock(FeatureToggleController.class),
                Mockito.mock(FilterController.class),
                Mockito.mock(MessageCenterController.class),
                Mockito.mock(NetworkController.class),
                Mockito.mock(OpenVpnController.class),
                Mockito.mock(OpenVpnServerController.class),
                Mockito.mock(PageContextController.class),
                Mockito.mock(ParentalControlController.class),
                Mockito.mock(ParentalControlFilterListsController.class),
                Mockito.mock(RecordingController.class),
                Mockito.mock(RedirectController.class),
                Mockito.mock(ReminderController.class),
                Mockito.mock(RestoreFromBackupController.class),
                Mockito.mock(SSLController.class),
                Mockito.mock(SettingsController.class),
                Mockito.mock(SetupWizardController.class),
                Mockito.mock(TimestampController.class),
                Mockito.mock(TimezoneController.class),
                Mockito.mock(TransactionRecorderController.class),
                Mockito.mock(UpdateController.class),
                Mockito.mock(UserAgentController.class),
                Mockito.mock(UserController.class),
                Mockito.mock(ProductMigrationController.class),
                Mockito.mock(DashboardCardController.class),
                Mockito.mock(CustomerInfoController.class),
                Mockito.mock(FeatureController.class),
                Mockito.mock(MobileConnectionCheckController.class),
                Mockito.mock(MobileDnsCheckController.class),
                Mockito.mock(TosController.class),
                Mockito.mock(FilterStatisticsController.class),
                Mockito.mock(ConfigurationBackupController.class),
                Mockito.mock(CustomDomainFilterConfigController.class),
                Mockito.mock(CentralDomainRuleController.class),
                Mockito.mock(TasksController.class),
                Mockito.mock(ConnectionCheckController.class),
                Mockito.mock(BlockerController.class),
                Mockito.mock(DomainRecorderController.class),
                Mockito.mock(DoctorController.class),
                Mockito.mock(DiagnosticToolsController.class),
                Mockito.mock(org.eblocker.server.http.controller.StatisticsController.class),
                Mockito.mock(WireGuardServerController.class),
                fatalErrorHandler);
    }

    private WebServer.BoundConnector getChannel(EblockerHttpsServer server, String fieldName) throws Exception {
        Field field = EblockerHttpsServer.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (WebServer.BoundConnector) field.get(server);
    }

    private SSLContext serverSslContext() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
        try (InputStream in = EblockerHttpsServerWatchdogTest.class.getClassLoader()
                .getResourceAsStream("test-data/unit-test-https-localhost.jks")) {
            assertNotNull(in);
            keyStore.load(in, "unit-test".toCharArray());
        }
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keyStore, "unit-test".toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, new SecureRandom());
        return context;
    }
}
