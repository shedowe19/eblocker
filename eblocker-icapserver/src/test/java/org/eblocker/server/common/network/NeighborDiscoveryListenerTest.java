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
package org.eblocker.server.common.network;

import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.network.icmpv6.MtuOption;
import org.eblocker.server.common.network.icmpv6.PrefixOption;
import org.eblocker.server.common.network.icmpv6.RouterAdvertisement;
import org.eblocker.server.common.network.icmpv6.RouterAdvertisementFactory;
import org.eblocker.server.common.network.icmpv6.SourceLinkLayerAddressOption;
import org.eblocker.server.common.pubsub.PubSubService;
import org.eblocker.server.common.pubsub.Subscriber;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.HexFormat;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class NeighborDiscoveryListenerTest {

    private IpResponseTable ipResponseTable;
    private TestClock clock;
    private DeviceIpUpdater deviceIpUpdater;
    private FeatureToggleRouter featureToggleRouter;
    private NetworkInterfaceWrapper networkInterface;
    private RouterAdvertisementCache routerAdvertisementCache;
    private Ip6AddressDelayedValidator addressCache;
    private DeviceService deviceService;
    private NeighborDiscoveryListener listener;

    private TestPubSubService pubSubService;

    private Subscriber subscriber;

    @BeforeEach
    public void setUp() {
        ipResponseTable = new IpResponseTable();
        clock = new TestClock(ZonedDateTime.now());

        featureToggleRouter = Mockito.mock(FeatureToggleRouter.class);
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        Mockito.when(featureToggleRouter.shouldSendRouterAdvertisements()).thenReturn(true);

        networkInterface = Mockito.mock(NetworkInterfaceWrapper.class);
        Mockito.when(networkInterface.getHardwareAddress()).thenReturn(new byte[]{ 0, 0, 1, 2, 3, 4 });
        Mockito.when(networkInterface.getIp6LinkLocalAddress()).thenReturn(Ip6Address.parse("fe80::1:2:3:4"));
        Mockito.when(networkInterface.getMtu()).thenReturn(1500);

        pubSubService = new TestPubSubService();
        routerAdvertisementCache = Mockito.mock(RouterAdvertisementCache.class);
        addressCache = Mockito.mock(Ip6AddressDelayedValidator.class);

        deviceIpUpdater = Mockito.mock(DeviceIpUpdater.class);
        deviceService = Mockito.mock(DeviceService.class);

        RouterAdvertisementFactory routerAdvertisementFactory = new RouterAdvertisementFactory(RouterAdvertisement.RouterPreference.HIGH, 120, 120, routerAdvertisementCache, networkInterface);
        listener = new NeighborDiscoveryListener(ipResponseTable, clock, deviceIpUpdater, featureToggleRouter, networkInterface, pubSubService, routerAdvertisementCache, addressCache, routerAdvertisementFactory, deviceService);
    }

    @Test
    public void testSubscription() {
        listener.run();
        Assertions.assertNotNull(subscriber);
    }

    @Test
    public void testNullAndEmptyMessagesAreIgnored() {
        listener.run();
        Assertions.assertDoesNotThrow(() -> subscriber.process(null));
        Assertions.assertDoesNotThrow(() -> subscriber.process("   "));
        Mockito.verifyNoInteractions(deviceIpUpdater);
        Assertions.assertTrue(ipResponseTable.isEmpty());
    }

    @Test
    public void testRuntimeExceptionDoesNotPropagate() {
        listener.run();
        Mockito.doThrow(new RuntimeException("boom"))
                .when(deviceIpUpdater).refresh(Mockito.anyString(), Mockito.any());
        Assertions.assertDoesNotThrow(() -> subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/135/fe800000000000000010001000100010/1/000010101010"));
        Assertions.assertTrue(ipResponseTable.isEmpty());
    }

    @Test
    public void testNeighborSolicitation() {
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/135/fe800000000000000010001000100010/1/000010101010");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101010", Ip6Address.parse("fe80::10:10:10:10"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101010", IpAddress.parse("fe80::10:10:10:10")));
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
        Mockito.verifyNoInteractions(addressCache);
    }

    @Test
    public void testNeighborSolicitationDuplicateAddressDetection() {
        listener.run();
        subscriber.process("abcdef012345/00000000000000000000000000000000/000010101000/fe800000000000000010001000100000/icmp6/135/2001004700110023c90ff80a4a5b2eb1");
        Mockito.verifyNoInteractions(deviceIpUpdater);
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
        Mockito.verify(addressCache).validateDelayed("abcdef012345", Ip6Address.parse("2001:47:11:23:c90f:f80a:4a5b:2eb1"));
    }

    @Test
    public void testNeighborAdvertisement() {
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/136/1/1/0/fe800000000000000010001000100011");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101010", Ip6Address.parse("fe80::10:10:10:11"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101010", IpAddress.parse("fe80::10:10:10:11")));
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
    }

    @Test
    public void testIcmpEchoRequest() {
        listener.run();
        subscriber.process("000010101020/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/128");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101020", Ip6Address.parse("fe80::10:10:10:10"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101020", IpAddress.parse("fe80::10:10:10:10")));
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
    }

    @Test
    public void testUnspecifiedSourceAddressIcmpEchoResponse() {
        listener.run();
        subscriber.process("000010101020/00000000000000000000000000000000/000010101000/fe800000000000000010001000100000/icmp6/129");
        Mockito.verify(deviceIpUpdater, Mockito.never()).refresh(Mockito.anyString(), Mockito.any());
        Assertions.assertTrue(ipResponseTable.isEmpty());
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
    }

    @Test
    public void testRouterSolicitation() {
        Device enabledDevice = new Device();
        enabledDevice.setId("device:000010101010");
        enabledDevice.setEnabled(true);
        Mockito.when(deviceService.getDeviceById("device:000010101010")).thenReturn(enabledDevice);
        Mockito.when(networkInterface.getAddresses()).thenReturn(Arrays.asList(Ip6Address.parse("fe80::1:2:3:4:5"), Ip4Address.parse("10.12.34.5"), Ip6Address.parse("2000::1:2:3:4:5")));
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/133");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101010", Ip6Address.parse("fe80::10:10:10:10"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101010", IpAddress.parse("fe80::10:10:10:10")));
        Assertions.assertEquals(1, pubSubService.getPublishedMessages().size());
        Assertions.assertEquals("ip6:out", pubSubService.getPublishedMessages().get(0)[0]);
        Assertions.assertEquals("000001020304/fe800000000000000001000200030004/000010101010/fe800000000000000010001000100010/icmp6/134/255/0/0/0/1/120/0/0/1/000001020304/25/120/1/fe800000000000000001000200030004/5/1500",
                pubSubService.getPublishedMessages().get(0)[1]);
    }

    @Test
    public void testRouterSolicitationDisabledDevice() {
        Device disabledDevice = new Device();
        disabledDevice.setId("device:000010101010");
        disabledDevice.setEnabled(false);
        Mockito.when(deviceService.getDeviceById("device:000010101010")).thenReturn(disabledDevice);
        Mockito.when(networkInterface.getAddresses()).thenReturn(Arrays.asList(Ip6Address.parse("fe80::1:2:3:4:5"), Ip4Address.parse("10.12.34.5"), Ip6Address.parse("2000::1:2:3:4:5")));
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/133");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101010", Ip6Address.parse("fe80::10:10:10:10"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101010", IpAddress.parse("fe80::10:10:10:10")));
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
    }

    @Test
    public void testRouterSolicitationNoGlobalAddress() {
        Mockito.when(networkInterface.getAddresses()).thenReturn(Arrays.asList(Ip6Address.parse("fe80::1:2:3:4:5"), Ip4Address.parse("10.12.34.5")));
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/133");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101010", Ip6Address.parse("fe80::10:10:10:10"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101010", IpAddress.parse("fe80::10:10:10:10")));
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());
    }

    @Test
    public void testRouterAdvertisement() {
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/333300000001/ff020000000000000000000000000001/icmp6/134/64/0/1/0/-1/1800/0/0/3/64/1/1/86400/14400/2a02810600216f030000000000000000/1/000010101010/5/1500");
        Mockito.verify(deviceIpUpdater).refresh("device:000010101010", Ip6Address.parse("fe80::10:10:10:10"));
        Assertions.assertEquals((Long) clock.millis(), ipResponseTable.get("000010101010", IpAddress.parse("fe80::10:10:10:10")));
        Assertions.assertEquals(0, pubSubService.getPublishedMessages().size());

        ArgumentCaptor<RouterAdvertisement> captor = ArgumentCaptor.forClass(RouterAdvertisement.class);
        Mockito.verify(routerAdvertisementCache).addEntry(captor.capture());

        RouterAdvertisement advertisement = captor.getValue();
        Assertions.assertArrayEquals(HexFormat.of().parseHex("000010101010"), advertisement.getSourceHardwareAddress());
        Assertions.assertEquals(Ip6Address.of(HexFormat.of().parseHex("fe800000000000000010001000100010")), advertisement.getSourceAddress());
        Assertions.assertArrayEquals(HexFormat.of().parseHex("333300000001"), advertisement.getDestinationHardwareAddress());
        Assertions.assertEquals(Ip6Address.of(HexFormat.of().parseHex("ff020000000000000000000000000001")), advertisement.getDestinationAddress());
        Assertions.assertEquals(RouterAdvertisement.ICMP_TYPE, advertisement.getIcmpType());
        Assertions.assertEquals(64, advertisement.getCurrentHopLimit());
        Assertions.assertFalse(advertisement.isManagedAddressConfiguration());
        Assertions.assertTrue(advertisement.isOtherConfiguration());
        Assertions.assertFalse(advertisement.isHomeAgent());
        Assertions.assertEquals(RouterAdvertisement.RouterPreference.LOW, advertisement.getRouterPreference());
        Assertions.assertEquals(1800, advertisement.getRouterLifetime());
        Assertions.assertEquals(0, advertisement.getReachableTime());
        Assertions.assertEquals(0, advertisement.getRetransTimer());
        Assertions.assertNotNull(advertisement.getOptions());
        Assertions.assertEquals(3, advertisement.getOptions().size());

        Assertions.assertEquals(PrefixOption.TYPE, advertisement.getOptions().get(0).getType());
        PrefixOption prefixOption = (PrefixOption) advertisement.getOptions().get(0);
        Assertions.assertEquals(64, prefixOption.getPrefixLength());
        Assertions.assertTrue(prefixOption.isAutonomousAddressConfiguration());
        Assertions.assertTrue(prefixOption.isOnLink());
        Assertions.assertEquals(86400, prefixOption.getValidLifetime());
        Assertions.assertEquals(14400, prefixOption.getPreferredLifetime());

        Assertions.assertEquals(SourceLinkLayerAddressOption.TYPE, advertisement.getOptions().get(1).getType());
        SourceLinkLayerAddressOption sourceLinkLayerAddressOption = (SourceLinkLayerAddressOption) advertisement.getOptions().get(1);
        Assertions.assertArrayEquals(HexFormat.of().parseHex("000010101010"), sourceLinkLayerAddressOption.getHardwareAddress());

        Assertions.assertEquals(MtuOption.TYPE, advertisement.getOptions().get(2).getType());
        MtuOption mtuOption = (MtuOption) advertisement.getOptions().get(2);
        Assertions.assertEquals(1500, mtuOption.getMtu());
    }

    @Test
    public void testFeatureDisabled() {
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(false);
        listener.run();
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/135/fe800000000000000010001000100010/1/000010101010");
        subscriber.process("000010101010/fe800000000000000010001000100011/000010101000/fe800000000000000010001000100000/icmp6/136/1/1/0/fe800000000000000010001000100010");
        subscriber.process("000010101020/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/128");
        subscriber.process("000010101020/00000000000000000000000000000000/000010101000/fe800000000000000010001000100000/icmp6/129");
        subscriber.process("000010101010/fe800000000000000010001000100010/000010101000/fe800000000000000010001000100000/icmp6/133");
        subscriber.process("000010101010/fe800000000000000010001000100010/333300000001/ff020000000000000000000000000001/icmp6/134/64/0/1/1800/0/0/3/64/1/1/86400/14400/2a02810600216f030000000000000000/1/000010101010");
        Mockito.verify(deviceIpUpdater, Mockito.never()).refresh(Mockito.anyString(), Mockito.any());
        Assertions.assertTrue(ipResponseTable.isEmpty());
    }

    private class TestPubSubService implements PubSubService {

        private final List<String[]> publishedMessages = new ArrayList<>();

        @Override
        public void subscribeAndLoop(String channel, Subscriber subscriber) {
            Assertions.assertEquals("ip6:in", channel);
            NeighborDiscoveryListenerTest.this.subscriber = subscriber;
        }

        @Override
        public void publish(String channel, String message) {
            publishedMessages.add(new String[]{ channel, message });
        }

        @Override
        public void unsubscribe(Subscriber subscriber) {
            Assertions.fail("unsubscribe must not be called");
        }

        public List<String[]> getPublishedMessages() {
            return publishedMessages;
        }
    }
}
