import { describe, expect, it } from 'vitest';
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
});
