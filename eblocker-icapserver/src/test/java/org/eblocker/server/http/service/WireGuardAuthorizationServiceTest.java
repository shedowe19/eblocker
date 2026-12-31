package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardAuthorizationServiceTest {

    private DataSource dataSource;
    private UserService userService;
    private WireGuardAuthorizationService service;
    private Device device;

    @BeforeEach
    void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        userService = Mockito.mock(UserService.class);
        service = new WireGuardAuthorizationService(dataSource, userService);
        device = new Device();
        device.setId("device:001122334455");
        device.setDefaultSystemUser(10);
        device.setAssignedUser(10);
        device.setOperatingUser(10);
        device.setWireGuardEnabled(true);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
    }

    @Test
    void globalDisableHasHighestPrecedence() {
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(false);
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertFalse(decision.isAllowed());
        assertEquals(WireGuardAuthorizationService.Reason.GLOBAL_DISABLED, decision.getReason());
    }

    @Test
    void deviceGrantIsRequiredWhenNoRealUserIsAssigned() {
        device.setWireGuardEnabled(false);
        Mockito.when(userService.getUserById(10)).thenReturn(user(10, true, false));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertFalse(decision.isAllowed());
        assertFalse(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.DEVICE_DISABLED, decision.getReason());
    }

    @Test
    void missingAssignedUserFailsClosed() {
        Mockito.when(userService.getUserById(10)).thenReturn(null);
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertFalse(decision.isAllowed());
        assertTrue(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.USER_NOT_FOUND, decision.getReason());
    }

    @Test
    void defaultSystemUserMeansNoAdditionalUserPermission() {
        Mockito.when(userService.getUserById(10)).thenReturn(user(10, true, false));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertTrue(decision.isAllowed());
        assertFalse(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.ALLOWED_NO_ASSIGNED_USER, decision.getReason());
    }

    @Test
    void foreignSystemUserFailsClosedAsInconsistent() {
        device.setAssignedUser(11);
        Mockito.when(userService.getUserById(11)).thenReturn(user(11, true, false));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertFalse(decision.isAllowed());
        assertTrue(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.USER_INCONSISTENT, decision.getReason());
    }

    @Test
    void realAssignedDeviceGrantWorksWhenUserGrantIsOff() {
        device.setAssignedUser(20);
        device.setWireGuardEnabled(true);
        Mockito.when(userService.getUserById(20)).thenReturn(user(20, false, false));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertTrue(decision.isAllowed());
        assertTrue(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.ALLOWED, decision.getReason());
    }

    @Test
    void realAssignedUserGrantWorksWhenDeviceGrantIsOff() {
        device.setAssignedUser(20);
        device.setWireGuardEnabled(false);
        Mockito.when(userService.getUserById(20)).thenReturn(user(20, false, true));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertTrue(decision.isAllowed());
        assertTrue(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.ALLOWED, decision.getReason());
    }

    @Test
    void realAssignedDeviceAndUserBothOffAreDenied() {
        device.setAssignedUser(20);
        device.setWireGuardEnabled(false);
        Mockito.when(userService.getUserById(20)).thenReturn(user(20, false, false));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertFalse(decision.isAllowed());
        assertTrue(decision.isUserPermissionRequired());
        assertEquals(WireGuardAuthorizationService.Reason.DEVICE_DISABLED, decision.getReason());
    }

    @Test
    void globalDisableKeepsRealUserAuthorizationMetadata() {
        device.setAssignedUser(20);
        device.setWireGuardEnabled(false);
        Mockito.when(userService.getUserById(20)).thenReturn(user(20, false, true));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device, false);
        assertFalse(decision.isAllowed());
        assertTrue(decision.isUserPermissionRequired());
        assertEquals(Integer.valueOf(20), decision.getAssignedUserId());
        assertEquals(WireGuardAuthorizationService.Reason.GLOBAL_DISABLED, decision.getReason());
    }

    @Test
    void operatingUserDoesNotChangeAuthorizationOwner() {
        device.setAssignedUser(20);
        device.setOperatingUser(99);
        Mockito.when(userService.getUserById(20)).thenReturn(user(20, false, true));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device);
        assertTrue(decision.isAllowed());
        assertEquals(Integer.valueOf(20), decision.getAssignedUserId());
        Mockito.verify(userService).getUserById(20);
        Mockito.verify(userService, Mockito.never()).getUserById(99);
    }

    @Test
    void explicitGlobalSnapshotDoesNotReadDataSource() {
        Mockito.when(userService.getUserById(10)).thenReturn(user(10, true, false));
        WireGuardAuthorizationService.Decision decision = service.evaluate(device, true);
        assertTrue(decision.isAllowed());
        assertEquals(WireGuardAuthorizationService.Reason.ALLOWED_NO_ASSIGNED_USER, decision.getReason());
        Mockito.verify(dataSource, Mockito.never()).getWireGuardServerState();
    }

    @Test
    void genericEnabledPausedStateIsOrthogonalToWireGuardPolicy() {
        device.setEnabled(false);
        device.setPaused(true);
        Mockito.when(userService.getUserById(10)).thenReturn(user(10, true, false));
        assertTrue(service.evaluate(device).isAllowed());
        device.setWireGuardEnabled(false);
        assertFalse(service.evaluate(device).isAllowed());
    }

    private UserModule user(int id, boolean system, boolean wireGuardEnabled) {
        UserModule user = new UserModule(id, 1, "user-" + id, "USER_NAME", null, null,
                system, null, null, null, null, null);
        user.setWireGuardEnabled(wireGuardEnabled);
        return user;
    }
}
