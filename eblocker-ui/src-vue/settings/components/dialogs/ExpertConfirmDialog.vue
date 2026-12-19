<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, true)">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.TEXT') }}</p>
                <p v-if="entry.props.eblockerIsDhcp">{{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.WARN_DHCP_DISABLE') }}</p>
                <p v-if="entry.props.eblockerIsDhcp">{{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.WARN_RESTART') }}</p>
                <p v-else>{{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.WARN_RESTART_EXTERN') }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EXPERT_NETWORK_CONFIRM.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
