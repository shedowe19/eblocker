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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.pubsub;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

public class JedisSubscriberWrapperTest {

    private static final String CHANNEL = "unit-test-channel";

    @Test
    public void testIgnoresNullMessage() {
        Subscriber subscriber = Mockito.mock(Subscriber.class);
        JedisSubscriberWrapper wrapper = new JedisSubscriberWrapper(subscriber);

        wrapper.onMessage(CHANNEL, null);

        Mockito.verifyNoInteractions(subscriber);
    }

    @Test
    public void testDeliversMessage() {
        Subscriber subscriber = Mockito.mock(Subscriber.class);
        JedisSubscriberWrapper wrapper = new JedisSubscriberWrapper(subscriber);

        wrapper.onMessage(CHANNEL, "message");

        Mockito.verify(subscriber).process("message");
    }

    @Test
    public void testSwallowsSubscriberRuntimeException() {
        Subscriber subscriber = Mockito.mock(Subscriber.class);
        Mockito.doThrow(new IllegalStateException("subscriber failed")).when(subscriber).process("message");
        JedisSubscriberWrapper wrapper = new JedisSubscriberWrapper(subscriber);

        Assertions.assertDoesNotThrow(() -> wrapper.onMessage(CHANNEL, "message"));
    }

    @Test
    public void testRethrowsErrorFromSubscriber() {
        Subscriber subscriber = Mockito.mock(Subscriber.class);
        AssertionError error = new AssertionError("fatal subscriber error");
        Mockito.doThrow(error).when(subscriber).process("message");
        JedisSubscriberWrapper wrapper = new JedisSubscriberWrapper(subscriber);

        AssertionError thrown = Assertions.assertThrows(AssertionError.class,
                () -> wrapper.onMessage(CHANNEL, "message"));

        Assertions.assertSame(error, thrown);
    }
}
