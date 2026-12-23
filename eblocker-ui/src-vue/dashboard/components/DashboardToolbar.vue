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
import { dashboardContextKey } from '../context';
import { APP_CONTEXT } from '../services/SecurityService';
import type { DashboardDevice } from '../types';
import { getScreenSize, isOneColumnSize } from '../utils/resolution';
import DropdownMenu from './DropdownMenu.vue';
import type { DropdownItem } from './dropdownTypes';
import RichText from './RichText.vue';
import ThemeSwitcher from '../../shared/components/ThemeSwitcher.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const devices = ref<DashboardDevice[]>([]);
const windowWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1024);
let populated = false;

const route = ctx.route;
const isMainState = computed(() => route.value.name === 'main');
const selectedDevice = ctx.deviceSelector.selectedDevice;
const productInfo = ctx.productInfo;
const isAdmin = ctx.security.isAdmin;

function updateWindowWidth(): void {
    windowWidth.value = window.innerWidth;
}

const screenSize = computed(() => getScreenSize(windowWidth.value));
const oneColumn = computed(() => isOneColumnSize(screenSize.value));

function goToSettings(): void {
    ctx.redirect.toConsole(false);
}

const thisOperatingUser = computed(() => {
    const device = selectedDevice.value;
    if (!device) {
        return undefined;
    }
    return ctx.userService.getUserById(device.operatingUser);
});

const getTitleDevice = computed(() => selectedDevice.value && selectedDevice.value.name ? selectedDevice.value.name : '');

function isFamily(): boolean {
    const features = productInfo.value && productInfo.value.productFeatures;
    return Array.isArray(features) && features.indexOf('FAM') > -1;
}

const getTitleUser = computed(() => {
    const user = thisOperatingUser.value;
    if (user) {
        if (!user.system) {
            return user.name || '';
        }
        if (user.id === 2) {
            return 'APP.TOOLBAR.USER_LOCKED';
        }
    }
    return '';
});

const showTitleDevice = computed(() => getTitleDevice.value !== '');
const showTitleUser = computed(() => isFamily() && getTitleUser.value !== '' &&
    (!thisOperatingUser.value?.system || thisOperatingUser.value.id === 2));
const isInternetAccessLocked = computed(() => thisOperatingUser.value?.id === 2);
const userRole = computed(() => thisOperatingUser.value?.userRole);
const userNameKey = computed(() => thisOperatingUser.value?.nameKey);

function populateDevicesDropdown(): void {
    populated = true;
    ctx.deviceSelector.getDevicesByName().then((response) => {
        devices.value = response;
    }, (reason) => {
        ctx.logger.error('Could not populate devices dropdown menu', reason);
    });
}

function adminLogin(): void {
    void ctx.dialog.adminLogin((deviceId) => {
        populateDevicesDropdown();
        void ctx.deviceSelector.goToDevice(deviceId);
    }, (isLoggedIn) => {
        if (isLoggedIn) {
            populateDevicesDropdown();
        }
    });
}

function adminLogout(): void {
    ctx.security.requestToken(APP_CONTEXT).then(() => {
        populateDevicesDropdown();
        ctx.deviceSelector.goToLocalDevice();
    }, (reason) => {
        ctx.logger.warn('Could not log out admin', reason);
    });
}

const initialDeviceDropdownContent: DropdownItem[] = [
    {
        label: 'APP.DEVICE_MENU.SELECT_OTHER',
        image: '/img/icons/ic_computer_black.svg',
        action: adminLogin,
        hide: () => isAdmin.value,
        closeOnClick: true
    },
    {
        label: 'APP.DEVICE_MENU.SELECT_LOCAL',
        image: '/img/icons/ic_star_rate_black.svg',
        action: () => ctx.deviceSelector.goToLocalDevice(),
        hide: () => ctx.deviceSelector.isLocalDevice(),
        closeOnClick: true
    },
    {
        label: 'SHARED.LOGOUT.LABEL',
        image: '/img/icons/ic_person_black.svg',
        action: adminLogout,
        hide: () => !isAdmin.value,
        closeOnClick: true
    }
];

const deviceDropdownContent = computed<DropdownItem[]>(() => {
    const entries: DropdownItem[] = devices.value.map((device) => ({
        label: device.name || String(device.id),
        image: '/img/icons/ic_computer_black.svg',
        action: () => { void ctx.deviceSelector.goToDevice(device.id); },
        closeOnClick: true
    }));
    return initialDeviceDropdownContent.concat(entries);
});

const mainDropdownContent = computed<DropdownItem[]>(() => [
    {
        label: 'APP.CONTENT.HELP.LABEL',
        image: '/img/icons/ic_help.svg',
        url: 'APP.CONTENT.HELP.URL',
        closeOnClick: true
    },
    {
        label: 'APP.CONTENT.EXPAND.LABEL',
        image: '/img/icons/unfold_more.svg',
        hide: () => oneColumn.value || !ctx.cards.isAtLeastOneCollapsed(),
        action: () => ctx.cards.toggleExpandCollapseAll(),
        closeOnClick: true
    },
    {
        label: 'APP.CONTENT.COLLAPSE.LABEL',
        image: '/img/icons/unfold_less.svg',
        hide: () => oneColumn.value || ctx.cards.isAtLeastOneCollapsed(),
        action: () => ctx.cards.toggleExpandCollapseAll(),
        closeOnClick: true
    },
    {
        isList: true,
        getList: () => ctx.cards.getAllCards().filter((card) => card.displayGlobally),
        action: (param?: unknown) => {
            if (param) {
                ctx.cards.updateVisibility(param as never);
            }
        }
    }
]);

onMounted(() => {
    window.addEventListener('resize', updateWindowWidth);
    populateDevicesDropdown();
});

onBeforeUnmount(() => {
    window.removeEventListener('resize', updateWindowWidth);
});
</script>

<template>
    <header class="dashboard-toolbar">
        <div class="dashboard-toolbar-tools">
            <div v-if="!isMainState" class="toolbar-logo-block">
                <img class="toolbar-logo" src="/img/eBlocker_4_white.svg" alt="eBlocker">
            </div>

            <div v-if="isMainState" class="toolbar-logo-main">
                <img class="toolbar-logo hide-xs" src="/img/eBlocker_4_white.svg" alt="eBlocker">
                <img class="toolbar-logo-compact hide-gt-xs" src="/img/eBlocker_icon_white.svg" alt="eBlocker">
            </div>

            <div v-if="isMainState" class="toolbar-title">
                <div class="toolbar-title-compact hide-gt-sm">
                    <div v-if="showTitleDevice" class="toolbar-title-item">
                        <img src="/img/icons/ic_computer_black.svg" alt="" aria-hidden="true">
                        <span class="truncate">{{ getTitleDevice }}</span>
                        <DropdownMenu :content="deviceDropdownContent" />
                    </div>
                    <div v-if="showTitleUser" class="toolbar-title-item">
                        <img
                            v-if="isInternetAccessLocked"
                            src="/img/icons/ic_block_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img v-else src="/img/icons/ic_person_black.svg" alt="" aria-hidden="true">
                        <span class="truncate">{{ t(getTitleUser) }}</span>
                    </div>
                </div>

                <div class="toolbar-title-full hide-sm hide-xs">
                    <span class="toolbar-title-label">{{ t('APP.TOOLBAR.TITLE') }}</span>
                    <div v-if="showTitleDevice" class="toolbar-title-item">
                        <img src="/img/icons/ic_computer_black.svg" alt="" aria-hidden="true">
                        <span class="truncate">{{ getTitleDevice }}</span>
                        <DropdownMenu :content="deviceDropdownContent" />
                    </div>
                    <div v-if="showTitleUser" class="toolbar-title-item toolbar-title-user">
                        <img
                            v-if="isInternetAccessLocked"
                            src="/img/icons/ic_block_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else-if="userRole === 'CHILD'"
                            src="/img/icons/icons8-teddy-bear.svg"
                            :alt="t('APP.TOOLBAR.USER_LOCKED')"
                        >
                        <img
                            v-else-if="userRole === 'PARENT' && userNameKey !== 'SHARED.USER.NAME.STANDARD_USER'"
                            src="/img/icons/baseline-supervisor_account.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else-if="userRole === 'PARENT'"
                            src="/img/icons/ic_devices_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img v-else src="/img/icons/ic_person_black.svg" alt="" aria-hidden="true">
                        <span class="truncate">{{ t(getTitleUser) }}</span>
                    </div>
                </div>
            </div>

            <div v-if="isMainState" class="toolbar-menu">
                <ThemeSwitcher :i18n="ctx.i18n" />
                <button
                    type="button"
                    class="toolbar-settings icon-pointer"
                    :title="t('APP.SETTINGS_LINK.TOOLTIP')"
                    :aria-label="t('APP.SETTINGS_LINK.TOOLTIP')"
                    @click="goToSettings"
                >
                    <img src="/img/icons/baseline-settings.svg" alt="" aria-hidden="true">
                </button>
                <DropdownMenu :content="mainDropdownContent" />
            </div>
        </div>
    </header>
</template>
