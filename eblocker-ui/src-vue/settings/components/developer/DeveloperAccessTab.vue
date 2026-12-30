<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    DEVELOPER_ERROR_PREFIX,
    developerErrorKey,
    isValidSshKeyLine,
    type DeveloperSshKey
} from '../../services/developer';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const emit = defineEmits<{ (e: 'open-console'): void }>();

const password = ref('');
const passwordConfirm = ref('');
const passwordBusy = ref(false);
const passwordError = ref('');
const passwordSaved = ref(false);

const statusRootPasswordSet = ref(ctx.developer.state.rootPasswordSet === true);
const statusSshKeyCount = ref(ctx.developer.state.sshKeyCount || 0);
const statusSshRunning = ref(ctx.developer.state.sshRunning === true);

const sshEnabled = ref(ctx.developer.state.sshEnabled === true);
const sshBusy = ref(false);
const sshError = ref('');

const keys = ref<DeveloperSshKey[]>([]);
const keysLoading = ref(true);
const keysLoaded = ref(false);
const keysBusy = ref(false);
const keysError = ref('');
const keyInput = ref('');
const keyError = ref('');
const keyNotice = ref('');
const keysReady = computed(() => keysLoaded.value && !keysLoading.value && keysError.value === '');

const rootPasswordSet = computed(() =>
    statusRootPasswordSet.value || ctx.developer.state.rootPasswordSet === true);
const sshKeyCount = computed(() =>
    Math.max(statusSshKeyCount.value, ctx.developer.state.sshKeyCount || 0));
const credentialsAvailable = computed(() =>
    rootPasswordSet.value || keys.value.length > 0 || sshKeyCount.value > 0);
const sshToggleDisabled = computed(() =>
    sshBusy.value || (!sshEnabled.value && !credentialsAvailable.value));

async function refreshStatus(): Promise<void> {
    const response = await ctx.developer.getStatus();
    const data = response && response.data ? response.data : {} as Record<string, unknown>;
    if (typeof data.rootPasswordSet === 'boolean') {
        statusRootPasswordSet.value = data.rootPasswordSet;
    }
    if (typeof data.sshKeyCount === 'number' && Number.isFinite(data.sshKeyCount)) {
        statusSshKeyCount.value = data.sshKeyCount;
    }
    if (typeof data.sshRunning === 'boolean') {
        statusSshRunning.value = data.sshRunning;
    }
    if (typeof data.sshEnabled === 'boolean' && !sshBusy.value) {
        sshEnabled.value = data.sshEnabled;
    }
}

async function loadSshState(): Promise<void> {
    try {
        const response = await ctx.developer.getSshState();
        const enabled = response && response.data ? response.data.enabled === true : false;
        if (!sshBusy.value) {
            sshEnabled.value = enabled;
        }
    } catch (error) {
        sshError.value = developerErrorKey(error);
    }
}

async function loadKeys(): Promise<void> {
    keysLoading.value = true;
    keysLoaded.value = false;
    keysError.value = '';
    try {
        const response = await ctx.developer.getSshKeys();
        keys.value = response && Array.isArray(response.data) ? response.data : [];
        keysLoaded.value = true;
    } catch (error) {
        keysError.value = developerErrorKey(error);
    } finally {
        keysLoading.value = false;
    }
}

async function submitPassword(): Promise<void> {
    if (passwordBusy.value) {
        return;
    }
    passwordError.value = '';
    passwordSaved.value = false;
    const submitted = password.value;
    if (submitted.length < 8) {
        passwordError.value = DEVELOPER_ERROR_PREFIX + 'PASSWORD_TOO_SHORT';
        return;
    }
    if (submitted !== passwordConfirm.value) {
        passwordError.value = 'ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_MISMATCH';
        return;
    }
    passwordBusy.value = true;
    password.value = '';
    passwordConfirm.value = '';
    try {
        await ctx.developer.setRootPassword(submitted);
        statusRootPasswordSet.value = true;
        passwordSaved.value = true;
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_SAVED');
        await refreshStatus().catch(() => undefined);
    } catch (error) {
        const key = developerErrorKey(error);
        passwordError.value = key;
        ctx.notifications.error(key);
    } finally {
        passwordBusy.value = false;
    }
}

async function onSshToggle(event: Event): Promise<void> {
    const target = event.target as HTMLInputElement | null;
    if (!target || sshBusy.value) {
        return;
    }
    const requested = target.checked;
    if (requested && !credentialsAvailable.value) {
        target.checked = sshEnabled.value;
        sshError.value = 'ADMINCONSOLE.DEVELOPER.ERROR.CREDENTIALS_REQUIRED';
        return;
    }
    sshBusy.value = true;
    sshError.value = '';
    try {
        const response = await ctx.developer.setSshState(requested);
        sshEnabled.value = response && response.data ? response.data.enabled === true : requested;
        target.checked = sshEnabled.value;
        ctx.notifications.info(sshEnabled.value
            ? 'ADMINCONSOLE.DEVELOPER.ACCESS.SSH_ENABLED_NOTIFICATION'
            : 'ADMINCONSOLE.DEVELOPER.ACCESS.SSH_DISABLED_NOTIFICATION');
        await refreshStatus().catch(() => undefined);
    } catch (error) {
        const key = developerErrorKey(error);
        sshError.value = key;
        target.checked = sshEnabled.value;
        ctx.notifications.error(key);
    } finally {
        sshBusy.value = false;
    }
}

async function addKey(): Promise<void> {
    if (keysBusy.value || !keysReady.value) {
        return;
    }
    keyError.value = '';
    keyNotice.value = '';
    const line = keyInput.value.trim();
    if (line.length === 0) {
        keyError.value = 'ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_REQUIRED';
        return;
    }
    if (!isValidSshKeyLine(line)) {
        keyError.value = DEVELOPER_ERROR_PREFIX + 'INVALID_SSH_KEY';
        return;
    }
    keysBusy.value = true;
    try {
        const existing = keys.value.map((entry) => entry.key);
        const response = await ctx.developer.setSshKeys([...existing, line]);
        keys.value = response && Array.isArray(response.data) ? response.data : [];
        statusSshKeyCount.value = keys.value.length;
        keyInput.value = '';
        keyNotice.value = 'ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_ADDED';
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_ADDED');
        await refreshStatus().catch(() => undefined);
    } catch (error) {
        const key = developerErrorKey(error);
        keyError.value = key;
        ctx.notifications.error(key);
    } finally {
        keysBusy.value = false;
    }
}

async function removeKey(entry: DeveloperSshKey): Promise<void> {
    if (keysBusy.value || !keysReady.value) {
        return;
    }
    keyError.value = '';
    keyNotice.value = '';
    keysBusy.value = true;
    try {
        const remaining = keys.value
            .filter((candidate) => candidate.key !== entry.key)
            .map((candidate) => candidate.key);
        const response = await ctx.developer.setSshKeys(remaining);
        keys.value = response && Array.isArray(response.data) ? response.data : [];
        statusSshKeyCount.value = keys.value.length;
        keyNotice.value = 'ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_REMOVED';
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_REMOVED');
        await refreshStatus().catch(() => undefined);
    } catch (error) {
        const key = developerErrorKey(error);
        keyError.value = key;
        ctx.notifications.error(key);
    } finally {
        keysBusy.value = false;
    }
}

onMounted(() => {
    void refreshStatus().catch(() => undefined);
    void loadSshState();
    void loadKeys();
});
</script>

<template>
    <div class="settings-developer-access settings-developer-tab">
        <div class="config-frame settings-developer-password-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_HELP') }}</p>
            <p class="settings-developer-password-status" role="status">
                {{ rootPasswordSet
                    ? i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_SET')
                    : i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_NOT_SET') }}
            </p>
            <form class="settings-developer-form settings-developer-password-form" novalidate @submit.prevent="submitPassword">
                <label class="settings-field" for="developer-root-password">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_LABEL') }}</span>
                    <input
                        id="developer-root-password"
                        v-model="password"
                        name="rootPassword"
                        class="settings-input"
                        type="password"
                        autocomplete="new-password"
                        :aria-invalid="passwordError !== ''"
                    >
                </label>
                <label class="settings-field" for="developer-root-password-confirm">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_CONFIRM_LABEL') }}</span>
                    <input
                        id="developer-root-password-confirm"
                        v-model="passwordConfirm"
                        name="rootPasswordConfirm"
                        class="settings-input"
                        type="password"
                        autocomplete="new-password"
                        :aria-invalid="passwordError !== ''"
                    >
                </label>
                <p v-if="passwordError" class="settings-field-error" role="alert">{{ i18n.t(passwordError) }}</p>
                <p v-if="passwordSaved" class="settings-success-text" role="status">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_SAVED') }}
                </p>
                <div class="settings-inline-actions">
                    <button type="submit" class="eb-button eb-button-primary" :disabled="passwordBusy">
                        {{ passwordBusy
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_SAVING')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_SAVE') }}
                    </button>
                </div>
            </form>
        </div>

        <div class="config-frame settings-developer-ssh-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_TITLE') }}</h4>
            <p class="settings-developer-ssh-status" role="status">
                {{ sshEnabled
                    ? i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_ENABLED_STATUS')
                    : i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_DISABLED_STATUS') }}
                {{ statusSshRunning
                    ? i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_RUNNING')
                    : i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_NOT_RUNNING') }}
            </p>
            <label class="settings-field settings-field-inline" for="developer-ssh-enabled">
                <input
                    id="developer-ssh-enabled"
                    name="sshEnabled"
                    type="checkbox"
                    :checked="sshEnabled"
                    :disabled="sshToggleDisabled"
                    :aria-describedby="!credentialsAvailable ? 'developer-ssh-credentials-hint' : undefined"
                    @change="onSshToggle"
                >
                <span>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_ENABLE_LABEL') }}</span>
            </label>
            <p v-if="!credentialsAvailable" id="developer-ssh-credentials-hint" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_CREDENTIALS_HINT') }}
            </p>
            <p v-if="sshError" class="settings-field-error" role="alert">{{ i18n.t(sshError) }}</p>
        </div>

        <div class="config-frame settings-developer-ssh-keys-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEYS_TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEYS_HELP') }}</p>
            <p v-if="keysLoading" class="settings-info-text" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.COMMON.LOADING') }}
            </p>
            <p v-else-if="keys.length === 0" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEYS_EMPTY') }}
            </p>
            <div v-else class="settings-table-scroll">
                <table class="settings-table settings-table-compact settings-developer-keys-table">
                    <thead>
                        <tr>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_COL_TYPE') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_COL_COMMENT') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_COL_FINGERPRINT') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_COL_ACTIONS') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="entry in keys" :key="entry.key">
                            <td><code>{{ entry.type }}</code></td>
                            <td>{{ entry.comment || '-' }}</td>
                            <td class="settings-break">{{ entry.fingerprint }}</td>
                            <td>
                                <button
                                    type="button"
                                    class="eb-button eb-button-danger-outline"
                                    :disabled="keysBusy || !keysReady"
                                    @click="removeKey(entry)"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_REMOVE') }}
                                </button>
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
            <p v-if="keysError" class="settings-field-error" role="alert">{{ i18n.t(keysError) }}</p>
            <form class="settings-developer-form settings-developer-key-form" novalidate @submit.prevent="addKey">
                <label class="settings-field" for="developer-ssh-key">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_LABEL') }}</span>
                    <textarea
                        id="developer-ssh-key"
                        v-model="keyInput"
                        name="sshKey"
                        class="settings-input"
                        rows="2"
                        autocomplete="off"
                        spellcheck="false"
                        :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_PLACEHOLDER')"
                        :aria-invalid="keyError !== ''"
                        :disabled="!keysReady"
                    ></textarea>
                </label>
                <p v-if="keyError" class="settings-field-error" role="alert">{{ i18n.t(keyError) }}</p>
                <p v-if="keyNotice" class="settings-success-text" role="status">{{ i18n.t(keyNotice) }}</p>
                <div class="settings-inline-actions">
                    <button type="submit" class="eb-button eb-button-primary" :disabled="keysBusy || !keysReady">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_ADD') }}
                    </button>
                </div>
            </form>
        </div>

        <div class="config-frame settings-developer-console-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.CONSOLE_TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.CONSOLE_HELP') }}</p>
            <button type="button" class="eb-button eb-button-primary" @click="emit('open-console')">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.OPEN_CONSOLE') }}
            </button>
        </div>
    </div>
</template>

<style scoped>
.settings-developer-tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
}

.settings-developer-password-form {
    max-width: 460px;
}

.settings-developer-keys-table {
    margin-bottom: 12px;
}

.settings-developer-keys-table code {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.85rem;
}
</style>
