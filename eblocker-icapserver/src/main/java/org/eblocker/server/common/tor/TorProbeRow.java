package org.eblocker.server.common.tor;

import java.util.ArrayList;
import java.util.List;

/**
 * One host-side path-probe row for a family (IPv4/IPv6), phase (path or
 * strict_abort) and method (tor_dns or direct_host). Outcomes are explicit:
 * {@code over_tor}, {@code direct}, {@code blocked}, {@code unsupported},
 * {@code failed}.
 */
public class TorProbeRow {

    public String phase;
    public String family;
    public String target;
    public String method;
    public String scope;
    public String outcome;
    public String at;
    public Long latencyMs;
    public Long durationMs;
    public Boolean directAnswer;
    public String reason;
    public String detailKey;
    public List<String> addresses = new ArrayList<>();

    public TorProbeRow() {
    }
}
