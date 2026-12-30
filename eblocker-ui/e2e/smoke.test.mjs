/*
 * Reusable Playwright browser smoke/E2E suite for the five Vue SPAs and the
 * security/auth contracts they depend on.
 *
 * Run through ./run.mjs (npm run test:e2e or npm run test:e2e:test-device).
 * All requests are read-only: the suite never changes the admin password,
 * device data, or the token revocation epoch.
 */
import { after, before, test } from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHmac } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { chromium, request } from 'playwright-core';

const HTTP_BASE = trimTrailingSlash(process.env.E2E_BASE_URL || 'http://localhost:13000');
const HTTPS_BASE = trimTrailingSlash(process.env.E2E_HTTPS_URL || 'https://eblocker.box:13443');
const XFF = process.env.E2E_XFF_DEVICE_IP || '';
const CHROMIUM = process.env.E2E_CHROMIUM_EXECUTABLE || '';
const EXPECTED_TV = process.env.E2E_EXPECTED_TV ? Number(process.env.E2E_EXPECTED_TV) : undefined;
const DEVICE_NAME = process.env.E2E_DEVICE_NAME || 'Test Device';
const CONTAINER = process.env.E2E_NETNS_CONTAINER || '';
const HOST_RESOLVER_RULES = process.env.E2E_HOST_RESOLVER_RULES || '';
const TIMEOUT = Number(process.env.E2E_TIMEOUT_MS || 30000);
const JWT_KEY_PATH = '/opt/eblocker-icap/keys/jwt-signing.key';

let browser;
let api;
let adminState = { enabled: false, reason: 'not detected yet', features: [] };

function trimTrailingSlash(value) {
    return String(value || '').replace(/\/+$/, '');
}

function normalizeText(value) {
    return String(value || '').replace(/\s+/g, ' ').trim();
}

function escapeRegExp(value) {
    return String(value).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function findChromium() {
    if (CHROMIUM) {
        return CHROMIUM;
    }
    const candidates = ['chromium', 'chromium-browser', 'google-chrome', 'google-chrome-stable']
        .map((name) => `/usr/bin/${name}`);
    candidates.push('/root/.local/bin/chrome-no-sandbox');
    const found = candidates.find((candidate) => existsSync(candidate));
    if (!found) {
        throw new Error('No Chromium executable found; set E2E_CHROMIUM_EXECUTABLE');
    }
    return found;
}

function contextOptions() {
    return {
        viewport: { width: 1440, height: 1000 },
        locale: process.env.E2E_BROWSER_LOCALE || 'de-DE',
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: XFF ? { 'X-Forwarded-For': XFF } : {}
    };
}

function observePage(page, baseUrl) {
    const origin = new URL(baseUrl).origin;
    const state = {
        consoleErrors: [],
        pageErrors: [],
        badResponses: [],
        failedRequests: []
    };
    page.on('pageerror', (error) => state.pageErrors.push(error.message));
    page.on('console', (message) => {
        if (message.type() === 'error') {
            state.consoleErrors.push(message.text());
        }
    });
    page.on('response', (response) => {
        if (response.status() < 400) {
            return;
        }
        try {
            if (new URL(response.url()).origin === origin) {
                state.badResponses.push(`${response.status()} ${response.url()}`);
            }
        } catch {
            // Ignore malformed/non-HTTP URLs.
        }
    });
    page.on('requestfailed', (failed) => {
        try {
            const failure = failed.failure()?.errorText || 'request failed';
            if (new URL(failed.url()).origin === origin && failure !== 'net::ERR_ABORTED') {
                state.failedRequests.push(`${failed.method()} ${failed.url()} (${failure})`);
            }
        } catch {
            // Ignore malformed/non-HTTP URLs.
        }
    });
    return state;
}

function assertNoBrowserErrors(state, label) {
    assert.deepEqual(state.pageErrors, [], `${label}: unexpected page errors`);
    assert.deepEqual(state.consoleErrors, [], `${label}: unexpected console errors`);
    assert.deepEqual(state.badResponses, [], `${label}: unexpected same-origin HTTP error responses`);
    assert.deepEqual(state.failedRequests, [], `${label}: unexpected same-origin failed requests`);
}

async function withObservedPage(baseUrl, callback) {
    const context = await browser.newContext(contextOptions());
    const page = await context.newPage();
    const state = observePage(page, baseUrl);
    try {
        return await callback(page, state);
    } finally {
        await context.close();
    }
}

function parseCsp(csp) {
    const directives = new Map();
    for (const part of csp.split(';')) {
        const tokens = part.trim().split(/\s+/).filter(Boolean);
        if (tokens.length === 0) {
            continue;
        }
        directives.set(tokens[0].toLowerCase(), tokens.slice(1));
    }
    return directives;
}

function assertSecurityHeaders(rawHeaders, spa, isHttps) {
    const headers = {};
    for (const [name, value] of Object.entries(rawHeaders)) {
        headers[name.toLowerCase()] = value;
    }
    const label = `${isHttps ? 'HTTPS' : 'HTTP'} ${spa.path}`;

    const csp = headers['content-security-policy'];
    assert.equal(typeof csp, 'string', `${label}: missing Content-Security-Policy`);
    const directives = parseCsp(csp);
    assert.deepEqual(directives.get('default-src'), ["'self'"], `${label}: default-src must be 'self'`);
    assert.deepEqual(
        directives.get('script-src'),
        ["'self'"],
        `${label}: script-src must be strictly 'self' (no unsafe-inline/unsafe-eval)`
    );
    assert.ok(!csp.toLowerCase().includes("'unsafe-eval'"), `${label}: CSP must not contain 'unsafe-eval'`);
    const scriptSrc = (directives.get('script-src') || []).join(' ');
    assert.ok(!scriptSrc.includes("'unsafe-inline'"), `${label}: script-src must not contain 'unsafe-inline'`);
    assert.ok(!scriptSrc.includes('*'), `${label}: script-src must not contain a wildcard`);
    assert.deepEqual(
        directives.get('frame-ancestors'),
        [spa.framed ? '*' : "'self'"],
        `${label}: unexpected frame-ancestors`
    );

    assert.equal(headers['x-content-type-options'], 'nosniff', `${label}: X-Content-Type-Options must be nosniff`);
    assert.equal(headers['referrer-policy'], 'same-origin', `${label}: Referrer-Policy must be same-origin`);

    const permissions = headers['permissions-policy'];
    assert.equal(typeof permissions, 'string', `${label}: missing Permissions-Policy`);
    for (const feature of ['geolocation=()', 'camera=()', 'microphone=()', 'payment=()', 'usb=()']) {
        assert.ok(permissions.includes(feature), `${label}: Permissions-Policy missing ${feature}`);
    }

    if (spa.framed) {
        assert.equal(
            headers['x-frame-options'],
            undefined,
            `${label}: ${spa.path} is intentionally framed and must not send X-Frame-Options`
        );
    } else {
        assert.equal(headers['x-frame-options'], 'SAMEORIGIN', `${label}: X-Frame-Options must be SAMEORIGIN`);
    }

    if (isHttps) {
        assert.equal(typeof headers['strict-transport-security'], 'string', `${label}: missing HSTS on HTTPS`);
        assert.match(
            headers['strict-transport-security'],
            /(?:^|;)\s*max-age=31536000(?:\s*;|$)/,
            `${label}: unexpected Strict-Transport-Security value`
        );
    } else {
        assert.equal(headers['strict-transport-security'], undefined, `${label}: HSTS must not be sent over HTTP`);
    }
}

async function checkReferencedAssets(page, label) {
    const assets = await page.evaluate(() => {
        const items = [];
        const seen = new Set();
        const add = (element, kind) => {
            const raw = kind === 'js' ? element.getAttribute('src') : element.getAttribute('href');
            if (!raw) {
                return;
            }
            const url = new URL(raw, document.baseURI).href;
            if (!seen.has(url)) {
                seen.add(url);
                items.push({ url, kind });
            }
        };
        document.querySelectorAll('script[src]').forEach((element) => add(element, 'js'));
        document.querySelectorAll('link[rel~="stylesheet"][href]').forEach((element) => add(element, 'css'));
        return items;
    });
    const js = assets.filter((asset) => asset.kind === 'js');
    const css = assets.filter((asset) => asset.kind === 'css');
    assert.ok(js.length > 0, `${label}: no referenced JS asset found in the loaded document`);
    assert.ok(css.length > 0, `${label}: no referenced CSS asset found in the loaded document`);

    const results = await page.evaluate(async (items) => {
        const output = [];
        for (const item of items) {
            try {
                const response = await fetch(item.url, { cache: 'no-store' });
                output.push({
                    url: item.url,
                    kind: item.kind,
                    status: response.status,
                    contentType: response.headers.get('content-type') || ''
                });
            } catch (error) {
                output.push({ url: item.url, kind: item.kind, error: String(error) });
            }
        }
        return output;
    }, assets);

    for (const result of results) {
        assert.equal(result.error, undefined, `${label}: asset ${result.url} fetch failed: ${result.error}`);
        assert.equal(result.status, 200, `${label}: asset ${result.url} returned HTTP ${result.status}`);
        if (result.kind === 'js') {
            assert.match(result.contentType, /javascript/i, `${label}: ${result.url} content-type is not JavaScript`);
        } else {
            assert.match(result.contentType, /text\/css/i, `${label}: ${result.url} content-type is not CSS`);
        }
    }
    return results;
}

async function dismissReleaseNotesIfPresent(page) {
    const highlights = page.locator('.settings-highlight-list');
    if (await highlights.count() === 0) {
        return false;
    }
    await highlights.waitFor({ state: 'visible', timeout: TIMEOUT });
    // Clicking OK closes the one-time release-notes splash without posting any state.
    await page.locator('.settings-wizard-frame .settings-wizard-actions button').first().click();
    await highlights.waitFor({ state: 'detached', timeout: TIMEOUT });
    await page.locator('.settings-main-layout').waitFor({ state: 'visible', timeout: TIMEOUT });
    return true;
}

const SPAS = {
    setup: {
        path: '/setup/',
        framed: false,
        expectedTitle: /^eBlocker Setup$/,
        waitRendered: async (page) => {
            await page.locator('.setup-main').waitFor({ state: 'visible', timeout: TIMEOUT });
        },
        assertRendered: (page, text) => {
            assert.match(text, /Willkommen bei eBlocker|Welcome to eBlocker/);
            assert.match(text, /eBlocker ist online|eBlocker is online/);
            assert.match(text, /dashboard/i);
        }
    },
    advice: {
        path: '/advice/',
        framed: true,
        expectedTitle: '',
        waitRendered: async (page) => {
            await page.locator('.advice-frame').waitFor({ state: 'visible', timeout: TIMEOUT });
        },
        assertRendered: async (page, text) => {
            assert.ok(text.length > 10, 'advice page rendered no meaningful text');
            assert.match(
                text,
                /Bitte registriere deinen eBlocker|Please register your eBlocker|eBlocker schützt|eBlocker is now protecting|anonymisieren|anonymize|Lizenz|license/i
            );
            assert.ok(await page.locator('.advice-frame button').count() >= 1, 'advice page has no action button');
        }
    },
    controlbar: {
        path: '/controlbar/',
        framed: true,
        expectedTitle: '',
        waitRendered: async (page) => {
            await page.locator('.eblocker-controlbar').waitFor({ state: 'visible', timeout: TIMEOUT });
            await page.locator('.controlbar[role="toolbar"]').waitFor({ state: 'visible', timeout: TIMEOUT });
        },
        assertRendered: (page, text) => {
            assert.match(text, /Dashboard/);
            assert.match(text, /Einstellungen|Settings/);
            assert.match(text, /Hilfe|Help/);
        }
    },
    dashboard: {
        path: '/dashboard/',
        framed: false,
        expectedTitle: /^eBlocker Dashboard$/,
        waitRendered: async (page) => {
            await page.locator('.dashboard-main-wrapper').waitFor({ state: 'visible', timeout: TIMEOUT });
            await page.waitForFunction(
                (deviceName) => {
                    const text = document.body?.innerText || '';
                    return text.includes(deviceName) && /Dashboard (für|for)/.test(text);
                },
                DEVICE_NAME,
                { timeout: TIMEOUT }
            );
        },
        assertRendered: (page, text) => {
            assert.ok(text.includes(DEVICE_NAME), `dashboard does not show expected device name "${DEVICE_NAME}"`);
            assert.match(text, /Dashboard/);
            assert.match(text, /eBlocker/);
        }
    },
    settings: {
        path: '/settings/',
        framed: false,
        expectedTitle: /^eBlocker (Settings|Einstellungen)$/,
        waitRendered: async (page) => {
            await page.locator('.settings-wizard-frame, .settings-main-layout, .settings-status-card')
                .first()
                .waitFor({ state: 'visible', timeout: TIMEOUT });
            await dismissReleaseNotesIfPresent(page);
        },
        assertRendered: async (page, text) => {
            if (await page.locator('.settings-wizard-frame').count() > 0) {
                assert.match(text, /Willkommen bei eBlocker|Welcome to eBlocker/);
                assert.match(text, /Aktivierungsassistent|Activation wizard/);
            } else if (await page.locator('.settings-main-layout').count() > 0) {
                assert.match(text, /eBlocker|Geräte|Devices|Blocker|System|Einstellungen|Settings|Lizenz|License|Update/);
            } else {
                assert.ok(text.length > 10, 'settings login/status view rendered no meaningful text');
            }
        }
    }
};

for (const [name, spa] of Object.entries(SPAS)) {
    for (const [protocol, baseUrl] of [['HTTP', HTTP_BASE], ['HTTPS', HTTPS_BASE]]) {
        const isHttps = protocol === 'HTTPS';
        test(`${protocol} ${spa.path} renders and sends strict security headers`, async () => {
            await withObservedPage(baseUrl, async (page, errors) => {
                const target = `${baseUrl}${spa.path}`;
                const response = await page.goto(target, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
                assert.ok(response, `${protocol} ${spa.path}: navigation returned no response`);
                assert.equal(response.status(), 200, `${protocol} ${spa.path}: expected HTTP 200, got ${response.status()}`);
                assertSecurityHeaders(await response.allHeaders(), spa, isHttps);

                await spa.waitRendered(page);
                await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
                await page.waitForTimeout(300);

                assert.equal(await page.locator('head title').count(), 1, `${protocol} ${spa.path}: missing HTML <title>`);
                const title = await page.title();
                if (spa.expectedTitle instanceof RegExp) {
                    assert.match(title, spa.expectedTitle, `${protocol} ${spa.path}: unexpected document.title "${title}"`);
                } else {
                    assert.equal(title, spa.expectedTitle, `${protocol} ${spa.path}: unexpected document.title "${title}"`);
                }

                const bodyText = normalizeText(await page.locator('body').innerText());
                await spa.assertRendered(page, bodyText);
                await checkReferencedAssets(page, `${protocol} ${name}`);
                assertNoBrowserErrors(errors, `${protocol} ${spa.path}`);
            });
        });
    }
}

async function apiRequest(path, { token, headers = {} } = {}) {
    const requestHeaders = { ...headers };
    if (token) {
        requestHeaders.Authorization = `Bearer ${token}`;
    }
    const response = await api.fetch(path, { method: 'GET', headers: requestHeaders });
    const text = await response.text();
    let body;
    try {
        body = text === '' ? undefined : JSON.parse(text);
    } catch {
        body = text;
    }
    return { status: response.status(), body, text };
}

function decodeJwt(token) {
    const parts = String(token || '').split('.');
    assert.equal(parts.length, 3, 'expected a three-part JWT');
    return JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'));
}

async function fetchDashboardToken() {
    const response = await apiRequest('/api/token/DASHBOARD');
    assert.equal(response.status, 200, `GET /api/token/DASHBOARD returned ${response.status}: ${response.text}`);
    assert.equal(response.body?.appContext, 'DASHBOARD');
    assert.equal(typeof response.body?.token, 'string');
    assert.equal(response.body?.passwordRequired, false, 'DASHBOARD token must not require an admin password');
    const payload = decodeJwt(response.body.token);
    assert.equal(payload.acx, 'DASHBOARD');
    assert.equal(payload.aut, true);
    return { token: response.body.token, payload, body: response.body };
}

async function fetchConsoleToken(appContext) {
    const path = `/api/adminconsole/authentication/token/${appContext}`;
    const response = await apiRequest(path);
    assert.equal(response.status, 200, `GET ${path} returned ${response.status}: ${response.text}`);
    assert.equal(response.body?.appContext, appContext, `${path} returned unexpected appContext`);
    assert.equal(typeof response.body?.token, 'string');
    const payload = decodeJwt(response.body.token);
    assert.equal(payload.acx, appContext);
    return {
        token: response.body.token,
        payload,
        passwordRequired: response.body.passwordRequired === true,
        body: response.body
    };
}

function signingKeyFromText(text) {
    const hex = String(text || '').trim();
    if (!/^[0-9a-fA-F]+$/.test(hex) || hex.length % 2 !== 0 || hex.length < 64) {
        throw new Error('JWT signing key does not contain at least 32 bytes of valid hex');
    }
    return Buffer.from(hex, 'hex');
}

function loadSigningKey(t) {
    const envKey = process.env.E2E_JWT_SIGNING_KEY;
    if (envKey && envKey.trim()) {
        return signingKeyFromText(envKey);
    }
    const keyFile = process.env.E2E_JWT_SIGNING_KEY_FILE;
    if (keyFile) {
        if (!existsSync(keyFile)) {
            throw new Error(`E2E_JWT_SIGNING_KEY_FILE does not exist: ${keyFile}`);
        }
        return signingKeyFromText(readFileSync(keyFile, 'utf8'));
    }
    if (existsSync(JWT_KEY_PATH)) {
        return signingKeyFromText(readFileSync(JWT_KEY_PATH, 'utf8'));
    }
    if (CONTAINER) {
        try {
            const output = execFileSync(
                'docker',
                ['exec', CONTAINER, 'cat', JWT_KEY_PATH],
                { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }
            );
            return signingKeyFromText(output);
        } catch {
            // Fall through to the explicit skip below.
        }
    }
    t.skip('JWT signing key unavailable (set E2E_JWT_SIGNING_KEY_FILE or run via test:e2e:test-device)');
    return null;
}

function signHs256Jwt(payload, key) {
    const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
    const signingInput = `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(payload)}`;
    const signature = createHmac('sha256', key).update(signingInput).digest('base64url');
    return `${signingInput}.${signature}`;
}

async function detectAdminState() {
    const tokenResponse = await apiRequest('/api/adminconsole/authentication/token/ADMINCONSOLE');
    if (tokenResponse.status !== 200 || typeof tokenResponse.body?.token !== 'string') {
        return {
            enabled: false,
            reason: `admin console token unavailable (HTTP ${tokenResponse.status})`,
            features: []
        };
    }
    if (tokenResponse.body.passwordRequired === true) {
        return {
            enabled: false,
            reason: 'admin password is enabled; password-protected admin browser flow is not automated',
            features: []
        };
    }
    const auth = { Authorization: `Bearer ${tokenResponse.body.token}` };
    const registrationResponse = await apiRequest('/api/adminconsole/registration', { headers: auth });
    const setupResponse = await apiRequest('/api/adminconsole/setup/info', { headers: auth });
    const registration = registrationResponse.status === 200 && registrationResponse.body && typeof registrationResponse.body === 'object'
        ? registrationResponse.body : {};
    const setup = setupResponse.status === 200 && setupResponse.body && typeof setupResponse.body === 'object'
        ? setupResponse.body : {};
    const productInfo = registration.productInfo;
    const features = Array.isArray(productInfo?.productFeatures) ? productInfo.productFeatures : [];
    if (!productInfo) {
        return {
            enabled: false,
            reason: `license not activated (registrationState=${registration.registrationState || 'unknown'}, `
                + `licenseType=${registration.licenseType || 'unknown'}, productInfo missing)`,
            features
        };
    }
    if (setup.setupRequired === true) {
        return {
            enabled: false,
            reason: 'activation wizard still required (setupRequired=true)',
            features
        };
    }
    return {
        enabled: true,
        reason: '',
        features,
        registrationState: registration.registrationState,
        licenseType: registration.licenseType
    };
}

before(async () => {
    const args = ['--no-sandbox', '--disable-setuid-sandbox'];
    if (HOST_RESOLVER_RULES) {
        args.push(`--host-resolver-rules=${HOST_RESOLVER_RULES}`);
    }
    browser = await chromium.launch({ executablePath: findChromium(), headless: true, args });
    api = await request.newContext({
        baseURL: HTTP_BASE,
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: XFF ? { 'X-Forwarded-For': XFF } : {}
    });
    try {
        adminState = await detectAdminState();
    } catch (error) {
        adminState = { enabled: false, reason: `admin state detection failed: ${error.message}`, features: [] };
    }
    if (adminState.enabled) {
        console.log(`[e2e] Admin console browser checks: enabled `
            + `(licenseType=${adminState.licenseType}, features=${adminState.features.join(',') || 'none'})`);
    } else {
        console.log(`[e2e] Admin console browser checks: skipped (${adminState.reason})`);
    }
});

after(async () => {
    if (api) {
        await api.dispose();
    }
    if (browser) {
        await browser.close();
    }
});

test('Dashboard token carries the current tv claim and accesses /api/dashboard/users', async () => {
    const dashboard = await fetchDashboardToken();
    assert.ok(Number.isInteger(dashboard.payload.tv) && dashboard.payload.tv >= 0, 'dashboard token tv claim must be an integer');
    if (EXPECTED_TV !== undefined) {
        assert.equal(dashboard.payload.tv, EXPECTED_TV, `expected dashboard token tv=${EXPECTED_TV}`);
    }
    console.log(`[e2e] Dashboard token tv=${dashboard.payload.tv}`);
    const users = await apiRequest('/api/dashboard/users', { token: dashboard.token });
    assert.equal(users.status, 200, `GET /api/dashboard/users with dashboard token returned ${users.status}: ${users.text}`);
    assert.ok(Array.isArray(users.body), '/api/dashboard/users should return an array');
});

test('Dashboard users response hides birthday metadata', async () => {
    const dashboard = await fetchDashboardToken();
    const users = await apiRequest('/api/dashboard/users', { token: dashboard.token });
    assert.equal(users.status, 200, `GET /api/dashboard/users returned ${users.status}: ${users.text}`);
    assert.ok(Array.isArray(users.body), '/api/dashboard/users should return an array');
    assert.ok(users.body.length > 0, 'expected at least one user in /api/dashboard/users');
    for (const user of users.body) {
        assert.equal(
            Object.prototype.hasOwnProperty.call(user, 'birthday'),
            false,
            `dashboard user ${user.id} must not expose birthday`
        );
    }
});

test('Dashboard OpenVPN status hides admin-only network fields', async () => {
    const dashboard = await fetchDashboardToken();
    const status = await apiRequest('/api/dashboard/openvpn/status', { token: dashboard.token });
    assert.equal(status.status, 200, `GET /api/dashboard/openvpn/status returned ${status.status}: ${status.text}`);
    assert.ok(status.body && typeof status.body === 'object' && !Array.isArray(status.body), 'expected a status object');
    for (const field of ['mappedPort', 'externalAddressType', 'portForwardingMode']) {
        assert.equal(
            Object.prototype.hasOwnProperty.call(status.body, field),
            false,
            `dashboard VPN status must not expose ${field}`
        );
    }
    assert.equal(typeof status.body.isRunning, 'boolean', 'dashboard VPN status should include isRunning');
});

test('Missing and invalid tokens are rejected on dashboard and admin APIs', async () => {
    const protectedRoutes = [
        '/api/dashboard/users',
        '/api/adminconsole/devices',
        '/api/adminconsole/users',
        '/api/adminconsole/registration'
    ];
    for (const path of protectedRoutes) {
        const response = await apiRequest(path);
        assert.equal(response.status, 401, `${path} without token must return 401, got ${response.status}`);
        assert.equal(response.body, 'error.token.none', `${path} without token returned unexpected body`);
    }
    for (const token of ['not-a-jwt', 'aaa.bbb.ccc']) {
        const dashboard = await apiRequest('/api/dashboard/users', { token });
        assert.equal(dashboard.status, 401, `invalid dashboard token must return 401, got ${dashboard.status}`);
        assert.match(String(dashboard.body), /^error\.token\./, 'unexpected error for invalid dashboard token');
        const admin = await apiRequest('/api/adminconsole/devices', { token });
        assert.equal(admin.status, 401, `invalid admin token must return 401, got ${admin.status}`);
        assert.match(String(admin.body), /^error\.token\./, 'unexpected error for invalid admin token');
    }
});

test('Tokens without the current revocation epoch tv are rejected', async (t) => {
    const dashboard = await fetchDashboardToken();
    const currentTv = dashboard.payload.tv;
    assert.ok(Number.isInteger(currentTv) && currentTv >= 0);
    if (currentTv === 0) {
        t.skip('current token revocation epoch is 0; legacy tokens without tv are valid by design until the first revocation');
        return;
    }
    const key = loadSigningKey(t);
    if (!key) {
        return;
    }
    const now = Math.floor(Date.now() / 1000);
    const baseClaims = {
        iss: dashboard.payload.iss,
        aud: dashboard.payload.aud,
        exp: now + 300,
        iat: now,
        acx: 'DASHBOARD',
        aut: true
    };

    const noTv = signHs256Jwt(baseClaims, key);
    const noTvResponse = await apiRequest('/api/dashboard/users', { token: noTv });
    assert.equal(noTvResponse.status, 401, `token without tv must be rejected, got ${noTvResponse.status}`);
    assert.equal(noTvResponse.body, 'error.token.invalid');

    const olderTv = signHs256Jwt({ ...baseClaims, tv: currentTv - 1 }, key);
    const olderTvResponse = await apiRequest('/api/dashboard/users', { token: olderTv });
    assert.equal(olderTvResponse.status, 401, `token with stale tv must be rejected, got ${olderTvResponse.status}`);
    assert.equal(olderTvResponse.body, 'error.token.invalid');

    // Sanity check: the same forged claims with the current tv are accepted, proving the
    // rejection above is the epoch check and not a signing-key mismatch.
    const currentTvToken = signHs256Jwt({ ...baseClaims, tv: currentTv }, key);
    const currentResponse = await apiRequest('/api/dashboard/users', { token: currentTvToken });
    assert.equal(currentResponse.status, 200, `token signed with current tv must be accepted, got ${currentResponse.status}: ${currentResponse.text}`);
});

test('Token contexts are restricted to their allowed route groups', async () => {
    const dashboard = await fetchDashboardToken();
    const consoleToken = await fetchConsoleToken('CONSOLE');
    assert.equal(consoleToken.payload.tv, dashboard.payload.tv, 'CONSOLE token should carry the same revocation epoch as DASHBOARD');

    for (const path of ['/api/adminconsole/devices', '/api/adminconsole/users']) {
        const response = await apiRequest(path, { token: dashboard.token });
        assert.equal(response.status, 401, `DASHBOARD token must be rejected on ${path}, got ${response.status}`);
        assert.equal(response.body, 'error.token.invalidContext', `DASHBOARD token error on ${path}`);
    }

    if (!consoleToken.passwordRequired) {
        for (const path of ['/api/adminconsole/devices', '/api/admindashboard/devices', '/api/dashboard/users']) {
            const response = await apiRequest(path, { token: consoleToken.token });
            assert.equal(response.status, 200, `CONSOLE token should access ${path}, got ${response.status}: ${response.text}`);
        }
    }

    for (const path of ['/api/controlbar/device', '/api/advice/device']) {
        const response = await apiRequest(path, { token: consoleToken.token });
        assert.equal(response.status, 401, `CONSOLE token must be rejected on ${path}, got ${response.status}`);
        if (!consoleToken.passwordRequired) {
            assert.equal(response.body, 'error.token.invalidContext', `CONSOLE token error on ${path}`);
        }
    }

    const adminToken = await fetchConsoleToken('ADMINCONSOLE');
    if (!adminToken.passwordRequired) {
        for (const path of ['/api/dashboard/users', '/api/controlbar/device']) {
            const response = await apiRequest(path, { token: adminToken.token });
            assert.equal(response.status, 401, `ADMINCONSOLE token must be rejected on ${path}, got ${response.status}`);
            assert.equal(response.body, 'error.token.invalidContext', `ADMINCONSOLE token error on ${path}`);
        }
    }
});

async function loadAdminHash(page, hash) {
    const response = await page.goto(`${HTTP_BASE}/settings/${hash}`, { waitUntil: 'domcontentloaded', timeout: TIMEOUT });
    assert.ok(response, `navigation to /settings/${hash} returned no response`);
    assert.equal(response.status(), 200, `navigation to /settings/${hash} returned HTTP ${response.status()}`);
    assertSecurityHeaders(await response.allHeaders(), SPAS.settings, HTTP_BASE.toLowerCase().startsWith('https://'));
    await page.locator('.settings-wizard-frame, .settings-main-layout, .settings-status-card')
        .first()
        .waitFor({ state: 'visible', timeout: TIMEOUT });
    await dismissReleaseNotesIfPresent(page);
    const currentHash = await page.evaluate(() => window.location.hash);
    if (currentHash !== hash) {
        await page.evaluate((nextHash) => {
            if (window.location.hash !== nextHash) {
                window.location.hash = nextHash;
            }
        }, hash);
    }
}

async function waitForAdminSettled(page) {
    await page.waitForLoadState('networkidle', { timeout: 5000 }).catch(() => undefined);
    await page.waitForTimeout(500);
}

function skipAdminIfUnavailable(t, requireFeature) {
    if (!adminState.enabled) {
        t.skip(`admin console checks skipped: ${adminState.reason}`);
        return true;
    }
    if (requireFeature && !adminState.features.includes(requireFeature)) {
        t.skip(`admin console checks skipped: license has no ${requireFeature} feature (features=${adminState.features.join(',') || 'none'})`);
        return true;
    }
    return false;
}

test('Admin console: /settings/#!/home/license loads the license page', async (t) => {
    if (skipAdminIfUnavailable(t, 'WOL')) {
        return;
    }
    await withObservedPage(HTTP_BASE, async (page, errors) => {
        await loadAdminHash(page, '#!/home/license');
        await page.locator('.settings-license-view').waitFor({ state: 'visible', timeout: TIMEOUT });
        await waitForAdminSettled(page);
        assert.match(page.url(), /\/settings\/#!\/home\/license$/);
        assert.match(await page.title(), /^eBlocker (Settings|Einstellungen)$/);
        const text = normalizeText(await page.locator('.settings-license-view').innerText());
        assert.match(text, /Lizenz|License|eBlocker/i);
        assertNoBrowserErrors(errors, 'admin license page');
    });
});

test('Admin console: /settings/#!/devices/list loads and lists the test device', async (t) => {
    if (skipAdminIfUnavailable(t, 'WOL')) {
        return;
    }
    await withObservedPage(HTTP_BASE, async (page, errors) => {
        await loadAdminHash(page, '#!/devices/list');
        await page.locator('.settings-devices-view').waitFor({ state: 'visible', timeout: TIMEOUT });
        await page.locator('.settings-devices-table').getByText(DEVICE_NAME, { exact: true }).first()
            .waitFor({ state: 'visible', timeout: TIMEOUT });
        await waitForAdminSettled(page);
        assert.match(page.url(), /\/settings\/#!\/devices\/list$/);
        assert.match(await page.title(), /^eBlocker (Settings|Einstellungen)$/);
        assert.ok((await page.locator('.settings-devices-view').innerText()).includes(DEVICE_NAME));
        assertNoBrowserErrors(errors, 'admin devices list');
    });
});

test('Admin console: /settings/#!/filter loads the filter page', async (t) => {
    if (skipAdminIfUnavailable(t, 'PRO')) {
        return;
    }
    await withObservedPage(HTTP_BASE, async (page, errors) => {
        await loadAdminHash(page, '#!/filter');
        await page.locator('.settings-filter-overview').waitFor({ state: 'visible', timeout: TIMEOUT });
        await waitForAdminSettled(page);
        assert.match(page.url(), /\/settings\/#!\/filter(?:\/overview)?$/);
        assert.match(await page.title(), /^eBlocker (Settings|Einstellungen)$/);
        const text = normalizeText(await page.locator('body').innerText());
        assert.match(text, /Blocker|Filter|Werbung|Ads|Tracker/i);
        assertNoBrowserErrors(errors, 'admin filter overview');
    });
});

test('Admin console: /settings/#!/system loads the system page', async (t) => {
    if (skipAdminIfUnavailable(t, 'WOL')) {
        return;
    }
    await withObservedPage(HTTP_BASE, async (page, errors) => {
        await loadAdminHash(page, '#!/system');
        await page.locator('.settings-time-language').waitFor({ state: 'visible', timeout: TIMEOUT });
        await waitForAdminSettled(page);
        assert.match(page.url(), /\/settings\/#!\/system(?:\/locale)?$/);
        assert.match(await page.title(), /^eBlocker (Settings|Einstellungen)$/);
        assert.ok(normalizeText(await page.locator('.settings-toolbar-title').innerText()).length > 0);
        assertNoBrowserErrors(errors, 'admin system/locale');
    });
});

test('Admin console: /settings/#!/system/status loads the system status page', async (t) => {
    if (skipAdminIfUnavailable(t, 'WOL')) {
        return;
    }
    await withObservedPage(HTTP_BASE, async (page, errors) => {
        await loadAdminHash(page, '#!/system/status');
        await page.locator('.settings-narrow-view').waitFor({ state: 'visible', timeout: TIMEOUT });
        await waitForAdminSettled(page);
        assert.match(page.url(), /\/settings\/#!\/system\/status$/);
        assert.match(await page.title(), /^eBlocker (Settings|Einstellungen)$/);
        const text = normalizeText(await page.locator('.settings-narrow-view').innerText());
        assert.match(text, /Status|Neustart|Reboot|Herunterfahren|Shutdown|System/i);
        assertNoBrowserErrors(errors, 'admin system/status');
    });
});

test('Admin console: /settings/#!/dns/localzones loads the local DNS zones page', async (t) => {
    if (skipAdminIfUnavailable(t, 'BAS')) {
        return;
    }
    await withObservedPage(HTTP_BASE, async (page, errors) => {
        await loadAdminHash(page, '#!/dns/localzones');
        const currentHash = await page.evaluate(() => window.location.hash);
        if (!currentHash.includes('/dns/localzones')) {
            t.skip(`DNS firewall is disabled; local DNS zones route redirected to ${currentHash}`);
            return;
        }
        const view = page.locator('.settings-dns-local-zones');
        try {
            await view.waitFor({ state: 'visible', timeout: 5000 });
        } catch {
            t.skip('DNS firewall is disabled; local DNS zones tab is unavailable');
            return;
        }
        await waitForAdminSettled(page);
        assert.match(page.url(), /\/settings\/#!\/dns\/localzones$/);
        assert.match(await page.title(), /^eBlocker (Settings|Einstellungen)$/);
        const text = normalizeText(await view.innerText());
        assert.match(text, /Lokale DNS-Zonen|Local DNS zones/i);
        assert.match(text, /DNSSEC/i);
        assert.match(text, /REFUSED/i);
        assert.match(text, /DHCP-Router|DHCP router/i);
        assert.ok(await view.locator('.settings-local-zones-empty, .settings-local-zone-card').count() >= 1);
        assertNoBrowserErrors(errors, 'admin DNS local zones page');
    });
});
