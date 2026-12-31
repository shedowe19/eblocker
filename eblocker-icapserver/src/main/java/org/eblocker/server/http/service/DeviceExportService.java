package org.eblocker.server.http.service;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.QuoteMode;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports the complete authorized device list as CSV, TSV or a minimal valid XLSX workbook.
 */
public final class DeviceExportService {

    public enum Format {
        CSV, TSV, XLSX;

        public static Format fromString(String value) {
            if (value == null || value.trim().isEmpty()) {
                return CSV;
            }
            switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "csv":
                    return CSV;
                case "tsv":
                    return TSV;
                case "xlsx":
                    return XLSX;
                default:
                    throw new IllegalArgumentException("Unsupported export format: " + value
                            + ". Supported formats: csv, tsv, xlsx");
            }
        }

        public String extension() {
            return name().toLowerCase();
        }

        public String contentType() {
            switch (this) {
                case TSV:
                    return "text/tab-separated-values; charset=UTF-8";
                case XLSX:
                    return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                case CSV:
                default:
                    return "text/csv; charset=UTF-8";
            }
        }
    }

    static final String[] HEADERS = {
            "ID",
            "Device name",
            "Hostname",
            "Manufacturer",
            "Hardware address (MAC)",
            "IPv4 addresses",
            "IPv6 addresses",
            "Activation",
            "Online status",
            "Last online",
            "User",
            "Profile",
            "Operating user",
            "Filter mode",
            "HTTPS enabled",
            "Mobile enabled",
            "IP anonymization",
            "Paused",
            "Domain recording",
            "WireGuard enabled"
    };

    private DeviceExportService() {
    }

    public static byte[] export(List<Device> devices, Format format,
                                Map<Integer, String> userNames,
                                Map<Integer, String> profileNamesByUser) throws IOException {
        List<String[]> rows = rows(devices, userNames, profileNamesByUser);
        if (format == Format.XLSX) {
            return toXlsx(rows);
        }
        return toDelimited(rows, format == Format.TSV ? '\t' : ',').getBytes(StandardCharsets.UTF_8);
    }

    public static List<String[]> rows(List<Device> devices,
                                      Map<Integer, String> userNames,
                                      Map<Integer, String> profileNamesByUser) {
        List<String[]> rows = new ArrayList<>();
        rows.add(HEADERS);
        if (devices == null) {
            return rows;
        }
        for (Device device : devices) {
            if (device == null) {
                continue;
            }
            List<String> ipv4 = new ArrayList<>();
            List<String> ipv6 = new ArrayList<>();
            for (IpAddress address : device.getIpAddresses()) {
                if (address == null) {
                    continue;
                }
                if (address.isIpv4()) {
                    ipv4.add(address.toString());
                } else {
                    ipv6.add(address.toString());
                }
            }
            String hostname = device.getNameSource() == Device.NameSource.DHCP && device.getName() != null
                    ? device.getName()
                    : "";
            String activation = !device.isEnabled() ? "disabled" : (device.isPaused() ? "paused" : "enabled");
            String user = lookup(userNames, device.getAssignedUser());
            String profile = lookup(profileNamesByUser, device.getAssignedUser());
            String operatingUser = lookup(userNames, device.getOperatingUser());
            rows.add(new String[]{
                    nullToEmpty(device.getId()),
                    nullToEmpty(device.getName()),
                    nullToEmpty(hostname),
                    nullToEmpty(device.getVendor()),
                    nullToEmpty(device.getHardwareAddress()),
                    String.join("\n", ipv4),
                    String.join("\n", ipv6),
                    activation,
                    device.isOnline() ? "online" : "offline",
                    device.getLastSeen() != null ? device.getLastSeen().toString() : "",
                    user,
                    profile,
                    operatingUser,
                    device.getFilterMode() != null ? device.getFilterMode().name() : "",
                    Boolean.toString(device.isSslEnabled()),
                    Boolean.toString(device.isEblockerMobileEnabled()),
                    device.isUseAnonymizationService()
                            ? (device.isRoutedThroughTor() ? "tor" : "vpn")
                            : "off",
                    Boolean.toString(device.isPaused()),
                    Boolean.toString(device.isDomainRecordingEnabled()),
                    Boolean.toString(device.isWireGuardEnabled())
            });
        }
        return rows;
    }

    private static String lookup(Map<Integer, String> values, int id) {
        if (values == null) {
            return "";
        }
        String value = values.get(id);
        return value != null ? value : "";
    }

    private static String nullToEmpty(String value) {
        return value != null ? value : "";
    }

    public static String toDelimited(List<String[]> rows, char delimiter) throws IOException {
        StringWriter writer = new StringWriter();
        CSVFormat format = CSVFormat.Builder.create(CSVFormat.EXCEL)
                .setDelimiter(delimiter)
                .setQuoteMode(QuoteMode.MINIMAL)
                .setRecordSeparator("\r\n")
                .build();
        try (CSVPrinter printer = new CSVPrinter(writer, format)) {
            for (String[] row : rows) {
                printer.printRecord((Object[]) row);
            }
        }
        return writer.toString();
    }

    public static byte[] toXlsx(List<String[]> rows) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            addEntry(zip, "[Content_Types].xml", contentTypesXml());
            addEntry(zip, "_rels/.rels", rootRelsXml());
            addEntry(zip, "xl/workbook.xml", workbookXml());
            addEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml());
            addEntry(zip, "xl/styles.xml", stylesXml());
            addEntry(zip, "xl/worksheets/sheet1.xml", worksheetXml(rows));
        }
        return out.toByteArray();
    }

    private static void addEntry(ZipOutputStream zip, String name, String content) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String contentTypesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                + "</Types>";
    }

    private static String rootRelsXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "</Relationships>";
    }

    private static String workbookXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"Devices\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                + "</workbook>";
    }

    private static String workbookRelsXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "</Relationships>";
    }

    private static String stylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<fonts count=\"2\">"
                + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                + "</fonts>"
                + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"2\">"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
                + "</cellXfs>"
                + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
                + "</styleSheet>";
    }

    private static String worksheetXml(List<String[]> rows) {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        xml.append("<cols><col min=\"1\" max=\"1\" width=\"38\" customWidth=\"1\"/>");
        xml.append("<col min=\"2\" max=\"13\" width=\"24\" customWidth=\"1\"/>");
        xml.append("<col min=\"14\" max=\"19\" width=\"18\" customWidth=\"1\"/></cols>");
        xml.append("<sheetData>");
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            String[] row = rows.get(rowIndex);
            int rowNumber = rowIndex + 1;
            xml.append("<row r=\"").append(rowNumber).append("\">");
            for (int column = 0; column < row.length; column++) {
                String reference = columnName(column) + rowNumber;
                String style = rowIndex == 0 ? " s=\"1\"" : "";
                xml.append("<c r=\"").append(reference).append("\" t=\"inlineStr\"").append(style).append("><is><t xml:space=\"preserve\">")
                        .append(escapeXml(row[column]))
                        .append("</t></is></c>");
            }
            xml.append("</row>");
        }
        xml.append("</sheetData></worksheet>");
        return xml.toString();
    }

    private static String columnName(int index) {
        StringBuilder name = new StringBuilder();
        int value = index;
        do {
            name.insert(0, (char) ('A' + (value % 26)));
            value = value / 26 - 1;
        } while (value >= 0);
        return name.toString();
    }

    static String escapeXml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&':
                    result.append("&amp;");
                    break;
                case '<':
                    result.append("&lt;");
                    break;
                case '>':
                    result.append("&gt;");
                    break;
                case '"':
                    result.append("&quot;");
                    break;
                case '\'':
                    result.append("&apos;");
                    break;
                case '\r':
                    result.append("&#13;");
                    break;
                case '\t':
                    result.append("&#9;");
                    break;
                case '\n':
                    result.append("&#10;");
                    break;
                default:
                    if (c >= 0x20 || c == '\n' || c == '\r' || c == '\t') {
                        result.append(c);
                    }
                    break;
            }
        }
        return result.toString();
    }
}
