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
import { computed } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const title = computed(() => {
    if (props.entry.props.titleText) {
        return props.entry.props.titleText;
    }
    return props.entry.props.titleKey ? i18n.t(props.entry.props.titleKey) : '';
});
const text = computed(() => {
    if (props.entry.props.textText) {
        return i18n.t(props.entry.props.textText, props.entry.props.textParams);
    }
    return props.entry.props.textKey ? i18n.t(props.entry.props.textKey, props.entry.props.textParams) : '';
});
const additionalText = computed(() => props.entry.props.additionalTextKey
    ? i18n.t(props.entry.props.additionalTextKey, props.entry.props.textParams) : '');
const moreAdditionalText = computed(() => props.entry.props.moreAdditionalTextKey
    ? i18n.t(props.entry.props.moreAdditionalTextKey, props.entry.props.textParams) : '');
const okLabel = computed(() => i18n.t(props.entry.props.okKey || 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.ACTION.OK'));
const cancelLabel = computed(() => i18n.t(props.entry.props.cancelKey || 'ADMINCONSOLE.DIALOG.DELETE_CONFIRM.ACTION.CANCEL'));
</script>

<template>
    <DialogFrame :dialog-label="title" dialog-class="settings-confirm-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, true)">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-content">
                <p v-if="text" class="settings-pre-line">{{ text }}</p>
                <p v-if="additionalText" class="settings-pre-line">{{ additionalText }}</p>
                <p v-if="moreAdditionalText" class="settings-pre-line">{{ moreAdditionalText }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button v-if="!entry.props.hideCancel" type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ cancelLabel }}
                </button>
                <button type="submit" class="eb-button" :class="entry.props.danger ? 'eb-button-danger' : 'eb-button-primary'">
                    {{ okLabel }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
