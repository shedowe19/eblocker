package org.eblocker.server.common.blacklist;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.diagnostics.TemporaryExceptionService;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlFilterListsService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.UserService;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DomainBlockingDecisionProvenanceTest {

    @Test
    void temporaryExceptionProducesExceptionProvenance() {
        Device device = new Device();
        device.setId("device:aaaaaaaaaaaa");
        device.setOperatingUser(1);
        DeviceService deviceService = mock(DeviceService.class);
        TemporaryExceptionService temporaryExceptionService = mock(TemporaryExceptionService.class);
        when(temporaryExceptionService.findExempt("device:aaaaaaaaaaaa", "exempt.example"))
                .thenReturn(new TemporaryExceptionService.ActiveException("exc-1", "run-1",
                        "device:aaaaaaaaaaaa", "exempt.example", Instant.parse("2030-01-01T10:15:00Z")));
        DomainBlockingService service = new DomainBlockingService("10.10.10.1", false,
                deviceService, mock(DomainBlacklistService.class), mock(EblockerDnsServer.class),
                mock(ParentalControlService.class), mock(ParentalControlFilterListsService.class),
                mock(ProductInfoService.class), mock(SquidConfigController.class), mock(SslService.class),
                mock(UserService.class), mock(CentralDomainRuleService.class), temporaryExceptionService);

        DomainBlockingService.Decision decision = service.isBlocked(device, "exempt.example");

        assertFalse(decision.isBlocked());
        assertEquals("exception", decision.getRuleType());
        assertEquals("exc-1", decision.getRuleId());
        assertNull(decision.getRuleScope());
        assertEquals(1, decision.getUserId());
    }
}
