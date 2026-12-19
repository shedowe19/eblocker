<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const languages = ctx.settings.getSupportedLanguageList();
const locale = reactive(ctx.settings.getLocale());
const regions = ref<string[]>([]);
const cities = ref<string[]>([]);
const region = ref<string | undefined>(undefined);
const city = ref<string | undefined>(undefined);

const currentLanguage = computed(() => i18n.locale.value);
const formInvalid = computed(() => region.value === undefined || city.value === undefined || !isTimezoneValid(city.value));

function isTimezoneValid(cityName: string | undefined): boolean {
    return Array.isArray(cities.value) && cityName !== undefined && cities.value.indexOf(cityName) > -1;
}

function setRegionAndGetCities(regionName: string): void {
    ctx.timezone.setRegionAndGetCities(regionName).then((response) => {
        cities.value = Array.isArray(response.data) ? response.data : [];
        if (!isTimezoneValid(city.value)) {
            city.value = undefined;
        }
    }).catch(() => undefined);
}

function setLanguage(lang: { id: string; name: string; translationKey: string }): void {
    const langKeys = lang.name.split('_');
    if (langKeys.length === 2) {
        locale.language = langKeys[0];
        locale.country = langKeys[1];
        locale.name = lang.name;
        ctx.settings.setLocale({ ...locale }).then(() => {
            ctx.notifications.info('ADMINCONSOLE.TIME_LANGUAGE.NOTIFICATION.LANGUAGE_SET');
        }).catch(() => undefined);
    } else {
        ctx.logger.error('Unexpected format: unable to set language to ', lang);
    }
}

function setTimezone(): void {
    if (formInvalid.value) {
        return;
    }
    locale.timezone = (region.value || '') + '/' + (city.value || '');
    ctx.settings.setLocale({ ...locale }).then(() => {
        ctx.notifications.info('ADMINCONSOLE.TIME_LANGUAGE.NOTIFICATION.TIMEZONE_SET');
    }).catch(() => undefined);
}

onMounted(() => {
    ctx.timezone.getRegions().then((response) => {
        regions.value = Array.isArray(response.data) ? response.data : [];
    }).catch(() => undefined);
    const split = ctx.timezone.splitTimezone(locale.timezone);
    if (split.length === 2) {
        region.value = split[0];
        city.value = split[1];
        setRegionAndGetCities(split[0]);
    } else {
        ctx.logger.error('Error getting timezone from ' + locale.timezone);
    }
});
</script>

<template>
    <div class="settings-child-view settings-narrow-view settings-time-language">
        <HelpIcon template="app/components/system/timeLang/help-time-language.template.html" />
        <form @submit.prevent="setTimezone">
            <div class="config-frame">
                <h3>{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.TIMEZONE_HEADING') }}</h3>
                <div class="settings-inline-fields">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.CONTINENT_LABEL') }}</span>
                        <select v-model="region" class="settings-select" :aria-label="i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ARIA_REGION')" @change="region && setRegionAndGetCities(region)">
                            <option v-for="item in regions" :key="item" :value="item">{{ item }}</option>
                        </select>
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.CITY_LABEL') }}</span>
                        <select v-model="city" class="settings-select" :aria-label="i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ARIA_CITY')" required @change="setTimezone">
                            <option v-for="item in cities" :key="item" :value="item">{{ item }}</option>
                        </select>
                    </label>
                </div>
                <p v-if="formInvalid" class="settings-field-error">{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ERROR.REQUIRED') }}</p>
                <button type="submit" class="eb-button eb-button-secondary" :disabled="formInvalid">
                    {{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.ACTION.SET_TIMEZONE') }}
                </button>
                <h3>{{ i18n.t('ADMINCONSOLE.TIME_LANGUAGE.LANGUAGE_HEADING') }}</h3>
                <div class="settings-language-list">
                    <button
                        v-for="lang in languages"
                        :key="lang.id"
                        type="button"
                        class="settings-language-option"
                        @click="setLanguage(lang)"
                    >
                        <img :src="'/img/flags/translate/' + lang.id + '.svg'" alt="" aria-hidden="true" class="settings-flag">
                        <span :class="{ 'lang-selected': lang.id === currentLanguage }">
                            {{ i18n.t('ADMINCONSOLE.LANG.' + lang.translationKey) }}
                        </span>
                        <img v-if="lang.id === currentLanguage" class="settings-check-icon" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true">
                    </button>
                </div>
            </div>
        </form>
    </div>
</template>
