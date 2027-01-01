package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DeviceFactory;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.MacPrefix;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.network.IpResponseTable;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceServiceWireGuardPolicyTest {

    @Test
    void devicePolicyUpdateIsSerializedWithSharedPeerLockAndListenerRunsInsideLock() throws Exception {
        Fixture fixture = new Fixture();
        AtomicBoolean listenerSawLock = new AtomicBoolean(false);
        fixture.deviceService.addListener(new DeviceService.DeviceChangeListener() {
            @Override
            public void onChange(Device device) {
                listenerSawLock.set(Thread.holdsLock(fixture.peerLock));
            }

            @Override
            public void onDelete(Device device) {
            }

            @Override
            public void onReset(Device device) {
            }
        });

        AtomicBoolean finished = new AtomicBoolean(false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread updateThread = new Thread(() -> {
            try {
                fixture.deviceService.updateDevice(fixture.device);
                finished.set(true);
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "device-update");
        synchronized (fixture.peerLock) {
            updateThread.start();
            long deadline = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < deadline && updateThread.getState() != Thread.State.BLOCKED) {
                Thread.sleep(5);
            }
            assertTrue(updateThread.getState() == Thread.State.BLOCKED,
                    "device update must block on the shared WireGuard peer lock, state=" + updateThread.getState());
            assertFalse(finished.get());
            Mockito.verify(fixture.dataSource, Mockito.never()).save(fixture.device);
        }
        updateThread.join(3000);
        assertFalse(updateThread.isAlive());
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        assertTrue(finished.get());
        assertTrue(listenerSawLock.get(), "listeners must observe the shared peer lock held");
        Mockito.verify(fixture.dataSource).save(fixture.device);
    }

    @Test
    void deferredReconcileFailureCallsServerFailClosedAfterReleasingPeerLock() {
        Fixture fixture = new Fixture();
        AtomicBoolean serverCalledWithLockHeld = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            serverCalledWithLockHeld.set(Thread.holdsLock(fixture.peerLock));
            return null;
        }).when(fixture.serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");
        fixture.deviceService.addListener(new DeviceService.DeviceChangeListener() {
            @Override
            public void onChange(Device device) {
                throw new WireGuardReconcileException(
                        "WireGuard authorization was persisted, but runtime reconciliation failed. WireGuard runtime was stopped fail-closed.",
                        new IllegalStateException("sync failed"));
            }

            @Override
            public void onDelete(Device device) {
            }

            @Override
            public void onReset(Device device) {
            }
        });

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> fixture.deviceService.updateDevice(fixture.device));

        assertTrue(exception.getMessage().contains("stopped fail-closed"));
        assertFalse(serverCalledWithLockHeld.get(),
                "server fail-closed must run after DeviceService releases the peer lock");
        Mockito.verify(fixture.serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");
        Mockito.verify(fixture.dataSource).save(fixture.device);
        assertFalse(Thread.holdsLock(fixture.peerLock));
    }

    @Test
    void deferredDeleteListenerFailureCallsServerFailClosedAfterReleasingPeerLock() {
        Fixture fixture = new Fixture();
        fixture.device.setIpAddresses(List.of(IpAddress.parse("192.168.1.10")));
        Mockito.when(fixture.dataSource.getDevices()).thenReturn(Set.of(fixture.device));
        fixture.deviceService.refresh();
        AtomicBoolean serverCalledWithLockHeld = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            serverCalledWithLockHeld.set(Thread.holdsLock(fixture.peerLock));
            return null;
        }).when(fixture.serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");
        fixture.deviceService.addListener(new DeviceService.DeviceChangeListener() {
            @Override
            public void onChange(Device device) {
            }

            @Override
            public void onDelete(Device device) {
                throw new WireGuardReconcileException(
                        "WireGuard authorization was persisted, but runtime reconciliation failed. WireGuard runtime was stopped fail-closed.",
                        new IllegalStateException("sync failed"));
            }

            @Override
            public void onReset(Device device) {
            }
        });

        assertThrows(IllegalStateException.class, () -> fixture.deviceService.delete(fixture.device));

        assertFalse(serverCalledWithLockHeld.get(),
                "server fail-closed must run after DeviceService releases the peer lock");
        Mockito.verify(fixture.serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");
        Mockito.verify(fixture.dataSource).delete(fixture.device);
        assertFalse(Thread.holdsLock(fixture.peerLock));
    }

    private static final class Fixture {
        private final DataSource dataSource = Mockito.mock(DataSource.class);
        private final DeviceService deviceService;
        private final WireGuardPeerService peerLock = Mockito.mock(WireGuardPeerService.class);
        private final WireGuardServerService serverService = Mockito.mock(WireGuardServerService.class);
        private final Device device = new Device();

        private Fixture() {
            UserModule user = new UserModule(10, 1, "user", "USER", null, null,
                    false, null, null, null, null, null);
            Mockito.when(dataSource.get(UserModule.class, 10)).thenReturn(user);
            Mockito.when(dataSource.getSSLEnabledState()).thenReturn(false);
            Mockito.when(dataSource.getDevices()).thenReturn(Set.of());
            device.setId("device:001122334455");
            device.setAssignedUser(10);
            device.setOperatingUser(10);
            device.setDefaultSystemUser(10);
            device.setEnabled(true);
            device.setPaused(false);
            deviceService = new DeviceService(dataSource,
                    Mockito.mock(DeviceRegistrationProperties.class),
                    Mockito.mock(UserAgentService.class),
                    Mockito.mock(NetworkInterfaceWrapper.class),
                    Mockito.mock(DeviceFactory.class),
                    new IpResponseTable(),
                    Mockito.mock(java.time.Clock.class),
                    90,
                    new MacPrefix());
            deviceService.setWireGuardPeerServiceProvider(() -> peerLock);
            deviceService.setWireGuardServerServiceProvider(() -> serverService);
        }
    }
}
