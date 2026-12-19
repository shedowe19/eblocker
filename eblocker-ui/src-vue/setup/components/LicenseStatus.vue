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
import { computed, inject, onMounted, ref } from 'vue';
import { setupContextKey } from '../context';
import type { RegistrationInfo } from '../../shared/types';
import { formatDate, type DateInput } from '../../shared/utils/dates';

const ctx = inject(setupContextKey)!;
const t = ctx.i18n.t;

const license = ref<RegistrationInfo | null>(null);

const registrationState = computed(() => license.value && license.value.registrationState);
const isLocalLicense = computed(() => license.value?.localMode === true);
const isFallbackLicense = computed(() => registrationState.value === 'OK_UNREGISTERED' && !isLocalLicense.value);
const isRegisteredLicense = computed(() => registrationState.value === 'OK' || registrationState.value === 'OK_UNREGISTERED' || isLocalLicense.value);
const displayProductName = computed(() => {
    const productName = license.value && license.value.productInfo && license.value.productInfo.productName;
    return typeof productName === 'string' ? productName.replace(/\s*\(.*\)\s*$/, '') : '';
});
const rawLicenseDate = computed<DateInput>(() => {
    const value = license.value as (RegistrationInfo & { notValidAfter?: DateInput }) | null;
    if (!value) {
        return undefined;
    }
    if (value.licenseNotValidAfter !== undefined) {
        return value.licenseNotValidAfter as DateInput;
    }
    return value.notValidAfter;
});
const displayDate = computed(() => formatDate(
    rawLicenseDate.value,
    t('LICENSE_STATUS.FORMAT_DATE'),
    ctx.i18n.locale.value
));
const hasValidUntil = computed(() => registrationState.value === 'OK' &&
    license.value !== null &&
    !license.value.licenseLifetime &&
    rawLicenseDate.value !== undefined &&
    rawLicenseDate.value !== null &&
    rawLicenseDate.value !== '');

function openConsole(): void {
    window.open('/', 'eblocker.console');
}

onMounted(async () => {
    const loaded = await ctx.services.loadLicenseStatus();
    if (loaded) {
        license.value = loaded;
    }
});
</script>

<template>
    <div class="setup-license-row" :class="{ 'setup-padding-top': isRegisteredLicense }">
        <span class="setup-status-label">{{ t('LICENSE_STATUS.REGISTERED') }}</span>

        <div v-if="registrationState === 'NEW' && !isLocalLicense" class="setup-status-value setup-license-new">
            <img
                src="/img/icons/ic_error.svg"
                class="content-error setup-status-icon"
                alt=""
                aria-hidden="true"
            >
            <button type="button" class="eb-button eb-button-flat" @click="openConsole">
                {{ t('LICENSE_STATUS.BUTTON.ACTIVATE') }}
            </button>
        </div>

        <div v-else-if="isRegisteredLicense" class="setup-status-value setup-license-ok">
            <span v-if="displayProductName">{{ displayProductName }}</span>
            <span v-if="isLocalLicense" class="setup-license-local">
                <template v-if="displayProductName">({{ t('LICENSE_STATUS.LOCAL') }})</template>
                <template v-else>{{ t('LICENSE_STATUS.LOCAL') }}</template>
            </span>
            <span v-else-if="isFallbackLicense" class="setup-license-fallback">
                <template v-if="displayProductName">({{ t('LICENSE_STATUS.FALLBACK') }})</template>
                <template v-else>{{ t('LICENSE_STATUS.FALLBACK') }}</template>
            </span>
            <span v-else-if="!displayProductName" class="setup-license-fallback">
                {{ t('LICENSE_STATUS.OK') }}
            </span>
            <span v-if="hasValidUntil" class="setup-license-valid">
                ({{ t('LICENSE_STATUS.VALID_TILL') }} {{ displayDate }})
            </span>
        </div>

        <div v-else class="setup-status-value"></div>
    </div>
</template>
