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
import { computed, inject } from 'vue';
import { settingsContextKey } from '../context';
import { helpContent } from '../helpContent';
import { resolveHelpTopicForTemplate } from '../helpContext';

const props = defineProps<{ template: string; inline?: boolean; iconOnly?: boolean; asDialog?: boolean }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const content = computed(() => {
    const key = props.template.replace(/^app\/components\//, '');
    return helpContent[key];
});

const paragraphs = computed(() => {
    const keys = content.value ? content.value.keys : [];
    return keys.filter((key) => !key.startsWith('HELP_ICON.TAB.')).map((key) => i18n.t(key));
});

function openHelp(): void {
    const topic = resolveHelpTopicForTemplate(props.template);
    if (topic && typeof ctx.openHelp === 'function') {
        ctx.openHelp({ topic });
        return;
    }
    void ctx.dialogService.information({
        titleKey: content.value && content.value.titleKey ? content.value.titleKey : 'HELP_ICON.ICON',
        textKeys: content.value ? content.value.keys.filter((key) => i18n.has(key)) : [],
        richText: true
    }).catch(() => undefined);
}
</script>

<template>
    <span v-if="inline" class="settings-help-inline" :class="{ 'as-dialog': asDialog }">
        <button type="button" class="settings-help-button" :aria-label="i18n.t('HELP_ICON.ICON')" @click="openHelp">
            <img class="settings-help-icon" src="/img/icons/ic_help_outline.svg" alt="" aria-hidden="true">
            <span v-if="!iconOnly" class="settings-help-label">{{ i18n.t('HELP_ICON.ICON') }}</span>
        </button>
    </span>
    <span v-else class="settings-help-icon-wrap">
        <button type="button" class="settings-help-button" :aria-label="i18n.t('HELP_ICON.ICON')" @click="openHelp">
            <img class="settings-help-icon" src="/img/icons/ic_help_outline.svg" alt="" aria-hidden="true">
            <span class="settings-help-label">{{ i18n.t('HELP_ICON.ICON') }}</span>
        </button>
    </span>
</template>
