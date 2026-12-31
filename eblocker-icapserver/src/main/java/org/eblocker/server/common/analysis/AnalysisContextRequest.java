package org.eblocker.server.common.analysis;

import java.util.Map;

/**
 * Raw analysis context parameters before defaults and clamping are applied.
 */
public class AnalysisContextRequest {

    private String from;
    private String to;
    private String preset;
    private String compare;
    private String unit;
    private String deviceId;

    public AnalysisContextRequest() {
    }

    public static AnalysisContextRequest fromQuery(Map<String, String> query) {
        AnalysisContextRequest request = new AnalysisContextRequest();
        if (query != null) {
            request.setFrom(query.get("from"));
            request.setTo(query.get("to"));
            request.setPreset(query.get("preset"));
            request.setCompare(query.get("compare"));
            request.setUnit(query.get("unit"));
            request.setDeviceId(query.get("deviceId"));
        }
        return request;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    public String getCompare() {
        return compare;
    }

    public void setCompare(String compare) {
        this.compare = compare;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }
}
