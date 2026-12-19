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
import { ref, type Ref } from 'vue';
import type { Locale } from '../types';

export type MessageTree = Record<string, unknown>;
export type TranslateParams = Record<string, unknown>;

export interface I18n {
    readonly locale: Ref<Locale>;
    setLanguage(language: unknown): void;
    t(key: string, params?: TranslateParams): string;
    has(key: string): boolean;
}

export function normalizeLocale(language: unknown): Locale {
    if (typeof language === 'string' && language.toLowerCase().indexOf('de') === 0) {
        return 'de';
    }
    return 'en';
}

export function lookup(tree: MessageTree | undefined, key: string): unknown {
    if (!tree) {
        return undefined;
    }
    const parts = key.split('.');
    let current: unknown = tree;
    for (let i = 0; i < parts.length; i++) {
        if (current === null || typeof current !== 'object' || current === undefined) {
            return undefined;
        }
        const record = current as Record<string, unknown>;
        if (!Object.prototype.hasOwnProperty.call(record, parts[i])) {
            return undefined;
        }
        current = record[parts[i]];
    }
    return current;
}

function resolveParam(params: TranslateParams | undefined, name: string): unknown {
    if (!params) {
        return undefined;
    }
    if (Object.prototype.hasOwnProperty.call(params, name)) {
        return params[name];
    }
    const parts = name.split('.');
    let current: unknown = params;
    for (let i = 0; i < parts.length; i++) {
        if (current === null || typeof current !== 'object') {
            return undefined;
        }
        const record = current as Record<string, unknown>;
        if (!Object.prototype.hasOwnProperty.call(record, parts[i])) {
            return undefined;
        }
        current = record[parts[i]];
    }
    return current;
}

function findMatchingBrace(text: string, openIndex: number): number {
    let depth = 0;
    for (let i = openIndex; i < text.length; i++) {
        if (text[i] === '{') {
            depth++;
        } else if (text[i] === '}') {
            depth--;
            if (depth === 0) {
                return i;
            }
        }
    }
    return -1;
}

function parseSelectClauses(body: string): Record<string, string> {
    const clauses: Record<string, string> = {};
    let i = 0;
    while (i < body.length) {
        while (i < body.length && /\s/.test(body[i])) {
            i++;
        }
        if (i >= body.length) {
            break;
        }
        let key = '';
        while (i < body.length && body[i] !== '{' && !/\s/.test(body[i])) {
            key += body[i];
            i++;
        }
        while (i < body.length && /\s/.test(body[i])) {
            i++;
        }
        if (body[i] !== '{') {
            break;
        }
        const end = findMatchingBrace(body, i);
        if (end === -1) {
            break;
        }
        clauses[key] = body.slice(i + 1, end);
        i = end + 1;
    }
    return clauses;
}

export type TranslateLookup = (key: string) => string | undefined;

const SELECT_START = /^\{\s*([A-Za-z0-9_.-]+)\s*,\s*select\s*,/;
const SIMPLE_PLACEHOLDER = /\{\{\s*([A-Za-z0-9_.-]+)\s*\}\}|\{\s*([A-Za-z0-9_.-]+)\s*\}/g;
const TRANSLATE_PLACEHOLDER = /\{\{\s*(?:'([^']+)'|"([^"]+)"|([A-Za-z0-9_.-]+))\s*\|\s*translate\s*\}\}/g;
const CONCAT_TRANSLATE_PLACEHOLDER = /\{\{\s*(['"])([^'"]+)\1\s*\+\s*([A-Za-z0-9_.-]+)\s*\|\s*translate\s*\}\}/g;

function expandSelects(
    text: string,
    params: TranslateParams | undefined,
    lookupTranslate?: TranslateLookup
): string {
    let result = '';
    let index = 0;
    while (index < text.length) {
        const open = text.indexOf('{', index);
        if (open === -1) {
            result += text.slice(index);
            break;
        }
        if (text.startsWith('{{', open)) {
            result += text.slice(index, open + 2);
            index = open + 2;
            continue;
        }
        const match = SELECT_START.exec(text.slice(open));
        if (!match) {
            result += text.slice(index, open + 1);
            index = open + 1;
            continue;
        }
        const close = findMatchingBrace(text, open);
        if (close === -1) {
            result += text.slice(index);
            break;
        }
        const selectorName = match[1];
        const body = text.slice(open + match[0].length, close).trim();
        const clauses = parseSelectClauses(body);
        result += text.slice(index, open);
        const value = resolveParam(params, selectorName);
        const clauseKey = value === undefined || value === null ? 'other' : String(value);
        const chosen = clauses[clauseKey] !== undefined ? clauses[clauseKey] : clauses.other || '';
        result += formatMessage(chosen, params, lookupTranslate);
        index = close + 1;
    }
    return result;
}

export function formatMessage(
    template: string,
    params?: TranslateParams,
    lookupTranslate?: TranslateLookup
): string {
    const expanded = expandSelects(template, params, lookupTranslate);
    const withConcatTranslations = expanded.replace(
        CONCAT_TRANSLATE_PLACEHOLDER,
        (placeholder: string, quote: string, prefix: string, paramName: string) => {
            const value = resolveParam(params, paramName);
            if (value === undefined || value === null) {
                return placeholder;
            }
            const translationKey = prefix + String(value);
            if (lookupTranslate) {
                const translated = lookupTranslate(translationKey);
                if (translated !== undefined) {
                    return translated;
                }
            }
            return translationKey;
        }
    );
    const replaced = withConcatTranslations.replace(
        TRANSLATE_PLACEHOLDER,
        (placeholder: string, singleQuoted: string, doubleQuoted: string, paramName: string) => {
            const literalKey = singleQuoted || doubleQuoted;
            if (literalKey) {
                if (lookupTranslate) {
                    const translated = lookupTranslate(literalKey);
                    if (translated !== undefined) {
                        return translated;
                    }
                }
                return literalKey;
            }
            const value = resolveParam(params, paramName);
            if (value === undefined || value === null) {
                return placeholder;
            }
            if (typeof value === 'string' && lookupTranslate) {
                const translated = lookupTranslate(value);
                if (translated !== undefined) {
                    return translated;
                }
            }
            return String(value);
        }
    );
    return replaced.replace(SIMPLE_PLACEHOLDER, (placeholder: string, doubleName: string, singleName: string) => {
        const name = doubleName || singleName;
        const value = resolveParam(params, name);
        if (value === undefined || value === null) {
            return placeholder;
        }
        return String(value);
    });
}

function lookupMessageString(
    messages: Record<Locale, MessageTree>,
    locale: Locale,
    key: string
): string | undefined {
    let value = lookup(messages[locale], key);
    if (value === undefined) {
        value = lookup(messages.en, key);
    }
    return typeof value === 'string' ? value : undefined;
}

export function translateMessage(
    messages: Record<Locale, MessageTree>,
    locale: Locale,
    key: string,
    params?: TranslateParams
): string {
    const formatKey = (translationKey: string, depth: number): string | undefined => {
        if (depth > 5) {
            return undefined;
        }
        const template = lookupMessageString(messages, locale, translationKey);
        if (template === undefined) {
            return undefined;
        }
        return formatMessage(template, params, (nestedKey) => formatKey(nestedKey, depth + 1));
    };
    const template = lookupMessageString(messages, locale, key);
    if (template === undefined) {
        return key;
    }
    return formatMessage(template, params, (nestedKey) => formatKey(nestedKey, 1));
}

export function createI18n(messages: Record<Locale, MessageTree>, initial: Locale = 'en'): I18n {
    const locale = ref<Locale>(normalizeLocale(initial));
    return {
        locale,
        setLanguage(language: unknown): void {
            locale.value = normalizeLocale(language);
        },
        t(key: string, params?: TranslateParams): string {
            return translateMessage(messages, locale.value, key, params);
        },
        has(key: string): boolean {
            return typeof lookup(messages[locale.value], key) === 'string' ||
                typeof lookup(messages.en, key) === 'string';
        }
    };
}
