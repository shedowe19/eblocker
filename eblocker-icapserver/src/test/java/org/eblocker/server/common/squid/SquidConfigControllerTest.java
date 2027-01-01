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
package org.eblocker.server.common.squid;

import org.eblocker.crypto.pki.PKI;
import org.eblocker.server.common.Environment;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.squid.acl.ConfigurableDeviceFilterAcl;
import org.eblocker.server.common.squid.acl.ConfigurableDeviceFilterAclFactory;
import org.eblocker.server.common.squid.acl.SquidAcl;
import org.eblocker.server.common.ssl.EblockerCa;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.ssl.SslTestUtils;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.security.JsonWebToken;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.eblocker.server.icap.resources.ResourceHandler;
import org.eblocker.server.icap.resources.SimpleResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SquidConfigControllerTest {

    private static final String VPN_ACL_DIR_PATH = "vpn";
    private static final String X_FORWARD_IPS = "10.0.0.0/8, 1.2.3.4";
    private static final String CACHE_LOG = "/var/log/squid/cache.log";
    private static final String CONTROL_BAR_HOST = "controlbar.eblocker.com";
    private static final String CONTROL_BAR_FALLBACK_IP = "169.254.93.109";
    private static final String EBLOCKER_DNS_NAMES = "eblocker.box, block.box";
    private static final Ip4Address ip4Address = Ip4Address.parse("192.168.178.42");

    private SquidConfigController controller;
    private SquidReloadingService reloadingService;
    private String outputConfigFile;
    private String mimeAclFilePath;
    private String xForwardDomainsPath = "xforward.domains.acl";
    private String xForwardIpsPath = "xforward.ips.acl";
    private String sslKeyFilePath;
    private String sslCertFilePath;
    private ScriptRunner scriptRunner;
    private final String squidClearCertCacheScript = "squidClearCertCacheScript";
    private final String squidWorkers = "3";
    private DataSource dataSource;
    private DeviceService deviceService;
    private SslService sslService;
    private SslService.SslStateListener sslStateListener;
    private EblockerCa eblockerCa;
    private Environment environment;
    private NetworkInterfaceWrapper networkInterface;
    private NetworkServices networkServices;
    private org.eblocker.server.common.network.NetworkChangeListener networkChangeListener;
    private Ip6PrefixMonitor prefixMonitor;
    private FeatureServiceSubscriber featureServiceSubscriber;

    private SquidAcl torClientsAcl;
    private SquidAcl sslClientsAcl;
    private SquidAcl disabledClientsAcl;
    private SquidAcl mobileClientsAcl;
    private SquidAcl mobileClientsPrivateNetworkAccessAcl;
    private ConfigurableDeviceFilterAcl filteredClientsAcl;

    private Map<String, ConfigurableDeviceFilterAcl> squidAclMocks = new HashMap<>();

    @BeforeEach
    public void setUp() throws Exception {
        mimeAclFilePath = makeTempPath("mimeAclFilePath");
        xForwardDomainsPath = makeTempPath("xfordward.domains.acl");
        xForwardIpsPath = makeTempPath("xfordward.Ips.acl");
        outputConfigFile = makeTempPath("squid-eblocker.conf");
        sslKeyFilePath = makeTempPath("ssl.key");
        sslCertFilePath = makeTempPath("ssl.cert");

        scriptRunner = Mockito.mock(ScriptRunner.class);
        reloadingService = Mockito.mock(SquidReloadingService.class);
        dataSource = Mockito.mock(DataSource.class);
        prefixMonitor = Mockito.mock(Ip6PrefixMonitor.class);
        featureServiceSubscriber = Mockito.mock(FeatureServiceSubscriber.class);

        // simulate that SSL is enabled and certificates are ready:
        sslService = Mockito.mock(SslService.class);
        Mockito.doAnswer(im -> sslStateListener = im.getArgument(0)).when(sslService).addListener(Mockito.any(SslService.SslStateListener.class));
        Mockito.when(sslService.isSslEnabled()).thenReturn(true);
        Mockito.when(sslService.isCaAvailable()).thenReturn(true);
        eblockerCa = new EblockerCa(SslTestUtils.loadCertificateAndKey(SslTestUtils.CA_RESOURCE, SslTestUtils.UNIT_TEST_CA_PASSWORD));
        Mockito.when(sslService.getCa()).thenReturn(eblockerCa);

        deviceService = Mockito.mock(DeviceService.class);
        environment = Mockito.mock(Environment.class);

        disabledClientsAcl = Mockito.mock(SquidAcl.class);
        mobileClientsAcl = Mockito.mock(SquidAcl.class);
        mobileClientsPrivateNetworkAccessAcl = Mockito.mock(SquidAcl.class);
        torClientsAcl = Mockito.mock(SquidAcl.class);
        sslClientsAcl = Mockito.mock(SquidAcl.class);
        filteredClientsAcl = Mockito.mock(ConfigurableDeviceFilterAcl.class);

        createController(false);
    }

    private String makeTempPath(String name) throws IOException {
        File tempFile = File.createTempFile(name, null);
        tempFile.delete();
        tempFile.deleteOnExit();
        return tempFile.getAbsolutePath();
    }

    @AfterEach
    public void tearDown() {
    }

    @Test
    public void initTestEnabled() throws Exception {
        // verify listener has been registered
        Assertions.assertNotNull(sslStateListener);

        // make ssl-initialized callback
        sslStateListener.onInit(true);

        // verify that the init called from ssl context writes the necessary config files for the squid:
        compareToReference(outputConfigFile, "squid-eblocker-embedded.conf");
        compareToReference(mimeAclFilePath, "mimetypes.conf");
        compareToReference(xForwardDomainsPath, "xforward.domains.acl");
        compareToReference(xForwardIpsPath, "xforward.ips.acl");

        verify(torClientsAcl).update();
        verify(sslClientsAcl).update();
        verify(disabledClientsAcl).update();
        verify(filteredClientsAcl).update();
        verify(reloadingService).tellSquidToReloadConfig();

        // verify correct key / cert has been written to disk
        Assertions.assertTrue(Files.exists(Paths.get(sslKeyFilePath)));
        Assertions.assertTrue(Files.exists(Paths.get(sslCertFilePath)));
        Assertions.assertEquals(eblockerCa.getKey(), PKI.loadPrivateKey(new FileInputStream(sslKeyFilePath)));
        Assertions.assertEquals(eblockerCa.getCertificate(), PKI.loadCertificate(new FileInputStream(sslCertFilePath)));
    }

    @Test
    public void initClearsCertificateCache() throws Exception {
        Assertions.assertNotNull(sslStateListener);

        sslStateListener.onInit(true);

        verify(scriptRunner).runScript(squidClearCertCacheScript);
    }

    @Test
    public void initTestSslDisabled() {
        Mockito.when(sslService.getCa()).thenReturn(null);
        Mockito.when(sslService.isSslEnabled()).thenReturn(false);

        // verify listener has been registered
        Assertions.assertNotNull(sslStateListener);

        // make ssl-initialized callback
        sslStateListener.onInit(false);

        // verify that the init called from ssl context writes the necessary config files for the squid:
        compareToReference(outputConfigFile, "squid-eblocker-no-ssl.conf");
        compareToReference(mimeAclFilePath, "mimetypes.conf");
        compareToReference(xForwardDomainsPath, "xforward.domains.acl");
        compareToReference(xForwardIpsPath, "xforward.ips.acl");

        verify(torClientsAcl).update();
        verify(sslClientsAcl).update();
        verify(disabledClientsAcl).update();
        verify(filteredClientsAcl).update();
        verify(reloadingService).tellSquidToReloadConfig();

        // verify keys has not been written
        Assertions.assertFalse(Files.exists(Paths.get(sslKeyFilePath)));
        Assertions.assertFalse(Files.exists(Paths.get(sslCertFilePath)));
    }

    @Test
    public void initTestServerMode() {
        // Overrride default controller
        createController(true);
        // make ssl-initialized callback
        sslStateListener.onInit(true);

        // verify that the init called from ssl context writes the necessary config files for the squid:
        compareToReference(outputConfigFile, "squid-eblocker-server.conf");
    }

    @Test
    public void initCacheLogEnabledTest() {
        // set ssl recording as enabled
        Mockito.when(dataSource.getSslRecordErrors()).thenReturn(true);

        // Overrride default controller
        createController(false);

        // make ssl-initialized callback
        sslStateListener.onInit(true);

        // verify that the init called from ssl context writes the necessary config files for the squid:
        compareToReference(outputConfigFile, "squid-eblocker-cache-log.conf");
    }

    @Test
    public void testCaChange() throws Exception {
        // verify listener has been registered
        Assertions.assertNotNull(sslStateListener);

        // make ssl-initialized callback
        sslStateListener.onInit(true);
        Mockito.clearInvocations(scriptRunner);

        // verify correct key / cert has been written to disk
        Assertions.assertTrue(Files.exists(Paths.get(sslKeyFilePath)));
        Assertions.assertTrue(Files.exists(Paths.get(sslCertFilePath)));
        Assertions.assertEquals(eblockerCa.getKey(), PKI.loadPrivateKey(new FileInputStream(sslKeyFilePath)));
        Assertions.assertEquals(eblockerCa.getCertificate(), PKI.loadCertificate(new FileInputStream(sslCertFilePath)));

        // change ca
        EblockerCa alternativeCa = new EblockerCa(SslTestUtils.loadCertificateAndKey(SslTestUtils.ALTERNATIVE_CA_RESOURCE, SslTestUtils.UNIT_TEST_CA_PASSWORD));
        Mockito.when(sslService.getCa()).thenReturn(alternativeCa);
        sslStateListener.onCaChange();
        Assertions.assertEquals(alternativeCa.getKey(), PKI.loadPrivateKey(new FileInputStream(sslKeyFilePath)));
        Assertions.assertEquals(alternativeCa.getCertificate(), PKI.loadCertificate(new FileInputStream(sslCertFilePath)));
        verify(scriptRunner).runScript(squidClearCertCacheScript);
    }

    @Test
    public void javaScriptTest() {
        // init service
        Assertions.assertNotNull(sslStateListener);
        sslStateListener.onInit(true);

        Mockito.when(featureServiceSubscriber.getWebRTCBlockingState()).thenReturn(true);
        controller.updateMimeTypes();
        compareToReference(mimeAclFilePath, "mimetypes-with-javascript.conf");
        // expecting two runs as it's already scheduled once in constructor
        verify(reloadingService, times(2)).tellSquidToReloadConfig();
    }


    @Test
    public void downloadProtectionMimeTypesTest() throws IOException {
        Assertions.assertNotNull(sslStateListener);
        sslStateListener.onInit(true);
        String defaultMimeTypes = Files.readString(Paths.get(mimeAclFilePath));
        Assertions.assertFalse(defaultMimeTypes.contains("application/zip"));
        Assertions.assertFalse(defaultMimeTypes.contains("text/plain"));
        String defaultConfig = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertFalse(defaultConfig.contains("allow download_response"));
        Assertions.assertFalse(defaultConfig.contains("allow !has_content_type"));
        Assertions.assertFalse(defaultConfig.contains("rep_mime_type \"^$\""),
                "quoted ^$ would be treated by Squid as a file path");

        Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        controller.updateMimeTypes();
        String withDownloads = Files.readString(Paths.get(mimeAclFilePath));
        for (String type : List.of(
                "text/plain", "binary/octet-stream", "application/x-download", "application/force-download",
                "application/download", "application/octet-stream", "application/pdf", "application/zip",
                "application/x-rar-compressed", "application/vnd.rar", "application/x-7z-compressed",
                "application/gzip", "application/x-tar", "application/x-bzip2", "application/x-xz",
                "application/epub+zip",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.oasis.opendocument.text", "application/x-msdownload")) {
            Assertions.assertTrue(withDownloads.lines().anyMatch(type::equals),
                    "missing MIME type " + type);
        }
        String withGate = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertTrue(withGate.contains("\nadaptation_access eblocker_respmod allow download_response\n"),
                "dynamic download gate allow rule missing while download protection is active");
        Assertions.assertFalse(withGate.contains("rep_mime_type \"^$\""));
        Assertions.assertFalse(withGate.contains("allow !has_content_type"));
        verify(reloadingService, times(2)).tellSquidToReloadConfig();

        Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.OFF);
        controller.updateMimeTypes();
        String backToDefault = Files.readString(Paths.get(mimeAclFilePath));
        Assertions.assertEquals(defaultMimeTypes, backToDefault);
        String configWithoutGate = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertFalse(configWithoutGate.contains("allow download_response"),
                "download gate allow rule must be removed in OFF mode");
        Assertions.assertFalse(configWithoutGate.contains("allow !has_content_type"));
        Assertions.assertFalse(configWithoutGate.contains("rep_mime_type \"^$\""));
        verify(reloadingService, times(3)).tellSquidToReloadConfig();
    }

    @Test
    public void initWithDownloadProtectionEnabledWritesGateRuleAndDownloadTypes() throws IOException {
        Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        createController(false);
        Assertions.assertNotNull(sslStateListener);
        sslStateListener.onInit(true);

        String mimeTypes = Files.readString(Paths.get(mimeAclFilePath));
        Assertions.assertTrue(mimeTypes.lines().anyMatch("text/plain"::equals));
        Assertions.assertTrue(mimeTypes.lines().anyMatch("application/octet-stream"::equals));
        String config = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertTrue(config.contains("\nadaptation_access eblocker_respmod allow download_response\n"));

        Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        controller.updateMimeTypes();
        String stillConfigured = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertTrue(stillConfigured.contains("\nadaptation_access eblocker_respmod allow download_response\n"));
        // STANDARD/STRICT share the same gate: switching between them must not reload.
        verify(reloadingService, times(1)).tellSquidToReloadConfig();
    }

    @Test
    public void downloadGateTogglesForStandardAndStrictAndStaysOffInOffMode() throws IOException {
        Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.OFF);
        createController(false);
        Assertions.assertNotNull(sslStateListener);
        sslStateListener.onInit(true);

        String offConfig = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertFalse(offConfig.contains("allow download_response"), "OFF must not enable the download gate");
        Assertions.assertFalse(offConfig.contains("allow !has_content_type"));
        Assertions.assertFalse(offConfig.contains("rep_mime_type \"^$\""));

        for (HttpsShieldDownloadProtectionMode mode : List.of(
                HttpsShieldDownloadProtectionMode.STANDARD, HttpsShieldDownloadProtectionMode.STRICT)) {
            Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode()).thenReturn(mode);
            controller.updateMimeTypes();
            String enabledConfig = Files.readString(Paths.get(outputConfigFile));
            Assertions.assertTrue(enabledConfig.contains("\nadaptation_access eblocker_respmod allow download_response\n"),
                    mode + " must enable the download gate");
            Assertions.assertFalse(enabledConfig.contains("rep_mime_type \"^$\""),
                    "Squid would treat quoted ^$ as a file path");
            Assertions.assertFalse(enabledConfig.contains("allow !has_content_type"));
        }

        Mockito.when(featureServiceSubscriber.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.OFF);
        controller.updateMimeTypes();
        String offAgain = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertFalse(offAgain.contains("allow download_response"),
                "switching back to OFF must remove the download gate");
        Assertions.assertFalse(offAgain.contains("allow !has_content_type"));
        Assertions.assertFalse(offAgain.contains("rep_mime_type \"^$\""));
    }

    @Test
    public void testScheduledReload() throws IOException, InterruptedException {
        // init service
        Assertions.assertNotNull(sslStateListener);
        sslStateListener.onInit(true);

        verify(reloadingService).tellSquidToReloadConfig();
    }

    @Test
    public void testVpnAclUpdates() throws IOException, InterruptedException {
        Set<Device> devices = Collections.singleton(new Device());
        controller.updateVpnDevicesAcl(1, devices);
        Mockito.when(squidAclMocks.get("vpn/vpn-1.acl").update()).thenReturn(true);
        Mockito.clearInvocations(squidAclMocks.get("vpn/vpn-1.acl"));
        controller.updateVpnDevicesAcl(1, devices);

        Assertions.assertNotNull(squidAclMocks.get("vpn/vpn-1.acl"));
        Mockito.verify(squidAclMocks.get("vpn/vpn-1.acl")).setDevices(devices);
        Mockito.verify(squidAclMocks.get("vpn/vpn-1.acl")).update();

        verify(reloadingService).tellSquidToReloadConfig();
    }

    @Test
    public void testVpnClient() {
        OpenVpnClientState clientState = new OpenVpnClientState();
        clientState.setState(OpenVpnClientState.State.ACTIVE);
        clientState.setId(7);
        clientState.setRoute(18);
        Mockito.when(dataSource.getAll(OpenVpnClientState.class)).thenReturn(List.of(clientState));
        sslStateListener.onInit(true);

        compareToReference(outputConfigFile, "squid-eblocker-vpnclient.conf");
    }

    @Test
    public void testFilteredClientsAclUpdates() {
        Set<Device> devices = Collections.singleton(new Device());
        Mockito.when(filteredClientsAcl.update()).thenReturn(true);
        controller.updateDomainFilteredDevices(devices);

        Mockito.verify(filteredClientsAcl).setDevices(devices);
        Mockito.verify(filteredClientsAcl).update();

        verify(reloadingService).tellSquidToReloadConfig();
    }

    @Test
    public void testFilteredClientsAclUnchangedDoesNotReload() {
        controller.updateDomainFilteredDevices(Collections.emptySet());
        Mockito.verify(filteredClientsAcl).update();
        Mockito.verifyNoInteractions(reloadingService);
    }

    @Test
    public void testDeviceChangeUpdateAclNoChange() {
        ArgumentCaptor<DeviceService.DeviceChangeListener> changeListenerCaptor = ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        Mockito.verify(deviceService).addListener(changeListenerCaptor.capture());

        changeListenerCaptor.getValue().onChange(new Device());

        verify(torClientsAcl).update();
        verify(sslClientsAcl).update();
        verify(disabledClientsAcl).update();
        verify(filteredClientsAcl).update();
        verify(mobileClientsAcl).update();
        verify(mobileClientsPrivateNetworkAccessAcl).update();
        Mockito.verifyNoInteractions(reloadingService);
    }

    @Test
    public void testDeviceChangeUpdateAclChange() {
        SquidAcl[] aclMocks = { torClientsAcl, sslClientsAcl, disabledClientsAcl, filteredClientsAcl };

        ArgumentCaptor<DeviceService.DeviceChangeListener> changeListenerCaptor = ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        Mockito.verify(deviceService).addListener(changeListenerCaptor.capture());

        for (int i = 0; i < aclMocks.length; ++i) {
            for (int j = 0; j < aclMocks.length; ++j) {
                if (i != j) {
                    Mockito.reset(aclMocks[j]);
                } else {
                    Mockito.when(aclMocks[j].update()).thenReturn(true);
                }
            }

            changeListenerCaptor.getValue().onChange(new Device());
        }

        verify(reloadingService, Mockito.times(aclMocks.length)).tellSquidToReloadConfig();
    }

    @Test
    public void testNetworkEventsBeforeInitialConfigDoNotTriggerSquidReload() throws Exception {
        Assertions.assertNotNull(networkChangeListener);

        // Network events can arrive during first boot before SSL/Squid init has written squid-eblocker.conf:
        networkChangeListener.onNameServersChange(List.of("192.168.0.1"));
        verify(reloadingService, times(0)).tellSquidToReloadConfig();

        // SSL init writes the first prepared config and schedules exactly one reload:
        sslStateListener.onInit(true);
        verify(reloadingService, times(1)).tellSquidToReloadConfig();

        // init() must not write/reload again when the config is already ready:
        controller.init();
        verify(reloadingService, times(1)).tellSquidToReloadConfig();

        // After initial config is ready, network changes schedule reloads again:
        networkChangeListener.onNameServersChange(List.of("192.168.0.1"));
        verify(reloadingService, times(2)).tellSquidToReloadConfig();
    }

    @Test
    public void testIp6Options() {
        when(prefixMonitor.getCurrentPrefixes()).thenReturn(Set.of("2a02:1:1:1::/64", "2a02:2:2:2::/64"));

        sslStateListener.onInit(true);

        compareToReference(outputConfigFile, "squid-eblocker-ip6.conf");
    }

    @Test
    public void testWireGuardProviderAclAndTcpOutgoingMark() throws Exception {
        WireGuardProviderRuntimeState state = new WireGuardProviderRuntimeState();
        state.setState("CONNECTED");
        state.setActiveProfileId(3);
        state.setRoute(7);
        state.setMarksActive(true);
        when(dataSource.get(WireGuardProviderRuntimeState.class)).thenReturn(state);

        Device device = new Device();
        device.setId("dev1");
        controller.updateWireGuardProviderDevicesAcl(3, Set.of(device));
        ConfigurableDeviceFilterAcl acl = squidAclMocks.get(VPN_ACL_DIR_PATH + "/wireguard-provider-3.acl");
        Assertions.assertNotNull(acl);
        verify(acl).setDevices(Set.of(device));
        Mockito.clearInvocations(reloadingService);
        when(acl.update()).thenReturn(true);
        controller.updateWireGuardProviderDevicesAcl(3, Set.of(device));
        verify(reloadingService).tellSquidToReloadConfig();

        controller.updateSquidConfig();
        String config = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertTrue(config.contains(
                "acl outbound_wgprovider_3 src \"/etc/squid/wireguard-provider-3.acl\""), config);
        Assertions.assertTrue(config.contains(
                "tcp_outgoing_mark 0x7 outbound_wgprovider_3 !disabledClients"), config);

        controller.clearWireGuardProviderDevicesAcl(3);
        state.setMarksActive(false);
        state.setState("DISABLED");
        controller.updateSquidConfig();
        String cleared = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertFalse(cleared.contains("outbound_wgprovider_3"), cleared);
    }

    @Test
    public void testWireGuardProviderInstalledAclCleanupAndOrphanRemoval() throws Exception {
        java.nio.file.Path installed = Files.createTempDirectory("squid-installed-provider-acl");
        try {
            controller.setInstalledProviderAclDirectoryPath(installed.toString());
            java.nio.file.Path acl3 = installed.resolve("wireguard-provider-3.acl");
            Files.writeString(acl3, "10.0.0.1\n");
            controller.clearWireGuardProviderDevicesAcl(3);
            Assertions.assertFalse(Files.exists(acl3));

            WireGuardProviderRuntimeState state = new WireGuardProviderRuntimeState();
            state.setState("CONNECTED");
            state.setActiveProfileId(3);
            state.setRoute(7);
            state.setMarksActive(true);
            when(dataSource.get(WireGuardProviderRuntimeState.class)).thenReturn(state);
            controller.updateSquidConfig();
            String config = Files.readString(Paths.get(outputConfigFile));
            Assertions.assertTrue(config.contains("src \"" + installed + "/wireguard-provider-3.acl\""), config);
            when(dataSource.get(WireGuardProviderRuntimeState.class)).thenReturn(null);

            java.nio.file.Path acl9 = installed.resolve("wireguard-provider-9.acl");
            Files.writeString(acl9, "10.0.0.2\n");
            java.nio.file.Path other = installed.resolve("vpn-9.acl");
            Files.writeString(other, "10.0.0.3\n");
            Assertions.assertTrue(controller.removeOrphanWireGuardProviderAcls(Set.of(3)));
            Assertions.assertFalse(Files.exists(acl9));
            Assertions.assertTrue(Files.exists(other));
            Files.deleteIfExists(other);
        } finally {
            Files.deleteIfExists(installed.resolve("wireguard-provider-3.acl"));
            Files.deleteIfExists(installed.resolve("wireguard-provider-9.acl"));
            Files.deleteIfExists(installed);
        }
    }

    @Test
    public void testWireGuardProviderOptionsAbsentWhenInactive() throws Exception {
        when(dataSource.get(WireGuardProviderRuntimeState.class)).thenReturn(null);
        controller.updateSquidConfig();
        String config = Files.readString(Paths.get(outputConfigFile));
        Assertions.assertFalse(config.contains("outbound_wgprovider_"), config);

        WireGuardProviderRuntimeState guardOnly = new WireGuardProviderRuntimeState();
        guardOnly.setState("STARTING");
        guardOnly.setActiveProfileId(4);
        guardOnly.setRoute(8);
        guardOnly.setMarksActive(false);
        guardOnly.setGuardActive(true);
        when(dataSource.get(WireGuardProviderRuntimeState.class)).thenReturn(guardOnly);
        controller.updateSquidConfig();
        Assertions.assertFalse(Files.readString(Paths.get(outputConfigFile)).contains("outbound_wgprovider_"));
    }

    private void compareToReference(String file, String reference) {
        String expected = ResourceHandler.load(new SimpleResource(squidTestdata(reference)));
        String result = ResourceHandler.load(new SimpleResource(file));
        assertEquals(expected, result);
    }

    private String squidTestdata(String name) {
        return "classpath:test-data/squid/" + name;
    }

    @Test
    public void ensureTorClientAclUpToDateForcesReloadAfterUnknownOrFailedReload() {
        Mockito.when(torClientsAcl.update()).thenReturn(false);
        Mockito.when(reloadingService.hasPendingReload()).thenReturn(false);
        Mockito.when(reloadingService.getLastReloadOutcome())
                .thenReturn(SquidReloadingService.ReloadOutcome.UNKNOWN);
        Mockito.when(reloadingService.reloadNow()).thenReturn(true);
        Assertions.assertTrue(controller.ensureTorClientAclUpToDate());
        verify(reloadingService).reloadNow();

        Mockito.clearInvocations(reloadingService);
        Mockito.when(reloadingService.getLastReloadOutcome())
                .thenReturn(SquidReloadingService.ReloadOutcome.FAILED);
        Mockito.when(reloadingService.reloadNow()).thenReturn(false);
        Assertions.assertFalse(controller.ensureTorClientAclUpToDate());
        verify(reloadingService).reloadNow();

        Mockito.clearInvocations(reloadingService);
        Mockito.when(reloadingService.reloadNow()).thenReturn(true);
        Assertions.assertTrue(controller.ensureTorClientAclUpToDate());
        verify(reloadingService).reloadNow();

        Mockito.clearInvocations(reloadingService);
        Mockito.when(reloadingService.getLastReloadOutcome())
                .thenReturn(SquidReloadingService.ReloadOutcome.SUCCESS);
        Assertions.assertTrue(controller.ensureTorClientAclUpToDate());
        verify(reloadingService, Mockito.never()).reloadNow();
    }

    @Test
    public void ensureTorClientAclUpToDateReloadsOnAclChangeOrPendingReload() {
        Mockito.when(reloadingService.getLastReloadOutcome())
                .thenReturn(SquidReloadingService.ReloadOutcome.SUCCESS);
        Mockito.when(torClientsAcl.update()).thenReturn(true);
        Mockito.when(reloadingService.reloadNow()).thenReturn(true);
        Assertions.assertTrue(controller.ensureTorClientAclUpToDate());
        verify(reloadingService).reloadNow();

        Mockito.clearInvocations(reloadingService);
        Mockito.when(torClientsAcl.update()).thenReturn(false);
        Mockito.when(reloadingService.hasPendingReload()).thenReturn(true);
        Mockito.when(reloadingService.reloadNow()).thenReturn(false);
        Assertions.assertFalse(controller.ensureTorClientAclUpToDate());
        verify(reloadingService).reloadNow();
    }

    private void createController(boolean serverMode) {
        String confTemplateFilePath = squidTestdata("ssl-template.conf");
        String confStaticFilePath = squidTestdata("static.conf");
        String confSslExclusivePath = squidTestdata("ssl.exclusive.conf");
        String confNoSslExclusivePath = squidTestdata("noSsl.exclusive.conf");

        JsonWebTokenHandler jsonWebTokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        networkServices = Mockito.mock(NetworkServices.class);
        Mockito.doAnswer(im -> networkChangeListener = im.getArgument(0))
                .when(networkServices).addListener(Mockito.any());
        OpenVpnServerService openVpnServerService = Mockito.mock(OpenVpnServerService.class);
        Mockito.when(openVpnServerService.isOpenVpnServerEnabled()).thenReturn(serverMode);
        Mockito.when(environment.isServer()).thenReturn(serverMode);

        ConfigurableDeviceFilterAclFactory squidAclFactory = path -> {
            ConfigurableDeviceFilterAcl acl = Mockito.mock(ConfigurableDeviceFilterAcl.class);
            squidAclMocks.put(path, acl);
            return acl;
        };

        // simulate dynamic configuration
        networkInterface = Mockito.mock(NetworkInterfaceWrapper.class);
        when(networkInterface.getFirstIPv4Address()).thenReturn(ip4Address);

        JsonWebToken jwt = Mockito.mock(JsonWebToken.class);
        when(jwt.getToken()).thenReturn("unit-test-token");
        when(jsonWebTokenHandler.generateSquidToken()).thenReturn(jwt);

        controller = new SquidConfigController(
                sslClientsAcl,
                torClientsAcl,
                disabledClientsAcl,
                filteredClientsAcl,
                mobileClientsAcl,
                mobileClientsPrivateNetworkAccessAcl,
                VPN_ACL_DIR_PATH,
                mimeAclFilePath,
                xForwardDomainsPath,
                xForwardIpsPath,
                X_FORWARD_IPS,
                squidClearCertCacheScript,
                confTemplateFilePath,
                confStaticFilePath,
                confSslExclusivePath,
                confNoSslExclusivePath,
                outputConfigFile,
                CACHE_LOG,
                sslKeyFilePath,
                sslCertFilePath,
                squidWorkers,
                CONTROL_BAR_HOST,
                CONTROL_BAR_FALLBACK_IP,
                EBLOCKER_DNS_NAMES,
                scriptRunner, reloadingService, dataSource, sslService,
                networkInterface, jsonWebTokenHandler, networkServices,
                deviceService, squidAclFactory,
                openVpnServerService,
                environment,
                prefixMonitor,
                featureServiceSubscriber,
                Mockito.mock(DeveloperDebugSettings.class));
    }

}
