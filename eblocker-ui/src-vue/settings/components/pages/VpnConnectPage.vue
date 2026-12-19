<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { VpnProfile } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const profiles = ref<VpnProfile[]>([]);
const loading = ref(false);
const editMode = ref(false);
const searchTerm = ref('');

const filteredProfiles = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return profiles.value;
    }
    return profiles.value.filter((profile) =>
        [profile.name, profile.description].some((value) => String(value || '').toLowerCase().includes(term)));
});

const selectedDeletable = computed(() => filteredProfiles.value.filter((profile) => profile._checked));

function getAllProfiles(): Promise<void> {
    loading.value = true;
    return ctx.vpn.getProfiles().then((response) => {
        profiles.value = (response.data || []).map((profile) => ({ ...profile, _checked: false }));
    }).catch(() => undefined).finally(() => {
        loading.value = false;
    });
}

function newVpnProfile(): void {
    ctx.vpn.createProfile({ enabled: true, temporary: true }).then((response) => {
        const profile = response.data;
        ctx.dialogService.openVpnEdit({ step: 0, profile, requiredFileError: {} }, true, profile, null).then(() => {
            getAllProfiles();
        }).catch((cancelled: VpnProfile) => {
            if (cancelled && cancelled.temporary) {
                ctx.vpn.deleteProfile(cancelled).catch(() => undefined);
            }
        });
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR', error);
    });
}

function openProfile(profile: VpnProfile): void {
    if (editMode.value) {
        return;
    }
    ctx.router.goToState('vpnconnectdetails', { entry: profile });
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        profiles.value.forEach((profile) => {
            profile._checked = false;
        });
    }
}

function deleteSelected(): void {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_VPN_CONNECT_PROFILES_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_VPN_CONNECT_PROFILES_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_VPN_CONNECT_PROFILES_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_VPN_CONNECT_PROFILES_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        for (const profile of selected) {
            try {
                await ctx.vpn.deleteProfile(profile);
            } catch (e) {
                ctx.logger.error('Could not delete VPN profile', e);
            }
        }
        await getAllProfiles();
    }).catch(() => undefined);
}

function onChangeEnabled(profile: VpnProfile): void {
    ctx.vpn.updateProfile(profile).catch((error) => {
        profile.enabled = !profile.enabled;
        ctx.notifications.error('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR', error);
    });
}

onMounted(getAllProfiles);
</script>

<template>
    <div class="settings-child-view settings-vpn-connect">
        <HelpIcon template="app/components/ipAnon/vpn/help-vpn.template.html" />
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newVpnProfile">
                    {{ i18n.t('ADMINCONSOLE.VPN_CONNECT.ACTION.ADD_BUTTON') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                    {{ i18n.t('ADMINCONSOLE.VPN_CONNECT.ACTION.REMOVE', { num: selectedDeletable.length }) }}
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
                        <th aria-hidden="true"><img src="/img/icons/ic_security_black_outline.svg" alt="" class="settings-table-header-icon"></th>
                        <th>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.TABLE.COLUMN.NAME') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.TABLE.COLUMN.DESCRIPTION') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredProfiles.length === 0 && !loading">
                        <td :colspan="editMode ? 4 : 3" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="profile in filteredProfiles" :key="String(profile.id)" class="settings-clickable-row" @click="openProfile(profile)">
                        <td v-if="editMode" class="settings-col-check" @click.stop>
                            <input v-model="profile._checked" type="checkbox" :aria-label="profile.name">
                        </td>
                        <td @click.stop>
                            <input type="checkbox" :checked="profile.enabled === true" :aria-label="profile.name"
                                   @change="profile.enabled = !profile.enabled; onChangeEnabled(profile)">
                        </td>
                        <td>
                            <img src="/img/icons/ic_security_black_outline.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': profile.enabled }">
                            {{ profile.name || '-' }}
                        </td>
                        <td>{{ profile.description }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
