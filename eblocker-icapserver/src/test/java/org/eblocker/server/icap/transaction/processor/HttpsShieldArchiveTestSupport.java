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

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipParameters;
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class HttpsShieldArchiveTestSupport {

    static final String EICAR =
            "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";
    static final byte[] EXECUTABLE_MAGIC = new byte[]{ 'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00 };

    private HttpsShieldArchiveTestSupport() {
    }

    record Entry(String name, byte[] data) {
    }

    static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    static byte[] eicar() {
        return bytes(EICAR);
    }

    static Entry entry(String name, byte[] data) {
        return new Entry(name, data);
    }

    static Entry entry(String name, String text) {
        return new Entry(name, bytes(text));
    }

    static boolean rawContainsEicar(byte[] archive) {
        return new String(archive, StandardCharsets.ISO_8859_1)
                .toLowerCase(java.util.Locale.ROOT)
                .contains("eicar-standard-antivirus-test-file");
    }

    static byte[] zip(boolean deflated, Entry... entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            int method = deflated ? ZipEntry.DEFLATED : ZipEntry.STORED;
            for (Entry file : entries) {
                ZipEntry zipEntry = new ZipEntry(file.name());
                zipEntry.setMethod(method);
                if (!deflated) {
                    CRC32 crc = new CRC32();
                    crc.update(file.data());
                    zipEntry.setSize(file.data().length);
                    zipEntry.setCompressedSize(file.data().length);
                    zipEntry.setCrc(crc.getValue());
                }
                zip.putNextEntry(zipEntry);
                zip.write(file.data());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    static byte[] zipWithDuplicateNames(Entry... entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out)) {
            for (Entry file : entries) {
                ZipArchiveEntry entry = new ZipArchiveEntry(file.name());
                entry.setMethod(ZipArchiveEntry.DEFLATED);
                zip.putArchiveEntry(entry);
                zip.write(file.data());
                zip.closeArchiveEntry();
            }
        }
        return out.toByteArray();
    }

    static byte[] zipWithOverlappingEntries() throws IOException {
        byte[] archive = zip(false, entry("a.txt", "A"), entry("b.txt", "B"));
        int firstCentral = indexOf(archive, new byte[]{ 'P', 'K', 0x01, 0x02 }, 0);
        int secondCentral = indexOf(archive, new byte[]{ 'P', 'K', 0x01, 0x02 }, firstCentral + 4);
        assertTrue(firstCentral >= 0 && secondCentral >= 0);
        byte[] patched = archive.clone();
        // Point the second central-directory entry at the first local file header.
        for (int i = 0; i < 4; i++) {
            patched[secondCentral + 42 + i] = 0;
        }
        return patched;
    }

    static byte[] tar(int longFileMode, Entry... entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(out)) {
            tar.setLongFileMode(longFileMode);
            for (Entry file : entries) {
                TarArchiveEntry entry = new TarArchiveEntry(file.name(), true);
                entry.setSize(file.data().length);
                tar.putArchiveEntry(entry);
                tar.write(file.data());
                tar.closeArchiveEntry();
            }
        }
        return out.toByteArray();
    }

    static byte[] tar(Entry... entries) throws IOException {
        return tar(TarArchiveOutputStream.LONGFILE_POSIX, entries);
    }

    static byte[] gzip(byte[] content, String originalName) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GzipParameters parameters = new GzipParameters();
        if (originalName != null) {
            parameters.setFileName(originalName);
        }
        try (GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(out, parameters)) {
            gzip.write(content);
        }
        return out.toByteArray();
    }

    static byte[] gzipConcat(byte[]... members) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] member : members) {
            out.write(member);
        }
        return out.toByteArray();
    }

    static byte[] bzip2(byte[] content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (BZip2CompressorOutputStream bzip2 = new BZip2CompressorOutputStream(out)) {
            bzip2.write(content);
        }
        return out.toByteArray();
    }

    static byte[] xz(byte[] content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XZCompressorOutputStream xz = new XZCompressorOutputStream(out)) {
            xz.write(content);
        }
        return out.toByteArray();
    }

    static byte[] sevenZ(Entry... entries) throws IOException {
        SeekableInMemoryByteChannel channel = new SeekableInMemoryByteChannel();
        try (SevenZOutputFile seven = new SevenZOutputFile(channel)) {
            for (Entry file : entries) {
                SevenZArchiveEntry entry = new SevenZArchiveEntry();
                entry.setName(file.name());
                entry.setSize(file.data().length);
                entry.setHasStream(true);
                seven.putArchiveEntry(entry);
                seven.write(file.data());
                seven.closeArchiveEntry();
            }
            seven.finish();
        }
        return Arrays.copyOf(channel.array(), (int) channel.size());
    }

    static byte[] resource(String name) throws IOException {
        try (InputStream in = HttpsShieldArchiveTestSupport.class
                .getResourceAsStream("/test-data/https-shield/archive/" + name)) {
            assertNotNull(in, "missing test resource " + name);
            return in.readAllBytes();
        }
    }

    static byte[] markZipEncrypted(byte[] zipBytes) {
        byte[] copy = zipBytes.clone();
        copy[6] = (byte) (copy[6] | 0x01);
        int central = indexOf(copy, new byte[]{ 'P', 'K', 0x01, 0x02 }, 0);
        assertTrue(central >= 0);
        copy[central + 8] = (byte) (copy[central + 8] | 0x01);
        return copy;
    }

    static byte[] setZipCompressionMethod(byte[] zipBytes, int method) {
        byte[] copy = zipBytes.clone();
        copy[8] = (byte) (method & 0xff);
        copy[9] = (byte) ((method >>> 8) & 0xff);
        int central = indexOf(copy, new byte[]{ 'P', 'K', 0x01, 0x02 }, 0);
        assertTrue(central >= 0);
        copy[central + 10] = (byte) (method & 0xff);
        copy[central + 11] = (byte) ((method >>> 8) & 0xff);
        return copy;
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    static byte[] truncate(byte[] data, int length) {
        return Arrays.copyOf(data, Math.min(length, data.length));
    }

    static int indexOf(byte[] haystack, byte[] needle, int from) {
        outer:
        for (int i = Math.max(0, from); i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
