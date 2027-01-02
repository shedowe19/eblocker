<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import {
    QUIET_UPDATE_DEFAULTS,
    QUIET_UPDATE_MAX,
    QUIET_UPDATE_MIN,
    drainStateI18nKey,
    formatRebootCountdown,
    getQuietUpdateSettings,
    getRebootReasonEntries,
    getRebootStatus,
    validateQuietUpdateValues,
    type DrainState,
    type QuietUpdateSettings
} from '../../services/update';
import HelpIcon from '../HelpIcon.vue';
import { useRebootAction } from '../../useRebootAction';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const updateIntervalHours = 2;
const NUM_CHECK_FOR_UPDATES = 4;
const NUM_CHECK_FOR_START_UPDATE = 10;

const osVersion = ref('-');
const filterVersion = ref('-');
const activationState = ref('-');
const licenseUpdateType = ref('-');
const lastUpdate = ref('-');
const nextUpdate = ref('-');
const isChecking = ref(false);
const isDownloading = ref(false);
const isRecovering = ref(false);
const isUpdating = ref(false);
const areUpdatesAvailable = ref(false);
const automaticUpdates = ref(false);
const automaticUpdatesAllowed = ref(false);
const isPreparingToCheck = ref(false);
const isDisabled = ref(false);
const lastUpdateAttemptFailed = ref(false);
const packageUpdates = ref<string[]>([]);
const alreadyCheckedForUpdates = ref(false);
const waitingForUpdateToStart = ref(false);
const update = ref<{ beginTime: Date; endTime: Date }>({ beginTime: new Date(), endTime: new Date() });
const statusLoaded = ref(false);
const statusLoadFailed = ref(false);
const statusLoading = ref(false);
const rebootPending = ref(false);
const rebootScheduledAt = ref('');
const rebootReason = ref('');
const drainState = ref<DrainState>('idle');
const nowMs = ref(Date.now());

const quietSaved = ref<QuietUpdateSettings>({ ...QUIET_UPDATE_DEFAULTS });
const quietUpdateEnabled = ref<boolean>(QUIET_UPDATE_DEFAULTS.enabled);
const quietMaxWait = ref<number | string>(QUIET_UPDATE_DEFAULTS.maxWait);
const quietWindow = ref<number | string>(QUIET_UPDATE_DEFAULTS.quietWindow);
const quietInterval = ref<number | string>(QUIET_UPDATE_DEFAULTS.interval);
const quietThresholdKib = ref<number | string>(QUIET_UPDATE_DEFAULTS.thresholdKib);
const quietDirty = ref(false);
const quietSaving = ref(false);
const quietShowValidation = ref(false);
const quietError = ref('');
const quietSavedMessage = ref('');
const quietValidation = computed(() => validateQuietUpdateValues({
    maxWait: quietMaxWait.value,
    quietWindow: quietWindow.value,
    interval: quietInterval.value,
    thresholdKib: quietThresholdKib.value
}));
const quietValid = computed(() => Object.values(quietValidation.value).every(Boolean));
const rebootBlocked = computed(() => isPreparingToCheck.value || isChecking.value || isDownloading.value ||
    isRecovering.value || waitingForUpdateToStart.value);
const rebootDrainKey = computed(() => drainStateI18nKey(drainState.value, true));
const rebootReasonItems = computed(() => getRebootReasonEntries(rebootReason.value).map((entry) => ({
    id: entry.id,
    text: i18n.t(entry.key, entry.token ? { token: entry.token } : undefined)
})));
const rebootScheduledDisplay = computed(() => rebootScheduledAt.value
    ? formatLocaleDate(rebootScheduledAt.value, i18n.t('ADMINCONSOLE.UPDATE.DATE_TIME_FORMAT'), i18n)
    : '');
const rebootCountdown = computed(() => formatRebootCountdown(rebootScheduledAt.value, nowMs.value, i18n));

let statusInterval: ReturnType<typeof setInterval> | undefined;
let startUpdateInterval: ReturnType<typeof setInterval> | undefined;
let rebootClockInterval: ReturnType<typeof setInterval> | undefined;
let rebootPollInterval: ReturnType<typeof setInterval> | undefined;
let statusApplySeq = 0;
let refreshRequestId = 0;
let refreshInFlight = false;
let pendingForcedRefresh = false;
let numPolledForUpdateStatus = 0;
let numPolledForStart = 0;

const isDeviceReady = computed(() => !isChecking.value && !isUpdating.value && !isPreparingToCheck.value && !waitingForUpdateToStart.value);
const isRegistered = computed(() => ctx.registration.isRegistered());
const isLocalMode = computed(() => ctx.registration.isLocalMode());
const hasLicenseExpired = computed(() => !isLocalMode.value && ctx.registration.isRegistered() &&
    ctx.registration.getRegistrationInfo()?.licenseExpired === true);

function initUpdateTime(): void {
    const beginTime = new Date();
    beginTime.setHours(2);
    beginTime.setMinutes(30);
    const endTime = new Date(beginTime);
    endTime.setHours(beginTime.getHours() + updateIntervalHours);
    update.value = { beginTime, endTime };
}

function evaluateAutomaticUpdates(status: Record<string, any>): void {
    const beginDate = new Date();
    beginDate.setHours(status.beginHour !== undefined ? status.beginHour : 2);
    beginDate.setMinutes(status.beginMin !== undefined ? status.beginMin : 30);
    const endDate = new Date();
    endDate.setHours(status.endHour !== undefined ? status.endHour : 4);
    endDate.setMinutes(status.endMin !== undefined ? status.endMin : 30);
    update.value = { beginTime: beginDate, endTime: endDate };
}

function applyQuietDraft(settings: QuietUpdateSettings): void {
    quietUpdateEnabled.value = settings.enabled;
    quietMaxWait.value = settings.maxWait;
    quietWindow.value = settings.quietWindow;
    quietInterval.value = settings.interval;
    quietThresholdKib.value = settings.thresholdKib;
}

function markQuietDirty(): void {
    quietDirty.value = true;
    quietError.value = '';
    quietSavedMessage.value = '';
}

async function saveQuietUpdateSettings(): Promise<void> {
    if (quietSaving.value || !statusLoaded.value) {
        return;
    }
    quietShowValidation.value = true;
    quietError.value = '';
    quietSavedMessage.value = '';
    if (!quietValid.value) {
        return;
    }
    quietSaving.value = true;
    const submitted: QuietUpdateSettings = {
        enabled: quietUpdateEnabled.value,
        maxWait: Number(quietMaxWait.value),
        quietWindow: Number(quietWindow.value),
        interval: Number(quietInterval.value),
        thresholdKib: Number(quietThresholdKib.value)
    };
    try {
        const response = await ctx.update.setAutoUpdateConfig({
            beginHour: update.value.beginTime.getHours(),
            beginMin: update.value.beginTime.getMinutes(),
            endHour: update.value.endTime.getHours(),
            endMin: update.value.endTime.getMinutes(),
            quietUpdateEnabled: submitted.enabled,
            quietUpdateMaxWait: submitted.maxWait,
            quietUpdateWindow: submitted.quietWindow,
            quietUpdateInterval: submitted.interval,
            quietUpdateThresholdKib: submitted.thresholdKib
        });
        if (!response || !response.data) {
            throw new Error('Quiet-network configuration was not accepted');
        }
        quietDirty.value = false;
        quietSaved.value = submitted;
        applyQuietDraft(submitted);
        quietShowValidation.value = false;
        evaluateStatus((response && response.data ? response.data : {}) as Record<string, any>);
        quietSavedMessage.value = i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.SAVED');
    } catch (e) {
        quietDirty.value = false;
        quietShowValidation.value = false;
        applyQuietDraft(quietSaved.value);
        quietError.value = i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ERROR_SAVE');
    } finally {
        quietSaving.value = false;
    }
}

function registrationStateKey(): string {
    const info = ctx.registration.getRegistrationInfo() || {};
    if (info.licenseExpired) {
        return 'ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.EXPIRED';
    }
    if (info.registrationState === 'REVOKED') {
        return 'ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.REVOKED';
    }
    if (info.licenseAboutToExpire) {
        return 'ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.ABOUT_TO_EXPIRE';
    }
    return 'ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.' + info.registrationState;
}

function evaluateStatus(status: Record<string, any>): void {
    isDownloading.value = status.downloading === true;
    isRecovering.value = status.recovering === true;
    isUpdating.value = status.updating === true || isRecovering.value;
    isChecking.value = status.checking === true;
    areUpdatesAvailable.value = status.updatesAvailable === true;
    automaticUpdatesAllowed.value = isLocalMode.value || status.automaticUpdatesAllowed === true;
    automaticUpdates.value = status.automaticUpdatesActivated === true && automaticUpdatesAllowed.value;
    packageUpdates.value = Array.isArray(status.updateablePackages) ? status.updateablePackages : [];
    isDisabled.value = !isLocalMode.value && status.disabled === true;
    lastUpdateAttemptFailed.value = status.lastUpdateAttemptFailed === true;

    const registrationInfo = ctx.registration.getRegistrationInfo() || {};
    if (status.projectVersion !== undefined) {
        osVersion.value = String(status.projectVersion);
    }
    if (typeof status.listsPacketVersion === 'string' && status.listsPacketVersion.length >= 14) {
        const v = status.listsPacketVersion;
        filterVersion.value = v.substr(0, 4) + '-' + v.substr(4, 2) + '-' + v.substr(6, 2) + '-' +
            v.substr(8, 2) + '-' + v.substr(10, 2) + '-' + v.substr(12, 2);
    }
    const dateFormat = i18n.t('ADMINCONSOLE.UPDATE.DATE_FORMAT');
    const dateTimeFormat = i18n.t('ADMINCONSOLE.UPDATE.DATE_TIME_FORMAT');
    if (automaticUpdatesAllowed.value && (isLocalMode.value || registrationInfo.licenseLifetime)) {
        licenseUpdateType.value = i18n.t('ADMINCONSOLE.UPDATE.LICENSE_UPDATE_TYPE.AUTOMATIC');
    } else if (automaticUpdatesAllowed.value && registrationInfo.licenseNotValidAfter) {
        licenseUpdateType.value = i18n.t('ADMINCONSOLE.UPDATE.LICENSE_UPDATE_TYPE.AUTOMATIC') + ' ' +
            i18n.t('ADMINCONSOLE.UPDATE.LICENSE_UPDATE_TYPE.UNTIL') + ' ' +
            formatLocaleDate(registrationInfo.licenseNotValidAfter, dateFormat, i18n);
    } else {
        licenseUpdateType.value = i18n.t('ADMINCONSOLE.UPDATE.LICENSE_UPDATE_TYPE.MANUAL');
    }
    activationState.value = i18n.t(registrationStateKey());
    if (typeof status.lastAutomaticUpdate === 'string' && status.lastAutomaticUpdate !== '') {
        lastUpdate.value = formatLocaleDate(status.lastAutomaticUpdate, dateTimeFormat, i18n) || '-';
    } else {
        lastUpdate.value = '-';
    }
    if (automaticUpdatesAllowed.value && typeof status.nextAutomaticUpdate === 'string' && status.nextAutomaticUpdate !== '') {
        nextUpdate.value = formatLocaleDate(status.nextAutomaticUpdate, dateTimeFormat, i18n) || '-';
    } else {
        nextUpdate.value = '-';
    }
    evaluateAutomaticUpdates(status);
    const quietSettings = getQuietUpdateSettings(status, quietSaved.value);
    quietSaved.value = quietSettings;
    if (!quietDirty.value) {
        applyQuietDraft(quietSettings);
    }
    const reboot = getRebootStatus(status);
    rebootPending.value = reboot.rebootPending;
    rebootScheduledAt.value = reboot.rebootScheduledAt;
    rebootReason.value = reboot.rebootReason;
    drainState.value = reboot.drainState;
    nowMs.value = Date.now();
}

function stopRebootTimers(): void {
    if (rebootClockInterval !== undefined) {
        clearInterval(rebootClockInterval);
        rebootClockInterval = undefined;
    }
    if (rebootPollInterval !== undefined) {
        clearInterval(rebootPollInterval);
        rebootPollInterval = undefined;
    }
}

async function refreshRebootStatus(force = false): Promise<void> {
    if (statusLoading.value) {
        if (force) {
            pendingForcedRefresh = true;
        }
        return;
    }
    if (refreshInFlight && !force) {
        return;
    }
    const requestId = ++refreshRequestId;
    const seq = ++statusApplySeq;
    refreshInFlight = true;
    try {
        const response = await ctx.update.getStatus();
        if (seq !== statusApplySeq) {
            return;
        }
        const data = response && response.data;
        if (!data || typeof data !== 'object') {
            return;
        }
        evaluateStatus(data as Record<string, any>);
    } catch (e) {
        // Keep the last known reboot state while the appliance is restarting.
    } finally {
        if (requestId === refreshRequestId) {
            refreshInFlight = false;
        }
    }
}

const {
    inFlight: rebootActionInFlight,
    error: rebootActionError,
    busy: rebootBusy,
    label: rebootActionLabel,
    requestNow: requestRebootNow
} = useRebootAction({
    i18n,
    pending: rebootPending,
    drainState,
    blocked: rebootBlocked,
    confirm: () => {
        const dialogService = ctx.dialogService;
        if (!dialogService || typeof dialogService.openRebootNowConfirm !== 'function') {
            return Promise.reject(new Error('dialog unavailable'));
        }
        return dialogService.openRebootNowConfirm();
    },
    request: () => ctx.update.setStatus({ updating: true }),
    refresh: () => refreshRebootStatus(true)
});

function startRebootTimers(): void {
    stopRebootTimers();
    nowMs.value = Date.now();
    rebootClockInterval = setInterval(() => {
        nowMs.value = Date.now();
    }, 1000);
    rebootPollInterval = setInterval(() => {
        void refreshRebootStatus();
    }, 5000);
}

watch(rebootPending, (pending) => {
    if (pending) {
        startRebootTimers();
    } else {
        stopRebootTimers();
    }
});

function getUpdateStatus(): Promise<void> {
    const seq = ++statusApplySeq;
    statusLoading.value = true;
    return ctx.update.getStatus().then((response) => {
        if (seq !== statusApplySeq) {
            return;
        }
        const data = response && response.data;
        if (!data || typeof data !== 'object') {
            throw new Error('Invalid update status response');
        }
        evaluateStatus(data as Record<string, any>);
        statusLoaded.value = true;
        statusLoadFailed.value = false;
    }).catch((response) => {
        if (seq !== statusApplySeq) {
            return;
        }
        ctx.logger.error('Unable to check for update status ', response);
        isChecking.value = false;
        isPreparingToCheck.value = false;
        statusLoaded.value = false;
        statusLoadFailed.value = true;
    }).finally(() => {
        if (seq === statusApplySeq) {
            statusLoading.value = false;
            if (pendingForcedRefresh) {
                pendingForcedRefresh = false;
                void refreshRebootStatus(true);
            }
        }
    });
}

function retryLoadStatus(): void {
    if (statusLoading.value) {
        return;
    }
    getUpdateStatus();
}

function stopStatusScan(): void {
    if (statusInterval !== undefined) {
        clearInterval(statusInterval);
        statusInterval = undefined;
    }
}

function stopPollForUpdateStart(): void {
    waitingForUpdateToStart.value = false;
    if (startUpdateInterval !== undefined) {
        clearInterval(startUpdateInterval);
        startUpdateInterval = undefined;
    }
}

function pollForUpdates(): void {
    const oldDisabledState = isDisabled.value;
    getUpdateStatus().then(() => {
        if (isUpdating.value) {
            ctx.router.goToState('standby');
            return;
        }
        if (alreadyCheckedForUpdates.value && isDisabled.value !== oldDisabledState) {
            window.location.reload();
            return;
        }
        numPolledForUpdateStatus++;
        if ((numPolledForUpdateStatus >= NUM_CHECK_FOR_UPDATES && !isChecking.value) || areUpdatesAvailable.value) {
            isChecking.value = false;
            alreadyCheckedForUpdates.value = true;
            isPreparingToCheck.value = false;
            stopStatusScan();
        }
    });
}

function startStatusScan(): void {
    stopStatusScan();
    numPolledForUpdateStatus = 0;
    statusInterval = setInterval(pollForUpdates, 2000);
}

function checkForUpdates(): void {
    isPreparingToCheck.value = true;
    ctx.update.checkForUpdates().then(() => {
        startStatusScan();
    }).catch((response: any) => {
        const status = response && response.status;
        if (status === 400) {
            ctx.notifications.error('ADMINCONSOLE.UPDATE.NOTIFICATION.ERROR_UPDATES_CHECK_TOO_FREQUENT', response);
        } else {
            ctx.notifications.error('ADMINCONSOLE.UPDATE.NOTIFICATION.ERROR_UPDATES_CHECK_FAILED', response);
        }
        isPreparingToCheck.value = false;
        stopStatusScan();
    });
}

function setAutomaticUpdateStatus(): void {
    if (!statusLoaded.value || rebootPending.value) {
        return;
    }
    ctx.update.setAutoUpdateStatus(automaticUpdates.value).then((response) => {
        evaluateStatus(response.data as Record<string, any>);
    }).catch(() => undefined);
}

function openSetUpdateTimeDialog(): void {
    if (!statusLoaded.value) {
        return;
    }
    ctx.dialogService.openSetUpdateTime(update.value, updateIntervalHours).then((result: any) => {
        if (result && typeof result === 'object') {
            evaluateStatus(result);
        } else {
            getUpdateStatus();
        }
    }).catch(() => undefined);
}

function waitForUpdateToStart(): void {
    getUpdateStatus().then(() => {
        numPolledForStart++;
        if (numPolledForStart >= NUM_CHECK_FOR_START_UPDATE || isUpdating.value) {
            stopPollForUpdateStart();
            ctx.router.goToState('standby');
        }
    }).catch(() => {
        stopPollForUpdateStart();
    });
}

function setUpdatingStatus(status: Record<string, boolean>): void {
    waitingForUpdateToStart.value = true;
    ctx.update.setStatus(status).then(() => {
        numPolledForStart = 0;
        if (startUpdateInterval !== undefined) {
            clearInterval(startUpdateInterval);
        }
        startUpdateInterval = setInterval(waitForUpdateToStart, 2000);
    }).catch((response) => {
        ctx.notifications.error('ADMINCONSOLE.UPDATE.NOTIFICATION.ERROR_UPDATES_FAILED', response);
        ctx.logger.error('Failed to start update ', response);
        stopPollForUpdateStart();
    });
}

function openUpdateDialog(): void {
    if (rebootPending.value) {
        return;
    }
    ctx.dialogService.openUpdateStartConfirm().then(() => {
        setUpdatingStatus({ updating: true });
    }).catch(() => undefined);
}

function startUpdateRecovery(): void {
    setUpdatingStatus({ recovering: true });
}

const beginTimeDisplay = computed(() => {
    const date = update.value.beginTime;
    const locale = i18n.locale.value;
    const hours = date.getHours();
    const minutes = date.getMinutes();
    const zero = minutes < 10 ? '0' : '';
    if (locale === 'en') {
        const suffix = hours >= 12 ? 'pm' : 'am';
        const h12 = hours % 12 === 0 ? 12 : hours % 12;
        return h12 + ':' + zero + minutes + ' ' + suffix;
    }
    return (hours < 10 ? '0' : '') + hours + ':' + zero + minutes;
});
const endTimeDisplay = computed(() => {
    const date = update.value.endTime;
    const locale = i18n.locale.value;
    const hours = date.getHours();
    const minutes = date.getMinutes();
    const zero = minutes < 10 ? '0' : '';
    if (locale === 'en') {
        const suffix = hours >= 12 ? 'pm' : 'am';
        const h12 = hours % 12 === 0 ? 12 : hours % 12;
        return h12 + ':' + zero + minutes + ' ' + suffix;
    }
    return (hours < 10 ? '0' : '') + hours + ':' + zero + minutes;
});

onMounted(() => {
    initUpdateTime();
    getUpdateStatus();
});

onBeforeUnmount(() => {
    pendingForcedRefresh = false;
    stopStatusScan();
    stopPollForUpdateStart();
    stopRebootTimers();
});
</script>

<template>
    <div class="settings-child-view settings-update-view">
        <HelpIcon template="app/components/home/update/help-update.template.html" />
        <div v-if="statusLoadFailed" class="config-frame settings-update-load-error">
            <p class="settings-field-error" role="alert">{{ i18n.t('ADMINCONSOLE.UPDATE.LOAD_ERROR.TEXT') }}</p>
            <button type="button" class="eb-button eb-button-secondary" :disabled="statusLoading" @click="retryLoadStatus">
                {{ i18n.t('ADMINCONSOLE.UPDATE.LOAD_ERROR.RETRY') }}
            </button>
        </div>
        <section v-if="statusLoaded && rebootPending" class="config-frame settings-reboot-banner" aria-labelledby="update-reboot-heading">
            <h4 id="update-reboot-heading">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.HEADER') }}</h4>
            <p v-if="rebootDrainKey" class="settings-reboot-drain" role="status">{{ i18n.t(rebootDrainKey) }}</p>
            <p v-if="drainState === 'draining'" class="settings-reboot-help">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.DRAINING_HELP') }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.EXPLANATION') }}</p>
            <template v-if="rebootReasonItems.length">
                <p class="settings-reboot-reason-label">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.REASON_LABEL') }}</p>
                <ul class="settings-reboot-reasons">
                    <li v-for="item in rebootReasonItems" :key="item.id">{{ item.text }}</li>
                </ul>
            </template>
            <p v-else>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.REASON.GENERIC') }}</p>
            <p class="settings-reboot-schedule">
                <template v-if="rebootScheduledDisplay">
                    <span>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.SCHEDULED', { time: rebootScheduledDisplay }) }}</span>
                    <span v-if="rebootCountdown" class="settings-reboot-countdown"> ({{ rebootCountdown }})</span>
                </template>
                <template v-else>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.SCHEDULE_UNKNOWN') }}</template>
            </p>
            <p class="settings-reboot-help">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.DRAIN_NOTE') }}</p>
            <div class="settings-reboot-actions">
                <button type="button" class="eb-button eb-button-danger" :disabled="rebootBusy"
                        aria-describedby="update-reboot-action-hint" @click="requestRebootNow">
                    <span v-if="rebootActionInFlight" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ rebootActionLabel }}
                </button>
                <p v-if="rebootBlocked" id="update-reboot-action-hint" class="settings-reboot-hint settings-reboot-blocked" role="status">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_BLOCKED') }}</p>
                <p v-else id="update-reboot-action-hint" class="settings-reboot-hint">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_HINT') }}</p>
                <p v-if="rebootActionError" class="settings-field-error" role="alert">{{ rebootActionError }}</p>
            </div>
        </section>
        <div v-if="lastUpdateAttemptFailed" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_FAILED.HEADER') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_FAILED.TEXT') }}</p>
            <button type="button" class="eb-button eb-button-secondary" :disabled="!isDeviceReady" @click="startUpdateRecovery">
                {{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_FAILED.RECOVER') }}
            </button>
        </div>
        <div class="config-frame">
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.UPDATE.EBLOCKER_OS_VERSION.LABEL') }}</span>
                    <span class="settings-value">{{ osVersion }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.UPDATE.EBLOCKER_FILTER_VERSION.LABEL') }}</span>
                    <span class="settings-value">{{ filterVersion }}</span>
                </div>
                <template v-if="isRegistered">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.UPDATE.EBLOCKER_ACTIVATION_STATE.LABEL') }}</span>
                        <span class="settings-value">{{ activationState }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.UPDATE.LICENSE_UPDATE_TYPE.LABEL') }}</span>
                        <span class="settings-value">{{ licenseUpdateType }}</span>
                    </div>
                </template>
            </div>
            <template v-if="!isRegistered">
                <p>{{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_NOT_AVAILABLE.NOT_REGISTERED_TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_NOT_AVAILABLE.NOT_REGISTERED_TEXT2') }}</p>
            </template>
            <template v-if="hasLicenseExpired">
                <p>{{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_NOT_AVAILABLE.EXPIRED_TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.UPDATE.UPDATES_NOT_AVAILABLE.EXPIRED_TEXT2') }}</p>
            </template>
        </div>
        <div v-if="!hasLicenseExpired" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.UPDATE.LABEL_HEADER_AUTO_UPDATE') }}</h4>
            <label class="settings-switch-row">
                <input v-model="automaticUpdates" type="checkbox" :disabled="!automaticUpdatesAllowed || !statusLoaded || rebootPending" @change="setAutomaticUpdateStatus">
                <span>{{ i18n.t(automaticUpdates
                    ? 'ADMINCONSOLE.UPDATE.ACTION.AUTO_UPDATE_ENABLED'
                    : 'ADMINCONSOLE.UPDATE.ACTION.AUTO_UPDATE_DISABLED') }}</span>
            </label>
            <p v-if="rebootPending" class="settings-quiet-update-help settings-reboot-disabled-hint">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.UPDATE_DISABLED_AUTO') }}</p>
            <button v-if="automaticUpdates" type="button" class="settings-auto-update-edit" :disabled="!statusLoaded" @click="openSetUpdateTimeDialog">
                <span>{{ beginTimeDisplay }} {{ i18n.t('ADMINCONSOLE.UPDATE.AUTO_UPDATE_EDIT.CONJ') }} {{ endTimeDisplay }} {{ i18n.t('ADMINCONSOLE.UPDATE.AUTO_UPDATE_EDIT.OCLOCK') }}</span>
                <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true">
            </button>
            <a v-if="!isLocalMode && !automaticUpdatesAllowed" class="eb-button eb-button-flat"
               :href="i18n.t('ADMINCONSOLE.UPDATE.DONATE.URL')" target="_blank" rel="noopener noreferrer">
                {{ i18n.t('ADMINCONSOLE.UPDATE.DONATE.LABEL') }}
            </a>
            <form class="settings-quiet-update" novalidate @submit.prevent="saveQuietUpdateSettings">
                <h4>{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.HEADER') }}</h4>
                <label class="settings-switch-row">
                    <input id="update-quiet-enabled" v-model="quietUpdateEnabled" type="checkbox"
                           :disabled="quietSaving || !statusLoaded" @change="markQuietDirty">
                    <span>{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ENABLED_LABEL') }}</span>
                </label>
                <p class="settings-quiet-update-help">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ENABLED_HELP') }}</p>
                <div class="settings-quiet-update-grid">
                    <div class="settings-field">
                        <label class="settings-field-label" for="update-quiet-max-wait">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.MAX_WAIT_LABEL') }}</label>
                        <input id="update-quiet-max-wait" v-model.number="quietMaxWait" class="settings-input settings-input-small"
                               type="number" inputmode="numeric" :min="QUIET_UPDATE_MIN" :max="QUIET_UPDATE_MAX" step="1"
                               :disabled="quietSaving || !statusLoaded" :aria-invalid="(quietShowValidation && !quietValidation.maxWait) ? 'true' : 'false'"
                               :aria-describedby="'update-quiet-max-wait-help' + ((quietShowValidation && !quietValidation.maxWait) ? ' update-quiet-max-wait-error' : '')"
                               @input="markQuietDirty">
                        <span id="update-quiet-max-wait-help" class="settings-quiet-update-help">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.MAX_WAIT_HELP') }}</span>
                        <span v-if="quietShowValidation && !quietValidation.maxWait" id="update-quiet-max-wait-error" class="settings-field-error" role="alert">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ERROR_RANGE') }}</span>
                    </div>
                    <div class="settings-field">
                        <label class="settings-field-label" for="update-quiet-window">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.WINDOW_LABEL') }}</label>
                        <input id="update-quiet-window" v-model.number="quietWindow" class="settings-input settings-input-small"
                               type="number" inputmode="numeric" :min="QUIET_UPDATE_MIN" :max="QUIET_UPDATE_MAX" step="1"
                               :disabled="quietSaving || !statusLoaded" :aria-invalid="(quietShowValidation && !quietValidation.quietWindow) ? 'true' : 'false'"
                               :aria-describedby="'update-quiet-window-help' + ((quietShowValidation && !quietValidation.quietWindow) ? ' update-quiet-window-error' : '')"
                               @input="markQuietDirty">
                        <span id="update-quiet-window-help" class="settings-quiet-update-help">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.WINDOW_HELP') }}</span>
                        <span v-if="quietShowValidation && !quietValidation.quietWindow" id="update-quiet-window-error" class="settings-field-error" role="alert">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ERROR_RANGE') }}</span>
                    </div>
                    <div class="settings-field">
                        <label class="settings-field-label" for="update-quiet-interval">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.INTERVAL_LABEL') }}</label>
                        <input id="update-quiet-interval" v-model.number="quietInterval" class="settings-input settings-input-small"
                               type="number" inputmode="numeric" :min="QUIET_UPDATE_MIN" :max="QUIET_UPDATE_MAX" step="1"
                               :disabled="quietSaving || !statusLoaded" :aria-invalid="(quietShowValidation && !quietValidation.interval) ? 'true' : 'false'"
                               :aria-describedby="'update-quiet-interval-help' + ((quietShowValidation && !quietValidation.interval) ? ' update-quiet-interval-error' : '')"
                               @input="markQuietDirty">
                        <span id="update-quiet-interval-help" class="settings-quiet-update-help">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.INTERVAL_HELP') }}</span>
                        <span v-if="quietShowValidation && !quietValidation.interval" id="update-quiet-interval-error" class="settings-field-error" role="alert">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ERROR_RANGE') }}</span>
                    </div>
                    <div class="settings-field">
                        <label class="settings-field-label" for="update-quiet-threshold">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.THRESHOLD_LABEL') }}</label>
                        <input id="update-quiet-threshold" v-model.number="quietThresholdKib" class="settings-input settings-input-small"
                               type="number" inputmode="numeric" :min="QUIET_UPDATE_MIN" :max="QUIET_UPDATE_MAX" step="1"
                               :disabled="quietSaving || !statusLoaded" :aria-invalid="(quietShowValidation && !quietValidation.thresholdKib) ? 'true' : 'false'"
                               :aria-describedby="'update-quiet-threshold-help' + ((quietShowValidation && !quietValidation.thresholdKib) ? ' update-quiet-threshold-error' : '')"
                               @input="markQuietDirty">
                        <span id="update-quiet-threshold-help" class="settings-quiet-update-help">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.THRESHOLD_HELP') }}</span>
                        <span v-if="quietShowValidation && !quietValidation.thresholdKib" id="update-quiet-threshold-error" class="settings-field-error" role="alert">{{ i18n.t('ADMINCONSOLE.UPDATE.QUIET_UPDATE.ERROR_RANGE') }}</span>
                    </div>
                </div>
                <div class="settings-quiet-update-actions">
                    <button type="submit" class="eb-button eb-button-primary" :disabled="quietSaving || !statusLoaded">
                        {{ i18n.t(quietSaving ? 'ADMINCONSOLE.UPDATE.QUIET_UPDATE.SAVING' : 'ADMINCONSOLE.UPDATE.QUIET_UPDATE.SAVE') }}
                    </button>
                </div>
                <p v-if="quietError" class="settings-field-error" role="alert">{{ quietError }}</p>
                <p v-if="quietSavedMessage" class="settings-quiet-update-saved" role="status">{{ quietSavedMessage }}</p>
            </form>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.UPDATE.LAST_UPDATE.LABEL') }}</span>
                    <span class="settings-value">{{ lastUpdate }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.UPDATE.NEXT_UPDATE.LABEL') }}</span>
                    <span class="settings-value">{{ nextUpdate }}</span>
                </div>
            </div>
        </div>
        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.UPDATE.LABEL_HEADER_MAN_UPDATE') }}</h4>
            <div class="settings-update-actions">
                <button v-if="!areUpdatesAvailable" type="button" class="eb-button eb-button-primary"
                        :disabled="!isDeviceReady" @click="checkForUpdates">
                    {{ i18n.t('ADMINCONSOLE.UPDATE.ACTION.CHECK_FOR_UPDATES') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-primary"
                        :disabled="!isDeviceReady || rebootPending" @click="openUpdateDialog">
                    {{ i18n.t('ADMINCONSOLE.UPDATE.ACTION.UPDATE') }}
                </button>
                <span v-if="isPreparingToCheck || isChecking || isUpdating || waitingForUpdateToStart" class="settings-update-progress">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    <span v-if="(isChecking || isPreparingToCheck) && !isUpdating && !waitingForUpdateToStart">{{ i18n.t('ADMINCONSOLE.UPDATE.INFO.CHECK_RUNNING') }}</span>
                    <span v-else-if="isUpdating && !isPreparingToCheck && !waitingForUpdateToStart">{{ i18n.t('ADMINCONSOLE.UPDATE.INFO.UPDATE_RUNNING') }}</span>
                    <span v-else-if="waitingForUpdateToStart">{{ i18n.t('ADMINCONSOLE.UPDATE.INFO.WAITING_FOR_UPDATE') }}</span>
                </span>
                <span v-if="isDeviceReady && areUpdatesAvailable && !waitingForUpdateToStart" :title="packageUpdates.join(', ')">
                    {{ i18n.t('ADMINCONSOLE.UPDATE.INFO.UPDATES_AVAILABLE', { num: packageUpdates.length }) }}
                </span>
                <span v-else-if="isDeviceReady && !areUpdatesAvailable && alreadyCheckedForUpdates">
                    {{ i18n.t('ADMINCONSOLE.UPDATE.INFO.NO_UPDATES_AVAILABLE') }}
                </span>
                <span v-if="rebootPending" class="settings-reboot-disabled-hint">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.UPDATE_DISABLED_MANUAL') }}</span>
            </div>
        </div>
    </div>
</template>
