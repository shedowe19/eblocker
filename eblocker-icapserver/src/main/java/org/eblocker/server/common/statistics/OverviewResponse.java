package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class OverviewResponse extends StatisticsEnvelope {

    public List<KpiCard> kpis = new ArrayList<>();

    public static class KpiCard {
        public String id;
        public String labelKey;
        public Object value;
        public String unit;
        public String scope = "window";
        public String status;
        public String reason;
        public String captureStart;
        public boolean snapshotOnly;
        public StatisticsEnvelope.Comparison comparison;
        public StatisticsEnvelope.LinkHint link;
    }
}
