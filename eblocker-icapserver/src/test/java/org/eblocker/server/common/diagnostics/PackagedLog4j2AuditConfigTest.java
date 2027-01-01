package org.eblocker.server.common.diagnostics;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackagedLog4j2AuditConfigTest {

    private static Path projectRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (Path path = current; path != null; path = path.getParent()) {
            if (Files.isRegularFile(path.resolve("eblocker-icapserver/pom.xml"))
                    && Files.isDirectory(path.resolve(".github/workflows"))) {
                return path;
            }
        }
        throw new IllegalStateException("Cannot locate project root from " + current);
    }

    private static Document parse(String relativePath) throws Exception {
        Path file = projectRoot().resolve(relativePath);
        assertTrue(Files.isRegularFile(file), "missing packaged log config " + file);
        try (InputStream in = Files.newInputStream(file)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(in);
        }
    }

    @Test
    void packagedConfigRoutesAuditLoggerToAuditAppender() throws Exception {
        Document document = parse("eblocker-icapserver/src/main/package/conf/icapserver-log4j2.xml");

        Element auditAppender = null;
        NodeList appenders = document.getElementsByTagName("RollingFile");
        for (int i = 0; i < appenders.getLength(); i++) {
            Element element = (Element) appenders.item(i);
            if ("AUDIT".equals(element.getAttribute("name"))) {
                auditAppender = element;
            }
        }
        assertNotNull(auditAppender, "packaged log4j2 config must define the AUDIT appender");
        assertEquals("/var/log/eblocker/eblocker-audit.log", auditAppender.getAttribute("fileName"));

        Element auditLogger = null;
        NodeList loggers = document.getElementsByTagName("Logger");
        for (int i = 0; i < loggers.getLength(); i++) {
            Element element = (Element) loggers.item(i);
            if (DiagnosticRunAuditLog.LOGGER_NAME.equals(element.getAttribute("name"))) {
                auditLogger = element;
            }
        }
        assertNotNull(auditLogger, "packaged log4j2 config must define a Logger named AUDIT");
        assertEquals("info", auditLogger.getAttribute("level"));
        assertEquals("false", auditLogger.getAttribute("additivity"));

        NodeList refs = auditLogger.getElementsByTagName("AppenderRef");
        boolean auditRefFound = false;
        for (int i = 0; i < refs.getLength(); i++) {
            Element ref = (Element) refs.item(i);
            if ("AUDIT".equals(ref.getAttribute("ref"))) {
                auditRefFound = true;
            }
        }
        assertTrue(auditRefFound, "AUDIT logger must reference the AUDIT appender");

        Element filterLogger = null;
        for (int i = 0; i < loggers.getLength(); i++) {
            Element element = (Element) loggers.item(i);
            if ("FILTER_LOG".equals(element.getAttribute("name"))) {
                filterLogger = element;
            }
        }
        assertNotNull(filterLogger, "existing FILTER_LOG logger must remain configured");
        assertEquals("warn", filterLogger.getAttribute("level"));
        assertFalse(filterLogger.getAttribute("additivity").isEmpty());
    }
}
