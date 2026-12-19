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
import { controlbarContextKey } from '../context';
import { useDropdown } from '../composables/useDropdown';
import type { ControlbarUser } from '../types';
import ControlbarButton from './ControlbarButton.vue';

interface UserOption {
    key: string;
    name?: string;
    labelKey: string;
    imageUrl?: string;
    onlyWhenNotOwner?: boolean;
    onlyWhenNotLocked?: boolean;
    action: () => void;
}

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const { rootRef, isOpen, toggleSelect, closeDropdown } = useDropdown('CONTROLBAR.MENU.USER.LABEL');

const users = ref<ControlbarUser[]>(ctx.user.getAllUsers() ? [...ctx.user.getAllUsers()!] : []);
const operatingUser = ref<ControlbarUser>(ctx.user.getOperatingUser() || {});
const assignedUser = ref<ControlbarUser>(ctx.user.getAssignedUser() || {});
const returnedUser: ControlbarUser = {
    id: 0,
    containsPin: assignedUser.value.containsPin,
    name: assignedUser.value.name,
    nameKey: assignedUser.value.nameKey
};
const lockedUser: ControlbarUser = {
    id: 2,
    containsPin: true
};

const imageLabelKey = computed(() => operatingUser.value.system
    ? 'CONTROLBAR.MENU.USER.LABEL_SYSTEM'
    : (operatingUser.value.name || ''));
const buttonLabel = computed(() => t(imageLabelKey.value));
const buttonImageUrl = computed(() => operatingUser.value.system
    ? '/img/icons/ic_person_outline_black.svg'
    : '/img/icons/ic_person_black.svg');
const buttonTooltip = computed(() => t('CONTROLBAR.MENU.USER.TOOLTIP', {
    param: t(imageLabelKey.value)
}));

const options: UserOption[] = [
    {
        key: 'returnDevice',
        labelKey: 'CONTROLBAR.MENU.USER.ACTIONS.RETURN_DEVICE',
        imageUrl: '/img/icons/baseline-keyboard_return.svg',
        onlyWhenNotOwner: true,
        onlyWhenNotLocked: true,
        action: returnDevice
    },
    {
        key: 'lockInternet',
        name: 'lock_internet',
        labelKey: 'CONTROLBAR.MENU.USER.ACTIONS.LOCK_INTERNET',
        imageUrl: '/img/icons/ic_lock_black.svg',
        action: lockInternet
    },
    {
        key: 'changePin',
        labelKey: 'CONTROLBAR.MENU.USER.ACTIONS.CHANGE_PIN',
        imageUrl: '/img/icons/ic_dialpad_black.svg',
        onlyWhenNotLocked: true,
        action: changePin
    },
    {
        key: 'changeUser',
        labelKey: 'CONTROLBAR.MENU.USER.ACTIONS.CHANGE_USER',
        action: () => undefined
    }
];

function isLocked(): boolean {
    return operatingUser.value.id === 2;
}

function isOwner(): boolean {
    return assignedUser.value.id === operatingUser.value.id;
}

function visibleOptions(): UserOption[] {
    return options.filter((option) => {
        if (option.key === 'changeUser') {
            return false;
        }
        if (option.imageUrl === undefined) {
            return false;
        }
        if (option.onlyWhenNotOwner === true && isOwner()) {
            return false;
        }
        if (option.onlyWhenNotLocked === true && isLocked()) {
            return false;
        }
        if (option.name === 'lock_internet') {
            return !operatingUser.value.system && Boolean(operatingUser.value.containsPin);
        }
        return true;
    });
}

function displayUserName(user: ControlbarUser | undefined): string {
    return t((user && user.name) || '');
}

function userTooltip(user: ControlbarUser | undefined): string {
    return displayUserName(user);
}

function changeUserLabel(): string {
    const changeUser = options.find((option) => option.key === 'changeUser');
    return changeUser ? t(changeUser.labelKey) : t('CONTROLBAR.MENU.USER.ACTIONS.CHANGE_USER');
}

function returnDevice(): void {
    setOperatingUser(returnedUser, 'askForPin');
}

function lockInternet(): void {
    setOperatingUser(lockedUser, 'confirmLock');
}

function changePin(): void {
    ctx.dialog.open({ kind: 'pin-change', module: operatingUser.value }).catch(() => undefined);
    closeDropdown.now();
}

function changeUser(user: ControlbarUser): void {
    setOperatingUser(user, 'askForPin');
}

function setOperatingUser(user: ControlbarUser, mode: 'askForPin' | 'confirmLock' | 'selectUser'): void {
    if (!user.containsPin) {
        ctx.user.setOperatingUser(user).then(() => {
            ctx.reloadWindow();
        }, () => undefined);
        return;
    }

    ctx.dialog.open<unknown>({
        kind: 'pin-provide',
        user,
        mode,
        lockEnabled: Boolean(operatingUser.value.containsPin),
        users: [],
        onOk: (selectedUser, pin) => ctx.user.setOperatingUser(selectedUser, pin),
        onLock: () => ctx.user.setOperatingUser(lockedUser),
        onCancel: () => undefined
    }).then(() => {
        ctx.reloadWindow();
    }, () => undefined);
    closeDropdown.now();
}

onMounted(() => {
    void ctx.device.getDevice().catch((error) => {
        ctx.logger.error('Error loading device for user component: ', error);
    });
});

defineExpose({
    users,
    operatingUser,
    assignedUser,
    setOperatingUser
});
</script>

<template>
    <div ref="rootRef" class="controlbar-dropdown-root">
        <ControlbarButton
            :label="buttonLabel"
            :image-url="buttonImageUrl"
            :tooltip="buttonTooltip"
            :tooltip-disabled="isOpen"
            has-popup
            :expanded="isOpen"
            @click="toggleSelect"
        />

        <div v-show="isOpen" class="controlbar-dropdown-menu user-menu" role="menu">
            <div class="user-menu-name user-menu-assigned" :title="userTooltip(assignedUser)">
                <span>{{ t('CONTROLBAR.MENU.USER.MENU.LABEL_ASSIGNED_USER') }} {{ displayUserName(assignedUser) }}</span>
            </div>

            <div v-if="assignedUser.id !== operatingUser.id" class="controlbar-divider user-menu-divider"></div>

            <div v-if="assignedUser.id !== operatingUser.id" class="user-menu-name user-menu-operating">
                <span v-if="operatingUser.id !== 2" :title="userTooltip(operatingUser)">
                    {{ t('CONTROLBAR.MENU.USER.MENU.LABEL_OPERATING_USER') }} {{ displayUserName(operatingUser) }}
                </span>
                <span v-else>{{ t('CONTROLBAR.MENU.USER.LABEL_NO_OP') }}</span>
            </div>

            <div v-if="operatingUser.id !== 2" class="controlbar-dropdown-all-options user-menu-options">
                <div
                    v-for="option in visibleOptions()"
                    :key="option.key"
                    class="controlbar-dropdown-option user-menu-option"
                    @click="option.action()"
                >
                    <span class="user-menu-option-icon">
                        <img
                            class="icon-opacity"
                            :src="option.imageUrl"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="user-menu-option-label">
                        <span>{{ t(option.labelKey) }}</span>
                    </span>
                </div>
            </div>

            <div v-if="users.length > 0" class="controlbar-dropdown-all-options user-menu-users">
                <div class="controlbar-divider"></div>
                <div class="user-menu-change-user-label">
                    <span>{{ changeUserLabel() }}</span>
                </div>
                <div
                    v-for="user in users"
                    :key="user.id"
                    class="controlbar-dropdown-option user-menu-option"
                    @click="changeUser(user)"
                >
                    <span class="user-menu-user-icon">
                        <img
                            class="icon-opacity"
                            :src="buttonImageUrl"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="user-menu-option-label">
                        <span>{{ displayUserName(user) }}</span>
                    </span>
                </div>
            </div>
        </div>
    </div>
</template>
