<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import type { TorCountry } from '../../types';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const selected = ref<string[]>(Array.isArray(props.entry.props.selectedList) ? [...props.entry.props.selectedList] : []);
const allCountries = (props.entry.props.countryList || []) as TorCountry[];
const search = ref('');
const error = ref('');
const saving = ref(false);

const available = computed(() => allCountries
    .filter((country) => selected.value.indexOf(country.code) < 0)
    .filter((country) => !search.value || country.name.toLowerCase().includes(search.value.toLowerCase())));
const filteredAll = computed(() => allCountries
    .filter((country) => !search.value || country.name.toLowerCase().includes(search.value.toLowerCase())));
const checked = ref<Record<string, boolean>>({});

function selectAll(): void {
    filteredAll.value.forEach((country) => {
        checked.value[country.code] = true;
    });
}

function deselectAll(): void {
    filteredAll.value.forEach((country) => {
        checked.value[country.code] = false;
    });
}

function selectedNewCodes(): string[] {
    return filteredAll.value.filter((country) => checked.value[country.code]).map((country) => country.code);
}

async function apply(): Promise<void> {
    const newCodes = selectedNewCodes();
    if (newCodes.length === 0 || saving.value) {
        return;
    }
    const codes = Array.from(new Set([...selected.value, ...newCodes]));
    saving.value = true;
    error.value = '';
    try {
        await ctx.tor.updateSelectedTorExitNodes(codes);
        resolve(props.entry, codes);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.NOTIFICATION.SAVE_ERROR');
    } finally {
        saving.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.TITLE')" dialog-class="settings-tor-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="apply">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <div class="settings-tor-toolbar">
                    <input v-model="search" class="settings-input" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                    <button type="button" class="eb-button eb-button-secondary" @click="selectAll">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.ACTION.SELECT_ALL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="deselectAll">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.ACTION.DESELECT_ALL') }}
                    </button>
                </div>
                <div class="settings-tor-country-list">
                    <label v-for="country in available" :key="country.code" class="settings-checkbox">
                        <input v-model="checked[country.code]" type="checkbox">
                        <span>{{ country.name }}</span>
                    </label>
                    <p v-if="available.length === 0" class="settings-empty">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.EMPTY_LIST') }}</p>
                </div>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="saving" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="saving || selectedNewCodes().length === 0">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.ACTION.APPLY') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
