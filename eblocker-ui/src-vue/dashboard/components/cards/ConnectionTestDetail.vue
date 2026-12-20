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
import { dashboardContextKey } from '../../context';
import type { ConnectionTestEvaluation } from '../../types';

const props = withDefaults(defineProps<{
    checksStatus: { running: boolean; resultsPresent: boolean };
    checkResult?: ConnectionTestEvaluation;
    showUsageAsText?: boolean;
    showExplanations?: boolean;
    testLabel: string;
}>(), {
    checkResult: undefined,
    showUsageAsText: false,
    showExplanations: false
});

const emit = defineEmits<{ (e: 'update:showExplanations', value: boolean): void }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const ok = computed(() => props.checkResult ? props.checkResult.ok === true : false);
const expected = computed(() => props.checkResult ? props.checkResult.expected === true : false);
const expl = computed(() => props.checkResult && Array.isArray(props.checkResult.expl) ? props.checkResult.expl : []);
const showNotUsed = computed(() => props.showUsageAsText && props.checksStatus.resultsPresent &&
    props.checkResult !== undefined && ok.value !== expected.value);
const isExplandable = computed(() => !props.checksStatus.running && props.checkResult !== undefined &&
    ((ok.value && !expected.value) || (!ok.value && !expected.value)));

function toggleExplanations(): void {
    emit('update:showExplanations', !props.showExplanations);
}
</script>

<template>
    <div class="connection-test-detail">
        <div class="connection-test-detail-row">
            <span class="connection-test-label">
                {{ t(testLabel) }}
                <span v-if="showNotUsed">{{ t('CONNECTION_TEST.CARD.RESULT.NOT_USED') }}</span>
            </span>
            <span class="connection-test-icon">
                <span
                    v-if="checksStatus.running"
                    class="eb-spinner small-spinner"
                    role="status"
                    :aria-label="t('CONNECTION_TEST.CARD.RESULT.TOOLTIP.PROGRESS')"
                ></span>
                <template v-else-if="checkResult">
                    <span
                        v-if="ok && expected"
                        class="detail-icon"
                        :aria-label="t('CONNECTION_TEST.CARD.RESULT.TOOLTIP.OK_EXPECTED')"
                    >
                        <img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="" aria-hidden="true">
                    </span>
                    <button
                        v-else-if="ok && !expected"
                        type="button"
                        class="detail-icon detail-toggle icon-pointer"
                        :aria-label="t('CONNECTION_TEST.CARD.RESULT.TOOLTIP.OK_UNEXPECTED')"
                        :aria-expanded="showExplanations ? 'true' : 'false'"
                        @click="toggleExplanations"
                    >
                        <img
                            :src="showExplanations ? '/img/icons/ic_keyboard_arrow_up_black.svg' : '/img/icons/ic_keyboard_arrow_down_black.svg'"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-if="showUsageAsText"
                            src="/img/icons/ic_error.svg"
                            class="content-error"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else
                            src="/img/icons/ic_check_circle.svg"
                            class="content-error"
                            alt=""
                            aria-hidden="true"
                        >
                    </button>
                    <span
                        v-else-if="!ok && expected"
                        class="detail-icon"
                        :aria-label="t('CONNECTION_TEST.CARD.RESULT.TOOLTIP.ERROR_EXPECTED')"
                    >
                        <img
                            v-if="showUsageAsText"
                            src="/img/icons/ic_check_circle.svg"
                            class="content-ok"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else
                            src="/img/icons/ic_close_black_24px.svg"
                            class="content-off"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <button
                        v-else
                        type="button"
                        class="detail-icon detail-toggle icon-pointer"
                        :aria-label="t(checkResult.warning ? 'CONNECTION_TEST.CARD.RESULT.TOOLTIP.WARNING' : 'CONNECTION_TEST.CARD.RESULT.TOOLTIP.ERROR_UNEXPECTED')"
                        :aria-expanded="showExplanations ? 'true' : 'false'"
                        @click="toggleExplanations"
                    >
                        <img
                            :src="showExplanations ? '/img/icons/ic_keyboard_arrow_up_black.svg' : '/img/icons/ic_keyboard_arrow_down_black.svg'"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-if="checkResult.warning"
                            src="/img/icons/ic_warning.svg"
                            class="content-warn"
                            alt=""
                            aria-hidden="true"
                        >
                        <img v-else src="/img/icons/ic_error.svg" class="content-error" alt="" aria-hidden="true">
                    </button>
                </template>
            </span>
        </div>
        <div
            v-if="!checksStatus.running && checkResult && showExplanations && !expected"
            class="connection-test-details-box"
        >
            <p>{{ t('CONNECTION_TEST.CARD.RESULT.EXPLANATION.HEADING') }}</p>
            <ul>
                <li v-for="item in expl" :key="item">
                    {{ t('CONNECTION_TEST.CARD.RESULT.EXPLANATION.' + item) }}
                </li>
            </ul>
        </div>
    </div>
</template>
