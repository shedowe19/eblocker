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
import type { ConnectionTestResult } from '../types';

const CONNECTION_TIMEOUT = 10000;

interface RawTestResult {
    content: unknown;
    status: string;
    httpcode: number;
    httpdesc: string;
}

type FetchLike = (input: string, init?: RequestInit) => Promise<Response>;

export class ConnectionTestService {
    constructor(private readonly fetchFn: FetchLike = (input, init) => globalThis.fetch(input, init)) {}

    async makeTestRequest(protocol: string, url: string): Promise<RawTestResult> {
        if (protocol !== 'http' && protocol !== 'https') {
            throw 'Unsupported protocol specified, expected \'http\' or \'https\'';
        }
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), CONNECTION_TIMEOUT);
        try {
            const response = await this.fetchFn(protocol + '://' + url, {
                method: 'GET',
                headers: { Accept: 'application/json' },
                signal: controller.signal
            });
            const content = await this.parseContent(response);
            return {
                content,
                status: response.ok ? 'success' : 'error',
                httpcode: response.status,
                httpdesc: response.statusText
            };
        } catch (error) {
            return {
                content: undefined,
                status: 'error',
                httpcode: 0,
                httpdesc: ''
            };
        } finally {
            clearTimeout(timer);
        }
    }

    private async parseContent(response: Response): Promise<unknown> {
        try {
            if (typeof response.text === 'function') {
                const text = await response.text();
                if (!text) {
                    return undefined;
                }
                try {
                    return JSON.parse(text);
                } catch (e) {
                    return text;
                }
            }
            if (typeof response.json === 'function') {
                return await response.json();
            }
        } catch (e) {
            return undefined;
        }
        return undefined;
    }

    private processResponse(
        checkType: string,
        successHttpCode: number,
        response: RawTestResult
    ): ConnectionTestResult {
        return {
            checkType,
            checkStatus: response.httpcode === successHttpCode ? 'passed' : 'failed',
            checkDetails: response
        };
    }

    makePatternBlockerTestRequest(): Promise<ConnectionTestResult> {
        return this.makeTestRequest('http', 'setup.eblocker.org/_check_/pattern-blocker')
            .then((response) => this.processResponse('patternBlockerTest', 204, response));
    }

    makeHttpRoutingTestRequest(protocol: 'http' | 'https'): Promise<ConnectionTestResult> {
        return this.makeTestRequest(protocol, 'setup.eblocker.org/_check_/routing')
            .then((response) => this.processResponse(
                protocol === 'https' ? 'httpsRoutingTest' : 'httpRoutingTest', 204, response));
    }

    makeIpv6RoutingTestRequest(): Promise<ConnectionTestResult> {
        return this.makeTestRequest('http', 'ipv6.eblocker.org/_check_/routing')
            .then((response) => this.processResponse('ipv6RoutingTest', 204, response));
    }

    makeAdsDomainBlockerTestRequest(): Promise<ConnectionTestResult> {
        return this.makeTestRequest('http', 'ads.domainblockercheck.eblocker.org/_check_/domain-blocker')
            .then((response) => this.processResponse('adsDomainBlockerTest', 200, response));
    }

    makeTrackerDomainBlockerTestRequest(): Promise<ConnectionTestResult> {
        return this.makeTestRequest('http', 'tracker.domainblockercheck.eblocker.org/_check_/domain-blocker')
            .then((response) => this.processResponse('trackerDomainBlockerTest', 200, response));
    }

    makeDnsFirewallTestRequest(): Promise<ConnectionTestResult> {
        return this.makeTestRequest('http', 'dnscheck.eblocker.org/api/check/route')
            .then((response) => this.processResponse('dnsFirewallTest', 204, response));
    }

    makeRoutingTestRequest(): Promise<ConnectionTestResult> {
        return this.makeTestRequest('http', 'controlbar.eblocker.org/api/check/route')
            .then((response) => this.processResponse('routingTest', 204, response));
    }

    async makeConnectionTests(): Promise<Record<string, ConnectionTestResult>> {
        const results: Record<string, ConnectionTestResult> = {};
        const add = (response: ConnectionTestResult): void => {
            results[response.checkType] = response;
        };
        const tests: Array<Promise<ConnectionTestResult>> = [
            this.makePatternBlockerTestRequest(),
            this.makeHttpRoutingTestRequest('http'),
            this.makeHttpRoutingTestRequest('https'),
            this.makeAdsDomainBlockerTestRequest(),
            this.makeTrackerDomainBlockerTestRequest(),
            this.makeRoutingTestRequest(),
            this.makeDnsFirewallTestRequest(),
            this.makeIpv6RoutingTestRequest()
        ];
        await Promise.all(tests.map((test) => test.then(add, add)));
        return results;
    }
}
