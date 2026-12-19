<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, inject, ref, watch } from 'vue';
import { dashboardContextKey } from '../context';
import type { WhitelistEntry } from '../types';
import { containsByProperty, ebFilter, getIndexOf, sortByProperty } from '../utils/arrayUtils';
import FilterInput from './FilterInput.vue';
import RichText from './RichText.vue';

const props = defineProps<{
    domains: string[];
    user?: string;
    placeholder: string;
    onUpdate: (domains: string[]) => Promise<unknown> | unknown;
}>();

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const tableData = ref<WhitelistEntry[]>([]);
const searchTerm = ref('');
const updateColumns = ref(0);
const searchProps = ['domain'];

const filteredTableData = computed(() => {
    void updateColumns.value;
    return ebFilter(tableData.value, searchTerm.value, searchProps);
});

function getDomainsAsObjects(domains: string[]): WhitelistEntry[] {
    return (domains || []).map((domain, index) => ({
        domain: String(domain),
        ads: false,
        trackers: false,
        _checked: true,
        id: index
    }));
}

function updateTableData(domains: string[]): void {
    updateTableDataFromEntries(getDomainsAsObjects(domains));
}

function updateTableDataFromEntries(entries: WhitelistEntry[]): void {
    const sorted = sortByProperty(
        entries as unknown as Array<Record<string, unknown>>,
        'domain'
    ) as unknown as WhitelistEntry[];
    tableData.value = sorted.map((entry, index) => ({ ...entry, id: index }));
    updateColumns.value++;
}

watch(() => props.domains, (domains) => {
    updateTableData(domains || []);
}, { immediate: true });

const addDisabled = computed(() =>
    !Array.isArray(tableData.value) ||
    tableData.value.length === 0 ||
    containsByProperty(tableData.value as unknown as Array<Record<string, unknown>>, 'domain', searchTerm.value) ||
    searchTerm.value === '');

function isEntryWhitelisted(entry: WhitelistEntry): boolean {
    return entry._checked === true;
}

function updateFilterlist(): void {
    const domains = tableData.value.filter((entry) => entry._checked).map((entry) => entry.domain);
    void Promise.resolve(props.onUpdate(domains)).catch(() => undefined);
}

function clickOnDomainCheckbox(entry: WhitelistEntry): void {
    const index = getIndexOf(tableData.value as unknown as Array<Record<string, unknown>>, entry as unknown as Record<string, unknown>, 'id');
    if (index > -1) {
        tableData.value[index]._checked = entry._checked;
    }
    updateFilterlist();
    updateColumns.value++;
}

function clearSearchField(): void {
    searchTerm.value = '';
}

function clickAddDomainButton(domain: string): void {
    if (typeof domain !== 'string' || domain === '' ||
        containsByProperty(tableData.value as unknown as Array<Record<string, unknown>>, 'domain', domain)) {
        return;
    }
    tableData.value.push({ id: -1, domain, ads: false, trackers: false, _checked: true });
    updateColumns.value++;
    const checkedDomains = tableData.value.filter((entry) => entry._checked).map((entry) => entry.domain);
    const entriesSnapshot = tableData.value.map((entry) => ({ ...entry }));
    void Promise.resolve(props.onUpdate(checkedDomains))
        .then(() => {
            clearSearchField();
            updateTableDataFromEntries(entriesSnapshot);
        }, () => undefined);
}
</script>

<template>
    <div class="domain-blocklist-table">
        <div class="whitelist-table">
            <div v-if="user !== undefined" class="domain-user-hint">
                <RichText :text="t('DOMAIN_BLOCKLIST.CARD.TABLE.USER_HINT')" /> <b>{{ user }}</b>
            </div>
            <div class="table-body">
                <div
                    v-for="entry in filteredTableData"
                    :key="entry.domain"
                    class="whitelist-entry unselectable"
                    :class="{ selected: entry._checked }"
                >
                    <input
                        v-model="entry._checked"
                        type="checkbox"
                        :aria-label="'Select ' + entry.domain"
                        @change="clickOnDomainCheckbox(entry)"
                    >
                    <span
                        class="truncate domain-entry"
                        :class="{ 'not-whitelisted': !isEntryWhitelisted(entry) }"
                        :title="isEntryWhitelisted(entry) ? entry.domain : t('DOMAIN_BLOCKLIST.CARD.TABLE.MARK_DELETE')"
                    >{{ entry.domain }}</span>
                </div>

                <div v-if="filteredTableData.length === 0" class="whitelist-entry unselectable empty-table-row">
                    <span v-if="searchTerm === ''">{{ t(placeholder) }}</span>
                    <span v-else>{{ t('DOMAIN_BLOCKLIST.CARD.TABLE.EMPTY_FOUND') }}</span>
                </div>
            </div>
        </div>

        <div class="domain-search-row">
            <FilterInput
                v-model="searchTerm"
                :placeholder="t('DOMAIN_BLOCKLIST.CARD.SEARCH_LABEL')"
                icon-path="/img/icons/baseline-add_circle.svg"
                :aria-label="t('DOMAIN_BLOCKLIST.CARD.SEARCH_LABEL')"
                @enter="clickAddDomainButton"
            />
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="addDisabled"
                @click="clickAddDomainButton(searchTerm)"
            >{{ t('SHARED.BUTTON.ADD') }}</button>
        </div>
    </div>
</template>
