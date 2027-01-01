package org.eblocker.server.common.tor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorGeoIpDatabaseTest {

    @TempDir
    Path tempDir;

    @Test
    void looksUpIpv4AndIpv6FromLocalFilesOnly() throws Exception {
        Path v4 = tempDir.resolve("geoip");
        Files.writeString(v4, """
                # comment
                16777216,16777471,AU
                28445184,28445439,DE
                3405803776,3405804031,US
                """);
        Path v6 = tempDir.resolve("geoip6");
        Files.writeString(v6, """
                # comment
                2000:b70:25::,2000:b70:25:ffff:ffff:ffff:ffff:ffff,??
                2001:4:112::,2001:4:112:ffff:ffff:ffff:ffff:ffff,US
                2a02:8100::,2a02:8100:ffff:ffff:ffff:ffff:ffff:ffff,DE
                """);
        TorGeoIpDatabase db = new TorGeoIpDatabase(v4, v6);
        assertTrue(db.isV4Available());
        assertTrue(db.isV6Available());

        assertEquals("AU", db.lookup("1.0.0.1").orElseThrow());
        assertEquals("DE", db.lookup("1.178.10.1").orElseThrow());
        assertEquals("US", db.lookupV4("203.0.113.10").orElseThrow());
        assertTrue(db.lookup("8.8.8.8").isEmpty());
        assertTrue(db.lookupV4("not-an-ip").isEmpty());

        assertEquals("US", db.lookup("2001:4:112::1").orElseThrow());
        assertEquals("DE", db.lookup("2a02:8100:1:2:3:4:5:6").orElseThrow());
        assertTrue(db.lookup("2000:b70:25::1").isEmpty(), "?? country must be unknown");
        assertEquals("DE", db.lookupV6("2a02:8100::").orElseThrow());
        assertTrue(db.lookupV6("2001:db8::1").isEmpty());
        assertTrue(db.lookup(null).isEmpty());
        assertTrue(db.lookup("2001:db8::zz").isEmpty());
    }

    @Test
    void missingOrMalformedFilesAreReportedUnavailableWithoutException() throws Exception {
        Path missing = tempDir.resolve("missing");
        TorGeoIpDatabase db = new TorGeoIpDatabase(missing, missing);
        assertFalse(db.isV4Available());
        assertFalse(db.isV6Available());
        assertTrue(db.lookup("203.0.113.10").isEmpty());
        assertTrue(db.lookupV4("203.0.113.10").isEmpty());

        Path bad = tempDir.resolve("bad");
        Files.writeString(bad, "garbage\n1,2\n1.0.0.0,1.0.0.255,de\nnot-ip,1.0.0.5,DE\n");
        TorGeoIpDatabase malformed = new TorGeoIpDatabase(bad, bad);
        assertEquals("DE", malformed.lookup("1.0.0.200").orElseThrow());
        assertTrue(malformed.lookup("10.0.0.1").isEmpty());
    }

    @Test
    void parsesCompressedIpv6Literals() {
        assertEquals(16, TorGeoIpDatabase.parseIpv6("::1").length);
        assertEquals(16, TorGeoIpDatabase.parseIpv6("2001:db8::").length);
        assertEquals(16, TorGeoIpDatabase.parseIpv6("::ffff:192.0.2.1").length);
        assertEquals(null, TorGeoIpDatabase.parseIpv6("1:2:3:4:5:6:7:8:9"));
        assertEquals(null, TorGeoIpDatabase.parseIpv6("2001::db8::1"));
    }
}
