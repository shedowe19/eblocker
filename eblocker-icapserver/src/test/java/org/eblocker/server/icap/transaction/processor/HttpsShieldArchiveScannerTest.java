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

import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldArchiveScannerTest {

    private HttpsShieldMalwareScanner malwareScanner;
    private HttpsShieldArchiveScanner scanner;

    @BeforeEach
    public void setUp() {
        malwareScanner = mock(HttpsShieldMalwareScanner.class);
        when(malwareScanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        scanner = new HttpsShieldArchiveScanner(malwareScanner,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES);
    }

    private HttpsShieldArchiveScanner.Result standard(byte[] archive) {
        return scanner.scan(archive, true, HttpsShieldDownloadProtectionMode.STANDARD);
    }

    private HttpsShieldArchiveScanner.Result strict(byte[] archive) {
        return scanner.scan(archive, true, HttpsShieldDownloadProtectionMode.STRICT);
    }

    private HttpsShieldArchiveScanner.Result document(byte[] archive, boolean strict) {
        return scanner.scan(archive, true, strict
                ? HttpsShieldDownloadProtectionMode.STRICT
                : HttpsShieldDownloadProtectionMode.STANDARD, true);
    }

    private static void assertBlocked(byte[] archive, String expectedReason, HttpsShieldArchiveScanner scanner) {
        HttpsShieldArchiveScanner.Result result = scanner.scan(archive, true,
                HttpsShieldDownloadProtectionMode.STANDARD);
        assertTrue(result.isMalicious(), "expected malicious content, anomaly=" + result.getAnomalyReason());
        assertEquals(expectedReason, result.getMaliciousReason());
    }

    @Test
    public void detectsEicarInAllNewArchiveFormatsAndNestedCombinations() throws Exception {
        byte[] innerZip = zip(true, entry("eicar.com", eicar()));
        byte[] nestedZip = zip(true, entry("inner.zip", innerZip));
        byte[] compressedTar = tar(entry("eicar.com", eicar()));

        byte[][] archives = new byte[][]{
                nestedZip,
                resource("rar4-nested-zip.rar"),
                resource("rar5-nested-zip.rar"),
                gzip(resource("rar5-nested-zip.rar"), "nested.rar"),
                sevenZ(entry("inner.zip", innerZip)),
                sevenZ(entry("payload.tar.gz", gzip(compressedTar, "payload.tar"))),
                gzip(compressedTar, "payload.tar"),
                gzipConcat(gzip(tar(entry("readme.txt", bytes("hello"))), "payload.tar"),
                        gzip(eicar(), "eicar.com")),
                bzip2(compressedTar),
                xz(compressedTar),
                gzip(eicar(), "eicar.com"),
                gzipConcat(gzip(bytes("harmless"), "hello.txt"), gzip(eicar(), "eicar.com")),
                gzip(gzip(eicar(), "eicar.com"), "eicar.com.gz"),
                bzip2(eicar()),
                zip(true, entry("inner.zip", zip(true, entry("skipped", bytes("x")),
                        entry("eicar.com", eicar())))),
        };
        for (int i = 0; i < archives.length; i++) {
            assertFalse(rawContainsEicar(archives[i]), "fixture " + i + " ("
                    + HttpsShieldArchiveScanner.detectFormat(archives[i]) + ") must hide EICAR behind compression");
            assertBlocked(archives[i], "EICAR", scanner);
        }
        // Stored RAR fixtures (and tiny 7z/compressed streams that the encoder may store without
        // compression) contain the EICAR bytes in the entry payload; the scanner itself still
        // extracts and identifies them.
        for (String name : new String[]{ "rar4-eicar.rar", "rar5-eicar.rar" }) {
            byte[] rar = resource(name);
            assertTrue(rawContainsEicar(rar));
            assertBlocked(rar, "EICAR", scanner);
        }
        for (byte[] archive : new byte[][]{
                sevenZ(entry("eicar.com", eicar())),
                bzip2(eicar()),
                xz(eicar()),
                tar(entry("eicar.com", eicar()))
        }) {
            assertBlocked(archive, "EICAR", scanner);
        }
    }

    @Test
    public void harmlessArchivesOfAllFormatsScanClean() throws Exception {
        byte[] plainTar = tar(entry("docs/readme.txt", "hello"), entry("image.png", bytes("png")));
        byte[][] archives = new byte[][]{
                zip(true, entry("readme.txt", "hello")),
                resource("rar4-harmless.rar"),
                resource("rar5-harmless.rar"),
                sevenZ(entry("readme.txt", "hello"), entry("dir/file.bin", bytes("bin"))),
                plainTar,
                gzip(plainTar, "backup.tar"),
                bzip2(plainTar),
                xz(plainTar),
                gzip(bytes("hello"), "hello.txt"),
                bzip2(bytes("hello")),
                xz(bytes("hello")),
        };
        for (byte[] archive : archives) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertFalse(standard.isMalicious());
            assertNull(standard.getAnomalyReason());
            HttpsShieldArchiveScanner.Result strict = strict(archive);
            assertFalse(strict.isMalicious());
            assertNull(strict.getAnomalyReason());
        }
    }

    @Test
    public void detectsFormatMagicForAllSupportedContainers() throws Exception {
        byte[] plainTar = tar(entry("readme.txt", "hello"));
        assertEquals(HttpsShieldArchiveScanner.Format.ZIP, HttpsShieldArchiveScanner.detectFormat(zip(true,
                entry("readme.txt", "hello"))));
        assertEquals(HttpsShieldArchiveScanner.Format.RAR, HttpsShieldArchiveScanner.detectFormat(
                resource("rar4-harmless.rar")));
        assertEquals(HttpsShieldArchiveScanner.Format.RAR, HttpsShieldArchiveScanner.detectFormat(
                resource("rar5-harmless.rar")));
        assertEquals(HttpsShieldArchiveScanner.Format.SEVEN_Z, HttpsShieldArchiveScanner.detectFormat(
                sevenZ(entry("a.txt", "a"))));
        assertEquals(HttpsShieldArchiveScanner.Format.TAR, HttpsShieldArchiveScanner.detectFormat(plainTar));
        assertEquals(HttpsShieldArchiveScanner.Format.GZIP, HttpsShieldArchiveScanner.detectFormat(
                gzip(bytes("hello"), "a.txt")));
        assertEquals(HttpsShieldArchiveScanner.Format.BZIP2, HttpsShieldArchiveScanner.detectFormat(bzip2(bytes("x"))));
        assertEquals(HttpsShieldArchiveScanner.Format.XZ, HttpsShieldArchiveScanner.detectFormat(xz(bytes("x"))));
        assertNull(HttpsShieldArchiveScanner.detectFormat(bytes("plain text")));
        assertTrue(HttpsShieldArchiveScanner.isDocumentArchiveName("report.DOCX"));
        assertTrue(HttpsShieldArchiveScanner.isArchiveFileName("backup.TAR.GZ"));
        assertFalse(HttpsShieldArchiveScanner.isArchiveFileName("report.docx"));
    }

    @Test
    public void longTarNamesPaxAndGnuArePreservedForPolicyChecks() throws Exception {
        String longDoubleExtension = "very/long/" + "segment/".repeat(15) + "invoice.pdf.exe";
        String longDangerous = "very/long/" + "segment/".repeat(15) + "setup.exe";
        byte[] paxDouble = tar(TarArchiveOutputStream.LONGFILE_POSIX,
                entry(longDoubleExtension, bytes("harmless")));
        byte[] gnuDouble = tar(TarArchiveOutputStream.LONGFILE_GNU,
                entry(longDoubleExtension, bytes("harmless")));
        for (byte[] archive : new byte[][]{ paxDouble, gnuDouble }) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertTrue(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_DOUBLE_EXTENSION, standard.getMaliciousReason());
        }

        byte[] paxDangerous = tar(TarArchiveOutputStream.LONGFILE_POSIX,
                entry(longDangerous, bytes("harmless")));
        byte[] gnuDangerous = tar(TarArchiveOutputStream.LONGFILE_GNU,
                entry(longDangerous, bytes("harmless")));
        for (byte[] archive : new byte[][]{ paxDangerous, gnuDangerous }) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertFalse(standard.isMalicious());
            assertNull(standard.getAnomalyReason());
            HttpsShieldArchiveScanner.Result strict = strict(archive);
            assertTrue(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_DANGEROUS_TYPE, strict.getMaliciousReason());
        }

        String longHarmless = "very/long/" + "segment/".repeat(15) + "notes.txt";
        for (int mode : new int[]{ TarArchiveOutputStream.LONGFILE_POSIX, TarArchiveOutputStream.LONGFILE_GNU }) {
            byte[] archive = tar(mode, entry(longHarmless, bytes("harmless")));
            assertFalse(standard(archive).isMalicious());
            assertNull(standard(archive).getAnomalyReason());
            assertFalse(strict(archive).isMalicious());
            assertNull(strict(archive).getAnomalyReason());
        }
    }

    @Test
    public void gzipOriginalNameIsUsedForNameChecks() throws Exception {
        byte[] doubleExtension = gzip(bytes("harmless"), "invoice.pdf.exe");
        HttpsShieldArchiveScanner.Result standard = standard(doubleExtension);
        assertTrue(standard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_DOUBLE_EXTENSION, standard.getMaliciousReason());

        byte[] dangerous = gzip(bytes("harmless"), "setup.exe");
        assertFalse(standard(dangerous).isMalicious());
        assertNull(standard(dangerous).getAnomalyReason());
        HttpsShieldArchiveScanner.Result strict = strict(dangerous);
        assertTrue(strict.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_DANGEROUS_TYPE, strict.getMaliciousReason());

        byte[] traversal = gzip(bytes("harmless"), "../escape.txt");
        HttpsShieldArchiveScanner.Result standardTraversal = standard(traversal);
        assertFalse(standardTraversal.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, standardTraversal.getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, strict(traversal).getAnomalyReason());

        // Concatenated GZIP members: every member's original name participates in name checks.
        byte[] multiMemberDouble = gzipConcat(gzip(bytes("first"), "hello.txt"),
                gzip(bytes("second"), "invoice.pdf.exe"));
        HttpsShieldArchiveScanner.Result multiDouble = standard(multiMemberDouble);
        assertTrue(multiDouble.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_DOUBLE_EXTENSION, multiDouble.getMaliciousReason());

        byte[] multiMemberTraversal = gzipConcat(gzip(bytes("first"), "hello.txt"),
                gzip(bytes("second"), "../escape.txt"));
        HttpsShieldArchiveScanner.Result multiTraversal = standard(multiMemberTraversal);
        assertFalse(multiTraversal.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, multiTraversal.getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, strict(multiMemberTraversal).getAnomalyReason());
    }

    @Test
    public void nestingDepthLimitAppliesToMixedFormats() throws Exception {
        byte[] leaf = zip(true, entry("leaf.txt", bytes("hello")));
        byte[] level1 = zip(true, entry("inner.zip", leaf));
        byte[] level2 = zip(true, entry("inner.zip", level1));
        byte[] level3 = zip(true, entry("inner.zip", level2));

        // Three ZIP layers are scanned completely; a fourth nesting layer hits the limit.
        HttpsShieldArchiveScanner.Result depthThree = standard(level2);
        assertFalse(depthThree.isMalicious());
        assertNull(depthThree.getAnomalyReason());
        HttpsShieldArchiveScanner.Result depthFourStandard = standard(level3);
        assertFalse(depthFourStandard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, depthFourStandard.getAnomalyReason());
        HttpsShieldArchiveScanner.Result depthFourStrict = strict(level3);
        assertFalse(depthFourStrict.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, depthFourStrict.getAnomalyReason());

        // Tar entry nested zip inside a tar.gz inside a zip reaches depth 3 and is still scanned.
        byte[] tarGzWithZip = gzip(tar(entry("inner.zip", leaf)), "nested.tar");
        byte[] zipWithTarGz = zip(true, entry("nested.tar.gz", tarGzWithZip));
        HttpsShieldArchiveScanner.Result mixedDepthThree = standard(zipWithTarGz);
        assertFalse(mixedDepthThree.isMalicious());
        assertNull(mixedDepthThree.getAnomalyReason());

        // Another nested zip inside the tar entry exceeds the depth limit.
        byte[] tarWithNestedZip = gzip(tar(entry("inner.zip", level1)), "nested.tar");
        byte[] zipDepthTwoWithTarGz = zip(true, entry("middle.zip",
                zip(true, entry("nested.tar.gz", tarWithNestedZip))));
        HttpsShieldArchiveScanner.Result tooDeepStandard = standard(zipDepthTwoWithTarGz);
        assertFalse(tooDeepStandard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, tooDeepStandard.getAnomalyReason());
        HttpsShieldArchiveScanner.Result tooDeepStrict = strict(zipDepthTwoWithTarGz);
        assertFalse(tooDeepStrict.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, tooDeepStrict.getAnomalyReason());
    }

    @Test
    public void encryptedArchivesAreReportedAsAnomaliesInStandardAndBlockedInStrict() throws Exception {
        byte[] zip = zip(true, entry("readme.txt", bytes("hello")));
        byte[][] encrypted = new byte[][]{
                markZipEncrypted(zip),
                resource("rar4-encrypted.rar"),
                resource("rar4-encrypted-entry.rar"),
                resource("rar5-encrypted.rar"),
                resource("rar5-encrypted-entry.rar"),
                resource("sevenz-encrypted-header.7z"),
                resource("sevenz-encrypted-data.7z"),
        };
        for (byte[] archive : encrypted) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertFalse(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_ENCRYPTED, standard.getAnomalyReason());

            HttpsShieldArchiveScanner.Result strict = strict(archive);
            assertFalse(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_ENCRYPTED, strict.getAnomalyReason());
        }
    }

    @Test
    public void corruptAndUnsupportedArchivesAreReportedAsAnomalies() throws Exception {
        byte[] tar = tar(entry("big.txt", new byte[1000]));
        byte[][] corrupt = new byte[][]{
                truncate(zip(true, entry("readme.txt", bytes("hello"))), 20),
                truncate(resource("rar4-harmless.rar"), 30),
                truncate(resource("rar5-harmless.rar"), 30),
                truncate(sevenZ(entry("readme.txt", bytes("hello"))), 30),
                truncate(tar, 512 + 10),
                truncate(gzip(bytes("hello"), "hello.txt"), 12),
                truncate(bzip2(bytes("hello world")), 12),
                truncate(xz(bytes("hello world")), 12),
                bytes("this is not an archive"),
        };
        for (byte[] archive : corrupt) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertFalse(standard.isMalicious());
            assertNotNull(standard.getAnomalyReason());
            HttpsShieldArchiveScanner.Result strict = strict(archive);
            assertFalse(strict.isMalicious());
            assertNotNull(strict.getAnomalyReason());
        }

        // Unsupported ZIP compression method and corrupt nested archive with archive extension.
        byte[] unsupported = HttpsShieldArchiveTestSupport.setZipCompressionMethod(
                zip(false, entry("readme.txt", bytes("hello"))), 12);
        assertEquals(HttpsShieldArchiveScanner.REASON_CORRUPT, standard(unsupported).getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_CORRUPT, strict(unsupported).getAnomalyReason());

        byte[] corruptNested = zip(true, entry("broken.zip", bytes("not a zip")));
        HttpsShieldArchiveScanner.Result nestedStandard = standard(corruptNested);
        assertFalse(nestedStandard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_CORRUPT, nestedStandard.getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_CORRUPT, strict(corruptNested).getAnomalyReason());
    }

    @Test
    public void pathTraversalAndAbsolutePathsAreAnomaliesOnlyInStrict() throws Exception {
        byte[][] archives = new byte[][]{
                zip(true, entry("../evil.txt", bytes("harmless"))),
                zip(true, entry("/etc/evil.txt", bytes("harmless"))),
                zip(true, entry("C:\\Windows\\evil.txt", bytes("harmless"))),
                tar(entry("../evil.txt", bytes("harmless"))),
                tar(entry("/etc/evil.txt", bytes("harmless"))),
                tar(entry("a/../../evil.txt", bytes("harmless"))),
                sevenZ(entry("../evil.txt", bytes("harmless"))),
                sevenZ(entry("C:\\Windows\\evil.txt", bytes("harmless"))),
        };
        for (int i = 0; i < archives.length; i++) {
            HttpsShieldArchiveScanner.Result standard = standard(archives[i]);
            assertFalse(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, standard.getAnomalyReason(),
                    "archive " + i + " (" + HttpsShieldArchiveScanner.detectFormat(archives[i]) + ")");

            HttpsShieldArchiveScanner.Result strict = strict(archives[i]);
            assertFalse(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, strict.getAnomalyReason(),
                    "archive " + i + " (" + HttpsShieldArchiveScanner.detectFormat(archives[i]) + ")");
        }
    }

    @Test
    public void duplicateAndOverlappingEntriesAreAnomaliesButMaliciousContentStillBlocksStandard() throws Exception {
        byte[][] archives = new byte[][]{
                zipWithDuplicateNames(entry("dup.txt", bytes("one")), entry("dup.txt", bytes("two"))),
                zipWithOverlappingEntries(),
                tar(entry("dup.txt", bytes("one")), entry("dup.txt", bytes("two"))),
                sevenZ(entry("dup.txt", bytes("one")), entry("dup.txt", bytes("two"))),
        };
        for (byte[] archive : archives) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertFalse(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_OVERLAP, standard.getAnomalyReason());

            HttpsShieldArchiveScanner.Result strict = strict(archive);
            assertFalse(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_OVERLAP, strict.getAnomalyReason());
        }

        // Duplicate entries must not stop STANDARD from scanning later entries for malicious content.
        byte[] duplicateWithEicar = zipWithDuplicateNames(
                entry("dup.txt", bytes("one")), entry("dup.txt", eicar()));
        HttpsShieldArchiveScanner.Result standard = standard(duplicateWithEicar);
        assertTrue(standard.isMalicious());
        assertEquals("EICAR", standard.getMaliciousReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_OVERLAP, standard.getAnomalyReason());
    }

    @Test
    public void bombsAndResourceLimitsFailOpenInStandardAndBlockInStrict() throws Exception {
        int tinyLimit = 4096;
        HttpsShieldArchiveScanner tiny = new HttpsShieldArchiveScanner(malwareScanner, tinyLimit);
        byte[] zeros = new byte[1024 * 1024];
        byte[][] bombs = new byte[][]{
                zip(true, entry("zeros.bin", zeros)),
                sevenZ(entry("zeros.bin", zeros)),
                gzip(zeros, "zeros.bin"),
                bzip2(zeros),
                xz(zeros),
                gzip(tar(entry("zeros.bin", zeros)), "bomb.tar"),
                bzip2(tar(entry("zeros.bin", zeros))),
                xz(tar(entry("zeros.bin", zeros))),
        };
        for (byte[] bomb : bombs) {
            assertTrue(bomb.length < tinyLimit, "bomb fixture must fit the scan limit");
            HttpsShieldArchiveScanner.Result standard = tiny.scan(bomb, true,
                    HttpsShieldDownloadProtectionMode.STANDARD);
            assertFalse(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, standard.getAnomalyReason(),
                    "STANDARD limit anomaly");
            HttpsShieldArchiveScanner.Result strict = tiny.scan(bomb, true,
                    HttpsShieldDownloadProtectionMode.STRICT);
            assertFalse(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, strict.getAnomalyReason(),
                    "STRICT limit anomaly");
        }

        // Stored RAR archives are larger than the 8 MiB transaction limit in production, so exercise
        // the entry streaming limit directly with a 64 KiB scanner limit.
        HttpsShieldArchiveScanner rarScanner = new HttpsShieldArchiveScanner(malwareScanner, 64 * 1024);
        for (String name : new String[]{ "rar4-big.rar", "rar5-big.rar" }) {
            byte[] rar = resource(name);
            HttpsShieldArchiveScanner.Result standard = rarScanner.scan(rar, true,
                    HttpsShieldDownloadProtectionMode.STANDARD);
            assertFalse(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, standard.getAnomalyReason());
            HttpsShieldArchiveScanner.Result strict = rarScanner.scan(rar, true,
                    HttpsShieldDownloadProtectionMode.STRICT);
            assertFalse(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, strict.getAnomalyReason());
        }

        // Total decompressed budget across multiple entries.
        byte[] twoEntries = tar(entry("a.bin", new byte[3000]), entry("b.bin", new byte[3000]));
        HttpsShieldArchiveScanner.Result twoStandard = tiny.scan(twoEntries, true,
                HttpsShieldDownloadProtectionMode.STANDARD);
        assertFalse(twoStandard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, twoStandard.getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, tiny.scan(twoEntries, true,
                HttpsShieldDownloadProtectionMode.STRICT).getAnomalyReason());
    }

    @Test
    public void entryCountLimitAppliesToTarAndSevenZip() throws Exception {
        HttpsShieldArchiveTestSupport.Entry[] entries = new HttpsShieldArchiveTestSupport.Entry[513];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = entry("file-" + i + ".txt", bytes("x"));
        }
        byte[][] archives = new byte[][]{ tar(entries), sevenZ(entries) };
        for (byte[] archive : archives) {
            HttpsShieldArchiveScanner.Result standard = standard(archive);
            assertFalse(standard.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, standard.getAnomalyReason());
            HttpsShieldArchiveScanner.Result strict = strict(archive);
            assertFalse(strict.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, strict.getAnomalyReason());
        }
    }

    @Test
    public void streamingLimitStopsLargeGzipAndSevenZipBombsEarly() throws Exception {
        byte[] largeZeros = new byte[10 * 1024 * 1024];
        HttpsShieldArchiveScanner tiny = new HttpsShieldArchiveScanner(malwareScanner, 4096);
        for (byte[] archive : new byte[][]{ gzip(largeZeros, "large.bin"), sevenZ(entry("large.bin", largeZeros)) }) {
            HttpsShieldArchiveScanner.Result result = tiny.scan(archive, true,
                    HttpsShieldDownloadProtectionMode.STRICT);
            assertFalse(result.isMalicious());
            assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, result.getAnomalyReason());
        }
    }

    @Test
    public void wallClockBudgetIsDeterministicAndReportedAsLimit() throws Exception {
        AtomicLong ticks = new AtomicLong();
        HttpsShieldArchiveScanner timed = new HttpsShieldArchiveScanner(malwareScanner,
                HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES,
                () -> ticks.addAndGet(TimeUnit.MILLISECONDS.toNanos(1)),
                TimeUnit.MILLISECONDS.toNanos(1));
        byte[] archive = tar(entry("a.txt", bytes("one")), entry("b.txt", bytes("two")));
        HttpsShieldArchiveScanner.Result result = timed.scan(archive, true,
                HttpsShieldDownloadProtectionMode.STANDARD);
        assertFalse(result.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, result.getAnomalyReason());
        assertTrue(result.isLimitExceeded());
    }

    @Test
    public void clamAvEntryScansAreBoundedForAllFormats() throws Exception {
        HttpsShieldArchiveTestSupport.Entry[] entries = new HttpsShieldArchiveTestSupport.Entry[40];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = entry("file-" + i + ".txt", bytes("harmless"));
        }
        when(malwareScanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.CLEAN);
        byte[] archive = tar(entries);
        HttpsShieldArchiveScanner.Result result = standard(archive);
        assertFalse(result.isMalicious());
        assertNull(result.getAnomalyReason());
        verify(malwareScanner, times(HttpsShieldArchiveScanner.MAX_CLAMAV_ENTRY_SCANS)).scan(any());
    }

    @Test
    public void executableMagicPowerShellAndClamAvAreScannedInNewFormats() throws Exception {
        assertBlocked(tar(entry("lib.bin", EXECUTABLE_MAGIC)), "executable magic", scanner);
        assertBlocked(sevenZ(entry("lib.bin", EXECUTABLE_MAGIC)), "executable magic", scanner);
        assertBlocked(gzip(EXECUTABLE_MAGIC, "lib.bin"), "executable magic", scanner);
        assertBlocked(resource("rar5-nested-zip.rar"), "EICAR", scanner);

        String powerShell = "powershell.exe -NoProfile -ExecutionPolicy Bypass -EncodedCommand SQBFAFgA";
        HttpsShieldArchiveScanner.Result ps = scanner.scan(sevenZ(entry("install.ps1", bytes(powerShell))),
                true, HttpsShieldDownloadProtectionMode.STANDARD);
        assertTrue(ps.isMalicious());
        assertEquals("PowerShell encoded command", ps.getMaliciousReason());
        // Non-download candidates do not run the PowerShell/ClamAV entry heuristics.
        HttpsShieldArchiveScanner.Result nonDownload = scanner.scan(
                sevenZ(entry("install.ps1", bytes(powerShell))), false,
                HttpsShieldDownloadProtectionMode.STANDARD);
        assertFalse(nonDownload.isMalicious());

        byte[] payload = bytes("entry-only-malware-signature");
        when(malwareScanner.scan(any())).thenAnswer(invocation -> {
            byte[] scanned = invocation.getArgument(0);
            return Arrays.equals(scanned, payload)
                    ? HttpsShieldMalwareScanner.ScanResult.INFECTED
                    : HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE;
        });
        assertBlocked(tar(entry("payload.bin", payload)), "ClamAV", scanner);
        assertBlocked(sevenZ(entry("payload.bin", payload)), "ClamAV", scanner);
        assertBlocked(resource("rar4-nested-zip.rar") /* nested EICAR zip scanned */, "EICAR", scanner);
    }

    @Test
    public void documentContainersScanBinaryPartsMacrosAndNestedArchivesWithoutBlockingNormalDocuments()
            throws Exception {
        byte[] docx = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:document><w:t>Hello</w:t></w:document>"));
        byte[] docxWithEicarText = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>" + EICAR + "</w:t>"));
        byte[] docmBenignMacro = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>Hello</w:t>"),
                entry("word/vbaProject.bin", bytes("harmless macro binary")));
        byte[] odt = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.text"),
                entry("content.xml", "<office:document-content><text:p>Hello</text:p></office:document-content>"));
        byte[] epub = zip(false,
                entry("mimetype", "application/epub+zip"),
                entry("META-INF/container.xml", "<container/>"),
                entry("OEBPS/content.xhtml", "<html><body><p>Hello</p></body></html>"));
        for (byte[] document : new byte[][]{ docx, docxWithEicarText, docmBenignMacro, odt, epub }) {
            HttpsShieldArchiveScanner.Result standard = document(document, false);
            assertFalse(standard.isMalicious(), "standard document false positive: " + standard.getMaliciousReason());
            assertNull(standard.getAnomalyReason());
            HttpsShieldArchiveScanner.Result strict = document(document, true);
            assertFalse(strict.isMalicious(), "strict document false positive: " + strict.getMaliciousReason());
            assertNull(strict.getAnomalyReason());
        }

        // ODF and EPUB content parts are not exempt OOXML text parts: embedded document content
        // with EICAR is blocked, while OOXML text parts keep the documented exemption.
        byte[] odtWithEicarText = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.text"),
                entry("content.xml", "<text:p>" + EICAR + "</text:p>"));
        HttpsShieldArchiveScanner.Result odfText = document(odtWithEicarText, false);
        assertTrue(odfText.isMalicious());
        assertEquals("EICAR", odfText.getMaliciousReason());

        // Document classification only applies to document containers: a ZIP entry named .xml is
        // still scanned as ordinary archive content.
        byte[] plainZipWithEicarXml = zip(true, entry("note.xml", "<x>" + EICAR + "</x>"));
        assertBlocked(plainZipWithEicarXml, "EICAR", scanner);

        byte[] docxWithEicarMacro = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>Hello</w:t>"),
                entry("word/vbaProject.bin", eicar()));
        assertBlocked(docxWithEicarMacro, "EICAR", scanner);
        HttpsShieldArchiveScanner.Result macroDoc = document(docxWithEicarMacro, false);
        assertTrue(macroDoc.isMalicious());
        assertEquals("EICAR", macroDoc.getMaliciousReason());

        byte[] docmWithExecutableEmbedding = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/embeddings/oleObject1.bin", concat(EXECUTABLE_MAGIC, bytes("payload"))));
        HttpsShieldArchiveScanner.Result embedded = document(docmWithExecutableEmbedding, false);
        assertTrue(embedded.isMalicious());
        assertEquals("executable magic", embedded.getMaliciousReason());

        byte[] innerZip = zip(true, entry("eicar.com", eicar()));
        byte[] docxWithNestedZip = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/embeddings/package.bin", innerZip));
        HttpsShieldArchiveScanner.Result nested = document(docxWithNestedZip, false);
        assertTrue(nested.isMalicious());
        assertEquals("EICAR", nested.getMaliciousReason());

        for (String[] path : new String[][]{
                { "[Content_Types].xml", "word/vbaProject.bin" },
                { "xl/workbook.xml", "xl/vbaProject.bin" },
                { "ppt/presentation.xml", "ppt/vbaProject.bin" }
        }) {
            byte[] officeMacro = zip(true,
                    entry(path[0], "<x/>"),
                    entry(path[1], eicar()));
            HttpsShieldArchiveScanner.Result result = document(officeMacro, false);
            assertTrue(result.isMalicious(), "expected macro scan for " + path[1]);
            assertEquals("EICAR", result.getMaliciousReason());
        }

        byte[] docxWithPowerShellScript = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/scripts/install.ps1",
                        "powershell.exe -NoProfile -EncodedCommand SQBFAFgA"));
        HttpsShieldArchiveScanner.Result script = document(docxWithPowerShellScript, false);
        assertTrue(script.isMalicious());
        assertEquals("PowerShell encoded command", script.getMaliciousReason());

        byte[] odtWithMacroCode = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.text"),
                entry("Basic/Standard/Module1.xml", "<script>" + EICAR + "</script>"));
        HttpsShieldArchiveScanner.Result odfMacro = document(odtWithMacroCode, false);
        assertTrue(odfMacro.isMalicious());
        assertEquals("EICAR", odfMacro.getMaliciousReason());

        byte[] odtWithEmbeddedBinary = zip(true,
                entry("mimetype", "application/vnd.oasis.opendocument.text"),
                entry("Pictures/evil.bin", eicar()));
        HttpsShieldArchiveScanner.Result odfBinary = document(odtWithEmbeddedBinary, false);
        assertTrue(odfBinary.isMalicious());
        assertEquals("EICAR", odfBinary.getMaliciousReason());

        byte[] odsWithBinary = zip(true, entry("content.xml", "<x/>"), entry("Object 1", eicar()));
        byte[] odpWithBinary = zip(true, entry("content.xml", "<x/>"), entry("Pictures/evil.bin", eicar()));
        assertTrue(document(odsWithBinary, false).isMalicious());
        assertTrue(document(odpWithBinary, false).isMalicious());

        byte[] epubWithEicarXhtml = zip(false,
                entry("mimetype", "application/epub+zip"),
                entry("META-INF/container.xml", "<container/>"),
                entry("OEBPS/content.xhtml", "<html><body>" + EICAR + "</body></html>"));
        assertBlocked(epubWithEicarXhtml, "EICAR", scanner);
        HttpsShieldArchiveScanner.Result epubEicar = document(epubWithEicarXhtml, false);
        assertTrue(epubEicar.isMalicious());
        assertEquals("EICAR", epubEicar.getMaliciousReason());

        byte[] epubWithNestedZip = zip(false,
                entry("mimetype", "application/epub+zip"),
                entry("OEBPS/embedded.zip", innerZip));
        HttpsShieldArchiveScanner.Result epubNested = document(epubWithNestedZip, false);
        assertTrue(epubNested.isMalicious());
        assertEquals("EICAR", epubNested.getMaliciousReason());

        byte[] docxTraversal = zip(true,
                entry("word/document.xml", "<x/>"),
                entry("../evil.xml", "<x/>"));
        HttpsShieldArchiveScanner.Result traversalStandard = document(docxTraversal, false);
        assertFalse(traversalStandard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, traversalStandard.getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_TRAVERSAL, document(docxTraversal, true).getAnomalyReason());

        HttpsShieldArchiveTestSupport.Entry[] manyEntries = new HttpsShieldArchiveTestSupport.Entry[513];
        for (int i = 0; i < manyEntries.length; i++) {
            manyEntries[i] = entry("part" + i + ".xml", bytes("<x/>"));
        }
        byte[] docxTooManyEntries = zip(true, manyEntries);
        HttpsShieldArchiveScanner.Result manyStandard = document(docxTooManyEntries, false);
        assertFalse(manyStandard.isMalicious());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, manyStandard.getAnomalyReason());
        assertEquals(HttpsShieldArchiveScanner.REASON_LIMIT, document(docxTooManyEntries, true).getAnomalyReason());
    }

    @Test
    public void nestedDocumentInsideZipIsScannedAsDocument() throws Exception {
        byte[] docxWithEicarMacro = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>Hello</w:t>"),
                entry("word/vbaProject.bin", eicar()));
        byte[] outerZip = zip(true, entry("report.docx", docxWithEicarMacro));
        assertFalse(rawContainsEicar(outerZip));
        HttpsShieldArchiveScanner.Result result = standard(outerZip);
        assertTrue(result.isMalicious());
        assertEquals("EICAR", result.getMaliciousReason());

        byte[] docxWithTextEicar = zip(true,
                entry("[Content_Types].xml", "<Types/>"),
                entry("word/document.xml", "<w:t>" + EICAR + "</w:t>"));
        byte[] outerWithText = zip(true, entry("report.docx", docxWithTextEicar));
        HttpsShieldArchiveScanner.Result standard = standard(outerWithText);
        assertFalse(standard.isMalicious());
        assertNull(standard.getAnomalyReason());
        assertFalse(strict(outerWithText).isMalicious());
        assertNull(strict(outerWithText).getAnomalyReason());
    }
}
