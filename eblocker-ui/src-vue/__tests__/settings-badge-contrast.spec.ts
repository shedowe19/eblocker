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
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

function read(relativePath: string): string {
    return readFileSync(new URL(relativePath, import.meta.url), 'utf8');
}

const baseCss = read('../shared/styles/base.css');
const settingsCss = read('../settings/styles/settings.css');

type Theme = 'light' | 'dark';

interface Rgba {
    r: number;
    g: number;
    b: number;
    a: number;
}

function extractBlock(css: string, selector: string): string {
    const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const match = css.match(new RegExp(`(?:^|\\})\\s*${escaped}\\s*\\{([^}]*)\\}`, 'm'));
    if (!match) {
        throw new Error(`CSS block not found: ${selector}`);
    }
    return match[1];
}

function parseDeclarations(block: string): Record<string, string> {
    const declarations: Record<string, string> = {};
    const withoutComments = block.replace(/\/\*[\s\S]*?\*\//g, '');
    for (const part of withoutComments.split(';')) {
        const colon = part.indexOf(':');
        if (colon < 0) {
            continue;
        }
        const property = part.slice(0, colon).trim();
        const value = part.slice(colon + 1).trim();
        if (property && value) {
            declarations[property] = value;
        }
    }
    return declarations;
}

function tokensFor(theme: Theme): Record<string, string> {
    const baseLight = parseDeclarations(extractBlock(baseCss, ':root'));
    const baseTheme = theme === 'dark'
        ? parseDeclarations(extractBlock(baseCss, ':root[data-theme="dark"]'))
        : {};
    const settingsRoot = parseDeclarations(extractBlock(settingsCss, ':root'));
    return { ...baseLight, ...baseTheme, ...settingsRoot };
}

function resolveValue(value: string, tokens: Record<string, string>, depth = 0): string {
    const trimmed = value.trim();
    if (depth > 10) {
        throw new Error(`Cyclic CSS variable in: ${value}`);
    }
    if (!trimmed.startsWith('var(') || !trimmed.endsWith(')')) {
        return trimmed;
    }
    const inner = trimmed.slice(4, -1);
    let parentheses = 0;
    let comma = -1;
    for (let index = 0; index < inner.length; index++) {
        const character = inner[index];
        if (character === '(') {
            parentheses++;
        } else if (character === ')') {
            parentheses--;
        } else if (character === ',' && parentheses === 0) {
            comma = index;
            break;
        }
    }
    const name = (comma < 0 ? inner : inner.slice(0, comma)).trim();
    const fallback = comma < 0 ? undefined : inner.slice(comma + 1).trim();
    const replacement = tokens[name] ?? fallback;
    if (replacement === undefined) {
        throw new Error(`Unresolved CSS variable: ${name}`);
    }
    return resolveValue(replacement, tokens, depth + 1);
}

function parseColor(value: string): Rgba {
    const trimmed = value.trim();
    if (trimmed.startsWith('#')) {
        const hex = trimmed.slice(1);
        const expand = (part: string) => part.length === 1 ? part + part : part;
        if (hex.length === 3 || hex.length === 4) {
            const channels = [...hex].map((part) => parseInt(expand(part), 16));
            return {
                r: channels[0],
                g: channels[1],
                b: channels[2],
                a: hex.length === 4 ? channels[3] / 255 : 1
            };
        }
        if (hex.length === 6 || hex.length === 8) {
            return {
                r: parseInt(hex.slice(0, 2), 16),
                g: parseInt(hex.slice(2, 4), 16),
                b: parseInt(hex.slice(4, 6), 16),
                a: hex.length === 8 ? parseInt(hex.slice(6, 8), 16) / 255 : 1
            };
        }
        throw new Error(`Unsupported hex color: ${value}`);
    }
    const match = trimmed.match(/^rgba?\(\s*([0-9.]+)\s*,\s*([0-9.]+)\s*,\s*([0-9.]+)(?:\s*,\s*([0-9.]+))?\s*\)$/i);
    if (!match) {
        throw new Error(`Unsupported CSS color: ${value}`);
    }
    return {
        r: Number(match[1]),
        g: Number(match[2]),
        b: Number(match[3]),
        a: match[4] === undefined ? 1 : Number(match[4])
    };
}

function composite(foreground: Rgba, background: Rgba): Rgba {
    return {
        r: Math.round(foreground.r * foreground.a + background.r * (1 - foreground.a)),
        g: Math.round(foreground.g * foreground.a + background.g * (1 - foreground.a)),
        b: Math.round(foreground.b * foreground.a + background.b * (1 - foreground.a)),
        a: 1
    };
}

function channelLuminance(value: number): number {
    const srgb = value / 255;
    return srgb <= 0.03928 ? srgb / 12.92 : Math.pow((srgb + 0.055) / 1.055, 2.4);
}

function relativeLuminance(color: Rgba): number {
    return 0.2126 * channelLuminance(color.r)
        + 0.7152 * channelLuminance(color.g)
        + 0.0722 * channelLuminance(color.b);
}

function contrastRatio(foreground: Rgba, background: Rgba): number {
    const first = relativeLuminance(foreground);
    const second = relativeLuminance(background);
    return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
}

function resolvedBackground(declarations: Record<string, string>, tokens: Record<string, string>): Rgba {
    const value = declarations['background-color'] ?? declarations['background'];
    if (value === undefined) {
        throw new Error('CSS rule has no background');
    }
    return parseColor(resolveValue(value, tokens));
}

function resolvedForeground(declarations: Record<string, string>, tokens: Record<string, string>): Rgba {
    const value = declarations['color'];
    if (value === undefined) {
        throw new Error('CSS rule has no color');
    }
    return parseColor(resolveValue(value, tokens));
}

function measureToolbarBadge(theme: Theme): { contrast: number; text: Rgba; background: Rgba } {
    const tokens = tokensFor(theme);
    const toolbar = parseDeclarations(extractBlock(settingsCss, '.settings-toolbar'));
    const toolbarBackground = resolvedBackground(toolbar, tokens);
    const badge = parseDeclarations(extractBlock(settingsCss, '.toolbar-edition-badge'));
    const background = composite(resolvedBackground(badge, tokens), toolbarBackground);
    const text = composite(resolvedForeground(badge, tokens), background);
    return { contrast: contrastRatio(text, background), text, background };
}

function measurePageBadge(theme: Theme): { contrast: number; text: Rgba; background: Rgba } {
    const tokens = tokensFor(theme);
    const badge = parseDeclarations(extractBlock(settingsCss, '.settings-edition-badge'));
    const background = resolvedBackground(badge, tokens);
    const text = composite(resolvedForeground(badge, tokens), background);
    return { contrast: contrastRatio(text, background), text, background };
}

describe('Settings edition badge contrast', () => {
    it.each<Theme>(['light', 'dark'])('keeps the toolbar edition badge at WCAG AA contrast in the %s theme', (theme) => {
        const measurement = measureToolbarBadge(theme);
        expect(
            measurement.contrast,
            `toolbar edition badge contrast in ${theme} theme: ${measurement.contrast.toFixed(2)}:1`
        ).toBeGreaterThanOrEqual(4.5);
    });

    it.each<Theme>(['light', 'dark'])('keeps the About/Legal page edition badge at WCAG AA contrast in the %s theme', (theme) => {
        const measurement = measurePageBadge(theme);
        expect(
            measurement.contrast,
            `page edition badge contrast in ${theme} theme: ${measurement.contrast.toFixed(2)}:1`
        ).toBeGreaterThanOrEqual(4.5);
    });
});
