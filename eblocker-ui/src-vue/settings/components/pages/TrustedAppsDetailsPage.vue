<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { TrustedAppModule } from '../../types';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const app = reactive<TrustedAppModule>({});
const editMode = ref(false);
const searchTerm = ref('');
const loading = ref(false);
const resetting = ref(false);
const highlightDomain = ref('');

const editable = computed(() => app.builtin !== true);
const domainRows = computed(() => {
    const lines = String(app.domainsIps || '').split('\n').map((line) => line.trim()).filter((line) => line.length > 0);
    const term = searchTerm.value.trim().toLowerCase();
    return lines.map((line, index) => ({ id: index, domainIp: line }))
        .filter((row) => !term || row.domainIp.toLowerCase().includes(term))
        .map((row) => ({ ...row, _checked: false }));
});
const selectedDomains = computed(() => domainRows.value.filter((row) => row._checked));
const showFeedbackButton = computed(() => app.id !== 9997 && (!app.builtin || app.modified === true));
const isShareable = computed(() => typeof app.localizedDescription === 'string' && app.localizedDescription.length > 0);

function goBack(): void {
    ctx.router.goToState('trustedapps');
}

function isDomainHighlighted(domainIp: string): boolean {
    const highlight = highlightDomain.value.trim().toLowerCase();
    if (!highlight) {
        return false;
    }
    const value = String(domainIp || '').trim().toLowerCase();
    if (!value) {
        return false;
    }
    const normalizedValue = value.startsWith('.') ? value.substring(1) : value;
    return normalizedValue === highlight || highlight.endsWith('.' + normalizedValue);
}

function updateData(response: { data?: TrustedAppModule } | TrustedAppModule): void {
    const data = (response as any).data && typeof (response as any).data === 'object'
        ? (response as any).data as TrustedAppModule
        : response as TrustedAppModule;
    Object.assign(app, JSON.parse(JSON.stringify(data)));
}

function saveApp(): Promise<{ data?: TrustedAppModule } | TrustedAppModule> {
    return ctx.trustedApps.parseAndSave(app);
}

function toggleAppModule(): void {
    ctx.trustedApps.toggleAppModule(app).catch(() => {
        app.enabled = !app.enabled;
        ctx.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER');
    });
}

function editName(): void {
    if (!editable.value) {
        return;
    }
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_NAME',
        value: app.name || '',
        maxLength: 50,
        minLength: 1,
        uniqueCheck: (value: string) => ctx.trustedApps.uniqueName(value, app.id),
        okAction: async (value: string) => {
            app.name = value;
            const response = await saveApp();
            updateData(response);
        }
    }).catch(() => undefined);
}

function resetApp(): void {
    const id = app.id;
    if (app.builtin !== true || app.modified !== true || id === undefined || resetting.value) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.RESET_TRUSTED_APP_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.RESET_TRUSTED_APP_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.RESET_TRUSTED_APP_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.RESET_TRUSTED_APP_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        resetting.value = true;
        try {
            await ctx.trustedApps.reset(id);
            const response = await ctx.trustedApps.get(id);
            updateData(response);
        } catch (e) {
            ctx.logger.error('Could not reset trusted app', e);
        } finally {
            resetting.value = false;
        }
    }).catch(() => undefined);
}

function editDescription(): void {
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_DESCRIPTION',
        value: app.localizedDescription || '',
        maxLength: 150,
        minLength: 0,
        okAction: async (value: string) => {
            app.localizedDescription = value;
            const response = await saveApp();
            updateData(response);
        }
    }).catch(() => undefined);
}

function newDomain(): void {
    ctx.dialogService.editDomains({
        titleKey: 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.HEADING_DOMAINS',
        labelKey: 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_DOMAINS',
        value: '',
        maxLength: 2048,
        okAction: async (value: string) => {
            const existing = String(app.domainsIps || '').split('\n');
            const additions = value.split('\n').map((line) => line.trim()).filter((line) => line.length > 0);
            if (additions.some((domain) => existing.indexOf(domain) > -1)) {
                throw { data: value };
            }
            const trimmedExisting = String(app.domainsIps || '').replace(/\n+$/, '');
            app.domainsIps = trimmedExisting.length > 0 ? trimmedExisting + '\n' + additions.join('\n') : additions.join('\n');
            const response = await saveApp();
            updateData(response);
        }
    }).catch(() => undefined);
}

function deleteSelectedDomains(): void {
    const selected = selectedDomains.value;
    if (selected.length === 0) {
        return;
    }
    const toRemove = selected.map((row) => row.domainIp);
    const remaining = String(app.domainsIps || '').split('\n')
        .map((line) => line.trim())
        .filter((line) => line.length > 0 && toRemove.indexOf(line) === -1);
    app.domainsIps = remaining.join('\n');
    saveApp().then((response) => {
        updateData(response);
    }).catch(() => undefined);
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
}

function openFeedback(): void {
    if (!app.localizedDescription) {
        return;
    }
    const subject = 'Suggestion for ' + (app.builtin ? 'existing' : 'new') + ' app: ' + app.name +
        (app.builtin ? ' (ID ' + app.id + ')' : '');
    const description = app.description || {};
    const body = 'Name: ' + app.name +
        '\n\nDescription:\nde: ' + (description.de || '') + '\nen: ' + (description.en || '') +
        '\n\nDomains:\n' + (app.domainsIps || '');
    const link = 'mailto:appfeedback@eblocker.org?subject=' + encodeURIComponent(subject) + '&body=' + encodeURIComponent(body);
    window.open(link, '_self', 'noopener,noreferrer');
}

onMounted(() => {
    const current = ctx.router.current.value;
    const param = current.params.param as Record<string, any> | undefined;
    const query = (current.params.query && typeof current.params.query === 'object')
        ? current.params.query as Record<string, string>
        : (current.query || {});
    if (!param || !param.entry || typeof param.entry !== 'object') {
        goBack();
        return;
    }
    Object.assign(app, JSON.parse(JSON.stringify(param.entry)));
    const highlight = (param && typeof param.highlight === 'string' && param.highlight.length > 0)
        ? param.highlight
        : (query && typeof query.highlight === 'string' ? query.highlight : '');
    highlightDomain.value = highlight;
});
</script>

<template>
    <div class="settings-child-view settings-trusted-app-details">
        <button type="button" class="eb-button eb-button-flat" @click="goBack">
            &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
        </button>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.HEADING') }}</h3>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_NAME') }}</span>
                    <span class="settings-value">
                        {{ app.name }}
                        <button v-if="editable" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editName">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_DESCRIPTION') }}</span>
                    <span class="settings-value">
                        {{ app.localizedDescription }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editDescription">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
            </div>
            <p>
                <template v-if="!app.builtin">{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.USER_DEFINED') }}</template>
                <template v-else>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.BUILTIN') }}</template>
                {{ i18n.t(!app.builtin || !app.modified ? 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.STOP' : 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.AND') }}
                <template v-if="app.builtin && app.modified">{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.MODIFIED') }}</template>
            </p>
            <p v-if="app.modified && app.updatedVersionAvailable" class="settings-warning-text">
                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.UPDATES_MODIFIED') }}
            </p>
            <button v-if="app.builtin === true && app.modified === true" type="button"
                    class="eb-button eb-button-danger-outline" :disabled="resetting" @click="resetApp">
                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.ACTION.RESET') }}
            </button>
            <label class="settings-switch-row">
                <input v-model="app.enabled" type="checkbox" @change="toggleAppModule">
                <span>{{ i18n.t(app.enabled
                    ? 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_MODULE_ENABLED'
                    : 'ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_MODULE_DISABLED') }}</span>
            </label>
        </div>

        <div v-if="showFeedbackButton" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.FEEDBACK.TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.FEEDBACK.TEXT') }}</p>
            <button type="button" class="eb-button eb-button-secondary" :disabled="!isShareable" @click="openFeedback">
                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.FEEDBACK.BUTTON') }}
            </button>
            <p v-if="!isShareable" class="settings-muted">{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.FEEDBACK.MISSING_DESCRIPTION') }}</p>
        </div>

        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_EXCEPTION_LIST') }}</h4>
            <div class="settings-action-bar">
                <div class="settings-action-bar-left">
                    <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newDomain">
                        {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.ACTION.ADD_DOMAIN') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDomains.length === 0" @click="deleteSelectedDomains">
                        {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.ACTION.REMOVE_DOMAIN', { num: selectedDomains.length }) }}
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
                            <th>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.TABLE_DOMAIN.COLUMN.DOMAIN_IP') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-if="domainRows.length === 0">
                            <td :colspan="editMode ? 2 : 1" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.LABEL_MODULE_EMPTY') }}</td>
                        </tr>
                        <tr
                            v-for="row in domainRows"
                            :key="row.id"
                            :class="{ 'ssl-rule-highlight': isDomainHighlighted(row.domainIp) }"
                            :data-highlighted="isDomainHighlighted(row.domainIp) ? 'true' : undefined"
                        >
                            <td v-if="editMode" class="settings-col-check">
                                <input v-model="row._checked" type="checkbox" :aria-label="row.domainIp">
                            </td>
                            <td>{{ row.domainIp }}</td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    </div>
</template>
