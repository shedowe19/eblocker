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
package org.eblocker.server.common;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Guards the shipped limits for large HTML pages (upstream issue #342): the
 * ICAP message aggregator and transparent decompression must both allow at
 * least 32 MiB so ~16.3 MB pages pass through Squid/ICAP without error.
 */
public class LargePageLimitsConfigurationTest {

    private static final int EXPECTED_LIMIT = 32 * 1024 * 1024;

    @Test
    public void shippedConfigurationAllowsLargeHtmlPages() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("configuration.properties")) {
            Assertions.assertNotNull(in);
            properties.load(in);
        }

        Assertions.assertEquals(EXPECTED_LIMIT,
                Integer.parseInt(properties.getProperty("maxAggregationSize").trim()));
        Assertions.assertEquals(EXPECTED_LIMIT,
                Integer.parseInt(properties.getProperty("icap.decompression.max.bytes").trim()));
    }
}
