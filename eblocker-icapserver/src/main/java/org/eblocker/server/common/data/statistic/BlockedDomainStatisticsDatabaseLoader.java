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
package org.eblocker.server.common.data.statistic;

import org.mapdb.DB;
import org.mapdb.DBMaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOError;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class BlockedDomainStatisticsDatabaseLoader {

    private static final Logger log = LoggerFactory.getLogger(BlockedDomainStatisticsDatabaseLoader.class);

    public DB createOrOpen(String dbPath) {
        try {
            return createOpen(dbPath);
        } catch (RuntimeException | IOError e) {
            // MapDB 3 uses an incompatible file format and cannot read MapDB 1.x databases
            // (previously stats.db together with legacy .p/.t files). Opening an old or
            // corrupted file fails here; discard it and start with an empty database. This
            // resets the blocked-domain statistics instead of preventing startup.
            log.warn("failed to open blocked domain statistics database {} - resetting statistics", dbPath, e);
            deleteDatabaseFiles(dbPath);
            try {
                return createOpen(dbPath);
            } catch (RuntimeException | IOError e2) {
                log.error("failed to create fresh database - statistics for blocked domains will be unavailable!", e2);
                return null;
            }
        }
    }

    private static DB createOpen(String dbPath) {
        // MapDB 3 no longer has a cacheDisable() option. The configured heap size is still
        // enforced by BlockedDomainsStatisticService, which only keeps the top entries in memory.
        // Transactions stay enabled so that the service's commit() calls retain their semantics.
        return DBMaker
                .fileDB(new File(dbPath))
                .transactionEnable()
                .closeOnJvmShutdown()
                .make();
    }

    static void deleteDatabaseFiles(String dbPath) {
        try {
            Files.deleteIfExists(Paths.get(dbPath));
            // Legacy MapDB 1.x files
            Files.deleteIfExists(Paths.get(dbPath + ".p"));
            Files.deleteIfExists(Paths.get(dbPath + ".t"));
            // MapDB 3 write-ahead log files
            Path path = Paths.get(dbPath);
            Path parent = path.getParent() == null ? Paths.get(".") : path.getParent();
            if (Files.isDirectory(parent)) {
                String walPrefix = path.getFileName().toString() + ".wal.";
                try (DirectoryStream<Path> files = Files.newDirectoryStream(parent)) {
                    for (Path file : files) {
                        if (file.getFileName().toString().startsWith(walPrefix)) {
                            Files.deleteIfExists(file);
                        }
                    }
                }
            }
        } catch (IOException e) {
            log.warn("failed to delete blocked domain statistics database files for {}", dbPath, e);
        }
    }

}
