<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const diagnosisResult = ref<Array<Record<string, any>>>([]);
const filteredDiagnosisResult = ref<Array<Record<string, any>>>([]);
const selectedExperienceLevel = ref<'NOVICE' | 'EXPERT'>('NOVICE');
const levels: Array<'NOVICE' | 'EXPERT'> = ['NOVICE', 'EXPERT'];
const loading = ref(true);

const rows = computed(() => filteredDiagnosisResult.value);

function filterByLevel(): void {
    filteredDiagnosisResult.value = diagnosisResult.value.filter((entry) =>
        entry.audience === 'EVERYONE' || entry.audience === selectedExperienceLevel.value);
}

function setExperienceLevel(level: 'NOVICE' | 'EXPERT'): void {
    selectedExperienceLevel.value = level;
    filterByLevel();
}

function severityKey(entry: Record<string, any>): string {
    const severity = entry.severity;
    if (severity === 'FAILED_PROBE') {
        return 'ERROR';
    }
    if (severity === 'RECOMMENDATION_NOT_FOLLOWED' || severity === 'ANORMALY') {
        return 'WARNING';
    }
    if (severity === 'HINT') {
        return 'INFO';
    }
    return 'OKAY';
}

function severityIcon(entry: Record<string, any>): string {
    switch (severityKey(entry)) {
        case 'ERROR':
            return '/img/icons/ic_error.svg';
        case 'WARNING':
            return '/img/icons/ic_warning.svg';
        case 'INFO':
            return '/img/icons/ic_info_black.svg';
        default:
            return '/img/icons/ic_check_circle.svg';
    }
}

function severityClass(entry: Record<string, any>): string {
    switch (severityKey(entry)) {
        case 'ERROR':
            return 'settings-status-error';
        case 'WARNING':
            return 'settings-status-warn';
        default:
            return 'settings-status-ok';
    }
}

function showMoreInfo(entry: Record<string, any>): boolean {
    const key = severityKey(entry);
    return key === 'ERROR' || key === 'WARNING' || key === 'INFO';
}

function message(entry: Record<string, any>): string {
    return i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.MESSAGE.' + entry.tag);
}

function runDiagnosis(): void {
    loading.value = true;
    ctx.doctor.runDiagnosis().then((response) => {
        diagnosisResult.value = response.data || [];
        filterByLevel();
    }).catch((response) => {
        ctx.logger.error('Error running diagnosis', response);
    }).finally(() => {
        loading.value = false;
    });
}

onMounted(runDiagnosis);
</script>

<template>
    <div class="settings-child-view settings-doctor-view">
        <HelpIcon template="app/components/doctor/diagnosis/help-doctor.template.html" />
        <h3>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TITLE') }}</h3>
        <div class="settings-language-list">
            <button v-for="level in levels" :key="level" type="button" class="settings-language-option"
                    :class="{ 'lang-selected': level === selectedExperienceLevel }" @click="setExperienceLevel(level)">
                <span>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.LEVEL.' + level) }}</span>
                <img v-if="level === selectedExperienceLevel" class="settings-check-icon" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true">
            </button>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th aria-hidden="true"><img src="/img/icons/ic_doctor.svg" alt="" class="settings-table-header-icon"></th>
                        <th>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.COLUMN.SEVERITY') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.COLUMN.MESSAGE') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="rows.length === 0">
                        <td colspan="3" class="settings-empty">{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.IN_PROGRESS') }}</td>
                    </tr>
                    <tr v-for="(entry, index) in rows" :key="index">
                        <td><img src="/img/icons/ic_doctor.svg" alt="" aria-hidden="true" class="settings-table-icon"></td>
                        <td :title="i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.SEVERITY.' + severityKey(entry))">
                            <img :src="severityIcon(entry)" alt="" aria-hidden="true" class="settings-table-icon" :class="severityClass(entry)">
                        </td>
                        <td>
                            {{ message(entry) }} {{ entry.dynamicInfo }}
                            <a v-if="showMoreInfo(entry)" class="settings-orange-link" :href="'https://eblocker.org/doctor/' + entry.tag"
                               target="_blank" rel="noopener noreferrer">
                                {{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.MESSAGE.MORE_INFO') }}
                            </a>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
