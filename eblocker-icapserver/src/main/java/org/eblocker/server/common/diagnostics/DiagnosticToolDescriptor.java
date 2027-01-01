package org.eblocker.server.common.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DiagnosticToolDescriptor {

    private String id;
    private String nameKey;
    private String descriptionKey;
    private boolean deviceRequired;
    private List<String> contextFields = new ArrayList<>();
    private DiagnosticToolGating gating = DiagnosticToolGating.EVERYONE;
    private long maxDurationSeconds;
    private long defaultDurationSeconds;
    private String resultType;
    private boolean cancelSupported;
    private boolean endSupported = true;
    private boolean abortSupported;
    private String availability = DiagnosticToolRegistry.AVAILABILITY_AVAILABLE;
    private String availabilityReason;
    private boolean runsUntilDisabled;
    private List<String> paramFields = new ArrayList<>();

    public DiagnosticToolDescriptor() {
    }

    public DiagnosticToolDescriptor(String id, String nameKey, String descriptionKey,
                                    boolean deviceRequired, List<String> contextFields,
                                    DiagnosticToolGating gating, long maxDurationSeconds,
                                    String resultType, boolean cancelSupported) {
        this.id = id;
        this.nameKey = nameKey;
        this.descriptionKey = descriptionKey;
        this.deviceRequired = deviceRequired;
        this.contextFields = contextFields == null
                ? new ArrayList<>()
                : new ArrayList<>(contextFields);
        this.gating = gating;
        this.maxDurationSeconds = maxDurationSeconds;
        this.defaultDurationSeconds = maxDurationSeconds;
        this.resultType = resultType;
        this.cancelSupported = cancelSupported;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getNameKey() {
        return nameKey;
    }

    public void setNameKey(String nameKey) {
        this.nameKey = nameKey;
    }

    public String getDescriptionKey() {
        return descriptionKey;
    }

    public void setDescriptionKey(String descriptionKey) {
        this.descriptionKey = descriptionKey;
    }

    public boolean isDeviceRequired() {
        return deviceRequired;
    }

    public void setDeviceRequired(boolean deviceRequired) {
        this.deviceRequired = deviceRequired;
    }

    public List<String> getContextFields() {
        return Collections.unmodifiableList(contextFields);
    }

    public void setContextFields(List<String> contextFields) {
        this.contextFields = contextFields == null ? new ArrayList<>() : new ArrayList<>(contextFields);
    }

    public DiagnosticToolGating getGating() {
        return gating;
    }

    public void setGating(DiagnosticToolGating gating) {
        this.gating = gating;
    }

    public long getMaxDurationSeconds() {
        return maxDurationSeconds;
    }

    public void setMaxDurationSeconds(long maxDurationSeconds) {
        this.maxDurationSeconds = maxDurationSeconds;
        if (defaultDurationSeconds <= 0 || defaultDurationSeconds > maxDurationSeconds) {
            defaultDurationSeconds = maxDurationSeconds;
        }
    }

    public long getDefaultDurationSeconds() {
        return defaultDurationSeconds > 0 ? defaultDurationSeconds : maxDurationSeconds;
    }

    public void setDefaultDurationSeconds(long defaultDurationSeconds) {
        this.defaultDurationSeconds = defaultDurationSeconds;
    }

    public String getResultType() {
        return resultType;
    }

    public void setResultType(String resultType) {
        this.resultType = resultType;
    }

    public boolean isCancelSupported() {
        return cancelSupported;
    }

    public void setCancelSupported(boolean cancelSupported) {
        this.cancelSupported = cancelSupported;
    }

    public boolean isEndSupported() {
        return endSupported;
    }

    public void setEndSupported(boolean endSupported) {
        this.endSupported = endSupported;
    }

    public boolean isAbortSupported() {
        return abortSupported;
    }

    public void setAbortSupported(boolean abortSupported) {
        this.abortSupported = abortSupported;
    }

    public String getAvailability() {
        return availability;
    }

    public void setAvailability(String availability) {
        this.availability = availability;
    }

    public String getAvailabilityReason() {
        return availabilityReason;
    }

    public void setAvailabilityReason(String availabilityReason) {
        this.availabilityReason = availabilityReason;
    }

    public boolean isRunsUntilDisabled() {
        return runsUntilDisabled;
    }

    public void setRunsUntilDisabled(boolean runsUntilDisabled) {
        this.runsUntilDisabled = runsUntilDisabled;
    }

    public List<String> getParamFields() {
        return Collections.unmodifiableList(paramFields);
    }

    public void setParamFields(List<String> paramFields) {
        this.paramFields = paramFields == null ? new ArrayList<>() : new ArrayList<>(paramFields);
    }
}
