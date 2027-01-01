<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onBeforeUnmount, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { configBackupErrorKey } from '../../services/system';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const selectedFile = ref<File | null>(null);
const fileName = ref('');
const password = ref('');
const resetToken = ref('');
const restorePassword = ref('');
const restoreError = ref('');
const restored = ref(false);
const restoring = ref(false);
let disposed = false;
const verified = ref(false);
const verifying = ref(false);
const isResetting = ref(false);
const error = ref('');

function localizedError(response: unknown, fallback: string): string {
    const key = configBackupErrorKey(response, fallback);
    return i18n.t(i18n.has(key) ? key : fallback);
}

function revokeVerification(token: string): void {
    if (!token) {
        return;
    }
    try {
        void Promise.resolve(ctx.factoryReset.cancelVerification?.(token)).catch(() => undefined);
    } catch {
        // Best effort: the server-side token also expires after five minutes.
    }
}

function onFileChange(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files && input.files[0];
    password.value = '';
    revokeVerification(resetToken.value);
    resetToken.value = '';
    verified.value = false;
    error.value = '';
    if (!file) {
        selectedFile.value = null;
        fileName.value = '';
        return;
    }
    selectedFile.value = file;
    fileName.value = file.name;
}

async function verifyBackup(): Promise<void> {
    error.value = '';
    revokeVerification(resetToken.value);
    resetToken.value = '';
    verified.value = false;
    if (!selectedFile.value) {
        error.value = i18n.t('ADMINCONSOLE.FACTORY_RESET.ERROR.FILE_REQUIRED');
        return;
    }
    if (password.value.trim().length === 0) {
        error.value = i18n.t('ADMINCONSOLE.FACTORY_RESET.ERROR.PASSWORD_REQUIRED');
        return;
    }
    verifying.value = true;
    try {
        const reference = await ctx.configBackup.uploadConfig(selectedFile.value);
        if (!reference || !reference.fileReference) {
            throw 'ADMINCONSOLE.FACTORY_RESET.ERROR.VERIFICATION_FAILURE';
        }
        const result = await ctx.factoryReset.verifyBackup(reference.fileReference, password.value);
        if (!result || !result.token) {
            throw 'ADMINCONSOLE.FACTORY_RESET.ERROR.VERIFICATION_FAILURE';
        }
        if (disposed) {
            revokeVerification(result.token);
            return;
        }
        resetToken.value = result.token;
        verified.value = true;
        password.value = '';
    } catch (response: any) {
        verified.value = false;
        resetToken.value = '';
        error.value = localizedError(response, 'ADMINCONSOLE.FACTORY_RESET.ERROR.VERIFICATION_FAILURE');
    } finally {
        verifying.value = false;
    }
}

function openConfirmationDialog(): void {
    if (!resetToken.value || !password.value.trim() || isResetting.value) {
        error.value = i18n.t('ADMINCONSOLE.FACTORY_RESET.ERROR.VERIFICATION_REQUIRED');
        return;
    }
    isResetting.value = true;
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        if (disposed) return;
        const repeatedPassword = password.value;
        password.value = '';
        ctx.factoryReset.factoryReset(resetToken.value, repeatedPassword).then(() => {
            resetToken.value = '';
            verified.value = false;
            ctx.router.goToState('factoryResetScreen');
        }).catch((response: any) => {
            revokeVerification(resetToken.value);
            resetToken.value = '';
            verified.value = false;
            error.value = localizedError(response, 'ADMINCONSOLE.FACTORY_RESET.ERROR.RESET_FAILURE');
        }).finally(() => {
            isResetting.value = false;
        });
    }).catch(() => {
        isResetting.value = false;
        password.value = '';
        revokeVerification(resetToken.value);
        resetToken.value = '';
        verified.value = false;
    });
}

async function restoreHistory(): Promise<void> {
    if (!restorePassword.value.trim() || restoring.value || verifying.value || verified.value || isResetting.value) return;
    restoring.value = true;
    restoreError.value = '';
    restored.value = false;
    try {
        try {
            await ctx.dialogService.confirm({
                titleKey: 'ADMINCONSOLE.FACTORY_RESET.RESTORE_TITLE',
                textKey: 'ADMINCONSOLE.FACTORY_RESET.RESTORE_CONFIRM',
                okKey: 'ADMINCONSOLE.FACTORY_RESET.RESTORE_ACTION',
                cancelKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.CANCEL'
            });
        } catch {
            return;
        }
        if (disposed) return;
        const secret = restorePassword.value;
        restorePassword.value = '';
        await ctx.factoryReset.restoreHistory(secret);
        restored.value = true;
    } catch (failure) {
        restoreError.value = localizedError(failure, 'ADMINCONSOLE.FACTORY_RESET.ERROR.HISTORY_FAILED');
    } finally {
        restorePassword.value = '';
        restoring.value = false;
    }
}

onBeforeUnmount(() => {
    disposed = true;
    restorePassword.value = '';
    password.value = '';
    revokeVerification(resetToken.value);
});
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/reset/help-reset.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.LABEL') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART1') }}</p>
            <p><strong>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART2') }}</strong></p>
            <p>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_BACKUP_REQUIRED') }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.USB_REQUIRED') }}</p>
            <label class="settings-field">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.BACKUP_FILE_LABEL') }}</span>
                <input class="settings-input" type="file" accept=".eblcfg,application/octet-stream" :disabled="verifying || isResetting || restoring" @change="onFileChange">
            </label>
            <p v-if="fileName" class="settings-info-text">{{ fileName }}</p>
            <label class="settings-field">
                <span class="settings-field-label">{{ i18n.t(verified ? 'ADMINCONSOLE.FACTORY_RESET.REPEAT_PASSWORD' : 'ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.LABEL') }}</span>
                <input v-model="password" class="settings-input" type="password" autocomplete="off" maxlength="50" :disabled="verifying || isResetting || restoring" required>
            </label>
            <p v-if="verified" class="settings-info-text" role="status">{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.VERIFIED') }}</p>
            <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-primary" :disabled="verifying || isResetting || verified || restoring" @click="verifyBackup">
                    {{ verifying ? i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.VERIFYING') : i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.VERIFY_BACKUP') }}
                </button>
                <button type="button" class="eb-button eb-button-danger-outline" :disabled="!verified || !password.trim() || isResetting || verifying || restoring" @click="openConfirmationDialog">
                    {{ i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.RESET') }}
                </button>
            </div>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.RESTORE_TITLE') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.RESTORE_CONFIRM') }}</p>
            <label class="settings-field">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.LABEL') }}</span>
                <input v-model="restorePassword" class="settings-input" type="password" autocomplete="off" maxlength="50"
                    :disabled="restoring || verified || verifying || isResetting" required>
            </label>
            <p v-if="restoreError" class="settings-field-error" role="alert">{{ restoreError }}</p>
            <p v-if="restored" class="settings-info-text" role="status">{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.RESTORED') }}</p>
            <button type="button" class="eb-button eb-button-primary"
                :disabled="restoring || verified || verifying || isResetting || !restorePassword.trim()" @click="restoreHistory">
                {{ i18n.t(restoring ? 'ADMINCONSOLE.FACTORY_RESET.RESTORING' : 'ADMINCONSOLE.FACTORY_RESET.RESTORE_ACTION') }}
            </button>
        </div>
    </div>
</template>
