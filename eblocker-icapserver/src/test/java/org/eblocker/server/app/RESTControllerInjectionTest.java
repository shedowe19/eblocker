package org.eblocker.server.app;

import com.google.inject.Injector;
import com.google.inject.Provides;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.EblockerModule;
import org.eblocker.server.common.exceptions.ServiceNotAvailableException;
import org.eblocker.server.http.controller.WireGuardProviderController;
import org.eblocker.server.http.controller.WireGuardServerController;
import org.eblocker.server.http.controller.impl.WireGuardProviderControllerImpl;
import org.eblocker.server.http.controller.impl.WireGuardServerControllerImpl;
import org.eblocker.server.http.service.WireGuardProviderService;
import org.eblocker.server.http.controller.wrapper.ControllerWrapper;
import org.eblocker.server.http.server.EblockerHttpsServer;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.WireGuardClientConfigurationService;
import org.eblocker.server.http.service.WireGuardPeerService;
import org.eblocker.server.http.service.WireGuardServerService;
import org.eblocker.server.http.web.WebServer;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.ServiceNotAvailableServiceException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RESTControllerInjectionTest {

    private static final String WIREGUARD_STATUS_PATH = "/api/adminconsole/developer/wireguard/status";
    private static final String WIREGUARD_ROUTING_PATH = "/api/adminconsole/developer/wireguard/peers/7/routing";
    private static final String WIREGUARD_PROVIDER_STATUS_PATH =
            "/api/adminconsole/developer/wireguard/provider/status";

    @TempDir
    Path tempDir;

    private final Map<Class<?>, Object> wrappedControllers = new LinkedHashMap<>();
    private WireGuardServerControllerImpl wireGuardControllerImpl;
    private WireGuardProviderControllerImpl wireGuardProviderControllerImpl;
    private WebServer webServer;
    private WebServer.BoundConnector connector;

    @BeforeEach
    void injectRestControllers() throws Exception {
        byte[] configuration = testConfiguration();
        EblockerModule module = new EblockerModule() {
            @Override
            protected InputStream getConfigurationPropertiesInputStream(String configFile) {
                return new ByteArrayInputStream(configuration);
            }
        };
        for (Method method : EblockerModule.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Provides.class) || method.getParameterCount() != 0) {
                continue;
            }
            Class<?> returnType = method.getReturnType();
            if (!returnType.isInterface()
                    || !"org.eblocker.server.http.controller".equals(returnType.getPackageName())) {
                continue;
            }
            Object provided = method.invoke(module);
            if (provided instanceof ControllerWrapper) {
                wrappedControllers.put(returnType, provided);
            }
        }
        assertTrue(wrappedControllers.containsKey(WireGuardServerController.class),
                "EblockerModule must provide the WireGuardServerController wrapper");
        assertTrue(wrappedControllers.containsKey(WireGuardProviderController.class),
                "EblockerModule must provide the WireGuardProviderController wrapper");

        DeveloperModeService developerModeService = mock(DeveloperModeService.class);
        when(developerModeService.isActive()).thenReturn(false);
        wireGuardControllerImpl = new WireGuardServerControllerImpl(developerModeService,
                mock(WireGuardServerService.class),
                mock(WireGuardPeerService.class),
                mock(WireGuardClientConfigurationService.class));
        wireGuardProviderControllerImpl = new WireGuardProviderControllerImpl(developerModeService,
                mock(WireGuardProviderService.class));

        Injector injector = mock(Injector.class);
        when(injector.getInstance(any(Class.class))).thenAnswer(invocation -> {
            Class<?> type = invocation.getArgument(0);
            if (wrappedControllers.containsKey(type)) {
                return wrappedControllers.get(type);
            }
            if (type == WireGuardServerControllerImpl.class) {
                return wireGuardControllerImpl;
            }
            if (type == WireGuardProviderControllerImpl.class) {
                return wireGuardProviderControllerImpl;
            }
            return mock(type);
        });

        EblockerServerApp app = new EblockerServerApp();
        Field injectorField = EblockerServerApp.class.getDeclaredField("injector");
        injectorField.setAccessible(true);
        injectorField.set(app, injector);

        Method doInject = EblockerServerApp.class.getDeclaredMethod("doInjectRESTController");
        doInject.setAccessible(true);
        doInject.invoke(app);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connector != null) {
            connector.close();
        }
        if (webServer != null) {
            webServer.shutdown();
        }
    }

    @Test
    void everyControllerWrappedInEblockerModuleHasImplementationInjected() throws Exception {
        for (Map.Entry<Class<?>, Object> entry : wrappedControllers.entrySet()) {
            Class<?> controllerInterface = entry.getKey();
            Object controller = entry.getValue();
            Method method = firstCallableMethod(controllerInterface);
            Object[] args = new Object[method.getParameterCount()];
            try {
                method.invoke(controller, args);
            } catch (InvocationTargetException e) {
                assertFalse(e.getCause() instanceof ServiceNotAvailableException,
                        controllerInterface.getSimpleName() + "." + method.getName()
                                + " is not wired: wrapped in EblockerModule but no implementation was injected in "
                                + "EblockerServerApp.doInjectRESTController()");
            }
        }

        Object wireGuardController = wrappedControllers.get(WireGuardServerController.class);
        InvocationTargetException exception = assertThrows(InvocationTargetException.class,
                () -> WireGuardServerController.class
                        .getMethod("getStatus", org.eblocker.server.http.web.Request.class,
                                org.eblocker.server.http.web.Response.class)
                        .invoke(wireGuardController, new Object[]{null, null}));
        assertInstanceOf(ForbiddenException.class, exception.getCause(),
                "WireGuardServerController wrapper must delegate to WireGuardServerControllerImpl");

        Object providerController = wrappedControllers.get(WireGuardProviderController.class);
        InvocationTargetException providerException = assertThrows(InvocationTargetException.class,
                () -> WireGuardProviderController.class
                        .getMethod("getStatus", org.eblocker.server.http.web.Request.class,
                                org.eblocker.server.http.web.Response.class)
                        .invoke(providerController, new Object[]{null, null}));
        assertInstanceOf(ForbiddenException.class, providerException.getCause(),
                "WireGuardProviderController wrapper must delegate to WireGuardProviderControllerImpl");
    }

    @Test
    void wireGuardRoutesReturn403ForInactiveDeveloperModeInsteadOf503() throws Exception {
        Object wireGuardController = wrappedControllers.get(WireGuardServerController.class);
        webServer = new WebServer(JsonHttpSerializer.standard())
                .noCompression()
                .mapException(ServiceNotAvailableException.class, ServiceNotAvailableServiceException.class);
        webServer.uri(WIREGUARD_STATUS_PATH, wireGuardController)
                .action("getStatus", HttpMethod.GET)
                .name(EblockerHttpsServer.WIREGUARD_STATUS_ROUTE);
        webServer.uri(WIREGUARD_ROUTING_PATH, wireGuardController)
                .action("setRouting", HttpMethod.PUT)
                .name(EblockerHttpsServer.WIREGUARD_PEER_ROUTING_ROUTE);
        connector = webServer.bind(0);

        HttpResponse<String> status = send("GET", WIREGUARD_STATUS_PATH, null);
        assertEquals(403, status.statusCode(), status.body());
        assertTrue(status.body().contains("adminconsole.developer.error.inactive"), status.body());
        assertFalse(status.body().contains("not yet available"), status.body());

        HttpResponse<String> routing = send("PUT", WIREGUARD_ROUTING_PATH, "{}");
        assertEquals(403, routing.statusCode(), routing.body());
        assertTrue(routing.body().contains("adminconsole.developer.error.inactive"), routing.body());
        assertFalse(routing.body().contains("not yet available"), routing.body());
    }

    @Test
    void wireGuardProviderRoutesReturn403ForInactiveDeveloperModeInsteadOf503() throws Exception {
        Object providerController = wrappedControllers.get(WireGuardProviderController.class);
        webServer = new WebServer(JsonHttpSerializer.standard())
                .noCompression()
                .mapException(ServiceNotAvailableException.class, ServiceNotAvailableServiceException.class);
        webServer.uri(WIREGUARD_PROVIDER_STATUS_PATH, providerController)
                .action("getStatus", HttpMethod.GET)
                .name(EblockerHttpsServer.WIREGUARD_PROVIDER_STATUS_ROUTE);
        connector = webServer.bind(0);

        HttpResponse<String> status = send("GET", WIREGUARD_PROVIDER_STATUS_PATH, null);
        assertEquals(403, status.statusCode(), status.body());
        assertTrue(status.body().contains("adminconsole.developer.error.inactive"), status.body());
        assertFalse(status.body().contains("not yet available"), status.body());
    }

    private byte[] testConfiguration() throws Exception {
        Path secrets = tempDir.resolve("keystore-secrets.properties");
        Files.write(secrets, ("ca.keystore.password=test-ca\n"
                + "icapserver.keystore.password=test-icap\n"
                + "parentalControl.redirect.keyStore.password=test-parental\n"
                + "registration.truststore.password=test-registration\n").getBytes(StandardCharsets.UTF_8));
        Files.setPosixFilePermissions(secrets, PosixFilePermissions.fromString("rw-r-----"));
        Path migratedTruststore = Files.createFile(tempDir.resolve("registration-truststore.jks"));

        Properties properties = new Properties();
        try (InputStream in = EblockerModule.class.getClassLoader().getResourceAsStream("configuration.properties")) {
            properties.load(in);
        }
        properties.setProperty("localConfiguration.path", tempDir.resolve("no-local-overlay.properties").toString());
        properties.setProperty("keystore.secrets.path", secrets.toString());
        properties.setProperty("registration.truststore.secret.resource", migratedTruststore.toString());
        StringWriter writer = new StringWriter();
        properties.store(writer, null);
        return writer.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static Method firstCallableMethod(Class<?> controllerInterface) {
        for (Method method : controllerInterface.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers())) {
                return method;
            }
        }
        throw new AssertionError("No callable method on " + controllerInterface.getName());
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + connector.getLocalPort() + path))
                .timeout(Duration.ofSeconds(10));
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
