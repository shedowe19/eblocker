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
 * distributed under the License is distributed on an "AS IS" BASIS,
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
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.EICAR;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.EXECUTABLE_MAGIC;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.bzip2;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.bytes;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.concat;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.eicar;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.entry;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.gzip;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.gzipConcat;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.markZipEncrypted;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.rawContainsEicar;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.resource;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.sevenZ;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.tar;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.truncate;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.xz;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.zip;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.zipWithDuplicateNames;
import static org.eblocker.server.icap.transaction.processor.HttpsShieldArchiveTestSupport.zipWithOverlappingEntries;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldArchiveDownloadProtectionTest {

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
    public void standardBlocksHiddenEicarInAllNewArchiveFormatsAndNestedCombinations() throws Exception {
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        byte[] innerZip = zip(true, entry("eicar.com", eicar()));
        byte[] compressedTar = tar(entry("eicar.com", eicar()));
        byte[] rar4 = resource("rar4-nested-zip.rar");
        byte[] rar5 = resource("rar5-nested-zip.rar");

        Object[][] variants = new Object[][]{
                { "zip", "https://example.com/file.zip", "application/zip", "file.zip",
                        zip(true, entry("inner.zip", innerZip)) },
                { "rar4 nested zip", "https://example.com/file.rar", "application/x-rar-compressed", "file.rar",
                        rar4 },
                { "rar5 nested zip", "https://example.com/file.rar", "application/vnd.rar", "file.rar", rar5 },
                { "nested zip in rar in gzip", "https://example.com/file.rar.gz", "application/gzip", "file.rar.gz",
                        gzip(rar5, "nested.rar") },
                { "7z nested zip", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        sevenZ(entry("inner.zip", innerZip)) },
                { "7z nested tar.gz", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        sevenZ(entry("payload.tar.gz", gzip(compressedTar, "payload.tar"))) },
                { "tar.gz", "https://example.com/file.tar.gz", "application/gzip", "file.tar.gz",
                        gzip(compressedTar, "payload.tar") },
                { "tar.bz2", "https://example.com/file.tar.bz2", "application/x-bzip2", "file.tar.bz2",
                        bzip2(compressedTar) },
                { "tar.xz", "https://example.com/file.tar.xz", "application/x-xz", "file.tar.xz",
                        xz(compressedTar) },
                { "gzip", "https://example.com/eicar.gz", "application/gzip", "eicar.gz",
                        gzip(eicar(), "eicar.com") },
                { "multi-member gzip", "https://example.com/multi.gz", "application/gzip", "multi.gz",
                        gzipConcat(gzip(bytes("harmless"), "hello.txt"), gzip(eicar(), "eicar.com")) },
                { "nested gzip", "https://example.com/nested.gz", "application/gzip", "nested.gz",
                        gzip(gzip(eicar(), "eicar.com"), "eicar.com.gz") },
                { "bzip2", "https://example.com/eicar.bz2", "application/x-bzip2", "eicar.bz2",
                        bzip2(eicar()) },
                { "zip containing nested zip/tar.gz", "https://example.com/download", "application/octet-stream",
                        "download.bin", zip(true, entry("archive.tar.gz", gzip(compressedTar, "payload.tar"))) },
        };
        for (Object[] variant : variants) {
            String name = (String) variant[0];
            String url = (String) variant[1];
            String contentType = (String) variant[2];
            String filename = (String) variant[3];
            byte[] archive = (byte[]) variant[4];
            assertFalse(rawContainsEicar(archive), "fixture must hide EICAR behind compression: " + name);
            Transaction tx = transactionBytes(url, contentType,
                    "attachment; filename=\"" + filename + "\"", archive, 200, null);
            assertFalse(processor.process(tx), "STANDARD should block " + name);
            verify(tx).block();
        }
    }

    @Test
    public void standardAndStrictAllowHarmlessDownloadsOfAllFormats() throws Exception {
        byte[] plainTar = tar(entry("readme.txt", "hello"));
        Object[][] variants = new Object[][]{
                { "zip", "https://example.com/file.zip", "application/zip", "file.zip",
                        zip(true, entry("readme.txt", "hello")) },
                { "rar4", "https://example.com/file.rar", "application/x-rar-compressed", "file.rar",
                        resource("rar4-harmless.rar") },
                { "rar5", "https://example.com/file.rar", "application/vnd.rar", "file.rar",
                        resource("rar5-harmless.rar") },
                { "7z", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        sevenZ(entry("readme.txt", "hello")) },
                { "tar", "https://example.com/file.tar", "application/x-tar", "file.tar", plainTar },
                { "tar.gz", "https://example.com/file.tar.gz", "application/gzip", "file.tar.gz",
                        gzip(plainTar, "payload.tar") },
                { "tar.bz2", "https://example.com/file.tar.bz2", "application/x-bzip2", "file.tar.bz2",
                        bzip2(plainTar) },
                { "tar.xz", "https://example.com/file.tar.xz", "application/x-xz", "file.tar.xz",
                        xz(plainTar) },
                { "gzip", "https://example.com/file.txt.gz", "application/gzip", "file.txt.gz",
                        gzip(bytes("hello"), "hello.txt") },
                { "bzip2", "https://example.com/file.txt.bz2", "application/x-bzip2", "file.txt.bz2",
                        bzip2(bytes("hello")) },
                { "xz", "https://example.com/file.txt.xz", "application/x-xz", "file.txt.xz",
                        xz(bytes("hello")) },
        };
        for (HttpsShieldDownloadProtectionMode mode : new HttpsShieldDownloadProtectionMode[]{
                HttpsShieldDownloadProtectionMode.STANDARD, HttpsShieldDownloadProtectionMode.STRICT}) {
            when(featureService.getHttpsShieldDownloadProtectionMode()).thenReturn(mode);
            for (Object[] variant : variants) {
                String name = (String) variant[0];
                Transaction tx = transactionBytes((String) variant[1], (String) variant[2],
                        "attachment; filename=\"" + variant[3] + "\"", (byte[]) variant[4], 200, null);
                assertTrue(processor.process(tx), mode + " should allow harmless " + name);
                verify(tx, never()).block();
            }
        }
    }

    @Test
    public void documentContainersAreDeepScannedWithoutBlockingNormalDocuments() throws Exception {
        byte[] docx = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>Hello</w:t>"));
        byte[] docxWithEicarText = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>" + EICAR + "</w:t>"));
        byte[] docmBenignMacro = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>Hello</w:t>"),
                entry("word/vbaProject.bin", bytes("harmless macro binary")));
        byte[] odt = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.text"),
                entry("content.xml", "<text:p>Hello</text:p>"));
        byte[] ods = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.spreadsheet"),
                entry("content.xml", "<table:table/>"));
        byte[] odp = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.presentation"),
                entry("content.xml", "<draw:page/>"));
        byte[] epub = zip(false,
                entry("mimetype", "application/epub+zip"),
                entry("META-INF/container.xml", "<container/>"),
                entry("OEBPS/content.xhtml", "<html><body>Hello</body></html>"));
        Object[][] allowed = new Object[][]{
                { "docx", "https://example.com/report.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "report.docx", docx },
                { "docx eicar text", "https://example.com/report.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "report.docx", docxWithEicarText },
                { "docm benign macro", "https://example.com/report.docm",
                        "application/vnd.ms-word.document.macroEnabled.12", "report.docm", docmBenignMacro },
                { "odt", "https://example.com/report.odt", "application/vnd.oasis.opendocument.text",
                        "report.odt", odt },
                { "ods", "https://example.com/report.ods", "application/vnd.oasis.opendocument.spreadsheet",
                        "report.ods", ods },
                { "odp", "https://example.com/report.odp", "application/vnd.oasis.opendocument.presentation",
                        "report.odp", odp },
                { "epub", "https://example.com/book.epub", "application/epub+zip", "book.epub", epub },
                // Legacy binary Office and flat ODF XML are not ZIP containers and stay untouched.
                { "legacy xls", "https://example.com/legacy.xls", "application/vnd.ms-excel", "legacy.xls",
                        bytes("legacy binary xls body") },
                { "flat ODF XML", "https://example.com/flat.fodt",
                        "application/vnd.oasis.opendocument.text-flat-xml", "flat.fodt",
                        bytes("<?xml version=\"1.0\"?><office:document/>") },
        };
        for (HttpsShieldDownloadProtectionMode mode : new HttpsShieldDownloadProtectionMode[]{
                HttpsShieldDownloadProtectionMode.STANDARD, HttpsShieldDownloadProtectionMode.STRICT}) {
            when(featureService.getHttpsShieldDownloadProtectionMode()).thenReturn(mode);
            for (Object[] variant : allowed) {
                Transaction tx = transactionBytes((String) variant[1], (String) variant[2],
                        "attachment; filename=\"" + variant[3] + "\"", (byte[]) variant[4], 200, null);
                assertTrue(processor.process(tx), mode + " should allow " + variant[0]);
                verify(tx, never()).block();
            }
        }

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        byte[] innerZip = zip(true, entry("eicar.com", eicar()));
        Object[][] blocked = new Object[][]{
                { "docx macro", "https://example.com/report.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "report.docx",
                        zip(true, entry("[Content_Types].xml", "<Types/>"),
                                entry("word/document.xml", "<w:t>Hello</w:t>"),
                                entry("word/vbaProject.bin", eicar())) },
                { "xlsx macro", "https://example.com/report.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "report.xlsx",
                        zip(true, entry("xl/workbook.xml", "<x/>"), entry("xl/vbaProject.bin", eicar())) },
                { "pptx macro", "https://example.com/report.pptx",
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation", "report.pptx",
                        zip(true, entry("ppt/presentation.xml", "<x/>"), entry("ppt/vbaProject.bin", eicar())) },
                { "docx embedded executable", "https://example.com/report.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "report.docx",
                        zip(true, entry("word/document.xml", "<x/>"),
                                entry("word/embeddings/oleObject1.bin", concat(EXECUTABLE_MAGIC, bytes("body")))) },
                { "docx embedded nested zip", "https://example.com/report.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "report.docx",
                        zip(true, entry("word/document.xml", "<x/>"),
                                entry("word/embeddings/package.bin", innerZip)) },
                { "odt content text", "https://example.com/report.odt", "application/vnd.oasis.opendocument.text",
                        "report.odt", zip(true, entry("content.xml", "<text:p>" + EICAR + "</text:p>")) },
                { "odt macro code", "https://example.com/report.odt", "application/vnd.oasis.opendocument.text",
                        "report.odt",
                        zip(true, entry("content.xml", "<x/>"),
                                entry("Basic/Standard/Module1.xml", "<script>" + EICAR + "</script>")) },
                { "odt embedded binary", "https://example.com/report.odt",
                        "application/vnd.oasis.opendocument.text", "report.odt",
                        zip(true, entry("content.xml", "<x/>"), entry("Pictures/evil.bin", eicar())) },
                { "ods embedded binary", "https://example.com/report.ods",
                        "application/vnd.oasis.opendocument.spreadsheet", "report.ods",
                        zip(true, entry("content.xml", "<x/>"), entry("Object 1", eicar())) },
                { "odp embedded binary", "https://example.com/report.odp",
                        "application/vnd.oasis.opendocument.presentation", "report.odp",
                        zip(true, entry("content.xml", "<x/>"), entry("Pictures/evil.bin", eicar())) },
                { "epub content xhtml", "https://example.com/book.epub", "application/epub+zip", "book.epub",
                        zip(false, entry("mimetype", "application/epub+zip"),
                                entry("OEBPS/content.xhtml", "<html>" + EICAR + "</html>")) },
                { "epub nested zip", "https://example.com/book.epub", "application/epub+zip", "book.epub",
                        zip(false, entry("mimetype", "application/epub+zip"),
                                entry("OEBPS/embedded.zip", innerZip)) },
        };
        for (Object[] variant : blocked) {
            Transaction tx = transactionBytes((String) variant[1], (String) variant[2],
                    "attachment; filename=\"" + variant[3] + "\"", (byte[]) variant[4], 200, null);
            assertFalse(processor.process(tx), "STANDARD should block malicious content in " + variant[0]);
            verify(tx).block();
        }

        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        byte[] docxTraversal = zip(true, entry("word/document.xml", "<x/>"), entry("../evil.xml", "<x/>"));
        Transaction traversal = transactionBytes("https://example.com/report.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "attachment; filename=\"report.docx\"", docxTraversal, 200, null);
        assertFalse(processor.process(traversal));
        verify(traversal).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction traversalStandard = transactionBytes("https://example.com/report.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "attachment; filename=\"report.docx\"", docxTraversal, 200, null);
        assertTrue(processor.process(traversalStandard));
        verify(traversalStandard, never()).block();
    }

    @Test
    public void strictBlocksArchiveAnomaliesWhileStandardFailsOpen() throws Exception {
        byte[] tarTruncated = truncate(tar(entry("big.txt", new byte[1000])), 512 + 10);
        byte[] docxTraversal = zip(true, entry("word/document.xml", "<x/>"), entry("../evil.xml", "<x/>"));
        Object[][] anomalies = new Object[][]{
                { "encrypted zip", "https://example.com/file.zip", "application/zip", "file.zip",
                        markZipEncrypted(zip(true, entry("readme.txt", "hello"))) },
                { "encrypted rar4", "https://example.com/file.rar", "application/x-rar-compressed", "file.rar",
                        resource("rar4-encrypted.rar") },
                { "encrypted rar5", "https://example.com/file.rar", "application/vnd.rar", "file.rar",
                        resource("rar5-encrypted.rar") },
                { "encrypted 7z header", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        resource("sevenz-encrypted-header.7z") },
                { "encrypted 7z data", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        resource("sevenz-encrypted-data.7z") },
                { "corrupt zip", "https://example.com/file.zip", "application/zip", "file.zip",
                        truncate(zip(true, entry("readme.txt", "hello")), 20) },
                { "corrupt rar", "https://example.com/file.rar", "application/x-rar-compressed", "file.rar",
                        truncate(resource("rar4-harmless.rar"), 30) },
                { "corrupt 7z", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        truncate(sevenZ(entry("readme.txt", "hello")), 30) },
                { "truncated tar", "https://example.com/file.tar", "application/x-tar", "file.tar", tarTruncated },
                { "corrupt gzip", "https://example.com/file.gz", "application/gzip", "file.gz",
                        truncate(gzip(bytes("hello"), "hello.txt"), 12) },
                { "corrupt bzip2", "https://example.com/file.bz2", "application/x-bzip2", "file.bz2",
                        truncate(bzip2(bytes("hello world")), 12) },
                { "corrupt xz", "https://example.com/file.xz", "application/x-xz", "file.xz",
                        truncate(xz(bytes("hello world")), 12) },
                { "tar traversal", "https://example.com/file.tar", "application/x-tar", "file.tar",
                        tar(entry("../evil.txt", "harmless")) },
                { "7z traversal", "https://example.com/file.7z", "application/x-7z-compressed", "file.7z",
                        sevenZ(entry("../evil.txt", "harmless")) },
                { "zip duplicate entries", "https://example.com/file.zip", "application/zip", "file.zip",
                        zipWithDuplicateNames(entry("dup.txt", "one"), entry("dup.txt", "two")) },
                { "zip overlapping entries", "https://example.com/file.zip", "application/zip", "file.zip",
                        zipWithOverlappingEntries() },
                { "docx traversal", "https://example.com/report.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "report.docx",
                        docxTraversal },
                { "no archive magic with 7z content type", "https://example.com/download",
                        "application/x-7z-compressed", null, bytes("not a 7z archive") },
        };
        for (Object[] variant : anomalies) {
            String name = (String) variant[0];
            String url = (String) variant[1];
            String contentType = (String) variant[2];
            String disposition = variant[3] != null ? "attachment; filename=\"" + variant[3] + "\"" : null;
            byte[] archive = (byte[]) variant[4];

            when(featureService.getHttpsShieldDownloadProtectionMode())
                    .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
            Transaction standardTx = transactionBytes(url, contentType, disposition, archive, 200, null);
            assertTrue(processor.process(standardTx), "STANDARD should fail open for " + name);
            verify(standardTx, never()).block();

            when(featureService.getHttpsShieldDownloadProtectionMode())
                    .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
            Transaction strictTx = transactionBytes(url, contentType, disposition, archive, 200, null);
            assertFalse(processor.process(strictTx), "STRICT should block " + name);
            verify(strictTx).block();
        }
    }

    @Test
    public void archiveLimitsAndGzipOriginalNameFollowStandardAndStrictSemantics() throws Exception {
        int tinyLimit = 4096;
        HttpsShieldDownloadProtectionResponseProcessor tinyProcessor =
                new HttpsShieldDownloadProtectionResponseProcessor(featureService, baseURLs, scanner, tinyLimit);
        byte[] zeros = new byte[1024 * 1024];
        Object[][] bombs = new Object[][]{
                { "7z bomb", "https://example.com/bomb.7z", "application/x-7z-compressed", "bomb.7z",
                        sevenZ(entry("zeros.bin", zeros)) },
                { "gzip bomb", "https://example.com/bomb.gz", "application/gzip", "bomb.gz",
                        gzip(zeros, "zeros.bin") },
                { "bzip2 bomb", "https://example.com/bomb.bz2", "application/x-bzip2", "bomb.bz2",
                        bzip2(zeros) },
                { "xz bomb", "https://example.com/bomb.xz", "application/x-xz", "bomb.xz",
                        xz(zeros) },
                { "tar.gz bomb", "https://example.com/bomb.tar.gz", "application/gzip", "bomb.tar.gz",
                        gzip(tar(entry("zeros.bin", zeros)), "bomb.tar") },
        };
        for (Object[] variant : bombs) {
            String name = (String) variant[0];
            when(featureService.getHttpsShieldDownloadProtectionMode())
                    .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
            Transaction standardTx = transactionBytes((String) variant[1], (String) variant[2],
                    "attachment; filename=\"" + variant[3] + "\"", (byte[]) variant[4], 200, null);
            assertTrue(tinyProcessor.process(standardTx), "STANDARD should fail open for " + name);
            verify(standardTx, never()).block();

            when(featureService.getHttpsShieldDownloadProtectionMode())
                    .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
            Transaction strictTx = transactionBytes((String) variant[1], (String) variant[2],
                    "attachment; filename=\"" + variant[3] + "\"", (byte[]) variant[4], 200, null);
            assertFalse(tinyProcessor.process(strictTx), "STRICT should block " + name);
            verify(strictTx).block();
        }

        HttpsShieldArchiveTestSupport.Entry[] manyEntries =
                new HttpsShieldArchiveTestSupport.Entry[513];
        for (int i = 0; i < manyEntries.length; i++) {
            manyEntries[i] = entry("file-" + i + ".txt", bytes("x"));
        }
        byte[] manyEntryTar = tar(manyEntries);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction tarStandard = transactionBytes("https://example.com/many.tar", "application/x-tar",
                "attachment; filename=\"many.tar\"", manyEntryTar, 200, null);
        assertTrue(processor.process(tarStandard));
        verify(tarStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction tarStrict = transactionBytes("https://example.com/many.tar", "application/x-tar",
                "attachment; filename=\"many.tar\"", manyEntryTar, 200, null);
        assertFalse(processor.process(tarStrict));
        verify(tarStrict).block();

        // GZIP original filename participates in name policy although the payload is harmless.
        byte[] disguisedGzip = gzip(bytes("harmless"), "invoice.pdf.exe");
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction gzipDouble = transactionBytes("https://example.com/download.gz", "application/gzip",
                "attachment; filename=\"download.gz\"", disguisedGzip, 200, null);
        assertFalse(processor.process(gzipDouble));
        verify(gzipDouble).block();

        byte[] multiMemberDisguised = gzipConcat(gzip(bytes("first"), "hello.txt"),
                gzip(bytes("second"), "invoice.pdf.exe"));
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction gzipMultiDouble = transactionBytes("https://example.com/download.gz", "application/gzip",
                "attachment; filename=\"download.gz\"", multiMemberDisguised, 200, null);
        assertFalse(processor.process(gzipMultiDouble));
        verify(gzipMultiDouble).block();

        byte[] traversalGzip = gzip(bytes("harmless"), "../escape.txt");
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        Transaction gzipTraversalStandard = transactionBytes("https://example.com/download.gz",
                "application/gzip", "attachment; filename=\"download.gz\"", traversalGzip, 200, null);
        assertTrue(processor.process(gzipTraversalStandard));
        verify(gzipTraversalStandard, never()).block();
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Transaction gzipTraversalStrict = transactionBytes("https://example.com/download.gz",
                "application/gzip", "attachment; filename=\"download.gz\"", traversalGzip, 200, null);
        assertFalse(processor.process(gzipTraversalStrict));
        verify(gzipTraversalStrict).block();
    }

    private Transaction transactionBytes(String url, String contentType, String disposition, byte[] bytes,
                                         int status, String destination) {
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
        when(tx.getContent()).thenReturn(new StringBuilder(new String(bytes, StandardCharsets.ISO_8859_1)));
        when(tx.getSecFetchDest()).thenReturn(destination);
        return tx;
    }
}
