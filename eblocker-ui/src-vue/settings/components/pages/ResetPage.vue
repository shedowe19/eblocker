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
    if (!resetToken.value) {
        error.value = i18n.t('ADMINCONSOLE.FACTORY_RESET.ERROR.VERIFICATION_REQUIRED');
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        isResetting.value = true;
        ctx.factoryReset.factoryReset(resetToken.value).then(() => {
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
        revokeVerification(resetToken.value);
        resetToken.value = '';
        verified.value = false;
    });
}

onBeforeUnmount(() => {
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
            <label class="settings-field">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.BACKUP_FILE_LABEL') }}</span>
                <input class="settings-input" type="file" accept=".eblcfg,application/octet-stream" :disabled="verifying || isResetting" @change="onFileChange">
            </label>
            <p v-if="fileName" class="settings-info-text">{{ fileName }}</p>
            <label class="settings-field">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.LABEL') }}</span>
                <input v-model="password" class="settings-input" type="password" maxlength="50" :disabled="verifying || isResetting || verified" required>
            </label>
            <p v-if="verified" class="settings-info-text" role="status">{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.VERIFIED') }}</p>
            <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-primary" :disabled="verifying || isResetting || verified" @click="verifyBackup">
                    {{ verifying ? i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.VERIFYING') : i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.VERIFY_BACKUP') }}
                </button>
                <button type="button" class="eb-button eb-button-danger-outline" :disabled="!verified || isResetting || verifying" @click="openConfirmationDialog">
                    {{ i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.RESET') }}
                </button>
            </div>
        </div>
    </div>
</template>
