import { describe, expect, it } from 'vitest';
import { mount } from '@vue/test-utils';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import HelpContent from '../settings/components/HelpContent.vue';
import { helpTopics, helpTopicSearchText } from '../settings/helpTopics';
import { quickAnswers } from '../settings/quickAnswers';

describe('Quick answers', () => {
    it('maps every key to a topic and indexes localized fields', () => {
        expect(quickAnswers).toHaveLength(25);
        expect(new Set(quickAnswers.map((a) => a.id)).size).toBe(25);
        for (const answer of quickAnswers) {
            const topic = helpTopics.find((item) => item.id === answer.topicId)!;
            expect(topic).toBeDefined();
            for (const lang of ['de', 'en'] as const) {
                for (const value of Object.values(answer[lang])) {
                    expect(value.trim()).toBeTruthy();
                    expect(helpTopicSearchText(topic, lang)).toContain(value.toLocaleLowerCase(lang));
                }
            }
        }
    });
    it('covers 25 German-English questions in 11 help topics', () => {
        expect(new Set(quickAnswers.map((answer) => answer.topicId)).size).toBe(11);
        for (const answer of quickAnswers) {
            expect(Object.keys(answer.de).sort()).toEqual(['body', 'title', 'tooltip']);
            expect(Object.keys(answer.en).sort()).toEqual(['body', 'title', 'tooltip']);
        }
    });
    for (const lang of ['de', 'en'] as const) {
        it('reveals body matches and allows closing in ' + lang, async () => {
            const i18n = createI18n(settingsMessages, lang);
            const wrapper = mount(HelpContent, { props: { i18n }, attachTo: document.body });
            try {
                const term = lang === 'de' ? 'Prozentangabe' : 'percentage';
                await wrapper.get('.help-center-search-input').setValue(term);
                await wrapper.get('.help-center-result').trigger('click');
                const details = wrapper.get('.ng-quick-answers details');
                expect(details.text()).toContain(term === 'percentage' ? 'percentage' : 'Prozentangabe');
                expect((details.element as HTMLDetailsElement).open).toBe(true);
                await details.get('summary').trigger('click');
                expect((details.element as HTMLDetailsElement).open).toBe(false);
                await wrapper.get('.help-center-search-input').setValue('nonexistentword123');
                expect(wrapper.find('.help-center-result').exists()).toBe(false);
            } finally {
                wrapper.unmount();
            }
        });
    }
});
