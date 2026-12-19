<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const dialogProps = props.entry.props.dialog || {};
const profile = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.profile || dialogProps.profile || {})));
if (!profile.loginCredentials) {
    profile.loginCredentials = {};
}
const isProfileNew = props.entry.props.isProfileNew === true;
const step = ref(0);
const parsedOptions = ref<Record<string, any> | null>(props.entry.props.parsedOptions || dialogProps.parsedOptions || null);
const uploading = ref(false);
const uploadingOption = ref('');
const requiredFileError = reactive<Record<string, boolean>>({});
const error = ref('');
const saving = ref(false);
const maxSteps = 4;

const configurationComplete = computed(() => {
    if (!parsedOptions.value) {
        return false;
    }
    const requiredFiles = parsedOptions.value.requiredFiles as Array<Record<string, any>> | undefined;
    const filesOk = !requiredFiles || !requiredFiles.some((file) => !file.uploaded || requiredFileError[file.option]);
    const validation = parsedOptions.value.validationErrors as unknown[] | undefined;
    const validationOk = !validation || validation.length === 0;
    return filesOk && validationOk;
});
const requiredFiles = computed(() => {
    const files = parsedOptions.value && parsedOptions.value.requiredFiles;
    return Array.isArray(files) ? files as Array<Record<string, any>> : [];
});
const activeOptions = computed(() => {
    const options = parsedOptions.value && parsedOptions.value.options;
    return Array.isArray(options) ? options as Array<Record<string, any>> : [];
});

function readFile(file: File): Promise<Blob | ArrayBuffer | string> {
    if (typeof file.arrayBuffer === 'function') {
        return file.arrayBuffer();
    }
    if (typeof (file as any).text === 'function') {
        return (file as any).text();
    }
    return Promise.resolve(file);
}

async function uploadConfig(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files && input.files[0];
    if (!file) {
        return;
    }
    error.value = '';
    uploading.value = true;
    try {
        const content = await readFile(file);
        const response = await ctx.vpn.uploadProfileConfig(profile as any, content);
        parsedOptions.value = response.data || null;
        await reloadProfile();
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        uploading.value = false;
    }
}

async function uploadOption(option: Record<string, any>, event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files && input.files[0];
    if (!file) {
        return;
    }
    uploadingOption.value = option.option;
    error.value = '';
    try {
        const content = await readFile(file);
        const response = await ctx.vpn.uploadProfileConfigOption(profile as any, option.option, content);
        requiredFileError[option.option] = false;
        parsedOptions.value = response.data || null;
        await reloadProfile();
    } catch (e: any) {
        if (e && e.status === 400) {
            requiredFileError[option.option] = true;
        }
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        uploadingOption.value = '';
    }
}

async function reloadProfile(): Promise<void> {
    try {
        const response = await ctx.vpn.getProfile(profile as any);
        if (response.data) {
            Object.assign(profile, response.data);
        }
    } catch (e) {
        // keep local profile
    }
}

async function save(): Promise<void> {
    error.value = '';
    if (!profile.name || String(profile.name).trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.ERROR.NAME_REQUIRED');
        return;
    }
    if (saving.value) {
        return;
    }
    saving.value = true;
    try {
        profile.temporary = false;
        if (profile.keepAliveMode === undefined) {
            profile.keepAliveMode = profile.keepAlivePingEnabled ? 'OPENVPN_REMOTE' : 'DISABLED';
        }
        const response = await ctx.vpn.updateProfile(profile as any);
        resolve(props.entry, response.data || profile);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        saving.value = false;
    }
}

onMounted(() => {
    if (configurationComplete.value) {
        // stay on step 0; user may proceed
    }
});

function nextStep(): void {
    if (step.value < maxSteps - 1) {
        if (step.value === 0 && parsedOptions.value && !configurationComplete.value) {
            return;
        }
        if (step.value === 1 && !configurationComplete.value) {
            return;
        }
        step.value++;
    }
}

function prevStep(): void {
    if (step.value > 0) {
        step.value--;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TITLE_NEW')" dialog-class="settings-vpn-dialog" @dismiss="cancel(entry, profile)">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">
                {{ i18n.t(isProfileNew ? 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TITLE_NEW' : 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TITLE_EDIT') }}
            </h2>
            <div class="settings-dialog-tabs">
                <span class="settings-dialog-tab" :class="{ active: step === 0 }">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_1.SELECT_SERVICE') }}</span>
                <span class="settings-dialog-tab" :class="{ active: step === 1 }">2</span>
                <span class="settings-dialog-tab" :class="{ active: step === 2 }">3</span>
                <span class="settings-dialog-tab" :class="{ active: step === 3 }">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.FINALIZE') }}</span>
            </div>
            <div class="settings-dialog-content">
                <template v-if="step === 0">
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_1.SELECT_SERVICE_TEXT_1') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_1.SELECT_SERVICE_TEXT_2') }}</p>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.UPLOAD_CONFIG') }}</span>
                        <input class="settings-input" type="file" accept=".ovpn,text/plain" :disabled="uploading" @change="uploadConfig">
                    </label>
                    <p v-if="uploading" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.UPLOAD_TEXT_1') }}<span class="eb-spinner eb-spinner-small" aria-hidden="true"></span></p>
                    <p v-if="parsedOptions && !configurationComplete" class="settings-warning-text">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.REQUIRED_FILES_TEXT') }}
                    </p>
                    <div v-if="parsedOptions && parsedOptions.validationErrors && parsedOptions.validationErrors.length > 0" class="settings-field-error">
                        <p v-for="(err, index) in parsedOptions.validationErrors" :key="index">{{ typeof err === 'string' ? err : err.message || JSON.stringify(err) }}</p>
                    </div>
                </template>
                <template v-else-if="step === 1">
                    <h3>{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.REQUIRED_FILES_HEADER') }}</h3>
                    <div v-if="requiredFiles.length === 0">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.REQUIRED_FILES_TEXT') }}</div>
                    <div v-for="file in requiredFiles" :key="file.option" class="settings-vpn-file-row">
                        <span>{{ file.option }}</span>
                        <span>{{ i18n.t(file.uploaded && !requiredFileError[file.option]
                            ? 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.REQUIRED_FILE_STATUS_OK'
                            : 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_2.REQUIRED_FILE_STATUS_MISSING') }}</span>
                        <input type="file" :disabled="uploadingOption === file.option" @change="uploadOption(file, $event)">
                    </div>
                    <h3>{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_3.ACTIVE_OPTIONS_HEADER') }}</h3>
                    <ul v-if="activeOptions.length > 0">
                        <li v-for="(option, index) in activeOptions" :key="index">{{ option.line || option.option }}</li>
                    </ul>
                    <p v-else class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_3.ACTIVE_OPTIONS_TEXT') }}</p>
                </template>
                <template v-else-if="step === 2">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_4.CREDENTIALS_USERNAME') }}</span>
                        <input v-model="profile.loginCredentials.username" class="settings-input" type="text" autocomplete="off">
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_4.CREDENTIALS_PASSWORD') }}</span>
                        <input v-model="profile.loginCredentials.password" class="settings-input" type="password" autocomplete="new-password">
                    </label>
                </template>
                <template v-else>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_NAME') }}</span>
                        <input v-model="profile.name" class="settings-input" type="text" maxlength="50" required>
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_DESCRIPTION') }}</span>
                        <input v-model="profile.description" class="settings-input" type="text" maxlength="100">
                    </label>
                    <label class="settings-checkbox">
                        <input v-model="profile.enabled" type="checkbox">
                        <span>{{ i18n.t(profile.enabled ? 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_ENABLED' : 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_DISABLED') }}</span>
                    </label>
                    <label class="settings-checkbox">
                        <input v-model="profile.nameServersEnabled" type="checkbox">
                        <span>{{ i18n.t(profile.nameServersEnabled ? 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_NAME_SERVER_ENABLED' : 'ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_NAME_SERVER_DISABLED') }}</span>
                    </label>
                    <label class="settings-checkbox">
                        <input v-model="profile.keepAlivePingEnabled" type="checkbox">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.TAB_5.VPN_KEEP_ALIVE_PING_ENABLED') }}</span>
                    </label>
                </template>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="saving || uploading" @click="cancel(entry, profile)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.ACTION.CANCEL') }}
                </button>
                <button v-if="step > 0" type="button" class="eb-button eb-button-secondary" :disabled="saving" @click="prevStep">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.PREV') }}
                </button>
                <button v-if="step < maxSteps - 1" type="button" class="eb-button eb-button-primary" @click="nextStep"
                        :disabled="(step === 0 && !!parsedOptions && !configurationComplete) || (step === 1 && !configurationComplete)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.ACTION.NEXT') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-primary" :disabled="saving" @click="save">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.NEW_VPN_CONNECT.ACTION.SAVE') }}
                </button>
            </div>
        </div>
    </DialogFrame>
</template>
