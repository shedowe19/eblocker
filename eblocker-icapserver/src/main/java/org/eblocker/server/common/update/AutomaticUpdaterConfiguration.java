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
package org.eblocker.server.common.update;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.strategicgains.syntaxe.annotation.IntegerValidation;

import java.time.LocalTime;

/**
 * This configuration holds the timeframe for automatic updates. It is defined via the beginning time (beginTimeHour:beginTimeMin) and the ending time (endTimeHour:endTimeMin).
 * Optional quiet-update settings control whether automatic (timer-triggered)
 * installations wait for a quiet network period and how that period is
 * measured. Unset quiet-update values keep the existing defaults and do not
 * override /etc/default/eblocker-updater in the updater script.
 */
public class AutomaticUpdaterConfiguration {

    public static final boolean DEFAULT_QUIET_UPDATE_ENABLED = true;
    public static final int DEFAULT_QUIET_UPDATE_MAX_WAIT = 900;
    public static final int DEFAULT_QUIET_UPDATE_WINDOW = 30;
    public static final int DEFAULT_QUIET_UPDATE_INTERVAL = 5;
    public static final int DEFAULT_QUIET_UPDATE_THRESHOLD_KIB = 8;

    @IntegerValidation(name = "BeginHour", min = 0, max = 23)
    private int beginTimeHour;
    @IntegerValidation(name = "EndHour", min = 0, max = 23)
    private int endTimeHour;
    @IntegerValidation(name = "BeginMin", min = 0, max = 59)
    private int beginTimeMin;
    @IntegerValidation(name = "EndMin", min = 0, max = 59)
    private int endTimeMin;

    private Boolean quietUpdateEnabled;
    @IntegerValidation(name = "QuietUpdateMaxWait", min = 1, max = 86400, isNullable = true)
    private Integer quietUpdateMaxWait;
    @IntegerValidation(name = "QuietUpdateWindow", min = 1, max = 86400, isNullable = true)
    private Integer quietUpdateWindow;
    @IntegerValidation(name = "QuietUpdateInterval", min = 1, max = 86400, isNullable = true)
    private Integer quietUpdateInterval;
    @IntegerValidation(name = "QuietUpdateThresholdKib", min = 1, max = 86400, isNullable = true)
    private Integer quietUpdateThresholdKib;

    @JsonProperty
    public int getBeginHour() {
        return beginTimeHour;
    }

    public void setBeginHour(int beginHour) {
        this.beginTimeHour = beginHour;
    }

    @JsonProperty
    public int getBeginMin() {
        return beginTimeMin;
    }

    public void setBeginMin(int beginMin) {
        this.beginTimeMin = beginMin;
    }

    @JsonProperty
    public int getEndHour() {
        return endTimeHour;
    }

    public void setEndHour(int endHour) {
        this.endTimeHour = endHour;
    }

    @JsonProperty
    public int getEndMin() {
        return endTimeMin;
    }

    public void setEndMin(int endMin) {
        this.endTimeMin = endMin;
    }

    @JsonProperty
    public boolean isQuietUpdateEnabled() {
        return quietUpdateEnabled == null ? DEFAULT_QUIET_UPDATE_ENABLED : quietUpdateEnabled;
    }

    public void setQuietUpdateEnabled(boolean quietUpdateEnabled) {
        this.quietUpdateEnabled = quietUpdateEnabled;
    }

    @JsonProperty
    public int getQuietUpdateMaxWait() {
        return quietUpdateMaxWait == null ? DEFAULT_QUIET_UPDATE_MAX_WAIT : quietUpdateMaxWait;
    }

    public void setQuietUpdateMaxWait(int quietUpdateMaxWait) {
        this.quietUpdateMaxWait = quietUpdateMaxWait;
    }

    @JsonProperty
    public int getQuietUpdateWindow() {
        return quietUpdateWindow == null ? DEFAULT_QUIET_UPDATE_WINDOW : quietUpdateWindow;
    }

    public void setQuietUpdateWindow(int quietUpdateWindow) {
        this.quietUpdateWindow = quietUpdateWindow;
    }

    @JsonProperty
    public int getQuietUpdateInterval() {
        return quietUpdateInterval == null ? DEFAULT_QUIET_UPDATE_INTERVAL : quietUpdateInterval;
    }

    public void setQuietUpdateInterval(int quietUpdateInterval) {
        this.quietUpdateInterval = quietUpdateInterval;
    }

    @JsonProperty
    public int getQuietUpdateThresholdKib() {
        return quietUpdateThresholdKib == null ? DEFAULT_QUIET_UPDATE_THRESHOLD_KIB : quietUpdateThresholdKib;
    }

    public void setQuietUpdateThresholdKib(int quietUpdateThresholdKib) {
        this.quietUpdateThresholdKib = quietUpdateThresholdKib;
    }

    public boolean hasExplicitQuietSettings() {
        return quietUpdateEnabled != null
                || quietUpdateMaxWait != null
                || quietUpdateWindow != null
                || quietUpdateInterval != null
                || quietUpdateThresholdKib != null;
    }

    /**
     * Preserve persisted quiet-update settings when a client omits them
     * (for example an older UI posting only the time window).
     */
    public void copyMissingQuietSettingsFrom(AutomaticUpdaterConfiguration other) {
        if (other == null) {
            return;
        }
        if (quietUpdateEnabled == null) {
            quietUpdateEnabled = other.quietUpdateEnabled;
        }
        if (quietUpdateMaxWait == null) {
            quietUpdateMaxWait = other.quietUpdateMaxWait;
        }
        if (quietUpdateWindow == null) {
            quietUpdateWindow = other.quietUpdateWindow;
        }
        if (quietUpdateInterval == null) {
            quietUpdateInterval = other.quietUpdateInterval;
        }
        if (quietUpdateThresholdKib == null) {
            quietUpdateThresholdKib = other.quietUpdateThresholdKib;
        }
    }

    public LocalTime getNotBefore() {
        return LocalTime.of(beginTimeHour, beginTimeMin);
    }

    public LocalTime getNotAfter() {
        return LocalTime.of(endTimeHour, endTimeMin);
    }

    public String toJSONString() {
        StringBuilder json = new StringBuilder();
        json.append("{\"beginHour\":").append(beginTimeHour)
                .append(",\"beginMin\":").append(beginTimeMin)
                .append(",\"endHour\":").append(endTimeHour)
                .append(",\"endMin\":").append(endTimeMin);
        if (quietUpdateEnabled != null) {
            json.append(",\"quietUpdateEnabled\":").append(quietUpdateEnabled);
        }
        if (quietUpdateMaxWait != null) {
            json.append(",\"quietUpdateMaxWait\":").append(quietUpdateMaxWait);
        }
        if (quietUpdateWindow != null) {
            json.append(",\"quietUpdateWindow\":").append(quietUpdateWindow);
        }
        if (quietUpdateInterval != null) {
            json.append(",\"quietUpdateInterval\":").append(quietUpdateInterval);
        }
        if (quietUpdateThresholdKib != null) {
            json.append(",\"quietUpdateThresholdKib\":").append(quietUpdateThresholdKib);
        }
        json.append('}');
        return json.toString();
    }
}
