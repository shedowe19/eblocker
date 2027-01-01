package org.eblocker.server.common.analysis;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.Map;

/**
 * Analysis context request contract shared by URL query parameters and JSON
 * bodies: {@code {range:{from,to,preset}, compare, unit, deviceId, marker?}}.
 * Flat accessors are kept for the existing query-parameter callers.
 */
public class AnalysisContextRequest {

    private AnalysisRange range = new AnalysisRange();
    private String compare;
    private String unit;
    private String deviceId;
    private AnalysisMarker marker;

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
            String markerAt = query.get("markerAt");
            String markerLabel = query.get("markerLabel");
            if (notBlank(markerAt) || notBlank(markerLabel)) {
                request.setMarker(new AnalysisMarker(markerAt, markerLabel));
            }
        }
        return request;
    }

    public AnalysisRange getRange() {
        return range;
    }

    public void setRange(AnalysisRange range) {
        this.range = range != null ? range : new AnalysisRange();
    }

    @JsonIgnore
    public String getFrom() {
        return range != null ? range.getFrom() : null;
    }

    @JsonIgnore
    public void setFrom(String from) {
        ensureRange().setFrom(from);
    }

    @JsonIgnore
    public String getTo() {
        return range != null ? range.getTo() : null;
    }

    @JsonIgnore
    public void setTo(String to) {
        ensureRange().setTo(to);
    }

    @JsonIgnore
    public String getPreset() {
        return range != null ? range.getPreset() : null;
    }

    @JsonIgnore
    public void setPreset(String preset) {
        ensureRange().setPreset(preset);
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

    public AnalysisMarker getMarker() {
        return marker;
    }

    public void setMarker(AnalysisMarker marker) {
        this.marker = marker;
    }

    private AnalysisRange ensureRange() {
        if (range == null) {
            range = new AnalysisRange();
        }
        return range;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
