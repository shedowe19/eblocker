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
import { browserNavigation } from '../../utils/navigation';
import { inject } from 'vue';
import { dashboardContextKey } from '../../context';
import { truncateDomain } from '../../utils/format';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const route = ctx.route;
const params = route.value.name === 'blocked' ? route.value.params : {};

const target = params.target || '';
const isBackButtonAvailable = window.history.length > 1;

function back(): void {
    browserNavigation.back();
}

function retry(): void {
    browserNavigation.replace(target);
}
</script>

<template>
    <WizardPage :title="t('SQUID_BLOCKER.BLOCKED_WHITELISTED.TITLE')">
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.BLOCKED_WHITELISTED.TARGET') }}</span>
            <span class="wizard-target-bold">{{ truncateDomain(target) }}</span>
        </div>
        <div class="wizard-message-block">
            <p>{{ t('SQUID_BLOCKER.BLOCKED_WHITELISTED.MESSAGE') }}</p>
        </div>
        <div class="wizard-actions-row wizard-actions-end">
            <button
                type="button"
                class="eb-button eb-button-primary"
                :disabled="!isBackButtonAvailable"
                @click="back"
            >{{ t('SQUID_BLOCKER.BLOCKED_WHITELISTED.ACTION.BACK') }}</button>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                @click="retry"
            >{{ t('SQUID_BLOCKER.BLOCKED_WHITELISTED.ACTION.RETRY') }}</button>
        </div>
    </WizardPage>
</template>
