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
import SafeRichText from '../SafeRichText.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const title = computed(() => {
    if (props.entry.props.titleText) {
        return props.entry.props.titleText;
    }
    return props.entry.props.titleKey ? i18n.t(props.entry.props.titleKey) : '';
});
const texts = computed<string[]>(() => {
    const p = props.entry.props;
    if (Array.isArray(p.textKeys) && p.textKeys.length > 0) {
        return (p.textKeys as string[])
            .filter((key) => !key.startsWith('HELP_ICON.TAB.'))
            .map((key) => i18n.t(key))
            .filter((text) => text.length > 0);
    }
    if (Array.isArray(p.texts)) {
        return p.texts as string[];
    }
    const result: string[] = [];
    if (p.textText) {
        result.push(i18n.t(p.textText, p.textParams));
    } else if (p.textKey) {
        result.push(i18n.t(p.textKey, p.textParams));
    }
    if (p.additionalTextKey) {
        result.push(i18n.t(p.additionalTextKey, p.textParams));
    }
    if (p.moreAdditionalTextKey) {
        result.push(i18n.t(p.moreAdditionalTextKey, p.textParams));
    }
    return result;
});
const richText = computed(() => props.entry.props.richText === true);
const okLabel = computed(() => i18n.t(props.entry.props.okKey || 'HELP_ICON.BUTTON.CLOSE'));
</script>

<template>
    <DialogFrame :dialog-label="title || okLabel" dialog-class="settings-information-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, true)">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-content">
                <template v-for="(text, index) in texts" :key="index">
                    <SafeRichText v-if="richText" tag="p" class="settings-pre-line" :text="text" />
                    <p v-else class="settings-pre-line">{{ text }}</p>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <button type="submit" class="eb-button eb-button-primary">{{ okLabel }}</button>
            </div>
        </form>
    </DialogFrame>
</template>
