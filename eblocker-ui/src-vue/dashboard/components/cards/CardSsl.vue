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
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { SslStatus } from '../../types';
import DashboardCard from '../DashboardCard.vue';

interface CertificateDisplay {
    available?: boolean;
    installed?: boolean;
    display?: boolean;
    name?: string;
    serialNumber?: string;
    expires?: {
        date?: { year?: number; month?: number; day?: number };
        days?: number;
        displayWarning?: boolean;
    };
}

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const status = ref<{ global?: boolean; active?: boolean; restricted?: boolean; display?: boolean }>({});
const executeSslBackgroundCheck = ref(false);
const certificate = ref<CertificateDisplay>({});
const renewal = ref<CertificateDisplay>({});
const isAddCertificateLinkClicked = ref(false);
const sslTestDone = ref(false);
const cardStatus = ref('');
const deviceId = ref<string | number | undefined>(undefined);
let updateTimer: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const showRenewalCertificate = computed(() => status.value.global === true && renewal.value.available === true);
const showRenewalCertificateWarning = computed(() => status.value.global === true && renewal.value.display === true);

function getCaStatus(): 'OK' | 'WARN' | 'ERROR' {
    if (certificate.value.installed === false && !isAddCertificateLinkClicked.value && status.value.active) {
        return 'ERROR';
    }
    if (certificate.value.installed === undefined || certificate.value.installed === false) {
        return 'WARN';
    }
    return 'OK';
}

function determineCardStatus(): void {
    if (!executeSslBackgroundCheck.value) {
        cardStatus.value = (status.value.global && status.value.active ? '' : 'WARN');
    } else if (status.value.global && getCaStatus() === 'ERROR') {
        cardStatus.value = 'ERROR';
    } else if (!status.value.global ||
        !status.value.active ||
        getCaStatus() === 'WARN' ||
        showRenewalCertificateWarning.value) {
        cardStatus.value = 'WARN';
    } else {
        cardStatus.value = '';
    }
}

async function updateParentalControlData(): Promise<void> {
    try {
        const response = await ctx.userProfile.getCurrentUsersProfile();
        const profile = response.data || {};
        if (profile.controlmodeMaxUsage || profile.controlmodeTime || profile.controlmodeUrls) {
            status.value.restricted = true;
        }
    } catch (e) {
        // ignore
    }
}

async function update(forceReload?: boolean): Promise<{ data?: SslStatus } | undefined> {
    try {
        const response = await ctx.ssl.getSslStatus(forceReload);
        const ssl: SslStatus = response.data || {};
        status.value.global = ssl.globalSslStatus === true;
        executeSslBackgroundCheck.value = ssl.executeSslBackgroundCheck === true;
        if (status.value.global) {
            status.value.active = ssl.deviceSslStatus === true;
            await updateParentalControlData();
            certificate.value = { ...certificate.value, available: ssl.currentCertificateAvailable === true };
            if (ssl.currentCertificateAvailable) {
                certificate.value = {
                    available: true,
                    installed: ssl.currentCertificateInstalled === true,
                    display: true,
                    name: ssl.currentCertificate?.distinguishedName?.commonName,
                    serialNumber: ssl.rootCertSerialNumber,
                    expires: {
                        date: {
                            year: ssl.currentCertificateEndDate?.year,
                            month: ssl.currentCertificateEndDate?.month,
                            day: ssl.currentCertificateEndDate?.day
                        },
                        days: ssl.currentCertificateEndDate?.daysTill,
                        displayWarning: (ssl.currentCertificateEndDate?.daysTill ?? 0) < 30
                    }
                };
            }
            renewal.value = { ...renewal.value, available: ssl.renewalCertificateAvailable === true };
            if (ssl.renewalCertificateAvailable) {
                renewal.value = {
                    available: true,
                    installed: ssl.renewalCertificateInstalled === true,
                    display: ssl.renewalCertificateInstalled !== true,
                    name: ssl.renewalCertificate?.distinguishedName?.commonName,
                    serialNumber: ssl.renewalCertSerialNumber,
                    expires: {
                        date: {
                            year: ssl.renewalCertificateEndDate?.year ?? ssl.currentCertificateEndDate?.year,
                            month: ssl.renewalCertificateEndDate?.month ?? ssl.currentCertificateEndDate?.month,
                            day: ssl.renewalCertificateEndDate?.day ?? ssl.currentCertificateEndDate?.day
                        }
                    }
                };
            } else {
                renewal.value.display = false;
            }
        }
        status.value.display = true;
        determineCardStatus();
        return response;
    } catch (e) {
        ctx.logger.error('Could not update SSL status', e);
        return undefined;
    }
}

async function loadData(forceReload?: boolean): Promise<{ data?: SslStatus } | undefined> {
    try {
        const response = await ctx.deviceService.getDevice();
        deviceId.value = response.data?.id;
    } catch (e) {
        ctx.logger.error('Could not get device', e);
        return undefined;
    }
    return update(forceReload);
}

function normalizeSerialNumber(serial: unknown): string | undefined {
    if (typeof serial !== 'string') {
        return undefined;
    }
    const trimmed = serial.trim();
    return /^[1-9]\d*$/.test(trimmed) ? trimmed : undefined;
}

function getSslTestTargets(ssl: SslStatus): Array<{ serial: string; port: number }> {
    const targets: Array<{ serial: string; port: number }> = [];
    const rootSerial = normalizeSerialNumber(ssl.rootCertSerialNumber);
    if (ssl.currentCertificateAvailable === true && rootSerial !== undefined) {
        targets.push({ serial: rootSerial, port: 3001 });
    }
    const renewalSerial = normalizeSerialNumber(ssl.renewalCertSerialNumber);
    if (ssl.renewalCertificateAvailable === true && renewalSerial !== undefined) {
        targets.push({ serial: renewalSerial, port: 3002 });
    }
    return targets;
}

function canRunBackgroundSslTest(ssl: SslStatus | undefined): ssl is SslStatus {
    if (!ssl || ssl.executeSslBackgroundCheck !== true) {
        return false;
    }
    const id = deviceId.value;
    if (id === undefined || id === null || String(id).trim() === '') {
        return false;
    }
    return getSslTestTargets(ssl).length > 0;
}

function testSslCertificate(ssl: SslStatus): Promise<unknown> {
    const id = deviceId.value;
    if (id === undefined || id === null || String(id).trim() === '') {
        return Promise.resolve();
    }
    const targets = getSslTestTargets(ssl);
    if (targets.length === 0) {
        return Promise.resolve();
    }
    return Promise.all(targets.map((target) => ctx.ssl.testSsl(id, target.serial, target.port, true)));
}

function activateSsl(): void {
    ctx.ssl.setDeviceStatus(true).then((response) => {
        status.value.active = response === true;
        determineCardStatus();
    }, () => undefined);
}

function deactivateSsl(): void {
    ctx.ssl.setDeviceStatus(false).then((response) => {
        status.value.active = response === true;
        determineCardStatus();
    }, () => undefined);
}

function openSettings(): void {
    browserNavigation.open('/', 'eblocker.console', 'noopener,noreferrer');
}

function installCertificate(): void {
    ctx.logger.info('Link clicked to download CA root certificate.');
    isAddCertificateLinkClicked.value = true;
    determineCardStatus();
}

function certificateTooltip(cert: CertificateDisplay, add: boolean): string {
    const date = cert.expires?.date || {};
    const key = add ? 'SSL.CARD.CERTIFICATE.TOOLTIP_ADD' : 'SSL.CARD.CERTIFICATE.TOOLTIP';
    return t(key, {
        name: cert.name,
        day: date.day,
        month: date.month,
        year: date.year
    });
}

function renewalTooltip(cert: CertificateDisplay): string {
    const date = cert.expires?.date || {};
    const key = cert.installed ? 'SSL.CARD.RENEWAL.TOOLTIP' : 'SSL.CARD.RENEWAL.TOOLTIP_ADD';
    return t(key, {
        name: cert.name,
        day: date.day,
        month: date.month,
        year: date.year
    });
}

onMounted(() => {
    void loadData(false).then(async (response) => {
        const ssl = response && response.data ? response.data : undefined;
        if (canRunBackgroundSslTest(ssl)) {
            try {
                await testSslCertificate(ssl);
            } catch (e) {
                // Even if the certificate test fails, reload to reflect state.
            } finally {
                await loadData(true);
            }
        }
    }).catch(() => undefined).finally(() => {
        sslTestDone.value = true;
    });
    updateTimer = setInterval(() => {
        void loadData();
    }, 10000);
    ctx.dataService.registerComponentAsServiceListener('SSL', 'DeviceService');
    ctx.dataService.registerComponentAsServiceListener('SSL', 'SslService');
    ctx.dataService.registerComponentAsServiceListener('SSL', 'UserProfileService');
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('SSL');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateTimer !== undefined) {
        clearInterval(updateTimer);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('SSL', 'DeviceService');
    ctx.dataService.unregisterComponentAsServiceListener('SSL', 'SslService');
    ctx.dataService.unregisterComponentAsServiceListener('SSL', 'UserProfileService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_lock_black.svg"
        :card-title="t('SSL.CARD.TITLE')"
        tooltip="SSL.CARD.TOOLTIP"
        :card-id="cardId"
        :status="cardStatus"
    >
        <template #content>
            <div class="ssl-card">
                <div v-if="status.display" class="ssl-status-row">
                    <div class="ssl-status-label">
                        <span>{{ t('SSL.CARD.STATUS.LABEL') }}</span>
                        <span
                            class="ssl-status-icon"
                            :title="(status.active && status.global)
                                ? t('SSL.CARD.STATUS.ACTIVE.TOOLTIP')
                                : status.global
                                    ? t('SSL.CARD.STATUS.INACTIVE.TOOLTIP')
                                    : t('SSL.CARD.STATUS.INACTIVE.TOOLTIP_GLOBAL')"
                        >
                            <img
                                v-if="status.active && status.global"
                                src="/img/icons/ic_check_circle.svg"
                                class="content-ok"
                                alt=""
                                aria-hidden="true"
                            >
                            <img
                                v-else
                                src="/img/icons/ic_warning.svg"
                                class="content-warn"
                                alt=""
                                aria-hidden="true"
                            >
                        </span>
                    </div>
                    <div class="ssl-status-actions">
                        <button
                            v-if="status.active && status.global && !status.restricted"
                            type="button"
                            class="eb-button eb-button-flat"
                            @click="deactivateSsl"
                        >{{ t('SSL.CARD.STATUS.ACTIVE.BUTTON_LABEL') }}</button>
                        <button
                            v-if="!status.active && status.global && !status.restricted"
                            type="button"
                            class="eb-button eb-button-flat"
                            @click="activateSsl"
                        >{{ t('SSL.CARD.STATUS.INACTIVE.BUTTON_LABEL') }}</button>
                        <button
                            v-if="!status.global || (status.global && status.restricted)"
                            type="button"
                            class="eb-button eb-button-flat"
                            @click="openSettings"
                        >{{ t('SSL.CARD.STATUS.RESTRICTED.BUTTON_LABEL') }}</button>
                    </div>
                </div>

                <template v-if="executeSslBackgroundCheck && status.global && certificate.display">
                    <hr class="hide-gt-xs">
                    <div class="ssl-cert-row ssl-cert-height">
                        <div class="ssl-status-label">
                            <div class="ssl-cert-label">
                                <span>{{ t('SSL.CARD.CERTIFICATE.LABEL') }}</span>
                                <span v-if="certificate.expires?.displayWarning" class="sub-text">
                                    {{ t('SSL.CARD.CERTIFICATE.LABEL_EXPIRATION', { days: certificate.expires.days }) }}
                                </span>
                            </div>
                            <span
                                class="ssl-status-icon"
                                :title="showRenewalCertificate
                                    ? t('SSL.CARD.CERTIFICATE.TOOLTIP_OUTDATED')
                                    : certificateTooltip(certificate, certificate.installed !== true)"
                            >
                                <span v-if="!sslTestDone" class="eb-spinner small-spinner" role="status"></span>
                                <img
                                    v-else-if="getCaStatus() === 'OK'"
                                    src="/img/icons/ic_check_circle.svg"
                                    class="content-ok"
                                    alt=""
                                    aria-hidden="true"
                                >
                                <img
                                    v-else-if="getCaStatus() === 'WARN'"
                                    src="/img/icons/ic_warning.svg"
                                    class="content-warn"
                                    alt=""
                                    aria-hidden="true"
                                >
                                <img
                                    v-else
                                    src="/img/icons/ic_error.svg"
                                    class="content-error"
                                    alt=""
                                    aria-hidden="true"
                                >
                            </span>
                        </div>
                        <div class="ssl-cert-actions">
                            <a
                                v-if="!certificate.installed"
                                class="eb-button eb-button-flat button-label-wrap"
                                href="/api/ssl/caCertificate.crt"
                                @click="installCertificate"
                            >{{ t('SSL.CARD.CERTIFICATE.ADD.BUTTON_LABEL') }}</a>
                        </div>
                    </div>
                </template>

                <template v-if="executeSslBackgroundCheck && showRenewalCertificate">
                    <hr class="hide-gt-xs">
                    <div class="ssl-cert-row ssl-cert-height">
                        <div class="ssl-status-label">
                            <span>{{ t('SSL.CARD.RENEWAL.LABEL') }}</span>
                            <span class="ssl-status-icon" :title="renewalTooltip(renewal)">
                                <img
                                    v-if="showRenewalCertificateWarning"
                                    src="/img/icons/ic_warning.svg"
                                    class="content-warn"
                                    alt=""
                                    aria-hidden="true"
                                >
                                <img
                                    v-else
                                    src="/img/icons/ic_check_circle.svg"
                                    class="content-ok"
                                    alt=""
                                    aria-hidden="true"
                                >
                            </span>
                        </div>
                        <div class="ssl-cert-actions">
                            <a
                                class="eb-button eb-button-flat button-label-wrap"
                                href="/api/ssl/renewalCertificate.crt"
                            >{{ t('SSL.CARD.RENEWAL.ADD.BUTTON_LABEL') }}</a>
                        </div>
                    </div>
                </template>

                <div class="ssl-wizard-row">
                    <a
                        class="eb-button eb-button-flat"
                        :class="{ 'disabled': !sslTestDone }"
                        :aria-disabled="!sslTestDone"
                        href="#!/httpsguide"
                        :aria-label="t('SSL.CARD.ACTION.START_WIZARD')"
                        @click="!sslTestDone && $event.preventDefault()"
                    >{{ t('SSL.CARD.ACTION.START_WIZARD') }}</a>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
