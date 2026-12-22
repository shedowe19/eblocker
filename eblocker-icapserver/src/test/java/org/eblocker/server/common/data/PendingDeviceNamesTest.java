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
package org.eblocker.server.common.data;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

public class PendingDeviceNamesTest {

    @Test
    public void testPutConsumeAndRemove() {
        PendingDeviceNames cache = new PendingDeviceNames(8, 1000, System::currentTimeMillis);
        cache.put("device:000000000001", "Phone");
        Assertions.assertEquals("Phone", cache.peek("device:000000000001"));
        Assertions.assertEquals("Phone", cache.consume("device:000000000001"));
        Assertions.assertNull(cache.consume("device:000000000001"));
        Assertions.assertEquals(0, cache.size());

        cache.put("device:000000000002", "Tablet");
        cache.remove("device:000000000002");
        Assertions.assertNull(cache.peek("device:000000000002"));
    }

    @Test
    public void testExpiry() {
        AtomicLong now = new AtomicLong(1000);
        PendingDeviceNames cache = new PendingDeviceNames(8, 500, now::get);
        cache.put("device:000000000001", "Phone");
        now.addAndGet(499);
        Assertions.assertEquals("Phone", cache.peek("device:000000000001"));
        now.addAndGet(1);
        Assertions.assertNull(cache.peek("device:000000000001"));
        Assertions.assertEquals(0, cache.size());
    }

    @Test
    public void testBoundedSize() {
        PendingDeviceNames cache = new PendingDeviceNames(2, 1000, System::currentTimeMillis);
        cache.put("device:000000000001", "One");
        cache.put("device:000000000002", "Two");
        cache.put("device:000000000003", "Three");
        Assertions.assertEquals(2, cache.size());
        Assertions.assertNull(cache.peek("device:000000000001"));
        Assertions.assertEquals("Two", cache.peek("device:000000000002"));
        Assertions.assertEquals("Three", cache.peek("device:000000000003"));
    }
}
