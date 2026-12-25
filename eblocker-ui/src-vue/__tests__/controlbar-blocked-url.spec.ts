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
import { describe, expect, it } from 'vitest';
import {
    MAX_DISPLAY_VALUE_LENGTH,
    MASKED_VALUE,
    formatBlockedUrl,
    isSensitiveParamName
} from '../controlbar/utils/blockedUrlFormat';

const SYNTHETIC_JWT = 'eyJhbGciOiJub25lIn0.eyJzdWIiOiJydW0tZGVtbyJ9.c2ln';
const OPAQUE_HEX_FIXTURE = '0123456789abcdef0123456789abcdef0123456789abcdef';

describe('blocked URL formatting', () => {
    it('parses scheme, host, port, decoded path, query params and fragment', () => {
        const parsed = formatBlockedUrl(
            'https://api.github.com:8443/_private/browser/rum%20view?ddsource=browser&q=hello%20world#section%202'
        );
        expect(parsed.scheme).toBe('https');
        expect(parsed.host).toBe('api.github.com');
        expect(parsed.port).toBe('8443');
        expect(parsed.origin).toBe('https://api.github.com:8443');
        expect(parsed.path).toBe('/_private/browser/rum view');
        expect(parsed.fullPath).toBe('/_private/browser/rum view');
        expect(parsed.pathTruncated).toBe(false);
        expect(parsed.query).toEqual([
            { name: 'ddsource', hasValue: true, value: 'browser', fullValue: 'browser', masked: false, truncated: false },
            { name: 'q', hasValue: true, value: 'hello world', fullValue: 'hello world', masked: false, truncated: false }
        ]);
        expect(parsed.fragment).toEqual({
            text: 'section 2',
            fullText: 'section 2',
            truncated: false,
            params: []
        });
    });

    it('decodes percent-encoding per component and keeps invalid sequences readable', () => {
        const parsed = formatBlockedUrl('https://example.com/a%2Fb?ok=%E2%9C%93&bad=%ZZ&broken=%E0%A4%A');
        expect(parsed.path).toBe('/a/b');
        expect(parsed.query.map((param) => [param.name, param.value])).toEqual([
            ['ok', '✓'],
            ['bad', '%ZZ'],
            ['broken', '%E0%A4%A']
        ]);
    });

    it('decodes nested ddforward values and masks nested and top-level tokens', () => {
        const ddforward = '/api/v2/rum?ddsource=browser&dd-api-key=' + SYNTHETIC_JWT;
        const parsed = formatBlockedUrl(
            `https://api.github.com/_private/browser/rum?ddforward=${encodeURIComponent(ddforward)}&dd-api-key=${SYNTHETIC_JWT}`
        );
        expect(parsed.origin).toBe('https://api.github.com');
        expect(parsed.path).toBe('/_private/browser/rum');
        expect(parsed.query).toHaveLength(2);

        const forward = parsed.query[0];
        expect(forward.name).toBe('ddforward');
        expect(forward.masked).toBe(false);
        expect(forward.nested?.path).toBe('/api/v2/rum');
        expect(forward.nested?.query.map((param) => [param.name, param.value, param.masked])).toEqual([
            ['ddsource', 'browser', false],
            ['dd-api-key', MASKED_VALUE, true]
        ]);
        expect(forward.nested?.query[1].fullValue).toBe(MASKED_VALUE);

        const apiKey = parsed.query[1];
        expect(apiKey).toEqual({
            name: 'dd-api-key',
            hasValue: true,
            value: MASKED_VALUE,
            fullValue: MASKED_VALUE,
            masked: true,
            truncated: false
        });
        expect(JSON.stringify(parsed)).not.toContain(SYNTHETIC_JWT);
        expect(parsed.path).not.toContain(MASKED_VALUE);
    });

    it('limits nested decoding to two levels', () => {
        const level3 = '/level3?deep=2';
        const level2 = '/level2?deep=' + encodeURIComponent(level3);
        const level1 = '/level1?next=' + encodeURIComponent(level2);
        const parsed = formatBlockedUrl('https://example.com/?outer=' + encodeURIComponent(level1));

        const outer = parsed.query[0];
        expect(outer.nested?.path).toBe('/level1');
        const next = outer.nested?.query[0];
        expect(next?.nested?.path).toBe('/level2');
        const deep = next?.nested?.query[0];
        expect(deep?.value).toBe('/level3?deep=2');
        expect(deep?.nested).toBeUndefined();
    });

    it('masks all sensitive parameter names and keeps non-sensitive data readable', () => {
        const sensitiveNames = [
            'api-key', 'apikey', 'api_key', 'key', 'token', 'access_token', 'refresh_token', 'id_token',
            'auth', 'authorization', 'session', 'sessionid', 'session_id', 'sid', 'secret', 'password',
            'passwd', 'pwd', 'signature', 'sig', 'jwt', 'bearer', 'code', 'client_secret', 'dd-api-key',
            'API-KEY', 'X-Api-Key', 'ACCESS-TOKEN', 'My-Client_Secret', 'SESSION-ID'
        ];
        sensitiveNames.forEach((name) => {
            expect(isSensitiveParamName(name), name).toBe(true);
            const parsed = formatBlockedUrl(`https://example.com/?${encodeURIComponent(name)}=synthetic-secret-value`);
            expect(parsed.query[0].masked, name).toBe(true);
            expect(parsed.query[0].value, name).toBe(MASKED_VALUE);
            expect(parsed.query[0].fullValue, name).toBe(MASKED_VALUE);
            expect(JSON.stringify(parsed), name).not.toContain('synthetic-secret-value');
        });

        ['ddsource', 'browser', 'page', 'note', 'lang', 'monkey'].forEach((name) => {
            expect(isSensitiveParamName(name), name).toBe(false);
        });

        const readable = formatBlockedUrl(
            'https://example.com/_private/browser/rum?ddsource=browser&page=2&query=hello%20world'
        );
        expect(readable.path).toBe('/_private/browser/rum');
        expect(readable.query.map((param) => [param.name, param.value, param.masked])).toEqual([
            ['ddsource', 'browser', false],
            ['page', '2', false],
            ['query', 'hello world', false]
        ]);
    });

    it('masks JWT-like values and long opaque tokens even for unknown parameter names', () => {
        const opaqueBase64Fixture = 'AbCdEf0123456789+/AbCdEf0123456789+/AbCdEf==';
        const opaqueBase64UrlFixture = 'AbCdEf0123456789_-AbCdEf0123456789_-AbCdEf';
        const parsed = formatBlockedUrl(
            `https://example.com/?mystery=${encodeURIComponent(SYNTHETIC_JWT)}&opaque=${OPAQUE_HEX_FIXTURE}`
            + `&b64=${encodeURIComponent(opaqueBase64Fixture)}&b64url=${opaqueBase64UrlFixture}&short=0123456789abcdef01234567`
        );
        expect(parsed.query[0]).toMatchObject({ name: 'mystery', value: MASKED_VALUE, masked: true });
        expect(parsed.query[1]).toMatchObject({ name: 'opaque', value: MASKED_VALUE, masked: true });
        expect(parsed.query[2]).toMatchObject({ name: 'b64', value: MASKED_VALUE, masked: true });
        expect(parsed.query[3]).toMatchObject({ name: 'b64url', value: MASKED_VALUE, masked: true });
        expect(parsed.query[4]).toMatchObject({
            name: 'short',
            value: '0123456789abcdef01234567',
            masked: false
        });
        for (const token of [SYNTHETIC_JWT, OPAQUE_HEX_FIXTURE, opaqueBase64Fixture, opaqueBase64UrlFixture]) {
            expect(JSON.stringify(parsed)).not.toContain(token);
        }
    });

    it('truncates very long non-sensitive values for display and keeps the full masked value for the title', () => {
        const longText = 'Lorem ipsum dolor sit amet, consectetur adipiscing elit. '.repeat(4).trim();
        const parsed = formatBlockedUrl(`https://example.com/?note=${encodeURIComponent(longText)}`);
        const param = parsed.query[0];
        expect(param.masked).toBe(false);
        expect(param.truncated).toBe(true);
        expect(param.value.endsWith('…')).toBe(true);
        expect(param.value.length).toBeLessThanOrEqual(MAX_DISPLAY_VALUE_LENGTH);
        expect(param.fullValue).toBe(longText);
        expect(param.fullValue.length).toBeGreaterThan(MAX_DISPLAY_VALUE_LENGTH);
    });

    it('masks tokens in path segments and masks credentials in the origin', () => {
        const pathParsed = formatBlockedUrl(`https://example.com/rum/${OPAQUE_HEX_FIXTURE}/pixel.gif?ok=1`);
        expect(pathParsed.path).toBe('/rum/••••/pixel.gif');
        expect(JSON.stringify(pathParsed)).not.toContain(OPAQUE_HEX_FIXTURE);

        const withCredentials = formatBlockedUrl(`https://user:pass@example.com/private?token=${SYNTHETIC_JWT}`);
        expect(withCredentials.origin).toBe('https://••••@example.com');
        expect(withCredentials.host).toBe('example.com');
        expect(JSON.stringify(withCredentials)).not.toContain('user');
        expect(JSON.stringify(withCredentials)).not.toContain('pass@');
        expect(JSON.stringify(withCredentials)).not.toContain(SYNTHETIC_JWT);
    });

    it('handles fragments separately, including parameter-like fragments and tokens', () => {
        const paramsFragment = formatBlockedUrl(
            'https://example.com/path?x=1#access_token=secret123&state=visible%20state'
        );
        expect(paramsFragment.fragment?.params.map((param) => [param.name, param.value, param.masked])).toEqual([
            ['access_token', MASKED_VALUE, true],
            ['state', 'visible state', false]
        ]);
        expect(JSON.stringify(paramsFragment)).not.toContain('secret123');

        const routeFragment = formatBlockedUrl('https://example.com/path#/settings?token=abc&tab=profile');
        expect(routeFragment.fragment?.text).toBe('/settings');
        expect(routeFragment.fragment?.params.map((param) => [param.name, param.value, param.masked])).toEqual([
            ['token', MASKED_VALUE, true],
            ['tab', 'profile', false]
        ]);

        const jwtFragment = formatBlockedUrl(`https://example.com/path#${SYNTHETIC_JWT}`);
        expect(jwtFragment.fragment?.text).toBe(MASKED_VALUE);
        expect(JSON.stringify(jwtFragment)).not.toContain(SYNTHETIC_JWT);

        const longFragmentText = 'section-' + 'a'.repeat(160);
        const longFragment = formatBlockedUrl('https://example.com/path#' + longFragmentText);
        expect(longFragment.fragment?.truncated).toBe(true);
        expect(longFragment.fragment?.text.endsWith('…')).toBe(true);
        expect(longFragment.fragment?.fullText).toBe(longFragmentText);
    });

    it('falls back gracefully for relative, schema-less, broken and empty entries', () => {
        const relative = formatBlockedUrl('/relative/path?token=secret&q=hello%20world#frag');
        expect(relative.origin).toBe('');
        expect(relative.path).toBe('/relative/path');
        expect(relative.query.map((param) => [param.name, param.value, param.masked])).toEqual([
            ['token', MASKED_VALUE, true],
            ['q', 'hello world', false]
        ]);
        expect(relative.fragment?.text).toBe('frag');

        const schemaLess = formatBlockedUrl('tracker.example.net:8443/pixel.gif?id=7');
        expect(schemaLess.origin).toBe('tracker.example.net:8443');
        expect(schemaLess.host).toBe('tracker.example.net');
        expect(schemaLess.port).toBe('8443');
        expect(schemaLess.path).toBe('/pixel.gif');

        const protocolRelative = formatBlockedUrl('//cdn.example.org/beacon?x=1');
        expect(protocolRelative.origin).toBe('//cdn.example.org');
        expect(protocolRelative.path).toBe('/beacon');

        const broken = formatBlockedUrl('http://[bad/path?token=secret');
        expect(broken.query[0].masked).toBe(true);
        expect(JSON.stringify(broken)).not.toContain('secret');

        const invalidPercent = formatBlockedUrl('/bad%ZZ?q=%ZZ');
        expect(invalidPercent.path).toBe('/bad%ZZ');
        expect(invalidPercent.query[0].value).toBe('%ZZ');

        const raw = formatBlockedUrl('not a url?password=hunter2');
        expect(raw.path).toBe('not a url');
        expect(raw.query[0]).toMatchObject({ name: 'password', masked: true, value: MASKED_VALUE });

        expect(formatBlockedUrl('   ')).toEqual({
            scheme: '',
            host: '',
            port: '',
            origin: '',
            path: '',
            fullPath: '',
            pathTruncated: false,
            query: []
        });
    });
});
