/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.lists.easylist;

import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.easylist.EasyListLineParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EasyListSyntaxValidator {

    private static final Logger LOG = LoggerFactory.getLogger(EasyListSyntaxValidator.class);

    private static final String CHECKSUM_PREFIX = "! Checksum: ";
    private static final Pattern CHECKSUM_PATTERN = Pattern.compile(CHECKSUM_PREFIX + "(\\S+)");

    private EasyListSyntaxValidator() {
    }

    public static void verifyAndRepair(EasyListDescription list) throws IOException {

        Path src = Paths.get(list.getFilename());
        // Keep temporary files next to the target so the atomic move below
        // cannot fail with a cross-device link error (e.g. /tmp on another fs).
        Path tmpDir = src.toAbsolutePath().getParent();
        Path tmp = Files.createTempFile(tmpDir, "easylist.", ".tmp");
        boolean appliedFix = false;

        try (BufferedReader reader = Files.newBufferedReader(src);
             BufferedWriter writer = Files.newBufferedWriter(tmp)) {
            String line;

            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    appliedFix = true;
                    continue;
                }

                // Hotfix for global $ping rule matching all URLs
                if (line.startsWith("$ping")) {
                    LOG.info("Removing global '$ping' rule: [{}]", line);
                    appliedFix = true;
                    continue;
                }

                String normalized = EasyListLineNormalizer.normalize(line);
                if (normalized == null) {
                    LOG.info("Dropping rule with unsupported options: [{}]", line);
                    appliedFix = true;
                    continue;
                }
                if (!normalized.equals(line)) {
                    LOG.debug("Normalized rule [{}] to [{}]", line, normalized);
                    line = normalized;
                    appliedFix = true;
                }

                // Comments and titles are copied unchanged; CSS hiding rules are skipped by the parser.
                if (line.startsWith("!") || line.startsWith("[")) {
                    writer.write(line);
                    writer.newLine();
                    continue;
                }

                Filter filter = new EasyListLineParser().parseLine(line);
                writer.write(line);
                writer.newLine();
                if (filter == null) {
                    continue;
                }

                // Run test set against this filter
                for (EasyListRuleTest easyListRuleTest: list.getEasyListRuleTests()) {
                    Decision decision = filter.filter(easyListRuleTest).getDecision();
                    if (!easyListRuleTest.isAllowed(decision)) {
                        String msg = "Unexpected filter result " + decision + " by filter [" + line + "] for test " + easyListRuleTest;
                        LOG.error(msg);
                        throw new IOException(msg);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }

        if (appliedFix) {
            Path tmp2 = recalculateChecksum(tmp);
            Files.move(tmp2, src, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            Files.deleteIfExists(tmp);
        } else {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Reads an EasyList from a file and writes a temporary file with the correct checksum
     * @param source
     * @return
     */
    private static Path recalculateChecksum(Path source) throws IOException {
        Path tmp = Files.createTempFile(source.toAbsolutePath().getParent(), "easylist.recalculated.checksum.", ".tmp");
        ChecksumValidator checksumValidator = new ChecksumValidator();
        Checksums checksums;
        try {
            checksums = checksumValidator.getChecksums(Files.newInputStream(source));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("Could not get checksum from file " + source, e);
        }
        try (BufferedReader reader = Files.newBufferedReader(source);
             BufferedWriter writer = Files.newBufferedWriter(tmp)) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher matcher = CHECKSUM_PATTERN.matcher(line);
                if (matcher.matches()) {
                    line = CHECKSUM_PREFIX + checksums.getCalculatedDigest();
                }
                writer.write(line);
                writer.newLine();
            }
        }
        return tmp;
    }
}
