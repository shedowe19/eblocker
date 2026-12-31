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
import { dashboardContextKey } from '../../context';
import type { DashboardDevice, DashboardUser } from '../../types';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const users = ref<DashboardUser[]>([]);
const operatingUser = ref<DashboardUser>({ id: 0 });
const assignedUser = ref<DashboardUser>({ id: 0 });
const opModel = ref<number | undefined>(undefined);
let returnedUser: DashboardUser = { id: 0, containsPin: false };
let lockedUser: DashboardUser = { id: 2, name: 'USER.CARD.LABEL_LOCKED_USER', containsPin: true };
let updateTimer: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const iconPath = computed(() => {
    const user = operatingUser.value;
    if (user && typeof user.userRole === 'string' && user.userRole !== 'OTHER') {
        if (user.userRole === 'CHILD') {
            return '/img/icons/icons8-teddy-bear.svg';
        }
        if (user.userRole === 'PARENT' && user.nameKey !== 'SHARED.USER.NAME.STANDARD_USER') {
            return '/img/icons/baseline-supervisor_account.svg';
        }
        return '/img/icons/ic_devices_black.svg';
    }
    return '/img/icons/ic_person_black.svg';
});

const sortedUsers = computed(() => users.value.slice().sort((a, b) => {
    const aName = (a.name || '').toUpperCase();
    const bName = (b.name || '').toUpperCase();
    return aName < bName ? -1 : aName > bName ? 1 : 0;
}));

function updateUserList(list1: DashboardUser[], list2: DashboardUser[]): boolean {
    return list1.length !== list2.length ||
        list2.some((newUser) => !list1.some((oldUser) => oldUser.id === newUser.id));
}

function setUsers(rawUsers: DashboardUser[], device: DashboardDevice): void {
    if (!device || typeof device !== 'object') {
        return;
    }
    const newList = ctx.userService.getUsersWithPinAsList(rawUsers, device.assignedUser);
    if (updateUserList(users.value, newList)) {
        users.value = newList;
    }
    const current = ctx.userService.getUserById(device.operatingUser) ||
        ctx.userService.getUserById(device.assignedUser) || { id: 0 };
    operatingUser.value = current;
    opModel.value = current.id;
    const assigned = ctx.userService.getUserById(device.assignedUser) || { id: 0 };
    assignedUser.value = assigned;
    returnedUser = {
        id: 0,
        containsPin: assigned.containsPin === true,
        name: assigned.name,
        nameKey: assigned.nameKey
    };
    lockedUser = {
        id: 2,
        name: 'USER.CARD.LABEL_LOCKED_USER',
        containsPin: true
    };
}

async function loadData(reload?: boolean): Promise<void> {
    try {
        const responses = await Promise.all([
            ctx.deviceService.getDevice(reload),
            ctx.userService.getUsers(reload)
        ]);
        if (responses[0].data && typeof responses[0].data === 'object' &&
            responses[1].data && typeof responses[1].data === 'object') {
            setUsers(responses[1].data, responses[0].data);
            if (reload) {
                ctx.cards.scheduleDashboardReload(true);
            }
        }
    } catch (e) {
        // handled by services
    }
}

function onOk(user: DashboardUser, pin?: string): Promise<unknown> {
    return ctx.userService.setOperatingUser(user, pin);
}

function onLock(): Promise<unknown> {
    return ctx.userService.setOperatingUser(lockedUser);
}

async function setOperatingUser(user: DashboardUser | undefined, mode: 'askForPin' | 'confirmLock'): Promise<void> {
    if (!user) {
        return;
    }
    if (mode === 'askForPin' && !user.containsPin) {
        try {
            await onOk(user, undefined);
            await loadData(true);
        } catch (e) {
            // ignore
        }
        return;
    }
    await ctx.dialog.userProvidePin(
        user,
        operatingUser.value.containsPin === true,
        mode,
        onOk,
        onLock
    );
    await loadData(true);
}

function changeUser(): void {
    const user = ctx.userService.getUserById(opModel.value);
    void setOperatingUser(user, 'askForPin');
}

function returnDevice(): void {
    void setOperatingUser(returnedUser, 'askForPin');
}

function lockInternet(): void {
    void setOperatingUser(lockedUser, 'confirmLock');
}

function changePin(): void {
    void ctx.dialog.userChangePin({ ...operatingUser.value }).then((result) => {
        if (result && typeof result === 'object' && (result as DashboardUser).containsPin) {
            operatingUser.value = { ...operatingUser.value, containsPin: true };
        }
    });
}

function onSelectChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    opModel.value = value === '' ? undefined : Number(value);
    changeUser();
}

onMounted(() => {
    ctx.dataService.registerComponentAsServiceListener('USER', 'UserService');
    ctx.dataService.registerComponentAsServiceListener('USER', 'DeviceService');
    void loadData(false);
    updateTimer = setInterval(() => {
        void loadData(false);
    }, 5000);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('USER');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateTimer !== undefined) {
        clearInterval(updateTimer);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('USER', 'UserService');
    ctx.dataService.unregisterComponentAsServiceListener('USER', 'DeviceService');
});
</script>

<template>
    <DashboardCard
        :icon="iconPath"
        :card-title="t('USER.CARD.TITLE')"
        tooltip="USER.CARD.TOOLTIP_CARD"
        :card-id="cardId"
    >
        <template #content>
            <div class="user-card">
                <div class="user-row">
                    <span class="user-label">{{ t('USER.CARD.LABEL_ASSIGNED_USER') }}</span>
                    <span class="user-value">{{ t(assignedUser.name || assignedUser.nameKey || '') }}</span>
                </div>
                <div v-if="operatingUser.id !== 2" class="user-row">
                    <span class="user-label">{{ t('USER.CARD.LABEL_OPERATING_USER') }}</span>
                    <div class="user-select-wrapper">
                        <select
                            class="dashboard-select user-select"
                            :value="opModel"
                            :aria-label="t('USER.CARD.LABEL_SELECT_USER')"
                            @change="onSelectChange"
                        >
                            <option v-if="opModel === undefined" value="">{{ t('USER.CARD.LABEL_SELECT_USER') }}</option>
                            <option v-for="user in sortedUsers" :key="user.id" :value="user.id">
                                {{ t(user.name || user.nameKey || '') }}
                            </option>
                        </select>
                    </div>
                    <button
                        v-if="operatingUser.id !== assignedUser.id"
                        type="button"
                        class="eb-button eb-button-flat user-return-button"
                        :title="t('USER.CARD.LABEL_ASSIGNED_USER')"
                        :aria-label="t('USER.CARD.ARIA.RETURN_DEVICE')"
                        @click="returnDevice"
                    >
                        <img src="/img/icons/baseline-keyboard_return.svg" alt="" aria-hidden="true">
                    </button>
                </div>
                <div v-else class="user-locked-row">
                    <span>{{ t('USER.CARD.LABEL_LOCKED_USER') }}</span>
                </div>
            </div>
        </template>
        <template #actions>
            <template v-if="operatingUser.id !== 2">
                <button type="button" class="eb-button eb-button-flat" @click="changePin">
                    {{ operatingUser.containsPin ? t('USER.CARD.ACTION.CHANGE_PIN') : t('USER.CARD.ACTION.SET_PIN') }}
                </button>
                <button
                    v-if="operatingUser.containsPin"
                    type="button"
                    class="eb-button eb-button-flat"
                    @click="lockInternet"
                >{{ t('USER.CARD.ACTION.LOCK_ACCESS') }}</button>
            </template>
            <button
                v-else
                type="button"
                class="eb-button eb-button-flat"
                @click="returnDevice"
            >{{ t('USER.CARD.ACTION.UNLOCK_ACCESS') }}</button>
        </template>
    </DashboardCard>
</template>
