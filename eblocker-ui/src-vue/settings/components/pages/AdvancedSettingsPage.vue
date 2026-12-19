<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';
import HelpInline from '../HelpInline.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

interface SettingRow {
    id: string;
    labelKey: string;
    selectedValue: any;
    options: Array<{ labelKey: string; value: any }>;
    isActive: (value: any) => boolean;
    warnIfSslDisabled: boolean;
    helpTemplate: string;
    setValue: (value: any) => Promise<void>;
}

const rows = ref<SettingRow[]>([]);
const sslEnabled = ref(false);

async function setCaptivePortal(value: boolean): Promise<void> {
    await ctx.captivePortal.set({ captivePortalResponderEnabled: value });
}

async function setCompressionMode(value: string): Promise<void> {
    await ctx.compression.set(value);
}

async function setWebRtc(value: boolean): Promise<void> {
    await ctx.webRtc.set({ webRTCBlockEnabled: value });
}

async function setReferrer(value: boolean): Promise<void> {
    await ctx.referrer.set({ httpRemovingEnabled: value });
}

async function setDoNotTrack(value: boolean): Promise<void> {
    await ctx.doNotTrack.set({ dntHeaderEnabled: value });
}

function buildRows(values: {
    captivePortal: any;
    compressionMode: any;
    webRtc: any;
    referrer: any;
    doNotTrack: any;
}): SettingRow[] {
    return [
        {
            id: 'captivePortal',
            labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.CAPTIVE_PORTAL.LABEL',
            selectedValue: values.captivePortal,
            options: [
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.CAPTIVE_PORTAL.ENABLED', value: true },
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.CAPTIVE_PORTAL.DISABLED', value: false }
            ],
            isActive: (value) => value === true,
            warnIfSslDisabled: false,
            helpTemplate: 'app/components/filters/advanced/help-filters-captive-portal.template.html',
            setValue: setCaptivePortal
        },
        {
            id: 'compression',
            labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_COMPRESSION.LABEL',
            selectedValue: values.compressionMode,
            options: [
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_COMPRESSION.MODE.OFF', value: 'OFF' },
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_COMPRESSION.MODE.VPN_CLIENTS_ONLY', value: 'VPN_CLIENTS_ONLY' },
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_COMPRESSION.MODE.ALWAYS', value: 'ALWAYS' }
            ],
            isActive: (value) => value !== 'OFF',
            warnIfSslDisabled: true,
            helpTemplate: 'app/components/filters/advanced/help-filters-web-compression.template.html',
            setValue: setCompressionMode
        },
        {
            id: 'webRtc',
            labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_RTC.LABEL',
            selectedValue: values.webRtc,
            options: [
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_RTC.ENABLED', value: true },
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.WEB_RTC.DISABLED', value: false }
            ],
            isActive: (value) => value === true,
            warnIfSslDisabled: true,
            helpTemplate: 'app/components/filters/advanced/help-filters-web-rtc.template.html',
            setValue: setWebRtc
        },
        {
            id: 'referrer',
            labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.REFERRER.LABEL',
            selectedValue: values.referrer,
            options: [
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.REFERRER.ENABLED', value: true },
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.REFERRER.DISABLED', value: false }
            ],
            isActive: (value) => value === true,
            warnIfSslDisabled: true,
            helpTemplate: 'app/components/filters/advanced/help-filters-referrer.html',
            setValue: setReferrer
        },
        {
            id: 'doNotTrack',
            labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.DO_NOT_TRACK.LABEL',
            selectedValue: values.doNotTrack,
            options: [
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.DO_NOT_TRACK.ENABLED', value: true },
                { labelKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.SETTING.DO_NOT_TRACK.DISABLED', value: false }
            ],
            isActive: (value) => value === true,
            warnIfSslDisabled: true,
            helpTemplate: 'app/components/filters/advanced/help-filters-do-not-track.html',
            setValue: setDoNotTrack
        }
    ] as SettingRow[];
}

function onValueChange(row: SettingRow): void {
    row.setValue(row.selectedValue).catch((error) => {
        ctx.logger.error('Error updating advanced filter setting ' + row.id, error);
        ctx.notifications.error('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR', error);
    });
}

function compareOptions(a: any, b: any): boolean {
    return a === b;
}

onMounted(async () => {
    let values = {
        captivePortal: false,
        compressionMode: 'OFF',
        webRtc: false,
        referrer: false,
        doNotTrack: false
    };
    try {
        const responses = await Promise.all([
            ctx.captivePortal.get(),
            ctx.compression.get(),
            ctx.webRtc.get(),
            ctx.referrer.get(),
            ctx.doNotTrack.get(),
            ctx.ssl.getStatus()
        ]);
        values = {
            captivePortal: !!(responses[0].data && responses[0].data.captivePortalResponderEnabled),
            compressionMode: responses[1].data,
            webRtc: !!(responses[2].data && responses[2].data.webRTCBlockEnabled),
            referrer: !!(responses[3].data && responses[3].data.httpRemovingEnabled),
            doNotTrack: !!(responses[4].data && responses[4].data.dntHeaderEnabled)
        };
        sslEnabled.value = responses[5].data === true;
    } catch (e) {
        // keep defaults
    }
    rows.value = buildRows(values);
});
</script>

<template>
    <div class="settings-child-view settings-advanced-filter">
        <HelpIcon template="app/components/filters/advanced/help-filters-advanced.template.html" />
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.TABLE.COLUMN.STATUS') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.TABLE.COLUMN.NAME') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.TABLE.COLUMN.VALUE') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="row in rows" :key="row.id">
                        <td class="hide-sm">
                            <span class="settings-status-dot" :class="{ active: row.isActive(row.selectedValue) }"></span>
                            <img v-if="row.warnIfSslDisabled && !sslEnabled" src="/img/icons/ic_warning.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-status-warn" :title="i18n.t('ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.TOOLTIP.SSL_DISABLED')">
                        </td>
                        <td>
                            {{ i18n.t(row.labelKey) }}
                            <HelpInline :template="row.helpTemplate" />
                        </td>
                        <td>
                            <select v-model="row.selectedValue" class="settings-select" @change="onValueChange(row)">
                                <option v-for="option in row.options" :key="String(option.value)" :value="option.value"
                                        :selected="compareOptions(option.value, row.selectedValue)">
                                    {{ i18n.t(option.labelKey) }}
                                </option>
                            </select>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
