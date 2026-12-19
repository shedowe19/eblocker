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
import type { CustomDomainFilter } from '../../types';
import { truncateDomain } from '../../utils/format';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const route = ctx.route;
const params = route.value.name === 'blocked' ? route.value.params : {};

const target = ref(params.target || '');
const category = ref(params.category || '');
const domain = ref(params.domain || '');
const waiting = ref(true);
const waitingForRedirect = ref(false);
const errorPause = ref(false);
const alreadyWhitelisted = ref(false);
const customdomainfilter = ref<CustomDomainFilter>({ blacklistedDomains: [], whitelistedDomains: [] });
const isBackButtonAvailable = window.history.length > 1;
let redirectTimer: ReturnType<typeof setTimeout> | undefined;

const title = computed(() => t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.BLOCKED_' + category.value + '_TITLE'));

function back(): void {
    browserNavigation.back();
}

function getCustomDomainFilter(): void {
    ctx.customDomainFilter.getCustomDomainFilter().then((response) => {
        customdomainfilter.value = response.data || { blacklistedDomains: [], whitelistedDomains: [] };
        const whitelisted = customdomainfilter.value.whitelistedDomains || [];
        alreadyWhitelisted.value = whitelisted.indexOf(domain.value) > -1;
    }).catch(() => undefined).finally(() => {
        waiting.value = false;
    });
}

function whitelistDomain(): void {
    waiting.value = true;
    customdomainfilter.value.whitelistedDomains.push(domain.value);
    ctx.customDomainFilter.setCustomDomainFilter(customdomainfilter.value).then(() => {
        redirectTimer = setTimeout(() => {
            browserNavigation.replace(target.value);
        }, 10000);
    }).catch(() => {
        waiting.value = false;
    });
}

function pauseAndContinue(): Promise<unknown> {
    waitingForRedirect.value = true;
    errorPause.value = false;
    return ctx.pause.setPause(300).then((response) => {
        redirectTimer = setTimeout(() => {
            waitingForRedirect.value = false;
            browserNavigation.replace(target.value);
        }, 1000);
        return response;
    }, () => {
        waitingForRedirect.value = false;
        errorPause.value = true;
        return undefined;
    });
}

function openPauseDialog(): void {
    void ctx.dialog.confirmPauseAndContinue(undefined, pauseAndContinue);
}

function removeDomain(): void {
    waiting.value = true;
    let domainValue = domain.value;
    if (domainValue && domainValue[0] === '.') {
        domainValue = domainValue.substring(1);
    }
    const index = customdomainfilter.value.blacklistedDomains.indexOf(domainValue);
    if (index !== -1) {
        customdomainfilter.value.blacklistedDomains.splice(index, 1);
        ctx.customDomainFilter.setCustomDomainFilter(customdomainfilter.value).then(() => {
            redirectTimer = setTimeout(() => {
                browserNavigation.replace(target.value);
            }, 10000);
        }).catch(() => {
            waiting.value = false;
        });
    } else {
        waiting.value = false;
    }
}

function retry(): void {
    browserNavigation.replace(target.value);
}

onMounted(() => {
    getCustomDomainFilter();
});

onBeforeUnmount(() => {
    if (redirectTimer !== undefined) {
        clearTimeout(redirectTimer);
    }
});

void whitelistDomain;
</script>

<template>
    <WizardPage :title="title">
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.BLOCKED_' + category + '_TARGET') }}</span>
            <span class="wizard-target-bold">{{ truncateDomain(target) }}</span>
        </div>
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.BLOCKED_' + category + '_MESSAGE') }}</span>
            <span class="wizard-target-bold">{{ truncateDomain(domain) }}</span>
        </div>
        <div v-if="alreadyWhitelisted" class="wizard-message-block">
            <p>{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.BLOCKED_ADS_TRACKERS_ALREADY_WHITELISTED') }}</p>
        </div>
        <div v-if="waitingForRedirect" class="wizard-status-row">
            <span class="eb-spinner small-spinner" role="status"></span>
            <span>{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.PAUSE_WAIT_FOR_REDIRECT') }}</span>
        </div>
        <div v-if="errorPause" class="wizard-error-row">
            <span>{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.ERROR_DEVICE_PAUSE_CANNOT_EXECUTE') }}</span>
        </div>
        <div class="wizard-actions-row wizard-actions-end">
            <button
                v-if="isBackButtonAvailable"
                type="button"
                class="eb-button eb-button-primary"
                :disabled="waiting || waitingForRedirect"
                @click="back"
            >{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.ACTION.GO_BACK') }}</button>
            <button
                v-if="category !== 'CUSTOM'"
                type="button"
                class="eb-button eb-button-primary"
                :disabled="waiting || waitingForRedirect"
                @click="openPauseDialog"
            >{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.ACTION.PAUSE_AND_CONTINUE') }}</button>
            <button
                v-if="category === 'CUSTOM'"
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="waiting || waitingForRedirect"
                @click="removeDomain"
            >{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.ACTION.REMOVE_DOMAIN') }}</button>
            <button
                type="button"
                class="eb-button eb-button-primary"
                :disabled="waiting || waitingForRedirect"
                @click="retry"
            >{{ t('SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.ACTION.RETRY') }}</button>
        </div>
    </WizardPage>
</template>
