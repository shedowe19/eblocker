<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

function confirmShutdownOrReboot(rebooting: boolean): void {
    ctx.dialogService.confirm({
        titleKey: rebooting ? 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.REBOOT_TITLE' : 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.SHUTDOWN_TITLE',
        textKey: rebooting ? 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.REBOOT_TEXT' : 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.SHUTDOWN_TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        ctx.system.setCurrentProcess(rebooting ? 'RESTART' : 'SHUTDOWN');
        const action = rebooting ? ctx.system.reboot.bind(ctx.system) : ctx.system.shutdown.bind(ctx.system);
        action().catch((reason) => {
            ctx.logger.error('Could not shut down or reboot eBlocker', reason);
            ctx.notifications.error('ADMINCONSOLE.STATUS.ERROR.' + (rebooting ? 'REBOOT' : 'SHUTDOWN'), reason);
        }).finally(() => {
            ctx.router.goToState('standby');
        });
    }).catch(() => undefined);
}
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/status/help-status.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.STATUS.LABEL') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.STATUS.EXPLANATION') }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-danger-outline" @click="confirmShutdownOrReboot(false)">
                    {{ i18n.t('ADMINCONSOLE.STATUS.ACTION.SHUTDOWN') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" @click="confirmShutdownOrReboot(true)">
                    {{ i18n.t('ADMINCONSOLE.STATUS.ACTION.REBOOT') }}
                </button>
            </div>
        </div>
    </div>
</template>
