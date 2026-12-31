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
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../context';
import { BRANDING } from '../branding';
import { resolveHelpTopic } from '../helpContext';
import ThemeSwitcher from '../../shared/components/ThemeSwitcher.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const branding = BRANDING;
const logoAlt = computed(() => `${i18n.t('ADMINCONSOLE.TOOLBAR.EBLOCKER_TEXT_ONLY')} – ${branding.edition}`);
const editionTitle = computed(() => i18n.t('ADMINCONSOLE.BRANDING.EDITION_TITLE', { edition: branding.edition }));
const menuOpen = ref(false);
const menuRoot = ref<HTMLElement | null>(null);

const title = computed(() => {
    const activeName = ctx.router.activeStateName.value;
    const state = ctx.router.getStateByName(activeName);
    if (state && state.name === 'shutdown') {
        const currentState = typeof ctx.system.getCurrentStatus === 'function' ? ctx.system.getCurrentStatus() : '';
        const restarting = ctx.system.isRestarting() || currentState === 'SHUTTING_DOWN_FOR_REBOOT';
        return i18n.t(restarting
            ? 'ADMINCONSOLE.SHUTDOWN.TOOLBAR.TITLE_REBOOT'
            : 'ADMINCONSOLE.SHUTDOWN.TOOLBAR.TITLE_SHUTDOWN');
    }
    const key = ctx.router.getStateTranslationKey(state);
    return key ? i18n.t(key) : '';
});

const isLoggedIn = computed(() => ctx.security.isAuthenticated() && !!ctx.security.getToken());
const showLogout = computed(() => ctx.security.isPasswordRequired() && ctx.security.isAuthenticated());
const helpAvailable = computed(() => resolveHelpTopic(
    ctx.router.current.value.name || ctx.router.activeStateName.value
) !== null);
const isLargeScreen = ref(typeof window !== 'undefined' ? window.innerWidth >= 1280 : true);

function onResize(): void {
    isLargeScreen.value = window.innerWidth >= 1280;
}

function onDocumentClick(event: MouseEvent): void {
    if (menuRoot.value && !menuRoot.value.contains(event.target as Node)) {
        menuOpen.value = false;
    }
}

function toggleNav(): void {
    ctx.navOpen.value = !ctx.navOpen.value;
}

function openDashboard(): void {
    ctx.console.goToDashboard(false);
}

function openHelp(): void {
    menuOpen.value = false;
    ctx.openHelp?.();
}

function logout(): void {
    menuOpen.value = false;
    ctx.router.goToState('logout');
}

onMounted(() => {
    window.addEventListener('resize', onResize);
    document.addEventListener('click', onDocumentClick);
});

onBeforeUnmount(() => {
    window.removeEventListener('resize', onResize);
    document.removeEventListener('click', onDocumentClick);
});
</script>

<template>
    <header class="settings-toolbar" role="banner">
        <div class="settings-toolbar-inner">
            <div class="settings-toolbar-logo-area">
                <template v-if="isLargeScreen">
                    <img class="settings-logo-large" src="/img/eBlocker_4_white.svg" :alt="logoAlt">
                </template>
                <template v-else>
                    <button
                        v-if="isLoggedIn"
                        type="button"
                        class="toolbar-icon-button nav-toggle-button"
                        :aria-label="i18n.t('ADMINCONSOLE.TOOLBAR.CONTENT.NAVBAR.LABEL')"
                        @click="toggleNav"
                    >
                        <img src="/img/icons/ic_menu_black.svg" alt="" aria-hidden="true" class="toolbar-white-icon toolbar-menu-icon">
                    </button>
                    <span v-if="isLoggedIn && !isLargeScreen" class="toolbar-brand-text">{{ i18n.t('ADMINCONSOLE.TOOLBAR.EBLOCKER_TEXT_ONLY') }}</span>
                    <img
                        v-if="isLoggedIn"
                        class="settings-logo-compact settings-logo-mobile"
                        src="/img/eBlocker_icon_white.svg"
                        :alt="logoAlt"
                    >
                    <img
                        v-if="!isLoggedIn"
                        class="settings-logo-compact"
                        src="/img/eBlocker_icon_white.svg"
                        :alt="logoAlt"
                    >
                </template>
                <span
                    class="settings-edition-badge toolbar-edition-badge"
                    :title="editionTitle"
                    :aria-label="editionTitle"
                >{{ branding.edition }}</span>
            </div>

            <div class="settings-toolbar-heading">
                <h2 class="settings-toolbar-title">{{ title }}</h2>
            </div>

            <div class="settings-toolbar-actions">
                <ThemeSwitcher :i18n="i18n" />
                <button
                    v-if="helpAvailable"
                    type="button"
                    class="toolbar-icon-button toolbar-help-button"
                    data-help-toolbar-button
                    :title="i18n.t('ADMINCONSOLE.TOOLBAR.HELP_PAGE')"
                    :aria-label="i18n.t('ADMINCONSOLE.TOOLBAR.HELP_PAGE')"
                    @click="openHelp"
                >
                    <img src="/img/icons/ic_help.svg" alt="" aria-hidden="true" class="toolbar-white-icon">
                </button>
                <button
                    type="button"
                    class="toolbar-icon-button"
                    :title="i18n.t('ADMINCONSOLE.TOOLBAR.DASHBOARD')"
                    :aria-label="i18n.t('ADMINCONSOLE.TOOLBAR.DASHBOARD')"
                    @click="openDashboard"
                >
                    <img src="/img/icons/ic_dashboard.svg" alt="" aria-hidden="true" class="toolbar-white-icon">
                </button>
                <div ref="menuRoot" class="toolbar-menu-root">
                    <button
                        type="button"
                        class="toolbar-icon-button"
                        :aria-label="i18n.t('ADMINCONSOLE.TOOLBAR.CONTENT.NAVBAR.LABEL')"
                        aria-haspopup="menu"
                        :aria-expanded="menuOpen"
                        @click="menuOpen = !menuOpen"
                    >
                        <img src="/img/icons/ic_menu_black.svg" alt="" aria-hidden="true" class="toolbar-white-icon">
                    </button>
                    <div v-if="menuOpen" class="toolbar-menu" role="menu">
                        <button type="button" role="menuitem" class="toolbar-menu-item" @click="openHelp">
                            <img src="/img/icons/ic_help.svg" alt="" aria-hidden="true">
                            <span>{{ i18n.t('ADMINCONSOLE.TOOLBAR.CONTENT.HELP.LABEL') }}</span>
                        </button>
                        <button v-if="showLogout" type="button" role="menuitem" class="toolbar-menu-item" @click="logout">
                            <img src="/img/icons/ic_person_black.svg" alt="" aria-hidden="true">
                            <span>{{ i18n.t('SHARED.LOGOUT.LABEL') }}</span>
                        </button>
                    </div>
                </div>
            </div>
        </div>
    </header>
</template>
