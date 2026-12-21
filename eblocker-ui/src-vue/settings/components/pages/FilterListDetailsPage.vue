<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive } from 'vue';
import { settingsContextKey } from '../../context';
import { BLOCKER_TYPE } from '../../services/filters';
import type { BlockerData } from '../../types';

const props = defineProps<{ state?: { name: string } }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const list = reactive<BlockerData>({});
const nameValue = reactive({ value: '' });
const descriptionValue = reactive({ value: '' });
const domainsValue = reactive({ value: '' });
const urlValue = reactive({ value: '' });
const formatValue = reactive({ value: '' });

const isWhitelist = computed(() => {
    const name = props.state ? props.state.name : ctx.router.current.value.name;
    return name === 'whitelistdetails';
});
const prefix = computed(() => isWhitelist.value ? 'WHITELISTS' : 'BLACKLISTS');
const backState = computed(() => isWhitelist.value ? 'whitelists' : 'blacklists');
const isUrlBlocker = computed(() => list.url !== undefined && !list.providedByEblocker);
const editable = computed(() => !list.providedByEblocker);

function formatDomains(domains: unknown): string {
    return typeof domains === 'string' ? domains.split('\n').join(', ') : '';
}

function updateDisplayValues(): void {
    const lang = i18n.locale.value;
    nameValue.value = list.name && typeof list.name === 'object'
        ? (list.name[lang] || list.name.en || '')
        : String(list.name || '');
    descriptionValue.value = list.description && typeof list.description === 'object'
        ? (list.description[lang] || list.description.en || '')
        : String(list.description || '');
    domainsValue.value = formatDomains(list.content);
    urlValue.value = list.url || '';
    formatValue.value = list.format ? i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.' + list.format) : '';
}

function goBack(): void {
    const params = ctx.router.current.value.params.param as Record<string, any> | undefined;
    ctx.router.goToState(backState.value, params && typeof params.getTableData === 'function'
        ? { getTableData: params.getTableData } : undefined);
}

function saveUpdate(): Promise<unknown> {
    return ctx.blockers.updateBlocker(list);
}

function editName(): void {
    if (!editable.value) {
        return;
    }
    const listFilterType = list.filterType || (isWhitelist.value ? 'whitelist' : 'blacklist');
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.' + prefix.value + '.DETAILS.LABEL_NAME',
        value: nameValue.value,
        maxLength: 50,
        minLength: 1,
        uniqueCheck: (value: string) => ctx.filterService.uniqueName(value, list.id, listFilterType),
        okAction: async (value: string) => {
            list.name = { en: value, de: value };
            await saveUpdate();
        }
    }).then((value) => {
        nameValue.value = value;
    }).catch(() => undefined);
}

function editDescription(): void {
    if (!editable.value) {
        return;
    }
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.' + prefix.value + '.DETAILS.LABEL_DESCRIPTION',
        value: descriptionValue.value,
        maxLength: 2048,
        minLength: 0,
        okAction: async (value: string) => {
            list.description = { en: value, de: value };
            await saveUpdate();
        }
    }).then((value) => {
        descriptionValue.value = value;
    }).catch(() => undefined);
}

function editDomains(): void {
    if (!editable.value) {
        return;
    }
    ctx.dialogService.editDomains({
        labelKey: 'ADMINCONSOLE.' + prefix.value + '.DETAILS.LABEL_DOMAINS',
        value: list.content || '',
        maxLength: 2048,
        okAction: async (value: string) => {
            list.content = value;
            await saveUpdate();
        }
    }).then((value) => {
        domainsValue.value = formatDomains(value);
    }).catch(() => undefined);
}

function editUrl(): void {
    if (!editable.value) {
        return;
    }
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.' + prefix.value + '.DETAILS.LABEL_URL',
        value: urlValue.value,
        maxLength: 1024,
        minLength: 1,
        okAction: async (value: string) => {
            list.url = value;
            await saveUpdate();
        }
    }).then((value) => {
        urlValue.value = value;
    }).catch(() => undefined);
}

function editFormat(): void {
    if (!editable.value) {
        return;
    }
    const formats = ctx.blockers.getFormatList(BLOCKER_TYPE.DOMAIN).map((format) => format.key);
    ctx.dialogService.editFormat({
        labelKey: 'ADMINCONSOLE.' + prefix.value + '.DETAILS.LABEL_FORMAT',
        value: String(list.format || formats[0] || 'DOMAINS'),
        formats,
        okAction: async (value: string) => {
            list.format = value;
            await saveUpdate();
        }
    }).then((value) => {
        formatValue.value = i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.' + value);
    }).catch(() => undefined);
}

onMounted(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (!param || !param.entry || typeof param.entry !== 'object') {
        goBack();
        return;
    }
    Object.assign(list, JSON.parse(JSON.stringify(param.entry)));
    updateDisplayValues();
});
</script>

<template>
    <div class="settings-child-view">
        <button type="button" class="eb-button eb-button-flat" @click="goBack">
            &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
        </button>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.' + prefix + '.DETAILS.HEADING') }}</h3>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.' + prefix + '.DETAILS.LABEL_NAME') }}</span>
                    <span class="settings-value">
                        {{ nameValue.value }}
                        <button v-if="editable" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editName">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.' + prefix + '.DETAILS.LABEL_DESCRIPTION') }}</span>
                    <span class="settings-value">
                        {{ descriptionValue.value }}
                        <button v-if="editable" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editDescription">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div v-if="editable && !isUrlBlocker" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.' + prefix + '.DETAILS.LABEL_DOMAINS') }}</span>
                    <span class="settings-value">
                        {{ domainsValue.value }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editDomains">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <template v-if="editable && isUrlBlocker">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.' + prefix + '.DETAILS.LABEL_URL') }}</span>
                        <span class="settings-value">
                            {{ urlValue.value }}
                            <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editUrl">
                                <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                            </button>
                        </span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.' + prefix + '.DETAILS.LABEL_FORMAT') }}</span>
                        <span class="settings-value">
                            {{ formatValue.value }}
                            <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editFormat">
                                <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                            </button>
                        </span>
                    </div>
                </template>
            </div>
        </div>
    </div>
</template>
