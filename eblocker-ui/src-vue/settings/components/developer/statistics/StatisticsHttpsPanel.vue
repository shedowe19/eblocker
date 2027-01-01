<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import type {
    HttpsFailureDto,
    HttpsResponseDto,
    StatisticsLinkHintDto
} from '../../../services/statistics';
import {
    formatStatisticsNumber,
    formatStatisticsTimestamp,
    httpsCategoryKey,
    reasonKey,
    snapshotFieldKey
} from '../../../services/statisticsFormat';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    data: HttpsResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const failures = computed<HttpsFailureDto[]>(() => (Array.isArray(props.data?.failures) ? props.data!.failures! : []));
const apps = computed(() => (Array.isArray(props.data?.apps) ? props.data!.apps! : []));
const categories = computed(() => (Array.isArray(props.data?.categories) ? props.data!.categories! : []));
const snapshotFields = computed(() => (Array.isArray(props.data?.snapshotOnlyFields) ? props.data!.snapshotOnlyFields! : []));
const links = computed<StatisticsLinkHintDto[]>(() => (Array.isArray(props.data?.links) ? props.data!.links! : []));
const sinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));

function numberText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value);
}

function timestamp(value: string | null | undefined): string {
    return formatStatisticsTimestamp(value || undefined, timezone.value, locale.value, true)
        || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function categoryLabel(id: string | undefined): string {
    return i18n.t(httpsCategoryKey(id));
}

function categoriesText(ids: string[] | undefined): string {
    return (Array.isArray(ids) && ids.length > 0)
        ? ids.map((id) => categoryLabel(id)).join(', ')
        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NONE');
}

function linkLabel(link: StatisticsLinkHintDto): string {
    if (link.labelKey && i18n.has(link.labelKey)) {
        return i18n.t(link.labelKey);
    }
    const target = link.target || link.view || '';
    if (target === 'sslExceptions' || target === 'sslexceptions') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.LINK.SSL_EXCEPTIONS');
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.LINK.SSL_FAILS');
}

function linkTargetState(link: StatisticsLinkHintDto): string | undefined {
    const target = String(link.target || link.view || '');
    if (target === 'sslExceptions' || target === 'sslexceptions') {
        return 'sslexceptions';
    }
    if (target === 'sslFails' || target === 'sslfails') {
        return 'sslfails';
    }
    return undefined;
}

function navigateLink(link: StatisticsLinkHintDto): void {
    const state = linkTargetState(link);
    if (state && ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState(state);
    }
}

function snapshotFieldLabel(id: string | undefined): string {
    const key = snapshotFieldKey(id);
    return i18n.has(key) ? i18n.t(key) : String(id || '');
}

function reasonText(reason: string | null | undefined): string {
    return reason ? i18n.t(reasonKey(reason) || 'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.UNKNOWN') : '';
}
</script>

<template>
    <StatisticsPanelShell :loading="props.loading" :error="props.error" :has-data="!!props.data" @retry="emit('retry')">
        <template v-if="props.data">
            <EnvelopeNotices
                :echo="props.data.context"
                :sources="props.data.sources"
                :device-filter="props.data.deviceFilter"
                :requested-context="props.requestedContext"
            />
            <p class="settings-statistics-note settings-statistics-snapshot-limit" role="note">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.SNAPSHOT_LIMIT') }}
            </p>

            <div class="settings-statistics-card-grid">
                <article v-if="props.data.recording" class="config-frame settings-statistics-card" data-https-recording>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.RECORDING_TITLE') }}</h4>
                        <StatisticsStatusBadge :status="props.data.recording.status" :reason="props.data.recording.reason" />
                    </header>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.RECORDING_ENABLED') }}</dt>
                            <dd>
                                {{ props.data.recording.enabled === true
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.ENABLED')
                                    : props.data.recording.enabled === false
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DISABLED')
                                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                            </dd>
                        </div>
                        <div v-if="props.data.recording.snapshotOnly" class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SCOPE') }}</dt>
                            <dd>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SNAPSHOT_ONLY') }}</dd>
                        </div>
                    </dl>
                </article>

                <article class="config-frame settings-statistics-card" data-https-window>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.WINDOW_TITLE') }}</h4>
                    </header>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.ERRORS_IN_WINDOW') }}</dt>
                            <dd>{{ numberText(props.data.windowErrorCount) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.TOTAL_FAILURES') }}</dt>
                            <dd>{{ numberText(props.data.totalFailures) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.UNTIMED_CONNECTIONS') }}</dt>
                            <dd>{{ numberText(props.data.untimedConnections) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE') }}</dt>
                            <dd>{{ timestamp(props.data.captureStart || props.data.context?.captureStart) }}</dd>
                        </div>
                    </dl>
                    <ComparisonValue
                        :comparison="props.data.comparison"
                        :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')"
                    />
                </article>

                <article class="config-frame settings-statistics-card" data-https-categories>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.CATEGORIES_TITLE') }}</h4>
                    </header>
                    <ul class="settings-statistics-category-list">
                        <li v-for="category in categories" :key="category.id" :data-category-id="category.id">
                            <span>{{ categoryLabel(category.id) }}</span>
                            <strong>{{ numberText(category.count) }}</strong>
                        </li>
                        <li v-if="categories.length === 0" class="settings-statistics-empty-inline">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                        </li>
                    </ul>
                </article>
            </div>

            <div v-if="snapshotFields.length > 0" class="settings-statistics-note settings-statistics-snapshot-fields" role="note">
                <strong>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.SNAPSHOT_FIELDS_TITLE') }}:</strong>
                <ul>
                    <li v-for="field in snapshotFields" :key="field.id" :data-snapshot-field="field.id">
                        {{ snapshotFieldLabel(field.id) }} — {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                        <template v-if="reasonText(field.reason)"> ({{ reasonText(field.reason) }})</template>
                    </li>
                </ul>
            </div>

            <section class="settings-statistics-section" aria-labelledby="statistics-https-failures-title">
                <h4 id="statistics-https-failures-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.FAILURES_TITLE') }}</h4>
                <p v-if="props.data.failuresTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="failures.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.FAILURES_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_DOMAIN') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_CATEGORIES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_OCCURRENCES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_FIRST_LAST') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_DEVICES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_STATUS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="failure in failures" :key="failure.domain" :data-failure-domain="failure.domain">
                                <td>
                                    <div class="settings-statistics-domain">{{ failure.domain }}</div>
                                    <div v-if="failure.domains && failure.domains.length > 1" class="settings-statistics-cell-meta">
                                        {{ failure.domains.join(', ') }}
                                    </div>
                                </td>
                                <td>{{ categoriesText(failure.categories) }}</td>
                                <td>
                                    {{ numberText(failure.occurrences) }}
                                    <div v-if="failure.truncated" class="settings-statistics-cell-meta">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.OCCURRENCES_TRUNCATED', {
                                            known: numberText(failure.totalKnown),
                                            stored: numberText(failure.occurrences)
                                        }) }}
                                    </div>
                                </td>
                                <td>
                                    <div>{{ timestamp(failure.firstOccurrence) }}</div>
                                    <div class="settings-statistics-cell-meta">{{ timestamp(failure.lastOccurrence) }}</div>
                                </td>
                                <td class="settings-statistics-device-ids">{{ (failure.deviceIds || []).join(', ') || '—' }}</td>
                                <td>
                                    <StatisticsStatusBadge :status="failure.status" :reason="failure.reason" />
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-https-apps-title">
                <h4 id="statistics-https-apps-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.APPS_TITLE') }}</h4>
                <div v-if="apps.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.APPS_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_APP') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_DOMAIN') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_CATEGORIES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_OCCURRENCES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.COL_STATUS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="app in apps" :key="String(app.id) + ':' + app.name" :data-app-id="app.id">
                                <td>{{ app.name || '#' + app.id }}</td>
                                <td class="settings-statistics-domain">{{ (app.domains || []).join(', ') }}</td>
                                <td>{{ categoriesText(app.categories) }}</td>
                                <td>{{ numberText(app.occurrences) }}</td>
                                <td><StatisticsStatusBadge :status="app.status" :reason="app.reason" /></td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <div v-if="links.length > 0" class="settings-statistics-link-row">
                <button
                    v-for="link in links"
                    :key="link.target || link.view"
                    type="button"
                    class="eb-button eb-button-secondary settings-statistics-link-button"
                    :data-link-target="link.target"
                    :disabled="!linkTargetState(link)"
                    @click="navigateLink(link)"
                >
                    {{ linkLabel(link) }}
                </button>
            </div>

            <SinceBootStrip :items="sinceBoot" :timezone="timezone" />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_DATA') }}</p>
        </template>
    </StatisticsPanelShell>
</template>
