package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainBlockingService;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlFilterListsService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.processor.TemporaryExceptionProcessor;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemporaryExceptionHookTest {

    @Test
    void registryIsExemptOnlyForDeviceAndExactTargetAndExpiresLazily() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        TemporaryExceptionService service = new TemporaryExceptionService(clock);
        AtomicInteger expired = new AtomicInteger();
        service.setExpiryListener(active -> expired.incrementAndGet());
        DeviceAnalysisException exception = exception("exc-1", "run-1", "device-1", "music.amazon.de",
                clock.instant().plusSeconds(60));
        assertTrue(service.activate(exception));
        assertTrue(service.isExempt("device-1", "music.amazon.de"));
        assertTrue(service.isExempt("device-1", "MUSIC.AMAZON.DE."));
        assertFalse(service.isExempt("device-2", "music.amazon.de"));
        assertFalse(service.isExempt("device-1", "other.example"));
        assertFalse(service.isExempt("device-1", "sub.music.amazon.de"));
        assertTrue(service.isActiveForDevice("device-1"));
        assertFalse(service.isActiveForDevice("device-2"));

        // second exception for same device is rejected while first is active
        DeviceAnalysisException second = exception("exc-2", "run-2", "device-1", "other.example",
                clock.instant().plusSeconds(60));
        assertFalse(service.activate(second));

        clock.advanceSeconds(61);
        assertFalse(service.isExempt("device-1", "music.amazon.de"));
        assertEqualsInt(1, expired.get());
        assertEqualsInt(0, service.size());
        assertFalse(service.isExempt("device-1", "music.amazon.de"));
        assertEqualsInt(1, expired.get());
    }

    @Test
    void domainBlockingServiceReturnsAllowedBeforeNormalFilterForExemptTargetOnly() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        TemporaryExceptionService exceptions = new TemporaryExceptionService(clock);
        exceptions.activate(exception("exc-1", "run-1", "device-1", "music.amazon.de",
                clock.instant().plusSeconds(60)));

        DomainBlacklistService domainBlacklistService = mock(DomainBlacklistService.class);
        ParentalControlService parentalControlService = mock(ParentalControlService.class);
        DeviceBlockingFixture fixture = new DeviceBlockingFixture(domainBlacklistService, parentalControlService);
        DomainBlockingService blocking = fixture.service(exceptions);

        Device device = new Device();
        device.setId("device-1");
        device.setOperatingUser(1);
        DomainBlockingService.Decision decision = blocking.isBlocked(device, "music.amazon.de");
        assertFalse(decision.isBlocked());
        assertTrue(decision.getDomain().equals("music.amazon.de"));

        // exception does not apply to another device: the normal (unconfigured) path is entered
        Device other = new Device();
        other.setId("device-2");
        other.setOperatingUser(1);
        boolean reachedNormalPath = false;
        try {
            blocking.isBlocked(other, "music.amazon.de");
        } catch (RuntimeException e) {
            reachedNormalPath = true;
        }
        assertTrue(reachedNormalPath);
        verify(domainBlacklistService, never()).getFilter(any());
        verify(parentalControlService, never()).getProfile(anyInt());
    }

    @Test
    void transactionProcessorOverridesPatternLayerOnlyForExceptionDeviceAndTarget() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        TemporaryExceptionService exceptions = new TemporaryExceptionService(clock);
        exceptions.activate(exception("exc-1", "run-1", "device-1", "music.amazon.de",
                clock.instant().plusSeconds(60)));
        TemporaryExceptionProcessor processor = new TemporaryExceptionProcessor(exceptions);

        Transaction matching = transaction("device-1", "https://music.amazon.de/playback?token=SECRET");
        processor.process(matching);
        verify(matching).setDecision(Decision.PASS);
        verify(matching).setFilterResult(any());

        Transaction otherDevice = transaction("device-2", "https://music.amazon.de/playback");
        processor.process(otherDevice);
        verify(otherDevice, never()).setDecision(Decision.PASS);
        verify(otherDevice, never()).setFilterResult(any());

        Transaction otherTarget = transaction("device-1", "https://other.example/");
        processor.process(otherTarget);
        verify(otherTarget, never()).setDecision(Decision.PASS);

        // expiry ends the override
        clock.advanceSeconds(61);
        Transaction afterExpiry = transaction("device-1", "https://music.amazon.de/playback");
        processor.process(afterExpiry);
        verify(afterExpiry, never()).setDecision(Decision.PASS);
    }

    private static Transaction transaction(String deviceId, String url) {
        Session session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(deviceId);
        Transaction transaction = mock(Transaction.class);
        when(transaction.getSession()).thenReturn(session);
        when(transaction.getUrl()).thenReturn(url);
        when(transaction.getDecision()).thenReturn(Decision.NO_DECISION);
        return transaction;
    }

    private static DeviceAnalysisException exception(String id, String runId, String deviceId, String target,
                                                     Instant endsAt) {
        DeviceAnalysisException exception = new DeviceAnalysisException();
        exception.setId(id);
        exception.setRunId(runId);
        exception.setDeviceId(deviceId);
        exception.setTarget(target);
        exception.setEndsAt(endsAt);
        exception.setCreatedAt(endsAt.minusSeconds(60));
        exception.setStatus(DeviceAnalysisExceptionStatus.ACTIVE);
        return exception;
    }

    private static void assertEqualsInt(int expected, int actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    }

    private static final class DeviceBlockingFixture {
        private final DomainBlacklistService domainBlacklistService;
        private final ParentalControlService parentalControlService;

        DeviceBlockingFixture(DomainBlacklistService domainBlacklistService,
                              ParentalControlService parentalControlService) {
            this.domainBlacklistService = domainBlacklistService;
            this.parentalControlService = parentalControlService;
        }

        DomainBlockingService service(TemporaryExceptionService exceptions) {
            return new DomainBlockingService("192.168.254.254", false,
                    mock(DeviceService.class), domainBlacklistService, mock(EblockerDnsServer.class),
                    parentalControlService, mock(ParentalControlFilterListsService.class),
                    mock(ProductInfoService.class), mock(SquidConfigController.class),
                    mock(SslService.class), mock(UserService.class), mock(CentralDomainRuleService.class),
                    exceptions);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
