package org.eblocker.server.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.recorder.DeviceEventSinkServer;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.recorder.FilterDecisionStore;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.startup.SubSystemServiceIndex;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class FilterDecisionRecorderSubsystemStartupTest {

    @Test
    void annotationRegistersRecorderForEventListenerAfterDeviceServiceAndBeforeSink() throws Exception {
        SubSystemService annotation = FilterDecisionRecorder.class.getAnnotation(SubSystemService.class);
        assertNotNull(annotation, "FilterDecisionRecorder must be picked up by SubSystemServiceIndex");
        assertEquals(SubSystem.EVENT_LISTENER, annotation.value());
        assertEquals(5, annotation.initPriority());
        assertTrue(annotation.allowUninitializedCalls());
        assertNotNull(FilterDecisionRecorder.class.getMethod("init").getAnnotation(SubSystemInit.class));

        Fixture fixture = new Fixture();
        try {
            SubSystemServiceIndex index = fixture.scan();
            List<Class<?>> services = new ArrayList<>(index.getRegisteredServices(SubSystem.EVENT_LISTENER));
            assertEquals(List.of(DeviceService.class, FilterDecisionRecorder.class, DeviceEventSinkServer.class), services);
        } finally {
            fixture.close();
        }
    }

    @Test
    void productionStartupScannerInvokesRecorderInitAndRegistersDeleteResetListenerIdempotently() throws Exception {
        Fixture fixture = new Fixture();
        try {
            SubSystemServiceIndex index = fixture.scan();
            assertTrue(index.getRegisteredServices(SubSystem.EVENT_LISTENER).contains(FilterDecisionRecorder.class));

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
        } finally {
            fixture.close();
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = EblockerServerApp.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class Fixture {
        final DeviceService deviceService = mock(DeviceService.class);
        final DeviceEventSinkServer sinkServer = mock(DeviceEventSinkServer.class);
        final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-subsystem-test");
            t.setDaemon(true);
            return t;
        });
        final FilterDecisionRecorder recorder;
        final Injector injector;

        Fixture() {
            FilterDecisionStore store = mock(FilterDecisionStore.class);
            ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
            Clock clock = Clock.fixed(Instant.parse("2030-01-01T09:00:00Z"), ZoneOffset.UTC);
            recorder = new FilterDecisionRecorder(store, mapper, clock, executor,
                    5000, 2097152L, 256, 200, 86400L);
            injector = Guice.createInjector(new AbstractModule() {
                @Override
                protected void configure() {
                    bind(DeviceService.class).toInstance(deviceService);
                    bind(FilterDecisionRecorder.class).toInstance(recorder);
                    bind(DeviceEventSinkServer.class).toInstance(sinkServer);
                }
            });
        }

        SubSystemServiceIndex scan() {
            SubSystemServiceIndex index = new SubSystemServiceIndex();
            index.scan(injector.getBindings());
            return index;
        }

        void close() {
            recorder.shutdown();
            executor.shutdownNow();
        }
    }
}
