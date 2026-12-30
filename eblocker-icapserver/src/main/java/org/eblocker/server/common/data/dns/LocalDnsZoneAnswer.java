package org.eblocker.server.common.data.dns;

public class LocalDnsZoneAnswer {
    private String name;
    private String type;
    private long ttl;
    private String data;

    public LocalDnsZoneAnswer() {
    }

    public LocalDnsZoneAnswer(String name, String type, long ttl, String data) {
        this.name = name;
        this.type = type;
        this.ttl = ttl;
        this.data = data;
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

    public long getTtl() {
        return ttl;
    }

    public void setTtl(long ttl) {
        this.ttl = ttl;
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }
}
