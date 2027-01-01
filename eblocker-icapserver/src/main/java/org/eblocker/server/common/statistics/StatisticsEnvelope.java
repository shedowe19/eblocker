package org.eblocker.server.common.statistics;

import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.analysis.AnalysisSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Shared response envelope for the developer statistics hub endpoints.
 * Every endpoint echoes the effective analysis context and the availability
 * of all contributing sources.
 */
public class StatisticsEnvelope {

    public static final String SOURCE_MEASURED = "measured";
    public static final String SOURCE_PARTIAL = "partial";
    public static final String SOURCE_MISSING = "missing";

    public AnalysisContext context;
    public List<AnalysisSource> sources = new ArrayList<>();
    public DeviceFilterInfo deviceFilter;
    public List<SinceBootItem> sinceBoot = new ArrayList<>();
    public List<Series> series = new ArrayList<>();

    public static class DeviceFilterInfo {
        public String requested;
        public boolean supported = true;
        public boolean applied = true;
        public boolean partial;
        public String reason;
        public String precision;
        public List<String> unfilteredFields;
    }

    public static class Comparison {
        public String status;
        public String reason;
        public Object compareValue;
        public Object delta;
        public Double deltaPercent;
        public String compareFrom;
        public String compareTo;

        public static Comparison none(String reason) {
            Comparison comparison = new Comparison();
            comparison.status = "unavailable";
            comparison.reason = reason;
            return comparison;
        }
    }

    public static class SinceBootItem {
        public String id;
        public Object value;
        public String unit;
        public String scope = AnalysisContext.SCOPE_SINCE_BOOT;
        public String reference;
        public String referenceKind;
        public String status;
        public String reason;
        public boolean snapshotOnly;
    }

    public static class Series {
        public String id;
        public String labelKey;
        public String resolver;
        public String nameServer;
        public String unit;
        public String scope = AnalysisContext.SCOPE_WINDOW;
        public String status;
        public String reason;
        public String captureStart;
        public Long resolutionSeconds;
        public boolean snapshotOnly;
        public List<Map<String, Object>> points = new ArrayList<>();
        public String compareStatus;
        public String compareReason;
        public List<Map<String, Object>> comparePoints = new ArrayList<>();
    }

    public static class LinkHint {
        public String target;
        public String view;
        public String labelKey;
        public String deviceId;

        public LinkHint() {
        }

        public LinkHint(String target, String view, String labelKey, String deviceId) {
            this.target = target;
            this.view = view;
            this.labelKey = labelKey;
            this.deviceId = deviceId;
        }
    }
}
