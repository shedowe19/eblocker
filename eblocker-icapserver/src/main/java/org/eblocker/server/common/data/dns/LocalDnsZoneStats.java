package org.eblocker.server.common.data.dns;

public class LocalDnsZoneStats {
    private String zone;
    private long hits;
    private long errors;
    private long latencyCount;
    private long latencyMsSum;
    private double latencyMsAvg;
    private String lastError;
    private long lastErrorUnix;

    public LocalDnsZoneStats() {
    }

    public LocalDnsZoneStats(String zone, long hits, long errors, long latencyCount,
                             long latencyMsSum, double latencyMsAvg, String lastError, long lastErrorUnix) {
        this.zone = zone;
        this.hits = hits;
        this.errors = errors;
        this.latencyCount = latencyCount;
        this.latencyMsSum = latencyMsSum;
        this.latencyMsAvg = latencyMsAvg;
        this.lastError = lastError;
        this.lastErrorUnix = lastErrorUnix;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public long getHits() {
        return hits;
    }

    public void setHits(long hits) {
        this.hits = hits;
    }

    public long getErrors() {
        return errors;
    }

    public void setErrors(long errors) {
        this.errors = errors;
    }

    public long getLatencyCount() {
        return latencyCount;
    }

    public void setLatencyCount(long latencyCount) {
        this.latencyCount = latencyCount;
    }

    public long getLatencyMsSum() {
        return latencyMsSum;
    }

    public void setLatencyMsSum(long latencyMsSum) {
        this.latencyMsSum = latencyMsSum;
    }

    public double getLatencyMsAvg() {
        return latencyMsAvg;
    }

    public void setLatencyMsAvg(double latencyMsAvg) {
        this.latencyMsAvg = latencyMsAvg;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public long getLastErrorUnix() {
        return lastErrorUnix;
    }

    public void setLastErrorUnix(long lastErrorUnix) {
        this.lastErrorUnix = lastErrorUnix;
    }
}
