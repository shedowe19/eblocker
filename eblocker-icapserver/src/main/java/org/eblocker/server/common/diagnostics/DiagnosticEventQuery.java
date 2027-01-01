package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.recorder.DeviceEventStage;

/**
 * Validated query parameters for the run events endpoint.
 */
public final class DiagnosticEventQuery {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 500;

    private final long afterSeq;
    private final DeviceEventStage stage;
    private final String domain;
    private final int limit;

    public DiagnosticEventQuery(long afterSeq, DeviceEventStage stage, String domain, int limit) {
        this.afterSeq = afterSeq;
        this.stage = stage;
        this.domain = domain;
        this.limit = limit > 0 ? Math.min(limit, MAX_LIMIT) : DEFAULT_LIMIT;
    }

    public long getAfterSeq() {
        return afterSeq;
    }

    public DeviceEventStage getStage() {
        return stage;
    }

    public String getDomain() {
        return domain;
    }

    public int getLimit() {
        return limit;
    }
}
