<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { configBackupErrorKey, type ConfigBackupExportResult } from '../../services/system';
import DialogFrame from './DialogFrame.vue';
import SafeRichText from '../SafeRichText.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const currentStep = ref(0);
const newPassword = ref('');
const repeatPassword = ref('');
const exporting = ref(false);
const error = ref('');
const warnings = ref<Array<Record<string, any>>>([]);
const blobUrl = ref<string | undefined>(undefined);
const downloadFilename = ref('eblocker-config.eblcfg');
const downloadSaved = ref(false);
const anchor = ref<HTMLAnchorElement | null>(null);

function revokeBlob(): void {
    if (blobUrl.value && typeof window !== 'undefined' && window.URL && typeof window.URL.revokeObjectURL === 'function') {
        window.URL.revokeObjectURL(blobUrl.value);
    }
    blobUrl.value = undefined;
}

function closeDialog(): void {
    revokeBlob();
    resolve(props.entry, undefined);
}

function cancelDialog(): void {
    revokeBlob();
    cancel(props.entry);
}

onBeforeUnmount(revokeBlob);

async function createBackup(): Promise<void> {
    error.value = '';
    if (exporting.value) {
        return;
    }
    if (!newPassword.value || newPassword.value.trim().length === 0) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.NEW_PASSWORD_REQUIRED');
        return;
    }
    if (newPassword.value.length > 50) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.PASSWORD_TOO_LONG');
        return;
    }
    if (newPassword.value !== repeatPassword.value) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.REPEAT_PASSWORD_MISMATCH');
        return;
    }
    exporting.value = true;
    try {
        const result: ConfigBackupExportResult = await ctx.configBackup.exportConfig(newPassword.value);
        warnings.value = Array.isArray(result.warnings) ? result.warnings : [];
        const reference = result.configBackupReference && result.configBackupReference.fileReference;
        if (!reference) {
            error.value = i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ERROR.EXPORT_FAILURE');
            return;
        }
        const download = await ctx.configBackup.downloadConfig(reference);
        revokeBlob();
        blobUrl.value = window.URL && typeof window.URL.createObjectURL === 'function'
            ? window.URL.createObjectURL(download.data)
            : undefined;
        downloadFilename.value = download.filename || 'eblocker-config.eblcfg';
        downloadSaved.value = false;
        currentStep.value = 1;
    } catch (e: any) {
        const fallback = 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.DOWNLOAD_FAILURE';
        const key = configBackupErrorKey(e, fallback);
        error.value = i18n.t(i18n.has(key) ? key : fallback);
    } finally {
        exporting.value = false;
    }
}

function saveDownload(): void {
    if (anchor.value) {
        anchor.value.click();
        downloadSaved.value = true;
    } else {
        ctx.notifications.error('ADMINCONSOLE.CONFIG_BACKUP.ERROR.DOWNLOAD_FAILURE');
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.SAVE_SETTINGS')" dialog-class="settings-backup-dialog" @dismiss="cancelDialog">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.SAVE_SETTINGS') }}</h2>
            <div class="settings-dialog-tabs">
                <span class="settings-dialog-tab" :class="{ active: currentStep === 0 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.CREATE_BACKUP') }}</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 1 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.DOWNLOAD_BACKUP') }}</span>
            </div>
            <div class="settings-dialog-content">
                <template v-if="currentStep === 0">
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.EXPORT') }}</p>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.LABEL_NEW_PASSWORD') }}</span>
                        <input v-model="newPassword" class="settings-input" type="password" maxlength="50" :disabled="exporting">
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.LABEL_REPEAT_PASSWORD') }}</span>
                        <input v-model="repeatPassword" class="settings-input" type="password" maxlength="50" :disabled="exporting">
                    </label>
                    <p class="settings-warning-text"><SafeRichText :text="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.PASSWORD.WARNING')" /></p>
                    <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
                </template>
                <template v-else>
                    <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.SAVE_BACKUP') }}</p>
                    <ul v-if="warnings.length > 0">
                        <li v-for="(warning, index) in warnings" :key="index">
                            {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.WARNING.' + warning.id, { itemId: warning.itemId, itemName: warning.itemName }) }}
                        </li>
                    </ul>
                    <p v-if="!downloadSaved">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.TRANSFERRING_FILE') }}</p>
                    <p v-else>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.BACKUP_SAVED') }}</p>
                    <p>
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.FILENAME') }}:
                        <a ref="anchor" :href="blobUrl" :download="downloadFilename" @click="downloadSaved = true">{{ downloadFilename }}</a>
                    </p>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <template v-if="currentStep === 0">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="exporting" @click="cancelDialog">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="exporting" @click="createBackup">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.CREATE_BACKUP') }}
                    </button>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-secondary" @click="cancelDialog">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button v-if="!downloadSaved" type="button" class="eb-button eb-button-primary" :disabled="!blobUrl" @click="saveDownload">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.SAVE_BACKUP') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-primary" @click="closeDialog">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.OK') }}
                    </button>
                </template>
            </div>
        </div>
    </DialogFrame>
</template>
