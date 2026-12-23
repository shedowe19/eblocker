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
import { computed, onMounted, ref } from 'vue';
import { ApiError } from '../../../shared/api/http';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const MAX_RULES = 500;
const MAX_RULE_LENGTH = 512;

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const rulesText = ref('');
const loading = ref(true);
const saving = ref(false);
const loadFailed = ref(false);
const errorKey = ref('');
const errorLine = ref(1);

const title = computed(() => i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.TITLE'));
const description = computed(() => i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.DESCRIPTION'));
const placeholder = 'example.org##.advertisement';

function validateRules(): string[] | undefined {
    const rules = rulesText.value.split('\n')
        .map((line) => line.replace(/\r$/, '').trim())
        .filter((line) => line.length > 0);
    if (rules.length > MAX_RULES) {
        errorKey.value = 'ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.ERROR_TOO_MANY';
        return undefined;
    }
    for (let index = 0; index < rules.length; index++) {
        const rule = rules[index];
        const separator = rule.indexOf('##');
        const invalid = rule.length > MAX_RULE_LENGTH || separator < 1 ||
            rule.slice(separator + 2).trim().length === 0;
        if (invalid) {
            errorKey.value = 'ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.ERROR_LINE';
            errorLine.value = index + 1;
            return undefined;
        }
    }
    return rules;
}

async function save(): Promise<void> {
    if (saving.value || loading.value || loadFailed.value) {
        return;
    }
    errorKey.value = '';
    const rules = validateRules();
    if (!rules) {
        return;
    }
    saving.value = true;
    try {
        await ctx.blockers.updateElementHidingRules(rules);
        resolve(props.entry, true);
    } catch (error) {
        ctx.logger.error('Could not save element hiding rules', error);
        errorKey.value = error instanceof ApiError && error.status === 400
            ? 'ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.ERROR_INVALID'
            : 'ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.ERROR';
    } finally {
        saving.value = false;
    }
}

onMounted(async () => {
    try {
        const response = await ctx.blockers.getElementHidingRules();
        const rules = Array.isArray(response.data) ? response.data : [];
        rulesText.value = rules.join('\n');
    } catch (error) {
        ctx.logger.error('Could not load element hiding rules', error);
        loadFailed.value = true;
        errorKey.value = 'ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.ERROR';
    } finally {
        loading.value = false;
    }
});
</script>

<template>
    <DialogFrame
        :dialog-label="title"
        dialog-class="settings-blocker-dialog settings-element-hiding-dialog"
        @dismiss="cancel(entry)"
    >
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-content">
                <p>{{ description }}</p>
                <div v-if="loading" class="settings-waiting" role="status">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                </div>
                <template v-else>
                    <label class="settings-field">
                        <textarea
                            v-model="rulesText"
                            class="settings-input settings-element-hiding-textarea"
                            rows="9"
                            :disabled="saving || loadFailed"
                            :placeholder="placeholder"
                            :aria-label="title"
                        ></textarea>
                    </label>
                    <p v-if="errorKey" class="settings-field-error" role="alert">
                        {{ i18n.t(errorKey, { line: errorLine }) }}
                    </p>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="saving" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="loading || saving || loadFailed">
                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.SAVE') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
