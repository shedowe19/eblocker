package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.UpdatingStatus;
import org.eblocker.server.common.scheduler.BlockerUpdateScheduler;
import org.eblocker.server.common.update.AutomaticUpdater;
import org.eblocker.server.common.update.AutomaticUpdaterConfiguration;
import org.eblocker.server.common.update.SystemUpdater;
import org.eblocker.server.common.update.SystemUpdater.State;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.RegistrationService;
import org.eblocker.server.http.service.SystemStatusService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UpdateControllerImplTest {

    private SystemUpdater systemUpdater;
    private AutomaticUpdater automaticUpdater;
    private RegistrationService registrationService;
    private SystemStatusService systemStatusService;
    private ProductInfoService productInfoService;
    private BlockerUpdateScheduler blockerUpdateScheduler;
    private UpdateControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    public void setUp() {
        systemUpdater = Mockito.mock(SystemUpdater.class);
        automaticUpdater = Mockito.mock(AutomaticUpdater.class);
        registrationService = Mockito.mock(RegistrationService.class);
        systemStatusService = Mockito.mock(SystemStatusService.class);
        productInfoService = Mockito.mock(ProductInfoService.class);
        blockerUpdateScheduler = Mockito.mock(BlockerUpdateScheduler.class);
        controller = new UpdateControllerImpl(systemUpdater, automaticUpdater, registrationService, systemStatusService,
                productInfoService, 60, blockerUpdateScheduler);
        request = Mockito.mock(Request.class);
        response = Mockito.mock(Response.class);
    }

    @Test
    public void getUpdatingStatusExposesQuietUpdateConfiguration() throws Exception {
        UpdatingStatus backendStatus = new UpdatingStatus();
        backendStatus.setRebootPending(true);
        backendStatus.setRebootScheduledAt("2026-12-31T23:59:00Z");
        backendStatus.setRebootReason("package-requested");
        backendStatus.setDrainState("draining");
        AutomaticUpdaterConfiguration config = new AutomaticUpdaterConfiguration();
        config.setBeginHour(2);
        config.setBeginMin(30);
        config.setEndHour(4);
        config.setEndMin(30);
        config.setQuietUpdateEnabled(false);
        config.setQuietUpdateMaxWait(600);
        config.setQuietUpdateWindow(45);
        config.setQuietUpdateInterval(6);
        config.setQuietUpdateThresholdKib(12);
        Mockito.when(systemUpdater.getUpdatingStatus()).thenReturn(backendStatus);
        Mockito.when(automaticUpdater.isActivated()).thenReturn(true);
        Mockito.when(automaticUpdater.getConfiguration()).thenReturn(config);

        UpdatingStatus status = controller.getUpdatingStatus(request, response);

        assertTrue(status.isAutomaticUpdatesActivated());
        assertFalse(status.isQuietUpdateEnabled());
        assertEquals(600, status.getQuietUpdateMaxWait());
        assertEquals(45, status.getQuietUpdateWindow());
        assertEquals(6, status.getQuietUpdateInterval());
        assertEquals(12, status.getQuietUpdateThresholdKib());
        assertTrue(status.isRebootPending());
        assertEquals("2026-12-31T23:59:00Z", status.getRebootScheduledAt());
        assertEquals("package-requested", status.getRebootReason());
        assertEquals("draining", status.getDrainState());
    }

    @Test
    public void serializesRebootAndDrainStatusAdditively() throws Exception {
        UpdatingStatus status = new UpdatingStatus();
        status.setRebootPending(true);
        status.setRebootScheduledAt("2026-12-31T23:59:00Z");
        status.setRebootReason("package-requested");
        status.setDrainState("draining");

        JsonNode json = new ObjectMapper().readTree(JsonHttpSerializer.standard().serialize(status));

        assertTrue(json.get("rebootPending").asBoolean());
        assertEquals("2026-12-31T23:59:00Z", json.get("rebootScheduledAt").asText());
        assertEquals("package-requested", json.get("rebootReason").asText());
        assertEquals("draining", json.get("drainState").asText());
        assertTrue(json.has("quietUpdateMaxWait"));
        assertTrue(json.has("automaticUpdatesActivated"));
    }

    @Test
    public void setUpdatingStatusStartsUpdateWhenIdle() throws Exception {
        UpdatingStatus body = new UpdatingStatus();
        body.setUpdating(true);
        Mockito.when(request.getBodyAs(UpdatingStatus.class)).thenReturn(body);
        Mockito.when(systemUpdater.getUpdateStatus()).thenReturn(State.IDLING);

        UpdatingStatus result = controller.setUpdatingStatus(request, response);

        assertTrue(result.isUpdating());
        Mockito.verify(systemUpdater).startUpdate();
        Mockito.verify(systemUpdater, Mockito.never()).requestImmediateUpdate();
        Mockito.verify(blockerUpdateScheduler).triggerUpdateAsync();
    }

    @Test
    public void setUpdatingStatusPreemptsWaitingAutomaticUpdate() throws Exception {
        UpdatingStatus body = new UpdatingStatus();
        body.setUpdating(true);
        Mockito.when(request.getBodyAs(UpdatingStatus.class)).thenReturn(body);
        Mockito.when(systemUpdater.getUpdateStatus()).thenReturn(State.UPDATING);

        UpdatingStatus result = controller.setUpdatingStatus(request, response);

        assertTrue(result.isUpdating());
        Mockito.verify(systemUpdater).requestImmediateUpdate();
        Mockito.verify(systemUpdater, Mockito.never()).startUpdate();
        Mockito.verify(blockerUpdateScheduler, Mockito.never()).triggerUpdateAsync();
    }

    @Test
    public void setUpdatingStatusIgnoresUpdateRequestWhileDownloading() throws Exception {
        UpdatingStatus body = new UpdatingStatus();
        body.setUpdating(true);
        Mockito.when(request.getBodyAs(UpdatingStatus.class)).thenReturn(body);
        Mockito.when(systemUpdater.getUpdateStatus()).thenReturn(State.DOWNLOADING);

        UpdatingStatus result = controller.setUpdatingStatus(request, response);

        assertTrue(result.isUpdating());
        Mockito.verify(systemUpdater, Mockito.never()).requestImmediateUpdate();
        Mockito.verify(systemUpdater, Mockito.never()).startUpdate();
    }

    @Test
    public void setUpdatingStatusRejectsRecoveryWhileRebootPending() throws Exception {
        UpdatingStatus body = new UpdatingStatus();
        body.setRecovering(true);
        UpdatingStatus current = new UpdatingStatus();
        current.setRebootPending(true);
        current.setDrainState("waiting");
        Mockito.when(request.getBodyAs(UpdatingStatus.class)).thenReturn(body);
        Mockito.when(systemUpdater.getUpdateStatus()).thenReturn(State.IDLING);
        Mockito.when(systemUpdater.getUpdatingStatus()).thenReturn(current);

        ConflictException conflict = assertThrows(ConflictException.class,
                () -> controller.setUpdatingStatus(request, response));

        assertEquals(UpdateControllerImpl.ERROR_RECOVERY_BLOCKED_BY_PENDING_REBOOT, conflict.getMessage());
        Mockito.verify(systemUpdater, Mockito.never()).startUpdateRecovery();
        Mockito.verify(blockerUpdateScheduler, Mockito.never()).triggerUpdateAsync();
    }

    @Test
    public void setUpdatingStatusRejectsRecoveryWhileRebootGateDraining() throws Exception {
        UpdatingStatus body = new UpdatingStatus();
        body.setRecovering(true);
        UpdatingStatus current = new UpdatingStatus();
        current.setRebootPending(false);
        current.setDrainState("draining");
        Mockito.when(request.getBodyAs(UpdatingStatus.class)).thenReturn(body);
        Mockito.when(systemUpdater.getUpdateStatus()).thenReturn(State.IDLING);
        Mockito.when(systemUpdater.getUpdatingStatus()).thenReturn(current);

        ConflictException conflict = assertThrows(ConflictException.class,
                () -> controller.setUpdatingStatus(request, response));

        assertEquals(UpdateControllerImpl.ERROR_RECOVERY_BLOCKED_BY_PENDING_REBOOT, conflict.getMessage());
        Mockito.verify(systemUpdater, Mockito.never()).startUpdateRecovery();
    }

    @Test
    public void setUpdatingStatusStartsRecoveryWhenNoRebootGateIsPending() throws Exception {
        UpdatingStatus body = new UpdatingStatus();
        body.setRecovering(true);
        Mockito.when(request.getBodyAs(UpdatingStatus.class)).thenReturn(body);
        Mockito.when(systemUpdater.getUpdateStatus()).thenReturn(State.IDLING);
        Mockito.when(systemUpdater.getUpdatingStatus()).thenReturn(new UpdatingStatus());

        UpdatingStatus result = controller.setUpdatingStatus(request, response);

        assertTrue(result.isRecovering());
        Mockito.verify(systemUpdater).startUpdateRecovery();
        Mockito.verify(systemUpdater, Mockito.never()).startUpdate();
    }

    @Test
    public void setAutomaticUpdatesConfigAcceptsQuietSettings() throws Exception {
        AutomaticUpdaterConfiguration config = new AutomaticUpdaterConfiguration();
        config.setBeginHour(1);
        config.setBeginMin(0);
        config.setEndHour(2);
        config.setEndMin(0);
        config.setQuietUpdateEnabled(false);
        config.setQuietUpdateMaxWait(1200);
        Mockito.when(request.getBodyAs(AutomaticUpdaterConfiguration.class)).thenReturn(config);
        UpdatingStatus backendStatus = new UpdatingStatus();
        Mockito.when(systemUpdater.getUpdatingStatus()).thenReturn(backendStatus);
        Mockito.when(automaticUpdater.getConfiguration()).thenReturn(config);

        UpdatingStatus result = controller.setAutomaticUpdatesConfig(request, response);

        assertFalse(result.isQuietUpdateEnabled());
        assertEquals(1200, result.getQuietUpdateMaxWait());
        Mockito.verify(automaticUpdater).setNewConfiguration(config);
    }

    @Test
    public void setAutomaticUpdatesConfigRejectsInvalidQuietSettings() throws Exception {
        AutomaticUpdaterConfiguration config = new AutomaticUpdaterConfiguration();
        config.setBeginHour(1);
        config.setBeginMin(0);
        config.setEndHour(2);
        config.setEndMin(0);
        config.setQuietUpdateMaxWait(0);
        Mockito.when(request.getBodyAs(AutomaticUpdaterConfiguration.class)).thenReturn(config);

        assertNull(controller.setAutomaticUpdatesConfig(request, response));
        Mockito.verify(automaticUpdater, Mockito.never()).setNewConfiguration(Mockito.any());
    }
}
