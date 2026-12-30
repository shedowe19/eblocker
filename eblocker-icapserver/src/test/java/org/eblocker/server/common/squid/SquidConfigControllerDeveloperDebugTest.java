package org.eblocker.server.common.squid;

import org.eblocker.server.common.Environment;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.squid.acl.ConfigurableDeviceFilterAcl;
import org.eblocker.server.common.squid.acl.ConfigurableDeviceFilterAclFactory;
import org.eblocker.server.common.squid.acl.SquidAcl;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.security.JsonWebToken;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

public class SquidConfigControllerDeveloperDebugTest {

    private static final String CACHE_LOG = "/var/log/squid/cache.log";

    @TempDir
    Path tempDir;

    private DataSource dataSource;
    private DeveloperDebugSettings developerDebugSettings;
    private Path outputConfigFile;
    private SquidConfigController controller;

    @BeforeEach
    void setUp() {
        outputConfigFile = tempDir.resolve("squid-eblocker.conf");
        dataSource = Mockito.mock(DataSource.class);
        developerDebugSettings = new DeveloperDebugSettings(tempDir.resolve("developer-state"));
        controller = createController();
    }

    @Test
    void squidDebugEnabledEmitsCacheLogAndDebugOptions() throws Exception {
        developerDebugSettings.setEnabled("squid", true);

        controller.updateSquidConfig();

        String config = Files.readString(outputConfigFile);
        assertTrue(config.contains("cache_log " + CACHE_LOG + "\n"), config);
        assertTrue(config.contains("debug_options ALL,1 22,3\n"), config);
        assertFalse(config.contains("cache_log /dev/null"), config);
        assertFalse(config.contains("debug_options ALL,0"), config);
    }

    @Test
    void squidDebugDisabledKeepsExistingExpectation() throws Exception {
        controller.updateSquidConfig();

        String config = Files.readString(outputConfigFile);
        assertTrue(config.contains("cache_log /dev/null\n"), config);
        assertTrue(config.contains("debug_options ALL,0\n"), config);
        assertFalse(config.contains("ALL,1 22,3"), config);
        assertFalse(config.contains("cache_log " + CACHE_LOG), config);
    }

    @Test
    void squidDebugCombinesWithSslRecordErrors() throws Exception {
        when(dataSource.getSslRecordErrors()).thenReturn(true);
        developerDebugSettings.setEnabled("squid", true);

        controller.updateSquidConfig();

        String config = Files.readString(outputConfigFile);
        assertTrue(config.contains("cache_log " + CACHE_LOG + "\n"), config);
        assertTrue(config.contains("debug_options ALL,1 22,3 83,1\n"), config);
    }

    @Test
    void sslRecordErrorsWithoutDeveloperDebugArePreserved() throws Exception {
        when(dataSource.getSslRecordErrors()).thenReturn(true);

        controller.updateSquidConfig();

        String config = Files.readString(outputConfigFile);
        assertTrue(config.contains("cache_log " + CACHE_LOG + "\n"), config);
        assertTrue(config.contains("debug_options 83,1\n"), config);
        assertFalse(config.contains("ALL,1 22,3"), config);
    }

    private SquidConfigController createController() {
        SquidAcl sslClientsAcl = Mockito.mock(SquidAcl.class);
        SquidAcl torClientsAcl = Mockito.mock(SquidAcl.class);
        SquidAcl disabledClientsAcl = Mockito.mock(SquidAcl.class);
        SquidAcl mobileClientsAcl = Mockito.mock(SquidAcl.class);
        SquidAcl mobileClientsPrivateNetworkAccessAcl = Mockito.mock(SquidAcl.class);
        ConfigurableDeviceFilterAcl filteredClientsAcl = Mockito.mock(ConfigurableDeviceFilterAcl.class);
        ConfigurableDeviceFilterAclFactory squidAclFactory = path -> Mockito.mock(ConfigurableDeviceFilterAcl.class);
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        SquidReloadingService reloadingService = Mockito.mock(SquidReloadingService.class);
        SslService sslService = Mockito.mock(SslService.class);
        when(sslService.isSslEnabled()).thenReturn(true);
        NetworkInterfaceWrapper networkInterface = Mockito.mock(NetworkInterfaceWrapper.class);
        when(networkInterface.getFirstIPv4Address()).thenReturn(Ip4Address.parse("192.168.178.42"));
        JsonWebToken jwt = Mockito.mock(JsonWebToken.class);
        when(jwt.getToken()).thenReturn("unit-test-token");
        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        when(tokenHandler.generateSquidToken()).thenReturn(jwt);
        NetworkServices networkServices = Mockito.mock(NetworkServices.class);
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        OpenVpnServerService openVpnServerService = Mockito.mock(OpenVpnServerService.class);
        Environment environment = Mockito.mock(Environment.class);
        Ip6PrefixMonitor prefixMonitor = Mockito.mock(Ip6PrefixMonitor.class);
        FeatureServiceSubscriber featureServiceSubscriber = Mockito.mock(FeatureServiceSubscriber.class);

        return new SquidConfigController(
                sslClientsAcl,
                torClientsAcl,
                disabledClientsAcl,
                filteredClientsAcl,
                mobileClientsAcl,
                mobileClientsPrivateNetworkAccessAcl,
                tempDir.resolve("vpn").toString(),
                tempDir.resolve("mimetypes.conf").toString(),
                tempDir.resolve("xforward.domains.acl").toString(),
                tempDir.resolve("xforward.ips.acl").toString(),
                "10.0.0.0/8, 1.2.3.4",
                "clear_certificate_cache",
                "classpath:test-data/squid/ssl-template.conf",
                "classpath:test-data/squid/static.conf",
                "classpath:test-data/squid/ssl.exclusive.conf",
                "classpath:test-data/squid/noSsl.exclusive.conf",
                outputConfigFile.toString(),
                CACHE_LOG,
                tempDir.resolve("ssl.key").toString(),
                tempDir.resolve("ssl.cert").toString(),
                "3",
                "controlbar.eblocker.com",
                "169.254.93.109",
                "eblocker.box, block.box",
                scriptRunner,
                reloadingService,
                dataSource,
                sslService,
                networkInterface,
                tokenHandler,
                networkServices,
                deviceService,
                squidAclFactory,
                openVpnServerService,
                environment,
                prefixMonitor,
                featureServiceSubscriber,
                developerDebugSettings);
    }
}
