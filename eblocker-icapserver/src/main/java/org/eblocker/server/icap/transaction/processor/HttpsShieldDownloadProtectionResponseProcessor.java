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

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import org.eblocker.registration.ProductFeature;
import org.eblocker.server.common.RequireFeature;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTPS shield download and content protection (feature 3).
 * <ul>
 *     <li>STANDARD: blocks clearly malicious signatures (EICAR, executable
 *     magic in disguised downloads, PowerShell encoded commands, ClamAV if
 *     configured, optional VirusTotal hash lookup for download candidates)
 *     and dangerous double/hidden extensions. Archive containers (ZIP, RAR,
 *     7z, TAR, gzip/bzip2/xz, including compressed TAR and nested archives)
 *     and OOXML/ODF/EPUB document containers are inspected recursively for
 *     malicious entries; encrypted, corrupt, traversal, duplicate/overlapping
 *     or oversized archives are not blocked in STANDARD (fail-open).</li>
 *     <li>STRICT: additionally blocks risky executable/installer/script file
 *     types by extension, Content-Type or magic and cross-domain password
 *     forms in HTML responses. It also blocks suspicious archive anomalies
 *     (encrypted, corrupt/unsupported, path traversal, duplicate/overlapping
 *     entries or scan limits exceeded) and dangerous entry extensions inside
 *     archives.</li>
 * </ul>
 * Runs after DecompressProcessor and before CompressProcessor. Binary content is
 * only scanned and never modified.
 */
@RequireFeature(ProductFeature.PRO)
@Singleton
public class HttpsShieldDownloadProtectionResponseProcessor implements TransactionProcessor {

    private static final Logger log = LoggerFactory.getLogger(HttpsShieldDownloadProtectionResponseProcessor.class);

    static final int DEFAULT_MAX_SCAN_BYTES = 8 * 1024 * 1024;

    private static final String EICAR_MARKER = "eicar-standard-antivirus-test-file";
    private static final Pattern POWERSHELL_ENCODED_COMMAND = Pattern.compile(
            "(?is)\\b(?:powershell(?:\\.exe)?|pwsh(?:\\.exe)?)\\b.{0,300}?\\s-(?:e|ec|enc|encodedcommand)(?:\\s|$|[\"'])");
    private static final Pattern FILENAME_STAR = Pattern.compile(
            "(?i)filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)");
    private static final Pattern FILENAME = Pattern.compile(
            "(?i)filename\\s*=\\s*(?:\"([^\"]*)\"|([^;]+))");

    private static final Set<String> DANGEROUS_EXTENSIONS = Set.of(
            "exe", "msi", "msp", "com", "scr", "cpl", "lnk", "bat", "cmd", "ps1", "psm1",
            "vbs", "vbe", "jse", "wsf", "wsh", "hta", "reg", "jar", "apk", "appimage", "dll", "sh", "js"
    );

    private static final Set<String> DANGEROUS_CONTENT_TYPES = Set.of(
            "application/x-msdownload",
            "application/x-msdos-program",
            "application/x-dosexec",
            "application/x-executable",
            "application/x-msi",
            "application/x-msi-package",
            "application/x-ms-installer",
            "application/x-installer",
            "application/java-archive",
            "application/vnd.android.package-archive",
            "application/x-sh",
            "application/x-shellscript",
            "application/x-powershell",
            "application/hta",
            "application/x-hta",
            "application/x-vbs",
            "application/x-ms-shortcut",
            "application/vnd.microsoft.portable-executable"
    );

    private static final Set<String> LIKELY_DOWNLOAD_CONTENT_TYPES = Set.of(
            "application/octet-stream",
            "application/pdf",
            "application/zip",
            "application/x-zip-compressed",
            "application/zip-compressed",
            "application/x-rar-compressed",
            "application/vnd.rar",
            "application/x-7z-compressed",
            "application/gzip",
            "application/x-gzip",
            "application/x-tar",
            "application/x-bzip2",
            "application/x-bzip",
            "application/x-xz",
            "application/msword",
            "application/vnd.ms-excel",
            "application/vnd.ms-powerpoint"
    );

    private static final Set<String> ARCHIVE_CONTENT_TYPES = Set.of(
            "application/zip",
            "application/x-zip-compressed",
            "application/zip-compressed",
            "application/x-rar-compressed",
            "application/x-rar",
            "application/vnd.rar",
            "application/x-7z-compressed",
            "application/gzip",
            "application/x-gzip",
            "application/x-tar",
            "application/x-bzip2",
            "application/x-bzip",
            "application/x-xz"
    );

    private static final Set<String> BENIGN_EXTENSIONS = Set.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "csv",
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "zip", "rar", "7z", "tar", "gz",
            "mp3", "mp4", "avi", "mov", "mkv", "html", "htm", "xml", "json"
    );

    private static final Set<String> SUBRESOURCE_DESTINATIONS = Set.of(
            "script", "style", "image", "font", "audio", "video", "manifest", "worker",
            "sharedworker", "serviceworker", "track"
    );

    private final FeatureServiceSubscriber featureService;
    private final BaseURLs baseURLs;
    private final HttpsShieldMalwareScanner malwareScanner;
    private final HttpsShieldMalwareScanner virusTotalScanner;
    private final HttpsShieldArchiveScanner archiveScanner;
    private final int maxScanBytes;

    @Inject
    public HttpsShieldDownloadProtectionResponseProcessor(FeatureServiceSubscriber featureService, BaseURLs baseURLs) {
        this(featureService, baseURLs, new HttpsShieldClamAvScanner(),
                new HttpsShieldVirusTotalScanner(featureService::getHttpsShieldVirusTotalApiKey),
                DEFAULT_MAX_SCAN_BYTES);
    }

    HttpsShieldDownloadProtectionResponseProcessor(FeatureServiceSubscriber featureService,
                                                  BaseURLs baseURLs,
                                                  HttpsShieldMalwareScanner malwareScanner,
                                                  int maxScanBytes) {
        this(featureService, baseURLs, malwareScanner, HttpsShieldVirusTotalScanner.disabled(), maxScanBytes);
    }

    HttpsShieldDownloadProtectionResponseProcessor(FeatureServiceSubscriber featureService,
                                                  BaseURLs baseURLs,
                                                  HttpsShieldMalwareScanner malwareScanner,
                                                  HttpsShieldMalwareScanner virusTotalScanner,
                                                  int maxScanBytes) {
        this.featureService = featureService;
        this.baseURLs = baseURLs;
        this.malwareScanner = malwareScanner != null ? malwareScanner : new HttpsShieldClamAvScanner();
        this.virusTotalScanner = virusTotalScanner != null
                ? virusTotalScanner
                : HttpsShieldVirusTotalScanner.disabled();
        this.maxScanBytes = maxScanBytes > 0 ? maxScanBytes : DEFAULT_MAX_SCAN_BYTES;
        this.archiveScanner = new HttpsShieldArchiveScanner(this.malwareScanner, this.maxScanBytes);
    }

    @Override
    public boolean process(Transaction transaction) {
        if (transaction == null || transaction.isRequest()) {
            return true;
        }
        HttpsShieldDownloadProtectionMode mode = featureService.getHttpsShieldDownloadProtectionMode();
        if (mode == null || mode == HttpsShieldDownloadProtectionMode.OFF) {
            return true;
        }
        if (HttpsShieldSupport.isExcluded(transaction, baseURLs)) {
            return true;
        }
        FullHttpResponse response = transaction.getResponse();
        if (response == null || response.status() == null || response.status().code() != 200) {
            return true;
        }

        String url = transaction.getUrl();
        String contentType = response.headers().get(HttpHeaderNames.CONTENT_TYPE);
        boolean attachment = isAttachment(response);
        boolean renderedHtml = isHtmlContentType(contentType) && !attachment;
        boolean dangerousContentType = isDangerousContentType(contentType);
        boolean subresource = isSubresourceDestination(transaction);
        List<String> fileNames = collectFileNames(response, url);
        boolean jsAsWebAsset = isJavaScriptContentType(contentType)
                && fileNames.stream().anyMatch(name -> "js".equals(getExtension(name)));
        boolean filenamePolicyApplies = attachment || dangerousContentType || (!subresource && !jsAsWebAsset);

        boolean dangerousExtension = fileNames.stream()
                .anyMatch(HttpsShieldDownloadProtectionResponseProcessor::isDangerousExtension);
        boolean doubleExtension = fileNames.stream()
                .anyMatch(HttpsShieldDownloadProtectionResponseProcessor::hasDangerousDoubleOrHiddenExtension);
        boolean suspiciousFilename = filenamePolicyApplies && (dangerousExtension || doubleExtension);
        boolean downloadCandidate = attachment
                || dangerousContentType
                || suspiciousFilename
                || isLikelyDownloadContentType(contentType);

        StringBuilder content = transaction.getContent();
        boolean contentScannable = content != null && content.length() <= maxScanBytes;
        byte[] contentBytes = contentScannable
                ? content.toString().getBytes(StandardCharsets.ISO_8859_1)
                : null;

        boolean blocked = false;
        String reason = null;
        if (contentScannable) {
            // Rendered HTML pages may legitimately mention the EICAR test string (for example
            // antivirus vendor documentation). Only scan them when they are served as a download.
            if (!renderedHtml && containsEicar(contentBytes)) {
                blocked = true;
                reason = "EICAR";
            } else if (hasExecutableMagic(contentBytes)) {
                blocked = true;
                reason = "executable magic";
            } else if (downloadCandidate && containsPowerShellEncodedCommand(contentBytes)) {
                blocked = true;
                reason = "PowerShell encoded command";
            } else if (downloadCandidate && malwareScanner.scan(contentBytes) == HttpsShieldMalwareScanner.ScanResult.INFECTED) {
                blocked = true;
                reason = "ClamAV";
            } else if (!renderedHtml) {
                boolean documentContainer = isDocumentContainer(contentType, fileNames, contentBytes);
                if (documentContainer || isArchiveCandidate(contentType, fileNames, attachment, downloadCandidate,
                        contentBytes)) {
                    HttpsShieldArchiveScanner.Result archiveResult = archiveScanner.scan(contentBytes,
                            downloadCandidate, mode, documentContainer);
                    if (archiveResult.getMaliciousReason() != null) {
                        blocked = true;
                        reason = archiveResult.getMaliciousReason();
                    } else if (archiveResult.getAnomalyReason() != null) {
                        if (mode == HttpsShieldDownloadProtectionMode.STRICT) {
                            blocked = true;
                            reason = archiveResult.getAnomalyReason();
                        } else {
                            log.debug("HTTPS shield archive scan stopped early for {} ({})", url,
                                    archiveResult.getAnomalyReason());
                        }
                    }
                }
            }
        }
        if (!blocked && filenamePolicyApplies && doubleExtension) {
            blocked = true;
            reason = "double or hidden extension";
        }
        if (!blocked && mode == HttpsShieldDownloadProtectionMode.STRICT
                && (dangerousContentType || (filenamePolicyApplies && dangerousExtension))) {
            blocked = true;
            reason = "dangerous file type";
        }
        if (!blocked && mode == HttpsShieldDownloadProtectionMode.STRICT
                && !downloadCandidate && !attachment && isHtmlContentType(contentType) && contentScannable) {
            String pageHost = HttpsShieldSupport.getTargetHost(transaction);
            if (HttpsShieldPhishingDetector.containsCrossDomainPasswordForm(content.toString(), pageHost)) {
                blocked = true;
                reason = "cross-domain password form";
            }
        }
        if (!blocked && contentScannable && downloadCandidate && !renderedHtml) {
            if (scanVirusTotal(contentBytes) == HttpsShieldMalwareScanner.ScanResult.INFECTED) {
                blocked = true;
                reason = "VirusTotal";
            }
        }

        if (blocked) {
            log.debug("HTTPS shield download protection blocked {} ({})", url, reason);
            transaction.block();
            return false;
        }
        return true;
    }

    private HttpsShieldMalwareScanner.ScanResult scanVirusTotal(byte[] contentBytes) {
        try {
            return virusTotalScanner.scan(contentBytes);
        } catch (RuntimeException e) {
            return HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE;
        }
    }

    private boolean isSubresourceDestination(Transaction transaction) {
        String destination;
        try {
            destination = transaction.getSecFetchDest();
        } catch (RuntimeException e) {
            destination = null;
        }
        return destination != null
                && SUBRESOURCE_DESTINATIONS.contains(destination.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isAttachment(FullHttpResponse response) {
        String disposition = response.headers().get(HttpHeaderNames.CONTENT_DISPOSITION);
        return disposition != null && disposition.toLowerCase(Locale.ROOT).contains("attachment");
    }

    private static List<String> collectFileNames(FullHttpResponse response, String url) {
        List<String> fileNames = new ArrayList<>();
        String disposition = response.headers().get(HttpHeaderNames.CONTENT_DISPOSITION);
        String dispositionName = extractContentDispositionFilename(disposition);
        if (dispositionName != null && !dispositionName.isBlank()) {
            fileNames.add(dispositionName);
        }
        String path = HttpsShieldMediaSupport.getPath(url);
        if (path != null) {
            String segment = path.substring(path.lastIndexOf('/') + 1);
            if (!segment.isEmpty()) {
                fileNames.add(urlDecode(segment));
            }
        }
        return fileNames;
    }

    private static String extractContentDispositionFilename(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Matcher star = FILENAME_STAR.matcher(header);
        if (star.find()) {
            return urlDecode(star.group(1).trim());
        }
        Matcher plain = FILENAME.matcher(header);
        if (plain.find()) {
            if (plain.group(1) != null) {
                // Quoted filename: keep trailing spaces/dots for hidden-extension detection.
                return urlDecode(plain.group(1));
            }
            String value = plain.group(2);
            if (value != null) {
                return urlDecode(value.trim());
            }
        }
        return null;
    }

    private static String urlDecode(String value) {
        if (value == null) {
            return null;
        }
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    static boolean isDangerousExtension(String fileName) {
        return DANGEROUS_EXTENSIONS.contains(getExtension(fileName));
    }

    static String getExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        String base = trimTrailingDotsAndSpaces(lastPathSegment(fileName)).toLowerCase(Locale.ROOT);
        int dot = base.lastIndexOf('.');
        if (dot < 0 || dot == base.length() - 1) {
            return "";
        }
        return base.substring(dot + 1);
    }

    static boolean hasDangerousDoubleOrHiddenExtension(String fileName) {
        if (fileName == null) {
            return false;
        }
        String raw = lastPathSegment(fileName).stripLeading();
        String normalized = trimTrailingDotsAndSpaces(raw);
        String lower = normalized.toLowerCase(Locale.ROOT);
        String[] parts = lower.split("\\.");
        if (parts.length >= 2) {
            String last = parts[parts.length - 1].trim();
            if (DANGEROUS_EXTENSIONS.contains(last)) {
                for (int i = 0; i < parts.length - 1; i++) {
                    if (BENIGN_EXTENSIONS.contains(parts[i].trim())) {
                        return true;
                    }
                }
            }
        }
        return !raw.equals(normalized) && DANGEROUS_EXTENSIONS.contains(getExtension(raw));
    }

    private static String lastPathSegment(String value) {
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    private static String trimTrailingDotsAndSpaces(String value) {
        int end = value.length();
        while (end > 0) {
            char c = value.charAt(end - 1);
            if (Character.isWhitespace(c) || c == '.') {
                end--;
            } else {
                break;
            }
        }
        return value.substring(0, end);
    }

    private static boolean isArchiveContentType(String contentType) {
        String base = baseContentType(contentType);
        return base != null && ARCHIVE_CONTENT_TYPES.contains(base);
    }

    private static boolean isDocumentArchive(String contentType, List<String> fileNames) {
        String base = baseContentType(contentType);
        if (base != null && (base.startsWith("application/vnd.openxmlformats-officedocument")
                || base.startsWith("application/vnd.oasis.opendocument")
                || base.startsWith("application/vnd.ms-")
                || "application/epub+zip".equals(base))) {
            return true;
        }
        return fileNames.stream().anyMatch(HttpsShieldArchiveScanner::isDocumentArchiveName);
    }

    private static boolean isZipDocumentContentType(String contentType) {
        String base = baseContentType(contentType);
        if (base == null) {
            return false;
        }
        return base.startsWith("application/vnd.openxmlformats-officedocument")
                || base.startsWith("application/vnd.oasis.opendocument")
                || "application/epub+zip".equals(base);
    }

    private static boolean isFlatXmlContentType(String contentType) {
        String base = baseContentType(contentType);
        return base != null && base.contains("flat-xml");
    }

    private static boolean isDocumentContainer(String contentType, List<String> fileNames, byte[] contentBytes) {
        if (isFlatXmlContentType(contentType)) {
            return false;
        }
        if (HttpsShieldArchiveScanner.hasZipMagic(contentBytes) && isDocumentArchive(contentType, fileNames)) {
            return true;
        }
        if (fileNames.stream().anyMatch(HttpsShieldArchiveScanner::isDocumentArchiveName)) {
            return true;
        }
        return isZipDocumentContentType(contentType);
    }

    private static boolean isArchiveCandidate(String contentType, List<String> fileNames, boolean attachment,
                                              boolean downloadCandidate, byte[] contentBytes) {
        if (HttpsShieldArchiveScanner.hasArchiveMagic(contentBytes)) {
            return true;
        }
        if (isArchiveContentType(contentType)) {
            return true;
        }
        boolean archiveFileName = fileNames.stream().anyMatch(HttpsShieldArchiveScanner::isArchiveFileName);
        return archiveFileName && (attachment || downloadCandidate);
    }

    private static boolean isDangerousContentType(String contentType) {
        String base = baseContentType(contentType);
        return base != null && DANGEROUS_CONTENT_TYPES.contains(base);
    }

    private static boolean isLikelyDownloadContentType(String contentType) {
        String base = baseContentType(contentType);
        if (base == null) {
            return false;
        }
        return LIKELY_DOWNLOAD_CONTENT_TYPES.contains(base)
                || base.startsWith("application/vnd.openxmlformats-officedocument")
                || base.startsWith("application/vnd.ms-");
    }

    private static boolean isHtmlContentType(String contentType) {
        String base = baseContentType(contentType);
        return "text/html".equals(base) || "application/xhtml+xml".equals(base);
    }

    private static boolean isJavaScriptContentType(String contentType) {
        String base = baseContentType(contentType);
        return base != null && (base.contains("javascript") || base.contains("ecmascript"));
    }

    private static String baseContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String base = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    static boolean containsEicar(byte[] content) {
        return new String(content, StandardCharsets.ISO_8859_1)
                .toLowerCase(Locale.ROOT)
                .contains(EICAR_MARKER);
    }

    static boolean hasExecutableMagic(byte[] content) {
        if (content == null || content.length < 2) {
            return false;
        }
        int b0 = content[0] & 0xff;
        int b1 = content[1] & 0xff;
        if (b0 == 'M' && b1 == 'Z') {
            return true;
        }
        if (content.length < 4) {
            return false;
        }
        int b2 = content[2] & 0xff;
        int b3 = content[3] & 0xff;
        if (b0 == 0x7f && b1 == 'E' && b2 == 'L' && b3 == 'F') {
            return true;
        }
        int magic = (b0 << 24) | (b1 << 16) | (b2 << 8) | b3;
        return magic == 0xfeedface
                || magic == 0xfeedfacf
                || magic == 0xcefaedfe
                || magic == 0xcffaedfe;
    }

    static boolean containsPowerShellEncodedCommand(byte[] content) {
        String text = new String(content, StandardCharsets.ISO_8859_1);
        return POWERSHELL_ENCODED_COMMAND.matcher(text).find();
    }
}
