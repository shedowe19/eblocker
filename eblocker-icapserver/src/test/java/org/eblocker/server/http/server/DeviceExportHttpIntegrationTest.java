package org.eblocker.server.http.server;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.eblocker.server.common.PauseDeviceController;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DeviceFactory;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserProfileModule;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.http.controller.AnonymousController;
import org.eblocker.server.http.controller.AppWhitelistModuleController;
import org.eblocker.server.http.controller.AuthenticationController;
import org.eblocker.server.http.controller.BlockerController;
import org.eblocker.server.http.controller.CentralDomainRuleController;
import org.eblocker.server.http.controller.ConfigurationBackupController;
import org.eblocker.server.http.controller.ConnectionCheckController;
import org.eblocker.server.http.controller.ControlBarController;
import org.eblocker.server.http.controller.CustomerInfoController;
import org.eblocker.server.http.controller.CustomDomainFilterConfigController;
import org.eblocker.server.http.controller.DashboardCardController;
import org.eblocker.server.http.controller.DeveloperConsoleController;
import org.eblocker.server.http.controller.DeveloperController;
import org.eblocker.server.http.controller.DeviceRegistrationController;
import org.eblocker.server.http.controller.DiagnosticToolsController;
import org.eblocker.server.http.controller.WireGuardServerController;
import org.eblocker.server.http.controller.DnsController;
import org.eblocker.server.http.controller.DoctorController;
import org.eblocker.server.http.controller.DomainRecorderController;
import org.eblocker.server.http.controller.DomainWhiteListController;
import org.eblocker.server.http.controller.EventController;
import org.eblocker.server.http.controller.FactoryResetController;
import org.eblocker.server.http.controller.FeatureController;
import org.eblocker.server.http.controller.FeatureToggleController;
import org.eblocker.server.http.controller.FilterController;
import org.eblocker.server.http.controller.FilterStatisticsController;
import org.eblocker.server.http.controller.MessageCenterController;
import org.eblocker.server.http.controller.MobileConnectionCheckController;
import org.eblocker.server.http.controller.MobileDnsCheckController;
import org.eblocker.server.http.controller.NetworkController;
import org.eblocker.server.http.controller.OpenVpnController;
import org.eblocker.server.http.controller.OpenVpnServerController;
import org.eblocker.server.http.controller.PageContextController;
import org.eblocker.server.http.controller.ParentalControlController;
import org.eblocker.server.http.controller.ParentalControlFilterListsController;
import org.eblocker.server.http.controller.ProductMigrationController;
import org.eblocker.server.http.controller.RecordingController;
import org.eblocker.server.http.controller.RedirectController;
import org.eblocker.server.http.controller.ReminderController;
import org.eblocker.server.http.controller.RestoreFromBackupController;
import org.eblocker.server.http.controller.SSLController;
import org.eblocker.server.http.controller.SettingsController;
import org.eblocker.server.http.controller.SetupWizardController;
import org.eblocker.server.http.controller.SplashController;
import org.eblocker.server.http.controller.TasksController;
import org.eblocker.server.http.controller.TimestampController;
import org.eblocker.server.http.controller.TimezoneController;
import org.eblocker.server.http.controller.TosController;
import org.eblocker.server.http.controller.TransactionRecorderController;
import org.eblocker.server.http.controller.UpdateController;
import org.eblocker.server.http.controller.UserAgentController;
import org.eblocker.server.http.controller.UserController;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.DeviceControllerImpl;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.AnonymousService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DevicePermissionsService;
import org.eblocker.server.http.service.DeviceScanningService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceExportHttpIntegrationTest {

    private EblockerHttpsServer httpsServer;
    private WebServer.BoundConnector connector;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        httpsServer = createServer();
        connector = httpsServer.getWebServer().bindHttp(0);
        port = connector.getLocalPort();
        assertTrue(port > 0);
    }

    @AfterEach
    void tearDown() {
        if (connector != null) {
            connector.close();
        }
        if (httpsServer != null) {
            httpsServer.stop();
        }
    }

    @Test
    void csvExportWorksOverRealHttpIndependentlyOfSearchColumnsAndPage() throws Exception {
        HttpResult result = send("GET",
                "/api/adminconsole/devices/export?type=csv&search=Phone&page=2&pageSize=1&columns=name&sort=name",
                "admin-token");
        assertEquals(200, result.status, result.bodyText());
        assertEquals("text/csv; charset=UTF-8", result.header("Content-Type"));
        assertEquals("attachment; filename=\"devices.csv\"", result.header("Content-Disposition"));
        assertTrue(result.body.length > 0);

        String text = result.bodyText();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), CSVFormat.DEFAULT)) {
            List<CSVRecord> records = parser.getRecords();
            assertEquals(4, records.size());
            assertEquals(20, records.get(0).size());
            assertEquals("ID", records.get(0).get(0));
            assertEquals("Device name", records.get(0).get(1));
            assertEquals("IPv4 addresses", records.get(0).get(5));

            CSVRecord laptop = findById(records, "device:010203040506");
            assertNotNull(laptop);
            assertEquals("Laptop \"Work\", Café; 100%", laptop.get(1));
            assertEquals("Laptop \"Work\", Café; 100%", laptop.get(2));
            assertEquals("Acme\tCorp & <Sons>", laptop.get(3));
            assertEquals("192.168.0.2\n192.168.0.3", laptop.get(5));
            assertEquals("2001:db8::1\n2001:db8::2", laptop.get(6));
            assertEquals("enabled", laptop.get(7));
            assertEquals("Alice", laptop.get(10));
            assertEquals("Profile <Kids>", laptop.get(11));

            CSVRecord phone = findById(records, "device:0a0b0c0d0e0f");
            assertNotNull(phone);
            assertEquals("Line1\nLine2 & <tag> =SUM(A1)", phone.get(1));
            assertEquals("Vendor, Inc.", phone.get(3));
            assertEquals("10.0.0.5", phone.get(5));
            assertEquals("fe80::5", phone.get(6));
            assertEquals("disabled", phone.get(7));
        }
    }

    @Test
    void tsvExportWorksOverRealHttpWithTabDelimiterAndLosslessFields() throws Exception {
        HttpResult result = send("GET", "/api/adminconsole/devices/export?type=tsv", "admin-token");
        assertEquals(200, result.status, result.bodyText());
        assertEquals("text/tab-separated-values; charset=UTF-8", result.header("Content-Type"));
        assertEquals("attachment; filename=\"devices.tsv\"", result.header("Content-Disposition"));

        String text = result.bodyText();
        assertTrue(text.contains("\t"), "TSV response must contain tab delimiters");
        CSVFormat tsvFormat = CSVFormat.Builder.create(CSVFormat.TDF).setDelimiter('\t').build();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), tsvFormat)) {
            List<CSVRecord> records = parser.getRecords();
            assertEquals(4, records.size());
            assertEquals("Device name", records.get(0).get(1));
            CSVRecord laptop = findById(records, "device:010203040506");
            assertNotNull(laptop);
            assertEquals("Laptop \"Work\", Café; 100%", laptop.get(1));
            assertEquals("Acme\tCorp & <Sons>", laptop.get(3));
            assertEquals("192.168.0.2\n192.168.0.3", laptop.get(5));
            assertEquals("2001:db8::1\n2001:db8::2", laptop.get(6));
            CSVRecord phone = findById(records, "device:0a0b0c0d0e0f");
            assertNotNull(phone);
            assertEquals("Line1\nLine2 & <tag> =SUM(A1)", phone.get(1));
        }
    }

    @Test
    void xlsxExportWorksOverRealHttpAsValidOoxmlWorkbook() throws Exception {
        HttpResult result = send("GET", "/api/adminconsole/devices/export?type=xlsx", "admin-token");
        assertEquals(200, result.status, result.bodyText());
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                result.header("Content-Type"));
        assertEquals("attachment; filename=\"devices.xlsx\"", result.header("Content-Disposition"));
        assertTrue(result.body.length > 4);
        assertEquals('P', result.body[0]);
        assertEquals('K', result.body[1]);

        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(result.body))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                zip.transferTo(out);
                entries.put(entry.getName(), out.toByteArray());
            }
        }
        for (String name : Arrays.asList("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
                "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml")) {
            assertTrue(entries.containsKey(name), "Missing XLSX entry " + name);
        }
        String contentTypes = new String(entries.get("[Content_Types].xml"), StandardCharsets.UTF_8);
        assertTrue(contentTypes.contains("spreadsheetml.sheet.main+xml"));

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document workbook = factory.newDocumentBuilder()
                .parse(new InputSource(new ByteArrayInputStream(entries.get("xl/workbook.xml"))));
        assertEquals("Devices",
                workbook.getElementsByTagName("sheet").item(0).getAttributes().getNamedItem("name").getNodeValue());

        Document sheet = factory.newDocumentBuilder()
                .parse(new InputSource(new ByteArrayInputStream(entries.get("xl/worksheets/sheet1.xml"))));
        NodeList rows = sheet.getElementsByTagName("row");
        assertEquals(4, rows.getLength());

        List<List<String>> rowValues = new ArrayList<>();
        for (int i = 0; i < rows.getLength(); i++) {
            NodeList cells = ((Element) rows.item(i)).getElementsByTagName("c");
            List<String> values = new ArrayList<>();
            for (int c = 0; c < cells.getLength(); c++) {
                values.add(((Element) cells.item(c)).getTextContent());
            }
            rowValues.add(values);
        }
        assertEquals(20, rowValues.get(0).size());
        assertEquals("Device name", rowValues.get(0).get(1));
        List<String> laptop = rowValues.stream()
                .filter(row -> "device:010203040506".equals(row.get(0)))
                .findFirst().orElseThrow(AssertionError::new);
        assertEquals("Laptop \"Work\", Café; 100%", laptop.get(1));
        assertEquals("Acme\tCorp & <Sons>", laptop.get(3));
        assertEquals("192.168.0.2\n192.168.0.3", laptop.get(5));
        assertEquals("2001:db8::1\n2001:db8::2", laptop.get(6));
        List<String> phone = rowValues.stream()
                .filter(row -> "device:0a0b0c0d0e0f".equals(row.get(0)))
                .findFirst().orElseThrow(AssertionError::new);
        assertEquals("Line1\nLine2 & <tag> =SUM(A1)", phone.get(1));

        String sheetXml = new String(entries.get("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8);
        assertTrue(sheetXml.contains("Laptop &quot;Work&quot;, Café; 100%"));
        assertTrue(sheetXml.contains("Acme&#9;Corp &amp; &lt;Sons&gt;"));
    }

    @Test
    void exportRouteKeepsAdminAuthenticationAndRejectsInvalidFormatAndOldReservedParameter() throws Exception {
        HttpResult anonymous = send("GET", "/api/adminconsole/devices/export?type=csv", null);
        assertEquals(401, anonymous.status);

        HttpResult wrongContext = send("GET", "/api/adminconsole/devices/export?type=csv", "dashboard-token");
        assertEquals(401, wrongContext.status);

        HttpResult post = send("POST", "/api/adminconsole/devices/export?type=csv", "admin-token");
        assertEquals(405, post.status);

        HttpResult invalidFormat = send("GET", "/api/adminconsole/devices/export?type=pdf", "admin-token");
        assertEquals(400, invalidFormat.status, invalidFormat.bodyText());
        assertFalse(invalidFormat.bodyText().contains("Document nesting depth"));

        HttpResult reservedFormat = send("GET", "/api/adminconsole/devices/export?format=csv", "admin-token");
        assertEquals(400, reservedFormat.status);
        assertFalse(reservedFormat.bodyText().contains("Document nesting depth"),
                reservedFormat.bodyText());

        HttpResult defaultFormat = send("GET", "/api/adminconsole/devices/export", "admin-token");
        assertEquals(200, defaultFormat.status, defaultFormat.bodyText());
        assertEquals("text/csv; charset=UTF-8", defaultFormat.header("Content-Type"));
        assertTrue(defaultFormat.bodyText().startsWith("ID,"), defaultFormat.bodyText());
    }

    private static CSVRecord findById(List<CSVRecord> records, String id) {
        return records.stream().filter(record -> id.equals(record.get(0))).findFirst().orElse(null);
    }

    private static String getHeader(Map<String, List<String>> headers, String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name) && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    private HttpResult send(String method, String path, String token) throws Exception {
        URI uri = URI.create("http://127.0.0.1:" + port + path);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
        if ("POST".equals(method)) {
            builder.method(method, HttpRequest.BodyPublishers.ofString("", StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new HttpResult(response.statusCode(), response.headers().map(), response.body());
    }

    private static final class HttpResult {
        private final int status;
        private final Map<String, List<String>> headers;
        private final byte[] body;

        private HttpResult(int status, Map<String, List<String>> headers, byte[] body) {
            this.status = status;
            this.headers = headers;
            this.body = body;
        }

        private String header(String name) {
            return getHeader(headers, name);
        }

        private String bodyText() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private EblockerHttpsServer createServer() {
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDevices(true)).thenReturn(Arrays.asList(laptop(), phone()));

        UserService userService = Mockito.mock(UserService.class);
        UserModule user = Mockito.mock(UserModule.class);
        Mockito.when(user.getId()).thenReturn(7);
        Mockito.when(user.getName()).thenReturn("Alice");
        Mockito.when(user.getAssociatedProfileId()).thenReturn(7);
        Mockito.when(userService.getUsers(false)).thenReturn(Collections.singletonList(user));

        ParentalControlService parentalControlService = Mockito.mock(ParentalControlService.class);
        UserProfileModule profile = Mockito.mock(UserProfileModule.class);
        Mockito.when(profile.getId()).thenReturn(7);
        Mockito.when(profile.getName()).thenReturn("Profile <Kids>");
        Mockito.when(parentalControlService.getProfiles()).thenReturn(Collections.singletonList(profile));

        NetworkInterfaceWrapper networkInterfaceWrapper = Mockito.mock(NetworkInterfaceWrapper.class);
        Mockito.when(networkInterfaceWrapper.getHardwareAddressHex()).thenReturn("eb0000000000");
        Mockito.when(networkInterfaceWrapper.getAddresses()).thenReturn(Arrays.asList(
                IpAddress.parse("10.10.10.10"), IpAddress.parse("fe80::10:10:10:10")));
        FeatureToggleRouter featureToggleRouter = Mockito.mock(FeatureToggleRouter.class);
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        DeviceRegistrationProperties registrationProperties = Mockito.mock(DeviceRegistrationProperties.class);
        Mockito.when(registrationProperties.getDeviceName()).thenReturn("Test eBlocker");

        DeviceControllerImpl deviceController = new DeviceControllerImpl(
                Mockito.mock(AnonymousService.class),
                Mockito.mock(DevicePermissionsService.class),
                Mockito.mock(DeviceScanningService.class),
                deviceService,
                registrationProperties,
                featureToggleRouter,
                networkInterfaceWrapper,
                Mockito.mock(NetworkStateMachine.class),
                Mockito.mock(OpenVpnService.class),
                Mockito.mock(PauseDeviceController.class),
                Mockito.mock(DeviceFactory.class),
                userService,
                parentalControlService);

        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        Mockito.when(tokenHandler.verifyToken("admin-token")).thenReturn(
                new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, Long.MAX_VALUE, true));
        Mockito.when(tokenHandler.verifyToken("dashboard-token")).thenReturn(
                new TokenInfo(AppContext.DASHBOARD, Long.MAX_VALUE, Long.MAX_VALUE, true));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        return new EblockerHttpsServer(
                0,
                0,
                false,
                1024 * 1024,
                securityProcessor,
                Mockito.mock(DashboardAuthorizationProcessor.class),
                Mockito.mock(StartupStatusReporter.class),
                Mockito.mock(BaseURLs.class),
                Mockito.mock(StaticFileController.class),
                Mockito.mock(DiagnosticsReportController.class),
                Mockito.mock(SystemStatusController.class),
                Mockito.mock(SSLContextHandler.class),
                Mockito.mock(AnonymousController.class),
                Mockito.mock(AppWhitelistModuleController.class),
                Mockito.mock(AuthenticationController.class),
                Mockito.mock(ControlBarController.class),
                Mockito.mock(SplashController.class),
                deviceController,
                Mockito.mock(DeviceRegistrationController.class),
                Mockito.mock(DeveloperController.class),
                Mockito.mock(DeveloperConsoleController.class),
                Mockito.mock(DeveloperConsoleService.class),
                Mockito.mock(DnsController.class),
                Mockito.mock(DomainWhiteListController.class),
                Mockito.mock(EventController.class),
                Mockito.mock(FactoryResetController.class),
                Mockito.mock(FeatureToggleController.class),
                Mockito.mock(FilterController.class),
                Mockito.mock(MessageCenterController.class),
                Mockito.mock(NetworkController.class),
                Mockito.mock(OpenVpnController.class),
                Mockito.mock(OpenVpnServerController.class),
                Mockito.mock(PageContextController.class),
                Mockito.mock(ParentalControlController.class),
                Mockito.mock(ParentalControlFilterListsController.class),
                Mockito.mock(RecordingController.class),
                Mockito.mock(RedirectController.class),
                Mockito.mock(ReminderController.class),
                Mockito.mock(RestoreFromBackupController.class),
                Mockito.mock(SSLController.class),
                Mockito.mock(SettingsController.class),
                Mockito.mock(SetupWizardController.class),
                Mockito.mock(TimestampController.class),
                Mockito.mock(TimezoneController.class),
                Mockito.mock(TransactionRecorderController.class),
                Mockito.mock(UpdateController.class),
                Mockito.mock(UserAgentController.class),
                Mockito.mock(UserController.class),
                Mockito.mock(ProductMigrationController.class),
                Mockito.mock(DashboardCardController.class),
                Mockito.mock(CustomerInfoController.class),
                Mockito.mock(FeatureController.class),
                Mockito.mock(MobileConnectionCheckController.class),
                Mockito.mock(MobileDnsCheckController.class),
                Mockito.mock(TosController.class),
                Mockito.mock(FilterStatisticsController.class),
                Mockito.mock(ConfigurationBackupController.class),
                Mockito.mock(CustomDomainFilterConfigController.class),
                Mockito.mock(CentralDomainRuleController.class),
                Mockito.mock(TasksController.class),
                Mockito.mock(ConnectionCheckController.class),
                Mockito.mock(BlockerController.class),
                Mockito.mock(DomainRecorderController.class),
                Mockito.mock(DoctorController.class),
                Mockito.mock(DiagnosticToolsController.class),
                Mockito.mock(org.eblocker.server.http.controller.StatisticsController.class),
                Mockito.mock(WireGuardServerController.class)
        );
    }

    private static Device laptop() {
        Device device = new Device();
        device.setId("device:010203040506");
        device.setName("Laptop \"Work\", Café; 100%");
        device.setNameSource(Device.NameSource.DHCP);
        device.setVendor("Acme\tCorp & <Sons>");
        device.setIpAddresses(Arrays.asList(
                IpAddress.parse("192.168.0.2"),
                IpAddress.parse("192.168.0.3"),
                IpAddress.parse("2001:db8::1"),
                IpAddress.parse("2001:db8::2")));
        device.setEnabled(true);
        device.setPaused(false);
        device.setOnline(true);
        device.setAssignedUser(7);
        device.setOperatingUser(7);
        device.setDomainRecordingEnabled(true);
        device.setLastSeen(Instant.parse("2026-12-31T10:15:30Z"));
        return device;
    }

    private static Device phone() {
        Device device = new Device();
        device.setId("device:0a0b0c0d0e0f");
        device.setName("Line1\nLine2 & <tag> =SUM(A1)");
        device.setNameSource(Device.NameSource.MANUAL);
        device.setVendor("Vendor, Inc.");
        device.setIpAddresses(Arrays.asList(IpAddress.parse("10.0.0.5"), IpAddress.parse("fe80::5")));
        device.setEnabled(false);
        device.setPaused(false);
        device.setOnline(false);
        device.setAssignedUser(7);
        device.setOperatingUser(7);
        return device;
    }
}
