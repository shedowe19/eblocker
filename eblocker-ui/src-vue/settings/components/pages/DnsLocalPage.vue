<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { ipAddressSortKey } from '../../services/utils';
import { useTableSort } from '../../utils/tableSort';
import type { DnsRecord } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const records = ref<Record<string, DnsRecord>>({});
const tableData = ref<DnsRecord[]>([]);
const searchTerm = ref('');
const editMode = ref(false);
const loading = ref(false);
const featureToggleIp6 = ref(false);

const filteredData = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return tableData.value;
    }
    return tableData.value.filter((entry) =>
        [entry.name, entry.ipAddress, entry.ip6Address].some((value) => String(value || '').toLowerCase().includes(term)));
});

type DnsLocalSortKey = 'name' | 'ipAddress' | 'ip6Address';
const tableSort = useTableSort<DnsLocalSortKey>();
const sortedData = computed(() => tableSort.sortRows(filteredData.value, (entry, key) => {
    if (key === 'name') {
        return entry.name;
    }
    return ipAddressSortKey(String(entry[key] || ''));
}));

function isDeletable(entry: DnsRecord): boolean {
    return entry.builtin !== true;
}

function selectedDeletable(): DnsRecord[] {
    return filteredData.value.filter((entry) => entry._checked && isDeletable(entry));
}

function setRecordsAndUpdateTable(updated: Record<string, DnsRecord>): void {
    records.value = updated;
    const rows: DnsRecord[] = [];
    Object.keys(updated).forEach((name) => {
        rows.push({ ...updated[name], _checked: false });
    });
    tableData.value = rows;
}

function loadDnsRecords(): Promise<void> {
    return ctx.dns.loadDnsRecords().then((loaded) => {
        setRecordsAndUpdateTable(loaded);
    }).catch(() => undefined);
}

function isRecordNotUnique(name: string): boolean {
    const candidate = String(name ?? '').trim();
    if (!candidate) {
        return false;
    }
    return Object.keys(records.value).some((existing) => existing.trim() === candidate);
}

async function saveDnsRecord(working: DnsRecord, record: DnsRecord): Promise<Record<string, DnsRecord>> {
    const candidate: Record<string, DnsRecord> = { ...records.value };
    if (record.name && working.name && working.name !== record.name) {
        delete candidate[record.name];
    }
    if (working.name) {
        candidate[working.name] = { ...working };
    }
    try {
        const saved = await ctx.dns.saveDnsRecords(candidate);
        setRecordsAndUpdateTable(saved);
        return saved;
    } catch (e) {
        ctx.logger.error('Could not save DNS records', e);
        throw e;
    }
}

function newLocalDnsEntry(): void {
    ctx.dialogService.openDnsRecord({
        record: {},
        isNotUnique: isRecordNotUnique,
        save: saveDnsRecord,
        ip6FeatureEnabled: featureToggleIp6.value
    }).catch(() => undefined);
}

function editEntry(entry: DnsRecord): void {
    if (entry.builtin) {
        return;
    }
    ctx.dialogService.openDnsRecord({
        record: JSON.parse(JSON.stringify(entry)),
        isNotUnique: isRecordNotUnique,
        save: saveDnsRecord,
        ip6FeatureEnabled: featureToggleIp6.value
    }).catch(() => undefined);
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        tableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

function bulkDelete(): void {
    const values = selectedDeletable();
    if (values.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_LOCAL_DNS_ENTRY_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_LOCAL_DNS_ENTRY_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_LOCAL_DNS_ENTRY_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_LOCAL_DNS_ENTRY_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        const candidate: Record<string, DnsRecord> = { ...records.value };
        values.forEach((entry) => {
            if (!entry.builtin && entry.name) {
                delete candidate[entry.name];
            }
        });
        try {
            const saved = await ctx.dns.saveDnsRecords(candidate);
            setRecordsAndUpdateTable(saved);
        } catch (e) {
            ctx.logger.error('Could not save DNS records', e);
            ctx.notifications.error('ADMINCONSOLE.DNS_LOCAL.NOTIFICATION.ERROR_SAVE', e);
        }
    }).catch(() => undefined);
}

onMounted(() => {
    loading.value = true;
    ctx.featureToggle.isFeatureEnabled('ip6').then((response) => {
        featureToggleIp6.value = response.data === true;
    }).catch(() => undefined);
    loadDnsRecords().finally(() => {
        loading.value = false;
    });
});
</script>

<template>
    <div class="settings-child-view settings-dns-local">
        <HelpIcon template="app/components/dns/local/help-dns-local.template.html" />
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newLocalDnsEntry">
                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL.ACTION.ADD') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable().length === 0" @click="bulkDelete">
                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL.ACTION.REMOVE', { num: selectedDeletable().length }) }}
                </button>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-action-bar-search">
                <input v-model="searchTerm" class="settings-input settings-input-search" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </div>
            <button type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
            </button>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
                        <th aria-hidden="true"></th>
                        <th @click.self="tableSort.changeOrder('name')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('name')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('name')">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL.TABLE.COLUMN.NAME') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('name') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('ipAddress')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('ipAddress')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('ipAddress')">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL.TABLE.COLUMN.IP4') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('ipAddress') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('ip6Address')" v-if="featureToggleIp6" class="settings-sort-header" :aria-sort="tableSort.ariaSort('ip6Address')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('ip6Address')">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL.TABLE.COLUMN.IP6') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('ip6Address') }}</span>
                            </button>
                        </th>
                        <th></th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredData.length === 0 && !loading">
                        <td :colspan="featureToggleIp6 ? 6 : 5" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="entry in sortedData" :key="String(entry.name)">
                        <td v-if="editMode" class="settings-col-check">
                            <input v-model="entry._checked" type="checkbox" :disabled="!isDeletable(entry)" :aria-label="entry.name">
                        </td>
                        <td>
                            <img src="/img/icons/ic_dns_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': !entry.builtin }"
                                 :title="i18n.t(entry.builtin ? 'ADMINCONSOLE.DNS_LOCAL.TOOLTIP.LOCAL_BUILTIN' : 'ADMINCONSOLE.DNS_LOCAL.TOOLTIP.LOCAL_CUSTOM')">
                        </td>
                        <td>{{ entry.name }}</td>
                        <td>{{ entry.ipAddress }}</td>
                        <td v-if="featureToggleIp6">{{ entry.ip6Address }}</td>
                        <td>
                            <button v-if="!entry.builtin && !editMode" type="button" class="settings-icon-button" :aria-label="i18n.t('ADMINCONSOLE.DNS_LOCAL.TOOLTIP.EDIT')" @click="editEntry(entry)">
                                <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                            </button>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
