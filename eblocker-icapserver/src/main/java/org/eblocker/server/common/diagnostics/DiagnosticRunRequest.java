package org.eblocker.server.common.diagnostics;

import java.util.Map;

public class DiagnosticRunRequest {

    private String tool;
    private String deviceId;
    private Map<String, Object> params;
    private DiagnosticRunOrigin origin;

    public DiagnosticRunRequest() {
    }

    public DiagnosticRunRequest(String tool, String deviceId, Map<String, Object> params, DiagnosticRunOrigin origin) {
        this.tool = tool;
        this.deviceId = deviceId;
        this.params = params;
        this.origin = origin;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String tool) {
        this.tool = tool;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public Map<String, Object> getParams() {
        return params;
    }

    public void setParams(Map<String, Object> params) {
        this.params = params;
    }

    public DiagnosticRunOrigin getOrigin() {
        return origin;
    }

    public void setOrigin(DiagnosticRunOrigin origin) {
        this.origin = origin;
    }
}
