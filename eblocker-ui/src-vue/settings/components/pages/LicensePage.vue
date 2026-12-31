<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { developerErrorKey } from '../../services/developer';
import { formatLocaleDate } from '../../services/utils';
import { STATES } from '../../states';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const PRO_DEMO_STRING = 'EBL30DAYSTEST';

const licenseType = ref('');
const registrationState = ref('');
const validFrom = ref('');
const validTill = ref('');
const registeredBy = ref('');
const deviceName = ref('');
const productName = ref('');
const featuresText = ref('');
const isFallbackLicense = ref(false);
const isLocalMode = ref(false);
const showActivationButton = ref(true);
const showValidTill = ref(true);
const setupRequired = ref(false);
const isEvaluation = ref(false);
const showResetSection = ref(false);
const developerKey = ref('');
const activatingDeveloperMode = ref(false);
const deactivatingDeveloperMode = ref(false);
const activationError = ref('');
const deactivationError = ref('');

const developerModeActive = computed(() => ctx.developer.state.active === true);
const developerActivatedAt = computed(() => formatLocaleDate(
    ctx.developer.state.activatedAt,
    'ADMINCONSOLE.DEVELOPER.CARD.DATE_FORMAT',
    i18n
) || '');
const developerStatusText = computed(() => developerActivatedAt.value
    ? i18n.t('ADMINCONSOLE.DEVELOPER.CARD.ACTIVE_SINCE', { date: developerActivatedAt.value })
    : i18n.t('ADMINCONSOLE.DEVELOPER.CARD.ACTIVE'));
const developerError = computed(() => developerModeActive.value
    ? deactivationError.value
    : activationError.value);

function dateText(value: unknown, formatKey: string): string {
    if (value === undefined || value === null || value === '') {
        return '';
    }
    return formatLocaleDate(value, formatKey, i18n) || '';
}

function setValues(): void {
    const registrationInfo = ctx.registration.getRegistrationInfo() || {};
    const local = registrationInfo.localMode === true || ctx.registration.isLocalMode();
    isLocalMode.value = local;
    showActivationButton.value = !local && registrationInfo.registrationState !== 'NEW';
    showValidTill.value = !local && !registrationInfo.licenseLifetime;
    isEvaluation.value = ctx.registration.isEvaluationLicense();
    showResetSection.value = !local && registrationInfo.registrationState !== 'NEW' && !isEvaluation.value;
    isFallbackLicense.value = registrationInfo.registrationState === 'OK_UNREGISTERED';

    let productType = 'WOL';
    const productInfo = registrationInfo.productInfo;
    productName.value = productInfo && typeof productInfo.productName === 'string'
        ? productInfo.productName
        : '';
    featuresText.value = productInfo && Array.isArray(productInfo.productFeatures)
        ? productInfo.productFeatures.filter((feature) => typeof feature === 'string' && feature.length > 0).join(', ')
        : '';
    if (productInfo && Array.isArray(productInfo.productFeatures)) {
        if (ctx.registration.hasProductKey('EVL_FAM')) {
            productType = 'FAM_DEMO';
        } else if (ctx.registration.hasProductKey('FAM')) {
            productType = 'FAM';
        } else if (ctx.registration.hasProductKey('PRO')) {
            productType = productInfo.productId === PRO_DEMO_STRING ? 'PRO_DEMO' : 'PRO';
        } else if (ctx.registration.hasProductKey('BAS')) {
            productType = 'BAS';
        }
    }
    licenseType.value = i18n.t('ADMINCONSOLE.LICENSE.LICENSE_TYPE.PRODUCT_TYPE.' + productType);

    if (registrationInfo.licenseExpired) {
        registrationState.value = i18n.t('ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.EXPIRED');
    } else if (registrationInfo.registrationState === 'REVOKED') {
        registrationState.value = i18n.t('ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.REVOKED');
    } else if (registrationInfo.licenseAboutToExpire) {
        registrationState.value = i18n.t('ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.ABOUT_TO_EXPIRE');
    } else if (local && registrationInfo.registrationState === 'OK_UNREGISTERED') {
        registrationState.value = i18n.t('ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.OK_LOCAL');
    } else {
        registrationState.value = i18n.t('ADMINCONSOLE.LICENSE.REGISTRATION_STATE.STATES.' + registrationInfo.registrationState);
    }

    validFrom.value = dateText(registrationInfo.deviceRegisteredAt,
        'ADMINCONSOLE.LICENSE.VALID_FROM.DATE_FORMAT');
    if (registrationInfo.licenseLifetime) {
        validTill.value = i18n.t('ADMINCONSOLE.LICENSE.VALID_TILL.LIFETIME');
    } else {
        validTill.value = dateText(registrationInfo.licenseNotValidAfter,
            'ADMINCONSOLE.LICENSE.VALID_TILL.DATE_FORMAT');
    }
    registeredBy.value = registrationInfo.deviceRegisteredBy !== undefined && registrationInfo.deviceRegisteredBy !== null
        ? String(registrationInfo.deviceRegisteredBy)
        : '';
    deviceName.value = registrationInfo.deviceName !== undefined && registrationInfo.deviceName !== null
        ? String(registrationInfo.deviceName)
        : '';
}

function openLicenseDialog(): void {
    ctx.dialogService.openUpdateLicense().then(() => {
        ctx.registration.loadRegistrationInfo(true).then(() => {
            setValues();
            ctx.notifications.info('ADMINCONSOLE.LICENSE.NOTIFICATION.INFO_ENTER_LICENSE', {
                validNotAfter: validTill.value
            });
            ctx.router.goToState('auth');
        }).catch(() => undefined);
    }).catch(() => undefined);
}

function openSetupWizard(): void {
    ctx.router.goToState('activation');
}

function openResetDialog(): void {
    ctx.dialogService.openRegistrationReset().then(() => {
        ctx.notifications.info('ADMINCONSOLE.RESET_ACTIVATION.NOTIFICATION.SUCCESS');
        ctx.router.setWorkflowState('home');
        ctx.router.goToState('auth');
    }).catch(() => undefined);
}

function onDeveloperKeyInput(event: Event): void {
    const target = event.target as HTMLInputElement | null;
    developerKey.value = target ? target.value.toUpperCase() : '';
}

async function activateDeveloperMode(): Promise<void> {
    if (activatingDeveloperMode.value) {
        return;
    }
    activationError.value = '';
    const key = developerKey.value.trim().toUpperCase();
    if (key.length === 0) {
        activationError.value = developerErrorKey('adminconsole.developer.error.invalidKey');
        return;
    }
    activatingDeveloperMode.value = true;
    try {
        await ctx.developer.activate(key);
        developerKey.value = '';
        activationError.value = '';
    } catch (error) {
        activationError.value = developerErrorKey(error);
    } finally {
        activatingDeveloperMode.value = false;
    }
}

function openDeveloperPage(): void {
    ctx.router.goToState(STATES.DEVELOPER);
}

async function deactivateDeveloperMode(): Promise<void> {
    if (deactivatingDeveloperMode.value) {
        return;
    }
    deactivationError.value = '';
    try {
        await ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE_CONFIRM.CANCEL',
            danger: true
        });
    } catch (error) {
        return;
    }
    deactivatingDeveloperMode.value = true;
    try {
        await ctx.developer.deactivate();
        deactivationError.value = '';
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATED');
    } catch (error) {
        deactivationError.value = developerErrorKey(error);
    } finally {
        deactivatingDeveloperMode.value = false;
    }
}

onMounted(() => {
    setValues();
    if (!ctx.developer.state.statusLoaded) {
        ctx.developer.getStatus().catch(() => undefined);
    }
    ctx.setup.getInfo().then((response) => {
        const local = response.data ? response.data.localMode === true : false;
        setupRequired.value = !isLocalMode.value && !local && (response.data ? response.data.setupRequired === true : false);
    }).catch(() => undefined);
});
</script>

<template>
    <div class="settings-child-view settings-license-view">
        <HelpIcon :template="isLocalMode ? 'app/components/home/license/help-license-local.template.html' : 'app/components/home/license/help-license.template.html'" />
        <div class="config-frame">
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.LICENSE_TYPE.LABEL') }}</span>
                    <span class="settings-value">{{ licenseType }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.REGISTRATION_STATE.LABEL') }}</span>
                    <span class="settings-value">{{ registrationState }}</span>
                </div>
                <div v-if="(isFallbackLicense || isLocalMode) && productName" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.PRODUCT.LABEL') }}</span>
                    <span class="settings-value settings-license-product">{{ productName }}</span>
                </div>
                <div v-if="(isFallbackLicense || isLocalMode) && featuresText" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.FEATURES.LABEL') }}</span>
                    <span class="settings-value settings-license-features">{{ featuresText }}</span>
                </div>
                <div v-if="registeredBy" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.REGISTERED_BY.LABEL') }}</span>
                    <span class="settings-value">{{ registeredBy }}</span>
                </div>
                <div v-if="deviceName" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.DEVICE_NAME.LABEL') }}</span>
                    <span class="settings-value">{{ deviceName }}</span>
                </div>
                <div v-if="validFrom" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.VALID_FROM.LABEL') }}</span>
                    <span class="settings-value">{{ validFrom }}</span>
                </div>
                <div v-if="showValidTill && validTill" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.LICENSE.VALID_TILL.LABEL') }}</span>
                    <span class="settings-value">{{ validTill }}</span>
                </div>
            </div>
        </div>
        <div v-if="showActivationButton" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.LICENSE.LABEL_ACTIVATE_LICENSE') }}</h4>
            <button type="button" class="eb-button eb-button-primary" @click="openLicenseDialog">
                {{ i18n.t('ADMINCONSOLE.LICENSE.ACTION.ACTIVATE_LICENSE') }}
            </button>
        </div>
        <div v-if="setupRequired" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.LICENSE.LABEL_SETUP_WIZARD') }}</h4>
            <button type="button" class="eb-button eb-button-primary" @click="openSetupWizard">
                {{ i18n.t('ADMINCONSOLE.LICENSE.ACTION.ACTIVATE_EBLOCKER') }}
            </button>
        </div>
        <div v-if="showResetSection" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.RESET_ACTIVATION.LABEL') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.RESET_ACTIVATION.EXPLAIN_PART1') }}</p>
            <button type="button" class="eb-button eb-button-danger-outline" @click="openResetDialog">
                {{ i18n.t('ADMINCONSOLE.RESET_ACTIVATION.ACTION.RESET') }}
            </button>
        </div>
        <div class="config-frame settings-license-developer-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.CARD.TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CARD.EXPLANATION') }}</p>
            <template v-if="developerModeActive">
                <p class="settings-developer-status" role="status">{{ developerStatusText }}</p>
                <p v-if="developerError" class="settings-field-error" role="alert">{{ i18n.t(developerError) }}</p>
                <div class="settings-inline-actions">
                    <button type="button" class="eb-button eb-button-primary" @click="openDeveloperPage">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.CARD.OPEN') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-danger-outline"
                        :disabled="deactivatingDeveloperMode"
                        @click="deactivateDeveloperMode"
                    >
                        {{ deactivatingDeveloperMode
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATING')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.CARD.DEACTIVATE') }}
                    </button>
                </div>
            </template>
            <form v-else class="settings-developer-form" novalidate @submit.prevent="activateDeveloperMode">
                <label class="settings-field" for="developer-mode-key">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CARD.KEY_LABEL') }}</span>
                    <input
                        id="developer-mode-key"
                        name="developerKey"
                        class="settings-input settings-developer-key-input"
                        type="text"
                        maxlength="16"
                        autocomplete="off"
                        autocapitalize="characters"
                        spellcheck="false"
                        :value="developerKey"
                        :aria-invalid="developerError !== ''"
                        aria-describedby="developer-mode-key-hint"
                        @input="onDeveloperKeyInput"
                    >
                    <span id="developer-mode-key-hint" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CARD.KEY_HINT') }}</span>
                </label>
                <p v-if="developerError" class="settings-field-error" role="alert">{{ i18n.t(developerError) }}</p>
                <div class="settings-inline-actions">
                    <button type="submit" class="eb-button eb-button-primary" :disabled="activatingDeveloperMode">
                        {{ activatingDeveloperMode
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.CARD.ACTIVATING')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.CARD.ACTIVATE') }}
                    </button>
                </div>
            </form>
        </div>
    </div>
</template>
