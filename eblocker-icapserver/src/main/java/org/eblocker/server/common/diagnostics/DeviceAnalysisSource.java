package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eblocker.server.common.recorder.DeviceEventAvailability;
import org.eblocker.server.common.recorder.DeviceEventStage;

/**
 * Source descriptor of the DEVICE_ANALYSIS summary: either a measured stage
 * or an honest missing marker with a stable reason
 * ({@code not_instrumented}, {@code device_not_routed}, {@code no_data},
 * {@code dropped}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DeviceAnalysisSource {

    private DeviceEventStage stage;
    private String status;
    private String reason;
    private DeviceEventAvailability availability;
    private Integer count;

    public DeviceAnalysisSource() {
    }

    public DeviceAnalysisSource(DeviceEventStage stage, String status, String reason,
                                DeviceEventAvailability availability, Integer count) {
        this.stage = stage;
        this.status = status;
        this.reason = reason;
        this.availability = availability;
        this.count = count;
    }

    public DeviceEventStage getStage() {
        return stage;
    }

    public void setStage(DeviceEventStage stage) {
        this.stage = stage;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public DeviceEventAvailability getAvailability() {
        return availability;
    }

    public void setAvailability(DeviceEventAvailability availability) {
        this.availability = availability;
    }

    public Integer getCount() {
        return count;
    }

    public void setCount(Integer count) {
        this.count = count;
    }
}
