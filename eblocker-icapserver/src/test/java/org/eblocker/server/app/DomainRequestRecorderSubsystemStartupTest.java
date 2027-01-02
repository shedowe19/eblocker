package org.eblocker.server.app;

import com.google.inject.AbstractModule;
import com.google.inject.Binding;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Stage;
import com.google.inject.spi.Element;
import com.google.inject.spi.Elements;
import org.eblocker.server.common.EblockerModule;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.recorder.DeviceEventSinkServer;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.startup.SubSystemServiceIndex;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class DomainRequestRecorderSubsystemStartupTest {

    @Test
    void annotationRegistersRecorderAfterDeviceServiceAndDecisionRecorderBeforeSink() throws Exception {
        SubSystemService annotation = DomainRequestRecorder.class.getAnnotation(SubSystemService.class);
        assertNotNull(annotation, "DomainRequestRecorder must be picked up by SubSystemServiceIndex");
        assertEquals(SubSystem.EVENT_LISTENER, annotation.value());
        assertEquals(6, annotation.initPriority());
        assertTrue(annotation.allowUninitializedCalls());
        assertNotNull(DomainRequestRecorder.class.getMethod("init").getAnnotation(SubSystemInit.class));

        Fixture fixture = new Fixture();
        SubSystemServiceIndex index = fixture.scan();
        List<Class<?>> services = new ArrayList<>(index.getRegisteredServices(SubSystem.EVENT_LISTENER));
        assertEquals(List.of(DeviceService.class, FilterDecisionRecorder.class,
                DomainRequestRecorder.class, DeviceEventSinkServer.class), services);
    }

    @Test
    void productionStartupScannerInvokesRecorderInitAndRegistersDeleteResetListenerIdempotently() throws Exception {
        Fixture fixture = new Fixture();
        SubSystemServiceIndex index = fixture.scan();
        assertTrue(index.getRegisteredServices(SubSystem.EVENT_LISTENER).contains(DomainRequestRecorder.class));

        EblockerServerApp app = new EblockerServerApp();
        setField(app, "injector", fixture.injector);
        setField(app, "subSystemServicesIndex", index);
        app.initSubSystemServices(SubSystem.EVENT_LISTENER);

        ArgumentCaptor<DeviceService.DeviceChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        verify(fixture.deviceService, times(1)).addListener(listenerCaptor.capture());
        assertNotNull(listenerCaptor.getValue());

        // Second startup pass must not register a duplicate listener.
        app.initSubSystemServices(SubSystem.EVENT_LISTENER);
        verify(fixture.deviceService, times(1)).addListener(any(DeviceService.DeviceChangeListener.class));

        Device device = new Device();
        device.setId("device:012345abcdef");
        listenerCaptor.getValue().onDelete(device);
        listenerCaptor.getValue().onReset(device);
        verify(fixture.dataSource, times(2)).removeBins("device:012345abcdef");
    }

    @Test
    void productionModuleExplicitlyBindsRecorderForSubsystemScan(@TempDir Path tempDir) throws Exception {
        byte[] configuration = testConfiguration(tempDir);
        EblockerModule module = new EblockerModule() {
            @Override
            protected InputStream getConfigurationPropertiesInputStream(String configFile) {
                return new ByteArrayInputStream(configuration);
            }
        };
        List<Element> elements = Elements.getElements(Stage.DEVELOPMENT, module);
        boolean bound = elements.stream()
                .filter(element -> element instanceof Binding)
                .map(element -> ((Binding<?>) element).getKey())
                .anyMatch(key -> key.getTypeLiteral().getRawType() == DomainRequestRecorder.class);
        assertTrue(bound, "EblockerModule must explicitly bind DomainRequestRecorder for SubSystemServiceIndex");
    }

    private static byte[] testConfiguration(Path tempDir) throws Exception {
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
        Path localOverlay = Files.createFile(tempDir.resolve("local-overlay.properties"));
        properties.setProperty("localConfiguration.path", localOverlay.toString());
        properties.setProperty("keystore.secrets.path", secrets.toString());
        properties.setProperty("registration.truststore.secret.resource", migratedTruststore.toString());
        StringWriter writer = new StringWriter();
        properties.store(writer, null);
        return writer.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = EblockerServerApp.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class Fixture {
        final DeviceService deviceService = mock(DeviceService.class);
        final DomainRecordingDataSource dataSource = mock(DomainRecordingDataSource.class);
        final FilterDecisionRecorder filterDecisionRecorder = mock(FilterDecisionRecorder.class);
        final DeviceEventSinkServer sinkServer = mock(DeviceEventSinkServer.class);
        final DomainRequestRecorder recorder;
        final Injector injector;

        Fixture() {
            Clock clock = Clock.fixed(Instant.parse("2030-01-01T09:00:00Z"), ZoneOffset.UTC);
            recorder = new DomainRequestRecorder(3600L, dataSource, clock);
            injector = Guice.createInjector(new AbstractModule() {
                @Override
                protected void configure() {
                    bind(DeviceService.class).toInstance(deviceService);
                    bind(DomainRecordingDataSource.class).toInstance(dataSource);
                    bind(DomainRequestRecorder.class).toInstance(recorder);
                    bind(FilterDecisionRecorder.class).toInstance(filterDecisionRecorder);
                    bind(DeviceEventSinkServer.class).toInstance(sinkServer);
                }
            });
        }

        SubSystemServiceIndex scan() {
            SubSystemServiceIndex index = new SubSystemServiceIndex();
            index.scan(injector.getBindings());
            return index;
        }
    }
}
