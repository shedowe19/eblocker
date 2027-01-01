import { describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';

function lookup(tree: unknown, key: string): unknown {
    let current: unknown = tree;
    for (const part of key.split('.')) {
        if (current === null || typeof current !== 'object') {
            return undefined;
        }
        current = (current as Record<string, unknown>)[part];
    }
    return current;
}

describe('Statistics backend labelKey locale coverage', () => {
    it('provides every labelKey emitted by StatisticsHubService/DTOs in English and German', () => {
        const candidates = [
            resolve(process.cwd(), '../eblocker-icapserver/src/main/java/org/eblocker/server/common/statistics'),
            resolve(process.cwd(), 'eblocker-icapserver/src/main/java/org/eblocker/server/common/statistics')
        ];
        const dir = candidates.find((candidate) => existsSync(candidate));
        expect(dir, 'statistics backend source directory must exist').toBeDefined();
        const keys = new Set<string>();
        readdirSync(dir!)
            .filter((file) => file.endsWith('.java'))
            .forEach((file) => {
                const source = readFileSync(join(dir!, file), 'utf8');
                for (const match of source.matchAll(/ADMINCONSOLE\.DEVELOPER\.STATISTICS\.[A-Z0-9_.]+/g)) {
                    keys.add(match[0].replace(/\.+$/, ''));
                }
            });
        expect(keys.size).toBeGreaterThanOrEqual(21);
        expect(keys.has('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES.QUERIES')).toBe(true);

        for (const key of Array.from(keys).sort()) {
            const en = lookup(enSettings, key);
            const de = lookup(deSettings, key);
            expect(typeof en, 'EN ' + key).toBe('string');
            expect(typeof de, 'DE ' + key).toBe('string');
            expect(String(en).trim().length, 'EN ' + key).toBeGreaterThan(0);
            expect(String(de).trim().length, 'DE ' + key).toBeGreaterThan(0);
        }
    });
});
