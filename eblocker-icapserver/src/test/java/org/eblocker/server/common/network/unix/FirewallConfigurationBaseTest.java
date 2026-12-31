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
package org.eblocker.server.common.network.unix;

import org.eblocker.server.common.Environment;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.network.unix.firewall.Chain;
import org.eblocker.server.common.network.unix.firewall.IpAddressFilter;
import org.eblocker.server.common.network.unix.firewall.Rule;
import org.eblocker.server.common.network.unix.firewall.Table;
import org.eblocker.server.common.network.unix.firewall.TableGeneratorBase;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.file.Paths;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FirewallConfigurationBaseTest {

    @Test
    public void deviceComparatorHandlesNullHardwareAddressesAndIds() {
        Device withoutMacB = createDevice("vpn:client-b");
        Device withMac = createDevice("device:00aabbccddee");
        Device withoutMacA = createDevice("vpn:client-a");
        Device withoutId = createDevice(null);

        Set<Device> devices = new TreeSet<>(FirewallConfigurationBase.deviceComparator());
        devices.add(withoutMacB);
        devices.add(withMac);
        devices.add(withoutId);
        devices.add(withoutMacA);

        List<String> ids = new ArrayList<>();
        devices.forEach(d -> ids.add(d.getId()));
        assertEquals(Arrays.asList(null, "vpn:client-a", "vpn:client-b", "device:00aabbccddee"), ids);
    }

    @Test
    public void tableDiffAddsProviderGuardChainBeforeReferencingRules() {
        TestFirewallConfiguration configuration = new TestFirewallConfiguration();

        String delta = configuration.diff(
                List.of(tableWithProviderGuard(false)),
                List.of(tableWithProviderGuard(true)));

        assertTrue(delta.contains(":provider-guard -\n"), delta);
        assertTrue(delta.contains("-I FORWARD 1 -j provider-guard\n"), delta);
        assertTrue(delta.contains("-A provider-guard -s 10.17.0.7 -j DROP\n"), delta);
        int declaration = delta.indexOf(":provider-guard -\n");
        int jump = delta.indexOf("-I FORWARD 1 -j provider-guard\n");
        int rule = delta.indexOf("-A provider-guard -s 10.17.0.7 -j DROP\n");
        assertTrue(declaration < jump, delta);
        assertTrue(declaration < rule, delta);
    }

    @Test
    public void tableDiffRemovesProviderGuardRulesBeforeFlushingAndDeletingChain() {
        TestFirewallConfiguration configuration = new TestFirewallConfiguration();

        String delta = configuration.diff(
                List.of(tableWithProviderGuard(true)),
                List.of(tableWithProviderGuard(false)));

        assertTrue(delta.contains("-D FORWARD 1\n"), delta);
        assertTrue(delta.contains("-F provider-guard\n"), delta);
        assertTrue(delta.contains("-X provider-guard\n"), delta);
        assertFalse(delta.contains("-D provider-guard\n"), delta);
        int deleteJump = delta.indexOf("-D FORWARD 1\n");
        int flush = delta.indexOf("-F provider-guard\n");
        int deleteChain = delta.indexOf("-X provider-guard\n");
        assertTrue(deleteJump < flush, delta);
        assertTrue(flush < deleteChain, delta);
    }

    private static Table tableWithProviderGuard(boolean guardActive) {
        Table table = new Table("filter");
        Chain forward = table.chain("FORWARD").accept();
        table.chain("OUTPUT").accept();
        if (guardActive) {
            forward.rule(new Rule().jumpToChain("provider-guard"));
            Chain guard = table.chain("provider-guard");
            guard.rule(new Rule().sourceIp("10.17.0.7").drop());
        }
        return table;
    }

    private static final class TestFirewallConfiguration extends FirewallConfigurationBase {
        TestFirewallConfiguration() {
            super(Paths.get("full.conf"), Paths.get("delta.conf"), Mockito.mock(Environment.class));
        }

        String diff(List<Table> current, List<Table> next) {
            return createTablesDiff(current, next);
        }

        @Override
        protected IpAddressFilter getIpAddressFilter(Set<Device> devices) {
            return null;
        }

        @Override
        protected TableGeneratorBase getTableGenerator() {
            return null;
        }
    }

    @Test
    public void openVpnClientComparatorHandlesNullIds() {
        OpenVpnClientState two = createClient(2);
        OpenVpnClientState withoutId = createClient(null);
        OpenVpnClientState one = createClient(1);

        Set<OpenVpnClientState> clients = new TreeSet<>(FirewallConfigurationBase.openVpnClientComparator());
        clients.add(two);
        clients.add(withoutId);
        clients.add(one);

        List<Integer> ids = new ArrayList<>();
        clients.forEach(c -> ids.add(c.getId()));
        assertEquals(Arrays.asList(null, 1, 2), ids);
    }

    private Device createDevice(String id) {
        Device device = new Device();
        device.setId(id);
        return device;
    }

    private OpenVpnClientState createClient(Integer id) {
        OpenVpnClientState client = new OpenVpnClientState();
        client.setId(id);
        return client;
    }
}
