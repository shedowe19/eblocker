package org.eblocker.server.common.data.dns;

public class LocalDnsZoneRouterSuggestion {
    private boolean available;
    private String address;
    private int port = 53;
    private String error;

    public LocalDnsZoneRouterSuggestion() {
    }

    public LocalDnsZoneRouterSuggestion(boolean available, String address, int port, String error) {
        this.available = available;
        this.address = address;
        this.port = port;
        this.error = error;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }
}
