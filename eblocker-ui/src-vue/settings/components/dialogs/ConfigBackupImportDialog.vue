<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import {
    configBackupErrorKey,
    type ConfigBackupImportRequest,
    type ConfigBackupReference
} from '../../services/system';
import DialogFrame from './DialogFrame.vue';
import SafeRichText from '../SafeRichText.vue';
import { useDialog } from './useDialog';
import { saveBackupCompletion } from '../../services/backupCompletion';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const initial = props.entry.props || {};
const currentStep = ref(initial.initialStep === 3 ? 3 : 0);
const fileName = ref(typeof initial.fileName === 'string' ? initial.fileName : '');
const fileReference = ref('');
const passwordRequired = ref(false);
const signed = ref<boolean | null>(null);
const includeKeys = ref(true);
const legacyConfirmed = ref(false);
const password = ref('');
const uploading = ref(false);
const verifying = ref(false);
const importing = ref(false);
const warnings = ref<Array<Record<string, any>>>(Array.isArray(initial.warnings) ? initial.warnings : []);
const error = ref('');

const isUnsignedBackup = computed(() => signed.value === false);
const showPasswordField = computed(() => signed.value === true || includeKeys.value);
const passwordMandatory = computed(() => signed.value === true || (includeKeys.value && passwordRequired.value));
const legacyConfirmationMissing = computed(() => isUnsignedBackup.value && !legacyConfirmed.value);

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
        signed.value = false;
        legacyConfirmed.value = false;
        currentStep.value = 1;
    }
    error.value = i18n.t(i18n.has(key) ? key : fallback);
}

async function onFileChange(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files && input.files[0];
    if (!file) {
        return;
    }
    uploading.value = true;
    error.value = '';
    try {
        const data: ConfigBackupReference = await ctx.configBackup.uploadConfig(file);
        fileName.value = file.name;
        fileReference.value = data.fileReference || '';
        passwordRequired.value = data.passwordRequired === true;
        signed.value = data.signed === true;
        includeKeys.value = true;
        legacyConfirmed.value = false;
        password.value = '';
        warnings.value = [];
        currentStep.value = 1;
    } catch (response: any) {
        ctx.notifications.error(localizedError(response, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_FILE'));
    } finally {
        uploading.value = false;
    }
}

function onIncludeKeysChange(): void {
    if (!includeKeys.value && signed.value !== true) {
        password.value = '';
    }
}

function buildRequest(): ConfigBackupImportRequest {
    return {
        fileReference: fileReference.value,
        password: showPasswordField.value && password.value.length > 0 ? password.value : undefined,
        includeKeys: includeKeys.value,
        allowUnsigned: isUnsignedBackup.value ? legacyConfirmed.value : false,
        clientFileName: fileName.value
    };
}

function validate(): boolean {
    if (passwordMandatory.value && password.value.trim().length === 0) {
        error.value = i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.ERROR.REQUIRED');
        return false;
    }
    if (legacyConfirmationMissing.value) {
        error.value = i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LEGACY.CONFIRM_REQUIRED');
        return false;
    }
    return true;
}

async function verify(): Promise<void> {
    error.value = '';
    if (!validate()) {
        return;
    }
    verifying.value = true;
    try {
        const result = await ctx.configBackup.verifyConfig(buildRequest());
        warnings.value = Array.isArray(result.warnings) ? result.warnings : [];
        currentStep.value = 2;
    } catch (response: any) {
        applyError(response, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_FILE');
    } finally {
        verifying.value = false;
    }
}

async function importBackup(): Promise<void> {
    error.value = '';
    if (!validate()) {
        return;
    }
    importing.value = true;
    try {
        const result = await ctx.configBackup.importConfig(buildRequest());
        warnings.value = Array.isArray(result.warnings) ? result.warnings : [];
        currentStep.value = 3;
        if (result && result.sessionInvalidated === true) {
            const current = (ctx.router as any).current;
            const returnState = current && current.value && typeof current.value.name === 'string' && current.value.name.length > 0
                ? current.value.name
                : 'backup';
            saveBackupCompletion({ kind: 'dialog', warnings: warnings.value, fileName: fileName.value });
            if (typeof ctx.router.isWorkflowStatePersistent === 'function') {
                ctx.router.isWorkflowStatePersistent(true);
            }
            if (typeof ctx.router.setWorkflowState === 'function') {
                ctx.router.setWorkflowState(returnState, { pendingBackupImport: true });
            }
            resolve(props.entry, true);
            ctx.router.goToState('logout');
        }
    } catch (response: any) {
        applyError(response, 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.IMPORT_FAILURE');
    } finally {
        importing.value = false;
    }
}

async function reboot(): Promise<void> {
    ctx.system.setCurrentProcess('RESTART');
    try {
        await ctx.system.reboot();
        ctx.router.goToState('standby');
    } catch (e) {
        ctx.notifications.error('ADMINCONSOLE.STATUS.ERROR.REBOOT', e);
    }
    resolve(props.entry, true);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.RESTORE_SETTINGS')" dialog-class="settings-backup-dialog" @dismiss="cancel(entry)">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.RESTORE_SETTINGS') }}</h2>
            <div class="settings-dialog-tabs">
                <span class="settings-dialog-tab" :class="{ active: currentStep === 0 }">1</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 1 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.VERIFY') }}</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 2 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.IMPORT') }}</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 3 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.REBOOT') }}</span>
            </div>
            <div class="settings-dialog-content">
                <template v-if="currentStep === 0">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.SELECT_FILE') }}</p>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.FILE_LABEL') }}</span>
                        <input class="settings-input" type="file" accept=".eblcfg,application/octet-stream" :disabled="uploading" @change="onFileChange">
                    </label>
                </template>
                <template v-else-if="currentStep === 1">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.FILE_LABEL') }}: <strong>{{ fileName }}</strong></p>
                    <label class="settings-checkbox">
                        <input v-model="includeKeys" type="checkbox" @change="onIncludeKeysChange">
                        <span>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.INCLUDE_KEYS.IMPORT') }}</span>
                    </label>
                    <div v-if="isUnsignedBackup" class="settings-warning-banner backup-legacy-warning" role="alert">
                        <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LEGACY.WARNING') }}</p>
                        <label class="settings-checkbox backup-legacy-confirm">
                            <input v-model="legacyConfirmed" type="checkbox">
                            <span>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LEGACY.CONFIRM') }}</span>
                        </label>
                    </div>
                    <label v-if="showPasswordField" class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.LABEL') }}</span>
                        <input v-model="password" class="settings-input" type="password" maxlength="50" :required="passwordMandatory">
                    </label>
                    <p v-if="!includeKeys && !isUnsignedBackup" class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.INCLUDE_KEYS.WARNING_SKIPPED') }}</p>
                    <p v-else-if="!includeKeys && isUnsignedBackup" class="settings-warning-text"><SafeRichText :text="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.WARNING_NO_PASSWORD')" /></p>
                </template>
                <template v-else-if="currentStep === 2">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.VERIFIED') }}</p>
                    <div v-if="warnings.length > 0">
                        <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.WARNINGS') }}</p>
                        <ul>
                            <li v-for="(warning, index) in warnings" :key="index">
                                {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.WARNING.' + warning.id, { itemId: warning.itemId, itemName: warning.itemName }) }}
                            </li>
                        </ul>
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
                </template>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <template v-if="currentStep === 0">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="uploading" @click="cancel(entry)">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                </template>
                <template v-else-if="currentStep === 1">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="verifying" @click="cancel(entry)">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="verifying || legacyConfirmationMissing" @click="verify">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.VERIFY') }}
                    </button>
                </template>
                <template v-else-if="currentStep === 2">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="importing" @click="cancel(entry)">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="importing || legacyConfirmationMissing" @click="importBackup">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.IMPORT') }}
                    </button>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-primary" @click="reboot">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.REBOOT') }}
                    </button>
                </template>
            </div>
        </div>
    </DialogFrame>
</template>
