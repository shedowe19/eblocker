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

import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Scans ZIP archives in memory without extracting entries to disk.
 * <p>
 * Entries are checked for the EICAR test string, executable magic bytes,
 * PowerShell encoded commands (for download candidates), optional ClamAV
 * results and suspicious names. Nested ZIP archives are scanned recursively
 * up to {@link #MAX_ARCHIVE_DEPTH}.
 * <p>
 * Resource use is bounded by an entry count limit, per-entry and total
 * decompressed byte limits, a compression ratio limit and a streaming read
 * limit. Malicious content blocks in STANDARD and STRICT. Archive anomalies
 * (encrypted, corrupt/unsupported, or limit exceeded) are reported to the
 * caller, which fails open in STANDARD and blocks in STRICT.
 * <p>
 * Office/ODF/EPUB documents are also ZIP containers, but are not unpacked and
 * scanned for EICAR text in their XML parts. They remain subject to the normal
 * raw byte signature scan and file name policy.
 */
final class HttpsShieldZipScanner {

    static final int MAX_ARCHIVE_ENTRIES = 512;
    static final int MAX_ARCHIVE_DEPTH = 3;
    static final int MAX_COMPRESSION_RATIO = 100;
    static final int MAX_CLAMAV_ENTRY_SCANS = 32;

    private static final int MIN_RATIO_UNCOMPRESSED_BYTES = 64 * 1024;
    private static final int READ_BUFFER_SIZE = 8 * 1024;

    private static final String REASON_LIMIT = "archive scan limit exceeded";
    private static final String REASON_ENCRYPTED = "encrypted archive";
    private static final String REASON_CORRUPT = "corrupt or unsupported archive";
    private static final String REASON_DOUBLE_EXTENSION = "double or hidden extension in archive";
    private static final String REASON_DANGEROUS_TYPE = "dangerous file type in archive";

    private static final Set<String> DOCUMENT_ARCHIVE_EXTENSIONS = Set.of(
            "docx", "docm", "dotx", "dotm", "xlsx", "xlsm", "xltx", "xltm",
            "pptx", "pptm", "potx", "potm", "odt", "ods", "odp", "odg", "odf", "odb", "epub"
    );

    private final HttpsShieldMalwareScanner malwareScanner;
    private final int maxEntryBytes;
    private final int maxTotalBytes;

    HttpsShieldZipScanner(HttpsShieldMalwareScanner malwareScanner, int maxScanBytes) {
        this.malwareScanner = malwareScanner != null ? malwareScanner : new HttpsShieldClamAvScanner();
        int limit = maxScanBytes > 0
                ? maxScanBytes
                : HttpsShieldDownloadProtectionResponseProcessor.DEFAULT_MAX_SCAN_BYTES;
        this.maxEntryBytes = limit;
        this.maxTotalBytes = limit;
    }

    Result scan(byte[] archive, boolean downloadCandidate, HttpsShieldDownloadProtectionMode mode) {
        Result result = new Result();
        scanArchive(archive, 1, downloadCandidate, mode, new Budget(maxTotalBytes), result);
        return result;
    }

    private void scanArchive(byte[] archive, int depth, boolean downloadCandidate,
                             HttpsShieldDownloadProtectionMode mode, Budget budget, Result result) {
        if (archive == null || !hasZipMagic(archive) || !hasEndOfCentralDirectory(archive)) {
            result.addAnomaly(REASON_CORRUPT);
            return;
        }
        int entryCount = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (result.isMalicious()
                        || (mode == HttpsShieldDownloadProtectionMode.STRICT && result.getAnomalyReason() != null)) {
                    return;
                }
                entryCount++;
                if (entryCount > MAX_ARCHIVE_ENTRIES) {
                    result.addAnomaly(REASON_LIMIT);
                    return;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                // Size and ratio limits are enforced on the actual decompressed stream
                // rather than trusting header-declared sizes.
                byte[] entryBytes = readEntry(zip, archive.length, budget, result);
                if (entryBytes == null) {
                    return;
                }
                String entryName = entry.getName() != null ? entry.getName() : "";
                boolean documentArchiveEntry = isDocumentArchiveName(entryName) && hasZipMagic(entryBytes);
                if (!documentArchiveEntry) {
                    if (entryBytes.length > 0) {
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
                    if (hasZipMagic(entryBytes)
                            || "zip".equals(HttpsShieldDownloadProtectionResponseProcessor.getExtension(entryName))) {
                        if (depth >= MAX_ARCHIVE_DEPTH) {
                            result.addAnomaly(REASON_LIMIT);
                            return;
                        }
                        scanArchive(entryBytes, depth + 1, downloadCandidate, mode, budget, result);
                        if (result.isMalicious()) {
                            return;
                        }
                        if (REASON_LIMIT.equals(result.getAnomalyReason())) {
                            return;
                        }
                        if (mode == HttpsShieldDownloadProtectionMode.STRICT && result.getAnomalyReason() != null) {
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
                    return;
                }
            }
        } catch (ZipException e) {
            result.addAnomaly(isEncryptedException(e) ? REASON_ENCRYPTED : REASON_CORRUPT);
        } catch (IOException | RuntimeException e) {
            result.addAnomaly(REASON_CORRUPT);
        }
    }

    private byte[] readEntry(ZipInputStream zip, int archiveLength, Budget budget, Result result) throws IOException {
        long entryLimit = Math.min(maxEntryBytes, ratioLimit(archiveLength));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        long read = 0;
        while (true) {
            long allowed = Math.min(READ_BUFFER_SIZE,
                    Math.min(entryLimit - read, budget.remaining));
            if (allowed <= 0) {
                int probe;
                do {
                    probe = zip.read(buffer, 0, 1);
                } while (probe == 0);
                if (probe < 0) {
                    return out.toByteArray();
                }
                result.addAnomaly(REASON_LIMIT);
                return null;
            }
            int n = zip.read(buffer, 0, (int) allowed);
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

    private boolean isInfected(byte[] entryBytes) {
        try {
            return malwareScanner.scan(entryBytes) == HttpsShieldMalwareScanner.ScanResult.INFECTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static long ratioLimit(int archiveLength) {
        return Math.max(MIN_RATIO_UNCOMPRESSED_BYTES, (long) archiveLength * MAX_COMPRESSION_RATIO);
    }

    private static boolean isEncryptedException(ZipException exception) {
        String message = exception.getMessage();
        return message != null && message.toLowerCase(Locale.ROOT).contains("encrypted");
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

    private static boolean hasEndOfCentralDirectory(byte[] archive) {
        if (archive == null || archive.length < 22) {
            return false;
        }
        // ZIP archives end with an end-of-central-directory record followed by an
        // optional comment of up to 65535 bytes. ZipInputStream alone can silently
        // accept archives truncated after the last local entry, so verify the EOCD
        // marker is present.
        int earliest = Math.max(0, archive.length - (0xFFFF + 22));
        for (int i = archive.length - 22; i >= earliest; i--) {
            if (archive[i] == 'P' && archive[i + 1] == 'K'
                    && archive[i + 2] == 0x05 && archive[i + 3] == 0x06) {
                return true;
            }
        }
        return false;
    }

    static boolean isDocumentArchiveName(String fileName) {
        return DOCUMENT_ARCHIVE_EXTENSIONS.contains(
                HttpsShieldDownloadProtectionResponseProcessor.getExtension(fileName));
    }

    static final class Result {
        private String maliciousReason;
        private String anomalyReason;

        boolean isMalicious() {
            return maliciousReason != null;
        }

        String getMaliciousReason() {
            return maliciousReason;
        }

        String getAnomalyReason() {
            return anomalyReason;
        }

        void setMaliciousReason(String reason) {
            if (this.maliciousReason == null) {
                this.maliciousReason = reason;
            }
        }

        void addAnomaly(String reason) {
            if (this.anomalyReason == null) {
                this.anomalyReason = reason;
            }
        }
    }

    private static final class Budget {
        long remaining;
        int clamAvEntryScansRemaining = MAX_CLAMAV_ENTRY_SCANS;

        Budget(long remaining) {
            this.remaining = remaining;
        }
    }
}
