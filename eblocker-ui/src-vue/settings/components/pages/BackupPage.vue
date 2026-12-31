<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';
import { takeBackupCompletion } from '../../services/backupCompletion';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

function startExportDialog(): void {
    ctx.dialogService.openConfigBackupExport().catch(() => undefined);
}

function startImportDialog(): void {
    ctx.dialogService.openConfigBackupImport().catch(() => undefined);
}

function startExportToDriveDialog(): void {
    ctx.dialogService.openConfigBackupExportToDrive().catch(() => undefined);
}

onMounted(() => {
    const pending = takeBackupCompletion('dialog');
    if (pending) {
        ctx.dialogService.openConfigBackupImport({
            initialStep: 3,
            warnings: pending.warnings,
            fileName: pending.fileName
        }).catch(() => undefined);
    }
});
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/configBackup/help-backup.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.SAVE_SETTINGS') }}</h3>
            <button type="button" class="eb-button eb-button-primary" @click="startExportDialog">
                {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.SAVE_SETTINGS') }}
            </button>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.RESTORE_SETTINGS') }}</h3>
            <button type="button" class="eb-button eb-button-primary" @click="startImportDialog">
                {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.RESTORE_SETTINGS') }}
            </button>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.LABEL.SAVE_TO_DRIVE') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.EXPLAIN.SAVE_TO_DRIVE') }}</p>
            <button type="button" class="eb-button eb-button-primary" @click="startExportToDriveDialog">
                {{ i18n.t('ADMINCONSOLE.CONFIG_BACKUP.ACTION.SAVE_TO_DRIVE') }}
            </button>
        </div>
    </div>
</template>
