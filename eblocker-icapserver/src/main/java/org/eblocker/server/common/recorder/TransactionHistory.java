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
package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import org.eblocker.server.common.data.DataSource;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.SortedSet;

/** Seal the previous recording before reusing its short-lived Redis result keys. */
final class TransactionHistory {
    private final Path directory;

    TransactionHistory(Path directory) {
        this.directory = directory;
    }

    void archive(DataSource source) throws IOException {
        SortedSet<String> keys = source.getIds(RecordedTransaction.class);
        if (keys.isEmpty()) {
            return;
        }
        var privateMode = PosixFilePermissions.fromString("rwx------");
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(privateMode));
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                || !Files.getPosixFilePermissions(directory).equals(privateMode)) {
            throw new IOException("Insecure transaction history directory");
        }

        // Failed writes stay marked incomplete. The original results remain available.
        Path pending = Files.createTempFile(directory, "recording-", ".partial",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try (JsonGenerator out = new JsonFactory().createGenerator(Files.newOutputStream(pending))) {
            out.writeStartObject();
            out.writeNumberField("version", 1);
            out.writeNumberField("archivedAt", System.currentTimeMillis());
            out.writeArrayFieldStart("transactions");
            for (String key : keys) {
                // JedisDataSource.getIds returns complete Redis keys.
                int id = Integer.parseInt(key.substring(key.lastIndexOf(':') + 1));
                RecordedTransaction row = source.get(RecordedTransaction.class, id);
                if (row == null || row.getId() != id) {
                    throw new IOException("Incomplete transaction recording");
                }
                // Omit session IDs, URLs, referrers, headers and free-form filter definitions.
                out.writeStartObject();
                out.writeNumberField("id", id);
                out.writeNumberField("timestamp", row.getTimestamp().getTime());
                out.writeStringField("method", row.getMethod());
                out.writeStringField("domain", row.getDomain());
                out.writeStringField("decision", row.getDecision());
                out.writeEndObject();
            }
            out.writeEndArray();
            out.writeEndObject();
        }
        try (FileChannel file = FileChannel.open(pending, StandardOpenOption.WRITE)) {
            file.force(true);
        }
        Path sealed = directory.resolve(pending.getFileName().toString().replace(".partial", ".json"));
        Files.move(pending, sealed, StandardCopyOption.ATOMIC_MOVE);
        try (FileChannel parent = FileChannel.open(directory, StandardOpenOption.READ)) {
            parent.force(true);
        }
    }
}
