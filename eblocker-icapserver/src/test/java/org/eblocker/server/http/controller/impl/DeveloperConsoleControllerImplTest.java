package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.developer.DeveloperConsoleTicket;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class DeveloperConsoleControllerImplTest {

    private static final Pattern TICKET_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private DeveloperModeService modeService;
    private DeveloperConsoleService consoleService;
    private DeveloperConsoleControllerImpl controller;
    private AtomicLong clock;

    @BeforeEach
    void setUp() {
        modeService = Mockito.mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        clock = new AtomicLong(1_000_000L);
        consoleService = new DeveloperConsoleService(modeService, List.of("/bin/cat"),
                clock::get, 30_000L);
        controller = new DeveloperConsoleControllerImpl(modeService, consoleService);
    }

    private static Request ticketRequest(AppContext appContext) {
        Request request = ControllerTestUtils.createRequest("", HttpMethod.POST,
                "/api/adminconsole/developer/console/ticket");
        if (appContext != null) {
            request.putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, appContext);
        }
        return request;
    }

    @Test
    void inactiveDeveloperModeIsForbidden() {
        when(modeService.isActive()).thenReturn(false);

        ForbiddenException exception = assertThrows(ForbiddenException.class,
                () -> controller.issueTicket(ticketRequest(AppContext.ADMINCONSOLE), new Response()));

        assertEquals("adminconsole.developer.error.inactive", exception.getMessage());
        assertEquals(0, consoleService.pendingTicketCount());
    }

    @Test
    void activeDeveloperModeIssuesSingleUseTicket() {
        DeveloperConsoleTicket ticket = controller.issueTicket(
                ticketRequest(AppContext.ADMINCONSOLE), new Response());

        assertTrue(TICKET_PATTERN.matcher(ticket.getTicket()).matches(), ticket.getTicket());
        assertEquals(30, ticket.getExpiresInSeconds());
        assertTrue(consoleService.consumeTicket(ticket.getTicket()));
        assertFalse(consoleService.consumeTicket(ticket.getTicket()));
    }

    @Test
    void issuedTicketsAreUnique() {
        DeveloperConsoleTicket first = controller.issueTicket(
                ticketRequest(AppContext.ADMINCONSOLE), new Response());
        DeveloperConsoleTicket second = controller.issueTicket(
                ticketRequest(AppContext.ADMINCONSOLE), new Response());

        assertNotEquals(first.getTicket(), second.getTicket());
    }

    @Test
    void expiredTicketCannotBeUsed() {
        DeveloperConsoleTicket ticket = controller.issueTicket(
                ticketRequest(AppContext.ADMINCONSOLE), new Response());

        clock.addAndGet(30_000L);

        assertFalse(consoleService.consumeTicket(ticket.getTicket()));
    }

    @Test
    void ticketRequiresAdminConsoleAppContext() {
        AppContext[] contexts = { null, AppContext.CONSOLE, AppContext.DASHBOARD,
                AppContext.ADMINDASHBOARD, AppContext.PUBLIC };
        for (AppContext context : contexts) {
            ForbiddenException exception = assertThrows(ForbiddenException.class,
                    () -> controller.issueTicket(ticketRequest(context), new Response()),
                    "expected rejection for context " + context);
            assertEquals("error.token.invalidContext", exception.getMessage());
        }
        assertEquals(0, consoleService.pendingTicketCount());
    }

    @Test
    void ticketSerializesAsTicketAndExpiresInSeconds() throws Exception {
        DeveloperConsoleTicket ticket = controller.issueTicket(
                ticketRequest(AppContext.ADMINCONSOLE), new Response());
        byte[] json = JsonHttpSerializer.getDefault().serialize(ticket);
        JsonNode node = new ObjectMapper().readTree(new String(json, StandardCharsets.UTF_8));

        assertEquals(2, node.size());
        assertEquals(ticket.getTicket(), node.get("ticket").asText());
        assertEquals(30, node.get("expiresInSeconds").asInt());
        assertTrue(TICKET_PATTERN.matcher(node.get("ticket").asText()).matches());
    }

    @Test
    void inactiveControllerDoesNotReachServiceForTicketIssuance() {
        DeveloperConsoleService mockService = Mockito.mock(DeveloperConsoleService.class);
        DeveloperConsoleControllerImpl guarded = new DeveloperConsoleControllerImpl(modeService, mockService);
        when(modeService.isActive()).thenReturn(false);

        assertThrows(ForbiddenException.class,
                () -> guarded.issueTicket(ticketRequest(AppContext.ADMINCONSOLE), new Response()));
        verifyNoInteractions(mockService);
    }
}
