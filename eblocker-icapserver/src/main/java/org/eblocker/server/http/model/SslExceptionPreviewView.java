package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.eblocker.server.http.ssl.SslSuggestionDevice;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExceptionPreviewView {
    private String effect;
    private List<SslSuggestionDevice> affectedDevices = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
    private List<Object> conflicts = new ArrayList<>();
    private boolean blocked;
    private boolean requiresConfirmation;

    public String getEffect() { return effect; }
    public void setEffect(String effect) { this.effect = effect; }
    public List<SslSuggestionDevice> getAffectedDevices() { return affectedDevices == null ? new ArrayList<>() : affectedDevices; }
    public void setAffectedDevices(List<SslSuggestionDevice> affectedDevices) { this.affectedDevices = affectedDevices == null ? new ArrayList<>() : affectedDevices; }
    public List<String> getWarnings() { return warnings == null ? new ArrayList<>() : warnings; }
    public void setWarnings(List<String> warnings) { this.warnings = warnings == null ? new ArrayList<>() : warnings; }
    public List<Object> getConflicts() { return conflicts == null ? new ArrayList<>() : conflicts; }
    public void setConflicts(List<Object> conflicts) { this.conflicts = conflicts == null ? new ArrayList<>() : conflicts; }
    public boolean isBlocked() { return blocked; }
    public void setBlocked(boolean blocked) { this.blocked = blocked; }
    public boolean isRequiresConfirmation() { return requiresConfirmation; }
    public void setRequiresConfirmation(boolean requiresConfirmation) { this.requiresConfirmation = requiresConfirmation; }
}
