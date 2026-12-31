<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    configBackupErrorKey,
    type RestoreBackupCredentials
} from '../../services/system';
import { saveBackupCompletion, takeBackupCompletion } from '../../services/backupCompletion';
import WizardFrame from '../WizardFrame.vue';
import SafeRichText from '../SafeRichText.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const currentStep = ref(0);
const includeKeys = ref(true);
const password = ref('');
const passwordRequired = ref(false);
const allowUnsigned = ref(false);
const legacyWarning = ref(false);
const verifying = ref(false);
const importing = ref(false);
const warnings = ref<Array<Record<string, any>>>([]);
const partition = ref<Record<string, any> | null>(null);
const error = ref('');
let waitRemoval: ReturnType<typeof setTimeout> | undefined;
let stopped = false;
const driveError = ref(false);

const isStepAllowed = (step: number): boolean => {
    if (currentStep.value === 2) {
        return step === 2;
    }
    return step <= currentStep.value;
};
const showDrive = computed(() => partition.value != null && partition.value.attached === true);
const legacyConfirmationMissing = computed(() => legacyWarning.value && !allowUnsigned.value);

function stopWaitingRemoval(): void {
    stopped = true;
    if (waitRemoval !== undefined) {
        clearTimeout(waitRemoval);
        waitRemoval = undefined;
    }
}

onBeforeUnmount(stopWaitingRemoval);

function localizedError(response: unknown, fallback: string): string {
    const key = configBackupErrorKey(response, fallback);
    return i18n.t(i18n.has(key) ? key : fallback);
}

function applyError(response: unknown, fallback: string): void {
    const key = configBackupErrorKey(response, fallback);
    if (key === 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.PASSWORD_REQUIRED') {
        passwordRequired.value = true;
    }
    if (key === 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.UNSIGNED_BACKUP') {
        legacyWarning.value = true;
        allowUnsigned.value = false;
        currentStep.value = 0;
    }
    error.value = i18n.t(i18n.has(key) ? key : fallback);
}

function credentials(): RestoreBackupCredentials {
    return {
        password: password.value.length > 0 ? password.value : undefined,
        includeKeys: includeKeys.value,
        allowUnsigned: allowUnsigned.value
    };
}

function validateCredentials(): boolean {
    if (passwordRequired.value && password.value.trim().length === 0) {
        error.value = i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.ERROR.REQUIRED');
        return false;
    }
    if (legacyConfirmationMissing.value) {
        error.value = i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LEGACY.CONFIRM_REQUIRED');
        return false;
    }
    return true;
}

async function verifyConfigBackup(): Promise<void> {
    error.value = '';
    if (!validateCredentials()) {
        return;
    }
    verifying.value = true;
    try {
        const result = await ctx.restoreFromBackup.verifyConfig(credentials());
        warnings.value = Array.isArray(result.warnings) ? result.warnings : [];
        currentStep.value = 1;
    } catch (response: any) {
        applyError(response, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_FILE');
    } finally {
        verifying.value = false;
    }
}

function waitForDriveRemoval(): void {
    if (stopped) {
        return;
    }
    partition.value = { attached: true, friendlyName: 'USB' };
    // A failed request does not prove that the USB stick was removed.
    // Retry sequentially so late responses cannot re-enable reboot.
    let drive: Record<string, any> | null = null;
    const poll = async (): Promise<void> => {
        try {
            if (!drive) {
                drive = await ctx.configBackup.mountedPartition();
                if (stopped) {
                    return;
                }
                if (drive === null) {
                    driveError.value = false;
                    partition.value = null;
                    return;
                }
                partition.value = { ...drive, attached: true };
            }
            const result = await ctx.configBackup.partitionStatus(drive);
            if (stopped) {
                return;
            }
            if (typeof result?.attached !== 'boolean') {
                throw new Error('Invalid partition status');
            }
            driveError.value = false;
            partition.value = result;
            if (!result.attached) {
                return;
            }
        } catch {
            driveError.value = true;
        }
        if (!stopped) {
            waitRemoval = setTimeout(poll, 3000);
        }
    };
    void poll();
}

async function importConfigBackup(): Promise<void> {
    error.value = '';
    if (!validateCredentials()) {
        return;
    }
    importing.value = true;
    try {
        const result = await ctx.restoreFromBackup.importConfig(credentials());
        warnings.value = Array.isArray(result.warnings) ? result.warnings : [];
        currentStep.value = 2;
        if (result && result.sessionInvalidated === true) {
            saveBackupCompletion({ kind: 'restore', warnings: warnings.value });
            preserveWorkflowAfterImport('restoreFromBackup');
            ctx.router.goToState('logout');
        } else {
            waitForDriveRemoval();
        }
    } catch (response: any) {
        applyError(response, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.IMPORT_FAILURE');
    } finally {
        importing.value = false;
    }
}

function preserveWorkflowAfterImport(state: string): void {
    if (typeof ctx.router.isWorkflowStatePersistent === 'function') {
        ctx.router.isWorkflowStatePersistent(true);
    }
    if (typeof ctx.router.setWorkflowState === 'function') {
        ctx.router.setWorkflowState(state, { pendingBackupImport: true });
    }
}

function restoreCompletedStep(status: any, pending: ReturnType<typeof takeBackupCompletion>): void {
    currentStep.value = 2;
    if (status && Array.isArray(status.warnings)) {
        warnings.value = status.warnings;
    } else if (pending && Array.isArray(pending.warnings)) {
        warnings.value = pending.warnings;
    }
    waitForDriveRemoval();
}

async function reboot(): Promise<void> {
    ctx.system.setCurrentProcess('RESTART');
    try {
        await ctx.system.reboot();
        ctx.router.goToState('standby');
    } catch (reason) {
        ctx.logger.error('Could not reboot eBlocker', reason);
        ctx.notifications.error('ADMINCONSOLE.STATUS.ERROR.REBOOT', reason);
    }
}

async function cancel(): Promise<void> {
    try {
        await ctx.restoreFromBackup.cancelImport();
        stopWaitingRemoval();
        ctx.router.goToState('home');
    } catch (response) {
        ctx.notifications.error(localizedError(response, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.IMPORT_FAILURE'));
    }
}

onMounted(() => {
    const pending = takeBackupCompletion('restore');
    if (typeof ctx.restoreFromBackup.status === 'function') {
        ctx.restoreFromBackup.status().then((status) => {
            if (status && status.importCompleted === true) {
                restoreCompletedStep(status, pending);
            } else {
                currentStep.value = 0;
            }
        }).catch(() => {
            if (pending) {
                restoreCompletedStep(undefined, pending);
            } else {
                currentStep.value = 0;
            }
        });
    } else {
        currentStep.value = 0;
    }
});
</script>

<template>
    <WizardFrame :title="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.RESTORE_SETTINGS')">
        <div class="settings-wizard-panel">
            <div class="settings-dialog-tabs">
                <span class="settings-dialog-tab" :class="{ active: currentStep === 0, disabled: !isStepAllowed(0) }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.VERIFY') }}</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 1, disabled: !isStepAllowed(1) }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.IMPORT') }}</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 2, disabled: !isStepAllowed(2) }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.REBOOT') }}</span>
            </div>
            <template v-if="currentStep === 0">
                <p>{{ i18n.t('ADMINCONSOLE.RESTORE_FROM_BACKUP.TEXT') }}</p>
                <label class="settings-checkbox">
                    <input v-model="includeKeys" type="checkbox">
                    <span>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.INCLUDE_KEYS.IMPORT') }}</span>
                </label>
                <div v-if="legacyWarning" class="settings-warning-banner backup-legacy-warning" role="alert">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LEGACY.WARNING') }}</p>
                    <label class="settings-checkbox backup-legacy-confirm">
                        <input v-model="allowUnsigned" type="checkbox">
                        <span>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LEGACY.CONFIRM') }}</span>
                    </label>
                </div>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.LABEL') }}</span>
                    <input v-model="password" class="settings-input" type="password" maxlength="50" :required="passwordRequired || includeKeys">
                </label>
                <p v-if="!includeKeys && !legacyWarning" class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.INCLUDE_KEYS.WARNING_SKIPPED') }}</p>
                <p v-else-if="!includeKeys && legacyWarning" class="settings-warning-text"><SafeRichText :text="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.WARNING_NO_PASSWORD')" /></p>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="verifying" @click="cancel">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="verifying || legacyConfirmationMissing" @click="verifyConfigBackup">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.VERIFY') }}
                    </button>
                </div>
            </template>
            <template v-else-if="currentStep === 1">
                <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.VERIFIED') }}</p>
                <div v-if="warnings.length > 0">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.WARNINGS') }}</p>
                    <ul>
                        <li v-for="(warning, index) in warnings" :key="index">
                            {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.WARNING.' + warning.id, { itemId: warning.itemId, itemName: warning.itemName }) }}
                        </li>
                    </ul>
                </div>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="importing" @click="cancel">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="importing || legacyConfirmationMissing" @click="importConfigBackup">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.IMPORT') }}
                    </button>
                </div>
            </template>
            <template v-else>
                <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.IMPORTED') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.REBOOT') }}</p>
                <div v-if="warnings.length > 0">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.WARNINGS') }}</p>
                    <ul>
                        <li v-for="(warning, index) in warnings" :key="index">
                            {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.WARNING.' + warning.id, { itemId: warning.itemId, itemName: warning.itemName }) }}
                        </li>
                    </ul>
                </div>
                <p v-if="driveError" class="settings-field-error" role="alert">
                    {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ERROR.DISK_ERROR') }}
                </p>
                <p v-else-if="showDrive" class="settings-info-text">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.REMOVE_DRIVE') }}
                    <strong>{{ partition && partition.friendlyName }}</strong>
                </p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="showDrive" @click="reboot">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.REBOOT') }}
                    </button>
                </div>
            </template>
        </div>
    </WizardFrame>
</template>
