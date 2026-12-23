<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const blockerList = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.blockerList || {})));
const readOnly = blockerList.providedByEblocker === true;
const isProcessing = props.entry.props.isProcessing === true;
const formatList = (props.entry.props.formatList || []) as Array<{ key: string }>;
const name = ref(blockerList.name && typeof blockerList.name === 'object'
    ? (blockerList.name[i18n.locale.value] || blockerList.name.en || '')
    : (typeof blockerList.name === 'string' ? blockerList.name : ''));
const isDownload = ref(blockerList.url !== undefined);
const url = ref(blockerList.url || '');
const content = ref(blockerList.content || '');
const isContentList = computed(() => blockerList.category === 'CONTENT' ||
    (formatList.length === 1 && formatList[0].key === 'EASYLIST'));
const defaultFormat = isDownload.value
    ? (formatList.length > 0 ? formatList[0].key : '')
    : (formatList.some((item) => item.key === 'DOMAINS') ? 'DOMAINS' : (formatList.length > 0 ? formatList[0].key : ''));
const format = ref(isContentList.value ? 'EASYLIST' : (blockerList.format || defaultFormat));
const updates = ref(blockerList.updateInterval === 'DAILY');
const error = ref('');
const loading = ref(false);
const isEdit = props.entry.props.edit === true;

const title = computed(() => i18n.t(isEdit
    ? 'ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.TITLE_EDIT'
    : 'ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.TITLE', {
    name: props.entry.props.blockerName || ''
}));

async function save(): Promise<void> {
    error.value = '';
    if (readOnly || isProcessing) {
        return;
    }
    if (!name.value.trim()) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.NAME_REQUIRED');
        return;
    }
    if (name.value.length > 32) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.NAME_TOO_LONG');
        return;
    }
    if (isDownload.value && !url.value.trim()) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.URL_REQUIRED');
        return;
    }
    if (!isDownload.value && !content.value.trim()) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.CONTENT_REQUIRED');
        return;
    }
    blockerList.name = { de: name.value, en: name.value };
    if (isDownload.value) {
        blockerList.url = url.value;
        blockerList.updateInterval = updates.value ? 'DAILY' : 'NEVER';
        delete blockerList.content;
    } else {
        blockerList.content = content.value;
        delete blockerList.url;
        delete blockerList.updateInterval;
    }
    blockerList.format = isContentList.value ? 'EASYLIST' : format.value;
    loading.value = true;
    try {
        const result = typeof props.entry.props.okAction === 'function'
            ? await props.entry.props.okAction(blockerList)
            : blockerList;
        resolve(props.entry, result);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        loading.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="title" dialog-class="settings-blocker-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">{{ title }} – {{ props.entry.props.blockerName }}</h2>
            <div class="settings-dialog-content">
                <p v-if="isProcessing || readOnly" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.INFO.READ_ONLY') }}</p>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.NAME') }}</span>
                    <input v-model="name" class="settings-input" type="text" maxlength="32" :disabled="readOnly || isProcessing">
                </label>
                <div class="settings-radio-row">
                    <label class="settings-radio">
                        <input v-model="isDownload" type="radio" :value="true" :disabled="readOnly || isProcessing">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.TYPE.DOWNLOAD') }}</span>
                    </label>
                    <label class="settings-radio">
                        <input v-model="isDownload" type="radio" :value="false" :disabled="readOnly || isProcessing">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.TYPE.CUSTOM') }}</span>
                    </label>
                </div>
                <template v-if="isDownload">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.URL') }}</span>
                        <input v-model="url" class="settings-input" type="url" maxlength="2048" :disabled="readOnly || isProcessing">
                    </label>
                    <label class="settings-checkbox">
                        <input v-model="updates" type="checkbox" :disabled="readOnly || isProcessing">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.UPDATES') }}</span>
                    </label>
                </template>
                <label v-else class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.CONTENT') }}</span>
                    <textarea v-model="content" class="settings-input" rows="8" :disabled="readOnly || isProcessing"></textarea>
                </label>
                <div v-if="isContentList" class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.FORMAT') }}</span>
                    <strong>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.EASYLIST') }}</strong>
                </div>
                <label v-else class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.FORMAT') }}</span>
                    <select v-model="format" class="settings-select" :disabled="readOnly || isProcessing">
                        <option v-for="item in formatList" :key="item.key" :value="item.key">
                            {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.' + item.key) }}
                        </option>
                    </select>
                </label>
                <p v-if="isContentList" class="settings-info-text">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.INFO.CONTENT_RULES') }}
                </p>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="loading" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="loading || readOnly || isProcessing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
