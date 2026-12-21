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
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type {
    ConnectionTestEvaluation,
    ConnectionTestResult,
    DashboardDevice,
    NetworkStatus,
    SslStatus
} from '../../types';
import DashboardCard from '../DashboardCard.vue';
import ConnectionTestDetail from './ConnectionTestDetail.vue';

interface ConfigurationData {
    https?: SslStatus;
    device?: DashboardDevice;
    network?: NetworkStatus;
    dns?: boolean;
}

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const currentDeviceActivated = ref(false);
const checksStatus = ref({ running: false, resultsPresent: false });
const firstCheck = ref(true);
const checkResults = ref<Record<string, ConnectionTestResult>>({});
const checkResultsUi = ref<Record<string, ConnectionTestEvaluation>>({});
const showExplanations = ref<Record<string, boolean>>({});
const dashboardLoadedViaHttps = ref(false);
const dashboardHttpLocation = ref<string | undefined>(undefined);
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let minimumTimer: ReturnType<typeof setTimeout> | undefined;

const webfilteringLabel = computed(() => {
    const https = checkResultsUi.value.https;
    if (!checksStatus.value.running && https && https.ok === https.expected) {
        return 'CONNECTION_TEST.CARD.RESULT.WEBFILTERINGTEST_WITH_HTTPS.LABEL';
    }
    return 'CONNECTION_TEST.CARD.RESULT.WEBFILTERINGTEST.LABEL';
});

function hideAllExplanations(): void {
    showExplanations.value = {};
    checkResultsUi.value = {};
}

function setHttpLocation(): void {
    if (window.location.protocol === 'https:') {
        dashboardLoadedViaHttps.value = true;
        ctx.api.get<string>('/controlbar/console/ip', { headers: { Scheme: 'http:' } }).then((response) => {
            if (typeof response.data === 'string') {
                dashboardHttpLocation.value = response.data + '/dashboard/';
            } else {
                dashboardHttpLocation.value = 'http://' + window.location.hostname + '/dashboard/';
            }
        }).catch((response) => {
            ctx.logger.error('Error while getting server url ', response);
            dashboardHttpLocation.value = 'http://' + window.location.hostname + '/dashboard/';
        });
    } else {
        dashboardLoadedViaHttps.value = false;
    }
}

function getConfigurationData(): Promise<ConfigurationData> {
    const config: ConfigurationData = {};
    const tasks: Array<Promise<unknown>> = [
        ctx.ssl.getSslStatus(true).then((response) => { config.https = response.data; }, () => undefined),
        ctx.deviceService.getDevice(true).then((response) => { config.device = response.data; }, () => undefined),
        ctx.network.getNetworkStatus().then((response) => { config.network = response.data; }, () => undefined),
        ctx.dns.getStatus(true).then((response) => { config.dns = response.data === true; }, () => undefined)
    ];
    const minimumDelay = new Promise<void>((resolve) => {
        minimumTimer = setTimeout(() => {
            minimumTimer = undefined;
            resolve();
        }, 2000);
    });
    return Promise.all([...tasks, minimumDelay]).then(() => config, () => config);
}

function shouldUseDomainBlocker(device: DashboardDevice, https: SslStatus): boolean {
    if (device.filterMode === 'NONE') {
        return false;
    }
    if (device.filterMode === 'AUTOMATIC' &&
        https.deviceSslStatus === true && https.globalSslStatus === true) {
        return false;
    }
    if (device.filterMode === 'ADVANCED') {
        return false;
    }
    return true;
}

function shouldUsePatternBlocker(device: DashboardDevice, https: SslStatus): boolean {
    if (device.filterMode === 'NONE') {
        return false;
    }
    if (device.filterMode === 'AUTOMATIC' &&
        https.deviceSslStatus === true && https.globalSslStatus === true) {
        return true;
    }
    if (device.filterMode === 'ADVANCED') {
        return true;
    }
    return false;
}

function shouldRouteIpv6(networkConfig: NetworkStatus): boolean {
    return networkConfig.globalIp6AddressAvailable === true;
}

function evaluateDomainBlocker(
    cfgData: ConfigurationData,
    testresult: ConnectionTestResult,
    filterTypeEnabledKey: 'filterAdsEnabled' | 'filterTrackersEnabled'
): ConnectionTestEvaluation {
    const deviceConfig = cfgData.device;
    const httpsConfig = cfgData.https;
    const dnsEnabled = cfgData.dns === true;
    if (!deviceConfig || !httpsConfig) {
        return { ok: false, expected: false, expl: ['CONFIGURATION_DATA_MISSING'] };
    }
    const shouldBlockDomains = shouldUseDomainBlocker(deviceConfig, httpsConfig) &&
        dnsEnabled && deviceConfig[filterTypeEnabledKey] === true;
    const ok = testresult.checkStatus === 'passed';
    const expected = shouldBlockDomains === ok;
    const expl: string[] = [];
    if (!expected) {
        expl.push('DNS_RESPONSE_CACHED');
    }
    return { ok, expected, expl };
}

function evaluateDns(cfgData: ConfigurationData, testresult: ConnectionTestResult): ConnectionTestEvaluation {
    const dnsEnabled = cfgData.dns === true;
    const ok = testresult.checkStatus === 'passed';
    const expected = dnsEnabled === ok;
    const expl: string[] = [];
    if (!expected) {
        expl.push('DNS_RESPONSE_CACHED', 'SECURE_DNS_DOH', 'DNS_OVER_TLS_VPN');
    }
    return { ok, expected, expl };
}

function evaluateHttp(_cfgData: ConfigurationData, testresult: ConnectionTestResult): ConnectionTestEvaluation {
    const ok = testresult.checkStatus === 'passed';
    const expected = ok;
    const expl: string[] = [];
    if (!expected) {
        expl.push('INTERNET_CONNECTIVITY');
    }
    return { ok, expected, expl };
}

function evaluateHttps(cfgData: ConfigurationData, testresult: ConnectionTestResult): ConnectionTestEvaluation {
    const httpsConfig = cfgData.https;
    if (!httpsConfig) {
        return { ok: false, expected: false, expl: ['CONFIGURATION_DATA_MISSING'] };
    }
    const shouldProcessHttps = httpsConfig.deviceSslStatus === true && httpsConfig.globalSslStatus === true;
    const ok = testresult.checkStatus === 'passed';
    const expected = shouldProcessHttps === ok;
    const expl: string[] = [];
    if (!expected) {
        if (shouldProcessHttps) {
            expl.push('CERT_NOT_INSTALLED');
        }
        expl.push('EXISTING_SSL_SESSION');
    }
    return { ok, expected, expl };
}

function evaluatePattern(cfgData: ConfigurationData, testresult: ConnectionTestResult): ConnectionTestEvaluation {
    const deviceConfig = cfgData.device;
    const httpsConfig = cfgData.https;
    if (!deviceConfig || !httpsConfig) {
        return { ok: false, expected: false, expl: ['CONFIGURATION_DATA_MISSING'] };
    }
    const ok = testresult.checkStatus === 'passed';
    const expected = shouldUsePatternBlocker(deviceConfig, httpsConfig) === ok;
    const expl: string[] = [];
    if (!expected) {
        expl.push('INTERNET_CONNECTIVITY');
    }
    return { ok, expected, expl };
}

function evaluateRouting(cfgData: ConfigurationData, testresult: ConnectionTestResult): ConnectionTestEvaluation {
    const networkConfig = cfgData.network;
    if (!networkConfig) {
        return { ok: false, expected: false, expl: ['CONFIGURATION_DATA_MISSING'] };
    }
    const ok = testresult.checkStatus === 'passed';
    const expected = ok;
    const expl: string[] = [];
    if (!expected) {
        expl.push('ROUTING_SECOND_NETWORK');
        if (networkConfig.automatic !== true) {
            expl.push('DHCP_LEASE_OLD');
        }
    }
    return { ok, expected, expl };
}

function evaluateIpv6(cfgData: ConfigurationData, testresult: ConnectionTestResult): ConnectionTestEvaluation {
    const networkConfig = cfgData.network;
    if (!networkConfig) {
        return { ok: false, expected: false, expl: ['CONFIGURATION_DATA_MISSING'] };
    }
    const ok = testresult.checkStatus === 'passed';
    const ip6Leak = testresult.checkDetails?.httpcode === 200;
    const routeIpv6 = shouldRouteIpv6(networkConfig);
    const expected = routeIpv6 === ok && !ip6Leak;
    const warning = routeIpv6 && !ok && !ip6Leak;
    const expl: string[] = [];
    if (!expected) {
        if (ip6Leak) {
            expl.push('IPV6_LEAK');
        } else if (routeIpv6) {
            expl.push('NO_IPV6_ON_CLIENT');
        } else {
            expl.push('NO_IPV6_ON_EBLOCKER');
        }
    }
    return warning ? { ok, expected, expl, warning: true } : { ok, expected, expl };
}

function combinedDomainBlockerResult(
    adsResult: ConnectionTestEvaluation,
    trackerResult: ConnectionTestEvaluation
): ConnectionTestEvaluation {
    let ok = false;
    const expected = adsResult.expected && trackerResult.expected;
    if (expected) {
        ok = adsResult.ok || trackerResult.ok;
    }
    return { ok, expected, expl: [] };
}

function combinedWebFilteringResult(
    httpResult: ConnectionTestEvaluation,
    httpsResult: ConnectionTestEvaluation
): ConnectionTestEvaluation {
    const expected = httpResult.expected && httpsResult.expected;
    const ok = expected;
    return { ok, expected, expl: [] };
}

function connectionTest(): void {
    hideAllExplanations();
    firstCheck.value = false;
    checksStatus.value.running = true;
    void getConfigurationData().then((cfgData) => {
        return ctx.connectionTest.makeConnectionTests().then((response) => {
            checkResults.value = response;
            const ui: Record<string, ConnectionTestEvaluation> = {};
            ui.adsdomain = evaluateDomainBlocker(cfgData, response.adsDomainBlockerTest, 'filterAdsEnabled');
            ui.tracker = evaluateDomainBlocker(cfgData, response.trackerDomainBlockerTest, 'filterTrackersEnabled');
            ui.dns = evaluateDns(cfgData, response.dnsFirewallTest);
            ui.http = evaluateHttp(cfgData, response.httpRoutingTest);
            ui.https = evaluateHttps(cfgData, response.httpsRoutingTest);
            ui.ipv6 = evaluateIpv6(cfgData, response.ipv6RoutingTest);
            ui.pattern = evaluatePattern(cfgData, response.patternBlockerTest);
            ui.routing = evaluateRouting(cfgData, response.routingTest);
            ui.domainblocker = combinedDomainBlockerResult(ui.adsdomain, ui.tracker);
            ui.webfiltering = combinedWebFilteringResult(ui.http, ui.https);
            checkResultsUi.value = ui;
            if (!ui.dns.ok) {
                showExplanations.value = { ...showExplanations.value, dns: true };
            }
            checksStatus.value.resultsPresent = true;
            checksStatus.value.running = false;
        }, (error) => {
            checkResults.value = error || {};
            checksStatus.value.running = false;
        });
    }).catch((error) => {
        ctx.logger.error('Could not perform connection tests', error);
        checksStatus.value.running = false;
    });
}

function clear(): void {
    hideAllExplanations();
    checkResults.value = {};
    checkResultsUi.value = {};
    checksStatus.value.running = false;
    firstCheck.value = true;
    checksStatus.value.resultsPresent = false;
}

onMounted(() => {
    hideAllExplanations();
    ctx.deviceService.getDevice().then((response) => {
        currentDeviceActivated.value = response.data?.enabled === true;
    }, () => {
        currentDeviceActivated.value = false;
    });
    setHttpLocation();
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('CONNECTION_TEST');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (minimumTimer !== undefined) {
        clearTimeout(minimumTimer);
    }
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/baseline-check_circle_outline-24px.svg"
        :card-title="t('CONNECTION_TEST.CARD.TITLE')"
        tooltip="CONNECTION_TEST.CARD.TOOLTIP"
        :card-id="cardId"
        :hide-top-divider="!(checksStatus.resultsPresent || checksStatus.running)"
        :hide-bottom-divider="!currentDeviceActivated"
    >
        <template #content>
            <div
                v-if="(checksStatus.resultsPresent || checksStatus.running) && currentDeviceActivated"
                class="connection-test-list"
            >
                <ConnectionTestDetail
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.routing"
                    v-model:show-explanations="showExplanations.routing"
                    test-label="CONNECTION_TEST.CARD.RESULT.ROUTINGTEST.LABEL"
                />
                <ConnectionTestDetail
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.dns"
                    :show-usage-as-text="true"
                    v-model:show-explanations="showExplanations.dns"
                    test-label="CONNECTION_TEST.CARD.RESULT.DNSFIREWALLTEST.LABEL"
                />
                <ConnectionTestDetail
                    v-if="checksStatus.running || (checkResultsUi.webfiltering && checkResultsUi.webfiltering.expected)"
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.webfiltering"
                    v-model:show-explanations="showExplanations.webfiltering"
                    :test-label="webfilteringLabel"
                />
                <ConnectionTestDetail
                    v-if="checkResultsUi.webfiltering && !checkResultsUi.webfiltering.expected && !checksStatus.running"
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.http"
                    v-model:show-explanations="showExplanations.http"
                    test-label="CONNECTION_TEST.CARD.RESULT.WEBFILTERINGTEST_HTTP.LABEL"
                />
                <ConnectionTestDetail
                    v-if="checkResultsUi.webfiltering && !checkResultsUi.webfiltering.expected && !checksStatus.running"
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.https"
                    v-model:show-explanations="showExplanations.https"
                    test-label="CONNECTION_TEST.CARD.RESULT.WEBFILTERINGTEST_HTTPS.LABEL"
                />
                <ConnectionTestDetail
                    v-if="checksStatus.running || (checkResultsUi.domainblocker && checkResultsUi.domainblocker.expected)"
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.domainblocker"
                    :show-usage-as-text="true"
                    v-model:show-explanations="showExplanations.domainblocker"
                    test-label="CONNECTION_TEST.CARD.RESULT.DOMAINBLOCKERTEST.LABEL"
                />
                <ConnectionTestDetail
                    v-if="checkResultsUi.domainblocker && !checkResultsUi.domainblocker.expected && !checksStatus.running"
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.adsdomain"
                    v-model:show-explanations="showExplanations.adsdomain"
                    test-label="CONNECTION_TEST.CARD.RESULT.ADSDOMAINBLOCKERTEST.LABEL"
                />
                <ConnectionTestDetail
                    v-if="checkResultsUi.domainblocker && !checkResultsUi.domainblocker.expected && !checksStatus.running"
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.tracker"
                    v-model:show-explanations="showExplanations.tracker"
                    test-label="CONNECTION_TEST.CARD.RESULT.TRACKERDOMAINBLOCKERTEST.LABEL"
                />
                <ConnectionTestDetail
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.pattern"
                    :show-usage-as-text="true"
                    v-model:show-explanations="showExplanations.pattern"
                    test-label="CONNECTION_TEST.CARD.RESULT.PATTERNBLOCKERTEST.LABEL"
                />
                <ConnectionTestDetail
                    :checks-status="checksStatus"
                    :check-result="checkResultsUi.ipv6"
                    :show-usage-as-text="true"
                    v-model:show-explanations="showExplanations.ipv6"
                    test-label="CONNECTION_TEST.CARD.RESULT.IPV6TEST.LABEL"
                />
            </div>
        </template>
        <template #actions>
            <template v-if="currentDeviceActivated">
                <template v-if="!checksStatus.running && !dashboardLoadedViaHttps">
                    <button
                        v-if="firstCheck"
                        type="button"
                        class="eb-button eb-button-flat"
                        @click="connectionTest"
                    >{{ t('CONNECTION_TEST.CARD.BUTTON_CHECK.LABEL') }}</button>
                    <button
                        v-else
                        type="button"
                        class="eb-button eb-button-flat"
                        @click="connectionTest"
                    >{{ t('CONNECTION_TEST.CARD.BUTTON_CHECK_REPEAT.LABEL') }}</button>
                    <button
                        v-if="checksStatus.resultsPresent"
                        type="button"
                        class="eb-button eb-button-flat"
                        @click="clear"
                    >{{ t('CONNECTION_TEST.CARD.BUTTON_CLEAR.LABEL') }}</button>
                </template>
                <div v-if="checksStatus.running">
                    {{ t('CONNECTION_TEST.CARD.EXPLANATION.RUNNING') }}
                </div>
                <div v-if="dashboardLoadedViaHttps" class="connection-test-http-link">
                    {{ t('CONNECTION_TEST.CARD.DASHBOARD_HTTP_LINK.LABEL') }}:
                    <a :href="dashboardHttpLocation" rel="noopener">
                        {{ t('CONNECTION_TEST.CARD.DASHBOARD_HTTP_LINK.LINKTEXT') }}
                    </a>
                </div>
            </template>
        </template>
    </DashboardCard>
</template>
