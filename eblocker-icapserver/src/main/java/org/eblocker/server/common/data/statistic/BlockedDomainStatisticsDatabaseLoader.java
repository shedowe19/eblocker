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

import org.mapdb.CC;
import org.mapdb.DB;
import org.mapdb.DBMaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOError;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

public class BlockedDomainStatisticsDatabaseLoader {

    private static final Logger log = LoggerFactory.getLogger(BlockedDomainStatisticsDatabaseLoader.class);

    public DB createOrOpen(String dbPath) {
        try {
            // MapDB 3 cannot migrate MapDB 1. Do not initialize a new file
            // over a legacy database or its remaining sidecars.
            if (Files.exists(Paths.get(dbPath + ".p")) || Files.exists(Paths.get(dbPath + ".t"))) {
                log.error("Legacy blocked-domain database at {} requires migration; statistics unavailable", dbPath);
                return null;
            }
            // Reject empty and foreign files before MapDB takes an exclusive lock.
            if (Files.exists(Paths.get(dbPath))) {
                try (InputStream input = Files.newInputStream(Paths.get(dbPath))) {
                    if (input.read() != CC.FILE_HEADER) {
                        log.error("Invalid blocked-domain database header at {}; statistics unavailable", dbPath);
                        return null;
                    }
                }
            }
            return createOpen(dbPath);
        } catch (RuntimeException | IOException | IOError e) {
            // A temporary lock, I/O failure or incompatible format is not permission to erase history.
            log.error("Cannot open blocked-domain database {}; statistics unavailable", dbPath, e);
            return null;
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
}
