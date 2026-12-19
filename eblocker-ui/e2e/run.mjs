#!/usr/bin/env node
/*
 * Launcher for the Playwright browser smoke / E2E suite.
 *
 * The syntax check and test runner live in smoke.test.mjs; this wrapper parses
 * the small CLI surface, resolves the browser and HTTP(S) targets, and can
 * re-exec itself inside a Docker container's network namespace so requests to
 * 127.0.0.1:3000 are treated as trusted loopback requests by the eBlocker
 * backend (required for X-Forwarded-For device attribution).
 */
import { spawnSync } from 'node:child_process';
import { accessSync, constants, existsSync } from 'node:fs';
import { delimiter, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptPath = fileURLToPath(import.meta.url);
const testFile = fileURLToPath(new URL('./smoke.test.mjs', import.meta.url));

const USAGE = `Usage: npm run test:e2e [-- options]

Options:
  --base-url <url>           HTTP base URL (env E2E_BASE_URL, default http://localhost:13000;
                             inside a test-device netns default http://127.0.0.1:3000)
  --https-url <url>          HTTPS base URL (env E2E_HTTPS_URL, default https://eblocker.box:13443;
                             inside a test-device netns default https://eblocker.box:3443)
  --chromium <path>          Chromium/Chrome executable (env E2E_CHROMIUM_EXECUTABLE;
                             auto-detected from PATH otherwise)
  --xff-device-ip <ip>       X-Forwarded-For value for the test device (env E2E_XFF_DEVICE_IP;
                             default 172.17.0.50 when running via --netns-container)
  --netns-container <name>   Re-exec inside this Docker container's network namespace
                             (env E2E_NETNS_CONTAINER). Requires docker and nsenter.
  --expected-tv <number>     Assert the issued JWT tv claim equals this value
                             (env E2E_EXPECTED_TV; test-device script uses 2)
  --device-name <name>       Expected device name (env E2E_DEVICE_NAME, default "Test Device")
  -h, --help                 Show this help

Examples:
  npm run test:e2e
  npm run test:e2e:test-device
  E2E_BASE_URL=http://eblocker.local:3000 npm run test:e2e
`;

function parseArgs(argv) {
    const result = {};
    const known = new Set([
        'base-url',
        'https-url',
        'chromium',
        'chromium-executable',
        'xff-device-ip',
        'netns-container',
        'expected-tv',
        'device-name'
    ]);
    for (let i = 0; i < argv.length; i++) {
        const arg = argv[i];
        if (arg === '-h' || arg === '--help') {
            result.help = true;
            continue;
        }
        if (!arg.startsWith('--')) {
            throw new Error(`Unexpected argument: ${arg}`);
        }
        const equals = arg.indexOf('=');
        const key = equals === -1 ? arg.slice(2) : arg.slice(2, equals);
        if (!known.has(key)) {
            throw new Error(`Unknown option: --${key}`);
        }
        let value;
        if (equals !== -1) {
            value = arg.slice(equals + 1);
        } else {
            value = argv[i + 1];
            if (value === undefined || value.startsWith('--')) {
                throw new Error(`Option --${key} requires a value`);
            }
            i++;
        }
        result[key] = value;
    }
    return result;
}

function isExecutable(path) {
    try {
        accessSync(path, constants.X_OK);
        return true;
    } catch {
        return false;
    }
}

export function resolveChromium(explicitPath) {
    if (explicitPath) {
        if (!existsSync(explicitPath) || !isExecutable(explicitPath)) {
            throw new Error(`Chromium executable is not executable or does not exist: ${explicitPath}`);
        }
        return explicitPath;
    }
    const names = ['chromium', 'chromium-browser', 'google-chrome', 'google-chrome-stable'];
    const candidates = [];
    for (const directory of (process.env.PATH || '').split(delimiter)) {
        if (!directory) {
            continue;
        }
        for (const name of names) {
            candidates.push(join(directory, name));
        }
    }
    candidates.push('/root/.local/bin/chrome-no-sandbox');
    for (const candidate of candidates) {
        if (existsSync(candidate) && isExecutable(candidate)) {
            return candidate;
        }
    }
    throw new Error('No Chromium/Chrome executable found. Set E2E_CHROMIUM_EXECUTABLE or --chromium.');
}

function trimTrailingSlash(value) {
    return String(value || '').replace(/\/+$/, '');
}

function resolveHostResolverRules(httpsUrl, explicitRules) {
    if (explicitRules) {
        return explicitRules;
    }
    let hostname;
    try {
        hostname = new URL(httpsUrl).hostname;
    } catch {
        throw new Error(`Invalid HTTPS URL: ${httpsUrl}`);
    }
    if (hostname === 'eblocker.box') {
        const connectIp = process.env.E2E_HTTPS_CONNECT_IP || '127.0.0.1';
        return `MAP eblocker.box ${connectIp}`;
    }
    return '';
}

function main() {
    let args;
    try {
        args = parseArgs(process.argv.slice(2));
    } catch (error) {
        console.error(`[e2e] ${error.message}\n`);
        console.error(USAGE);
        process.exit(1);
    }
    if (args.help) {
        console.log(USAGE);
        return;
    }

    const insideNetns = process.env.E2E_IN_NETNS === '1';
    const container = args['netns-container'] || process.env.E2E_NETNS_CONTAINER || '';
    const explicitBaseUrl = args['base-url'] || process.env.E2E_BASE_URL || '';
    const explicitHttpsUrl = args['https-url'] || process.env.E2E_HTTPS_URL || '';
    const explicitXff = args['xff-device-ip'] || process.env.E2E_XFF_DEVICE_IP || '';
    const explicitChromium = args['chromium'] || args['chromium-executable'] || process.env.E2E_CHROMIUM_EXECUTABLE || '';
    const explicitExpectedTv = args['expected-tv'] || process.env.E2E_EXPECTED_TV || '';
    const deviceName = args['device-name'] || process.env.E2E_DEVICE_NAME || 'Test Device';

    if (container && !insideNetns) {
        const inspect = spawnSync('docker', ['inspect', '-f', '{{.State.Pid}}', container], { encoding: 'utf8' });
        if (inspect.status !== 0) {
            console.error(`[e2e] Cannot inspect Docker container "${container}": ${(inspect.stderr || '').trim()}`);
            process.exit(1);
        }
        const pid = inspect.stdout.trim();
        if (!pid || pid === '0') {
            console.error(`[e2e] Docker container "${container}" is not running (pid=${pid || 'unknown'})`);
            process.exit(1);
        }
        const childEnv = {
            ...process.env,
            E2E_IN_NETNS: '1',
            E2E_NETNS_CONTAINER: container,
            E2E_BASE_URL: explicitBaseUrl || 'http://127.0.0.1:3000',
            E2E_HTTPS_URL: explicitHttpsUrl || 'https://eblocker.box:3443',
            E2E_XFF_DEVICE_IP: explicitXff || '172.17.0.50',
            E2E_DEVICE_NAME: deviceName
        };
        if (explicitChromium) {
            childEnv.E2E_CHROMIUM_EXECUTABLE = explicitChromium;
        }
        if (explicitExpectedTv !== '') {
            childEnv.E2E_EXPECTED_TV = String(explicitExpectedTv);
        }
        const result = spawnSync(
            'nsenter',
            ['-t', pid, '-n', process.execPath, scriptPath, ...process.argv.slice(2)],
            { env: childEnv, stdio: 'inherit' }
        );
        if (result.error) {
            console.error(`[e2e] Failed to enter network namespace of "${container}": ${result.error.message}`);
            process.exit(1);
        }
        process.exit(result.status === null ? 1 : result.status);
    }

    const containerDefaults = Boolean(container);
    const baseUrl = trimTrailingSlash(
        explicitBaseUrl || (containerDefaults ? 'http://127.0.0.1:3000' : 'http://localhost:13000')
    );
    const httpsUrl = trimTrailingSlash(
        explicitHttpsUrl || (containerDefaults ? 'https://eblocker.box:3443' : 'https://eblocker.box:13443')
    );
    const xff = explicitXff || (containerDefaults ? '172.17.0.50' : '');
    const expectedTv = explicitExpectedTv === '' ? '' : String(explicitExpectedTv);
    if (expectedTv !== '' && !/^\d+$/.test(expectedTv)) {
        console.error(`[e2e] --expected-tv / E2E_EXPECTED_TV must be a non-negative integer, got: ${expectedTv}`);
        process.exit(1);
    }

    let chromiumPath;
    let resolverRules;
    try {
        chromiumPath = resolveChromium(explicitChromium);
        resolverRules = resolveHostResolverRules(httpsUrl, process.env.E2E_HOST_RESOLVER_RULES || '');
    } catch (error) {
        console.error(`[e2e] ${error.message}`);
        process.exit(1);
    }

    const testEnv = {
        ...process.env,
        E2E_BASE_URL: baseUrl,
        E2E_HTTPS_URL: httpsUrl,
        E2E_XFF_DEVICE_IP: xff,
        E2E_CHROMIUM_EXECUTABLE: chromiumPath,
        E2E_EXPECTED_TV: expectedTv,
        E2E_DEVICE_NAME: deviceName,
        E2E_HOST_RESOLVER_RULES: resolverRules,
        E2E_NETNS_CONTAINER: container,
        E2E_IN_NETNS: insideNetns ? '1' : ''
    };

    console.log(`[e2e] HTTP base: ${baseUrl}`);
    console.log(`[e2e] HTTPS base: ${httpsUrl}`);
    console.log(`[e2e] X-Forwarded-For: ${xff || '(none)'}`);
    console.log(`[e2e] Chromium: ${chromiumPath}`);
    if (resolverRules) {
        console.log(`[e2e] Chromium host resolver: ${resolverRules}`);
    }
    if (container) {
        console.log(`[e2e] Network namespace: container ${container}${insideNetns ? ' (entered)' : ''}`);
    }
    if (expectedTv !== '') {
        console.log(`[e2e] Expected JWT tv: ${expectedTv}`);
    }
    console.log(`[e2e] Expected device name: ${deviceName}`);

    const result = spawnSync(
        process.execPath,
        ['--test', '--test-reporter=spec', testFile],
        { env: testEnv, stdio: 'inherit' }
    );
    if (result.error) {
        console.error(`[e2e] Failed to start Node test runner: ${result.error.message}`);
        process.exit(1);
    }
    process.exit(result.status === null ? 1 : result.status);
}

main();
