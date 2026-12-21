<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { isIpv4Address, isIpv6Address } from '../../services/utils';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const form = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.entry || { server: '', orderNumber: 0 })));
const error = ref('');
const warning = ref('');
const checking = ref(false);
const confirmedUnreachable = ref(false);
const update = props.entry.props.update === true;
const transport = String(props.entry.props.transport || 'custom');

const maxLength = computed(() => {
    if (transport === 'plain') {
        return 45;
    }
    if (transport === 'dot' || transport === 'doh') {
        return 320;
    }
    return 39;
});

const example = computed(() => {
    if (transport === 'plain') {
        return '9.9.9.9 / 2620:fe::fe';
    }
    if (transport === 'dot') {
        return '9.9.9.9|dns.quad9.net';
    }
    if (transport === 'doh') {
        return 'https://dns.quad9.net/dns-query|dns.quad9.net';
    }
    return '';
});

const labelKey = computed(() => transport === 'custom'
    ? 'ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.LABEL_ADD_DNS_IPS'
    : 'ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.LABEL_ENCRYPTED');

const submitLabel = computed(() => {
    if (checking.value) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ACTION.CHECKING');
    }
    if (confirmedUnreachable.value) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ACTION.SAVE_ANYWAY');
    }
    return i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ACTION.OK');
});

function validIpv4(value: string): boolean {
    if (!/^(0|[1-9]\d{0,2})(\.(0|[1-9]\d{0,2})){3}$/.test(value)) {
        return false;
    }
    return value.split('.').every((part) => Number(part) <= 255);
}

function validIpv6(value: string): boolean {
    if (!/^[0-9a-fA-F:]+$/.test(value) || !value.includes(':')) {
        return false;
    }
    const halves = value.split('::');
    if (halves.length > 2) {
        return false;
    }
    const splitGroups = (part: string): string[] | undefined => {
        if (part.length === 0) {
            return [];
        }
        const groups = part.split(':');
        if (groups.some((group) => group.length === 0 || group.length > 4)) {
            return undefined;
        }
        return groups;
    };
    const left = splitGroups(halves[0]);
    const right = halves.length === 2 ? splitGroups(halves[1]) : [];
    if (!left || !right) {
        return false;
    }
    const groups = left.length + right.length;
    return halves.length === 2 ? groups < 8 : groups === 8;
}

function validIp(value: string): boolean {
    return validIpv4(value) || validIpv6(value);
}

function validTlsName(value: string): boolean {
    return value.length <= 253 &&
        /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*$/i.test(value);
}

function validHostname(value: string): boolean {
    return validTlsName(value) && /[a-z]/i.test(value);
}

function validPlainServer(value: string): boolean {
    return validIp(value);
}

// Persisted format:
// DoT: IP|TLS-NAME, HOSTNAME|TLS-NAME or HOSTNAME (TLS name defaults to hostname).
// DoH: https://IP/dns-query|TLS-NAME, https://HOSTNAME/dns-query|TLS-NAME or
//      https://HOSTNAME/dns-query (TLS name defaults to URL hostname).
// IP addresses without a TLS name are rejected; DoH path must be exactly /dns-query.
function validEncryptedServer(value: string): boolean {
    const parts = value.split('|');
    if (parts.length < 1 || parts.length > 2 || parts[0].length === 0) {
        return false;
    }
    const target = parts[0];
    const hasTlsName = parts.length === 2;
    if (hasTlsName && !validTlsName(parts[1])) {
        return false;
    }
    if (transport === 'dot') {
        if (validIp(target)) {
            return hasTlsName;
        }
        return validHostname(target);
    }
    const match = /^https:\/\/(\[[0-9a-fA-F:]+\]|[A-Za-z0-9.-]+)\/dns-query$/.exec(target);
    if (!match) {
        return false;
    }
    const host = match[1];
    if (host.startsWith('[') && host.endsWith(']')) {
        return validIpv6(host.slice(1, -1)) && hasTlsName;
    }
    if (validIpv4(host)) {
        return hasTlsName;
    }
    return validHostname(host);
}

function validServer(value: string): boolean {
    if (transport === 'plain') {
        return validPlainServer(value);
    }
    if (transport === 'dot' || transport === 'doh') {
        return validEncryptedServer(value);
    }
    return true;
}

function onServerInput(): void {
    if (confirmedUnreachable.value) {
        confirmedUnreachable.value = false;
        warning.value = '';
    }
    if (error.value) {
        error.value = '';
    }
}

async function submit(): Promise<void> {
    if (checking.value) {
        return;
    }
    error.value = '';
    if (!form.server || String(form.server).trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.REQUIRED');
        return;
    }
    const server = String(form.server).trim();
    if (transport === 'custom') {
        if (server.length > 39 || !(isIpv4Address(server) || isIpv6Address(server))) {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.IPS_INVALID');
            return;
        }
    } else if (transport === 'plain') {
        if (!validPlainServer(server)) {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.IPS_INVALID');
            return;
        }
    } else if (!validServer(server)) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.INVALID_ENCRYPTED');
        return;
    }
    if (form.orderNumber === undefined || form.orderNumber === null || form.orderNumber === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.ORDER_REQUIRED');
        return;
    }
    form.server = server;
    form.orderNumber = Number(form.orderNumber);
    if (transport === 'custom' && !confirmedUnreachable.value &&
        ctx.dns && typeof ctx.dns.testDnsServer === 'function') {
        checking.value = true;
        try {
            const response = await ctx.dns.testDnsServer(server);
            if (response && response.data && response.data.reachable === false) {
                warning.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.WARNING.NO_RESPONSE');
                confirmedUnreachable.value = true;
                return;
            }
        } catch (e) {
            ctx.logger.warn('DNS server reachability test failed ', e);
        } finally {
            checking.value = false;
        }
    }
    resolve(props.entry, { ...form });
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.TITLE_ADD')" @dismiss="cancel(props.entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">
                {{ i18n.t(update ? 'ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.TITLE_EDIT' : 'ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.TITLE_ADD') }}
            </h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t(labelKey) }}</span>
                    <input v-model="form.server" class="settings-input" type="text" :maxlength="maxLength" required @input="onServerInput">
                </label>
                <p v-if="transport !== 'custom'" class="settings-info-text settings-dns-server-example">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.EXAMPLE') }}: {{ example }}
                </p>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.LABEL_ORDER_NUMBER') }}</span>
                    <input v-model.number="form.orderNumber" class="settings-input" type="number" required>
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
                <p v-if="warning" class="settings-warning-text" role="alert">{{ warning }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(props.entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="checking">
                    {{ submitLabel }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
