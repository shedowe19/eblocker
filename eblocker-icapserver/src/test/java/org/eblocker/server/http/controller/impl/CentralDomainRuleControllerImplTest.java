package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.model.CentralDomainRuleUndoResponse;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

public class CentralDomainRuleControllerImplTest {

    private CentralDomainRuleService service;
    private CentralDomainRuleControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    void setUp() {
        service = Mockito.mock(CentralDomainRuleService.class);
        controller = new CentralDomainRuleControllerImpl(service);
        request = Mockito.mock(Request.class);
        response = Mockito.mock(Response.class);
    }

    private CentralDomainRulePreview preview() {
        CentralDomainRulePreview preview = new CentralDomainRulePreview();
        preview.setDomain("example.com");
        preview.setAction(CentralDomainRule.Action.BLOCK);
        preview.setRequiresConfirmation(true);
        return preview;
    }

    @Test
    void listRulesDelegatesToService() {
        CentralDomainRuleView view = new CentralDomainRuleView();
        when(service.listRules()).thenReturn(List.of(view));
        assertEquals(List.of(view), controller.listRules(request, response));
    }

    @Test
    void previewRuleDeserializesBodyAndDelegates() {
        CentralDomainRuleRequest body = new CentralDomainRuleRequest();
        body.setDomain("example.com");
        body.setAction(CentralDomainRule.Action.BLOCK);
        body.setScope(CentralDomainRule.Scope.DEVICE);
        body.setDeviceId("device:1");
        when(request.getBodyAs(CentralDomainRuleRequest.class, "REQUEST_REQUIRED")).thenReturn(body);
        CentralDomainRulePreview expected = preview();
        when(service.preview(body)).thenReturn(expected);
        assertEquals(expected, controller.previewRule(request, response));
    }

    @Test
    void applyRuleDeserializesBodyAndPropagatesConflict() {
        CentralDomainRuleRequest body = new CentralDomainRuleRequest();
        when(request.getBodyAs(CentralDomainRuleRequest.class, "REQUEST_REQUIRED")).thenReturn(body);
        when(service.apply(body)).thenThrow(new ConflictException("CONFLICT_CONFIRMATION_REQUIRED"));
        ConflictException exception = assertThrows(ConflictException.class, () -> controller.applyRule(request, response));
        assertEquals("CONFLICT_CONFIRMATION_REQUIRED", exception.getMessage());
    }

    @Test
    void deleteAndUndoUseIdHeaderAndRejectInvalidIds() {
        when(request.getHeader("id")).thenReturn("7");
        CentralDomainRuleView removed = new CentralDomainRuleView();
        when(service.delete(7)).thenReturn(removed);
        assertEquals(removed, controller.deleteRule(request, response));

        CentralDomainRuleUndoResponse undo = new CentralDomainRuleUndoResponse(7, List.of());
        when(service.undo(7)).thenReturn(undo);
        assertEquals(undo, controller.undoRule(request, response));

        when(request.getHeader("id")).thenReturn(null);
        assertThrows(BadRequestException.class, () -> controller.deleteRule(request, response));
        when(request.getHeader("id")).thenReturn("abc");
        assertThrows(BadRequestException.class, () -> controller.undoRule(request, response));
    }

    @Test
    void serializesPreviewAndViewAsExpectedJsonShape() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(preview());
        org.junit.jupiter.api.Assertions.assertTrue(json.contains("\"domain\":\"example.com\""));
        org.junit.jupiter.api.Assertions.assertTrue(json.contains("\"requiresConfirmation\":true"));
        CentralDomainRuleView view = new CentralDomainRuleView();
        view.setRule(new CentralDomainRule(3, "example.com", CentralDomainRule.Action.ALLOW, true,
                CentralDomainRule.Scope.USER, null, 1, "2026-12-31T00:00:00Z"));
        view.setCanUndo(true);
        String viewJson = mapper.writeValueAsString(view);
        org.junit.jupiter.api.Assertions.assertTrue(viewJson.contains("\"action\":\"ALLOW\""));
        org.junit.jupiter.api.Assertions.assertTrue(viewJson.contains("\"scope\":\"USER\""));
        org.junit.jupiter.api.Assertions.assertTrue(viewJson.contains("\"canUndo\":true"));
    }
}
