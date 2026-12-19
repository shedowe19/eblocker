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
import { browserNavigation } from '../../utils/navigation';
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import { truncateDomain } from '../../utils/format';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const route = ctx.route;
const params = route.value.name === 'blocked' ? route.value.params : {};

const target = ref(params.target || '');
const token = ref(params.token || '');
const error = ref('');
const waiting = ref(false);
const isBackButtonAvailable = window.history.length > 1;
const newDomain = ref<{ label: string; domains: string[] }>({ label: '', domains: [''] });
let redirectTimer: ReturnType<typeof setTimeout> | undefined;

const canAdd = computed(() =>
    !waiting.value &&
    newDomain.value.domains[0] !== undefined &&
    newDomain.value.domains[0] !== '');

function redirectToZeroSizeObjectError(): void {
    const newLocation = window.location.toString().replace('/ERR_SECURE_CONNECT_FAIL', '/ERR_ZERO_SIZE_OBJECT');
    browserNavigation.replace(newLocation);
}

function activate(): void {
    const appErrorCode = params.appErrorCode;
    if (appErrorCode === 'SQUID_ERR_SSL_HANDSHAKE') {
        void ctx.tor.getDeviceConfig().then((response) => {
            if (response.data && response.data.sessionUseTor) {
                redirectToZeroSizeObjectError();
            }
        }).catch(() => undefined);
    }
    let decoded = '';
    try {
        decoded = atob(params.error || '');
    } catch (e) {
        decoded = '';
    }
    const openSslMessages = decoded.split('|');
    error.value = openSslMessages[0] || '';
    const match = target.value.match(/^(([^:\/?#]+):)?(\/\/([^\/?#]*))?([^?#]*)(\?([^#]*))?(#(.*))?/);
    const cn = match && match[4] ? match[4] : '';
    newDomain.value = { label: cn, domains: [cn] };
}

function addAndContinue(): void {
    if (waiting.value) {
        return;
    }
    waiting.value = true;
    void ctx.ssl.whitelistDomain(newDomain.value).then(() => {
        redirectTimer = setTimeout(() => {
            browserNavigation.replace(target.value);
        }, 1000);
    }).catch(() => {
        waiting.value = false;
    });
}

function back(): void {
    browserNavigation.back();
}

onMounted(() => {
    activate();
});

onBeforeUnmount(() => {
    if (redirectTimer !== undefined) {
        clearTimeout(redirectTimer);
    }
});

void token;
void truncateDomain;
</script>

<template>
    <WizardPage :title="t('SQUID_BLOCKER.WHITELIST_OPTIONS.TITLE')">
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.TEXT_1') }}</span>
            <span class="wizard-target-bold">{{ truncateDomain(target) }}</span>
        </div>
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.TEXT_2') }}</span>
            <span class="wizard-bold">{{ error }}</span>
        </div>
        <div class="wizard-message-block">
            <p>{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.TEXT_3') }}</p>
        </div>
        <form class="whitelist-options-form" novalidate @submit.prevent="addAndContinue">
            <div class="whitelist-options-inputs">
                <label class="dashboard-field">
                    <span>{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.ENTER_NAME_LABEL') }}</span>
                    <input
                        v-model="newDomain.label"
                        name="nameInput"
                        type="text"
                        aria-label="name of website input"
                    >
                </label>
                <label class="dashboard-field">
                    <span>{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.ENTER_DOMAIN_LABEL') }}</span>
                    <input
                        v-model="newDomain.domains[0]"
                        name="urlInput"
                        type="text"
                        required
                        disabled
                        aria-label="domain input"
                    >
                </label>
            </div>
        </form>
        <div class="wizard-actions-row wizard-actions-end">
            <button
                type="button"
                class="eb-button eb-button-primary hide-xs"
                :disabled="!canAdd"
                @click="addAndContinue"
            >{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.ACTION.ADD_AND_CONTINUE') }}</button>
            <button
                type="button"
                class="eb-button eb-button-primary hide-gt-xs"
                :disabled="!canAdd"
                @click="addAndContinue"
            >{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.ACTION.ADD_AND_CONTINUE_SHORT') }}</button>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="!isBackButtonAvailable || waiting"
                @click="back"
            >{{ t('SQUID_BLOCKER.WHITELIST_OPTIONS.ACTION.BACK') }}</button>
        </div>
    </WizardPage>
</template>
