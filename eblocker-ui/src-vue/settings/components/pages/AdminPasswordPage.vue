<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const enabled = ref(ctx.security.isPasswordRequired());

function assignUserToCurrentDevice(user: Record<string, any>): void {
    ctx.device.getAll().then((response) => {
        response.data.forEach((device) => {
            if (device.isCurrentDevice) {
                device.assignedUser = user.id;
                device.operatingUser = user.id;
                ctx.device.update(device.id, device).catch(() => undefined);
            }
        });
    }).catch(() => undefined);
}

function ensureDefaultParent(): void {
    ctx.users.getAll(true).then((response) => {
        let defaultParent = response.data.find((user) =>
            user.userRole === 'PARENT' && user.nameKey === 'SHARED.USER.NAME.DEFAULT_PARENT');
        if (defaultParent === undefined) {
            const empty = ctx.users.getEmptyUser();
            empty.name = i18n.t('SHARED.USER.NAME.DEFAULT_PARENT');
            empty.nameKey = 'SHARED.USER.NAME.DEFAULT_PARENT';
            empty.userRole = 'PARENT';
            ctx.users.createUserWithProfile(empty).then((newUser) => {
                if (newUser) {
                    assignUserToCurrentDevice(newUser);
                }
            }).catch((error) => {
                ctx.logger.error('Unable to create default parent ', error);
            });
        } else {
            assignUserToCurrentDevice(defaultParent);
        }
    }).catch(() => undefined);
}

function openChangePasswordDialog(enable: boolean): Promise<unknown> {
    return ctx.dialogService.openPassword(enable, ctx.security.isPasswordRequired()).then((response) => {
        if (enable) {
            ensureDefaultParent();
        }
        return response;
    });
}

function togglePasswordRequired(): void {
    if (ctx.security.isPasswordRequired()) {
        openChangePasswordDialog(false).then(() => {
            enabled.value = false;
            ctx.security.isPasswordRequired(false);
            ctx.notifications.info('ADMINCONSOLE.ADMIN_PASSWORD.NOTIFICATION.INFO_PASSWORD_DISABLED');
        }).catch(() => {
            enabled.value = true;
        });
    } else {
        openChangePasswordDialog(true).then(() => {
            enabled.value = true;
            ctx.security.isPasswordRequired(true);
            ctx.notifications.info('ADMINCONSOLE.ADMIN_PASSWORD.NOTIFICATION.INFO_PASSWORD_ENABLED');
        }).catch(() => {
            enabled.value = false;
        });
    }
}

function changePassword(): void {
    openChangePasswordDialog(true).then(() => {
        ctx.notifications.info('ADMINCONSOLE.ADMIN_PASSWORD.NOTIFICATION.INFO_PASSWORD_CHANGED');
    }).catch(() => undefined);
}
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/adminPassword/help-admin-password.template.html" />
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="enabled" type="checkbox" @change="togglePasswordRequired">
                <span>{{ i18n.t(enabled
                    ? 'ADMINCONSOLE.ADMIN_PASSWORD.LABEL_PASSWORD_ENABLED'
                    : 'ADMINCONSOLE.ADMIN_PASSWORD.LABEL_PASSWORD_DISABLED') }}</span>
            </label>
            <p v-if="!enabled">{{ i18n.t('ADMINCONSOLE.ADMIN_PASSWORD.NO_PASSWORD_TEXT') }}</p>
            <div v-else>
                <button type="button" class="eb-button eb-button-secondary" @click="changePassword">
                    {{ i18n.t('ADMINCONSOLE.ADMIN_PASSWORD.ACTION.CHANGE_PASSWORD') }}
                </button>
            </div>
        </div>
    </div>
</template>
