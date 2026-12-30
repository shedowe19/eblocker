package org.eblocker.server.common.data.dns;

import java.util.ArrayList;
import java.util.List;

public class LocalDnsZoneTestResult {
    private boolean success;
    private String zone;
    private String name;
    private String type;
    private String rcode;
    private int rcodeValue;
    private String status;
    private List<LocalDnsZoneAnswer> answers = new ArrayList<>();
    private long latencyMs;
    private String target;
    private String protocol;
    private String error;

    public LocalDnsZoneTestResult() {
    }

    public LocalDnsZoneTestResult(boolean success, String zone, String name, String type,
                                  String rcode, int rcodeValue, String status,
                                  List<LocalDnsZoneAnswer> answers, long latencyMs,
                                  String target, String protocol, String error) {
        this.success = success;
        this.zone = zone;
        this.name = name;
        this.type = type;
        this.rcode = rcode;
        this.rcodeValue = rcodeValue;
        this.status = status;
        this.answers = answers != null ? answers : new ArrayList<>();
        this.latencyMs = latencyMs;
        this.target = target;
        this.protocol = protocol;
        this.error = error;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getRcode() {
        return rcode;
    }

    public void setRcode(String rcode) {
        this.rcode = rcode;
    }

    public int getRcodeValue() {
        return rcodeValue;
    }

    public void setRcodeValue(int rcodeValue) {
        this.rcodeValue = rcodeValue;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public List<LocalDnsZoneAnswer> getAnswers() {
        return answers;
    }

    public void setAnswers(List<LocalDnsZoneAnswer> answers) {
        this.answers = answers;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public String getProtocol() {
        return protocol;
    }

    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }
}
