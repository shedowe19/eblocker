package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class HttpsResponse extends StatisticsEnvelope {

    public RecordingState recording = new RecordingState();
    public List<FailureEntry> failures = new ArrayList<>();
    public List<CategoryCount> categories = new ArrayList<>();
    public List<AppEntry> apps = new ArrayList<>();
    public long totalFailures;
    public boolean failuresTruncated;
    public long windowErrorCount;
    public long untimedConnections;
    public String captureStart;
    public StatisticsEnvelope.Comparison comparison;
    public List<StatisticsEnvelope.LinkHint> links = new ArrayList<>();
    public List<SnapshotField> snapshotOnlyFields = new ArrayList<>();

    public static class RecordingState {
        public Boolean enabled;
        public String status;
        public String reason;
        public boolean snapshotOnly;
    }

    public static class FailureEntry {
        public String domain;
        public List<String> domains = new ArrayList<>();
        public List<String> deviceIds = new ArrayList<>();
        public List<String> categories = new ArrayList<>();
        public long occurrences;
        public String firstOccurrence;
        public String lastOccurrence;
        public long totalKnown;
        public boolean truncated;
        public String status;
        public String reason;
    }

    public static class CategoryCount {
        public String id;
        public long count;
    }

    public static class AppEntry {
        public Integer id;
        public String name;
        public List<String> domains = new ArrayList<>();
        public List<String> categories = new ArrayList<>();
        public long occurrences;
        public String status;
        public String reason;
    }

    public static class SnapshotField {
        public String id;
        public String reason;
    }
}
