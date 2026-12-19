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
import { computed, inject, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { DashboardProfile, DashboardUser, RemainingOnlineTime } from '../../types';
import { truncateDomain, extractSafeIframeUrl } from '../../utils/format';
import { computeRemainingOnlineTime } from '../../utils/onlineTime';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const route = ctx.route;
const params = route.value.name === 'blocked' ? route.value.params : {};

const target = ref(params.target || '');
const targetShort = ref(truncateDomain(params.target || ''));
const domain = ref('');
const domainShort = ref('');
const listId = ref<string | undefined>(undefined);
const profileId = ref<string | undefined>(undefined);
const userId = ref<string | undefined>(undefined);
const listName = ref('');
const reason = ref({
    domain: false,
    timeFrame: false,
    maxUsage: false,
    usageTimeDisabled: false,
    internetBlocked: false
});
const userList = ref<DashboardUser[]>([]);
const user = ref<DashboardUser>({} as DashboardUser);
const profile = ref<DashboardProfile>({});
const internetAccessEnabled = ref(false);
const usage = ref<RemainingOnlineTime | undefined>(undefined);
const waiting = ref(false);
const isBackButtonAvailable = window.history.length > 1;
const searchEngineConfig = ref<{ title?: string; text?: string; iframeUrl?: string } | undefined>(undefined);
let waitToChange: Promise<unknown> | undefined;

const title = computed(() => reason.value.usageTimeDisabled
    ? t('SQUID_BLOCKER.ACCESS_DENIED.USAGE_TIME_DISABLED')
    : t('SQUID_BLOCKER.ACCESS_DENIED.TITLE'));

function language(): string {
    return ctx.settings.locale().language || 'en';
}

function smallWindow(): boolean {
    return window.innerWidth <= 600;
}

function isUserThatCausedBlocking(candidate: DashboardUser): boolean {
    if (userId.value !== undefined) {
        return String(candidate.id) === String(userId.value);
    }
    return profileId.value !== undefined && candidate.associatedProfileId !== undefined &&
        String(candidate.associatedProfileId) === String(profileId.value);
}

function tryAgain(): void {
    if (waitToChange) {
        waitToChange.then(() => actualTryAgain(), () => actualTryAgain());
    } else {
        actualTryAgain();
    }
}

function actualTryAgain(): void {
    browserNavigation.replace(target.value);
}

function onChangeInternetAccess(): void {
    if (internetAccessEnabled.value) {
        waitToChange = ctx.onlineTime.startUsingRemainingTime();
    } else {
        waitToChange = ctx.onlineTime.stopUsingRemainingTime();
    }
}

function back(): void {
    browserNavigation.back();
}

function changeUser(): void {
    if (userList.value.length === 0) {
        return;
    }
    void ctx.dialog.userProvidePin(
        userList.value[0],
        user.value.containsPin === true && String(profileId.value) !== '4',
        'selectUser',
        (selectedUser, pin) => ctx.userService.setOperatingUser(selectedUser, pin),
        () => ctx.userService.setOperatingUser({ id: 2, containsPin: true }),
        userList.value
    );
}

function redirectToGenericAccessDeniedPage(): void {
    const newLocation = window.location.toString().replace('/ERR_ACCESS_DENIED', '/GENERIC_ACCESS_DENIED');
    browserNavigation.replace(newLocation);
}

function redirectToCustomDomainBlockedPage(domainValue: string, id: string | undefined, targetValue: string): void {
    const current = window.location.toString();
    const marker = current.indexOf('ERR_ACCESS_DENIED');
    const base = marker > -1 ? current.slice(0, marker) : current.split('?')[0];
    let newLocation = base + 'EBLKR_BLOCKED_ADS_TRACKERS';
    newLocation += '?category=CUSTOM&domain=' + domainValue + '&listId=' + id + '&target=' +
        encodeURIComponent(targetValue);
    browserNavigation.replace(newLocation);
}

function loadUsers(): void {
    void ctx.userService.getUsers().then((response) => {
        const allUsers = response.data || [];
        const options: DashboardUser[] = [];
        let current = {} as DashboardUser;
        allUsers.forEach((candidate) => {
            if (isUserThatCausedBlocking(candidate)) {
                current = candidate;
            } else if (candidate.containsPin && !candidate.system) {
                options.push(candidate);
            }
        });
        user.value = current;
        userList.value = options;
    }).catch(() => undefined);
}

function activate(): void {
    reason.value = {
        domain: false,
        timeFrame: false,
        maxUsage: false,
        usageTimeDisabled: false,
        internetBlocked: false
    };
    userList.value = [];

    if (params.externalAclMessage) {
        const externalAclMessages = params.externalAclMessage.split(',');
        profileId.value = externalAclMessages[0];
        listId.value = externalAclMessages[1];
        domain.value = externalAclMessages[2];
        domainShort.value = truncateDomain(externalAclMessages[2]);
        userId.value = externalAclMessages[3];
        reason.value.domain = true;
    } else if (params.profileId) {
        profileId.value = params.profileId;
        userId.value = params.userId;
        const restrictions = params.restrictions;
        if (restrictions) {
            if (restrictions.indexOf('INTERNET_ACCESS_BLOCKED') !== -1) {
                reason.value.internetBlocked = true;
            } else if (restrictions.indexOf('TIME_FRAME') !== -1) {
                reason.value.timeFrame = true;
            } else if (restrictions.indexOf('MAX_USAGE_TIME') !== -1) {
                reason.value.maxUsage = true;
            } else if (restrictions.indexOf('USAGE_TIME_DISABLED') !== -1) {
                reason.value.usageTimeDisabled = true;
                void ctx.onlineTime.getRemainingTime().then((response) => {
                    const usageData = response.data || {};
                    const totalTime = usageData.maxUsageTime || 0;
                    let remainingTime = totalTime - (usageData.usedTime || 0);
                    if (remainingTime < 0) {
                        remainingTime = 0;
                    }
                    internetAccessEnabled.value = usageData.active === true;
                    usage.value = computeRemainingOnlineTime({
                        total: totalTime,
                        remaining: remainingTime
                    });
                }).catch(() => undefined);
            }
        } else {
            listId.value = params.listId;
            domain.value = params.domain || '';
            domainShort.value = truncateDomain(params.domain || '');
            reason.value.domain = true;
        }
    } else {
        redirectToGenericAccessDeniedPage();
        return;
    }

    if (listId.value) {
        void ctx.filterService.getFilterLists().then((response) => {
            const list = (response.data || []).find((entry) => entry.id === Number(listId.value));
            if (list) {
                if (list.category === 'CUSTOM') {
                    redirectToCustomDomainBlockedPage(domain.value, listId.value, target.value);
                }
                if (list.builtin !== true) {
                    listName.value = list.customerCreatedName || '';
                } else if (list.name) {
                    listName.value = list.name[language()] || '';
                } else {
                    listName.value = list.customerCreatedName || '';
                }
            } else {
                ctx.logger.warn('List is not defined within response ', response);
            }
        }).catch(() => undefined);
    }

    if (profileId.value) {
        void ctx.userProfile.getUserProfiles().then((response) => {
            const found = (response.data || []).find((entry) => entry.id === Number(profileId.value));
            profile.value = found || {};
        }).catch(() => undefined);
    }

    loadUsers();

    if (reason.value.domain) {
        void ctx.userProfile.getSearchEngineConfig().then((response) => {
            const config = response.data ? response.data[language()] : undefined;
            if (config) {
                searchEngineConfig.value = {
                    title: config.title,
                    text: config.text,
                    iframeUrl: extractSafeIframeUrl(config.iframe)
                };
            }
        }).catch(() => undefined);
    }
}

onMounted(() => {
    activate();
});

void smallWindow;
</script>

<template>
    <WizardPage :title="title">
        <div v-if="!reason.usageTimeDisabled" class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.ACCESS_DENIED.TEXT') }}</span>
            <span class="wizard-target-bold">{{ targetShort }}</span>
        </div>
        <div v-else class="wizard-target-block">
            <label class="switch-row">
                <input
                    v-model="internetAccessEnabled"
                    type="checkbox"
                    class="switch-input"
                    @change="onChangeInternetAccess"
                >
                <span class="switch-label">
                    {{ internetAccessEnabled
                        ? t('SQUID_BLOCKER.ACCESS_DENIED.USAGE_ENABLED')
                        : t('SQUID_BLOCKER.ACCESS_DENIED.USAGE_DISABLED') }}
                </span>
            </label>
            <p v-if="usage" class="wizard-bold">
                {{ t('SQUID_BLOCKER.ACCESS_DENIED.USAGE_REMAINING_TIME', {
                    hours: usage.remainingTime.hours,
                    minutes: usage.remainingTime.minutes
                }) }}
            </p>
        </div>

        <div v-if="!reason.usageTimeDisabled" class="wizard-message-block">
            <template v-if="profile.id !== 4">
                <p>
                    <span>{{ t('SQUID_BLOCKER.ACCESS_DENIED.USER_0') }}</span>
                    <b>
                        <span v-if="user.name">{{ t(user.name) }}</span>
                        <span v-else>{{ t(user.nameKey || '') }}</span>
                    </b>{{ t('SQUID_BLOCKER.ACCESS_DENIED.USER_1') }}
                </p>
                <p>
                    <span>{{ t('SQUID_BLOCKER.ACCESS_DENIED.REASON') }}</span>
                    <span v-if="reason.domain && profile.internetAccessRestrictionMode === 1">
                        {{ t('SQUID_BLOCKER.ACCESS_DENIED.BLOCKED_DOMAIN_0') }}{{ domainShort }}{{ t('SQUID_BLOCKER.ACCESS_DENIED.BLOCKED_DOMAIN_1') }}<b>{{ listName }}</b>{{ t('SQUID_BLOCKER.ACCESS_DENIED.BLOCKED_DOMAIN_2') }}
                    </span>
                    <span v-if="reason.domain && profile.internetAccessRestrictionMode === 2">
                        {{ t('SQUID_BLOCKER.ACCESS_DENIED.NON_WHITELISTED_DOMAIN', { domain: domainShort }) }}
                    </span>
                </p>
            </template>
            <div>
                <span v-if="reason.timeFrame && !profile.internetBlocked">{{ t('SQUID_BLOCKER.ACCESS_DENIED.TIME_RESTRICTION') }}</span>
                <span v-if="reason.maxUsage && profile.id !== 4 && !profile.internetBlocked">{{ t('SQUID_BLOCKER.ACCESS_DENIED.MAX_USAGE_TIME_RESTRICTION') }}</span>
                <span v-if="reason.usageTimeDisabled && !profile.internetBlocked">{{ t('SQUID_BLOCKER.ACCESS_DENIED.USAGE_TIME_DISABLED') }}</span>
                <span v-if="profile.id === 4 || profile.internetBlocked">{{ t('SQUID_BLOCKER.ACCESS_DENIED.DEVICE_LOCKED') }}</span>
            </div>
        </div>

        <div class="wizard-actions-row">
            <div class="wizard-actions-group">
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="!isBackButtonAvailable || waiting"
                    @click="back"
                >{{ t('SQUID_BLOCKER.ACCESS_DENIED.ACTION.BACK') }}</button>
                <a
                    class="eb-button eb-button-secondary"
                    href="/#/parentalcontrol"
                    target="_blank"
                    rel="noopener noreferrer"
                    :class="{ disabled: waiting }"
                    :aria-disabled="waiting"
                >{{ t('SQUID_BLOCKER.ACCESS_DENIED.ACTION.CONSOLE') }}</a>
            </div>
            <div class="wizard-actions-group">
                <button
                    v-if="userList.length > 0"
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="waiting"
                    @click="changeUser"
                >{{ profile.id === 4 ? t('SQUID_BLOCKER.ACCESS_DENIED.ACTION.UNLOCK') : t('SQUID_BLOCKER.ACCESS_DENIED.ACTION.LOGIN') }}</button>
                <button
                    type="button"
                    class="eb-button eb-button-primary"
                    @click="tryAgain"
                >{{ t('SQUID_BLOCKER.ACCESS_DENIED.ACTION.RETRY') }}</button>
            </div>
        </div>
    </WizardPage>

    <div
        v-if="reason.domain && searchEngineConfig"
        class="access-denied-search"
        :class="{ 'reduced-width-for-iframe': smallWindow() }"
    >
        <div v-if="searchEngineConfig.title" class="search-engine-title">{{ searchEngineConfig.title }}</div>
        <div v-if="searchEngineConfig.text" class="search-engine-text">{{ searchEngineConfig.text }}</div>
        <div v-if="searchEngineConfig.iframeUrl" class="search-engine-iframe">
            <iframe
                :src="searchEngineConfig.iframeUrl"
                :title="searchEngineConfig.title || 'Search'"
                loading="lazy"
            ></iframe>
        </div>
    </div>
</template>
