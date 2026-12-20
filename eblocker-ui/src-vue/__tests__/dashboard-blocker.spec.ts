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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { nextTick } from 'vue';
import { mount, type DOMWrapper, type VueWrapper } from '@vue/test-utils';
import DashboardApp from '../dashboard/App.vue';
import { browserNavigation } from '../dashboard/utils/navigation';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { DEFAULT_USERS, makeDashboardRoutes, settleDashboard, type DashboardRouteOptions } from './dashboard-helpers';

function findButton(wrapper: VueWrapper | DOMWrapper<Element>, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Dashboard blocker pages', () => {
    let wrapper: VueWrapper | undefined;
    let replaceSpy: ReturnType<typeof vi.spyOn>;
    let backSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch(makeDashboardRoutes()).fetchFn);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        replaceSpy = vi.spyOn(browserNavigation, 'replace').mockImplementation(() => undefined);
        backSpy = vi.spyOn(browserNavigation, 'back').mockImplementation(() => undefined);
        vi.spyOn(browserNavigation, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/dashboard/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(
        hashPath: string,
        options: DashboardRouteOptions = {},
        route?: (routes: ReturnType<typeof makeDashboardRoutes>) => Record<string, MockHandler | MockResponseSpec>
    ): Promise<ReturnType<typeof createMockFetch>> {
        setLocation(hashPath.startsWith('/dashboard/') ? hashPath : '/dashboard/' + hashPath);
        const base = makeDashboardRoutes(options);
        const routes = route ? route(base) : base;
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('renders time restriction access denied page and retries target', async () => {
        const target = 'https://www.example.com/page';
        await start('/dashboard/#!/blocked/EBLKR_ACCESS_DENIED?target=' + encodeURIComponent(target) +
            '&restrictions=TIME_FRAME&profileId=2&userId=1', { cards: [] });
        expect(wrapper!.text()).toContain('Access has been denied');
        expect(wrapper!.text()).toContain('The eBlocker Parental Controls have denied access to the requested URL:');
        expect(wrapper!.text()).toContain(target);
        expect(wrapper!.text()).toContain('Alice');
        expect(wrapper!.text()).toContain('Internet access is not allowed at this time.');
        expect(wrapper!.text()).not.toContain('Change user');
        expect(wrapper!.find('a[href="/#/parentalcontrol"]').attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'Try again').trigger('click');
        expect(replaceSpy).toHaveBeenCalledWith(target);
        await findButton(wrapper!, 'Configuration').trigger('click');
    });

    it('renders domain block access denied with list name, safe search iframe and user change dialog', async () => {
        const users = [
            ...DEFAULT_USERS,
            { id: 3, name: 'Bob', system: false, containsPin: true, userRole: 'CHILD', associatedProfileId: 2 }
        ];
        const mock = await start('/dashboard/#!/blocked/EBLKR_ACCESS_DENIED?target=' +
            encodeURIComponent('https://bad.example/page') +
            '&listId=10&domain=bad.example&profileId=2&userId=1', { cards: [], users });
        const text = wrapper!.text();
        expect(text).toContain('The domain');
        expect(text).toContain('bad.example');
        expect(text).toContain('Ads');
        expect(text).toContain('Protected search');
        const iframe = wrapper!.find('.access-denied-search iframe');
        expect(iframe.exists()).toBe(true);
        expect(iframe.attributes('src')).toBe('https://search.example/embed');
        expect(wrapper!.text()).toContain('Change user');
        expect(mock.count('GET', '/api/dashboard/filterlists')).toBe(1);

        await findButton(wrapper!, 'Change user').trigger('click');
        await settleDashboard();
        const dialog = wrapper!.find('#pin-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.text()).toContain('Select user');
        expect(dialog.text()).toContain('PIN entry');
        await dialog.find('#pin-input').setValue('1234');
        await dialog.find('form').trigger('submit');
        await settleDashboard();
        const operating = mock.find('PUT', '/api/dashboard/users/operatinguser');
        expect(operating[0].body).toEqual({ id: 3, pin: '1234' });
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
    });

    it('supports external ACL access denied parameters', async () => {
        await start('/dashboard/#!/blocked/EBLKR_ACCESS_DENIED?target=' +
            encodeURIComponent('https://bad.example/') +
            '&externalAclMessage=2,10,bad.example,1', { cards: [] });
        expect(wrapper!.text()).toContain('Access has been denied');
        expect(wrapper!.text()).toContain('bad.example');
    });

    it('handles usage time disabled access denied page with remaining time and toggle', async () => {
        const mock = await start('/dashboard/#!/blocked/EBLKR_ACCESS_DENIED?target=' +
            encodeURIComponent('https://example.org/') +
            '&restrictions=USAGE_TIME_DISABLED&profileId=2&userId=1', { cards: [] });
        const text = wrapper!.text();
        expect(text).toContain('The daily Internet access time is limited');
        expect(text).toContain('Internet access is enabled');
        expect(text).toContain('Remaining time: 1:50');
        const toggle = wrapper!.find('.wizard-target-block .switch-input');
        await toggle.setValue(false);
        await settleDashboard();
        expect(mock.count('DELETE', '/api/parentalcontrol/usage')).toBe(1);
        await toggle.setValue(true);
        await settleDashboard();
        expect(mock.count('POST', '/api/parentalcontrol/usage')).toBe(1);
        await findButton(wrapper!, 'Try again').trigger('click');
        await settleDashboard();
        expect(replaceSpy).toHaveBeenCalledWith('https://example.org/');
    });

    it('redirects custom domain blocks and generic access denied errors', async () => {
        await start('/dashboard/#!/blocked/EBLKR_ACCESS_DENIED?target=' +
            encodeURIComponent('https://bad.example/') +
            '&listId=99&domain=bad.example&profileId=2&userId=1', { cards: [] }, (routes) => ({
            ...routes,
            'GET /api/dashboard/filterlists': {
                body: [{ id: 99, category: 'CUSTOM', builtin: false, customerCreatedName: 'My list', filterType: 'blacklist' }]
            }
        }));
        expect(replaceSpy).toHaveBeenCalled();
        const customUrl = String(replaceSpy.mock.calls[0][0]);
        expect(customUrl).toContain('EBLKR_BLOCKED_ADS_TRACKERS');
        expect(customUrl).toContain('category=CUSTOM');
        expect(customUrl).toContain('domain=bad.example');
        expect(customUrl).toContain('listId=99');

        wrapper!.unmount();
        wrapper = undefined;
        replaceSpy.mockClear();
        await start('/dashboard/#!/blocked/ERR_ACCESS_DENIED?target=' + encodeURIComponent('https://x.example'), { cards: [] });
        expect(replaceSpy).toHaveBeenCalled();
        expect(String(replaceSpy.mock.calls[0][0])).toContain('GENERIC_ACCESS_DENIED');
    });

    it('blocks ads/trackers page pauses device and redirects after confirmation', async () => {
        const target = 'https://tracker.example/page';
        const mock = await start('/dashboard/#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS?target=' +
            encodeURIComponent(target) + '&category=TRACKERS&domain=tracker.example', { cards: [] });
        expect(wrapper!.text()).toContain('Tracker detected!');
        expect(wrapper!.text()).toContain('tracker.example');
        await findButton(wrapper!, 'Pause eBlocker and continue').trigger('click');
        await settleDashboard();
        const dialog = wrapper!.find('.dashboard-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.text()).toContain('Pause eBlocker for this device for 5 minutes?');
        await dialog.find('form').trigger('submit');
        await settleDashboard();
        const pausePut = mock.find('PUT', '/api/device/pause/1')[0];
        expect(pausePut.body).toEqual({ pausing: 300 });
        expect(wrapper!.text()).toContain('You will be redirected shortly ...');
        await vi.advanceTimersByTimeAsync(1000);
        expect(replaceSpy).toHaveBeenCalledWith(target);
    });

    it('shows pause failure error on blocked ads page', async () => {
        await start('/dashboard/#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS?target=' +
            encodeURIComponent('https://ads.example/') + '&category=ADS&domain=ads.example', { cards: [] }, (routes) => ({
            ...routes,
            'PUT /api/device/pause/1': { status: 500, body: 'pause failed' }
        }));
        expect(wrapper!.text()).toContain('Ad detected!');
        await findButton(wrapper!, 'Pause eBlocker and continue').trigger('click');
        await settleDashboard();
        await wrapper!.find('.dashboard-dialog form').trigger('submit');
        await settleDashboard();
        expect(wrapper!.text()).toContain('Unable to pause the eBlocker for this device.');
        expect(replaceSpy).not.toHaveBeenCalled();
    });

    it('removes custom domain on blocked ads page', async () => {
        const mock = await start('/dashboard/#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS?target=' +
            encodeURIComponent('https://blocked.example/') +
            '&category=CUSTOM&domain=blocked.example', { cards: [] });
        expect(wrapper!.text()).toContain('Blocked domain!');
        expect(wrapper!.findAll('button').some((b) => b.text().includes('Pause eBlocker and continue'))).toBe(false);
        await findButton(wrapper!, 'Remove Domain').trigger('click');
        await settleDashboard();
        const put = mock.find('PUT', '/api/dashboard/customdomainfilter/1')[0];
        expect(put.body).toEqual({ blacklistedDomains: [], whitelistedDomains: ['allowed.example'] });
        await vi.advanceTimersByTimeAsync(10000);
        expect(replaceSpy).toHaveBeenCalledWith('https://blocked.example/');
    });

    it('renders blocked malware and whitelisted pages with sanitized content', async () => {
        window.history.pushState({}, '', '/previous-page');
        await start('/dashboard/#!/blocked/EBLKR_BLOCKED_MALWARE?target=' +
            encodeURIComponent('https://malware.example/file') + '&malware=b%20trojan,a%20virus', { cards: [] });
        expect(wrapper!.text()).toContain('Access has been blocked');
        expect(wrapper!.text()).toContain('malware.example');
        expect(wrapper!.text()).not.toContain('Blocking list');
        const malwareItems = wrapper!.findAll('.wizard-message-block li').map((item) => item.text());
        expect(malwareItems).toEqual(['a virus', 'b trojan']);
        await findButton(wrapper!, 'Back').trigger('click');
        expect(backSpy).toHaveBeenCalled();

        wrapper!.unmount();
        wrapper = undefined;
        await start('/dashboard/#!/blocked/EBLKR_BLOCKED_WHITELISTED?target=' +
            encodeURIComponent('https://whitelisted.example/'), { cards: [] });
        expect(wrapper!.text()).toContain('Blocked access');
        expect(wrapper!.text()).toContain('whitelisted.example');
        expect(wrapper!.text()).toContain('cached DNS responses');
        await findButton(wrapper!, 'Retry').trigger('click');
        expect(replaceSpy).toHaveBeenCalledWith('https://whitelisted.example/');
    });

    it('shows blocking list on blocked malware page when listName is present', async () => {
        await start('/dashboard/#!/blocked/EBLKR_BLOCKED_MALWARE?target=' +
            encodeURIComponent('https://malware.example/file') +
            '&malware=b%20trojan,a%20virus&listName=Malware+URLs+%26+More', { cards: [] });
        expect(wrapper!.text()).toContain('Access has been blocked');
        expect(wrapper!.text()).toContain('Blocking list: Malware URLs & More');
        const source = wrapper!.find('.redirect-source-list strong');
        expect(source.exists()).toBe(true);
        expect(source.text()).toBe('Malware URLs & More');
    });

    it('handles SSL whitelist options page and Tor handshake redirect', async () => {
        const target = 'https://secure.example:8443/path?x=1';
        const error = btoa('SSL handshake failed|detail');
        const mock = await start('/dashboard/#!/blocked/ERR_SECURE_CONNECT_FAIL?target=' +
            encodeURIComponent(target) + '&error=' + encodeURIComponent(error) +
            '&appErrorCode=SQUID_ERR_SSL_HANDSHAKE&token=abc', { cards: [] });
        expect(wrapper!.text()).toContain('HTTPS error on current website');
        expect(wrapper!.text()).toContain('SSL handshake failed');
        const inputs = wrapper!.findAll('.whitelist-options-inputs input');
        expect((inputs[0].element as HTMLInputElement).value).toBe('secure.example:8443');
        expect((inputs[1].element as HTMLInputElement).value).toBe('secure.example:8443');
        expect((inputs[1].element as HTMLInputElement).disabled).toBe(true);
        await findButton(wrapper!, 'Add to HTTPS exemption list and continue').trigger('click');
        await settleDashboard();
        const post = mock.find('POST', '/api/dashboard/ssl/whitelist')[0];
        expect(post.body).toEqual({ label: 'secure.example:8443', domains: ['secure.example:8443'] });
        await vi.advanceTimersByTimeAsync(1000);
        expect(replaceSpy).toHaveBeenCalledWith(target);

        wrapper!.unmount();
        wrapper = undefined;
        replaceSpy.mockClear();
        await start('/dashboard/#!/blocked/ERR_SECURE_CONNECT_FAIL?target=' +
            encodeURIComponent(target) + '&error=' + encodeURIComponent(error) +
            '&appErrorCode=SQUID_ERR_SSL_HANDSHAKE', { cards: [] }, (routes) => ({
            ...routes,
            'GET /api/dashboard/tor/config': { body: { sessionUseTor: true } }
        }));
        expect(replaceSpy).toHaveBeenCalled();
        expect(String(replaceSpy.mock.calls[0][0])).toContain('ERR_ZERO_SIZE_OBJECT');
    });

    it('renders squid error page with Tor/VPN reasons, detail decoding and disable actions', async () => {
        const target = 'https://broken.example/path';
        const mock = await start('/dashboard/#!/blocked/ERR_CONNECT_FAIL?target=' +
            encodeURIComponent(target) + '&error=ERR_CONNECT_FAIL&errorDetails=' +
            encodeURIComponent(btoa('Connection refused by peer')) + '&token=xyz', { cards: [] }, (routes) => ({
            ...routes,
            'GET /api/dashboard/tor/config': { body: { sessionUseTor: true } },
            'GET /api/dashboard/vpn/profiles/status/me': { body: { profileId: 10, active: true, up: false } }
        }));
        const text = wrapper!.text();
        expect(text).toContain('Connection error on current website');
        expect(text).toContain('broken.example');
        expect(text).toContain('Connection failed.');
        expect(text).toContain('Connection refused by peer');
        expect(text).toContain('The server or the target network is currently unavailable.');
        expect(text).toContain('IP anonymization might be interrupted.');
        expect(text).toContain('VPN connection might be interrupted.');
        expect(text).toContain('Disable IP anonymization and try again');
        expect(text).toContain('Disable VPN and try again');

        await findButton(wrapper!, 'Disable IP anonymization and try again').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/dashboard/tor/config')[0].body).toEqual({ sessionUseTor: false });
        await vi.advanceTimersByTimeAsync(1000);
        expect(replaceSpy).toHaveBeenCalledWith(target);

        wrapper!.unmount();
        wrapper = undefined;
        replaceSpy.mockClear();
        const secondMock = await start('/dashboard/#!/blocked/ERR_CONNECT_FAIL?target=' +
            encodeURIComponent(target) + '&error=ERR_CONNECT_FAIL&errorDetails=' +
            encodeURIComponent(btoa('Connection refused by peer')) + '&token=xyz', { cards: [] }, (routes) => ({
            ...routes,
            'GET /api/dashboard/tor/config': { body: { sessionUseTor: false } },
            'GET /api/dashboard/vpn/profiles/status/me': { body: { profileId: 10, active: true, up: false } }
        }));
        await findButton(wrapper!, 'Disable VPN and try again').trigger('click');
        await settleDashboard();
        expect(secondMock.count('PUT', '/api/dashboard/vpn/profiles/10/status-this')).toBe(1);
        await vi.advanceTimersByTimeAsync(2000);
        expect(replaceSpy).toHaveBeenCalledWith(target);
        await nextTick();
    });

    it('handles malformed error details and unknown blocker types gracefully', async () => {
        const mock = await start('/dashboard/#!/blocked/UNKNOWN_TYPE?target=' +
            encodeURIComponent('https://unknown.example/') + '&error=ERR_DNS_FAIL&errorDetails=%%%invalid', { cards: [] });
        expect(wrapper!.text()).toContain('Connection error on current website');
        expect(wrapper!.text()).toContain('The domain could not be resolved to an IP address.');
        expect(wrapper!.text()).toContain('-');
        expect(mock.count('GET', '/api/dashboard/tor/config')).toBeGreaterThanOrEqual(1);
    });
});
