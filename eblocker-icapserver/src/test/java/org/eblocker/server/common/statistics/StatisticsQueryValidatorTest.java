package org.eblocker.server.common.statistics;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StatisticsQueryValidatorTest {

    @Test
    void acceptsFlatContextQueryAndRejectsUnknownOrDuplicateKeys() {
        Request valid = request("/api/adminconsole/developer/statistics/dns?preset=1h&compare=previous&unit=auto&deviceId=device-1");
        Map<String, String> parsed = StatisticsQueryValidator.validate(valid);
        assertEquals("1h", parsed.get("preset"));
        assertEquals("previous", parsed.get("compare"));
        assertEquals("auto", parsed.get("unit"));
        assertEquals("device-1", parsed.get("deviceId"));

        Request empty = request("/api/adminconsole/developer/statistics/dns");
        assertTrue(StatisticsQueryValidator.validate(empty).isEmpty());

        assertInvalid("/api/adminconsole/developer/statistics/dns?preset=1h&unknown=1");
        assertInvalid("/api/adminconsole/developer/statistics/dns?preset=1h&preset=6h");
        assertInvalid("/api/adminconsole/developer/statistics/dns?preset=%ZZ");
        assertInvalid("/api/adminconsole/developer/statistics/dns?deviceId=abc%0Adef");
        assertInvalid("/api/adminconsole/developer/statistics/dns?markerAt=2027-01-01T10:00:00Z");
    }

    @Test
    void fallbackQueryMapIsValidatedToo() {
        Request mock = mock(Request.class);
        when(mock.getPath()).thenReturn("/api/adminconsole/developer/statistics/dns");
        when(mock.getQueryStringMap()).thenReturn(Map.of("preset", "15m", "unit", "minute"));
        Map<String, String> parsed = StatisticsQueryValidator.validate(mock);
        assertEquals("15m", parsed.get("preset"));
        assertEquals("minute", parsed.get("unit"));

        Request bad = mock(Request.class);
        when(bad.getPath()).thenReturn("/api/adminconsole/developer/statistics/dns");
        when(bad.getQueryStringMap()).thenReturn(Map.of("extra", "1"));
        assertThrows(BadRequestException.class, () -> StatisticsQueryValidator.validate(bad));
    }

    @Test
    void oversizedQueryAndBodyReturn413StableKey() {
        Request tooLongQuery = request("/api/adminconsole/developer/statistics/dns?deviceId=" + "a".repeat(70_000));
        ServiceException queryError = assertThrows(ServiceException.class,
                () -> StatisticsQueryValidator.validate(tooLongQuery));
        assertEquals(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, queryError.getHttpStatus());
        assertEquals(StatisticsQueryValidator.ERROR_REQUEST_TOO_LARGE, queryError.getMessage());

        Request tooLargeBody = mock(Request.class);
        when(tooLargeBody.getPath()).thenReturn("/api/adminconsole/developer/statistics/dns");
        when(tooLargeBody.getBody()).thenReturn(Unpooled.wrappedBuffer(new byte[70_000]));
        ServiceException bodyError = assertThrows(ServiceException.class,
                () -> StatisticsQueryValidator.validate(tooLargeBody));
        assertEquals(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, bodyError.getHttpStatus());
        assertEquals(StatisticsQueryValidator.ERROR_REQUEST_TOO_LARGE, bodyError.getMessage());
    }

    private void assertInvalid(String path) {
        Request request = request(path);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> StatisticsQueryValidator.validate(request), path);
        assertEquals(StatisticsQueryValidator.ERROR_INVALID_REQUEST, exception.getMessage(), path);
    }

    private static Request request(String path) {
        Request request = mock(Request.class);
        when(request.getPath()).thenReturn(path);
        when(request.getBody()).thenReturn(Unpooled.EMPTY_BUFFER);
        return request;
    }
}
