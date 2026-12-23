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
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { ApiClient, ApiError } from '../../shared/api/http';
import { postParentMessage, type ParentWindowLike } from '../../shared/utils/post-message';
import {
    createPickerSaveTexts,
    parsePickerRuleMessage,
    pickerBrowserLanguage
} from '../utils/pickerSave';

const APP_CONTEXT = 'ADMINCONSOLE';
const TOKEN_PATH = '/api/adminconsole/authentication/token/' + APP_CONTEXT;
const LOGIN_PATH = '/api/adminconsole/authentication/login/' + APP_CONTEXT;
const VALIDATE_PATH = '/api/blockers/element-hiding/validate';
const APPEND_PATH = '/api/blockers/element-hiding/append';

const t = createPickerSaveTexts(pickerBrowserLanguage());

let token: string | undefined;
const api = new ApiClient(() => token);

const rule = ref('');
const password = ref('');
const passwordRequired = ref(false);
const authenticated = ref(false);
const authReady = ref(false);
const checking = ref(false);
const saving = ref(false);
const checked = ref(false);
const duplicate = ref(false);
const saved = ref(false);
const confirmRule = ref(false);
const confirmWide = ref(false);
const matches = ref(-1);
const coverage = ref(0);
const status = ref(t.choose);
const error = ref(false);
const parentOrigin = ref<string | undefined>(undefined);
const parentHostname = ref<string | undefined>(undefined);
let mounted = true;

const needsPassword = computed(() => passwordRequired.value && !authenticated.value);
const canCheck = computed(() => rule.value.length > 0 && authReady.value && !checking.value &&
    !saving.value && (!needsPassword.value || password.value.length > 0));
const canApply = computed(() => checked.value && confirmRule.value && !duplicate.value &&
    !saved.value && !saving.value && !checking.value &&
    (coverage.value <= 50 || confirmWide.value));

function parentWindow(): ParentWindowLike | undefined {
    if (typeof window === 'undefined') {
        return undefined;
    }
    return window as unknown as ParentWindowLike;
}

function notifyParent(message: unknown): void {
    const win = parentWindow();
    if (!win) {
        return;
    }
    postParentMessage(win, message, parentOrigin.value);
}

function resetForNewRule(): void {
    checked.value = false;
    duplicate.value = false;
    saved.value = false;
    confirmRule.value = false;
    confirmWide.value = false;
    error.value = false;
}

function onMessage(event: MessageEvent): void {
    const parsed = parsePickerRuleMessage(event, window.parent);
    if (parsed.status === 'ignore') {
        return;
    }
    if (parsed.status === 'wrong-site') {
        rule.value = '';
        matches.value = -1;
        coverage.value = 0;
        resetForNewRule();
        error.value = true;
        status.value = t.wrongSite;
        return;
    }
    parentOrigin.value = parsed.origin;
    parentHostname.value = parsed.hostname;
    rule.value = parsed.rule;
    matches.value = parsed.matches;
    coverage.value = parsed.coverage;
    resetForNewRule();
    status.value = t.statusCheck;
}

async function loadToken(): Promise<void> {
    try {
        const response = await api.get<{ token?: string; passwordRequired?: boolean }>(TOKEN_PATH, {
            auth: false,
            headers: { appContext: APP_CONTEXT },
            timeoutMs: 5000
        });
        if (!mounted) {
            return;
        }
        if (typeof response.data?.token === 'string') {
            token = response.data.token;
        }
        passwordRequired.value = response.data?.passwordRequired === true;
        authenticated.value = !passwordRequired.value;
        authReady.value = true;
    } catch (e) {
        if (!mounted) {
            return;
        }
        error.value = true;
        status.value = t.authUnavailable;
    }
}

async function loginIfNeeded(): Promise<void> {
    if (authenticated.value) {
        return;
    }
    const response = await api.post<{ token?: string }>(LOGIN_PATH, {
        currentPassword: password.value
    }, {
        auth: false,
        headers: { appContext: APP_CONTEXT },
        timeoutMs: 5000
    });
    if (typeof response.data?.token === 'string') {
        token = response.data.token;
    }
    password.value = '';
    authenticated.value = true;
}

async function check(): Promise<void> {
    if (!canCheck.value) {
        return;
    }
    const checkingRule = rule.value;
    checking.value = true;
    error.value = false;
    checked.value = false;
    confirmRule.value = false;
    confirmWide.value = false;
    duplicate.value = false;
    try {
        await loginIfNeeded();
        const response = await api.post<{ rule?: string; duplicate?: boolean }>(VALIDATE_PATH, {
            rule: checkingRule
        }, { timeoutMs: 10000 });
        if (!mounted || rule.value !== checkingRule) {
            return;
        }
        const normalized = typeof response.data?.rule === 'string' ? response.data.rule : checkingRule;
        const expectedHostname = parentHostname.value;
        if (!expectedHostname || !normalized.startsWith(expectedHostname + '##') ||
                /[\r\n\u2028\u2029]/.test(normalized)) {
            checked.value = false;
            duplicate.value = false;
            error.value = true;
            status.value = t.wrongSite;
            return;
        }
        rule.value = normalized;
        duplicate.value = response.data?.duplicate === true;
        confirmRule.value = false;
        confirmWide.value = false;
        checked.value = !duplicate.value && matches.value === 1;
        if (duplicate.value) {
            error.value = false;
            status.value = t.duplicate;
        } else if (matches.value < 0) {
            checked.value = false;
            error.value = true;
            status.value = t.noMatchesReported;
        } else if (matches.value !== 1) {
            checked.value = false;
            error.value = true;
            status.value = t.rechoose(matches.value);
        } else if (coverage.value > 50) {
            error.value = false;
            status.value = t.wide;
        } else {
            error.value = false;
            status.value = t.valid;
        }
    } catch (e) {
        if (!mounted) {
            return;
        }
        checked.value = false;
        error.value = true;
        const statusCode = e instanceof ApiError ? e.status : 0;
        if (statusCode === 401) {
            status.value = t.authFailed;
        } else if (statusCode === 400) {
            status.value = t.invalid;
        } else {
            status.value = t.checkFailed;
        }
    } finally {
        checking.value = false;
    }
}

async function apply(): Promise<void> {
    if (!canApply.value) {
        return;
    }
    const savingRule = rule.value;
    saving.value = true;
    error.value = false;
    try {
        const response = await api.post<{ added?: boolean; enabled?: boolean }>(APPEND_PATH, {
            rule: savingRule
        }, { timeoutMs: 10000 });
        if (!mounted || rule.value !== savingRule) {
            return;
        }
        const added = response.data?.added === true;
        const enabled = response.data?.enabled === true;
        saved.value = true;
        error.value = false;
        let message = added ? t.saved : t.duplicate;
        if (!enabled) {
            message += ' – ' + t.disabled;
        }
        status.value = message;
        notifyParent({ type: 'eblocker-picker-save-result', added, enabled });
        if (added) {
            // Ready for the next element: clear the rule field, the inlay hides this frame.
            rule.value = '';
            matches.value = -1;
            coverage.value = 0;
            checked.value = false;
            confirmRule.value = false;
            confirmWide.value = false;
        }
    } catch (e) {
        if (!mounted) {
            return;
        }
        error.value = true;
        const statusCode = e instanceof ApiError ? e.status : 0;
        status.value = statusCode === 401 ? t.authExpired : t.saveFailed;
    } finally {
        saving.value = false;
    }
}

function cancel(): void {
    notifyParent({ type: 'eblocker-picker-save-cancel' });
}

onMounted(() => {
    mounted = true;
    window.addEventListener('message', onMessage);
    notifyParent({ type: 'eblocker-picker-save-ready' });
    void loadToken();
});

onBeforeUnmount(() => {
    mounted = false;
    window.removeEventListener('message', onMessage);
});
</script>

<template>
    <div class="picker-save-view">
        <div class="picker-save-title">{{ t.title }}</div>
        <div class="picker-save-rule" :aria-label="t.selectedRule">{{ rule }}</div>
        <div class="picker-save-metrics" :title="t.securityNote">
            {{ t.matches }} {{ matches >= 0 ? matches : '–' }}
        </div>
        <p class="picker-save-security-note">{{ t.securityNote }}</p>
        <label v-if="needsPassword" class="picker-save-field">
            <span>{{ t.password }}</span>
            <input
                v-model="password"
                type="password"
                autocomplete="current-password"
                :aria-label="t.password"
            >
        </label>
        <div
            class="picker-save-status"
            :class="{ 'is-error': error }"
            role="status"
            aria-live="polite"
        >{{ status }}</div>
        <label v-if="checked && coverage > 50" class="picker-save-confirm">
            <input v-model="confirmWide" type="checkbox">
            <span>{{ t.confirmWide }} ({{ coverage }} %)</span>
        </label>
        <label v-if="checked" class="picker-save-confirm">
            <input v-model="confirmRule" type="checkbox">
            <span>{{ t.confirmRule }}</span>
        </label>
        <div class="picker-save-actions">
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="!canCheck"
                @click="check"
            >{{ t.check }}</button>
            <button
                type="button"
                class="eb-button eb-button-primary"
                :disabled="!canApply"
                @click="apply"
            >{{ t.apply }}</button>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="saving"
                @click="cancel"
            >{{ t.cancel }}</button>
        </div>
    </div>
</template>
