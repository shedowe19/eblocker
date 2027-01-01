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
package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.RecordedSSLAppData;
import org.eblocker.server.common.data.RecordedSSLHandshake;
import org.eblocker.server.common.data.RecordedUrl;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.util.StartRecordingRequestData;
import org.eblocker.server.common.util.TextLineProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public class RecordingService {
    private static final Logger log = LoggerFactory.getLogger(RecordingService.class);
    DataSource dataSource;
    ScriptRunner scriptRunner;
    AppModuleService appModuleService;
    TextLineProvider lineProvider;
    Clock clock;
    /*
     * These variables are to monitor the recording and stop it after a certain
     * limit has been reached - either the time or the file containing the
     * recorded data has grown too big.
     */
    private Instant recordingStartTime;
    private int recordingTimeLimit;
    private int recordingSizeLimit;
    private String recordingId;
    private String recordingTargetId;
    private final SecureRandom recordingRandom = new SecureRandom();
    private int defaultRecordingTimeLimit;
    private int defaultRecordingSizeLimit;
    private String recordingFilePath;
    private String analysisFileHandshakesPath;
    private String analysisFileDataPath;

    @Inject
    public RecordingService(
            @Named("recording.default.size") int defaultRecordingSizeLimit,
            @Named("recording.default.time") int defaultRecordingTimeLimit,
            @Named("recording.recording.file.path") String recordingFilePath,
            @Named("recording.analysis.handshakes.file.path") String analysisFileHandshakesPath,
            @Named("recording.analysis.data.file.path") String analysisFileDataPath, DataSource dataSource,
            ScriptRunner scriptRunner, AppModuleService appModuleService, TextLineProvider textLineProvider,
            Clock clock) {
        this.defaultRecordingSizeLimit = defaultRecordingSizeLimit;
        this.defaultRecordingTimeLimit = defaultRecordingTimeLimit;
        this.recordingFilePath = recordingFilePath;
        this.analysisFileHandshakesPath = analysisFileHandshakesPath;
        this.analysisFileDataPath = analysisFileDataPath;
        this.dataSource = dataSource;
        this.scriptRunner = scriptRunner;
        this.appModuleService = appModuleService;
        this.lineProvider = textLineProvider;
        this.clock = clock;
    }

    public synchronized boolean recordingStartStop(StartRecordingRequestData requestData) {
        /*
         * map contains: recordingStatus: either "start" or "stop" targetID: the
         * device id (used to get the ip) timeLimit: integer for the minutes
         * sizeLimit: integer for the megabytes
         * userWhitelistSetting: Dictionary with (url, status)-pairs where
         * status is one of "block", "bump" or "whitelist"
         */
        if (requestData.getRecordingStatus().equals("start")) {
            return startRecordingLocked(requestData) != null;
        } else if (requestData.getRecordingStatus().equals("stop")) {
            stopRecordingInternal();
            return true;
        } else {
            log.info("Start-stop: unrecognized parameter");
        }
        return false;
    }

    /**
     * Starts a recording and atomically returns the bound identity snapshot
     * (null when not started). Used by the Doctor MANUAL_RECORDING adapter so
     * start and identity binding cannot be interleaved by a legacy stop/start.
     */
    public synchronized RecordingSnapshot startRecording(StartRecordingRequestData requestData) {
        if (requestData == null || !"start".equals(requestData.getRecordingStatus())) {
            return null;
        }
        return startRecordingLocked(requestData);
    }

    private RecordingSnapshot startRecordingLocked(StartRecordingRequestData requestData) {
        if (this.recordingStartTime != null) {
            // recording is already running, cannot start again
            return null;
        }
        // get ip address from device id
        Device device;
        try {
            device = dataSource.getDevice(requestData.getTargetID());
            if (device == null) {
                log.info("recordingStartStop: unrecognized deviceID");
                return null;
            }
        } catch (Exception e) {
            log.debug("recordingStartStop: targetID could not be processed.", e);
            return null;
        }
        String deviceHardwareAddress = device.getHardwareAddress(true);
        // check for meaningful limits
        if (requestData.getTimeLimit() > 0 && requestData.getSizeLimit() > 0) {
            log.info("Start-stop: starting");
            // limits
            this.recordingTimeLimit = requestData.getTimeLimit();
            this.recordingSizeLimit = requestData.getSizeLimit();
            // start the actual recording
            try {
                if (this.scriptRunner.runScript("recording_start", deviceHardwareAddress,
                        Integer.toString(recordingTimeLimit), Integer.toString(recordingSizeLimit)) != 0) {
                    return null;
                }
                this.recordingStartTime = this.clock.instant();
                this.recordingId = newRecordingId();
                this.recordingTargetId = requestData.getTargetID();
                return snapshotLocked();
            } catch (IOException e) {
                log.error("recordingStartStop: start.", e);
                return null;
            } catch (InterruptedException e) {
                log.error("recordingStartStop: start - interrupted", e);
                Thread.currentThread().interrupt();
                return null;
            }
        } else {
            log.info("Start-stop: Negative limits not allowed");
            return null;
        }
    }

    private void stopRecordingInternal() {
        log.info("Start-stop: stopping");
        try {
            this.scriptRunner.runScript("recording_stop", "");
            clearRecordingState();
        } catch (IOException e) {
            log.error("recordingStartStop: stop.", e);
        } catch (InterruptedException e) {
            log.error("recordingStartStop: stop. - interrupted", e);
            Thread.currentThread().interrupt();
        } finally {
            // in any case, restore regular bumping/whitelisting
            restoreAppModuleState();
        }
    }

    public synchronized boolean getRecordingStatus() {
        try {
            int retVal = this.scriptRunner.runScript("recording_status");

            boolean running = (retVal == 0);

            // Repair recordingStartTime - it should not be null of course, if
            // the process is running (e.g. after icapserver restart)
            if (running && recordingStartTime == null) {
                recordingStartTime = this.clock.instant();
                recordingId = newRecordingId();
                recordingTargetId = null;
                if (recordingTimeLimit <= 0) {
                    recordingTimeLimit = defaultRecordingTimeLimit;
                }
                if (recordingSizeLimit <= 0) {
                    recordingSizeLimit = defaultRecordingSizeLimit;
                }
            }

            // If it's not running, we are ready now.
            if (!running) {
                clearRecordingState();
                return false;
            }

            String limit = limitReached();
            if (limit != null) {
                stopRecordingForLimit(limit);
                // since it is stopped, return proper status
                return false;
            }
            return true;

        } catch (IOException e) {
            log.debug("getRecordingStatus.", e);
        } catch (InterruptedException e) {
            log.debug("getRecordingStatus.", e);
            Thread.currentThread().interrupt();
        }
        return false;
    }

    /**
     * Enforces the active recording's time/size limits without requiring the
     * legacy status endpoint polling. Returns "time"/"size" when a limit was
     * reached and the recording was stopped, otherwise null.
     */
    public synchronized String enforceRecordingLimit() {
        if (recordingStartTime == null) {
            return null;
        }
        String limit = limitReached();
        if (limit == null) {
            return null;
        }
        stopRecordingForLimit(limit);
        return limit;
    }

    private String limitReached() {
        if (recordingStartTime == null) {
            return null;
        }
        if (recordingTimeLimit > 0 && this.clock.instant()
                .isAfter(this.recordingStartTime.plusSeconds(this.recordingTimeLimit))) {
            return "time";
        }
        if (recordingSizeLimit > 0) {
            File recordingFile = new File(this.recordingFilePath);
            long recordingFileSize = recordingFile.length() / (1024 * 1024);
            if (recordingFileSize >= this.recordingSizeLimit) {
                return "size";
            }
        }
        return null;
    }

    private void stopRecordingForLimit(String reason) {
        log.info("getRecordingStatus: stop: time/size limit reached ({})", reason);
        try {
            this.scriptRunner.runScript("recording_stop", "");
            clearRecordingState();
        } catch (IOException e) {
            log.error("recordingStartStop: stop (size/time).", e);
        } catch (InterruptedException e) {
            log.error("recordingStartStop: stop (size/time) - interrupted.", e);
            Thread.currentThread().interrupt();
        } finally {
            // in any case, restore regular bumping/whitelisting
            restoreAppModuleState();
        }
    }

    private void restoreAppModuleState() {
        if (appModuleService != null) {
            appModuleService.storeAndActivateEnabledState(appModuleService.getTempAppModuleId(), false);
        }
    }

    /**
     * In-memory identity snapshot of the currently tracked recording. Used by
     * the Doctor MANUAL_RECORDING run adapter so stops are job-scoped and
     * external/legacy stops (or a newer recording) are not killed by an old
     * run.
     */
    public synchronized RecordingSnapshot getRecordingSnapshot() {
        return snapshotLocked();
    }

    private RecordingSnapshot snapshotLocked() {
        if (recordingStartTime == null) {
            return new RecordingSnapshot(false, null, null, null, 0, 0);
        }
        return new RecordingSnapshot(true, recordingId, recordingTargetId, recordingStartTime,
                recordingTimeLimit, recordingSizeLimit);
    }

    /**
     * Stops the active recording only when its identity matches
     * {@code recordingId}. Never stops a newer/legacy recording.
     */
    public synchronized boolean stopRecordingIfMatches(String recordingId) {
        if (recordingStartTime == null || recordingId == null || !recordingId.equals(this.recordingId)) {
            return false;
        }
        return recordingStartStop(new StartRecordingRequestData("stop", recordingTargetId, 0, 0));
    }

    private void clearRecordingState() {
        this.recordingStartTime = null;
        this.recordingSizeLimit = 0;
        this.recordingTimeLimit = 0;
        this.recordingId = null;
        this.recordingTargetId = null;
    }

    private String newRecordingId() {
        byte[] bytes = new byte[12];
        recordingRandom.nextBytes(bytes);
        return "rec-" + HexFormat.of().formatHex(bytes);
    }

    public static final class RecordingSnapshot {
        private final boolean active;
        private final String recordingId;
        private final String targetId;
        private final Instant startedAt;
        private final int timeLimitSeconds;
        private final int sizeLimitMb;

        public RecordingSnapshot(boolean active, String recordingId, String targetId,
                                 Instant startedAt, int timeLimitSeconds, int sizeLimitMb) {
            this.active = active;
            this.recordingId = recordingId;
            this.targetId = targetId;
            this.startedAt = startedAt;
            this.timeLimitSeconds = timeLimitSeconds;
            this.sizeLimitMb = sizeLimitMb;
        }

        public boolean isActive() {
            return active;
        }

        public String getRecordingId() {
            return recordingId;
        }

        public String getTargetId() {
            return targetId;
        }

        public Instant getStartedAt() {
            return startedAt;
        }

        public int getTimeLimitSeconds() {
            return timeLimitSeconds;
        }

        public int getSizeLimitMb() {
            return sizeLimitMb;
        }
    }

    private boolean recordingStartAnalysis() {
        log.info("StartAnalysis start");

        try {
            return this.scriptRunner.runScript("processing-script.sh") == 0;
        } catch (IOException e) {
            log.error("recordingStartAnalysis: {}", e);
        } catch (InterruptedException e) {
            log.error("recordingStartAnalysis interrupted", e);
            Thread.currentThread().interrupt();
        }
        return false;
    }

    public synchronized List<RecordedUrl> getRecordedDomainList() {
        // start the analysis
        if (!this.recordingStartAnalysis()) {
            throw new IllegalStateException("Recording analysis failed");
        }

        Map<Integer, RecordedSSLHandshake> recordedHandshakes = new HashMap<>();
        // read recorded handshakes from file
        for (String line : this.lineProvider.getLines(this.analysisFileHandshakesPath)) {
            RecordedSSLHandshake handshake = RecordedSSLHandshake.parse(line);
            // if the handshake is already in the list, do nothing.
            if (handshake == null || recordedHandshakes.containsKey(handshake.getTCPStreamNumber())) {
                // nothing
            } else {
                recordedHandshakes.put(handshake.getTCPStreamNumber(), handshake);
            }
        }

        // read recorded app data from file
        List<RecordedSSLAppData> recordedAppData = new ArrayList<>();
        // read recorded app data from file
        for (String line : this.lineProvider.getLines(this.analysisFileDataPath)) {
            RecordedSSLAppData appData = RecordedSSLAppData.parse(line);
            if (appData != null) {
                recordedAppData.add(appData);
            }
        }

        // update all SSL handshakes with the corresponding app data (if such
        // exists)
        for (RecordedSSLAppData appData : recordedAppData) {
            if (recordedHandshakes.containsKey(appData.getTCPStreamNumber())) {
                recordedHandshakes.get(appData.getTCPStreamNumber()).updateWithAppData(appData);
            } else {
                // probably a connection that started before the recording did
            }
        }

        // till now, there is a list according to tcp streams. turn it into a
        // list according
        // to destination domain/ip
        Map<String, RecordedUrl> recordedUrls = new HashMap<>();
        for (Integer handshakeTCPStream : recordedHandshakes.keySet()) {
            // either the recorded url to be inserted or the one to be updated
            RecordedUrl tmpRecordedUrl;
            // the handshake that is used
            RecordedSSLHandshake tmpHandshake = recordedHandshakes.get(handshakeTCPStream);

            // if url corresponding to this stream is not in the result list
            if (!recordedUrls.containsKey(tmpHandshake.getServername())) {
                tmpRecordedUrl = new RecordedUrl(tmpHandshake);
                recordedUrls.put(tmpHandshake.getServername(), tmpRecordedUrl);
            } else {
                tmpRecordedUrl = recordedUrls.get(tmpHandshake.getServername());
            }

            // now about the recommendation (there may already be a stream with
            // observed app data present but the stream currently handled has no
            // corresponding app data)
            tmpRecordedUrl.adjustWhitelistRecommendation(tmpHandshake.isCorrespondingAppDataRecorded());
        }

        // copy contents from the dictionary into the result
        List<RecordedUrl> result = new ArrayList<>();
        for (String url : recordedUrls.keySet()) {
            RecordedUrl tmpRecUrl = recordedUrls.get(url);
            // if the url is already whitelisted, tell the user
            result.add(tmpRecUrl);
        }

        return result;
    }

}
