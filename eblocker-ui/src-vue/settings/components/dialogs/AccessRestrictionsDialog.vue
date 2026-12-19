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
const { i18n, resolve, cancel } = useDialog();

const module = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.module || {})));
if (!Array.isArray(module.blacklisted)) {
    module.blacklisted = [];
}
if (!Array.isArray(module.whitelisted)) {
    module.whitelisted = [];
}
const hasExceptions = ref<boolean>(module.whitelisted.some((filter: Record<string, any>) => filter.active));

const activeFilterLists = computed(() => module.accessRestrictionType === 1 ? module.blacklisted : module.whitelisted);
const exceptionFilterLists = computed(() => module.accessRestrictionType === 1 ? module.whitelisted : module.blacklisted);

function sorted(list: Array<Record<string, any>>): Array<Record<string, any>> {
    return list.slice().sort((a, b) => String(a.localizedName || '').localeCompare(String(b.localizedName || '')));
}

function save(): void {
    function filtersSelected(): boolean {
        if (module.accessRestrictionType === 2) {
            return module.whitelisted.some((filter: Record<string, any>) => filter.active);
        }
        return module.blacklisted.some((filter: Record<string, any>) => filter.active);
    }
    if (filtersSelected()) {
        if (!hasExceptions.value || module.accessRestrictionType === 2) {
            if (module.accessRestrictionType === 1) {
                module.whitelisted = [];
            } else {
                module.blacklisted = [];
            }
        }
    }
    resolve(props.entry, module);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.TITLE')" dialog-class="settings-restrictions-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.MAIN_LABEL') }}</span>
                    <select v-model.number="module.accessRestrictionType" class="settings-select">
                        <option :value="1">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.MAIN_1') }}</option>
                        <option v-if="module.whitelisted.length > 0" :value="2">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.MAIN_2') }}</option>
                    </select>
                </label>

                <div class="settings-filter-grid">
                    <label v-for="filter in sorted(activeFilterLists)" :key="String(filter.id)" class="settings-checkbox"
                           :title="filter.localizedDescription || ''">
                        <input v-model="filter.active" type="checkbox">
                        <span>{{ i18n.t(filter.localizedName || filter.customerCreatedName || '') }}</span>
                    </label>
                </div>

                <template v-if="module.accessRestrictionType === 1 && module.whitelisted.length > 0">
                    <label class="settings-checkbox">
                        <input v-model="hasExceptions" type="checkbox">
                        <span>{{ i18n.t(hasExceptions
                            ? 'ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.BLACKLISTED_EXCEPTION_LABEL'
                            : 'ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.NO_EXCEPTION_LABEL') }}</span>
                    </label>
                    <div v-if="hasExceptions" class="settings-filter-grid">
                        <label v-for="filter in sorted(exceptionFilterLists)" :key="String(filter.id)" class="settings-checkbox">
                            <input v-model="filter.active" type="checkbox">
                            <span>{{ i18n.t(filter.localizedName || filter.customerCreatedName || '') }}</span>
                        </label>
                    </div>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_RESTRICTION.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
