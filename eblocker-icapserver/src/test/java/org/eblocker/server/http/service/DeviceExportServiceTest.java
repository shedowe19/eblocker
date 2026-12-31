package org.eblocker.server.http.service;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DeviceExportServiceTest {

    private List<Device> devices() {
        Device first = new Device();
        first.setId("device:010203040506");
        first.setName("Laptop \"Work\", Café; 100%");
        first.setNameSource(Device.NameSource.DHCP);
        first.setVendor("Acme\tCorp & <Sons>");
        first.setIpAddresses(Arrays.asList(
                IpAddress.parse("192.168.0.2"),
                IpAddress.parse("192.168.0.3"),
                IpAddress.parse("2001:db8::1"),
                IpAddress.parse("2001:db8::2")));
        first.setEnabled(true);
        first.setPaused(false);
        first.setOnline(true);
        first.setAssignedUser(7);
        first.setOperatingUser(8);
        first.setDomainRecordingEnabled(true);
        first.setWireGuardEnabled(true);
        first.setLastSeen(Instant.parse("2026-12-31T10:15:30Z"));

        Device second = new Device();
        second.setId("device:0a0b0c0d0e0f");
        second.setName("Line1\nLine2 & <tag> =SUM(A1)");
        second.setNameSource(Device.NameSource.MANUAL);
        second.setVendor("Vendor, Inc.");
        second.setIpAddresses(Arrays.asList(IpAddress.parse("10.0.0.5"), IpAddress.parse("fe80::5")));
        second.setEnabled(false);
        second.setPaused(false);
        second.setOnline(false);
        second.setAssignedUser(8);
        second.setOperatingUser(8);
        return Arrays.asList(first, second);
    }

    private Map<Integer, String> users() {
        Map<Integer, String> users = new HashMap<>();
        users.put(7, "Alice");
        users.put(8, "Bob, \"B\"");
        return users;
    }

    private Map<Integer, String> profiles() {
        Map<Integer, String> profiles = new HashMap<>();
        profiles.put(7, "Profile <Kids>");
        profiles.put(8, "Default & Standard");
        return profiles;
    }

    @Test
    public void exportsCsvWithAllDevicesMultipleAddressesAndSpecialCharacters() throws IOException {
        byte[] bytes = DeviceExportService.export(devices(), DeviceExportService.Format.CSV, users(), profiles());
        String content = new String(bytes, StandardCharsets.UTF_8);
        try (CSVParser parser = CSVParser.parse(new StringReader(content), CSVFormat.DEFAULT)) {
            List<CSVRecord> records = parser.getRecords();
            assertEquals(3, records.size());
            assertEquals("Device name", records.get(0).get(1));
            assertEquals("Laptop \"Work\", Café; 100%", records.get(1).get(1));
            assertEquals("Laptop \"Work\", Café; 100%", records.get(1).get(2));
            assertEquals("Acme\tCorp & <Sons>", records.get(1).get(3));
            assertEquals("192.168.0.2\n192.168.0.3", records.get(1).get(5));
            assertEquals("2001:db8::1\n2001:db8::2", records.get(1).get(6));
            assertEquals("Alice", records.get(1).get(10));
            assertEquals("Profile <Kids>", records.get(1).get(11));
            assertEquals("Line1\nLine2 & <tag> =SUM(A1)", records.get(2).get(1));
            assertEquals("Vendor, Inc.", records.get(2).get(3));
            assertEquals("10.0.0.5", records.get(2).get(5));
            assertEquals("fe80::5", records.get(2).get(6));
            assertEquals("Bob, \"B\"", records.get(2).get(10));
            assertEquals("Default & Standard", records.get(2).get(11));
            assertEquals("disabled", records.get(2).get(7));
            assertEquals("WireGuard enabled", records.get(0).get(19));
            assertEquals("true", records.get(1).get(19));
            assertEquals("false", records.get(2).get(19));
        }
    }

    @Test
    public void exportsTsvWithTabDelimiterLosslessly() throws IOException {
        byte[] bytes = DeviceExportService.export(devices(), DeviceExportService.Format.TSV, users(), profiles());
        String content = new String(bytes, StandardCharsets.UTF_8);
        CSVFormat tsv = CSVFormat.Builder.create(CSVFormat.TDF).setDelimiter('\t').build();
        try (CSVParser parser = CSVParser.parse(new StringReader(content), tsv)) {
            List<CSVRecord> records = parser.getRecords();
            assertEquals(3, records.size());
            assertEquals("Acme\tCorp & <Sons>", records.get(1).get(3));
            assertEquals("Line1\nLine2 & <tag> =SUM(A1)", records.get(2).get(1));
            assertTrue(content.contains("\t"));
        }
    }

    @Test
    public void exportsValidXlsxWithEscapedContent() throws Exception {
        byte[] bytes = DeviceExportService.export(devices(), DeviceExportService.Format.XLSX, users(), profiles());
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                zip.transferTo(out);
                entries.put(entry.getName(), out.toByteArray());
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"));
        assertTrue(entries.containsKey("_rels/.rels"));
        assertTrue(entries.containsKey("xl/workbook.xml"));
        assertTrue(entries.containsKey("xl/_rels/workbook.xml.rels"));
        assertTrue(entries.containsKey("xl/styles.xml"));
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"));

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document workbook = factory.newDocumentBuilder().parse(new ByteArrayInputStream(entries.get("xl/workbook.xml")));
        assertEquals("Devices", workbook.getElementsByTagName("sheet").item(0).getAttributes().getNamedItem("name").getNodeValue());

        Document sheet = factory.newDocumentBuilder().parse(new ByteArrayInputStream(entries.get("xl/worksheets/sheet1.xml")));
        NodeList rows = sheet.getElementsByTagName("row");
        assertEquals(3, rows.getLength());
        List<String> firstRow = new ArrayList<>();
        NodeList cells = ((Element) rows.item(0)).getElementsByTagName("c");
        for (int i = 0; i < cells.getLength(); i++) {
            firstRow.add(((Element) cells.item(i)).getTextContent());
        }
        assertEquals("Device name", firstRow.get(1));
        assertEquals("User", firstRow.get(10));
        String sheetText = new String(entries.get("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8);
        assertTrue(sheetText.contains("Laptop &quot;Work&quot;, Café; 100%"));
        assertTrue(sheetText.contains("Acme&#9;Corp &amp; &lt;Sons&gt;"));
        assertTrue(sheetText.contains("Line1&#10;Line2 &amp; &lt;tag&gt; =SUM(A1)"));
        assertNotNull(sheet.getDocumentElement());
    }

    @Test
    public void formatsFromStringDefaultsToCsvAndRejectsUnknownFormats() {
        assertEquals(DeviceExportService.Format.CSV, DeviceExportService.Format.fromString(null));
        assertEquals(DeviceExportService.Format.CSV, DeviceExportService.Format.fromString(""));
        assertEquals(DeviceExportService.Format.CSV, DeviceExportService.Format.fromString("csv"));
        assertEquals(DeviceExportService.Format.TSV, DeviceExportService.Format.fromString("TSV"));
        assertEquals(DeviceExportService.Format.XLSX, DeviceExportService.Format.fromString("xlsx"));
        assertThrows(IllegalArgumentException.class, () -> DeviceExportService.Format.fromString("pdf"));
        assertEquals("devices.xlsx", "devices." + DeviceExportService.Format.XLSX.extension());
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                DeviceExportService.Format.XLSX.contentType());
    }
}
