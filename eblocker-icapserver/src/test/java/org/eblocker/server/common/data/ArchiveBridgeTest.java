package org.eblocker.server.common.data;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.squid.*;
import org.eblocker.server.http.service.DeviceService;
import java.nio.file.*;
import java.util.*;
import java.time.*;
import java.util.zip.GZIPInputStream;
import java.util.concurrent.ScheduledExecutorService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

public class ArchiveBridgeTest {
    @Test
    public void backfillExpiredRecords(@TempDir Path home) throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        HistoryArchive archive = new HistoryArchive(home.resolve("archive"),mapper);
        DataSource store = mock(DataSource.class);
        List<String> ids = List.of("device:000000000001");
        FailedConnection old = new FailedConnection(ids,List.of("old.example"),List.of("old"),Instant.now().minus(Duration.ofDays(10)));
        FailedConnection recent = new FailedConnection(ids,List.of("recent.example"),List.of("recent"),Instant.now());
        when(store.get(FailedConnectionsEntity.class)).thenReturn(new FailedConnectionsEntity(List.of(old, recent)));
        when(store.save(any(FailedConnectionsEntity.class))).thenAnswer(call -> {
            try (var files=Files.walk(home.resolve("archive/https"))) {
                Path segment = files.filter(path -> path.toString().endsWith(".json.gz")).findFirst().orElseThrow();
                try (GZIPInputStream in = new GZIPInputStream(Files.newInputStream(segment))) {
                    var records = mapper.readTree(in);
                    assertEquals(1,records.size());
                    assertEquals("old.example",records.get(0).get("domains").get(0).asText());
                }
            }
            FailedConnectionsEntity active = call.getArgument(0);
            assertEquals(List.of(recent),active.getFailedConnections());
            return active;
        });
        SquidWarningService warnings = new SquidWarningService(7,"",300,900,10,Clock.systemUTC(),store,
            mock(DeviceService.class),mock(ScheduledExecutorService.class),mock(SquidCacheLogReader.class),
            mock(SquidConfigController.class),archive);
        assertEquals(List.of(recent),warnings.updatedFailedConnections());
        verify(store).save(any(FailedConnectionsEntity.class));
    }
}
