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

    // Additive P4 (#99) DEVICE_ANALYSIS start-confirmation / exception metadata.
    private List<Long> allowedDurationsSeconds = new ArrayList<>();
    private Long preRollSeconds;
    private Integer preRollMaxEvents;
    private Boolean preRollSupported;
    private String preRollReason;
    private String privacyNoteKey;
    private String notRecordedNoteKey;
    private String visibilityNoteKey;
    private String retentionNoteKey;
    private Boolean exceptionSupported;
    private Long exceptionDefaultDurationSeconds;
    private Long exceptionMaxDurationSeconds;
    private List<Long> exceptionDurationsSeconds = new ArrayList<>();
    private List<String> exceptionLayers = new ArrayList<>();
    private List<String> exceptionDeferredLayers = new ArrayList<>();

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

    public List<Long> getAllowedDurationsSeconds() {
        return Collections.unmodifiableList(allowedDurationsSeconds);
    }

    public void setAllowedDurationsSeconds(List<Long> allowedDurationsSeconds) {
        this.allowedDurationsSeconds = allowedDurationsSeconds == null
                ? new ArrayList<>() : new ArrayList<>(allowedDurationsSeconds);
    }

    public Long getPreRollSeconds() {
        return preRollSeconds;
    }

    public void setPreRollSeconds(Long preRollSeconds) {
        this.preRollSeconds = preRollSeconds;
    }

    public Integer getPreRollMaxEvents() {
        return preRollMaxEvents;
    }

    public void setPreRollMaxEvents(Integer preRollMaxEvents) {
        this.preRollMaxEvents = preRollMaxEvents;
    }

    public Boolean getPreRollSupported() {
        return preRollSupported;
    }

    public void setPreRollSupported(Boolean preRollSupported) {
        this.preRollSupported = preRollSupported;
    }

    public String getPreRollReason() {
        return preRollReason;
    }

    public void setPreRollReason(String preRollReason) {
        this.preRollReason = preRollReason;
    }

    public String getPrivacyNoteKey() {
        return privacyNoteKey;
    }

    public void setPrivacyNoteKey(String privacyNoteKey) {
        this.privacyNoteKey = privacyNoteKey;
    }

    public String getNotRecordedNoteKey() {
        return notRecordedNoteKey;
    }

    public void setNotRecordedNoteKey(String notRecordedNoteKey) {
        this.notRecordedNoteKey = notRecordedNoteKey;
    }

    public String getVisibilityNoteKey() {
        return visibilityNoteKey;
    }

    public void setVisibilityNoteKey(String visibilityNoteKey) {
        this.visibilityNoteKey = visibilityNoteKey;
    }

    public String getRetentionNoteKey() {
        return retentionNoteKey;
    }

    public void setRetentionNoteKey(String retentionNoteKey) {
        this.retentionNoteKey = retentionNoteKey;
    }

    public Boolean getExceptionSupported() {
        return exceptionSupported;
    }

    public void setExceptionSupported(Boolean exceptionSupported) {
        this.exceptionSupported = exceptionSupported;
    }

    public Long getExceptionDefaultDurationSeconds() {
        return exceptionDefaultDurationSeconds;
    }

    public void setExceptionDefaultDurationSeconds(Long exceptionDefaultDurationSeconds) {
        this.exceptionDefaultDurationSeconds = exceptionDefaultDurationSeconds;
    }

    public Long getExceptionMaxDurationSeconds() {
        return exceptionMaxDurationSeconds;
    }

    public void setExceptionMaxDurationSeconds(Long exceptionMaxDurationSeconds) {
        this.exceptionMaxDurationSeconds = exceptionMaxDurationSeconds;
    }

    public List<Long> getExceptionDurationsSeconds() {
        return Collections.unmodifiableList(exceptionDurationsSeconds);
    }

    public void setExceptionDurationsSeconds(List<Long> exceptionDurationsSeconds) {
        this.exceptionDurationsSeconds = exceptionDurationsSeconds == null
                ? new ArrayList<>() : new ArrayList<>(exceptionDurationsSeconds);
    }

    public List<String> getExceptionLayers() {
        return Collections.unmodifiableList(exceptionLayers);
    }

    public void setExceptionLayers(List<String> exceptionLayers) {
        this.exceptionLayers = exceptionLayers == null ? new ArrayList<>() : new ArrayList<>(exceptionLayers);
    }

    public List<String> getExceptionDeferredLayers() {
        return Collections.unmodifiableList(exceptionDeferredLayers);
    }

    public void setExceptionDeferredLayers(List<String> exceptionDeferredLayers) {
        this.exceptionDeferredLayers = exceptionDeferredLayers == null
                ? new ArrayList<>() : new ArrayList<>(exceptionDeferredLayers);
    }
}
