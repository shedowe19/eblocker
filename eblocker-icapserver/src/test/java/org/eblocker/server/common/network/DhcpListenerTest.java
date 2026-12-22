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
package org.eblocker.server.common.network;

import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;
import org.eblocker.server.common.pubsub.Subscriber;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class DhcpListenerTest {

    private DhcpListener listener;
    private PubSubService pubSubService;
    private Subscriber subscriber;
    private ConcurrentMap<String, Long> arpProbeCache;
    private NamingService namingService;

    @BeforeEach
    public void setup() {
        pubSubService = new PubSubService() {
            @Override
            public void subscribeAndLoop(String channel, Subscriber aSubscriber) {
                Assertions.assertEquals(Channels.DHCP_IN, channel);
                subscriber = aSubscriber;
            }

            @Override
            public void publish(String channel, String message) {
                Assertions.fail("publish should never be used by the DhcpListener");
            }

            @Override
            public void unsubscribe(Subscriber subscriber) {
                Assertions.fail("unsubscribe should never be called by the DhcpListener");
            }
        };

        arpProbeCache = new ConcurrentHashMap<>(32, 0.75f, 1);
        namingService = Mockito.mock(NamingService.class);
        listener = new DhcpListener(arpProbeCache, pubSubService, namingService);
    }

    @Test
    public void testRequest() {
        listener.run();
        subscriber.process("1/001122334455");
        Assertions.assertTrue(arpProbeCache.containsKey("device:001122334455"));
        Assertions.assertNotNull(arpProbeCache.get("device:001122334455"));
        Assertions.assertTrue(System.currentTimeMillis() - arpProbeCache.get("device:001122334455") < 500);
        Mockito.verifyNoInteractions(namingService);
    }

    @Test
    public void testRequestWithHostname() {
        listener.run();
        String hostname = "S26-Ultra-von-Dominik";
        subscriber.process("1/9c8306f4eb24/" + hex(hostname));
        Assertions.assertTrue(arpProbeCache.containsKey("device:9c8306f4eb24"));
        Mockito.verify(namingService).onHostnameReceived("device:9c8306f4eb24", hostname);
    }

    @Test
    public void testRequestWithSanitizedHostname() {
        listener.run();
        String hostname = "  Büro\nPhone\u0000  ";
        subscriber.process("1/9c8306f4eb24/" + hex(hostname));
        Mockito.verify(namingService).onHostnameReceived("device:9c8306f4eb24", "Büro Phone");
    }

    @Test
    public void testRequestWithMalformedHostname() {
        listener.run();
        subscriber.process("1/001122334455/abc");
        subscriber.process("1/001122334455/zz");
        subscriber.process("1/001122334455/");
        subscriber.process("1/001122334455/ff");
        Assertions.assertTrue(arpProbeCache.containsKey("device:001122334455"));
        Mockito.verifyNoInteractions(namingService);
    }

    @Test
    public void testMalformedRequests() {
        listener.run();
        subscriber.process("001122334455");
        subscriber.process("2/001122334455");
        subscriber.process("1/not-a-mac");
        subscriber.process("1/001122334455/00/extra");
        Assertions.assertTrue(arpProbeCache.isEmpty());
        Mockito.verifyNoInteractions(namingService);
    }

    @Test
    public void testNullEmptyAndBlankRequests() {
        listener.run();
        Assertions.assertDoesNotThrow(() -> subscriber.process(null));
        Assertions.assertDoesNotThrow(() -> subscriber.process("   "));
        Assertions.assertDoesNotThrow(() -> subscriber.process("1/   "));
        Assertions.assertTrue(arpProbeCache.isEmpty());

        Assertions.assertDoesNotThrow(() -> subscriber.process("1/001122334455/   "));
        Assertions.assertTrue(arpProbeCache.containsKey("device:001122334455"));
        Mockito.verifyNoInteractions(namingService);
    }

    private static String hex(String value) {
        return HexFormat.of().formatHex(value.getBytes(StandardCharsets.UTF_8));
    }
}
