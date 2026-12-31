<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive } from 'vue';
import type { DialogEntry } from '../../dialog';
import { ipv4ToNumber } from '../../services/utils';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const original = props.entry.props.module as Record<string, any>;
const module = reactive<Record<string, any>>(JSON.parse(JSON.stringify(original || {})));
if (!module.iprangemask) {
    module.iprangemask = 32;
}
const parentDomains = computed<string[]>(() => {
    const domains: string[] = [];
    const recorded = module.recordedDomain;
    if (typeof recorded === 'string' && recorded !== '') {
        domains.push(recorded);
        const parts = recorded.split('.');
        for (let i = 1; i < parts.length - 1; i++) {
            domains.push(parts.slice(i).join('.'));
        }
    }
    return domains;
});
if (module.flag === 'domain' || (!module.flag && module.recordedDomain)) {
    module.selectedDomainIP = module.selectedDomain || module.recordedDomain || '';
} else {
    module.selectedDomainIP = 'iprange';
}
const masks = Array.from({ length: 25 }, (_, index) => index + 8);

function dottedIp(num: number): string {
    const octet1 = num & 255;
    const octet2 = (num >> 8) & 255;
    const octet3 = (num >> 16) & 255;
    const octet4 = (num >> 24) & 255;
    return octet4 + '.' + octet3 + '.' + octet2 + '.' + octet1;
}

const ipRange = computed(() => {
    const ip = module.selectedIp || module.recordedIp || '0.0.0.0';
    if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(ip)) {
        return '';
    }
    const numip = ipv4ToNumber(ip);
    const mask = parseInt(String(module.iprangemask), 10);
    let min = numip >> (32 - mask);
    min = min << (32 - mask);
    let max = numip >> (32 - mask);
    for (let i = 0; i < (32 - mask); i++) {
        max = max * 2 + 1;
    }
    if (mask === 32) {
        return dottedIp(min);
    }
    return dottedIp(min) + ' - ' + dottedIp(max);
});

function submit(): void {
    if (module.selectedDomainIP === 'iprange') {
        original.flag = 'iprange';
        original.selectedIp = module.recordedIp;
        original.iprangemask = parseInt(String(module.iprangemask), 10);
    } else {
        original.flag = 'domain';
        original.selectedDomain = module.selectedDomainIP;
    }
    resolve(props.entry, undefined);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <template v-if="parentDomains.length > 0">
                    <div class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.LABEL_DOMAIN') }}</span>
                        <label v-for="domain in parentDomains" :key="domain" class="settings-radio">
                            <input v-model="module.selectedDomainIP" type="radio" :value="domain">
                            <span>{{ domain }}</span>
                        </label>
                    </div>
                </template>
                <p v-else class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.LABEL_NO_DOMAINS') }}</p>
                <div class="settings-field">
                    <label class="settings-radio">
                        <input v-model="module.selectedDomainIP" type="radio" value="iprange">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.LABEL_IP') }} {{ module.recordedIp }}</span>
                    </label>
                    <div class="settings-inline-fields">
                        <label class="sr-only" for="domain-ip-mask">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_NETMASK') }}</label>
                        <select id="domain-ip-mask" v-model.number="module.iprangemask" class="settings-select settings-select-small">
                            <option v-for="mask in masks" :key="mask" :value="mask">/{{ mask }}</option>
                        </select>
                        <span>{{ ipRange }}</span>
                    </div>
                </div>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.DOMAIN_IP_RANGE.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
