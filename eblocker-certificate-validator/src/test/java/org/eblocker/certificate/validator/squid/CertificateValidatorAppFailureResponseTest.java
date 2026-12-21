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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.certificate.validator.squid;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

class CertificateValidatorAppFailureResponseTest {

    @Test
    void nullValidatorResponseProducesFailureResponse() throws Exception {
        CertificateValidatorApp app = new CertificateValidatorApp(TestProperties.createTestProperties(false));
        try {
            CertificateValidationRequest request = CertificateValidatorTestUtil.createValidRequest(false);
            CertificateValidator validator = Mockito.mock(CertificateValidator.class);
            when(validator.validate(request, false)).thenReturn(null);
            setValidator(app, validator);
            BlockingQueue<CertificateValidationResponse> queue = new LinkedBlockingQueue<>();

            newEvaluator(app, request, queue).run();

            CertificateValidationResponse response = queue.poll();
            assertNotNull(response);
            assertFalse(response.isSuccess());
        } finally {
            shutdown(app);
        }
    }

    @Test
    void validatorExceptionAndErrorProduceFailureResponses() throws Exception {
        CertificateValidatorApp app = new CertificateValidatorApp(TestProperties.createTestProperties(false));
        try {
            CertificateValidationRequest request = CertificateValidatorTestUtil.createValidRequest(false);
            CertificateValidator validator = Mockito.mock(CertificateValidator.class);
            setValidator(app, validator);

            Mockito.doThrow(new AssertionError("simulated")).when(validator).validate(request, false);
            BlockingQueue<CertificateValidationResponse> queue = new LinkedBlockingQueue<>();
            newEvaluator(app, request, queue).run();
            CertificateValidationResponse errorResponse = queue.poll();
            assertNotNull(errorResponse);
            assertFalse(errorResponse.isSuccess());

            Mockito.doThrow(new OutOfMemoryError("simulated")).when(validator).validate(request, false);
            queue = new LinkedBlockingQueue<>();
            newEvaluator(app, request, queue).run();
            CertificateValidationResponse oomResponse = queue.poll();
            assertNotNull(oomResponse);
            assertFalse(oomResponse.isSuccess());
        } finally {
            shutdown(app);
        }
    }

    private void setValidator(CertificateValidatorApp app, CertificateValidator validator) throws Exception {
        Field validatorField = CertificateValidatorApp.class.getDeclaredField("validator");
        validatorField.setAccessible(true);
        validatorField.set(app, validator);
    }

    private Runnable newEvaluator(CertificateValidatorApp app, CertificateValidationRequest request,
                                  BlockingQueue<CertificateValidationResponse> queue) throws Exception {
        Class<?> evaluatorClass = Class.forName("org.eblocker.certificate.validator.squid.CertificateValidatorApp$Evaluator");
        Constructor<?> constructor = evaluatorClass.getDeclaredConstructor(
                CertificateValidatorApp.class, CertificateValidationRequest.class, BlockingQueue.class);
        constructor.setAccessible(true);
        return (Runnable) constructor.newInstance(app, request, queue);
    }

    private void shutdown(CertificateValidatorApp app) throws Exception {
        Field executorField = CertificateValidatorApp.class.getDeclaredField("executor");
        executorField.setAccessible(true);
        ((ExecutorService) executorField.get(app)).shutdownNow();
        Field scheduledExecutorField = CertificateValidatorApp.class.getDeclaredField("scheduledExecutorService");
        scheduledExecutorField.setAccessible(true);
        ((ScheduledExecutorService) scheduledExecutorField.get(app)).shutdownNow();
    }
}
