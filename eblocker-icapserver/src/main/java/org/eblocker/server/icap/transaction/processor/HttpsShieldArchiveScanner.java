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

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.exception.RarException;
import com.github.junrar.exception.UnsupportedRarEncryptedException;
import com.github.junrar.exception.UnsupportedRarVersionException;
import com.github.junrar.exception.WrongPasswordException;
import com.github.junrar.rarfile.FileHeader;
import org.apache.commons.compress.MemoryLimitException;
import org.apache.commons.compress.PasswordRequiredException;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.zip.ZipEntry;

/**
 * Scans archive and document-container downloads in memory without extracting
 * entries to disk.
 * <p>
 * ZIP (including nested archives and OOXML/ODF/EPUB containers), RAR (RAR4/RAR5),
 * 7z (including encrypted headers/content detection), TAR (plain, GNU/PAX long
 * names, and gzip/bzip2/xz-compressed TAR) and GZIP/bzip2/xz streams are
 * inspected recursively up to {@link #MAX_ARCHIVE_DEPTH}. Entry names, entry
 * contents (EICAR, executable magic, PowerShell encoded commands, optional
 * ClamAV) and nested archives are scanned using the same checks for every
 * format.
 * <p>
 * Resource use is bounded by an entry count limit, per-entry and total
 * decompressed byte limits, a compression ratio limit, a streaming
 * decompression limit, a RAR dictionary / 7z memory limit and a wall-clock
 * scan time budget. Malicious content blocks in STANDARD and STRICT. Archive
 * anomalies (encrypted, corrupt/unsupported, path traversal, duplicate or
 * overlapping entries, or limit exceeded) are reported to the caller, which
 * fails open in STANDARD and blocks in STRICT.
 * <p>
 * OOXML/ODF/EPUB documents are ZIP containers but remain classified as
 * documents: their XML text parts are treated as document content (not as
 * malware payload), while binary parts (macros such as {@code vbaProject.bin},
 * embedded objects, media), scripts, nested archives, archive anomalies and
 * resource limits are still checked. XML code parts of ODF Basic macros are
 * also scanned.
 */
final class HttpsShieldArchiveScanner {

    static final int MAX_ARCHIVE_ENTRIES = 512;
    static final int MAX_ARCHIVE_DEPTH = 3;
    static final int MAX_COMPRESSION_RATIO = 100;
    static final int MAX_CLAMAV_ENTRY_SCANS = 32;
    static final long MAX_SCAN_TIME_NANOS = TimeUnit.SECONDS.toNanos(5);
    static final long MAX_RAR_DICTIONARY_BYTES = 64L * 1024 * 1024;
    static final int MAX_7Z_MEMORY_KIB = 64 * 1024;
    static final int MAX_CONTAINER_STREAM_OVERHEAD_BYTES = 4 * 1024 * 1024;

    private static final int MIN_RATIO_UNCOMPRESSED_BYTES = 64 * 1024;
    private static final int READ_BUFFER_SIZE = 8 * 1024;
    private static final int TAR_BLOCK_SIZE = 512;

    static final String REASON_LIMIT = "archive scan limit exceeded";
    static final String REASON_ENCRYPTED = "encrypted archive";
    static final String REASON_CORRUPT = "corrupt or unsupported archive";
    static final String REASON_DOUBLE_EXTENSION = "double or hidden extension in archive";
    static final String REASON_DANGEROUS_TYPE = "dangerous file type in archive";
    static final String REASON_TRAVERSAL = "path traversal in archive";
    static final String REASON_OVERLAP = "overlapping or duplicate archive entries";

    private static final Set<String> DOCUMENT_ARCHIVE_EXTENSIONS = Set.of(
            "docx", "docm", "dotx", "dotm", "xlsx", "xlsm", "xltx", "xltm",
            "pptx", "pptm", "potx", "potm", "odt", "ods", "odp", "odg", "odf", "odb", "epub"
    );

    private static final Set<String> ARCHIVE_EXTENSIONS = Set.of(
            "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "tbz", "xz", "txz"
    );

    private final HttpsShieldMalwareScanner malwareScanner;
    private final int maxEntryBytes;
    private final int maxTotalBytes;
    private final LongSupplier nanoTime;
    private final long scanTimeBudgetNanos;

    HttpsShieldArchiveScanner(HttpsShieldMalwareScanner malwareScanner, int maxScanBytes) {
        this(malwareScanner, maxScanBytes, System::nanoTime, MAX_SCAN_TIME_NANOS);
    }

    HttpsShieldArchiveScanner(HttpsShieldMalwareScanner malwareScanner, int maxScanBytes,
                              LongSupplier nanoTime, long scanTimeBudgetNanos) {
        this.malwareScanner = malwareScanner != null ? malwareScanner : new HttpsShieldClamAvScanner();
        int limit = maxScanBytes > 0
                ? maxScanBytes
                : HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES;
        this.maxEntryBytes = limit;
        this.maxTotalBytes = limit;
        this.nanoTime = nanoTime != null ? nanoTime : System::nanoTime;
        this.scanTimeBudgetNanos = scanTimeBudgetNanos > 0 ? scanTimeBudgetNanos : MAX_SCAN_TIME_NANOS;
    }

    Result scan(byte[] archive, boolean downloadCandidate, HttpsShieldDownloadProtectionMode mode) {
        return scan(archive, downloadCandidate, mode, false);
    }

    Result scan(byte[] archive, boolean downloadCandidate, HttpsShieldDownloadProtectionMode mode,
                boolean documentArchive) {
        Result result = new Result();
        if (archive == null || archive.length == 0) {
            result.addAnomaly(REASON_CORRUPT);
            return result;
        }
        Format format = detectFormat(archive);
        if (format == null) {
            result.addAnomaly(REASON_CORRUPT);
            return result;
        }
        Budget budget = new Budget(maxTotalBytes, nanoTime, scanTimeBudgetNanos);
        scanFormat(format, archive, 1, downloadCandidate, mode, budget, result,
                documentArchive && format == Format.ZIP);
        return result;
    }

    private void scanFormat(Format format, byte[] archive, int depth, boolean downloadCandidate,
                            HttpsShieldDownloadProtectionMode mode, Budget budget, Result result,
                            boolean documentArchive) {
        if (shouldStop(result, mode)) {
            return;
        }
        if (budget.isExpired()) {
            result.addAnomaly(REASON_LIMIT);
            return;
        }
        switch (format) {
            case ZIP -> scanZip(archive, depth, downloadCandidate, mode, budget, result, documentArchive);
            case RAR -> scanRar(archive, depth, downloadCandidate, mode, budget, result);
            case SEVEN_Z -> scanSevenZ(archive, depth, downloadCandidate, mode, budget, result);
            case TAR -> scanTarStream(new ByteArrayInputStream(archive), archive.length, depth,
                    downloadCandidate, mode, budget, result);
            case GZIP, BZIP2, XZ -> scanCompressed(format, archive, depth, downloadCandidate, mode, budget, result);
            default -> result.addAnomaly(REASON_CORRUPT);
        }
    }

    private void scanZip(byte[] archive, int depth, boolean downloadCandidate,
                         HttpsShieldDownloadProtectionMode mode, Budget budget, Result result,
                         boolean documentArchive) {
        if (!hasZipMagic(archive) || !hasEndOfCentralDirectory(archive)) {
            result.addAnomaly(REASON_CORRUPT);
            return;
        }
        int declaredEntries = readEocdTotalEntries(archive);
        if (declaredEntries > MAX_ARCHIVE_ENTRIES) {
            result.addAnomaly(REASON_LIMIT);
            return;
        }
        try (ZipFile zip = ZipFile.builder()
                .setSeekableByteChannel(new SeekableInMemoryByteChannel(archive))
                .get()) {
            List<ZipArchiveEntry> entries = Collections.list(zip.getEntries());
            Set<String> seenNames = new HashSet<>();
            List<EntryRange> ranges = new ArrayList<>();
            int count = 0;
            for (ZipArchiveEntry entry : entries) {
                if (shouldStop(result, mode)) {
                    return;
                }
                if (budget.isExpired()) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                count++;
                if (count > MAX_ARCHIVE_ENTRIES) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                String name = safeName(entry.getName());
                if (checkPathTraversal(name, mode, result)) {
                    return;
                }
                if (!entry.isDirectory() && !seenNames.add(normalizeName(name))) {
                    result.addAnomaly(REASON_OVERLAP);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                }
                if (entry.getGeneralPurposeBit().usesEncryption()
                        || entry.getGeneralPurposeBit().usesStrongEncryption()) {
                    result.addAnomaly(REASON_ENCRYPTED);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                    continue;
                }
                if (entry.getMethod() != ZipEntry.STORED && entry.getMethod() != ZipEntry.DEFLATED) {
                    result.addAnomaly(REASON_CORRUPT);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                    continue;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                EntryRange range = zipEntryRange(archive, entry);
                if (range == null) {
                    result.addAnomaly(REASON_CORRUPT);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                    continue;
                }
                ranges.add(range);
            }
            if (hasOverlappingRanges(ranges)) {
                result.addAnomaly(REASON_OVERLAP);
                if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                    return;
                }
            }
            boolean ooxmlDocument = documentArchive && isOoxmlContainer(entries);
            for (ZipArchiveEntry entry : Collections.list(zip.getEntriesInPhysicalOrder())) {
                if (shouldStop(result, mode)) {
                    return;
                }
                if (budget.isExpired()) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                if (entry.getGeneralPurposeBit().usesEncryption()
                        || entry.getGeneralPurposeBit().usesStrongEncryption()) {
                    continue;
                }
                if (entry.getMethod() != ZipEntry.STORED && entry.getMethod() != ZipEntry.DEFLATED) {
                    continue;
                }
                if (!zip.canReadEntryData(entry)) {
                    result.addAnomaly(REASON_CORRUPT);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                    continue;
                }
                String name = safeName(entry.getName());
                try (InputStream in = zip.getInputStream(entry)) {
                    if (in == null) {
                        result.addAnomaly(REASON_CORRUPT);
                        if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                            return;
                        }
                        continue;
                    }
                    byte[] entryBytes = readEntry(in, Math.min(maxEntryBytes, ratioLimit(archive.length)),
                            budget, result);
                    if (entryBytes == null) {
                        return;
                    }
                    scanEntryContent(name, entryBytes, depth, downloadCandidate, mode, budget, result,
                            ooxmlDocument && isDocumentXmlTextPart(name));
                }
            }
        } catch (IOException | RuntimeException e) {
            if (!result.isMalicious()) {
                result.addAnomaly(REASON_CORRUPT);
            }
        }
    }

    private void scanRar(byte[] archive, int depth, boolean downloadCandidate,
                         HttpsShieldDownloadProtectionMode mode, Budget budget, Result result) {
        if (isRar4HeaderEncrypted(archive) || isRar5HeaderEncrypted(archive)) {
            result.addAnomaly(REASON_ENCRYPTED);
            return;
        }
        try (Archive rar = new Archive(new ByteArrayInputStream(archive), ArchiveOptions.builder()
                .maxDictionarySize(MAX_RAR_DICTIONARY_BYTES)
                .build())) {
            if (budget.isExpired()) {
                result.addAnomaly(REASON_LIMIT);
                return;
            }
            if (rar.isEncrypted()) {
                result.addAnomaly(REASON_ENCRYPTED);
                return;
            }
            if (rar.hasBrokenHeaders()) {
                result.addAnomaly(REASON_CORRUPT);
                if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                    return;
                }
            }
            Set<String> seenNames = new HashSet<>();
            int count = 0;
            for (FileHeader header : rar.getFileHeaders()) {
                if (shouldStop(result, mode)) {
                    return;
                }
                if (budget.isExpired()) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                count++;
                if (count > MAX_ARCHIVE_ENTRIES) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                String name = safeName(header.getFileName());
                if (checkPathTraversal(name, mode, result)) {
                    return;
                }
                if (!header.isDirectory() && !seenNames.add(normalizeName(name))) {
                    result.addAnomaly(REASON_OVERLAP);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                }
                if (header.isDirectory()) {
                    continue;
                }
                if (header.isEncrypted()) {
                    result.addAnomaly(REASON_ENCRYPTED);
                    return;
                }
                long entryLimit = Math.min(maxEntryBytes, ratioLimit(archive.length));
                LimitedOutputStream out = new LimitedOutputStream(entryLimit, budget);
                try {
                    rar.extractFile(header, out);
                } catch (RarException e) {
                    if (isLimitException(e)) {
                        result.addAnomaly(REASON_LIMIT);
                    } else if (isEncryptedRarFailure(e)) {
                        result.addAnomaly(REASON_ENCRYPTED);
                    } else {
                        result.addAnomaly(REASON_CORRUPT);
                        if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                            return;
                        }
                        continue;
                    }
                    return;
                }
                scanEntryContent(name, out.toByteArray(), depth, downloadCandidate, mode, budget, result, false);
            }
        } catch (WrongPasswordException | UnsupportedRarEncryptedException e) {
            result.addAnomaly(REASON_ENCRYPTED);
        } catch (UnsupportedRarVersionException e) {
            result.addAnomaly(REASON_CORRUPT);
        } catch (RarException | IOException | RuntimeException e) {
            if (isLimitException(e)) {
                result.addAnomaly(REASON_LIMIT);
            } else if (isEncryptedRarFailure(e)) {
                result.addAnomaly(REASON_ENCRYPTED);
            } else {
                result.addAnomaly(REASON_CORRUPT);
            }
        }
    }

    private void scanSevenZ(byte[] archive, int depth, boolean downloadCandidate,
                            HttpsShieldDownloadProtectionMode mode, Budget budget, Result result) {
        try (SevenZFile seven = SevenZFile.builder()
                .setSeekableByteChannel(new SeekableInMemoryByteChannel(archive))
                .setMaxMemoryLimitKiB(MAX_7Z_MEMORY_KIB)
                .get()) {
            Set<String> seenNames = new HashSet<>();
            int count = 0;
            SevenZArchiveEntry entry;
            while ((entry = seven.getNextEntry()) != null) {
                if (shouldStop(result, mode)) {
                    return;
                }
                if (budget.isExpired()) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                count++;
                if (count > MAX_ARCHIVE_ENTRIES) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                String name = safeName(entry.getName());
                if (checkPathTraversal(name, mode, result)) {
                    return;
                }
                boolean noContent = entry.isDirectory() || entry.isAntiItem() || !entry.hasStream();
                if (!noContent && !seenNames.add(normalizeName(name))) {
                    result.addAnomaly(REASON_OVERLAP);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                }
                if (noContent) {
                    continue;
                }
                byte[] entryBytes = readEntry(new SevenZEntryInputStream(seven),
                        Math.min(maxEntryBytes, ratioLimit(archive.length)), budget, result);
                if (entryBytes == null) {
                    return;
                }
                if (entry.getSize() >= 0 && entryBytes.length < entry.getSize()) {
                    result.addAnomaly(REASON_CORRUPT);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                }
                scanEntryContent(name, entryBytes, depth, downloadCandidate, mode, budget, result, false);
            }
        } catch (PasswordRequiredException e) {
            result.addAnomaly(REASON_ENCRYPTED);
        } catch (MemoryLimitException e) {
            result.addAnomaly(REASON_LIMIT);
        } catch (IOException | RuntimeException e) {
            if (isLimitException(e)) {
                result.addAnomaly(REASON_LIMIT);
            } else {
                result.addAnomaly(REASON_CORRUPT);
            }
        }
    }

    private void scanCompressed(Format format, byte[] archive, int depth, boolean downloadCandidate,
                                HttpsShieldDownloadProtectionMode mode, Budget budget, Result result) {
        long streamLimit = Math.min(ratioLimit(archive.length),
                (long) maxTotalBytes + MAX_CONTAINER_STREAM_OVERHEAD_BYTES);
        byte[] peek = new byte[TAR_BLOCK_SIZE];
        int peekLength = 0;
        try (InputStream raw = openRawDecompressor(format, archive, null);
             InputStream limited = new ArchiveStreamLimiter(raw, streamLimit, budget)) {
            while (peekLength < TAR_BLOCK_SIZE) {
                int n = limited.read(peek, peekLength, TAR_BLOCK_SIZE - peekLength);
                if (n < 0) {
                    break;
                }
                if (n > 0) {
                    peekLength += n;
                }
            }
        } catch (ScanLimitException e) {
            result.addAnomaly(REASON_LIMIT);
            return;
        } catch (MemoryLimitException e) {
            result.addAnomaly(REASON_LIMIT);
            return;
        } catch (IOException | RuntimeException e) {
            if (!result.isMalicious()) {
                result.addAnomaly(REASON_CORRUPT);
            }
            return;
        }
        boolean tar = isTarHeader(peek, peekLength);
        List<String> memberNames = new ArrayList<>();
        try (InputStream raw = openRawDecompressor(format, archive, memberNames)) {
            if (checkCompressedMemberNames(memberNames, mode, result)) {
                return;
            }
            try (InputStream limited = new ArchiveStreamLimiter(raw, streamLimit, budget)) {
                if (tar) {
                    scanTarStream(limited, archive.length, depth, downloadCandidate, mode, budget, result);
                    if (!shouldStop(result, mode)
                            && checkCompressedMemberNames(memberNames, mode, result)) {
                        return;
                    }
                } else {
                    byte[] content = readEntry(limited, Math.min(maxEntryBytes, ratioLimit(archive.length)),
                            budget, result);
                    if (content == null) {
                        return;
                    }
                    if (checkCompressedMemberNames(memberNames, mode, result)) {
                        return;
                    }
                    String originalName = memberNames.isEmpty() ? "" : memberNames.get(0);
                    scanEntryContent(originalName, content, depth, downloadCandidate, mode, budget, result, false);
                }
            }
        } catch (ScanLimitException e) {
            result.addAnomaly(REASON_LIMIT);
        } catch (MemoryLimitException e) {
            result.addAnomaly(REASON_LIMIT);
        } catch (IOException | RuntimeException e) {
            if (isLimitException(e)) {
                result.addAnomaly(REASON_LIMIT);
            } else if (!result.isMalicious()) {
                result.addAnomaly(REASON_CORRUPT);
            }
        }
    }

    private boolean checkCompressedMemberNames(List<String> names, HttpsShieldDownloadProtectionMode mode,
                                               Result result) {
        for (String name : names) {
            if (hasUnsafePath(name)) {
                result.addAnomaly(REASON_TRAVERSAL);
                if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                    return true;
                }
            }
        }
        for (String name : names) {
            if (HttpsShieldDownloadProtectionResponseProcessor.hasDangerousDoubleOrHiddenExtension(name)) {
                result.setMaliciousReason(REASON_DOUBLE_EXTENSION);
                return true;
            }
            if (mode == HttpsShieldDownloadProtectionMode.STRICT
                    && HttpsShieldDownloadProtectionResponseProcessor.isDangerousExtension(name)) {
                result.setMaliciousReason(REASON_DANGEROUS_TYPE);
                return true;
            }
        }
        return shouldStop(result, mode);
    }

    private InputStream openRawDecompressor(Format format, byte[] archive, List<String> gzipMemberNames)
            throws IOException {
        return switch (format) {
            case GZIP -> GzipCompressorInputStream.builder()
                    .setInputStream(new ByteArrayInputStream(archive))
                    .setDecompressConcatenated(true)
                    .setOnMemberStart(gzip -> {
                        if (gzipMemberNames != null && gzip.getMetaData() != null) {
                            String name = gzip.getMetaData().getFileName();
                            if (name != null && !name.isBlank()) {
                                gzipMemberNames.add(name);
                            }
                        }
                    })
                    .get();
            case BZIP2 -> new BZip2CompressorInputStream(new ByteArrayInputStream(archive), true);
            case XZ -> XZCompressorInputStream.builder()
                    .setInputStream(new ByteArrayInputStream(archive))
                    .setDecompressConcatenated(true)
                    .setMemoryLimitKiB(MAX_7Z_MEMORY_KIB)
                    .get();
            default -> throw new IOException("unsupported compressed format");
        };
    }

    private void scanTarStream(InputStream stream, int archiveLength, int depth,
                               boolean downloadCandidate, HttpsShieldDownloadProtectionMode mode, Budget budget,
                               Result result) {
        try (TarArchiveInputStream tar = new TarArchiveInputStream(stream, TAR_BLOCK_SIZE, TAR_BLOCK_SIZE)) {
            Set<String> seenNames = new HashSet<>();
            int count = 0;
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                if (shouldStop(result, mode)) {
                    return;
                }
                if (budget.isExpired()) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                count++;
                if (count > MAX_ARCHIVE_ENTRIES) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                String name = safeName(entry.getName());
                if (checkPathTraversal(name, mode, result)) {
                    return;
                }
                if (!entry.isDirectory() && !seenNames.add(normalizeName(name))) {
                    result.addAnomaly(REASON_OVERLAP);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                }
                if (entry.isDirectory() || entry.isLink() || entry.isSymbolicLink()) {
                    continue;
                }
                byte[] entryBytes = readEntry(tar, Math.min(maxEntryBytes, ratioLimit(archiveLength)),
                        budget, result);
                if (entryBytes == null) {
                    return;
                }
                if (entry.getSize() >= 0 && entryBytes.length < entry.getSize()) {
                    result.addAnomaly(REASON_CORRUPT);
                    if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                        return;
                    }
                }
                scanEntryContent(name, entryBytes, depth, downloadCandidate, mode, budget, result, false);
            }
            if (!shouldStop(result, mode)) {
                // TAR parsers stop at the end-of-archive marker; scan trailing data (for example
                // a second concatenated GZIP member or unexpected non-zero padding) instead of
                // silently ignoring it. Normal zero TAR padding is skipped without content scans.
                byte[] trailing = readTrailing(stream, maxEntryBytes, budget, result);
                if (trailing == null) {
                    return;
                }
                if (trailing.length > 0 && !isAllZero(trailing)) {
                    scanEntryContent("", trailing, depth, downloadCandidate, mode, budget, result, false);
                }
            }
        } catch (ScanLimitException e) {
            result.addAnomaly(REASON_LIMIT);
        } catch (MemoryLimitException e) {
            result.addAnomaly(REASON_LIMIT);
        } catch (IOException | RuntimeException e) {
            if (isLimitException(e)) {
                result.addAnomaly(REASON_LIMIT);
            } else if (!result.isMalicious()) {
                result.addAnomaly(REASON_CORRUPT);
            }
        }
    }

    private byte[] readTrailing(InputStream in, long limit, Budget budget, Result result) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        long read = 0;
        while (true) {
            if (budget.isExpired()) {
                result.addAnomaly(REASON_LIMIT);
                return null;
            }
            long allowed = Math.min(READ_BUFFER_SIZE, limit - read);
            if (allowed <= 0) {
                int probe = in.read(buffer, 0, 1);
                if (probe < 0) {
                    return out.toByteArray();
                }
                result.addAnomaly(REASON_LIMIT);
                return null;
            }
            int n = in.read(buffer, 0, (int) allowed);
            if (n < 0) {
                return out.toByteArray();
            }
            if (n == 0) {
                continue;
            }
            read += n;
            out.write(buffer, 0, n);
        }
    }

    private static boolean isAllZero(byte[] data) {
        for (byte b : data) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    private void scanEntryContent(String entryName, byte[] entryBytes, int depth, boolean downloadCandidate,
                                  HttpsShieldDownloadProtectionMode mode, Budget budget, Result result,
                                  boolean documentXmlTextPart) {
        if (result.isMalicious() || result.isLimitExceeded()) {
            return;
        }
        if (entryBytes != null && entryBytes.length > 0 && !documentXmlTextPart) {
            if (HttpsShieldDownloadProtectionResponseProcessor.containsEicar(entryBytes)) {
                result.setMaliciousReason("EICAR");
                return;
            }
            if (HttpsShieldDownloadProtectionResponseProcessor.hasExecutableMagic(entryBytes)) {
                result.setMaliciousReason("executable magic");
                return;
            }
            if (downloadCandidate
                    && HttpsShieldDownloadProtectionResponseProcessor.containsPowerShellEncodedCommand(entryBytes)) {
                result.setMaliciousReason("PowerShell encoded command");
                return;
            }
            if (downloadCandidate && budget.clamAvEntryScansRemaining > 0) {
                budget.clamAvEntryScansRemaining--;
                if (isInfected(entryBytes)) {
                    result.setMaliciousReason("ClamAV");
                    return;
                }
            }
        }
        if (entryBytes != null) {
            Format nested = detectFormat(entryBytes);
            if (nested != null) {
                if (depth >= MAX_ARCHIVE_DEPTH) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                boolean nestedDocument = nested == Format.ZIP && isDocumentArchiveName(entryName);
                scanFormat(nested, entryBytes, depth + 1, downloadCandidate, mode, budget, result, nestedDocument);
                if (shouldStop(result, mode) || (mode == HttpsShieldDownloadProtectionMode.STRICT
                        && result.getAnomalyReason() != null)) {
                    return;
                }
            } else if (isArchiveFileName(entryName)) {
                if (depth >= MAX_ARCHIVE_DEPTH) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                result.addAnomaly(REASON_CORRUPT);
                if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                    return;
                }
            }
        }
        if (HttpsShieldDownloadProtectionResponseProcessor.hasDangerousDoubleOrHiddenExtension(entryName)) {
            result.setMaliciousReason(REASON_DOUBLE_EXTENSION);
            return;
        }
        if (mode == HttpsShieldDownloadProtectionMode.STRICT
                && HttpsShieldDownloadProtectionResponseProcessor.isDangerousExtension(entryName)) {
            result.setMaliciousReason(REASON_DANGEROUS_TYPE);
        }
    }

    private byte[] readEntry(InputStream in, long entryLimit, Budget budget, Result result) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        long read = 0;
        while (true) {
            if (budget.isExpired()) {
                result.addAnomaly(REASON_LIMIT);
                return null;
            }
            long allowed = Math.min(READ_BUFFER_SIZE,
                    Math.min(entryLimit - read, budget.remaining));
            if (allowed <= 0) {
                int probe = in.read(buffer, 0, 1);
                if (probe < 0) {
                    return out.toByteArray();
                }
                result.addAnomaly(REASON_LIMIT);
                return null;
            }
            int n = in.read(buffer, 0, (int) allowed);
            if (n < 0) {
                return out.toByteArray();
            }
            if (n == 0) {
                continue;
            }
            read += n;
            budget.remaining -= n;
            out.write(buffer, 0, n);
        }
    }

    private boolean checkPathTraversal(String name, HttpsShieldDownloadProtectionMode mode, Result result) {
        if (hasUnsafePath(name)) {
            result.addAnomaly(REASON_TRAVERSAL);
            return mode == HttpsShieldDownloadProtectionMode.STRICT;
        }
        return false;
    }

    private boolean isInfected(byte[] entryBytes) {
        try {
            return malwareScanner.scan(entryBytes) == HttpsShieldMalwareScanner.ScanResult.INFECTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean shouldStop(Result result, HttpsShieldDownloadProtectionMode mode) {
        return result.isMalicious()
                || result.isLimitExceeded()
                || (mode == HttpsShieldDownloadProtectionMode.STRICT && result.getAnomalyReason() != null);
    }

    private static boolean isLimitException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof ScanLimitException || current instanceof MemoryLimitException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isEncryptedRarFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof WrongPasswordException
                    || current instanceof UnsupportedRarEncryptedException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("password") || lower.contains("encrypted")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static EntryRange zipEntryRange(byte[] archive, ZipArchiveEntry entry) {
        long offset = entry.getLocalHeaderOffset();
        if (offset < 0 || offset + 30 > archive.length || !hasLocalFileHeader(archive, (int) offset)) {
            return null;
        }
        int nameLength = readUInt16LE(archive, (int) offset + 26);
        int extraLength = readUInt16LE(archive, (int) offset + 28);
        long dataStart = offset + 30L + nameLength + extraLength;
        long compressedSize = entry.getCompressedSize();
        if (compressedSize < 0 || dataStart < 0 || dataStart > archive.length
                || compressedSize > archive.length - dataStart) {
            return null;
        }
        return new EntryRange(offset, dataStart + compressedSize);
    }

    private static boolean hasOverlappingRanges(List<EntryRange> ranges) {
        if (ranges.size() < 2) {
            return false;
        }
        List<EntryRange> sorted = new ArrayList<>(ranges);
        sorted.sort(Comparator.comparingLong(range -> range.start));
        long maxEnd = sorted.get(0).end;
        for (int i = 1; i < sorted.size(); i++) {
            EntryRange range = sorted.get(i);
            if (range.start < maxEnd) {
                return true;
            }
            maxEnd = Math.max(maxEnd, range.end);
        }
        return false;
    }

    private static boolean hasLocalFileHeader(byte[] archive, int offset) {
        return offset >= 0 && offset + 4 <= archive.length
                && archive[offset] == 'P' && archive[offset + 1] == 'K'
                && archive[offset + 2] == 0x03 && archive[offset + 3] == 0x04;
    }

    private static int readUInt16LE(byte[] data, int offset) {
        if (offset < 0 || offset + 2 > data.length) {
            return 0;
        }
        return (data[offset] & 0xff) | ((data[offset + 1] & 0xff) << 8);
    }

    private static boolean hasUnsafePath(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        if (name.indexOf('\0') >= 0) {
            return true;
        }
        String normalized = name.replace('\\', '/');
        if (normalized.startsWith("/")) {
            return true;
        }
        if (normalized.length() >= 2 && Character.isLetter(normalized.charAt(0))
                && normalized.charAt(1) == ':') {
            return true;
        }
        for (String segment : normalized.split("/")) {
            if ("..".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeName(String name) {
        return safeName(name).replace('\\', '/');
    }

    private static String safeName(String name) {
        return name != null ? name : "";
    }

    private static boolean isOoxmlContainer(List<ZipArchiveEntry> entries) {
        for (ZipArchiveEntry entry : entries) {
            String normalized = normalizeName(safeName(entry.getName())).toLowerCase(Locale.ROOT);
            if ("[content_types].xml".equals(normalized)
                    || "word/document.xml".equals(normalized)
                    || "xl/workbook.xml".equals(normalized)
                    || "ppt/presentation.xml".equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDocumentXmlTextPart(String entryName) {
        String extension = HttpsShieldDownloadProtectionResponseProcessor.getExtension(entryName);
        if (!"xml".equals(extension) && !"rels".equals(extension) && !"rdf".equals(extension)) {
            return false;
        }
        String normalized = normalizeName(entryName).toLowerCase(Locale.ROOT);
        // ODF Basic macro code is stored in XML parts and is executable script content.
        return !(normalized.contains("basic/") && normalized.endsWith(".xml"));
    }

    private static boolean isTarHeader(byte[] header, int length) {
        if (header == null || length < TAR_BLOCK_SIZE || header.length < TAR_BLOCK_SIZE) {
            return false;
        }
        long storedChecksum = parseTarNumber(header, 148, 8);
        if (storedChecksum < 0) {
            return false;
        }
        long unsignedSum = 0;
        long signedSum = 0;
        for (int i = 0; i < TAR_BLOCK_SIZE; i++) {
            int value = (i >= 148 && i < 156) ? 0x20 : (header[i] & 0xff);
            unsignedSum += value;
            if (i >= 148 && i < 156) {
                signedSum += 0x20;
            } else {
                signedSum += header[i];
            }
        }
        boolean checksumMatches = storedChecksum == unsignedSum || storedChecksum == signedSum;
        if (!checksumMatches) {
            return false;
        }
        boolean ustarMagic = header[257] == 'u' && header[258] == 's' && header[259] == 't'
                && header[260] == 'a' && header[261] == 'r';
        boolean hasName = false;
        for (int i = 0; i < 100; i++) {
            if (header[i] != 0) {
                hasName = true;
                break;
            }
        }
        if (!hasName) {
            return false;
        }
        long size = parseTarNumber(header, 124, 12);
        return ustarMagic || size >= 0;
    }

    private static long parseTarNumber(byte[] data, int offset, int length) {
        int pos = offset;
        int end = offset + length;
        while (pos < end && (data[pos] == 0 || data[pos] == ' ')) {
            pos++;
        }
        if (pos >= end) {
            return 0;
        }
        if ((data[pos] & 0x80) != 0) {
            // GNU base-256 numeric encoding.
            long value = data[pos] & 0x7f;
            for (int i = pos + 1; i < end; i++) {
                value = (value << 8) | (data[i] & 0xff);
                if (value < 0) {
                    return -1;
                }
            }
            return value;
        }
        long value = 0;
        boolean digits = false;
        while (pos < end) {
            int c = data[pos] & 0xff;
            if (c >= '0' && c <= '7') {
                value = (value << 3) + (c - '0');
                digits = true;
            } else if (c != 0 && c != ' ') {
                return -1;
            }
            pos++;
        }
        return digits ? value : 0;
    }

    static boolean hasZipMagic(byte[] content) {
        if (content == null || content.length < 4) {
            return false;
        }
        return content[0] == 'P' && content[1] == 'K'
                && ((content[2] == 0x03 && content[3] == 0x04)
                || (content[2] == 0x05 && content[3] == 0x06)
                || (content[2] == 0x07 && content[3] == 0x08));
    }

    static Format detectFormat(byte[] content) {
        if (content == null || content.length < 4) {
            return null;
        }
        if (hasZipMagic(content)) {
            return Format.ZIP;
        }
        if (hasRarMagic(content)) {
            return Format.RAR;
        }
        if (content.length >= 6 && content[0] == '7' && content[1] == 'z'
                && content[2] == (byte) 0xbc && content[3] == (byte) 0xaf
                && content[4] == 0x27 && content[5] == 0x1c) {
            return Format.SEVEN_Z;
        }
        if (content[0] == 0x1f && content[1] == (byte) 0x8b
                && (content.length < 3 || content[2] == 0x08)) {
            return Format.GZIP;
        }
        if (content[0] == 'B' && content[1] == 'Z' && content[2] == 'h'
                && content[3] >= '1' && content[3] <= '9') {
            return Format.BZIP2;
        }
        if (content.length >= 6 && content[0] == (byte) 0xfd && content[1] == '7'
                && content[2] == 'z' && content[3] == 'X' && content[4] == 'Z'
                && content[5] == 0x00) {
            return Format.XZ;
        }
        if (isTarHeader(content, content.length)) {
            return Format.TAR;
        }
        return null;
    }

    static boolean hasArchiveMagic(byte[] content) {
        return detectFormat(content) != null;
    }

    private static boolean isRar4HeaderEncrypted(byte[] archive) {
        if (archive == null || archive.length < 20 || archive[6] != 0x00) {
            return false;
        }
        // RAR4 marker (7 bytes), main header CRC (2), type 0x73 (1), flags (2, little-endian).
        if (archive[7 + 2] != 0x73) {
            return false;
        }
        int flags = (archive[10] & 0xff) | ((archive[11] & 0xff) << 8);
        return (flags & 0x0080) != 0;
    }

    private static boolean isRar5HeaderEncrypted(byte[] archive) {
        if (archive == null || archive.length < 16 || archive[6] != 0x01 || archive[7] != 0x00) {
            return false;
        }
        int offset = 8;
        for (int blocks = 0; blocks < MAX_ARCHIVE_ENTRIES && offset + 5 <= archive.length; blocks++) {
            long[] size = readRar5Vint(archive, offset + 4);
            if (size == null || size[0] <= 0 || size[0] > Integer.MAX_VALUE) {
                return false;
            }
            int dataStart = (int) size[1];
            long endLong = dataStart + size[0];
            if (endLong > archive.length) {
                return false;
            }
            int end = (int) endLong;
            long[] type = readRar5Vint(archive, dataStart);
            if (type == null) {
                return false;
            }
            long[] flags = readRar5Vint(archive, (int) type[1]);
            if (flags == null) {
                return false;
            }
            int fieldsPos = (int) flags[1];
            long dataSize = 0;
            if ((flags[0] & 0x01) != 0) {
                long[] extraSize = readRar5Vint(archive, fieldsPos);
                if (extraSize == null) {
                    return false;
                }
                fieldsPos = (int) extraSize[1];
            }
            if ((flags[0] & 0x02) != 0) {
                long[] dataSizeRead = readRar5Vint(archive, fieldsPos);
                if (dataSizeRead == null) {
                    return false;
                }
                dataSize = dataSizeRead[0];
            }
            if (type[0] == 4) {
                return true;
            }
            long next = endLong + dataSize;
            if (next <= offset || next > archive.length) {
                return false;
            }
            offset = (int) next;
        }
        return false;
    }

    private static long[] readRar5Vint(byte[] data, int offset) {
        if (data == null || offset < 0 || offset >= data.length) {
            return null;
        }
        long value = 0;
        int shift = 0;
        int pos = offset;
        while (pos < data.length && pos - offset < 10) {
            int b = data[pos] & 0xff;
            value |= (long) (b & 0x7f) << shift;
            pos++;
            if ((b & 0x80) == 0) {
                return new long[]{ value, pos };
            }
            shift += 7;
        }
        return null;
    }

    private static boolean hasRarMagic(byte[] content) {
        if (content == null || content.length < 7) {
            return false;
        }
        return content[0] == 'R' && content[1] == 'a' && content[2] == 'r'
                && content[3] == '!' && content[4] == 0x1a && content[5] == 0x07
                && ((content[6] == 0x00)
                || (content[6] == 0x01 && content.length >= 8 && content[7] == 0x00));
    }

    private static boolean hasEndOfCentralDirectory(byte[] archive) {
        return findEndOfCentralDirectory(archive, false) >= 0;
    }

    private static int readEocdTotalEntries(byte[] archive) {
        int offset = findEndOfCentralDirectory(archive, true);
        if (offset < 0) {
            offset = findEndOfCentralDirectory(archive, false);
        }
        if (offset < 0) {
            return -1;
        }
        int total = (archive[offset + 10] & 0xff) | ((archive[offset + 11] & 0xff) << 8);
        return total == 0xffff || total == 0xfffe ? -1 : total;
    }

    private static int findEndOfCentralDirectory(byte[] archive, boolean requireCommentMatch) {
        if (archive == null || archive.length < 22) {
            return -1;
        }
        int earliest = Math.max(0, archive.length - (0xFFFF + 22));
        for (int i = archive.length - 22; i >= earliest; i--) {
            if (archive[i] == 'P' && archive[i + 1] == 'K'
                    && archive[i + 2] == 0x05 && archive[i + 3] == 0x06) {
                if (!requireCommentMatch) {
                    return i;
                }
                int commentLength = (archive[i + 20] & 0xff) | ((archive[i + 21] & 0xff) << 8);
                if (i + 22 + commentLength == archive.length) {
                    return i;
                }
            }
        }
        return -1;
    }

    static boolean isDocumentArchiveName(String fileName) {
        return DOCUMENT_ARCHIVE_EXTENSIONS.contains(
                HttpsShieldDownloadProtectionResponseProcessor.getExtension(fileName));
    }

    static boolean isArchiveFileName(String fileName) {
        return ARCHIVE_EXTENSIONS.contains(
                HttpsShieldDownloadProtectionResponseProcessor.getExtension(fileName));
    }

    private static long ratioLimit(int archiveLength) {
        return Math.max(MIN_RATIO_UNCOMPRESSED_BYTES, (long) archiveLength * MAX_COMPRESSION_RATIO);
    }

    enum Format {
        ZIP, RAR, SEVEN_Z, TAR, GZIP, BZIP2, XZ
    }

    static final class Result {
        private String maliciousReason;
        private String anomalyReason;
        private boolean limitExceeded;

        boolean isMalicious() {
            return maliciousReason != null;
        }

        String getMaliciousReason() {
            return maliciousReason;
        }

        String getAnomalyReason() {
            return anomalyReason;
        }

        boolean isLimitExceeded() {
            return limitExceeded;
        }

        void setMaliciousReason(String reason) {
            if (this.maliciousReason == null) {
                this.maliciousReason = reason;
            }
        }

        void addAnomaly(String reason) {
            if (REASON_LIMIT.equals(reason)) {
                limitExceeded = true;
            }
            if (this.anomalyReason == null || REASON_LIMIT.equals(reason)) {
                this.anomalyReason = reason;
            }
        }
    }

    private static final class Budget {
        long remaining;
        int clamAvEntryScansRemaining = MAX_CLAMAV_ENTRY_SCANS;
        private final LongSupplier nanoTime;
        private final long deadlineNanos;

        Budget(int maxTotalBytes, LongSupplier nanoTime, long scanTimeBudgetNanos) {
            this.remaining = maxTotalBytes;
            this.nanoTime = nanoTime;
            this.deadlineNanos = nanoTime.getAsLong() + scanTimeBudgetNanos;
        }

        boolean isExpired() {
            return nanoTime.getAsLong() - deadlineNanos > 0;
        }
    }

    private record EntryRange(long start, long end) {
    }

    private static final class ScanLimitException extends IOException {
        ScanLimitException() {
            super("archive scan limit exceeded");
        }
    }

    private static final class ArchiveStreamLimiter extends FilterInputStream {
        private final long maxBytes;
        private final Budget budget;
        private long consumed;

        ArchiveStreamLimiter(InputStream in, long maxBytes, Budget budget) {
            super(in);
            this.maxBytes = maxBytes;
            this.budget = budget;
        }

        @Override
        public int read() throws IOException {
            if (budget.isExpired()) {
                throw new ScanLimitException();
            }
            if (consumed >= maxBytes) {
                int probe = super.read();
                if (probe < 0) {
                    return -1;
                }
                throw new ScanLimitException();
            }
            int value = super.read();
            if (value >= 0) {
                consumed++;
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (budget.isExpired()) {
                throw new ScanLimitException();
            }
            long remaining = maxBytes - consumed;
            if (remaining <= 0) {
                int probe = super.read();
                if (probe < 0) {
                    return -1;
                }
                throw new ScanLimitException();
            }
            int toRead = (int) Math.min(len, remaining);
            int n = super.read(b, off, toRead);
            if (n > 0) {
                consumed += n;
            }
            return n;
        }
    }

    private static final class LimitedOutputStream extends OutputStream {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final long limit;
        private final Budget budget;

        LimitedOutputStream(long limit, Budget budget) {
            this.limit = limit;
            this.budget = budget;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return;
            }
            if (budget.isExpired() || out.size() + (long) len > limit || len > budget.remaining) {
                throw new ScanLimitException();
            }
            out.write(b, off, len);
            budget.remaining -= len;
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    private static final class SevenZEntryInputStream extends InputStream {
        private final SevenZFile file;

        SevenZEntryInputStream(SevenZFile file) {
            this.file = file;
        }

        @Override
        public int read() throws IOException {
            return file.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return file.read(b, off, len);
        }
    }
}
