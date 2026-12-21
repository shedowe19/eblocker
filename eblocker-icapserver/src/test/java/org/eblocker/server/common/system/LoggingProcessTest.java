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

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LoggingProcessTest {

    private static class TestLoggingProcess extends LoggingProcess {
        TestLoggingProcess(Executor executor, FatalErrorHandler fatalErrorHandler) {
            super("test", executor, fatalErrorHandler);
        }

        @Override
        public int getPid() {
            return 0;
        }

        StreamLogger newInfoStreamLogger(InputStream stream) {
            return new InfoStreamLogger(stream, name);
        }

        StreamLogger newErrorStreamLogger(InputStream stream) {
            return new ErrorStreamLogger(stream, name);
        }
    }

    @Test
    void streamLoggerIsolatesRuntimeExceptionsAndStillWritesQuitMarker() throws Exception {
        TestLoggingProcess process = new TestLoggingProcess(Runnable::run, FatalErrorHandler.noOp());

        process.newInfoStreamLogger(failingStreamWithFirstLine()).run();
        process.newErrorStreamLogger(failingStreamWithFirstLine()).run();

        assertEquals("first line", process.pollStdout());
        assertEquals("first line", process.pollStdout());
        assertNull(process.pollStdout());
    }

    @Test
    void streamLoggerEscalatesErrors() {
        FatalErrorHandler fatalErrorHandler = mock(FatalErrorHandler.class);
        TestLoggingProcess process = new TestLoggingProcess(Runnable::run, fatalErrorHandler);
        OutOfMemoryError error = new OutOfMemoryError("simulated");
        InputStream stream = new InputStream() {
            @Override
            public int read() {
                throw error;
            }
        };

        OutOfMemoryError thrown = assertThrows(OutOfMemoryError.class,
                () -> process.newInfoStreamLogger(stream).run());

        assertSame(error, thrown);
        verify(fatalErrorHandler).onFatalError("LoggingProcess-test", error);
    }

    private static InputStream failingStreamWithFirstLine() {
        InputStream failure = new InputStream() {
            @Override
            public int read() {
                throw new IllegalStateException("broken stream");
            }
        };
        return new SequenceInputStream(
                new ByteArrayInputStream("first line\n".getBytes(StandardCharsets.UTF_8)),
                failure);
    }
}
