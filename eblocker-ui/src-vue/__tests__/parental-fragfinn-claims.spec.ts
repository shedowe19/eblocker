import { describe, expect, it } from 'vitest';
import { readdirSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import enDashboard from '../../src/locale/lang-dashboard-en.json';
import deDashboard from '../../src/locale/lang-dashboard-de.json';
import { helpTopicSearchText, helpTopics } from '../settings/helpTopics';

const SEARCH_HELPERS = [
    'cse.google.com',
    'googleapis.com',
    'www.googleapis.com',
    'www.google.com',
    'duckduckgo.com'
];

const REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const RELEASE_NOTES_ARTICLE_ID = 360008585473;

const OUTDATED_FRAGFINN_CLAIMS: Array<{ label: string; pattern: RegExp }> = [
    { label: 'handverlesen', pattern: /handverlesen/i },
    { label: 'hand-picked', pattern: /hand-picked/i },
    { label: '12.000/12,000 pages', pattern: /12[.,]000/ },
    { label: 'umfangreiche Schutzliste', pattern: /umfangreiche Schutzliste/i },
    { label: 'extended protection list', pattern: /extended protection list/i },
    { label: 'selected by fragFINN', pattern: /von fragFINN ausgewählten|selected by fragFINN/i },
    { label: 'determined by fragFINN', pattern: /als kindgerecht eingestuft|determined by fragFINN/i }
];

interface LegacyHelpArticle {
    lang: 'de' | 'en-us';
    file: string;
    id?: number;
    title: string;
    body: string;
}

function loadLegacyJsonArticles(): LegacyHelpArticle[] {
    const result: LegacyHelpArticle[] = [];
    for (const lang of ['de', 'en-us'] as const) {
        const dir = path.join(REPO_ROOT, 'subprojects/help/json', lang);
        for (const file of readdirSync(dir).filter((name) => /^articles-\d+\.json$/.test(name))) {
            const parsed = JSON.parse(readFileSync(path.join(dir, file), 'utf8')) as {
                articles?: Array<{ id?: number; title?: unknown; body?: unknown }>;
            };
            for (const article of parsed.articles || []) {
                result.push({
                    lang,
                    file,
                    id: article.id,
                    title: String(article.title || ''),
                    body: String(article.body || '')
                });
            }
        }
    }
    return result;
}

function assertNoOutdatedClaims(source: string, context: string): void {
    for (const { label, pattern } of OUTDATED_FRAGFINN_CLAIMS) {
        expect(pattern.test(source), `${context}: outdated claim "${label}"`).toBe(false);
    }
}

describe('fragFINN profile claims', () => {
    const deProfile = deSettings.ADMINCONSOLE.PARENTAL_CONTROL.DEFAULT_PROFILE;
    const enProfile = enSettings.ADMINCONSOLE.PARENTAL_CONTROL.DEFAULT_PROFILE;

    it('describes the shipped whitelist as search helpers in German and English', () => {
        expect(deProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_NAME).toContain('Suchhilfen');
        expect(enProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_NAME.toLowerCase()).toContain('search helpers');
        expect(deProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).toContain('Suchhilfen');
        expect(enProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION.toLowerCase()).toContain('search helper');
        for (const helper of SEARCH_HELPERS) {
            expect(deProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).toContain(helper);
            expect(enProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).toContain(helper);
        }
        expect(deProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).not.toContain('12.000');
        expect(enProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).not.toContain('12,000');
        expect(deProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).not.toContain('als kindgerecht eingestuft');
        expect(enProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).not.toContain('determined by fragFINN');
        expect(deProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION).toContain('gesperrt');
        expect(enProfile.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION.toLowerCase()).toContain('blocked');
    });

    it('keeps dashboard profile labels consistent', () => {
        expect(deDashboard.PARENTAL_CONTROL_FRAG_FINN_PROFILE_NAME).toContain('Suchhilfen');
        expect(enDashboard.PARENTAL_CONTROL_FRAG_FINN_PROFILE_NAME.toLowerCase()).toContain('search helpers');
    });

    it('explains scope and limits in the in-app help topic', () => {
        const topic = helpTopics.find((item) => item.id === 'parental');
        expect(topic).toBeDefined();
        for (const language of ['de', 'en'] as const) {
            const text = helpTopicSearchText(topic!, language);
            expect(text).toContain('fragfinn');
            expect(text).toContain(language === 'de' ? 'suchhilfen' : 'search helper');
            for (const helper of SEARCH_HELPERS) {
                expect(text).toContain(helper);
            }
            expect(text).not.toContain('12.000');
            expect(text).not.toContain('12,000');
        }
    });

    it('keeps legacy help JSON free of outdated curated-list claims', () => {
        const articles = loadLegacyJsonArticles();
        const fragFinnArticles = articles.filter((article) => /fragfinn/i.test(article.title + ' ' + article.body));
        expect(fragFinnArticles.length).toBeGreaterThan(0);
        for (const article of fragFinnArticles) {
            assertNoOutdatedClaims(article.title + ' ' + article.body, `${article.lang}/${article.file} article ${article.id}`);
        }
        for (const lang of ['de', 'en-us'] as const) {
            const releaseNotes = articles.find((article) => article.id === RELEASE_NOTES_ARTICLE_ID && article.lang === lang);
            expect(releaseNotes, `release notes ${lang}`).toBeDefined();
            const body = releaseNotes!.body;
            expect(body.toLowerCase()).toMatch(lang === 'de' ? /suchhilfen/ : /search helper/);
            for (const helper of SEARCH_HELPERS) {
                expect(body).toContain(helper);
            }
        }
    });

    it('keeps legacy help HTML free of outdated curated-list claims', () => {
        let fragFinnDocs = 0;
        for (const lang of ['de', 'en-us'] as const) {
            const dir = path.join(REPO_ROOT, 'subprojects/help/docs', lang);
            for (const file of readdirSync(dir).filter((name) => name.endsWith('.html'))) {
                const html = readFileSync(path.join(dir, file), 'utf8');
                if (!/fragfinn/i.test(html)) {
                    continue;
                }
                fragFinnDocs++;
                assertNoOutdatedClaims(html, `${lang}/${file}`);
            }
        }
        expect(fragFinnDocs).toBeGreaterThanOrEqual(4);
        for (const lang of ['de', 'en-us'] as const) {
            const file = '360008585473.html';
            const html = readFileSync(path.join(REPO_ROOT, 'subprojects/help/docs', lang, file), 'utf8');
            expect(html.toLowerCase()).toMatch(lang === 'de' ? /suchhilfen/ : /search helper/);
            for (const helper of SEARCH_HELPERS) {
                expect(html).toContain(helper);
            }
        }
    });
});
