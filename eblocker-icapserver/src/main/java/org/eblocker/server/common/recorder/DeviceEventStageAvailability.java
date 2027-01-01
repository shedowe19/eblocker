package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Objects;

/**
 * Availability entry for an expected stage of a run. {@code count} is only
 * set for the explicit {@code dropped} marker.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class DeviceEventStageAvailability {

    private final DeviceEventStage stage;
    private final DeviceEventAvailability availability;
    private final Integer count;

    public DeviceEventStageAvailability(DeviceEventStage stage,
                                        DeviceEventAvailability availability) {
        this(stage, availability, null);
    }

    public DeviceEventStageAvailability(DeviceEventStage stage,
                                        DeviceEventAvailability availability,
                                        Integer count) {
        this.stage = stage;
        this.availability = availability;
        this.count = count;
    }

    public DeviceEventStage getStage() {
        return stage;
    }

    public DeviceEventAvailability getAvailability() {
        return availability;
    }

    public Integer getCount() {
        return count;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DeviceEventStageAvailability)) {
            return false;
        }
        DeviceEventStageAvailability that = (DeviceEventStageAvailability) o;
        return stage == that.stage && availability == that.availability && Objects.equals(count, that.count);
    }

    @Override
    public int hashCode() {
        return Objects.hash(stage, availability, count);
    }
}
