package org.eblocker.server.common.tor;

import java.util.ArrayList;
import java.util.List;

/**
 * Executed TOR_PROBE result before conversion to the DiagnosticRun result map.
 */
public class TorProbeExecution {

    public String mode;
    public String deviceId;
    public String startedAt;
    public String finishedAt;
    public long durationMs;
    public boolean aborted;
    public String abortReason;
    public boolean timedOut;
    public boolean abortSupported = true;
    public List<TorProbeRow> rows = new ArrayList<>();
    public TorStatusResponse.Latency latency = new TorStatusResponse.Latency();
    public StrictAbortOutcome strictAbort;
    public TorStatusResponse.StrictMode strictMode = new TorStatusResponse.StrictMode();
    public List<String> notes = new ArrayList<>();
    public TorStatusResponse.Capabilities capabilities = new TorStatusResponse.Capabilities();
    public String torEventDecision;
    public Boolean deviceUsesTor;
    public String deviceState;
    public Long torEventLatencyMs;
    public String error;

    public static class StrictAbortOutcome {
        public boolean executed;
        public boolean interrupted;
        public boolean restored;
        public boolean restoreVerified;
        public String previousDisableNetwork;
        public String interruptMethod;
        public String interruptScope;
        public Boolean ipv4NoDirectAnswer;
        public Boolean ipv6NoDirectAnswer;
        public Boolean directAnswerDetected;
        public Boolean hostDirectEgressDetected;
        public boolean strictModeEnforced;
        public String strictState;
        public Boolean strictRestoreVerified;
        public Boolean ipv6Unsupported;
        public boolean deviceBoundLeakProbe;
        public boolean passed;
        public String result;
        public String reason;
        public String restoreError;
        public Boolean timedOut;
        public Boolean aborted;
        public String abortReason;
        public List<TorProbeRow> rows = new ArrayList<>();
    }
}
