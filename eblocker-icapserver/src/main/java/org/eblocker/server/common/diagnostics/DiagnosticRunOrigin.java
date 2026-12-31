package org.eblocker.server.common.diagnostics;

public class DiagnosticRunOrigin {

    private String view;
    private String url;

    public DiagnosticRunOrigin() {
    }

    public DiagnosticRunOrigin(String view, String url) {
        this.view = view;
        this.url = url;
    }

    public String getView() {
        return view;
    }

    public void setView(String view) {
        this.view = view;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }
}
