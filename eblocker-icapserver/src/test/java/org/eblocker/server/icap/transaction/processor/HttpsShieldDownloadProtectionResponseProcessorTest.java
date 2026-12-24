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
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    public void standardBlocksEicarForMissingOrUnlistedContentTypes() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        List<Transaction> transactions = List.of(
                transaction("https://secure.eicar.org/eicar.com", null, null, EICAR, 200, null),
                transaction("https://example.com/download?id=1", "application/x-unknown", null, EICAR, 200, null),
                transaction("https://example.com/download", "application/x-unknown",
                        "attachment; filename=\"eicar.com\"", EICAR, 200, null),
                transaction("https://example.com/eicar.com", "application/x-unknown", null, EICAR, 200, null));
        for (Transaction tx : transactions) {
            assertFalse(processor.process(tx));
            verify(tx).block();
        }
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

    @Test
    public void standardBlocksRealStoredEicarZipFixtures() throws Exception {
        byte[] eicarZip = resource("eicar_com.zip");
        byte[] nestedZip = resource("eicar_com2.zip");
        assertEquals("2546dcffc5ad854d4ddc64fbf056871cd5a00f2471cb7a5bfd4ac23b6e9eedad", sha256(eicarZip));
        assertEquals("e1105070ba828007508566e28a2b8d4c65d192e9eaf3b7868382b7cae747b397", sha256(nestedZip));
        assertTrue(rawContainsEicar(eicarZip));
        assertTrue(rawContainsEicar(nestedZip));

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);

        for (String[] fixture : new String[][]{
                { "eicar_com.zip", "application/zip", "attachment; filename=\"eicar_com.zip\"" },
                { "eicar_com2.zip", "application/octet-stream", "attachment; filename=\"eicar_com2.zip\"" }
        }) {
            byte[] bytes = "eicar_com.zip".equals(fixture[0]) ? eicarZip : nestedZip;
            Transaction tx = transactionBytes("https://secure.eicar.org/" + fixture[0], fixture[1], fixture[2],
                    bytes, 200, null);
            assertFalse(processor.process(tx), "should block " + fixture[0]);
            verify(tx).block();
        }

        // Download endpoint without .zip extension or ZIP content type: magic bytes are enough.
        Transaction magicOnly = transactionBytes("https://secure.eicar.org/download?id=1",
                "application/octet-stream", "attachment; filename=\"eicar_com.zip\"", eicarZip, 200, null);
        assertFalse(processor.process(magicOnly));
        verify(magicOnly).block();
    }

    @Test
    public void standardBlocksDeflatedEicarZipWithoutZipContentTypeOrFilename() throws Exception {
        byte[] deflated = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("eicar.com",
                        EICAR.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.ISO_8859_1)));
        assertFalse(rawContainsEicar(deflated));

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);

        Transaction byMagic = transactionBytes("https://example.com/download", "text/plain", null,
                deflated, 200, null);
        assertFalse(processor.process(byMagic));
        verify(byMagic).block();

        Transaction byZipContentType = transactionBytes("https://example.com/get",
                "application/x-zip-compressed", null, deflated, 200, null);
        assertFalse(processor.process(byZipContentType));
        verify(byZipContentType).block();
    }

    @Test
    public void standardBlocksNestedDeflatedEicarZipsRecursively() throws Exception {
        byte[] inner = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("eicar.com", EICAR.getBytes(StandardCharsets.ISO_8859_1)));
        byte[] middle = zip(ZipEntry.DEFLATED, new ZipFileEntry("eicar_com.zip", inner));
        byte[] outer = zip(ZipEntry.DEFLATED, new ZipFileEntry("inner.zip", middle));
        assertFalse(rawContainsEicar(inner));
        assertFalse(rawContainsEicar(middle));
        assertFalse(rawContainsEicar(outer));

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);

        for (byte[] archive : new byte[][]{ middle, outer }) {
            Transaction tx = transactionBytes("https://example.com/eicar_com2.zip", "application/zip",
                    "attachment; filename=\"eicar_com2.zip\"", archive, 200, null);
            assertFalse(processor.process(tx));
            verify(tx).block();
        }
    }

    @Test
    public void standardBlocksExecutableMagicPowerShellAndClamAvInsideDeflatedZip() throws Exception {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);

        byte[][] payloads = new byte[][]{
                new byte[]{ 'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00 },
                new byte[]{ 0x7f, 'E', 'L', 'F', 0x02, 0x01 },
                new byte[]{ (byte) 0xfe, (byte) 0xed, (byte) 0xfa, (byte) 0xce, 0x00, 0x00 },
                "powershell.exe -NoProfile -ExecutionPolicy Bypass -EncodedCommand SQBFAFgA"
                        .getBytes(StandardCharsets.ISO_8859_1)
        };
        String[] names = new String[]{ "setup.exe", "libraries/lib.bin", "app.dat", "install.ps1" };
        for (int i = 0; i < payloads.length; i++) {
            byte[] archive = zip(ZipEntry.DEFLATED, new ZipFileEntry(names[i], payloads[i]));
            Transaction tx = transactionBytes("https://example.com/download", "application/zip",
                    "attachment; filename=\"download.zip\"", archive, 200, null);
            assertFalse(processor.process(tx), "should block entry " + names[i]);
            verify(tx).block();
        }

        byte[] entryPayload = "entry-only-malware-signature".getBytes(StandardCharsets.ISO_8859_1);
        byte[] archive = zip(ZipEntry.DEFLATED, new ZipFileEntry("payload.bin", entryPayload));
        when(scanner.scan(any())).thenAnswer(invocation -> {
            byte[] scanned = invocation.getArgument(0);
            return Arrays.equals(scanned, entryPayload)
                    ? HttpsShieldMalwareScanner.ScanResult.INFECTED
                    : HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE;
        });
        Transaction clamAv = transactionBytes("https://example.com/download", "application/zip",
                "attachment; filename=\"download.zip\"", archive, 200, null);
        assertFalse(processor.process(clamAv));
        verify(clamAv).block();
    }

    @Test
    public void standardAllowsHarmlessZipAndDocumentArchiveWithEicarXml() throws Exception {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);

        byte[] harmless = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("readme.txt", "Hello world".getBytes(StandardCharsets.ISO_8859_1)),
                new ZipFileEntry("docs/report.pdf", "%PDF-1.7 harmless".getBytes(StandardCharsets.ISO_8859_1)),
                new ZipFileEntry("image.png", new byte[]{ (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a }));
        Transaction harmlessTx = transactionBytes("https://example.com/documents.zip", "application/zip",
                "attachment; filename=\"documents.zip\"", harmless, 200, null);
        assertTrue(processor.process(harmlessTx));
        verify(harmlessTx, never()).block();

        // OOXML files are ZIP containers, but their XML parts are not archive test payloads.
        byte[] docx = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("[Content_Types].xml",
                        "<Types><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>"
                                .getBytes(StandardCharsets.ISO_8859_1)),
                new ZipFileEntry("word/document.xml",
                        ("<w:document><w:body><w:t>" + EICAR + "</w:t></w:body></w:document>")
                                .getBytes(StandardCharsets.ISO_8859_1)));
        assertFalse(rawContainsEicar(docx));
        Transaction docxTx = transactionBytes("https://example.com/report.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "attachment; filename=\"report.docx\"", docx, 200, null);
        assertTrue(processor.process(docxTx));
        verify(docxTx, never()).block();

        // A document archive nested inside a normal ZIP is also left opaque.
        byte[] zipWithDocx = zip(ZipEntry.DEFLATED, new ZipFileEntry("report.docx", docx));
        assertFalse(rawContainsEicar(zipWithDocx));
        Transaction nestedDocxTx = transactionBytes("https://example.com/documents.zip", "application/zip",
                "attachment; filename=\"documents.zip\"", zipWithDocx, 200, null);
        assertTrue(processor.process(nestedDocxTx));
        verify(nestedDocxTx, never()).block();
    }

    @Test
    public void strictAllowsHarmlessZipButBlocksEncryptedUnsupportedAndCorruptArchivesWhileStandardContinues() throws Exception {
        byte[] baseZip = zip(ZipEntry.STORED,
                new ZipFileEntry("readme.txt", "harmless".getBytes(StandardCharsets.ISO_8859_1)));
        byte[] encrypted = markZipEncrypted(baseZip);
        byte[] unsupported = setZipCompressionMethod(baseZip, 12);
        byte[] truncatedCentralDirectory = Arrays.copyOf(baseZip, baseZip.length / 2);
        byte[] truncatedLocalHeader = Arrays.copyOf(baseZip, 20);
        byte[] notZip = "this is not a zip archive".getBytes(StandardCharsets.ISO_8859_1);
        byte[] emptyZip = zip(ZipEntry.DEFLATED);

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction harmlessStrict = transactionBytes("https://example.com/file.zip", "application/zip",
                "attachment; filename=\"file.zip\"", harmlessZip(), 200, null);
        assertTrue(processor.process(harmlessStrict));
        verify(harmlessStrict, never()).block();

        Transaction emptyStrict = transactionBytes("https://example.com/file.zip", "application/zip",
                "attachment; filename=\"file.zip\"", emptyZip, 200, null);
        assertTrue(processor.process(emptyStrict));
        verify(emptyStrict, never()).block();

        Object[][] variants = new Object[][]{
                { "encrypted", "https://example.com/file.zip", "application/zip",
                        "attachment; filename=\"file.zip\"", encrypted },
                { "unsupported compression", "https://example.com/download", "application/x-zip-compressed",
                        null, unsupported },
                { "truncated central directory", "https://example.com/file.zip", "application/octet-stream",
                        "attachment; filename=\"file.zip\"", truncatedCentralDirectory },
                { "truncated local header", "https://example.com/file.zip", "application/octet-stream",
                        "attachment; filename=\"file.zip\"", truncatedLocalHeader },
                { "no magic, .zip extension", "https://example.com/download", "application/octet-stream",
                        "attachment; filename=\"broken.zip\"", notZip },
                { "no magic, zip content type", "https://example.com/download", "application/x-zip-compressed",
                        null, notZip }
        };
        for (Object[] variant : variants) {
            String name = (String) variant[0];
            String url = (String) variant[1];
            String type = (String) variant[2];
            String disposition = (String) variant[3];
            byte[] bytes = (byte[]) variant[4];

            when(featureService.getHttpsShieldDownloadProtectionMode())
                    .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
            Transaction standardTx = transactionBytes(url, type, disposition, bytes, 200, null);
            assertTrue(processor.process(standardTx), "STANDARD should fail open for " + name);
            verify(standardTx, never()).block();

            when(featureService.getHttpsShieldDownloadProtectionMode())
                    .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
            Transaction strictTx = transactionBytes(url, type, disposition, bytes, 200, null);
            assertFalse(processor.process(strictTx), "STRICT should block " + name);
            verify(strictTx).block();
        }
    }

    @Test
    public void strictBlocksDangerousAndDoubleExtensionsInsideZipWhileStandardOnlyBlocksDoubleExtensions() throws Exception {
        byte[] setupExe = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("setup.exe", "harmless".getBytes(StandardCharsets.ISO_8859_1)));
        byte[] doubleExtension = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("invoice.pdf.exe", "harmless".getBytes(StandardCharsets.ISO_8859_1)));

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction standardExe = transactionBytes("https://example.com/tools.zip", "application/zip",
                "attachment; filename=\"tools.zip\"", setupExe, 200, null);
        assertTrue(processor.process(standardExe));
        verify(standardExe, never()).block();

        Transaction standardDouble = transactionBytes("https://example.com/tools.zip", "application/zip",
                "attachment; filename=\"tools.zip\"", doubleExtension, 200, null);
        assertFalse(processor.process(standardDouble));
        verify(standardDouble).block();

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction strictExe = transactionBytes("https://example.com/tools.zip", "application/zip",
                "attachment; filename=\"tools.zip\"", setupExe, 200, null);
        assertFalse(processor.process(strictExe));
        verify(strictExe).block();

        Transaction strictDouble = transactionBytes("https://example.com/tools.zip", "application/zip",
                "attachment; filename=\"tools.zip\"", doubleExtension, 200, null);
        assertFalse(processor.process(strictDouble));
        verify(strictDouble).block();
    }

    @Test
    public void clamAvEntryScansAreBoundedPerArchive() throws Exception {
        ZipFileEntry[] entries = new ZipFileEntry[40];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = new ZipFileEntry("file-" + i + ".txt",
                    "harmless".getBytes(StandardCharsets.ISO_8859_1));
        }
        byte[] archive = zip(ZipEntry.DEFLATED, entries);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction tx = transactionBytes("https://example.com/files.zip", "application/zip",
                "attachment; filename=\"files.zip\"", archive, 200, null);

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
        // One raw archive scan plus at most 32 entry scans.
        verify(scanner, times(1 + HttpsShieldArchiveScanner.MAX_CLAMAV_ENTRY_SCANS)).scan(any());
    }

    @Test
    public void archiveLimitsPreventZipBombsAndRespectRecursionDepth() throws Exception {
        byte[] eicarBytes = EICAR.getBytes(StandardCharsets.ISO_8859_1);
        int tinyLimit = 4096;
        HttpsShieldDownloadProtectionResponseProcessor tinyProcessor = processorWithLimit(tinyLimit);

        // A single entry exceeding the scan limit and a highly compressed payload.
        byte[] bigEntry = zip(ZipEntry.DEFLATED, new ZipFileEntry("big.txt", new byte[100_000]));
        assertTrue(bigEntry.length < tinyLimit);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction bigStandard = transactionBytes("https://example.com/big.zip", "application/zip",
                "attachment; filename=\"big.zip\"", bigEntry, 200, null);
        assertTrue(tinyProcessor.process(bigStandard));
        verify(bigStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction bigStrict = transactionBytes("https://example.com/big.zip", "application/zip",
                "attachment; filename=\"big.zip\"", bigEntry, 200, null);
        assertFalse(tinyProcessor.process(bigStrict));
        verify(bigStrict).block();

        // Total decompressed budget across all entries of one archive.
        byte[] twoEntries = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("a.txt", new byte[3000]),
                new ZipFileEntry("b.txt", new byte[3000]));
        assertTrue(twoEntries.length < tinyLimit);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction totalStandard = transactionBytes("https://example.com/total.zip", "application/zip",
                "attachment; filename=\"total.zip\"", twoEntries, 200, null);
        assertTrue(tinyProcessor.process(totalStandard));
        verify(totalStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction totalStrict = transactionBytes("https://example.com/total.zip", "application/zip",
                "attachment; filename=\"total.zip\"", twoEntries, 200, null);
        assertFalse(tinyProcessor.process(totalStrict));
        verify(totalStrict).block();

        // High compression ratio in a small archive: streaming limit stops decompression.
        byte[] ratioBomb = zip(ZipEntry.DEFLATED, new ZipFileEntry("zeros.bin", new byte[1024 * 1024]));
        assertTrue(ratioBomb.length < 64 * 1024);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction ratioStandard = transactionBytes("https://example.com/zeros.zip", "application/zip",
                "attachment; filename=\"zeros.zip\"", ratioBomb, 200, null);
        assertTrue(processor.process(ratioStandard));
        verify(ratioStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction ratioStrict = transactionBytes("https://example.com/zeros.zip", "application/zip",
                "attachment; filename=\"zeros.zip\"", ratioBomb, 200, null);
        assertFalse(processor.process(ratioStrict));
        verify(ratioStrict).block();

        // Entry count limit (more than 512 entries).
        ZipFileEntry[] manyEntries = new ZipFileEntry[513];
        for (int i = 0; i < manyEntries.length; i++) {
            manyEntries[i] = new ZipFileEntry("file-" + i + ".txt", new byte[]{ 'x' });
        }
        byte[] manyEntryZip = zip(ZipEntry.DEFLATED, manyEntries);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction manyStandard = transactionBytes("https://example.com/many.zip", "application/zip",
                "attachment; filename=\"many.zip\"", manyEntryZip, 200, null);
        assertTrue(processor.process(manyStandard));
        verify(manyStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction manyStrict = transactionBytes("https://example.com/many.zip", "application/zip",
                "attachment; filename=\"many.zip\"", manyEntryZip, 200, null);
        assertFalse(processor.process(manyStrict));
        verify(manyStrict).block();

        // Nesting depth: 3 archive layers still reach the EICAR entry; a 4th layer hits the limit.
        byte[] innerEicar = zip(ZipEntry.DEFLATED, new ZipFileEntry("eicar.com", eicarBytes));
        byte[] middleEicar = zip(ZipEntry.DEFLATED, new ZipFileEntry("inner.zip", innerEicar));
        byte[] depthThreeEicar = zip(ZipEntry.DEFLATED, new ZipFileEntry("inner.zip", middleEicar));
        assertFalse(rawContainsEicar(depthThreeEicar));
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction deepMalware = transactionBytes("https://example.com/deep.zip", "application/zip",
                "attachment; filename=\"deep.zip\"", depthThreeEicar, 200, null);
        assertFalse(processor.process(deepMalware));
        verify(deepMalware).block();

        byte[] leaf = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("leaf.txt", "hello".getBytes(StandardCharsets.ISO_8859_1)));
        byte[] level1 = zip(ZipEntry.DEFLATED, new ZipFileEntry("inner.zip", leaf));
        byte[] level2 = zip(ZipEntry.DEFLATED, new ZipFileEntry("inner.zip", level1));
        byte[] level3 = zip(ZipEntry.DEFLATED, new ZipFileEntry("inner.zip", level2));
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction tooDeepStandard = transactionBytes("https://example.com/deep.zip", "application/zip",
                "attachment; filename=\"deep.zip\"", level3, 200, null);
        assertTrue(processor.process(tooDeepStandard));
        verify(tooDeepStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction tooDeepStrict = transactionBytes("https://example.com/deep.zip", "application/zip",
                "attachment; filename=\"deep.zip\"", level3, 200, null);
        assertFalse(processor.process(tooDeepStrict));
        verify(tooDeepStrict).block();
    }

    @Test
    public void renderedHtmlPageWithZipFilenameMentioningEicarStaysAllowedWhileHtmlAttachmentIsBlocked() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        String html = "<html><body><p>" + EICAR + "</p>"
                + "<a href=\"/eicar_com.zip\">Download EICAR test archive</a></body></html>";

        Transaction rendered = transaction("https://www.eicar.org/eicar_com.zip", "text/html; charset=UTF-8",
                null, html, 200, "document");
        assertTrue(processor.process(rendered));
        verify(rendered, never()).block();

        Transaction attachment = transaction("https://www.eicar.org/eicar_com.zip", "text/html; charset=UTF-8",
                "attachment; filename=\"eicar_com.zip\"", html, 200, "document");
        assertFalse(processor.process(attachment));
        verify(attachment).block();
    }

    @Test
    public void virusTotalInfectedBlocksDownloadCandidateWithReason() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        Logger logger = (Logger) LogManager.getLogger(HttpsShieldDownloadProtectionResponseProcessor.class);
        Configuration configuration = logger.getContext().getConfiguration();
        LoggerConfig loggerConfig = configuration.getLoggerConfig(logger.getName());
        Level previousLevel = loggerConfig.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        loggerConfig.addAppender(appender, Level.DEBUG, null);
        loggerConfig.setLevel(Level.DEBUG);
        logger.getContext().updateLoggers();

        Transaction tx;
        try {
            tx = transaction("https://example.com/files/report.pdf", "application/pdf",
                    "attachment; filename=\"report.pdf\"", "harmless pdf content", 200, null);
            assertFalse(vtProcessor.process(tx));
            verify(tx).block();
        } finally {
            loggerConfig.removeAppender(appender.getName());
            appender.stop();
            loggerConfig.setLevel(previousLevel);
            logger.getContext().updateLoggers();
        }
        verify(virusTotal, times(1)).scan(any());
        verify(scanner, times(1)).scan(any());
        assertTrue(appender.getMessages().stream().anyMatch(message -> message.contains("(VirusTotal)")));
    }

    @Test
    public void virusTotalUnavailableOrCleanLeavesHarmlessDownloadUntouched() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        Transaction unavailable = transaction("https://example.com/file.txt", "application/octet-stream",
                "attachment; filename=\"file.txt\"", "harmless", 200, null);
        assertTrue(vtProcessor.process(unavailable));
        verify(unavailable, never()).block();

        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.CLEAN);
        Transaction clean = transaction("https://example.com/file.txt", "application/octet-stream",
                "attachment; filename=\"file.txt\"", "harmless", 200, null);
        assertTrue(vtProcessor.process(clean));
        verify(clean, never()).block();
    }

    @Test
    public void virusTotalIsNotCalledForRenderedHtmlPage() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        Transaction rendered = transaction("https://example.com/page.html", "text/html; charset=UTF-8",
                null, "<html><body><h1>Hello</h1><p>Harmless page</p></body></html>", 200, "document");
        assertTrue(vtProcessor.process(rendered));
        verify(rendered, never()).block();
        verify(virusTotal, never()).scan(any());
    }

    @Test
    public void virusTotalIsNotCalledWhenModeOffOrRequestExcluded() {
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.OFF);
        Transaction off = transaction("https://example.com/file.bin", "application/octet-stream",
                "attachment; filename=\"file.bin\"", "harmless", 200, null);
        assertTrue(vtProcessor.process(off));
        verify(off, never()).block();

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        PageContext pageContext = mock(PageContext.class);
        when(pageContext.getWhiteListConfig()).thenReturn(new WhiteListConfig(true, false));
        Transaction whitelisted = transaction("https://example.com/file.bin", "application/octet-stream",
                "attachment; filename=\"file.bin\"", "harmless", 200, "document");
        when(whitelisted.getPageContext()).thenReturn(pageContext);
        assertTrue(vtProcessor.process(whitelisted));
        verify(whitelisted, never()).block();

        Transaction preview = transaction("https://example.com/file.bin", "application/octet-stream",
                "attachment; filename=\"file.bin\"", "harmless", 200, "document");
        when(preview.isPreview()).thenReturn(true);
        assertTrue(vtProcessor.process(preview));
        verify(preview, never()).block();

        verify(virusTotal, never()).scan(any());
    }

    @Test
    public void virusTotalIsNotCalledForAlreadyLocallyBlockedDownloads() throws Exception {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        Transaction eicar = transaction("https://example.com/download", "application/octet-stream",
                "attachment; filename=\"eicar.com\"", EICAR, 200, null);
        assertFalse(vtProcessor.process(eicar));
        verify(eicar).block();

        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        Transaction clamAv = transaction("https://example.com/download", "application/octet-stream",
                "attachment; filename=\"file.bin\"", "clamav infected payload", 200, null);
        assertFalse(vtProcessor.process(clamAv));
        verify(clamAv).block();

        byte[] eicarZip = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("eicar.com", EICAR.getBytes(StandardCharsets.ISO_8859_1)));
        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        Transaction zipEicar = transactionBytes("https://example.com/download", "application/zip",
                "attachment; filename=\"eicar.zip\"", eicarZip, 200, null);
        assertFalse(vtProcessor.process(zipEicar));
        verify(zipEicar).block();

        verify(virusTotal, never()).scan(any());
    }

    @Test
    public void virusTotalRunsAfterCleanClamAvAndZipScan() throws Exception {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        byte[] archive = zip(ZipEntry.DEFLATED,
                new ZipFileEntry("readme.txt", "harmless".getBytes(StandardCharsets.ISO_8859_1)));
        Transaction zip = transactionBytes("https://example.com/download", "application/zip",
                "attachment; filename=\"download.zip\"", archive, 200, null);
        assertFalse(vtProcessor.process(zip));
        verify(zip).block();
        verify(virusTotal, times(1)).scan(argThat((byte[] scanned) -> Arrays.equals(scanned, archive)));
    }

    @Test
    public void virusTotalIsNotCalledForOversizedUnbufferableContent() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        HttpsShieldMalwareScanner virusTotal = mock(HttpsShieldMalwareScanner.class);
        when(virusTotal.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.INFECTED);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(virusTotal, 16);

        Transaction tx = transaction("https://example.com/download", "application/octet-stream",
                "attachment; filename=\"large.bin\"", "harmless content beyond scan limit", 200, null);
        assertTrue(vtProcessor.process(tx));
        verify(tx, never()).block();
        verify(virusTotal, never()).scan(any());
    }

    @Test
    public void virusTotalApiKeyIsNotLoggedByProcessor() {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        String secretKey = "processor-vt-secret-key";
        HttpsShieldVirusTotalScanner.HttpTransport transport = (URI uri, String key, Duration timeout) ->
                new HttpsShieldVirusTotalScanner.HttpResult(200,
                        "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":1}}}}");
        HttpsShieldVirusTotalScanner vtScanner = new HttpsShieldVirusTotalScanner(secretKey,
                "https://vt.example.test/api/v3/files/", Duration.ofSeconds(3), 10, Clock.systemUTC(), transport);
        HttpsShieldDownloadProtectionResponseProcessor vtProcessor = processorWithVirusTotal(vtScanner,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);

        Logger logger = (Logger) LogManager.getLogger(HttpsShieldDownloadProtectionResponseProcessor.class);
        Configuration configuration = logger.getContext().getConfiguration();
        LoggerConfig loggerConfig = configuration.getLoggerConfig(logger.getName());
        Level previousLevel = loggerConfig.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        loggerConfig.addAppender(appender, Level.DEBUG, null);
        loggerConfig.setLevel(Level.DEBUG);
        logger.getContext().updateLoggers();

        Transaction tx;
        try {
            tx = transaction("https://example.com/download", "application/octet-stream",
                    "attachment; filename=\"file.bin\"", "vt infected content", 200, null);
            assertFalse(vtProcessor.process(tx));
            verify(tx).block();
        } finally {
            loggerConfig.removeAppender(appender.getName());
            appender.stop();
            loggerConfig.setLevel(previousLevel);
            logger.getContext().updateLoggers();
        }
        assertFalse(appender.getMessages().isEmpty());
        assertTrue(appender.getMessages().stream().anyMatch(message -> message.contains("(VirusTotal)")));
        for (String message : appender.getMessages()) {
            assertFalse(message.contains(secretKey));
        }
    }

    private HttpsShieldDownloadProtectionResponseProcessor processorWithLimit(int maxScanBytes) {
        return new HttpsShieldDownloadProtectionResponseProcessor(featureService, baseURLs, scanner, maxScanBytes);
    }

    private HttpsShieldDownloadProtectionResponseProcessor processorWithVirusTotal(
            HttpsShieldMalwareScanner virusTotal, int maxScanBytes) {
        return new HttpsShieldDownloadProtectionResponseProcessor(featureService, baseURLs, scanner,
                virusTotal, maxScanBytes);
    }

    private static class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new ArrayList<>();

        private CapturingAppender() {
            super("capturing", null, PatternLayout.newBuilder().withPattern("%m").build(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLoggerName().equals(HttpsShieldDownloadProtectionResponseProcessor.class.getName())) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }

        private List<String> getMessages() {
            return messages;
        }
    }

    private static byte[] harmlessZip() throws IOException {
        return zip(ZipEntry.DEFLATED,
                new ZipFileEntry("readme.txt", "harmless".getBytes(StandardCharsets.ISO_8859_1)));
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = HttpsShieldDownloadProtectionResponseProcessorTest.class
                .getResourceAsStream("/test-data/https-shield/" + name)) {
            assertNotNull(in, "missing test resource " + name);
            return in.readAllBytes();
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static boolean rawContainsEicar(byte[] archive) {
        return new String(archive, StandardCharsets.ISO_8859_1).toLowerCase(java.util.Locale.ROOT)
                .contains("eicar-standard-antivirus-test-file");
    }

    private static byte[] markZipEncrypted(byte[] zipBytes) {
        byte[] copy = zipBytes.clone();
        copy[6] = (byte) (copy[6] | 0x01);
        int central = indexOf(copy, new byte[]{ 'P', 'K', 0x01, 0x02 });
        assertTrue(central >= 0);
        copy[central + 8] = (byte) (copy[central + 8] | 0x01);
        return copy;
    }

    private static byte[] setZipCompressionMethod(byte[] zipBytes, int method) {
        byte[] copy = zipBytes.clone();
        copy[8] = (byte) (method & 0xff);
        copy[9] = (byte) ((method >>> 8) & 0xff);
        int central = indexOf(copy, new byte[]{ 'P', 'K', 0x01, 0x02 });
        assertTrue(central >= 0);
        copy[central + 10] = (byte) (method & 0xff);
        copy[central + 11] = (byte) ((method >>> 8) & 0xff);
        return copy;
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private record ZipFileEntry(String name, byte[] data) {
    }

    private static byte[] zip(int method, ZipFileEntry... entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (ZipFileEntry file : entries) {
                ZipEntry entry = new ZipEntry(file.name());
                if (method == ZipEntry.STORED) {
                    CRC32 crc = new CRC32();
                    crc.update(file.data());
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(file.data().length);
                    entry.setCompressedSize(file.data().length);
                    entry.setCrc(crc.getValue());
                } else {
                    entry.setMethod(ZipEntry.DEFLATED);
                }
                zip.putNextEntry(entry);
                zip.write(file.data());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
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
