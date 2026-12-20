<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { configBackupErrorKey, type ConfigBackupExportResult } from '../../services/system';
import DialogFrame from './DialogFrame.vue';
import SafeRichText from '../SafeRichText.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const DRIVE_INTERVAL = 3000;
const currentStep = ref(0);
const driveState = ref('SEARCHING');
const exporting = ref(false);
const error = ref('');
const warnings = ref<Array<Record<string, any>>>([]);
const fileReference = ref<string | null>(null);
const partition = ref<Record<string, any> | null>(null);
const partitionName = ref('');
const newPassword = ref('');
const repeatPassword = ref('');
let driveSearch: ReturnType<typeof setInterval> | undefined;
let waitRemoval: ReturnType<typeof setInterval> | undefined;

const title = computed(() => i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.SAVE_TO_DRIVE'));

function stopSearching(): void {
    if (driveSearch !== undefined) {
        clearInterval(driveSearch);
        driveSearch = undefined;
    }
}

function stopWaitingRemoval(): void {
    if (waitRemoval !== undefined) {
        clearInterval(waitRemoval);
        waitRemoval = undefined;
    }
}

onBeforeUnmount(() => {
    stopSearching();
    stopWaitingRemoval();
});

function getMountedPartition(): void {
    ctx.configBackup.mountedPartition().then((result) => {
        if (result != null) {
            partitionName.value = String(result.friendlyName || 'USB');
            driveState.value = 'FOUND';
        } else {
            partitionName.value = '';
            driveState.value = 'SEARCHING';
        }
    }).catch((e) => ctx.logger.error(String(e)));
}

function startSearching(): void {
    if (driveSearch === undefined) {
        getMountedPartition();
        driveSearch = setInterval(getMountedPartition, DRIVE_INTERVAL);
    }
}

function getPartitionStatus(part: Record<string, any>): void {
    ctx.configBackup.partitionStatus(part).then((result) => {
        if (!result.attached) {
            driveState.value = 'REMOVED';
            stopWaitingRemoval();
        }
    }).catch((e) => ctx.logger.error(String(e)));
}

function startWaitingForRemoval(part: Record<string, any>): void {
    if (waitRemoval === undefined) {
        getPartitionStatus(part);
        waitRemoval = setInterval(() => getPartitionStatus(part), DRIVE_INTERVAL);
    }
}

async function createConfigBackup(): Promise<void> {
    error.value = '';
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
        fileReference.value = reference;
        currentStep.value = 1;
        driveState.value = 'SEARCHING';
        partition.value = null;
        startSearching();
    } catch (e: any) {
        const fallback = 'ADMINCONSOLE.CONFIG_BACKUP.ERROR.EXPORT_FAILURE';
        const key = configBackupErrorKey(e, fallback);
        error.value = i18n.t(i18n.has(key) ? key : fallback);
    } finally {
        exporting.value = false;
    }
}

async function writeBackup(): Promise<void> {
    if (!fileReference.value) {
        return;
    }
    stopSearching();
    driveState.value = 'WRITING';
    try {
        const result = await ctx.configBackup.writeConfigToDisk(fileReference.value);
        driveState.value = 'WROTE';
        partition.value = result;
        startWaitingForRemoval(result);
    } catch (e: any) {
        driveState.value = 'FAILED';
        error.value = typeof e === 'string' ? i18n.t(e) : i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ERROR.DISK_ERROR');
    }
}

function closeDialog(): void {
    stopSearching();
    stopWaitingRemoval();
    resolve(props.entry, true);
}

function cancelDialog(): void {
    stopSearching();
    stopWaitingRemoval();
    cancel(props.entry);
}

const showDrive = computed(() => driveState.value !== 'REMOVED' && driveState.value !== 'FAILED');
const showProgress = computed(() => ['SEARCHING', 'WRITING', 'WROTE'].includes(driveState.value));
const isWritten = computed(() => ['REMOVED', 'WROTE'].includes(driveState.value));
const isComplete = computed(() => driveState.value === 'REMOVED');
const mayStartWriting = computed(() => driveState.value === 'FOUND');
</script>

<template>
    <DialogFrame :dialog-label="title" dialog-class="settings-backup-dialog" @dismiss="cancelDialog">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-tabs">
                <span class="settings-dialog-tab" :class="{ active: currentStep === 0 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.CREATE_BACKUP') }}</span>
                <span class="settings-dialog-tab" :class="{ active: currentStep === 1 }">{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.WRITE_TO_DRIVE') }}</span>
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
                </template>
                <template v-else>
                    <div v-if="warnings.length > 0">
                        <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.WARNINGS') }}</p>
                        <ul>
                            <li v-for="(warning, index) in warnings" :key="index">
                                {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.WARNING.' + warning.id, { itemId: warning.itemId, itemName: warning.itemName }) }}
                            </li>
                        </ul>
                    </div>
                    <SafeRichText tag="div" :text="i18n.t('ADMINCONSOLE.CONFIG_BACKUP.INSTRUCT.' + (driveState === 'WRITING' ? 'FOUND' : driveState))" />
                    <div v-if="showDrive" class="settings-drive-state">
                        <span v-if="showProgress" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                        <span>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.DRIVE_STATE.' + driveState) }}</span>
                        <strong>{{ partitionName }}</strong>
                    </div>
                </template>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <template v-if="currentStep === 0">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="exporting" @click="cancelDialog">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="exporting" @click="createConfigBackup">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.CREATE_BACKUP') }}
                    </button>
                </template>
                <template v-else>
                    <button v-if="!isWritten" type="button" class="eb-button eb-button-secondary" @click="cancelDialog">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                    </button>
                    <button v-if="!isWritten" type="button" class="eb-button eb-button-primary" :disabled="!mayStartWriting" @click="writeBackup">
                        {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.SAVE_BACKUP') }}
                    </button>
                    <button v-if="isComplete" type="button" class="eb-button eb-button-primary" @click="closeDialog">
                        {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.OK') }}
                    </button>
                </template>
            </div>
        </div>
    </DialogFrame>
</template>
