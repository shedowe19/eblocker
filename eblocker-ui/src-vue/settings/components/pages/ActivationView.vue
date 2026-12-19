<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import SafeRichText from '../SafeRichText.vue';
import WizardFrame from '../WizardFrame.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const currentStep = ref(0);
const registrationAvailable = ref(true);
const localMode = ref(false);
const languages = ctx.settings.getSupportedLanguageList();
const locale = reactive(ctx.settings.getLocale());
interface RegistrationUserData {
    licenseKey: string;
    emailAddress: string;
    deviceName: string;
    tosVersion?: string;
    fallbackRegistration?: boolean;
}
const registrationUserData = reactive<RegistrationUserData>({ licenseKey: 'FAMLFT-OPENSOURCE', emailAddress: '', deviceName: '' });
const regions = ref<string[]>([]);
const cities = ref<string[]>([]);
const region = ref<string | undefined>(undefined);
const city = ref<string | undefined>(undefined);
const cityChanged = ref(false);
const timezoneSet = ref(false);
const tosLoading = ref(false);
const tosLoadingFailed = ref(false);
const isTosConfirmed = ref(false);
const isNoRegistrationConfirmed = ref(false);
const tos = ref<Record<string, any>>({});
const tosText = ref('');
const tosHtml = ref<Record<string, any>>({});
const isAutoEnableNewDevices = ref(false);
const isAutoEnableNewDevicesSet = ref(false);
const registering = ref(false);
const errorString = ref('');

const currentLanguage = computed(() => i18n.locale.value);
const tosDateDisplay = computed(() => tos.value.licenseDate !== undefined && tos.value.licenseDate !== null
    ? formatLocaleDate(tos.value.licenseDate, 'ADMINCONSOLE.ACTIVATION.TAB.TOS.DATE_FORMAT', i18n)
    : '');

function isTosValid(): boolean {
    return tos.value.licenseText !== undefined &&
        typeof tos.value.licenseText === 'string' &&
        typeof tos.value.licenseVersion === 'string' && tos.value.licenseVersion.length > 0 &&
        typeof tos.value.licenseDate === 'number';
}
const tosValid = computed(() => isTosValid());
const licenseAgreed = computed(() => localMode.value || (isTosConfirmed.value && tosValid.value) ||
    (!registrationAvailable.value && isNoRegistrationConfirmed.value));

function isStepAllowed(nextStep: number): boolean {
    switch (nextStep) {
        case 1:
            return true;
        case 2:
            return licenseAgreed.value;
        case 3:
        case 4:
            return licenseAgreed.value && timezoneSet.value;
        case 5:
            return licenseAgreed.value && timezoneSet.value && isAutoEnableNewDevicesSet.value;
        default:
            return false;
    }
}

function setLanguage(lang: { id: string; name: string; translationKey: string }): void {
    const langKeys = lang.name.split('_');
    if (langKeys.length === 2) {
        locale.language = langKeys[0];
        locale.country = langKeys[1];
        locale.name = lang.name;
        ctx.settings.setLocale({ ...locale }).then(() => {
            setTosContent(locale.language);
            ctx.notifications.info('ADMINCONSOLE.TIME_LANGUAGE.NOTIFICATION.LANGUAGE_SET');
        }).catch(() => undefined);
    } else {
        ctx.logger.error('Unexpected format: unable to set language to ', lang);
    }
}

function isTimezoneValid(cityName: string | undefined): boolean {
    return Array.isArray(cities.value) && cityName !== undefined && cities.value.indexOf(cityName) > -1;
}

function setRegionAndGetCities(regionName: string): void {
    ctx.timezone.setRegionAndGetCities(regionName).then((response) => {
        cities.value = Array.isArray(response.data) ? response.data : [];
        if (!isTimezoneValid(city.value)) {
            city.value = undefined;
        }
        timezoneSet.value = isTimezoneValid(city.value) && !cityChanged.value;
    }).catch(() => undefined);
}

function setCurrentTimeZone(): void {
    const split = ctx.timezone.splitTimezone(locale.timezone);
    if (split.length === 2) {
        region.value = split[0];
        city.value = split[1];
        cityChanged.value = false;
        setRegionAndGetCities(split[0]);
    } else {
        ctx.logger.error('Error getting timezone from ' + locale.timezone);
    }
}

function isTimezoneFormValid(): boolean {
    return isTimezoneValid(city.value);
}

function setTimezone(): void {
    if (!isTimezoneFormValid()) {
        return;
    }
    locale.timezone = (region.value || '') + '/' + (city.value || '');
    ctx.settings.setLocale({ ...locale }).then(() => {
        ctx.notifications.info('ADMINCONSOLE.TIME_LANGUAGE.NOTIFICATION.TIMEZONE_SET');
        timezoneSet.value = true;
        cityChanged.value = false;
    }).catch(() => undefined);
}

function changeRegion(): void {
    cityChanged.value = true;
    if (region.value) {
        setRegionAndGetCities(region.value);
    }
}

function changeCity(): void {
    cityChanged.value = true;
    setTimezone();
}

function setTosContent(langKey?: string): void {
    if (localMode.value) {
        return;
    }
    const lang = langKey || i18n.locale.value;
    tosLoading.value = true;
    tosLoadingFailed.value = false;
    Promise.all([ctx.tos.getTos(lang), ctx.tos.getTosHtml(lang)]).then(([view, html]) => {
        tos.value = { ...view };
        tos.value.licenseDateDisplay = view.licenseDate !== undefined
            ? formatLocaleDate(view.licenseDate, 'ADMINCONSOLE.ACTIVATION.TAB.TOS.DATE_FORMAT', i18n)
            : '';
        tosText.value = view.licenseText || '';
        tosHtml.value = html;
    }).catch((response) => {
        ctx.logger.error('Unable to load TOS', response);
        tosLoadingFailed.value = true;
    }).finally(() => {
        tosLoading.value = false;
    });
}

function openPrintView(): void {
    const printWin = window.open('', '_blank');
    if (!printWin || !printWin.document) {
        return;
    }
    printWin.document.open();
    printWin.document.close();
    printWin.document.title = i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.HEADING');
    const pre = printWin.document.createElement('pre');
    pre.style.whiteSpace = 'pre-wrap';
    pre.style.fontFamily = 'Helvetica, Arial, sans-serif';
    pre.textContent = tosText.value + '\n\n' + i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.VERSION_TAG') + ' ' +
        (tos.value.licenseVersion || '') + ' - ' + tosDateDisplay.value;
    printWin.document.body.appendChild(pre);
    try {
        printWin.print();
    } catch (e) {
        // ignore print errors
    }
}

function nextStep(): void {
    if (currentStep.value === 0 && localMode.value) {
        currentStep.value = 2;
        setCurrentTimeZone();
        return;
    }
    if (isStepAllowed(currentStep.value + 1)) {
        currentStep.value++;
        if (currentStep.value === 2) {
            setCurrentTimeZone();
        }
    }
}

function prevStep(): void {
    if (localMode.value && currentStep.value === 2) {
        currentStep.value = 0;
        return;
    }
    if (currentStep.value > 0) {
        currentStep.value--;
    }
}

function closeWizard(): void {
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.SETUP_CANCEL_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.SETUP_CANCEL_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.SETUP_CANCEL_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.SETUP_CANCEL_CONFIRM.ACTION.CANCEL'
    }).then(() => {
        ctx.router.goToState('auth');
    }).catch(() => undefined);
}

function submitDeviceForm(): void {
    if (localMode.value || tosValid.value || registrationAvailable.value) {
        nextStep();
    } else {
        registrationUserData.fallbackRegistration = true;
        registerWithInformation();
    }
}

function submitAutoEnableNewDevicesForm(): void {
    ctx.device.setAutoEnableNewDevicesAfterActivation(isAutoEnableNewDevices.value).then(() => {
        isAutoEnableNewDevicesSet.value = true;
        nextStep();
    }).catch((data) => {
        ctx.logger.error('setAutoEnableNewDevicesAfterActivation failed ', data);
    });
}

function submitLicenseForm(): void {
    registerWithInformation();
}

function registerWithInformation(): void {
    registering.value = true;
    errorString.value = '';
    let payload: Record<string, unknown>;
    if (localMode.value) {
        payload = {
            deviceName: registrationUserData.deviceName,
            fallbackRegistration: true
        };
    } else {
        if (tos.value && tos.value.licenseVersion) {
            registrationUserData.tosVersion = tos.value.licenseVersion;
        }
        payload = { ...registrationUserData };
    }
    ctx.registration.register(payload).then((registrationInfo: any) => {
        ctx.logger.debug('Registration was successful!');
        registering.value = false;
        const postInfo = registrationInfo && registrationInfo.postRegistrationInformation;
        ctx.router.goToState('activationfinish', { postRegistrationInformation: postInfo });
    }).catch((error: unknown) => {
        const key = typeof error === 'string' ? error : 'REGISTRATION_NOT_POSSIBLE';
        const translationKey = 'ADMINCONSOLE.ACTIVATION.TAB.LICENSE.ERROR.' + key;
        errorString.value = i18n.has(translationKey) ? key : 'REGISTRATION_NOT_POSSIBLE';
        registering.value = false;
        ctx.logger.error('Error while trying to register : ' + errorString.value);
    });
}

const tabs = computed(() => {
    const allTabs = [
        { index: 0, labelKey: 'ADMINCONSOLE.ACTIVATION.TAB.WELCOME.LABEL', disabled: false },
        { index: 1, labelKey: 'ADMINCONSOLE.ACTIVATION.TAB.TOS.LABEL', disabled: false },
        { index: 2, labelKey: 'ADMINCONSOLE.ACTIVATION.TAB.TIME_LANG.LABEL', disabled: !isStepAllowed(2) },
        { index: 3, labelKey: 'ADMINCONSOLE.ACTIVATION.TAB.DEVICE.LABEL', disabled: !isStepAllowed(3) },
        { index: 4, labelKey: 'ADMINCONSOLE.ACTIVATION.TAB.AUTO_ENABLE_NEW_DEVICES.LABEL', disabled: !isStepAllowed(4) },
        { index: 5, labelKey: 'ADMINCONSOLE.ACTIVATION.TAB.LICENSE.LABEL', disabled: !isStepAllowed(5) }
    ];
    return localMode.value ? allTabs.filter((tab) => tab.index !== 1) : allTabs;
});

function selectTab(index: number): void {
    if (index === currentStep.value) {
        return;
    }
    if (index <= currentStep.value || isStepAllowed(index)) {
        currentStep.value = index;
        if (index === 2) {
            setCurrentTimeZone();
        }
    }
}

onMounted(async () => {
    try {
        const info = await ctx.setup.getInfo();
        registrationAvailable.value = info.data ? info.data.registrationAvailable !== false : true;
        localMode.value = info.data ? info.data.localMode === true : false;
    } catch (e) {
        registrationAvailable.value = true;
        localMode.value = false;
    }
    ctx.timezone.getRegions().then((response) => {
        regions.value = Array.isArray(response.data) ? response.data : [];
    }).catch(() => undefined);
    setTosContent();
});
</script>

<template>
    <WizardFrame :title="i18n.t('ADMINCONSOLE.ACTIVATION.CARD.TITLE')">
        <div class="settings-wizard-panel">
            <div class="activation-wizard-language">
                <div
                    v-for="lang in languages"
                    :key="lang.id"
                    class="settings-language-option"
                    role="button"
                    tabindex="0"
                    @click="setLanguage(lang)"
                    @keydown.enter="setLanguage(lang)"
                >
                    <img :src="'/img/flags/translate/' + lang.id + '.svg'" alt="" aria-hidden="true" class="settings-flag">
                    <span :class="{ 'lang-selected': lang.id === currentLanguage }">
                        {{ i18n.t('ADMINCONSOLE.LANG.' + lang.translationKey) }}
                    </span>
                    <img v-if="lang.id === currentLanguage" class="settings-check-icon" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true">
                </div>
            </div>

            <div class="settings-dialog-tabs" role="tablist">
                <button
                    v-for="tab in tabs"
                    :key="tab.index"
                    type="button"
                    role="tab"
                    class="settings-dialog-tab"
                    :class="{ active: currentStep === tab.index, disabled: tab.disabled }"
                    :disabled="tab.disabled"
                    :aria-selected="currentStep === tab.index"
                    @click="selectTab(tab.index)"
                >
                    {{ i18n.t(tab.labelKey) }}
                </button>
            </div>

            <div v-if="currentStep === 0" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.WELCOME.GREETING') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.WELCOME.INTRO_PART1') }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="closeWizard">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CONTINUE') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 1" class="settings-wizard-tab-body">
                <div class="settings-dialog-inline-actions">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="tosLoading || Object.keys(tosHtml).length === 0" @click="openPrintView">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.OPEN_IN_NEW_WINDOW') }}
                    </button>
                </div>
                <div class="setup-eula-container">
                    <div v-if="tosLoading" class="settings-spinner-box"><span class="eb-spinner" aria-hidden="true"></span></div>
                    <p v-else-if="tosLoadingFailed && registrationAvailable" class="settings-field-error">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.ERROR_LOADING_TOS') }}
                    </p>
                    <p v-else-if="tosLoadingFailed && !registrationAvailable" class="settings-field-error">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.REGISTRATION_NOT_AVAILABLE') }}
                    </p>
                    <template v-else-if="tosValid && !tosLoadingFailed">
                        <SafeRichText tag="div" class="settings-eula-text" :text="tosText" />
                        <p>
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.VERSION_TAG') }} {{ tos.licenseVersion }}
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.SEPARATOR') }} {{ tosDateDisplay }}
                        </p>
                    </template>
                </div>
                <label class="settings-checkbox">
                    <input v-model="isTosConfirmed" type="checkbox" :disabled="!tosValid">
                    <span>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.AGREE_TEXT') }}</span>
                </label>
                <label v-if="!tosValid && !registrationAvailable" class="settings-checkbox">
                    <input v-model="isNoRegistrationConfirmed" type="checkbox">
                    <span>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.AGREE_NO_REGISTRATION') }}</span>
                </label>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="closeWizard">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.BACK') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="!isStepAllowed(2)" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CONTINUE') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 2" class="settings-wizard-tab-body">
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TIME_LANG.INTRO') }}</p>
                <form @submit.prevent="setTimezone">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.CONTINENT_LABEL') }}</span>
                        <select v-model="region" class="settings-select" :aria-label="i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ARIA_REGION')" @change="changeRegion">
                            <option v-for="item in regions" :key="item" :value="item">{{ item }}</option>
                        </select>
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.CITY_LABEL') }}</span>
                        <select v-model="city" class="settings-select" :aria-label="i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ARIA_CITY')" required @change="changeCity">
                            <option v-for="item in cities" :key="item" :value="item">{{ item }}</option>
                        </select>
                    </label>
                    <button type="submit" class="eb-button eb-button-secondary">{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ACTION.SET_TIMEZONE') }}</button>
                </form>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="closeWizard">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.BACK') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="!isTimezoneFormValid() || !timezoneSet" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CONTINUE') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 3" class="settings-wizard-tab-body">
                <form @submit.prevent="submitDeviceForm">
                    <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.DEVICE.INTRO') }}</p>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.DEVICE.EBLOCKER_DEVICE_NAME_LABEL') }}</span>
                        <input v-model="registrationUserData.deviceName" class="settings-input" type="text" maxlength="50">
                    </label>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="closeWizard">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CANCEL') }}
                        </button>
                        <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.BACK') }}
                        </button>
                        <button type="submit" class="eb-button eb-button-primary">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CONTINUE') }}
                        </button>
                    </div>
                </form>
            </div>

            <div v-else-if="currentStep === 4" class="settings-wizard-tab-body">
                <h4>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.AUTO_ENABLE_NEW_DEVICES.TEXT1') }}</h4>
                <form @submit.prevent="submitAutoEnableNewDevicesForm">
                    <label class="settings-radio-single">
                        <input v-model="isAutoEnableNewDevices" type="radio" :value="false">
                        <span>
                            <strong>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.AUTO_ENABLE_NEW_DEVICES.AUTO_ENABLE_NEW_DEVICES_DISABLED.TITLE') }}</strong>
                            <span class="settings-radio-text">{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.AUTO_ENABLE_NEW_DEVICES.AUTO_ENABLE_NEW_DEVICES_DISABLED.TEXT') }}</span>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="isAutoEnableNewDevices" type="radio" :value="true">
                        <span>
                            <strong>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.AUTO_ENABLE_NEW_DEVICES.AUTO_ENABLE_NEW_DEVICES_ENABLED.TITLE') }}</strong>
                            <span class="settings-radio-text">{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.AUTO_ENABLE_NEW_DEVICES.AUTO_ENABLE_NEW_DEVICES_ENABLED.TEXT') }}</span>
                        </span>
                    </label>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="closeWizard">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CANCEL') }}
                        </button>
                        <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.BACK') }}
                        </button>
                        <button type="submit" class="eb-button eb-button-primary">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CONTINUE') }}
                        </button>
                    </div>
                </form>
            </div>

            <div v-else class="settings-wizard-tab-body">
                <form @submit.prevent="submitLicenseForm">
                    <template v-if="localMode">
                        <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.LICENSE.LOCAL_EXPLAIN') }}</p>
                    </template>
                    <template v-else>
                        <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.LICENSE.REGISTRATION_PURPOSE_EXPLAIN') }}</p>
                        <label class="settings-field">
                            <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.LICENSE.LICENSE_KEY_LABEL') }}</span>
                            <input v-model="registrationUserData.licenseKey" class="settings-input" type="text" maxlength="50" required>
                        </label>
                    </template>
                    <p v-if="errorString" class="settings-field-error" role="alert">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.LICENSE.ERROR.' + errorString) }}
                    </p>
                    <p v-if="registering" class="settings-info-text">
                        <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.LICENSE.REGISTERING_STATUS_LABEL') }}
                    </p>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" :disabled="registering" @click="closeWizard">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CANCEL') }}
                        </button>
                        <button type="button" class="eb-button eb-button-secondary" :disabled="registering" @click="prevStep">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.BACK') }}
                        </button>
                        <button type="submit" class="eb-button eb-button-primary" :disabled="registering">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION.ACTION.CHECK') }}
                        </button>
                    </div>
                </form>
            </div>
        </div>
    </WizardFrame>
</template>
