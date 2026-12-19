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
export const CARD_COMPONENT_NAMES: Record<string, string> = {
    ANONYMIZATION: 'ANONYMIZATION',
    BLOCKER_STATISTICS_TOTAL: 'BLOCKER_STATISTICS_TOTAL',
    CONNECTION_TEST: 'CONNECTION_TEST',
    CONSOLE: 'CONSOLE',
    DEVICE_FIREWALL: 'DEVICE_FIREWALL',
    DEVICE_STATUS: 'DEVICE_STATUS',
    DNS_STATISTICS: 'DNS_STATISTICS',
    DOMAIN_BLOCKLIST: 'DOMAIN_BLOCKLIST',
    DOMAIN_PASSLIST: 'DOMAIN_PASSLIST',
    FILTER: 'FILTER',
    FRAG_FINN: 'FRAG_FINN',
    ICON: 'ICON',
    MESSAGE: 'MESSAGE',
    MOBILE: 'MOBILE',
    ONLINE_TIME: 'ONLINE_TIME',
    PAUSE: 'PAUSE',
    PARENTAL_CONTROL: 'PARENTAL_CONTROL',
    SSL: 'SSL',
    USER: 'USER',
    WHITELIST: 'WHITELIST'
};

export function isKnownCardName(name: unknown): boolean {
    return typeof name === 'string' && Object.prototype.hasOwnProperty.call(CARD_COMPONENT_NAMES, name);
}
