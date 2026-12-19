<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();
const hideWarnings = ref(!props.entry.props.showWarnings);
const infoUrl = computed(() => i18n.t('SHARED.DIALOG.TOR.ACTIVATION.MORE_INFO_URL'));
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('SHARED.DIALOG.TOR.ACTIVATION.TITLE')" @dismiss="cancel(entry, !hideWarnings)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, !hideWarnings)">
            <h2 class="settings-dialog-title">{{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p>{{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.BODY_TEXT1') }}</p>
                <p>{{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.BODY_TEXT2') }}</p>
                <p>
                    <a :href="infoUrl" target="_blank" rel="noopener noreferrer" class="settings-orange-link">
                        {{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.MORE_INFO_URL_TEXT') }}
                    </a>
                </p>
                <label class="settings-checkbox">
                    <input v-model="hideWarnings" type="checkbox">
                    <span>{{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.SHOW_WARNINGS_CAPTION') }}</span>
                </label>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry, !hideWarnings)">
                    {{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.BUTTON.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('SHARED.DIALOG.TOR.ACTIVATION.BUTTON.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
