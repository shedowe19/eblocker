/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.icap.transaction.processor;

import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldDownloadProtectionResponseProcessorTest {

    private static final String EICAR =
            "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    private FeatureServiceSubscriber featureService;
    private BaseURLs baseURLs;
    private HttpsShieldMalwareScanner scanner;
    private HttpsShieldDownloadProtectionResponseProcessor processor;

    @BeforeEach
    public void setUp() {
        featureService = mock(FeatureServiceSubscriber.class);
        baseURLs = mock(BaseURLs.class);
        scanner = mock(HttpsShieldMalwareScanner.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.OFF);
        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        processor = new HttpsShieldDownloadProtectionResponseProcessor(featureService, baseURLs, scanner,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);
    }

    @Test
    public void offModeLeavesMaliciousAndDangerousResponsesUntouched() {
        for (String body : new String[]{ EICAR, "MZ executable content" }) {
            Transaction tx = transaction("https://example.com/eicar.com", "application/octet-stream",
                    "attachment; filename=\"setup.exe\"", body, 200, null);
            assertTrue(processor.process(tx));
            verify(tx, never()).block();
        }
    }

    @Test
    public void standardBlocksEicarEvenWithoutDownloadHeaders() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction tx = transaction("https://example.com/note.txt", "text/plain", null, "prefix " + EICAR + " suffix",
                200, null);

        assertFalse(processor.process(tx));
        verify(tx).block();
    }

    @Test
    public void standardAllowsRenderedHtmlPageMentioningEicarTestName() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        String html = "<!doctype html><html><body><h1>EICAR-Testvirus</h1>"
                + "<p>Die Meldung „<em>EICAR-STANDARD-ANTIVIRUS-TEST-FILE</em>“ wird ausgegeben.</p>"
                + "<a href=\"/wp-content/downloads/eicar_com.zip\">Download EICAR-Testvirus</a>"
                + "</body></html>";
        Transaction tx = transaction("https://www.ikarussecurity.com/testviren-kostenlos-downloaden/",
                "text/html; charset=UTF-8", null, html, 200, "document");

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
    }

    @Test
    public void standardAllowsRenderedHtmlPageDisplayingFullEicarTestString() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction tx = transaction("https://example.com/eicar-explained.html",
                "text/html; charset=UTF-8", null,
                "<html><body><pre>" + EICAR + "</pre></body></html>", 200, "document");

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
    }

    @Test
    public void standardBlocksEicarInHtmlAttachment() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction tx = transaction("https://example.com/download/eicar.html",
                "text/html; charset=UTF-8", "attachment; filename=\"eicar.html\"",
                "<html><body>" + EICAR + "</body></html>", 200, "document");

        assertFalse(processor.process(tx));
        verify(tx).block();
    }

    @Test
    public void standardBlocksPeElfAndMachOMagicInDisguisedDownloads() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        byte[][] payloads = new byte[][]{
                new byte[]{ 'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00 },
                new byte[]{ 0x7f, 'E', 'L', 'F', 0x02, 0x01 },
                new byte[]{ (byte) 0xfe, (byte) 0xed, (byte) 0xfa, (byte) 0xce, 0x00, 0x00 }
        };
        String[] types = new String[]{ "application/pdf", "image/png", "application/zip" };
        for (int i = 0; i < payloads.length; i++) {
            Transaction tx = transactionBytes("https://example.com/disguised-" + i + ".pdf", types[i],
                    "attachment; filename=\"disguised-" + i + ".pdf\"", payloads[i], 200, null);
            assertFalse(processor.process(tx));
            verify(tx).block();
        }
    }

    @Test
    public void standardBlocksPowerShellEncodedCommandInDownloads() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        String body = "powershell.exe -NoProfile -ExecutionPolicy Bypass -EncodedCommand SQBFAFgA";
        Transaction tx = transaction("https://example.com/install.ps1", "application/octet-stream",
                "attachment; filename=\"install.ps1\"", body, 200, null);

        assertFalse(processor.process(tx));
        verify(tx).block();

        // A normal HTML documentation page mentioning the flag is not a download candidate.
        Transaction html = transaction("https://example.com/docs.html", "text/html", null,
                "<html><body>Never run powershell -EncodedCommand blindly.</body></html>", 200, "document");
        assertTrue(processor.process(html));
        verify(html, never()).block();
    }

    @Test
    public void standardBlocksDoubleAndHiddenExtensionsButAllowsSingleHarmlessExtension() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        for (String disposition : new String[]{
                "attachment; filename=\"invoice.pdf.exe\"",
                "attachment; filename=\"photo.jpg.exe\"",
                "attachment; filename=\"invoice.exe \""
        }) {
            Transaction tx = transaction("https://example.com/download", "application/octet-stream",
                    disposition, "harmless text", 200, null);
            assertFalse(processor.process(tx), "should block " + disposition);
            verify(tx).block();
        }

        Transaction singleExe = transaction("https://example.com/download", "application/octet-stream",
                "attachment; filename=\"setup.exe\"", "harmless text", 200, null);
        assertTrue(processor.process(singleExe));
        verify(singleExe, never()).block();

        Transaction pdf = transaction("https://example.com/report.pdf", "application/pdf",
                "attachment; filename=\"report.pdf\"", "%PDF-1.7 harmless", 200, "document");
        assertTrue(processor.process(pdf));
        verify(pdf, never()).block();
    }

    @Test
    public void strictBlocksDangerousExtensionsAndContentTypes() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);

        for (String extension : new String[]{ "exe", "msi", "bat", "cmd", "ps1", "scr", "com", "lnk",
                "hta", "vbs", "jar", "apk", "js" }) {
            Transaction tx = transaction("https://example.com/download", "application/octet-stream",
                    "attachment; filename=\"file." + extension + "\"", "harmless body", 200, null);
            assertFalse(processor.process(tx), "should block extension " + extension);
            verify(tx).block();
        }

        Transaction urlExtension = transaction("https://example.com/install.exe", "text/plain", null,
                "harmless text", 200, "document");
        assertFalse(processor.process(urlExtension));
        verify(urlExtension).block();

        for (String contentType : new String[]{
                "application/x-msdownload", "application/vnd.android.package-archive", "application/java-archive",
                "application/x-sh", "application/x-ms-shortcut"
        }) {
            Transaction tx = transaction("https://example.com/download", contentType, null,
                    "harmless text", 200, "document");
            assertFalse(processor.process(tx), "should block content type " + contentType);
            verify(tx).block();
        }
    }

    @Test
    public void strictDoesNotBlockNormalJavaScriptCssOrImageSubresources() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        for (String[] entry : new String[][]{
                { "https://example.com/static/app.js", "application/javascript", "script" },
                { "https://example.com/style.css", "text/css", "style" },
                { "https://example.com/pixel.png", "image/png", "image" }
        }) {
            Transaction tx = transaction(entry[0], entry[1], null, "harmless body", 200, entry[2]);
            assertTrue(processor.process(tx), "should allow " + entry[0]);
            verify(tx, never()).block();
        }

        // Legacy clients may omit Sec-Fetch-Dest; JavaScript content type keeps .js a web asset.
        Transaction legacyScript = transaction("https://example.com/static/app.js", "application/javascript",
                null, "harmless body", 200, null);
        assertTrue(processor.process(legacyScript));
        verify(legacyScript, never()).block();
    }

    @Test
    public void strictBlocksOversizedDangerousTypesWithoutScanningButStandardSkipsLargeSignatureScan() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        HttpsShieldDownloadProtectionResponseProcessor tinyScanProcessor =
                new HttpsShieldDownloadProtectionResponseProcessor(featureService, baseURLs, scanner, 16);

        StringBuilder oversizedDanger = new StringBuilder("harmless body that exceeds limit");
        Transaction strictExe = transaction("https://example.com/setup.exe", "application/octet-stream",
                null, oversizedDanger, 200, "document");
        assertFalse(tinyScanProcessor.process(strictExe));
        verify(strictExe).block();
        verify(scanner, never()).scan(any());

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        StringBuilder oversizedEicar = new StringBuilder(EICAR + " padding beyond the limit");
        Transaction standardLarge = transaction("https://example.com/eicar.txt", "text/plain",
                null, oversizedEicar, 200, "document");
        assertTrue(tinyScanProcessor.process(standardLarge));
        verify(standardLarge, never()).block();
    }

    @Test
    public void clamAvInfectedResultBlocksAndCleanOrUnavailableContinues() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        String url = "https://example.com/file.zip";
        String type = "application/zip";

        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        Transaction infected = transaction(url, type, "attachment; filename=\"file.zip\"", "harmless text", 200, null);
        assertFalse(processor.process(infected));
        verify(infected).block();

        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.CLEAN);
        Transaction clean = transaction(url, type, "attachment; filename=\"file.zip\"", "harmless text", 200, null);
        assertTrue(processor.process(clean));
        verify(clean, never()).block();

        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        Transaction unavailable = transaction(url, type, "attachment; filename=\"file.zip\"", "harmless text", 200, null);
        assertTrue(processor.process(unavailable));
        verify(unavailable, never()).block();
    }

    @Test
    public void disabledModeNeverInvokesScanner() {
        Transaction tx = transaction("https://example.com/file.zip", "application/zip",
                "attachment; filename=\"file.zip\"", "harmless", 200, null);
        assertTrue(processor.process(tx));
        verify(scanner, never()).scan(any());
    }

    @Test
    public void strictBlocksCrossDomainPasswordFormsButAllowsSameDomainAndStandardAllowsHtml() {
        String crossDomainHtml = "<html><body><form action=\"https://evil.example/login\">"
                + "<input type=\"password\" name=\"pw\"></form></body></html>";
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction strictPhish = transaction("https://www.example.com/account", "text/html; charset=UTF-8",
                null, crossDomainHtml, 200, "document");
        assertFalse(processor.process(strictPhish));
        verify(strictPhish).block();

        String sameDomainHtml = "<form action=\"https://accounts.example.com/login\"><input type=\"password\"></form>";
        Transaction strictSameDomain = transaction("https://www.example.com/account", "text/html",
                null, sameDomainHtml, 200, "document");
        assertTrue(processor.process(strictSameDomain));
        verify(strictSameDomain, never()).block();

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction standardPhish = transaction("https://www.example.com/account", "text/html",
                null, crossDomainHtml, 200, "document");
        assertTrue(processor.process(standardPhish));
        verify(standardPhish, never()).block();

        // HTML attachment is a download, not a rendered phishing page.
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction attachmentHtml = transaction("https://www.example.com/download", "text/html",
                "attachment; filename=\"page.html\"", crossDomainHtml, 200, "document");
        assertTrue(processor.process(attachmentHtml));
        verify(attachmentHtml, never()).block();
    }

    @Test
    public void skipsExcludedRequestNon200AndMissingResponseTransactions() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);

        Transaction preview = transaction("https://example.com/eicar.txt", "text/plain", null, EICAR, 200, "document");
        when(preview.isPreview()).thenReturn(true);
        assertTrue(processor.process(preview));
        verify(preview, never()).block();

        Transaction pass = transaction("https://example.com/eicar.txt", "text/plain", null, EICAR, 200, "document");
        when(pass.getDecision()).thenReturn(Decision.PASS);
        assertTrue(processor.process(pass));
        verify(pass, never()).block();

        PageContext pageContext = mock(PageContext.class);
        when(pageContext.getWhiteListConfig()).thenReturn(new WhiteListConfig(true, false));
        Transaction whitelisted = transaction("https://example.com/eicar.txt", "text/plain", null, EICAR, 200, "document");
        when(whitelisted.getPageContext()).thenReturn(pageContext);
        assertTrue(processor.process(whitelisted));
        verify(whitelisted, never()).block();

        Transaction internal = transaction("http://192.168.3.10:3443/eicar.txt", "text/plain", null, EICAR, 200, "document");
        when(baseURLs.matchesAny("http://192.168.3.10:3443/eicar.txt")).thenReturn(true);
        assertTrue(processor.process(internal));
        verify(internal, never()).block();

        Transaction non200 = transaction("https://example.com/eicar.txt", "text/plain", null, EICAR, 404, "document");
        assertTrue(processor.process(non200));
        verify(non200, never()).block();

        Transaction request = mock(Transaction.class);
        when(request.isRequest()).thenReturn(true);
        assertTrue(processor.process(request));

        Transaction missingResponse = mock(Transaction.class);
        when(missingResponse.isRequest()).thenReturn(false);
        when(missingResponse.getResponse()).thenReturn(null);
        when(missingResponse.getUrl()).thenReturn("https://example.com/file");
        assertTrue(processor.process(missingResponse));
        verify(missingResponse, never()).block();
    }

    private Transaction transaction(String url, String contentType, String disposition, String body, int status,
                                    String destination) {
        return transactionBytes(url, contentType, disposition, body.getBytes(StandardCharsets.ISO_8859_1),
                status, destination);
    }

    private Transaction transactionBytes(String url, String contentType, String disposition, byte[] bytes, int status,
                                         String destination) {
        return transaction(url, contentType, disposition,
                new StringBuilder(new String(bytes, StandardCharsets.ISO_8859_1)), status, destination);
    }

    private Transaction transaction(String url, String contentType, String disposition, StringBuilder content,
                                    int status, String destination) {
        // Keep the content object stable for assertions and in-place processing.
        if (content == null) {
            content = new StringBuilder();
        }
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                status == 200 ? HttpResponseStatus.OK : HttpResponseStatus.NOT_FOUND);
        if (contentType != null) {
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, contentType);
        }
        if (disposition != null) {
            response.headers().set(HttpHeaderNames.CONTENT_DISPOSITION, disposition);
        }
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.isResponse()).thenReturn(true);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getResponse()).thenReturn(response);
        when(tx.getContentType()).thenReturn(contentType);
        when(tx.getContent()).thenReturn(content);
        when(tx.getSecFetchDest()).thenReturn(destination);
        return tx;
    }
}
