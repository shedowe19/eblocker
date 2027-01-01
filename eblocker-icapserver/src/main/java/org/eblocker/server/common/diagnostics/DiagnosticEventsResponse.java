package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.recorder.DeviceEvent;
import org.eblocker.server.common.recorder.DeviceEventQueryResult;
import org.eblocker.server.common.recorder.DeviceEventStageAvailability;

import java.util.List;

/**
 * Ordered event page response for
 * {@code GET /api/adminconsole/diagnostic-tools/runs/{id}/events}.
 */
public class DiagnosticEventsResponse {

    private final String runId;
    private final AnalysisContext context;
    private final List<DeviceEvent> events;
    private final List<DeviceEventStageAvailability> availability;
    private final Long nextAfterSeq;
    private final boolean hasMore;
    private final int dropped;

    public DiagnosticEventsResponse(String runId, AnalysisContext context, DeviceEventQueryResult result) {
        this.runId = runId;
        this.context = context;
        this.events = result.getEvents();
        this.availability = result.getAvailability();
        this.nextAfterSeq = result.getNextAfterSeq();
        this.hasMore = result.isHasMore();
        this.dropped = result.getDropped();
    }

    public String getRunId() {
        return runId;
    }

    public AnalysisContext getContext() {
        return context;
    }

    public List<DeviceEvent> getEvents() {
        return events;
    }

    public List<DeviceEventStageAvailability> getAvailability() {
        return availability;
    }

    public Long getNextAfterSeq() {
        return nextAfterSeq;
    }

    public boolean isHasMore() {
        return hasMore;
    }

    public int getDropped() {
        return dropped;
    }
}
