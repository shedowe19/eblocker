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
package org.eblocker.server.common.blacklist;

import com.google.common.base.Charsets;
import com.google.common.io.ByteStreams;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

public class SingleFileFilterTest {

    private List<String> blockedDomains;
    private List<String> nonBlockedDomains;

    private Path storagePath;
    private Path storagePathV1;

    @BeforeEach
    public void setup() throws IOException {
        blockedDomains = IOUtils.readLines(ClassLoader.getSystemResourceAsStream("test-data/domainblacklists/top-1000"));
        nonBlockedDomains = IOUtils.readLines(ClassLoader.getSystemResourceAsStream("test-data/domainblacklists/bottom-1000"));

        storagePath = Files.createTempFile("unit-test-blacklist", ".v2");
    }

    @AfterEach
    public void tearDown() throws IOException {
        Files.deleteIfExists(storagePath);
        if (storagePathV1 != null) {
            Files.deleteIfExists(storagePathV1);
        }
    }

    @Test
    public void testGetDomains() throws IOException {
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "unit-test", blockedDomains);
        List<String> domains = filter.getDomains().collect(Collectors.toList());
        // iteration order may be different but both collections must contain the same elements
        Assertions.assertEquals(blockedDomains.size(), domains.size());
        Assertions.assertTrue(blockedDomains.containsAll(domains));
        Assertions.assertTrue(domains.containsAll(blockedDomains));
    }

    @Test
    public void testisBlockedDomain() throws IOException {
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "unit-test", blockedDomains);
        blockedDomains.forEach(domain -> Assertions.assertTrue(filter.isBlocked(domain).isBlocked()));
        nonBlockedDomains.forEach(domain -> Assertions.assertFalse(filter.isBlocked(domain).isBlocked()));
    }

    @Test
    public void testGetSize() throws IOException {
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "unit-test", blockedDomains);
        Assertions.assertEquals(blockedDomains.size(), filter.getSize());
    }

    @Test
    public void testDeserialization() throws IOException {
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "unit-test", blockedDomains);
        SingleFileFilter deserialized = new SingleFileFilter(Charsets.UTF_8, storagePath);

        // check both return the same results
        blockedDomains.forEach(domain -> Assertions.assertEquals(filter.isBlocked(domain).isBlocked(), deserialized.isBlocked(domain).isBlocked()));
        nonBlockedDomains.forEach(domain -> Assertions.assertEquals(filter.isBlocked(domain).isBlocked(), deserialized.isBlocked(domain).isBlocked()));

        // both must contain the same domains and in exact the same sequence
        Assertions.assertEquals(filter.getSize(), deserialized.getSize());
        Assertions.assertEquals(filter.getDomains().collect(Collectors.toList()), deserialized.getDomains().collect(Collectors.toList()));
    }

    @Test
    public void testDeserializationV1() throws IOException {
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "unit-test", blockedDomains);

        // deserialize v1 filter from classpath
        storagePathV1 = Files.createTempFile("unit-test-blacklist", ".v1");
        Files.write(storagePathV1, ByteStreams.toByteArray(ClassLoader.getSystemResourceAsStream("test-data/domainblacklists/top-1000.filter.v1")));
        SingleFileFilter deserialized = new SingleFileFilter(Charsets.UTF_8, storagePathV1);

        // check both return the same results
        blockedDomains.forEach(domain -> Assertions.assertEquals(filter.isBlocked(domain).isBlocked(), deserialized.isBlocked(domain).isBlocked()));
        nonBlockedDomains.forEach(domain -> Assertions.assertEquals(filter.isBlocked(domain).isBlocked(), deserialized.isBlocked(domain).isBlocked()));

        // both must contain the same domains (order might be different)
        Assertions.assertEquals(filter.getSize(), deserialized.getSize());
        Assertions.assertEquals(filter.getDomains().collect(Collectors.toSet()), deserialized.getDomains().collect(Collectors.toSet()));
    }

    @Test
    public void testCreationFromDomainStream() throws IOException {
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "unit-test", blockedDomains::stream);
        blockedDomains.forEach(domain -> Assertions.assertTrue(filter.isBlocked(domain).isBlocked()));
        nonBlockedDomains.forEach(domain -> Assertions.assertFalse(filter.isBlocked(domain).isBlocked()));
    }

    @Test
    public void testCreationFromLargeCollection() throws IOException {
        List<String> largeList = java.util.stream.IntStream.range(0, 300_000)
                .mapToObj(i -> "host" + i + ".large-collection.example")
                .collect(Collectors.toList());
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "large-unit-test", largeList);
        Assertions.assertEquals(largeList.size(), filter.getSize());
        Assertions.assertTrue(filter.isBlocked(largeList.get(0)).isBlocked());
        Assertions.assertTrue(filter.isBlocked(largeList.get(largeList.size() - 1)).isBlocked());
        Assertions.assertFalse(filter.isBlocked("not-blocked.large-collection.example").isBlocked());
    }

    @Test
    public void testCreationFromStreamWithLongDomains() throws IOException {
        String domain1023 = createLongDomain(1023);
        String domain1024 = createLongDomain(1024);
        String domain1025 = createLongDomain(1025);
        String domain5000 = createLongDomain(5000);
        String multibyteDomain = "\u00e4".repeat(600) + ".example"; // 1208 bytes UTF-8, 608 chars
        List<String> domains = List.of(domain1023, domain1024, domain1025, domain5000, multibyteDomain, "short.stream.example");

        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "stream-long-domain-test", domains::stream);
        Assertions.assertEquals(domains.size(), filter.getSize());
        domains.forEach(domain -> Assertions.assertTrue(filter.isBlocked(domain).isBlocked()));
        Assertions.assertFalse(filter.isBlocked("not-blocked.stream.example").isBlocked());

        SingleFileFilter deserialized = new SingleFileFilter(Charsets.UTF_8, storagePath);
        Assertions.assertEquals(domains.size(), deserialized.getSize());
        domains.forEach(domain -> Assertions.assertTrue(deserialized.isBlocked(domain).isBlocked()));
        Assertions.assertFalse(deserialized.isBlocked("not-blocked.stream.example").isBlocked());
        Assertions.assertEquals(domains.size(), deserialized.getDomains().count());
    }

    @Test
    public void testCreationFromLargeCollectionWithLongDomains() throws IOException {
        String domain1024 = createLongDomain(1024);
        String domain1025 = createLongDomain(1025);
        String domain5000 = createLongDomain(5000);
        String multibyteDomain = "\u00e4".repeat(600) + ".example"; // 1208 bytes UTF-8, 608 chars
        List<String> largeList = new java.util.ArrayList<>(java.util.stream.IntStream.range(0, 250_000)
                .mapToObj(i -> "host" + i + ".long-domain-collection.example")
                .collect(Collectors.toList()));
        largeList.add(domain1024);
        largeList.add(domain1025);
        largeList.add(domain5000);
        largeList.add(multibyteDomain);

        // >= 250,000 domains triggers SingleFileFilter.initStorageFileFromStream
        SingleFileFilter filter = new SingleFileFilter(Charsets.UTF_8, storagePath, 0, "large-long-domain-unit-test", largeList);
        Assertions.assertEquals(largeList.size(), filter.getSize());
        Assertions.assertTrue(filter.isBlocked(domain1024).isBlocked());
        Assertions.assertTrue(filter.isBlocked(domain1025).isBlocked());
        Assertions.assertTrue(filter.isBlocked(domain5000).isBlocked());
        Assertions.assertTrue(filter.isBlocked(multibyteDomain).isBlocked());
        Assertions.assertTrue(filter.isBlocked("host0.long-domain-collection.example").isBlocked());
        Assertions.assertTrue(filter.isBlocked("host249999.long-domain-collection.example").isBlocked());
        Assertions.assertFalse(filter.isBlocked("not-blocked.long-domain-collection.example").isBlocked());

        // deserialize to verify header, bucket offsets and on-disk domain bytes stay consistent
        SingleFileFilter deserialized = new SingleFileFilter(Charsets.UTF_8, storagePath);
        Assertions.assertEquals(largeList.size(), deserialized.getSize());
        Assertions.assertTrue(deserialized.isBlocked(domain1024).isBlocked());
        Assertions.assertTrue(deserialized.isBlocked(domain1025).isBlocked());
        Assertions.assertTrue(deserialized.isBlocked(domain5000).isBlocked());
        Assertions.assertTrue(deserialized.isBlocked(multibyteDomain).isBlocked());
        Assertions.assertFalse(deserialized.isBlocked("not-blocked.long-domain-collection.example").isBlocked());
        Assertions.assertEquals(largeList.size(), deserialized.getDomains().count());
    }

    private static String createLongDomain(int length) {
        StringBuilder domain = new StringBuilder(length);
        int labels = 0;
        while (domain.length() < length) {
            if (labels > 0) {
                domain.append('.');
            }
            int remaining = length - domain.length();
            int labelLength;
            if (remaining <= 63) {
                labelLength = remaining;
            } else if (remaining <= 64) {
                labelLength = remaining - 2;
            } else {
                labelLength = 63;
            }
            domain.append("a".repeat(labelLength));
            labels++;
        }
        return domain.toString();
    }
}
