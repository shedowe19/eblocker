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
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../context';
import { getNavbarStates, type StateDef } from '../states';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const sections = computed(() => getNavbarStates());
const activeName = computed(() => ctx.router.activeStateName.value);
const setupRequired = ref(false);
const postRegistrationInfo = ref<Record<string, any> | undefined>(undefined);
const postRegistrationContent = computed(() => postRegistrationInfo.value
    ? postRegistrationInfo.value.content as Record<string, any> | undefined
    : undefined);
const showPostRegInfoReminder = computed(() => postRegistrationContent.value !== undefined && postRegistrationContent.value !== null);

function hideNavEntry(section: StateDef): boolean {
    return !ctx.registration.isRegistered() && section.requiredLicense !== 'WOL';
}

function isLicensed(section: StateDef): boolean {
    return ctx.registration.hasProductKey(section.requiredLicense || 'WOL');
}

function closeSidenav(): void {
    ctx.navOpen.value = false;
}

function goToState(name: string): void {
    closeSidenav();
    ctx.router.goToState(name);
}

function openSetupWizard(): void {
    closeSidenav();
    ctx.router.goToState('activation');
}

function goToVpnReminder(): void {
    closeSidenav();
    ctx.router.goToState('activationfinish', {
        isReminder: true,
        postRegistrationInformation: postRegistrationContent.value
    });
}

function goToDonations(): void {
    const href = i18n.t('ADMINCONSOLE.DONATIONS.URL');
    window.open(href, '_blank', 'noopener,noreferrer');
}

function goToSplashScreen(): void {
    closeSidenav();
    ctx.router.goToState('splashscreen');
}

function updateSetupInfo(): void {
    Promise.all([
        ctx.setup.getInfo(true),
        ctx.restoreFromBackup.backupAvailable()
    ]).then(([setupResponse, backupResponse]) => {
        setupRequired.value = setupResponse.data ? setupResponse.data.setupRequired === true : false;
        const isBackupAvailable = backupResponse.data === true;
        if (isBackupAvailable) {
            ctx.router.goToState('restoreFromBackup');
        } else if (setupRequired.value && !ctx.setup.hasSetupBeenExecuted()) {
            ctx.router.goToState('activation');
            ctx.setup.hasSetupBeenExecuted(true);
        }
    }).catch((error) => {
        ctx.logger.error('Unable to load setup info', error);
    });
}

onMounted(() => {
    if (ctx.system.reloadAfterBoot()) {
        ctx.system.reloadAfterBoot(false);
        ctx.router.reloadBrowserWindow();
        return;
    }
    updateSetupInfo();
    if (typeof window !== 'undefined' && window.innerWidth < 1280 && ctx.console.initiallyShowNavBar()) {
        ctx.navOpen.value = true;
    }
    if (!ctx.console.isInitialized()) {
        ctx.console.init();
    }
    ctx.customerInfo.getCustomerInfo().then((response) => {
        if (response.data && typeof response.data === 'object') {
            postRegistrationInfo.value = response.data as Record<string, any>;
        }
    }).catch(() => undefined);
});
</script>

<template>
    <div class="settings-main-layout">
        <div v-if="ctx.navOpen.value" class="settings-sidenav-backdrop" @click="closeSidenav"></div>
        <aside class="settings-sidenav" :class="{ open: ctx.navOpen.value }" aria-label="Navigation">
            <nav class="settings-navlist">
                <template v-for="section in sections" :key="section.name">
                    <hr v-if="section.separator" class="settings-nav-divider">
                    <button
                        v-if="!hideNavEntry(section)"
                        type="button"
                        class="settings-nav-entry"
                        :class="{
                            'state-is-active': activeName === section.name,
                            'feature-is-licensed': isLicensed(section)
                        }"
                        :aria-current="activeName === section.name ? 'page' : undefined"
                        @click="goToState(section.name)"
                    >
                        <img class="settings-nav-icon" :src="section.iconUrl" alt="" aria-hidden="true">
                        <span class="settings-nav-label">{{ i18n.t(section.translationKey || section.name) }}</span>
                    </button>
                </template>

                <template v-if="setupRequired">
                    <hr class="settings-nav-divider">
                    <button type="button" class="settings-nav-entry feature-is-licensed nav-bar-entry-setup-wizard" @click="openSetupWizard">
                        <img class="settings-nav-icon" src="/img/icons/ic_priority_high_black.svg" alt="" aria-hidden="true">
                        <span class="settings-nav-label">{{ i18n.t('ADMINCONSOLE.ACTIVATION.CARD.TITLE') }}</span>
                    </button>
                </template>

                <template v-if="showPostRegInfoReminder && postRegistrationContent">
                    <hr class="settings-nav-divider">
                    <button type="button" class="settings-nav-entry feature-is-licensed" @click="goToVpnReminder">
                        <img class="settings-nav-icon" src="/img/icons/ic_priority_high_black.svg" alt="" aria-hidden="true">
                        <span class="settings-nav-label">{{ postRegistrationContent.MENU && postRegistrationContent.MENU.LABEL ? postRegistrationContent.MENU.LABEL : i18n.t('ADMINCONSOLE.DONATIONS.MENU_LABEL') }}</span>
                    </button>
                </template>

                <hr class="settings-nav-divider">
                <button type="button" class="settings-nav-entry feature-is-licensed" @click="goToDonations">
                    <img class="settings-nav-icon" src="/img/icons/volunteer_activism_black_24dp.svg" alt="" aria-hidden="true">
                    <span class="settings-nav-label">{{ i18n.t('ADMINCONSOLE.DONATIONS.MENU_LABEL') }}</span>
                </button>
                <hr class="settings-nav-divider">
                <button type="button" class="settings-nav-entry feature-is-licensed" @click="goToSplashScreen">
                    <img class="settings-nav-icon" src="/img/icons/ic_star_rate_black.svg" alt="" aria-hidden="true">
                    <span class="settings-nav-label">{{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.MENU_LABEL') }}</span>
                </button>
            </nav>
        </aside>

        <main class="settings-main-content">
            <div v-if="ctx.console.pageSpinner.value" class="settings-spinner-box" role="status">
                <span class="eb-spinner" aria-hidden="true"></span>
            </div>
            <div v-show="!ctx.console.pageSpinner.value" class="settings-main-view">
                <slot />
            </div>
        </main>
    </div>
</template>
