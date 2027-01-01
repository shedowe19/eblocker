/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.data;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.server.common.update.AutomaticUpdaterConfiguration;

import java.util.List;

public class UpdatingStatus {
    private boolean updating = false;
    private boolean downloading = false;
    private boolean checking = false;
    private boolean recovering = false;
    private boolean updatesAvailable = false;
    private boolean automaticUpdatesActivated = false;
    private boolean automaticUpdatesAllowed = false;
    private boolean disabled = false;
    private boolean lastUpdateAttemptFailed = false;
    private String lastAutomaticUpdate = "";
    private String nextAutomaticUpdate = "";
    private String projectVersion;
    private String listsPacketVersion;
    private List<String> updateProgress;
    private List<String> updateablePackages;

    @SuppressWarnings("unused")
    private int beginHour;
    @SuppressWarnings("unused")
    private int beginMin;
    @SuppressWarnings("unused")
    private int endHour;
    @SuppressWarnings("unused")
    private int endMin;
    private boolean quietUpdateEnabled = AutomaticUpdaterConfiguration.DEFAULT_QUIET_UPDATE_ENABLED;
    private int quietUpdateMaxWait = AutomaticUpdaterConfiguration.DEFAULT_QUIET_UPDATE_MAX_WAIT;
    private int quietUpdateWindow = AutomaticUpdaterConfiguration.DEFAULT_QUIET_UPDATE_WINDOW;
    private int quietUpdateInterval = AutomaticUpdaterConfiguration.DEFAULT_QUIET_UPDATE_INTERVAL;
    private int quietUpdateThresholdKib = AutomaticUpdaterConfiguration.DEFAULT_QUIET_UPDATE_THRESHOLD_KIB;
    private boolean rebootPending = false;
    private String rebootScheduledAt = "";
    private String rebootReason = "";
    private String drainState = "idle";

    @JsonProperty
    public boolean isUpdating() {
        return updating;
    }

    @JsonProperty
    public boolean isDownloading() {
        return downloading;
    }

    @JsonProperty
    public boolean isChecking() {
        return checking;
    }

    @JsonProperty
    public boolean isRecovering() {
        return recovering;
    }

    @JsonProperty
    public boolean isDisabled() {
        return disabled;
    }

    public boolean isIdling() {
        return !checking && !downloading && !updating;
    }

    @JsonProperty
    public List<String> getUpdateProgress() {
        return updateProgress;
    }

    @JsonProperty
    public String getLastAutomaticUpdate() {
        return lastAutomaticUpdate;
    }

    @JsonProperty
    public String getNextAutomaticUpdate() {
        return nextAutomaticUpdate;
    }

    @JsonProperty
    public boolean getUpdatesAvailable() {
        return updatesAvailable;
    }

    @JsonProperty
    public boolean isAutomaticUpdatesActivated() {
        return automaticUpdatesActivated;
    }

    @JsonProperty
    public boolean isAutomaticUpdatesAllowed() {
        return automaticUpdatesAllowed;
    }

    @JsonProperty
    public String getProjectVersion() {
        return projectVersion;
    }

    public void setProjectVersion(String projectVersion) {
        this.projectVersion = projectVersion;
    }

    @JsonProperty
    public String getListsPacketVersion() {
        return this.listsPacketVersion;
    }

    @JsonProperty
    public List<String> getUpdateablePackages() {
        return this.updateablePackages;
    }

    @JsonProperty
    public boolean isLastUpdateAttemptFailed() {
        return lastUpdateAttemptFailed;
    }

    public void setLastUpdateAttemptFailed(boolean lastUpdateAttemptFailed) {
        this.lastUpdateAttemptFailed = lastUpdateAttemptFailed;
    }

    public void setListsPacketVersion(String listsPacketVersion) {
        this.listsPacketVersion = listsPacketVersion;
    }

    public void setConfig(AutomaticUpdaterConfiguration config) {
        if (config != null) {
            this.beginHour = config.getBeginHour();
            this.beginMin = config.getBeginMin();
            this.endHour = config.getEndHour();
            this.endMin = config.getEndMin();
            this.quietUpdateEnabled = config.isQuietUpdateEnabled();
            this.quietUpdateMaxWait = config.getQuietUpdateMaxWait();
            this.quietUpdateWindow = config.getQuietUpdateWindow();
            this.quietUpdateInterval = config.getQuietUpdateInterval();
            this.quietUpdateThresholdKib = config.getQuietUpdateThresholdKib();
        }
    }

    @JsonProperty
    public boolean isQuietUpdateEnabled() {
        return quietUpdateEnabled;
    }

    public void setQuietUpdateEnabled(boolean quietUpdateEnabled) {
        this.quietUpdateEnabled = quietUpdateEnabled;
    }

    @JsonProperty
    public int getQuietUpdateMaxWait() {
        return quietUpdateMaxWait;
    }

    public void setQuietUpdateMaxWait(int quietUpdateMaxWait) {
        this.quietUpdateMaxWait = quietUpdateMaxWait;
    }

    @JsonProperty
    public int getQuietUpdateWindow() {
        return quietUpdateWindow;
    }

    public void setQuietUpdateWindow(int quietUpdateWindow) {
        this.quietUpdateWindow = quietUpdateWindow;
    }

    @JsonProperty
    public int getQuietUpdateInterval() {
        return quietUpdateInterval;
    }

    public void setQuietUpdateInterval(int quietUpdateInterval) {
        this.quietUpdateInterval = quietUpdateInterval;
    }

    @JsonProperty
    public int getQuietUpdateThresholdKib() {
        return quietUpdateThresholdKib;
    }

    public void setQuietUpdateThresholdKib(int quietUpdateThresholdKib) {
        this.quietUpdateThresholdKib = quietUpdateThresholdKib;
    }

    @JsonProperty
    public boolean isRebootPending() {
        return rebootPending;
    }

    public void setRebootPending(boolean rebootPending) {
        this.rebootPending = rebootPending;
    }

    @JsonProperty
    public String getRebootScheduledAt() {
        return rebootScheduledAt;
    }

    public void setRebootScheduledAt(String rebootScheduledAt) {
        this.rebootScheduledAt = rebootScheduledAt;
    }

    @JsonProperty
    public String getRebootReason() {
        return rebootReason;
    }

    public void setRebootReason(String rebootReason) {
        this.rebootReason = rebootReason;
    }

    @JsonProperty
    public String getDrainState() {
        return drainState;
    }

    public void setDrainState(String drainState) {
        this.drainState = drainState;
    }

    public void setLastAutomaticUpdate(String lastUpdate) {
        this.lastAutomaticUpdate = lastUpdate;
    }

    public void setNextAutomaticUpdate(String nextUpdate) {
        this.nextAutomaticUpdate = nextUpdate;
    }

    public void setUpdating(boolean updating) {
        this.updating = updating;
    }

    public void setDownloading(boolean downloading) {
        this.downloading = downloading;
    }

    public void setChecking(boolean checking) {
        this.checking = checking;
    }

    public void setRecovering(boolean recovering) {
        this.recovering = recovering;
    }

    public void setDisabled(boolean disabled) {
        this.disabled = disabled;
    }

    public void setUpdatesAvailable(boolean updatesAvailable) {
        this.updatesAvailable = updatesAvailable;
    }

    public void activateAutomaticUpdates(boolean autoUpdates) {
        this.automaticUpdatesActivated = autoUpdates;
    }

    public void setAutomaticUpdatesAllowed(boolean allowed) {
        this.automaticUpdatesAllowed = allowed;
    }

    public void setUpdateProgress(List<String> list) {
        updateProgress = list;
    }

    public void setUpdateablePackages(List<String> packages) {
        updateablePackages = packages;
    }
}
