<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onBeforeUnmount, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const DOWNLOAD_FILENAME = 'diagnostics-report.zip';
const creating = ref(false);
let statusPoll: ReturnType<typeof setInterval> | undefined;

function stopPolling(): void {
    if (statusPoll !== undefined) {
        clearInterval(statusPoll);
        statusPoll = undefined;
    }
    creating.value = false;
}

function downloadReport(): void {
    stopPolling();
    ctx.fileDownload.download(ctx.diagnostics.downloadPath, DOWNLOAD_FILENAME).catch(() => undefined);
}

function createDiagnosticsReport(): void {
    if (creating.value) {
        return;
    }
    creating.value = true;
    ctx.diagnostics.startReportGeneration().then(() => {
        statusPoll = setInterval(() => {
            ctx.diagnostics.getReportStatus().then((response) => {
                switch (response.data) {
                    case 'PENDING':
                        return;
                    case 'ERROR':
                        ctx.logger.error('Error while generating report');
                        stopPolling();
                        return;
                    case 'FINISHED':
                        downloadReport();
                        return;
                    default:
                        ctx.logger.error('Unexpected diagnostics report status: ' + response.data);
                        stopPolling();
                }
            }).catch((error) => {
                ctx.logger.error('Error polling report status', error);
                stopPolling();
            });
        }, 1000);
    }).catch((error) => {
        ctx.logger.error('Error starting diagnostics report', error);
        stopPolling();
    });
}

onBeforeUnmount(stopPolling);
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/diagnostics/help-diagnostics.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.REPORT.LABEL') }}</h3>
            <p>
                {{ i18n.t('ADMINCONSOLE.REPORT.EXPLAIN_PART1') }}
                <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.REPORT.FORUM_HREF')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.REPORT.FORUM') }}
                </a>.
            </p>
            <p>{{ i18n.t('ADMINCONSOLE.REPORT.EXPLAIN_PART2') }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-primary" :disabled="creating" @click="createDiagnosticsReport">
                    {{ i18n.t('ADMINCONSOLE.REPORT.ACTION.GENERATE') }}
                </button>
                <span v-if="creating" class="settings-info-text">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.REPORT.LABEL_PROGRESS') }}
                </span>
            </div>
        </div>
    </div>
</template>
