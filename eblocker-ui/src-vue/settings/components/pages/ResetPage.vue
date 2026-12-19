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
const isResetting = ref(false);

function openConfirmationDialog(): void {
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.FACTORY_RESET_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        isResetting.value = true;
        ctx.factoryReset.factoryReset().then(() => {
            ctx.router.goToState('factoryResetScreen');
        }).catch(() => undefined).finally(() => {
            isResetting.value = false;
        });
    }).catch(() => undefined);
}
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/reset/help-reset.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.LABEL') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART1') }}</p>
            <p><strong>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART2') }}</strong></p>
            <p>
                {{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART3_PRE') }}
                <a class="settings-orange-link" target="_blank" rel="noopener noreferrer" :href="i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART3_LINK')">
                    {{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART3_LABEL') }}
                </a>
                {{ i18n.t('ADMINCONSOLE.FACTORY_RESET.EXPLAIN_PART3_POST') }}
            </p>
            <button type="button" class="eb-button eb-button-danger-outline" :disabled="isResetting" @click="openConfirmationDialog">
                {{ i18n.t('ADMINCONSOLE.FACTORY_RESET.ACTION.RESET') }}
            </button>
        </div>
    </div>
</template>
