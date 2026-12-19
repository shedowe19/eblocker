<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" basis,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue';
import { createApiAndSession } from '../shared/api/session';
import { createI18n, setupMessages } from '../shared/i18n';
import { IdleWatcher } from '../shared/idle/IdleWatcher';
import { parseSetupHash } from '../shared/routing/hash';
import { useHashRoute } from '../shared/routing/useHashRoute';
import { SystemService } from '../shared/services/system';
import { shouldAcceptControlbarMessage } from '../shared/utils/post-message';
import { setupContextKey } from './context';
import { SetupServices } from './services/setupServices';
import MainView from './components/MainView.vue';
import ExpiredView from './components/ExpiredView.vue';
import type { Settings } from '../shared/types';

const { api, session } = createApiAndSession();
const services = new SetupServices(api);
const i18n = createI18n(setupMessages, 'en');
const system = new SystemService(api);
const t = i18n.t;

provide(setupContextKey, { api, session, i18n, system, services });

const { route, navigate } = useHashRoute(parseSetupHash);
const currentLocale = computed(() => i18n.locale.value);
const showControlBar = ref(false);
const iconPosRight = ref(true);
const controlbarIframe = ref<HTMLIFrameElement | null>(null);
const loading = ref(route.value.name === 'main');
let bootstrapGeneration = 0;
let loadedSettings: Settings | null = null;

const idle = new IdleWatcher({
    onTimeout: () => {
        loading.value = false;
        if (route.value.name !== 'expired') {
            navigate('#!/expired');
        }
    },
    onKeepalive: () => {
        void session.requestToken('SETUP').catch(() => undefined);
    }
});

function updateTitle(): void {
    if (typeof document !== 'undefined') {
        document.title = t('APP.HEADER.TITLE');
    }
}

function showRightIcon(): boolean {
    return iconPosRight.value;
}

function toggleControlBar(iconPos: 'left' | 'right'): void {
    iconPosRight.value = iconPos === 'right';
    showControlBar.value = !showControlBar.value;
}

function toggleLangSettings(): void {
    i18n.setLanguage(i18n.locale.value === 'en' ? 'de' : 'en');
}

function applyRouteLanguage(): void {
    if (route.value.name === 'main' && route.value.lang) {
        i18n.setLanguage(route.value.lang);
    } else if (loadedSettings && loadedSettings.language) {
        i18n.setLanguage(loadedSettings.language);
    } else if (!loadedSettings) {
        i18n.setLanguage('en');
    }
}

async function bootstrapMain(): Promise<void> {
    const generation = ++bootstrapGeneration;
    loading.value = true;
    let tokenAcquired = false;
    try {
        try {
            await session.requestToken('SETUP');
            tokenAcquired = true;
        } catch (error) {
            // Login failure is already logged; render fallback state below.
        }
        if (generation !== bootstrapGeneration) {
            return;
        }
        loadedSettings = await services.loadSettings();
        if (generation !== bootstrapGeneration) {
            return;
        }
        applyRouteLanguage();
        updateTitle();
        if (tokenAcquired) {
            if (idle.isRunning()) {
                idle.reset();
            } else {
                idle.start();
            }
        }
        await services.prepareConsoleUrl();
    } finally {
        if (generation === bootstrapGeneration) {
            loading.value = false;
        }
    }
}

function resume(): void {
    if (route.value.name === 'expired') {
        navigate('#!/');
    } else {
        void bootstrapMain();
    }
}

function onWindowMessage(event: MessageEvent): void {
    if (shouldAcceptControlbarMessage(event, controlbarIframe.value, window)) {
        showControlBar.value = false;
    }
}

watch(() => route.value, (newRoute) => {
    if (newRoute.name === 'expired') {
        bootstrapGeneration++;
        loading.value = false;
        return;
    }
    if (newRoute.name === 'main') {
        if (loadedSettings) {
            applyRouteLanguage();
        }
        void bootstrapMain();
    }
});

watch(() => i18n.locale.value, () => {
    updateTitle();
});

onMounted(() => {
    updateTitle();
    system.start(3000);
    system.startTokenWatcher((contextName) => session.requestToken(contextName), 'SETUP');
    window.addEventListener('message', onWindowMessage);
    if (route.value.name === 'main') {
        void bootstrapMain();
    } else {
        loading.value = false;
    }
});

onBeforeUnmount(() => {
    window.removeEventListener('message', onWindowMessage);
    system.stop();
    system.stopTokenWatcher();
    idle.stop();
});
</script>

<template>
    <div class="eblocker-setup" :class="{ 'no-scroll': showControlBar }">
        <div class="setup-inner">
            <template v-if="showRightIcon() || showControlBar">
                <span v-show="!showControlBar" class="eblocker-base-badge eblocker-base-badge-right">0</span>
                <button
                    type="button"
                    class="setup-icon-button setup-eblocker-icon-right"
                    :class="{ 'semi-transparent': !showControlBar }"
                    :aria-label="'Toggle eBlocker control bar'"
                    :aria-expanded="showControlBar"
                    @click="toggleControlBar('right')"
                >
                    <img
                        :src="showControlBar ? '/img/eblocker-icon-50x50.png' : '/img/eblocker-icon-44x44.png'"
                        alt="Toggle eBlocker control bar"
                    >
                </button>
            </template>
            <template v-if="!showRightIcon() || showControlBar">
                <span v-show="!showControlBar" class="eblocker-base-badge eblocker-base-badge-left">0</span>
                <button
                    type="button"
                    class="setup-icon-button setup-eblocker-icon-left"
                    :class="{ 'semi-transparent': !showControlBar }"
                    :aria-label="'Toggle eBlocker control bar'"
                    :aria-expanded="showControlBar"
                    @click="toggleControlBar('left')"
                >
                    <img
                        :src="showControlBar ? '/img/eblocker-icon-50x50.png' : '/img/eblocker-icon-44x44.png'"
                        alt="Toggle eBlocker control bar"
                    >
                </button>
            </template>

            <div v-if="showControlBar" class="iframe-for-controlbar">
                <iframe
                    id="iframe-for-controlbar"
                    ref="controlbarIframe"
                    src="../controlbar/index.html#!/null"
                    title="eBlocker control bar"
                ></iframe>
            </div>
        </div>

        <div class="setup-container">
            <div class="setup-header">
                <div class="setup-header-half setup-logo-cell">
                    <img class="setup-logo" src="/img/eBlocker_4_orange_black.svg" alt="eBlocker">
                </div>
                <div class="setup-header-half setup-toolbar-cell">
                    <button
                        type="button"
                        class="setup-toolbar-lang"
                        :aria-label="t('APP.TOOLBAR.TITLE')"
                        @click="toggleLangSettings"
                    >
                        <img
                            class="setup-lang-flag"
                            :src="currentLocale === 'en' ? '/img/flags/de.svg' : '/img/flags/us.svg'"
                            alt=""
                            aria-hidden="true"
                        >
                        <span class="translate-label">{{ t('APP.TOOLBAR.TITLE') }}</span>
                    </button>
                </div>
                <div class="setup-header-spacer"></div>
            </div>

            <div class="setup-view">
                <ExpiredView v-if="route.name === 'expired'" @resume="resume" />
                <template v-else>
                    <div v-if="loading" class="setup-loading" role="status" aria-live="polite">
                        <span class="eb-spinner" aria-hidden="true"></span>
                        <span class="sr-only">Loading</span>
                    </div>
                    <MainView v-else />
                </template>
            </div>
        </div>
    </div>
</template>
