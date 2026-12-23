/* SPDX-License-Identifier: EUPL-1.2 */
package org.eblocker.server.icap.transaction.processor;

import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.icap.filter.content.ContentFilterService;
import org.eblocker.server.icap.transaction.Injections;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ContentFilterProcessorTest {
    @Test
    public void earlyOnlyScriptletIsInjectedAndCounted() {
        ContentFilterService filters = Mockito.mock(ContentFilterService.class);
        FilterStatisticsService statistics = Mockito.mock(FilterStatisticsService.class);
        Session session = Mockito.mock(Session.class);
        Transaction transaction = Mockito.mock(Transaction.class);
        Injections injections = new Injections();
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);
        response.headers().set("Content-Security-Policy", "default-src 'self'");
        Mockito.when(transaction.isResponse()).thenReturn(true);
        Mockito.when(transaction.getContentType()).thenReturn("text/html");
        Mockito.when(transaction.getSession()).thenReturn(session);
        Mockito.when(transaction.getUrl()).thenReturn("https://example.com/page");
        Mockito.when(transaction.getResponse()).thenReturn(response);
        Mockito.when(transaction.getInjections()).thenReturn(injections);
        Mockito.when(session.isPatternFiltersEnabled()).thenReturn(true);
        Mockito.when(filters.getHtmlToInject("example.com", null, null)).thenReturn("");
        Mockito.when(filters.getHtmlToInject(Mockito.eq("example.com"), Mockito.isNull(), Mockito.anyString())).thenReturn("");
        Mockito.when(filters.getEarlyHtmlToInject("example.com", null, null))
                .thenReturn("<script type=\"text/javascript\">\nwindow.testFlag = true;\n</script>\n");
        Mockito.when(filters.getEarlyHtmlToInject(Mockito.eq("example.com"), Mockito.isNull(), Mockito.anyString()))
                .thenAnswer(invocation -> "<script type=\"text/javascript\" nonce=\"" + invocation.getArgument(2)
                        + "\">\nwindow.testFlag = true;\n</script>\n");

        assertTrue(new ContentFilterProcessor(filters, statistics).process(transaction));

        assertTrue(injections.getInjections().isEmpty());
        assertEquals(1, injections.getEarlyInjections().size());
        String nonce = Mockito.mockingDetails(transaction).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("setCspNonce"))
                .map(invocation -> (String) invocation.getArgument(0))
                .findFirst().orElseThrow(AssertionError::new);
        assertTrue(injections.getEarlyInjections().get(0).contains("nonce=\"" + nonce + "\""));
        Mockito.verify(statistics).countBlocked("pattern", null, "CONTENT");
    }
}
