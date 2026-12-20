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
import { inject, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const route = ctx.route;
const params = route.value.name === 'redirect-options'
    ? route.value
    : { txid: '', originalDomain: '', targetDomain: '', listName: '' };

const txid = params.txid;
const originalDomain = params.originalDomain;
const targetDomain = params.targetDomain;
const listName = params.listName || '';
const remember = ref(false);

async function redirect(decision: string): Promise<void> {
    if (remember.value) {
        try {
            const response = await ctx.api.put(`/redirect/${decision}/${txid}`);
            ctx.logger.debug('Saved redirect decision: ' + JSON.stringify(response.data));
        } catch (e) {
            ctx.logger.error('Could not save redirect decision', e);
        }
    }
    browserNavigation.replace(`/redirect/${decision}/${txid}`);
}
</script>

<template>
    <WizardPage :title="t('REDIRECT.REDIRECT_OPTIONS.TITLE')">
        <p v-if="listName" class="redirect-source-list">
            {{ t('SQUID_BLOCKER.SOURCE_LIST') }}: <strong>{{ listName }}</strong>
        </p>
        <div class="redirect-text-block">
            <p>{{ t('REDIRECT.REDIRECT_OPTIONS.TEXT_1') }}</p>
            <p class="redirect-link">
                <span>{{ t('REDIRECT.REDIRECT_OPTIONS.TEXT_2A') }}</span>
                <b>{{ originalDomain }}</b><span>{{ t('REDIRECT.REDIRECT_OPTIONS.TEXT_2B') }}</span>
            </p>
            <p class="redirect-link">
                <span>{{ t('REDIRECT.REDIRECT_OPTIONS.TEXT_3A') }}</span>
                <b>{{ targetDomain }}</b><span>{{ t('REDIRECT.REDIRECT_OPTIONS.TEXT_3B') }}</span>
            </p>
        </div>
        <div class="redirect-actions">
            <button
                type="button"
                class="eb-button eb-button-primary"
                @click="redirect('PASS')"
            >{{ t('REDIRECT.REDIRECT_OPTIONS.ACTION.CONTINUE') }}</button>
            <button
                type="button"
                class="eb-button eb-button-secondary redirect-shortcut"
                :title="targetDomain"
                @click="redirect('REDIRECT')"
            >
                <span>{{ t('REDIRECT.REDIRECT_OPTIONS.ACTION.SHORTCUT') }}</span>
                <span>{{ targetDomain }}</span>
            </button>
        </div>
        <label class="dashboard-checkbox-label redirect-remember">
            <input v-model="remember" type="checkbox">
            <span>{{ t('REDIRECT.REDIRECT_OPTIONS.REMEMBER_LABEL') }}</span>
        </label>
    </WizardPage>
</template>
