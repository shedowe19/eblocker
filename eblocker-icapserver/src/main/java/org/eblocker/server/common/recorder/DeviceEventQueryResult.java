package org.eblocker.server.common.recorder;

import java.util.List;

/**
 * Result of an ordered, filtered event page query.
 */
public final class DeviceEventQueryResult {

    private final List<DeviceEvent> events;
    private final List<DeviceEventStageAvailability> availability;
    private final Long nextAfterSeq;
    private final boolean hasMore;
    private final int dropped;

    public DeviceEventQueryResult(List<DeviceEvent> events,
                                  List<DeviceEventStageAvailability> availability,
                                  Long nextAfterSeq,
                                  boolean hasMore,
                                  int dropped) {
        this.events = events;
        this.availability = availability;
        this.nextAfterSeq = nextAfterSeq;
        this.hasMore = hasMore;
        this.dropped = dropped;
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
