/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DefaultFatalErrorHandlerTest {

    @Test
    void haltsProcessOnlyOnce() {
        AtomicInteger haltCalls = new AtomicInteger();
        AtomicInteger haltStatus = new AtomicInteger(-1);
        DefaultFatalErrorHandler handler = new DefaultFatalErrorHandler() {
            @Override
            protected void haltProcess(int status) {
                haltCalls.incrementAndGet();
                haltStatus.set(status);
            }
        };

        handler.onFatalError("first", new OutOfMemoryError("first"));
        handler.onFatalError("second", new OutOfMemoryError("second"));

        assertEquals(1, haltCalls.get());
        assertEquals(1, haltStatus.get());
    }

    @Test
    void noOpHandlerIgnoresErrors() {
        assertDoesNotThrow(() -> FatalErrorHandler.noOp().onFatalError("source", new Error("ignored")));
    }
}
