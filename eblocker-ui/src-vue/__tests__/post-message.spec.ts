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
import { describe, expect, it, vi } from 'vitest';
import {
    getOrigin,
    getParentMessageTargetOrigin,
    postOverlayClose,
    shouldAcceptControlbarMessage
} from '../shared/utils/post-message';

function makeDocument(referrer?: string) {
    return {
        referrer,
        createElement: (tagName: string) => document.createElement(tagName) as unknown as {
            href?: string;
            protocol?: string;
            origin?: string;
            host?: string;
        }
    };
}

describe('postMessage helpers', () => {
    it('extracts origins from location-like objects', () => {
        expect(getOrigin({ origin: 'https://eblocker.box' })).toBe('https://eblocker.box');
        expect(getOrigin({ origin: 'null', protocol: 'http:', host: '192.168.3.1:3000' }))
            .toBe('http://192.168.3.1:3000');
        expect(getOrigin({})).toBeNull();
        expect(getOrigin(null)).toBeNull();
    });

    it('uses the current origin when there is no parent window', () => {
        expect(getParentMessageTargetOrigin(null)).toBe('*');
        const win = { location: { origin: 'https://eblocker.box' }, parent: undefined };
        expect(getParentMessageTargetOrigin(win)).toBe('https://eblocker.box');
        const selfWindow = { location: { origin: 'https://eblocker.box' } };
        (selfWindow as { parent?: unknown }).parent = selfWindow;
        expect(getParentMessageTargetOrigin(selfWindow)).toBe('https://eblocker.box');
    });

    it('uses the parent origin when accessible', () => {
        const win = {
            location: { origin: 'https://eblocker.box' },
            parent: { location: { origin: 'https://parent.example' } }
        };
        expect(getParentMessageTargetOrigin(win)).toBe('https://parent.example');
    });

    it('falls back to the document referrer for cross-origin parents', () => {
        const throwingParent = {};
        Object.defineProperty(throwingParent, 'location', {
            get() {
                throw new Error('cross-origin');
            }
        });
        const win = {
            location: { origin: 'https://eblocker.box' },
            parent: throwingParent,
            document: makeDocument('https://embed.example/page?x=1')
        };
        expect(getParentMessageTargetOrigin(win)).toBe('https://embed.example');
    });

    it('falls back to wildcard when referrer is stripped or opaque', () => {
        const throwingParent = {};
        Object.defineProperty(throwingParent, 'location', {
            get() {
                throw new Error('cross-origin');
            }
        });
        const base = { location: { origin: 'https://eblocker.box' }, parent: throwingParent };
        expect(getParentMessageTargetOrigin({ ...base, document: makeDocument('') })).toBe('*');
        expect(getParentMessageTargetOrigin({ ...base, document: makeDocument('about:blank') })).toBe('*');
        expect(getParentMessageTargetOrigin({ ...base, document: makeDocument('data:text/html,test') })).toBe('*');
        expect(getParentMessageTargetOrigin({ ...base, document: makeDocument('null') })).toBe('*');
    });

    it('validates close-eblocker-overlay messages in setup', () => {
        const source = { id: 'child' };
        const iframe = { contentWindow: source };
        const win = { location: { origin: 'https://eblocker.box' } };
        const valid = {
            origin: 'https://eblocker.box',
            source,
            data: { type: 'close-eblocker-overlay' }
        };
        expect(shouldAcceptControlbarMessage(valid, iframe, win)).toBe(true);
        expect(shouldAcceptControlbarMessage({
            ...valid,
            data: { type: 'close-eblocker-overlay-right' }
        }, iframe, win)).toBe(true);
        expect(shouldAcceptControlbarMessage({ ...valid, origin: 'https://evil.example' }, iframe, win))
            .toBe(false);
        expect(shouldAcceptControlbarMessage({ ...valid, source: {} }, iframe, win)).toBe(false);
        expect(shouldAcceptControlbarMessage({ ...valid, data: { type: 'other' } }, iframe, win))
            .toBe(false);
        expect(shouldAcceptControlbarMessage({ ...valid, data: 'close-eblocker-overlay' }, iframe, win))
            .toBe(false);
        expect(shouldAcceptControlbarMessage(valid, null, win)).toBe(false);
        expect(shouldAcceptControlbarMessage(null, iframe, win)).toBe(false);
        expect(shouldAcceptControlbarMessage(valid, iframe, { location: {} })).toBe(false);
    });

    it('posts overlay close commands with the hardened target origin', () => {
        const postMessage = vi.fn();
        const win = {
            location: { origin: 'https://eblocker.box' },
            parent: {
                location: { origin: 'https://parent.example' },
                postMessage
            }
        };
        postOverlayClose(win as never);
        expect(postMessage).toHaveBeenCalledWith({ type: 'close-eblocker-overlay' }, 'https://parent.example');
        postOverlayClose(win as never, 'right');
        expect(postMessage).toHaveBeenLastCalledWith(
            { type: 'close-eblocker-overlay-right' },
            'https://parent.example'
        );
        postOverlayClose(win as never, 'left');
        expect(postMessage).toHaveBeenLastCalledWith(
            { type: 'close-eblocker-overlay-left' },
            'https://parent.example'
        );
    });
});
