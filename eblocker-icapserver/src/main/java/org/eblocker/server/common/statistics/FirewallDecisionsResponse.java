package org.eblocker.server.common.statistics;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.eblocker.server.common.analysis.AnalysisSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only response for the #97 filter decision breakdown (statistics and
 * device endpoints). Contains only metadata: normalized targets, layers,
 * decisions, rule/list references, verification state and jump descriptors.
 * No raw rule/list entities, internal paths, IPs or URLs are returned.
 */
public class FirewallDecisionsResponse {

    public DecisionContext context = new DecisionContext();
    public Coverage coverage = new Coverage();
    public Summary summary = new Summary();
    public List<Item> items = new ArrayList<>();
    public Page page = new Page();

    public static class DecisionContext {
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        public Instant from;
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        public Instant to;
        public String timezone;
        public String deviceId;
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        public Instant retentionStart;
    }

    public static class Coverage {
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        public Instant decisionStart;
        public Boolean recordingEnabled;
        public boolean truncated;
        public long dropped;
        public List<AnalysisSource> sources = new ArrayList<>();
        public List<LayerCoverage> layers = new ArrayList<>();
    }

    public static class LayerCoverage {
        public String layer;
        public String status;
        public String reason;
        public long events;
    }

    public static class Summary {
        public long attempts;
        public long allowed;
        public long blocked;
        public long targets;
        public long partialTargets;
        public long stageMixTargets;
        public boolean scanTruncated;
    }

    public static class Item {
        public String id;
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        public Instant ts;
        public DeviceRef device = new DeviceRef();
        public String target;
        public String layer;
        public String source;
        public String decision;
        public String kind;
        public RuleRef rule = new RuleRef();
        public String ruleState;
        public String targetClass;
        public List<String> partialReasons = new ArrayList<>();
        public boolean stageMix;
        public Jump jump = new Jump();
    }

    public static class DeviceRef {
        public String id;
        public String name;
    }

    public static class RuleRef {
        public String type;
        public String ruleId;
        public Integer listId;
        public String listName;
        public String ruleDefinition;
        public Integer profileId;
        public String scope;
    }

    public static class Jump {
        public String kind = "none";
        public String deviceId;
        public Integer listId;
        public String ruleId;
        public String highlight;
        public String runId;
    }

    public static class Page {
        public int limit;
        public boolean hasMore;
        public String nextCursor;
        public long scanned;
    }
}
