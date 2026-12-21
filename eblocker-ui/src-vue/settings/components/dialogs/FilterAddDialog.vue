<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import { ApiError } from '../../../shared/api/http';
import type { DialogEntry } from '../../dialog';
import { BLOCKER_TYPE } from '../../services/filters';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const mode = ref<'CUSTOM' | 'DOWNLOAD_URL'>('CUSTOM');
const module = props.entry.props.module as Record<string, any>;
const localizedName = ref('');
const localizedDescription = ref('');
const filteredDomains = ref('');
const downloadUrl = ref('');
const formatList = ctx.blockers.getFormatList(BLOCKER_TYPE.DOMAIN);
const format = ref(formatList.length > 0 ? formatList[0].key : 'DOMAINS');
const updates = ref(false);
const error = ref('');
const processing = ref(false);
const filterType = props.entry.props.filterType as string;

const title = computed(() => {
    if (filterType === 'blacklist') {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.TITLE_NEW_BLACKLIST');
    }
    return i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.TITLE_NEW_WHITELIST');
});

async function submit(): Promise<void> {
    error.value = '';
    if (!localizedName.value.trim()) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ERROR.NAME_REQUIRED');
        return;
    }
    if (localizedName.value.length > 50) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ERROR.NAME_TOO_LONG');
        return;
    }
    if (mode.value === 'CUSTOM' && !filteredDomains.value.trim()) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ERROR.DOMAINS_REQUIRED');
        return;
    }
    if (mode.value === 'DOWNLOAD_URL' && !downloadUrl.value.trim()) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ERROR.URL_REQUIRED');
        return;
    }
    if (ctx.filterService && typeof ctx.filterService.uniqueName === 'function') {
        try {
            await ctx.filterService.uniqueName(localizedName.value, undefined, filterType);
        } catch (e) {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ERROR.NAME_NOT_UNIQUE');
            return;
        }
    }
    const isDownload = mode.value === 'DOWNLOAD_URL';
    const blocker = {
        name: { en: localizedName.value, de: localizedName.value },
        description: { en: localizedDescription.value, de: localizedDescription.value },
        category: 'PARENTAL_CONTROL',
        type: BLOCKER_TYPE.DOMAIN,
        providedByEblocker: false,
        enabled: true,
        url: isDownload ? downloadUrl.value : undefined,
        content: isDownload ? undefined : filteredDomains.value,
        filterType,
        format: isDownload ? format.value : 'DOMAINS',
        updateInterval: isDownload && updates.value ? 'DAILY' : 'NEVER'
    };
    processing.value = true;
    try {
        const response = await ctx.blockers.createBlocker(blocker);
        resolve(props.entry, response.data || blocker);
    } catch (e) {
        error.value = i18n.t(e instanceof ApiError && e.status === 409
            ? 'ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ERROR.NAME_NOT_UNIQUE'
            : 'ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="title" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.LABEL_NAME') }}</span>
                    <input v-model="localizedName" class="settings-input" type="text" maxlength="50" required>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.LABEL_DESCRIPTION') }}</span>
                    <input v-model="localizedDescription" class="settings-input" type="text" maxlength="200">
                </label>
                <div class="settings-radio-row">
                    <label class="settings-radio">
                        <input v-model="mode" type="radio" value="CUSTOM">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.OPTION_CUSTOM') }}</span>
                    </label>
                    <label class="settings-radio">
                        <input v-model="mode" type="radio" value="DOWNLOAD_URL">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.OPTION_DOWNLOAD') }}</span>
                    </label>
                </div>
                <template v-if="mode === 'CUSTOM'">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.LABEL_DOMAINS') }}</span>
                        <textarea v-model="filteredDomains" class="settings-input" rows="6" maxlength="2048"></textarea>
                    </label>
                </template>
                <template v-else>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.LABEL_URL') }}</span>
                        <input v-model="downloadUrl" class="settings-input" type="url" maxlength="1024">
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.LABEL_FORMAT') }}</span>
                        <select v-model="format" class="settings-select">
                            <option v-for="item in formatList" :key="item.key" :value="item.key">
                                {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.' + item.key) }}
                            </option>
                        </select>
                    </label>
                    <label class="settings-checkbox">
                        <input v-model="updates" type="checkbox">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.LABEL.UPDATES') }}</span>
                    </label>
                </template>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_FILTERLIST.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
