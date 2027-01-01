<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import type { I18n } from '../../shared/i18n';
import { BRANDING } from '../branding';
import {
    getHelpCategory,
    getHelpLanguage,
    getHelpTopic,
    getTopicsForCategory,
    helpCategories,
    helpTopicSearchText,
    helpTopics,
    type HelpTopic
} from '../helpTopics';
import { quickAnswersFor } from '../quickAnswers';

const props = withDefaults(defineProps<{
    i18n: I18n;
    initialTopic?: string;
    contextLabel?: string;
    titleId?: string;
    showClose?: boolean;
    resetKey?: number;
}>(), {
    initialTopic: 'overview',
    contextLabel: '',
    titleId: 'help-center-title',
    showClose: true
});

const emit = defineEmits<{ (e: 'close'): void }>();

const routeTopicId = computed(() => getHelpTopic(props.initialTopic) ? props.initialTopic : 'overview');
const query = ref('');
const selectedTopicId = ref(routeTopicId.value);
const history = ref<string[]>([]);
const canGoBack = computed(() => history.value.length > 0);
const topicsOpen = ref(true);
const isMobile = ref(false);
let mediaQuery: MediaQueryList | null = null;

const language = computed(() => getHelpLanguage(props.i18n.locale.value));
const selectedTopic = computed<HelpTopic>(() => getHelpTopic(selectedTopicId.value) || helpTopics[0]);
const selectedCategory = computed(() => getHelpCategory(selectedTopic.value.categoryId));
const normalizedQuery = computed(() => query.value.trim().toLocaleLowerCase(language.value));
const searchTerms = computed(() => normalizedQuery.value.split(/\s+/).filter((term) => term.length > 0));

function searchScore(topic: HelpTopic): number {
    const title = topic.title[language.value].toLocaleLowerCase(language.value);
    const summary = topic.summary[language.value].toLocaleLowerCase(language.value);
    return searchTerms.value.reduce((score, term) => {
        let result = score;
        if (title.includes(term)) {
            result += 4;
        }
        if (summary.includes(term)) {
            result += 2;
        }
        return result;
    }, 0);
}

const results = computed<HelpTopic[]>(() => {
    if (searchTerms.value.length === 0) {
        return [];
    }
    return helpTopics
        .filter((topic) => {
            const haystack = helpTopicSearchText(topic, language.value);
            return searchTerms.value.every((term) => haystack.includes(term));
        })
        .sort((left, right) => searchScore(right) - searchScore(left));
});

const isSearching = computed(() => searchTerms.value.length > 0);
const relatedTopics = computed<HelpTopic[]>(() => {
    const ids = selectedTopic.value.related || [];
    return ids.map((id) => getHelpTopic(id)).filter((topic): topic is HelpTopic => topic !== undefined);
});
const answers = computed(() => quickAnswersFor(selectedTopic.value.id));
const matchedAnswers = ref<string[]>([]);
const subtitle = computed(() => props.i18n.t('ADMINCONSOLE.HELP_CENTER.SUBTITLE', { edition: BRANDING.edition }));
const contextTitle = computed(() => props.contextLabel
    ? props.i18n.t('ADMINCONSOLE.HELP_CENTER.CONTEXT_TITLE', { page: props.contextLabel })
    : '');
const resultCountText = computed(() => props.i18n.t('ADMINCONSOLE.HELP_CENTER.SEARCH_COUNT', { count: results.value.length }));

function categoryTitle(categoryId: string): string {
    const category = getHelpCategory(categoryId);
    return category ? category.title[language.value] : categoryId;
}

function topicTitle(topic: HelpTopic): string {
    return topic.title[language.value];
}

function topicSummary(topic: HelpTopic): string {
    return topic.summary[language.value];
}

function topicsFor(categoryId: string): HelpTopic[] {
    return getTopicsForCategory(categoryId);
}

function closeMobileTopics(): void {
    if (isMobile.value) {
        topicsOpen.value = false;
    }
}

function selectTopic(topicId: string): void {
    if (getHelpTopic(topicId)) {
        if (topicId !== selectedTopicId.value) {
            history.value = [...history.value, selectedTopicId.value];
        }
        matchedAnswers.value = quickAnswersFor(topicId).filter((entry) => {
            const answer = entry[language.value];
            const text = [answer.title, answer.tooltip, answer.body].join(' ').toLocaleLowerCase(language.value);
            return searchTerms.value.some((term) => text.includes(term));
        }).map((entry) => entry.id);
        selectedTopicId.value = topicId;
    }
    query.value = '';
    closeMobileTopics();
}

function goBack(): void {
    if (history.value.length === 0) {
        return;
    }
    const previous = history.value[history.value.length - 1];
    history.value = history.value.slice(0, -1);
    if (getHelpTopic(previous)) {
        selectedTopicId.value = previous;
    }
    query.value = '';
    matchedAnswers.value = [];
    closeMobileTopics();
}

function clearSearch(): void {
    query.value = '';
}

function resetToRouteTopic(): void {
    selectedTopicId.value = routeTopicId.value;
    history.value = [];
    query.value = '';
    matchedAnswers.value = [];
    closeMobileTopics();
}

function onMediaChange(event: MediaQueryListEvent): void {
    isMobile.value = event.matches;
    topicsOpen.value = !event.matches;
}

watch(() => [props.initialTopic, props.resetKey], () => {
    resetToRouteTopic();
});

onMounted(() => {
    if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
        mediaQuery = window.matchMedia('(max-width: 599px)');
        isMobile.value = mediaQuery.matches;
        topicsOpen.value = !mediaQuery.matches;
        if (mediaQuery && typeof mediaQuery.addEventListener === 'function') {
            mediaQuery.addEventListener('change', onMediaChange);
        } else if (mediaQuery && typeof (mediaQuery as unknown as { addListener?: (listener: (event: MediaQueryListEvent) => void) => void }).addListener === 'function') {
            (mediaQuery as unknown as { addListener: (listener: (event: MediaQueryListEvent) => void) => void }).addListener(onMediaChange);
        }
    }
});

onBeforeUnmount(() => {
    if (mediaQuery && typeof mediaQuery.removeEventListener === 'function') {
        mediaQuery.removeEventListener('change', onMediaChange);
    } else if (mediaQuery && typeof (mediaQuery as unknown as { removeListener?: (listener: (event: MediaQueryListEvent) => void) => void }).removeListener === 'function') {
        (mediaQuery as unknown as { removeListener: (listener: (event: MediaQueryListEvent) => void) => void }).removeListener(onMediaChange);
    }
});
</script>

<template>
    <div class="settings-help-center" role="document">
        <header class="help-center-header">
            <div class="help-center-header-top">
                <button
                    v-if="canGoBack"
                    type="button"
                    class="help-center-back"
                    :aria-label="i18n.t('ADMINCONSOLE.HELP_CENTER.CONTEXT_BACK')"
                    @click="goBack"
                >
                    <span aria-hidden="true">←</span>
                    <span>{{ i18n.t('ADMINCONSOLE.HELP_CENTER.CONTEXT_BACK') }}</span>
                </button>
                <button
                    v-if="showClose"
                    type="button"
                    class="help-center-close"
                    :aria-label="i18n.t('ADMINCONSOLE.HELP_CENTER.CLOSE')"
                    @click="emit('close')"
                >
                    <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
                </button>
            </div>
            <div class="help-center-heading">
                <h2
                    :id="titleId"
                    class="help-center-title"
                    tabindex="-1"
                    data-overlay-initial-focus
                >
                    <span>{{ i18n.t('ADMINCONSOLE.HELP_CENTER.TITLE') }}</span>
                    <span v-if="contextTitle" class="help-center-context"> – {{ contextTitle }}</span>
                </h2>
                <p>{{ subtitle }}</p>
            </div>
        </header>

        <div class="help-center-toolbar">
            <button
                type="button"
                class="help-center-topics-toggle"
                :aria-expanded="topicsOpen ? 'true' : 'false'"
                aria-controls="help-center-topics-nav"
                @click="topicsOpen = !topicsOpen"
            >
                <span>{{ i18n.t('ADMINCONSOLE.HELP_CENTER.CONTEXT_TOPICS') }}</span>
                <span aria-hidden="true">{{ topicsOpen ? '▴' : '▾' }}</span>
            </button>
            <div class="help-center-search" role="search">
                <label class="help-center-search-label" for="help-center-search-input">
                    {{ i18n.t('ADMINCONSOLE.HELP_CENTER.SEARCH_LABEL') }}
                </label>
                <div class="help-center-search-row">
                    <img src="/img/icons/ic_search_black.svg" alt="" aria-hidden="true">
                    <input
                        id="help-center-search-input"
                        v-model="query"
                        class="help-center-search-input"
                        type="search"
                        autocomplete="off"
                        :aria-label="i18n.t('ADMINCONSOLE.HELP_CENTER.SEARCH_LABEL')"
                        :placeholder="i18n.t('ADMINCONSOLE.HELP_CENTER.SEARCH_PLACEHOLDER')"
                    >
                    <button
                        v-if="query.length > 0"
                        type="button"
                        class="help-center-search-clear"
                        :aria-label="i18n.t('ADMINCONSOLE.HELP_CENTER.SEARCH_CLEAR')"
                        @click="clearSearch"
                    >
                        <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
                    </button>
                </div>
            </div>
        </div>

        <div class="help-center-body">
            <aside class="help-center-sidebar" :class="{ 'is-empty': !topicsOpen }">
                <nav
                    id="help-center-topics-nav"
                    v-show="topicsOpen"
                    class="help-center-nav"
                    :aria-label="i18n.t('ADMINCONSOLE.HELP_CENTER.TOPIC_NAV_LABEL')"
                >
                    <div
                        v-for="category in helpCategories"
                        :key="category.id"
                        class="help-center-category"
                    >
                        <h3 class="help-center-category-title">{{ categoryTitle(category.id) }}</h3>
                        <ul class="help-center-topic-list">
                            <li v-for="topic in topicsFor(category.id)" :key="topic.id">
                                <button
                                    type="button"
                                    class="help-center-topic"
                                    :class="{ 'is-active': !isSearching && selectedTopic.id === topic.id }"
                                    :aria-current="!isSearching && selectedTopic.id === topic.id ? 'page' : undefined"
                                    @click="selectTopic(topic.id)"
                                >
                                    {{ topicTitle(topic) }}
                                </button>
                            </li>
                        </ul>
                    </div>
                </nav>
                <p class="help-center-offline-hint">{{ i18n.t('ADMINCONSOLE.HELP_CENTER.OFFLINE_HINT') }}</p>
            </aside>

            <section class="help-center-main">
                <template v-if="isSearching">
                    <div class="help-center-results">
                        <p class="help-center-eyebrow">{{ i18n.t('ADMINCONSOLE.HELP_CENTER.SEARCH_RESULTS') }}</p>
                        <h3 aria-live="polite">{{ resultCountText }}</h3>
                        <ul v-if="results.length > 0" class="help-center-result-list">
                            <li v-for="topic in results" :key="topic.id">
                                <button
                                    type="button"
                                    class="help-center-result"
                                    @click="selectTopic(topic.id)"
                                >
                                    <span class="help-center-result-category">{{ categoryTitle(topic.categoryId) }}</span>
                                    <strong>{{ topicTitle(topic) }}</strong>
                                    <span>{{ topicSummary(topic) }}</span>
                                </button>
                            </li>
                        </ul>
                        <div v-else class="help-center-empty">
                            <h4>{{ i18n.t('ADMINCONSOLE.HELP_CENTER.NO_RESULTS_TITLE') }}</h4>
                            <p>{{ i18n.t('ADMINCONSOLE.HELP_CENTER.NO_RESULTS_HINT') }}</p>
                        </div>
                    </div>
                </template>

                <template v-else>
                    <article class="help-center-article">
                        <p class="help-center-eyebrow">{{ selectedCategory ? categoryTitle(selectedCategory.id) : '' }}</p>
                        <h3 aria-live="polite">{{ topicTitle(selectedTopic) }}</h3>
                        <p class="help-center-lead">{{ topicSummary(selectedTopic) }}</p>
                        <section v-if="answers.length" class="ng-quick-answers">
                            <h4>{{ language === 'de' ? 'Kurz erklärt' : 'Quick answers' }}</h4>
                            <details v-for="entry in answers" :key="entry.id" :open="matchedAnswers.includes(entry.id)">
                                <summary>
                                    <strong>{{ entry[language].title }}</strong>
                                    <span>{{ entry[language].tooltip }}</span>
                                </summary>
                                <p>{{ entry[language].body }}</p>
                            </details>
                        </section>
                        <section
                            v-for="(section, index) in selectedTopic.sections[language]"
                            :key="index"
                            class="help-center-section"
                        >
                            <h4>{{ section.heading }}</h4>
                            <template v-if="section.paragraphs">
                                <p v-for="(paragraph, pIndex) in section.paragraphs" :key="pIndex">{{ paragraph }}</p>
                            </template>
                            <ul v-if="section.bullets && section.bullets.length > 0">
                                <li v-for="(bullet, bIndex) in section.bullets" :key="bIndex">{{ bullet }}</li>
                            </ul>
                        </section>
                        <div v-if="relatedTopics.length > 0" class="help-center-related">
                            <h4>{{ i18n.t('ADMINCONSOLE.HELP_CENTER.RELATED_TITLE') }}</h4>
                            <div class="help-center-related-list">
                                <button
                                    v-for="topic in relatedTopics"
                                    :key="topic.id"
                                    type="button"
                                    class="help-center-related-topic"
                                    @click="selectTopic(topic.id)"
                                >
                                    {{ topicTitle(topic) }}
                                </button>
                            </div>
                        </div>
                    </article>
                </template>
            </section>
        </div>
    </div>
</template>

<style scoped>
.ng-quick-answers {
    overflow-wrap: anywhere;
}
.ng-quick-answers summary {
    cursor: pointer;
    min-height: 44px;
    padding-block: 0.5rem;
}
.ng-quick-answers summary:focus-visible {
    outline: 2px solid currentColor;
    outline-offset: 2px;
}
.ng-quick-answers span {
    display: block;
}
</style>
