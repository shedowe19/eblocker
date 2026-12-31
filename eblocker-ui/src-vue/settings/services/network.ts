/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import moment from 'moment';
import type { ApiResponse } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import type { DnsConfiguration, DnsRecord, NetworkConfig, SecureDnsConfiguration } from '../types';

const NETWORK_PATH = '/api/adminconsole/network';
const PATH_DHCP_STATE = NETWORK_PATH + '/dhcpstate';
const PATH_SETUP_INFO = NETWORK_PATH + '/setupPageInfo';
const PATH_DHCP_SERVERS = NETWORK_PATH + '/dhcpservers';
const PATH_IP6 = NETWORK_PATH + '/ip6';
const REQUEST_TIMEOUT_DHCP_SERVERS = 20000;

const ALLOWED_DHCP_LEASE_TIMES = [600, 1800, 3600, 21600, 86400, 432000, 864000];

export class NetworkService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n
    ) {}

    getDhcpServers(): Promise<ApiResponse<string[]>> {
        return this.api.get(PATH_DHCP_SERVERS, { timeoutMs: REQUEST_TIMEOUT_DHCP_SERVERS });
    }

    getDhcpState(): Promise<ApiResponse<boolean>> {
        return this.api.get(PATH_DHCP_STATE);
    }

    getSetupInfo(): Promise<ApiResponse<Record<string, unknown>>> {
        return this.api.get(PATH_SETUP_INFO);
    }

    getNetworkConfig(): Promise<ApiResponse<NetworkConfig>> {
        return this.api.get(PATH_NETWORK_PATH());
    }

    setNetworkConfig(config: NetworkConfig): Promise<ApiResponse<NetworkConfig>> {
        return this.api.put(PATH_NETWORK_PATH(), config);
    }

    getNetworkIp6Config(): Promise<ApiResponse<Record<string, any>>> {
        return this.api.get(PATH_IP6);
    }

    setNetworkIp6Config(config: Record<string, any>): Promise<ApiResponse<Record<string, any>>> {
        return this.api.put(PATH_IP6, config);
    }

    processBackendErrors(errors: string[] | string | undefined): Record<string, string> {
        const errorPrefix = 'error.network.';
        const ret: Record<string, string> = {};
        const list = Array.isArray(errors) ? errors : typeof errors === 'string' ? errors.split(', ') : [];
        list.forEach((element) => {
            if (element === errorPrefix + 'ipAddress.wrongNetwork') {
                ret.ipAddress = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            } else if (element === errorPrefix + 'gateway.wrongNetwork') {
                ret.gateway = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            } else if (element === errorPrefix + 'dhcpRangeFirst.wrongNetwork') {
                ret.firstDHCP = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            } else if (element === errorPrefix + 'dhcpRangeLast.wrongNetwork') {
                ret.lastDHCP = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            } else if (element === errorPrefix + 'dhcp.wrongNetwork') {
                ret.firstDHCP = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
                ret.lastDHCP = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            } else if (element === errorPrefix + 'networkMask.invalid') {
                ret.networkMask = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            } else if (element === errorPrefix + 'dhcp.invalidRange') {
                ret.firstDHCP = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
                ret.lastDHCP = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            }
        });
        return ret;
    }

    getDhcpLeaseTimes(): Record<string, string> {
        const result: Record<string, string> = {};
        ALLOWED_DHCP_LEASE_TIMES.forEach((seconds) => {
            result[String(seconds)] = moment.duration(seconds, 'seconds').locale(this.i18n.locale.value).humanize();
        });
        return result;
    }

    getDhcpLeaseTimeTranslation(leaseTime: number): string {
        const times = this.getDhcpLeaseTimes();
        let tmpKey = 0;
        Object.keys(times).forEach((key) => {
            const numericKey = parseInt(key, 10);
            if (numericKey <= leaseTime && numericKey > tmpKey) {
                tmpKey = numericKey;
            }
        });
        return times[String(tmpKey)] || '';
    }
}

function PATH_NETWORK_PATH(): string {
    return NETWORK_PATH;
}

const DNS_PATH = '/api/adminconsole/dns';
const PATH_STATUS = DNS_PATH + '/status';
const PATH_CACHE = DNS_PATH + '/cache';

export interface DnsCacheFlushResult {
    requested?: boolean;
    confirmed?: boolean;
    status?: string;
}
const PATH_CONFIG_RESOLVE = DNS_PATH + '/config/resolvers';
const PATH_TEST_RESOLVE = DNS_PATH + '/config/resolvers/test';
const PATH_CONFIG_RECORD = DNS_PATH + '/config/records';
const PATH_CONFIG_STATS = DNS_PATH + '/stats';

function addDefaultIpv6Servers(current: unknown, provider: string,
                               quad4: string[], quad6: string[],
                               cloud4: string[], cloud6: string[]): string[] {
    const ipv4 = provider === 'cloudflare' ? cloud4 : quad4;
    const ipv6 = provider === 'cloudflare' ? cloud6 : quad6;
    if (!Array.isArray(current) || current.length === 0 || arraysEqual(current, ipv4)) {
        return ipv4.concat(ipv6);
    }
    return current.slice();
}

function arraysEqual(a: unknown[], b: unknown[]): boolean {
    return a.length === b.length && a.every((value, index) => value === b[index]);
}

export class DnsService {
    private dnsStatusCache: Promise<ApiResponse<boolean>> | undefined;
    private dnsStatus: boolean | undefined;
    private dnsConfig: DnsConfiguration | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    loadDnsStatus(reload: boolean = false): Promise<ApiResponse<boolean>> {
        if (this.dnsStatusCache && !reload) {
            return this.dnsStatusCache;
        }
        const promise = this.api.get<boolean>(PATH_STATUS).then((response) => {
            this.dnsStatus = response.data === true;
            return response;
        }).catch((error) => {
            this.dnsStatusCache = undefined;
            throw error;
        });
        this.dnsStatusCache = promise;
        return promise;
    }

    getStatus(): boolean | undefined {
        return this.dnsStatus;
    }

    setDnsStatusLocally(value: boolean): void {
        this.dnsStatus = value;
    }

    invalidateCache(): void {
        this.dnsStatusCache = undefined;
    }

    saveDnsStatus(status: boolean): Promise<boolean> {
        return this.api.put<boolean>(PATH_STATUS, status).then((response) => {
            this.dnsStatus = response.data === true;
            return this.dnsStatus;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    flushDnsCache(): Promise<ApiResponse<DnsCacheFlushResult>> {
        return this.api.delete<DnsCacheFlushResult>(PATH_CACHE).finally(() => {
            this.invalidateCache();
        });
    }

    isDnsCacheFlushConfirmed(response: ApiResponse<unknown> | undefined): boolean {
        if (!response || !response.data || typeof response.data !== 'object') {
            return false;
        }
        const data = response.data as DnsCacheFlushResult;
        return data.confirmed === true || data.status === 'confirmed';
    }

    loadDnsCacheInfo(): Promise<Record<string, any>> {
        return this.api.get<Record<string, any>>(PATH_CACHE + '/info')
            .then((response) => response.data || {});
    }

    loadDnsConfiguration(): Promise<DnsConfiguration> {
        return this.api.get<Record<string, any>>(PATH_CONFIG_RESOLVE).then((response) => {
            this.dnsConfig = this.normalizeConfiguration(response.data);
            return this.dnsConfig;
        });
    }

    getDnsConfig(): DnsConfiguration | undefined {
        return this.dnsConfig;
    }

    saveDnsConfiguration(configuration: DnsConfiguration): Promise<DnsConfiguration> {
        return this.api.put<Record<string, any>>(PATH_CONFIG_RESOLVE, this.stripDownConfiguration(configuration))
            .then((response) => {
                this.dnsConfig = this.normalizeConfiguration(response.data);
                return this.dnsConfig;
            }).finally(() => {
                this.invalidateCache();
            });
    }

    testDnsServer(server: string): Promise<ApiResponse<Record<string, any>>> {
        return this.api.post<Record<string, any>>(PATH_TEST_RESOLVE, { server });
    }

    loadDnsRecords(): Promise<Record<string, DnsRecord>> {
        return this.api.get<DnsRecord[]>(PATH_CONFIG_RECORD).then((response) => {
            return this.normalizeDnsRecords(response.data || []);
        });
    }

    saveDnsRecords(records: Record<string, DnsRecord>): Promise<Record<string, DnsRecord>> {
        return this.api.put<DnsRecord[]>(PATH_CONFIG_RECORD, this.stripDownDnsRecords(records)).then((response) => {
            return this.normalizeDnsRecords(response.data || []);
        }).finally(() => {
            this.invalidateCache();
        });
    }

    loadDnsStats(hours: number): Promise<Record<string, Record<string, any>>> {
        return this.api.get<{ nameServerStats?: Array<Record<string, any>> }>(PATH_CONFIG_STATS + '?hours=' + hours)
            .then((response) => {
                const statsByNameServer: Record<string, Record<string, any>> = {};
                const stats = response.data || {};
                (stats.nameServerStats || []).forEach((stat) => {
                    statsByNameServer[String(stat.nameServer)] = stat;
                });
                return statsByNameServer;
            });
    }

    normalizeDnsRecords(data: DnsRecord[]): Record<string, DnsRecord> {
        const records: Record<string, DnsRecord> = {};
        (data || []).forEach((record) => {
            if (record.name !== undefined) {
                records[record.name] = {
                    name: record.name,
                    ipAddress: record.ipAddress,
                    ip6Address: record.ip6Address,
                    builtin: record.builtin
                };
            }
        });
        return records;
    }

    stripDownDnsRecords(records: Record<string, DnsRecord>): Array<Record<string, unknown>> {
        const data: Array<Record<string, unknown>> = [];
        Object.keys(records || {}).forEach((name) => {
            const record = records[name];
            const ipAddress = record.ipAddress || undefined;
            const ip6Address = record.ip6Address || undefined;
            if (!record.builtin && name !== undefined && name !== '' && (ipAddress !== undefined || ip6Address !== undefined)) {
                data.push({ name, ipAddress, ip6Address });
            }
        });
        return data;
    }

    stripDownConfiguration(configuration: DnsConfiguration | undefined): Record<string, unknown> {
        if (!configuration) {
            return {};
        }
        const stripped: Record<string, unknown> = {
            defaultResolver: configuration.selectedDnsMode,
            customResolverMode: configuration.dnsModeListStrategy,
            customNameServers: configuration.customNameServers,
            localDnsRecords: configuration.localDnsRecords
        };
        if (configuration.secureDns !== undefined) {
            stripped.secureDns = configuration.secureDns;
        }
        return stripped;
    }

    normalizeConfiguration(configuration: Record<string, any> | undefined): DnsConfiguration {
        if (!configuration) {
            return {};
        }
        const customNameServers: string[] = Array.isArray(configuration.customNameServers)
            ? configuration.customNameServers
            : [];
        const secureDns = this.normalizeSecureDns(configuration.secureDns);
        const normConf: DnsConfiguration = {
            selectedDnsMode: configuration.defaultResolver,
            dnsModeListStrategy: configuration.customResolverMode !== undefined ? configuration.customResolverMode : 'given',
            secureDns,
            customNameServers,
            dhcpNameServers: configuration.dhcpNameServers,
            ips: customNameServers.join('\n'),
            localDnsRecords: configuration.localDnsRecords
        };
        if (configuration.defaultResolver === 'secure' &&
            (secureDns.transport === 'dot' || secureDns.transport === 'doh')) {
            normConf.selectedDnsMode = secureDns.transport;
        }
        if (configuration.defaultResolver === 'dhcp') {
            normConf.modeDisplay = this.i18n.has('DHCP') ? this.i18n.t('DHCP') : 'DHCP';
            normConf.nameServers = configuration.dhcpNameServers;
        } else if (configuration.defaultResolver === 'tor') {
            normConf.modeDisplay = this.i18n.has('TOR') ? this.i18n.t('TOR') : 'TOR';
            normConf.nameServers = ['127.0.0.1'];
        } else if (configuration.defaultResolver === 'secure' ||
            configuration.defaultResolver === 'dot' ||
            configuration.defaultResolver === 'doh') {
            const mode = normConf.selectedDnsMode || 'secure';
            normConf.modeDisplay = mode.toUpperCase();
            normConf.nameServers = mode === 'dot' ? secureDns.dotServers :
                mode === 'doh' ? secureDns.dohServers : secureDns.plainServers;
        } else if (configuration.defaultResolver === 'custom') {
            normConf.nameServers = customNameServers;
            if (configuration.customResolverMode === 'default') {
                normConf.modeDisplay = this.i18n.has('CUSTOM_DEFAULT') ? this.i18n.t('CUSTOM_DEFAULT') : 'CUSTOM_DEFAULT';
            } else if (configuration.customResolverMode === 'round_robin') {
                normConf.modeDisplay = this.i18n.has('CUSTOM_ROUND_ROBIN') ? this.i18n.t('CUSTOM_ROUND_ROBIN') : 'CUSTOM_ROUND_ROBIN';
            } else if (configuration.customResolverMode === 'random') {
                normConf.modeDisplay = this.i18n.has('CUSTOM_RANDOM') ? this.i18n.t('CUSTOM_RANDOM') : 'CUSTOM_RANDOM';
            }
        }
        return normConf;
    }

    private normalizeSecureDns(input: unknown): SecureDnsConfiguration {
        const source: SecureDnsConfiguration = input && typeof input === 'object'
            ? { ...(input as SecureDnsConfiguration) }
            : {};
        const provider = source.provider === 'cloudflare' ? 'cloudflare' : 'quad9';
        return {
            ...source,
            provider,
            transport: source.transport || 'plain',
            validateDnssec: source.validateDnssec === true,
            plainServers: addDefaultIpv6Servers(source.plainServers, provider,
                ['9.9.9.9', '149.112.112.112'], ['2620:fe::fe', '2620:fe::9'],
                ['1.1.1.1', '1.0.0.1'], ['2606:4700:4700::1111', '2606:4700:4700::1001']),
            plainMode: source.plainMode || 'default',
            dotServers: addDefaultIpv6Servers(source.dotServers, provider,
                ['9.9.9.9|dns.quad9.net', '149.112.112.112|dns.quad9.net'],
                ['2620:fe::fe|dns.quad9.net', '2620:fe::9|dns.quad9.net'],
                ['1.1.1.1|cloudflare-dns.com', '1.0.0.1|cloudflare-dns.com'],
                ['2606:4700:4700::1111|cloudflare-dns.com', '2606:4700:4700::1001|cloudflare-dns.com']),
            dotMode: source.dotMode || 'default',
            dohServers: addDefaultIpv6Servers(source.dohServers, provider,
                ['https://9.9.9.9/dns-query|dns.quad9.net', 'https://149.112.112.112/dns-query|dns.quad9.net'],
                ['https://[2620:fe::fe]/dns-query|dns.quad9.net', 'https://[2620:fe::9]/dns-query|dns.quad9.net'],
                ['https://1.1.1.1/dns-query|cloudflare-dns.com', 'https://1.0.0.1/dns-query|cloudflare-dns.com'],
                ['https://[2606:4700:4700::1111]/dns-query|cloudflare-dns.com',
                    'https://[2606:4700:4700::1001]/dns-query|cloudflare-dns.com']),
            dohMode: source.dohMode || 'default'
        };
    }

    updateOrderNumbers<T extends Record<string, any>>(list: T[], newEntryId: unknown, newEntryOrderNumber: number, oldOrderNumber: number): T[] {
        const isMoveDown = newEntryOrderNumber > oldOrderNumber;
        return list.map((original) => {
            const entry: Record<string, any> = { ...original };
            if (entry.id !== newEntryId) {
                if (isMoveDown && entry.orderNumber <= newEntryOrderNumber && entry.orderNumber > oldOrderNumber) {
                    entry.orderNumber = entry.orderNumber - 1;
                } else if (!isMoveDown && entry.orderNumber >= newEntryOrderNumber && entry.orderNumber < oldOrderNumber) {
                    entry.orderNumber = entry.orderNumber + 1;
                }
            }
            return entry as T;
        });
    }

    updateDnsServer<T extends Record<string, any>>(list: T[], newEntry: T): T[] {
        return list.map((entry) => {
            if (entry.id === newEntry.id) {
                return { ...entry, orderNumber: newEntry.orderNumber, server: newEntry.server };
            }
            return { ...entry };
        });
    }

    getOrderNumber<T extends Record<string, any>>(list: T[], newEntryId: unknown): number {
        let oldOrder = -1;
        list.forEach((entry) => {
            if (entry.id === newEntryId) {
                oldOrder = entry.orderNumber;
            }
        });
        return oldOrder;
    }
}
