<script setup lang="ts">
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import type {
    LocalDnsZone,
    LocalDnsZoneRouterSuggestion,
    LocalDnsZoneStats,
    LocalDnsZoneTestRequest,
    LocalDnsZoneTestResult
} from '../../types';
import {
    buildLocalDnsZonePayload,
    defaultTestQueryName,
    formatLocalDnsZoneLatency,
    isIpv6LinkLocalTarget,
    localDnsZoneErrorText,
    localDnsZoneErrorTextFromCode,
    localDnsZoneLookupKey,
    localDnsZoneTestErrorText,
    localDnsZoneTestStatusText,
    LOCAL_DNS_ZONE_QUERY_TYPES,
    normalizeLocalDnsZoneName,
    parseLocalDnsZonePort,
    toLocalDnsZoneDraft,
    validateLocalDnsZoneRules,
    type LocalDnsZoneDraft,
    type LocalDnsZoneQueryType,
    type LocalDnsZoneValidationError
} from '../../services/localDnsZones';

interface RuleDraft extends LocalDnsZoneDraft {
    key: number;
}

interface TestState {
    open: boolean;
    name: string;
    autoName: string;
    type: LocalDnsZoneQueryType;
    running: boolean;
    result: LocalDnsZoneTestResult | null;
    error: string;
}

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

let nextRuleKey = 1;
const rules = ref<RuleDraft[]>([]);
const savedRules = ref<LocalDnsZoneDraft[]>([]);
const savedSnapshot = ref('[]');
const savedZoneKeys = ref<Set<string>>(new Set());
const loading = ref(true);
const saving = ref(false);
const loadError = ref('');
const saveError = ref('');
const saveNotice = ref(false);
const showValidation = ref(false);
const statsByZone = ref<Record<string, LocalDnsZoneStats>>({});
const statsLoading = ref(false);
const statsError = ref(false);
const routerBusy = ref(false);
const routerError = ref('');
const routerNotice = ref('');
const testStates = reactive<Record<number, TestState>>({});

const validationErrors = computed<LocalDnsZoneValidationError[]>(() => validateLocalDnsZoneRules(rules.value));
const currentSnapshot = computed(() => JSON.stringify(buildLocalDnsZonePayload(rules.value)));
const isDirty = computed(() => currentSnapshot.value !== savedSnapshot.value);
const activeRuleCount = computed(() => rules.value.filter((rule) => rule.enabled).length);

watch(isDirty, (dirty) => {
    if (dirty) {
        saveNotice.value = false;
    }
});

function cloneDraft(draft: LocalDnsZoneDraft): LocalDnsZoneDraft {
    return {
        enabled: draft.enabled,
        zone: draft.zone,
        targetAddress: draft.targetAddress,
        port: draft.port,
        description: draft.description,
        interfaceName: draft.interfaceName,
        allowTor: draft.allowTor,
        allowVpn: draft.allowVpn
    };
}

function draftFromRule(rule: RuleDraft): LocalDnsZoneDraft {
    return cloneDraft(rule);
}

function clearTestStates(): void {
    Object.keys(testStates).forEach((key) => {
        delete testStates[Number(key)];
    });
}

function applyLoadedZones(loaded: LocalDnsZone[]): void {
    rules.value = (loaded || []).map((zone) => ({
        ...toLocalDnsZoneDraft(zone),
        key: nextRuleKey++
    }));
    savedRules.value = rules.value.map(draftFromRule);
    savedSnapshot.value = JSON.stringify(buildLocalDnsZonePayload(rules.value));
    savedZoneKeys.value = new Set(
        loaded
            .map((zone) => localDnsZoneLookupKey(zone.zone))
            .filter((zone) => zone.length > 0)
    );
    clearTestStates();
    showValidation.value = false;
    saveError.value = '';
    saveNotice.value = false;
}

async function loadZones(): Promise<void> {
    loading.value = true;
    loadError.value = '';
    try {
        const loaded = await ctx.localDnsZones.loadLocalDnsZones();
        applyLoadedZones(loaded);
    } catch (error) {
        ctx.logger.error('Could not load local DNS zones', error);
        loadError.value = localDnsZoneErrorText(i18n, error, 'ADMINCONSOLE.DNS_LOCAL_ZONES.LOAD_ERROR');
    } finally {
        loading.value = false;
    }
}

async function loadStats(): Promise<void> {
    statsLoading.value = true;
    statsError.value = false;
    try {
        const list = await ctx.localDnsZones.loadLocalDnsZoneStats();
        const map: Record<string, LocalDnsZoneStats> = {};
        (list || []).forEach((entry) => {
            if (entry && entry.zone) {
                map[localDnsZoneLookupKey(entry.zone)] = entry;
            }
        });
        statsByZone.value = map;
    } catch (error) {
        ctx.logger.error('Could not load local DNS zone stats', error);
        statsError.value = true;
    } finally {
        statsLoading.value = false;
    }
}

function refreshStats(): void {
    if (statsLoading.value) {
        return;
    }
    void loadStats();
}

function addRule(initial: Partial<LocalDnsZoneDraft> = {}): RuleDraft {
    const rule: RuleDraft = {
        key: nextRuleKey++,
        enabled: initial.enabled !== undefined ? initial.enabled : true,
        zone: initial.zone ?? '',
        targetAddress: initial.targetAddress ?? '',
        port: initial.port ?? '53',
        description: initial.description ?? '',
        interfaceName: initial.interfaceName ?? '',
        allowTor: initial.allowTor === true,
        allowVpn: initial.allowVpn === true
    };
    rules.value.push(rule);
    saveNotice.value = false;
    return rule;
}

async function focusRuleZone(key: number): Promise<void> {
    await nextTick();
    const input = document.getElementById('local-zone-' + key + '-zone');
    if (input instanceof HTMLElement) {
        input.focus();
    }
}

async function addRuleAndFocus(): Promise<void> {
    const rule = addRule();
    await focusRuleZone(rule.key);
}

function removeRule(rule: RuleDraft): void {
    rules.value = rules.value.filter((entry) => entry.key !== rule.key);
    delete testStates[rule.key];
    saveNotice.value = false;
}

function discardChanges(): void {
    if (!isDirty.value || saving.value) {
        return;
    }
    rules.value = savedRules.value.map((draft) => ({
        ...cloneDraft(draft),
        key: nextRuleKey++
    }));
    clearTestStates();
    showValidation.value = false;
    saveError.value = '';
    saveNotice.value = false;
    routerNotice.value = '';
}

function findRuleIndex(rule: RuleDraft): number {
    return rules.value.findIndex((entry) => entry.key === rule.key);
}

function ruleErrors(rule: RuleDraft): LocalDnsZoneValidationError[] {
    if (!showValidation.value) {
        return [];
    }
    const index = findRuleIndex(rule);
    if (index === -1) {
        return [];
    }
    return validationErrors.value.filter((error) => error.index === index);
}

function validationErrorText(error: LocalDnsZoneValidationError): string {
    return localDnsZoneErrorTextFromCode(i18n, error.code);
}

function fieldInvalid(rule: RuleDraft, field: string): boolean {
    return ruleErrors(rule).some((error) => error.field === field);
}

function fieldDescriptionIds(rule: RuleDraft, hintId: string): string {
    return ruleErrors(rule).length > 0
        ? hintId + ' local-zone-' + rule.key + '-errors'
        : hintId;
}

function ruleTitle(rule: RuleDraft, index: number): string {
    const zone = rule.zone.trim();
    return zone
        ? i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.TITLE_WITH_ZONE', { index: index + 1, zone })
        : i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.TITLE_NEW', { index: index + 1 });
}

function removeAriaLabel(rule: RuleDraft, index: number): string {
    const zone = rule.zone.trim() || i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.TITLE_NEW', { index: index + 1 });
    return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.REMOVE_ARIA', { zone });
}

function showInterface(rule: RuleDraft): boolean {
    return isIpv6LinkLocalTarget(rule.targetAddress);
}

function onZoneInputEvent(rule: RuleDraft, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    const state = testStates[rule.key];
    if (!state) {
        return;
    }
    const defaultName = defaultTestQueryName(value);
    if (!state.name || state.name === state.autoName) {
        state.name = defaultName;
    }
    state.autoName = defaultName;
}

function onTargetInputEvent(rule: RuleDraft, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    if (!isIpv6LinkLocalTarget(value)) {
        rule.interfaceName = '';
    }
}

async function focusFirstInvalid(errors: LocalDnsZoneValidationError[]): Promise<void> {
    const first = errors[0];
    if (!first) {
        return;
    }
    const rule = rules.value[first.index];
    if (!rule) {
        return;
    }
    const fieldMap: Record<string, string> = {
        zone: 'zone',
        targetAddress: 'target',
        port: 'port',
        interfaceName: 'interface',
        description: 'description'
    };
    await nextTick();
    const id = 'local-zone-' + rule.key + '-' + (fieldMap[first.field] || 'zone');
    const input = document.getElementById(id);
    if (input instanceof HTMLElement) {
        input.focus();
    }
}

async function saveRules(): Promise<void> {
    if (saving.value || loading.value) {
        return;
    }
    showValidation.value = true;
    saveError.value = '';
    saveNotice.value = false;
    const errors = validationErrors.value;
    if (errors.length > 0) {
        await focusFirstInvalid(errors);
        return;
    }
    saving.value = true;
    try {
        const saved = await ctx.localDnsZones.saveLocalDnsZones(buildLocalDnsZonePayload(rules.value));
        applyLoadedZones(saved);
        saveNotice.value = true;
        ctx.notifications.info('ADMINCONSOLE.DNS_LOCAL_ZONES.SAVED');
        await loadStats();
    } catch (error) {
        ctx.logger.error('Could not save local DNS zones', error);
        saveError.value = localDnsZoneErrorText(i18n, error, 'ADMINCONSOLE.DNS_LOCAL_ZONES.SAVE_ERROR');
        ctx.notifications.error('ADMINCONSOLE.DNS_LOCAL_ZONES.SAVE_ERROR');
    } finally {
        saving.value = false;
    }
}

function ruleStats(rule: RuleDraft): LocalDnsZoneStats | null {
    const key = localDnsZoneLookupKey(rule.zone);
    if (!key || !savedZoneKeys.value.has(key)) {
        return null;
    }
    return statsByZone.value[key] || null;
}

function ruleIsSaved(rule: RuleDraft): boolean {
    const key = localDnsZoneLookupKey(rule.zone);
    return key.length > 0 && savedZoneKeys.value.has(key);
}

function statsLatency(stat: LocalDnsZoneStats | null | undefined): string {
    if (!stat || !stat.latencyCount || typeof stat.latencyMsAvg !== 'number') {
        return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.NO_VALUE');
    }
    return formatLocalDnsZoneLatency(stat.latencyMsAvg, i18n.locale.value);
}

function testErrorText(code: string | null | undefined): string {
    return localDnsZoneTestErrorText(i18n, code);
}

function testStatusText(result: LocalDnsZoneTestResult | null | undefined): string {
    return localDnsZoneTestStatusText(i18n, result?.status);
}

function testLatency(result: LocalDnsZoneTestResult | null | undefined): string {
    if (!result || typeof result.latencyMs !== 'number' || !Number.isFinite(result.latencyMs) || result.latencyMs < 0) {
        return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_VALUE');
    }
    return formatLocalDnsZoneLatency(result.latencyMs, i18n.locale.value);
}

function protocolLabel(protocol: string | null | undefined): string {
    return protocol ? String(protocol).toUpperCase() : i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_VALUE');
}

function rcodeLabel(result: LocalDnsZoneTestResult | null | undefined): string {
    if (!result || !result.rcode) {
        return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_VALUE');
    }
    if (typeof result.rcodeValue === 'number') {
        return result.rcode + ' (' + result.rcodeValue + ')';
    }
    return result.rcode;
}

function testAnswers(rule: RuleDraft): NonNullable<LocalDnsZoneTestResult['answers']> {
    return testStates[rule.key]?.result?.answers || [];
}

function ensureTestState(rule: RuleDraft): TestState {
    let state = testStates[rule.key];
    if (!state) {
        const autoName = defaultTestQueryName(rule.zone);
        state = reactive<TestState>({
            open: false,
            name: '',
            autoName,
            type: 'A',
            running: false,
            result: null,
            error: ''
        });
        testStates[rule.key] = state;
    }
    return state;
}

function testStateFor(rule: RuleDraft): TestState {
    return ensureTestState(rule);
}

function isTestOpen(rule: RuleDraft): boolean {
    return testStates[rule.key]?.open === true;
}

function testPanelId(rule: RuleDraft): string {
    return 'local-zone-test-panel-' + rule.key;
}

function testButtonId(rule: RuleDraft): string {
    return 'local-zone-test-button-' + rule.key;
}

function toggleTest(rule: RuleDraft): void {
    const state = ensureTestState(rule);
    state.open = !state.open;
    if (state.open) {
        const defaultName = defaultTestQueryName(rule.zone);
        if (!state.name || state.name === state.autoName) {
            state.name = defaultName;
        }
        state.autoName = defaultName;
    }
}

async function runTest(rule: RuleDraft): Promise<void> {
    const state = ensureTestState(rule);
    state.open = true;
    if (state.running) {
        return;
    }
    state.error = '';
    state.result = null;
    const zone = rule.zone.trim();
    if (!normalizeLocalDnsZoneName(zone)) {
        state.error = localDnsZoneErrorTextFromCode(i18n, 'LOCAL_ZONE_INVALID_ZONE');
        return;
    }
    let queryName = state.name.trim();
    if (!queryName) {
        queryName = defaultTestQueryName(zone);
        state.name = queryName;
    }
    const targetAddress = rule.targetAddress.trim();
    if (targetAddress) {
        const draftErrors = validateLocalDnsZoneRules([{
            ...draftFromRule(rule),
            description: ''
        }]);
        if (draftErrors.length > 0) {
            state.error = localDnsZoneErrorTextFromCode(i18n, draftErrors[0].code);
            return;
        }
    }
    const request: LocalDnsZoneTestRequest = {
        zone,
        name: queryName,
        type: state.type
    };
    if (targetAddress) {
        request.targetAddress = targetAddress;
        request.port = parseLocalDnsZonePort(rule.port) ?? 53;
        request.interfaceName = rule.interfaceName.trim() || null;
    }
    state.running = true;
    try {
        state.result = await ctx.localDnsZones.testLocalDnsZone(request);
    } catch (error) {
        ctx.logger.error('Local DNS zone test failed', error);
        state.error = localDnsZoneErrorText(i18n, error, 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.REQUEST_FAILED');
    } finally {
        state.running = false;
    }
}

async function applyRouterSuggestion(): Promise<void> {
    if (routerBusy.value) {
        return;
    }
    routerBusy.value = true;
    routerError.value = '';
    routerNotice.value = '';
    let suggestion: LocalDnsZoneRouterSuggestion | undefined;
    try {
        suggestion = await ctx.localDnsZones.loadLocalDnsZoneRouter();
    } catch (error) {
        ctx.logger.error('Could not load local DNS zone router suggestion', error);
        routerError.value = localDnsZoneErrorText(i18n, error, 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.REQUEST_ERROR');
        routerBusy.value = false;
        return;
    }
    try {
        if (!suggestion || suggestion.available !== true || !suggestion.address || !suggestion.address.trim()) {
            routerError.value = suggestion && suggestion.error
                ? localDnsZoneErrorText(i18n, suggestion.error, 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.UNAVAILABLE')
                : i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.UNAVAILABLE');
            return;
        }
        const address = suggestion.address.trim();
        const port = Number.isInteger(suggestion.port) && suggestion.port! >= 1 && suggestion.port! <= 65535
            ? suggestion.port!
            : 53;
        const confirmed = await ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.CONFIRM_TITLE',
            textKey: 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.CONFIRM_TEXT',
            textParams: { address, port },
            okKey: 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.CONFIRM_OK',
            cancelKey: 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.CONFIRM_CANCEL'
        }).then(() => true).catch(() => false);
        if (!confirmed) {
            return;
        }
        const rule = addRule({ targetAddress: address, port: String(port) });
        routerNotice.value = i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.ADDED', { address, port });
        await focusRuleZone(rule.key);
    } finally {
        routerBusy.value = false;
    }
}

onMounted(() => {
    void Promise.all([loadZones(), loadStats()]);
});
</script>

<template>
    <div class="settings-child-view settings-dns-local-zones">
        <div>
            <h3 class="settings-local-zones-title">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.LABEL') }}</h3>
            <p class="settings-info-text settings-local-zones-intro">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.INTRO') }}</p>
        </div>

        <section class="config-frame settings-local-zones-warnings" aria-labelledby="local-zones-warning-title">
            <h4 id="local-zones-warning-title">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.TITLE') }}</h4>
            <ul class="settings-local-zones-warning-list">
                <li>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.PLAINTEXT') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.DNSSEC') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.SCOPE') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.TOR_VPN') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.NO_AUTO_OPEN') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.WARNING.BACKUP') }}</li>
            </ul>
        </section>

        <div class="settings-action-bar settings-local-zones-toolbar">
            <div class="settings-action-bar-left">
                <button type="button" class="eb-button eb-button-primary" :disabled="loading || saving" @click="addRuleAndFocus">
                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.ADD') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="!isDirty || saving || loading" @click="saveRules">
                    {{ i18n.t(saving ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.SAVING' : 'ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.SAVE') }}
                </button>
                <button type="button" class="eb-button eb-button-flat" :disabled="!isDirty || saving || loading" @click="discardChanges">
                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.DISCARD') }}
                </button>
                <span v-if="loading || saving" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-local-zones-state" role="status" aria-live="polite">
                <span v-if="isDirty" class="settings-local-zones-dirty">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.DIRTY') }}</span>
                <span v-else-if="saveNotice" class="settings-success-text">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.SAVED') }}</span>
            </div>
        </div>

        <div v-if="loadError" class="settings-warning-banner settings-local-zones-alert" role="alert">
            <span>{{ loadError }}</span>
        </div>
        <div v-if="saveError" class="settings-warning-banner settings-local-zones-alert" role="alert">
            <span>{{ saveError }}</span>
        </div>

        <section class="config-frame settings-local-zones-router" aria-labelledby="local-zones-router-title">
            <div class="settings-local-zone-section-header">
                <h4 id="local-zones-router-title">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.TITLE') }}</h4>
                <button type="button" class="eb-button eb-button-secondary" :disabled="routerBusy" @click="applyRouterSuggestion">
                    <span v-if="routerBusy" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t(routerBusy ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.LOADING' : 'ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.USE') }}
                </button>
            </div>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ROUTER.HINT') }}</p>
            <p v-if="routerError" class="settings-field-error settings-local-zone-inline-message" role="alert">{{ routerError }}</p>
            <p v-if="routerNotice" class="settings-success-text settings-local-zone-inline-message" role="status">{{ routerNotice }}</p>
        </section>

        <section class="config-frame settings-local-zones-diagnostics" aria-labelledby="local-zones-diagnostics-title">
            <div class="settings-local-zone-section-header">
                <h4 id="local-zones-diagnostics-title">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.TITLE') }}</h4>
                <button type="button" class="eb-button eb-button-secondary" :disabled="statsLoading" @click="refreshStats">
                    <span v-if="statsLoading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.REFRESH') }}
                </button>
            </div>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.HINT') }}</p>
            <p v-if="statsError" class="settings-field-error settings-local-zone-inline-message" role="alert">
                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.LOAD_ERROR') }}
            </p>
        </section>

        <div v-if="loading" class="config-frame settings-local-zones-loading" role="status">
            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            <span>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.LOADING') }}</span>
        </div>
        <template v-else>
            <section v-if="rules.length === 0" class="config-frame settings-local-zones-empty" aria-labelledby="local-zones-empty-title">
                <h4 id="local-zones-empty-title">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.EMPTY.TITLE') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.EMPTY.TEXT') }}</p>
            </section>
            <p v-else-if="activeRuleCount === 0" class="settings-info-text settings-local-zones-all-disabled" role="status">
                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ALL_DISABLED') }}
            </p>

            <div v-if="rules.length > 0" class="settings-local-zones-list">
                <article
                    v-for="(rule, index) in rules"
                    :key="rule.key"
                    class="config-frame settings-local-zone-card"
                    :class="{ 'is-dirty': isDirty }"
                    :aria-labelledby="'local-zone-' + rule.key + '-title'"
                >
                    <header class="settings-local-zone-card-header">
                        <div class="settings-local-zone-title-wrap">
                            <h4 :id="'local-zone-' + rule.key + '-title'">{{ ruleTitle(rule, index) }}</h4>
                            <span class="settings-local-zone-badge" :class="rule.enabled ? 'is-active' : 'is-inactive'">
                                {{ i18n.t(rule.enabled ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.STATUS.ACTIVE' : 'ADMINCONSOLE.DNS_LOCAL_ZONES.STATUS.INACTIVE') }}
                            </span>
                        </div>
                        <button
                            type="button"
                            class="eb-button eb-button-danger-outline"
                            :aria-label="removeAriaLabel(rule, index)"
                            @click="removeRule(rule)"
                        >
                            {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.REMOVE') }}
                        </button>
                    </header>

                    <div class="settings-local-zone-grid">
                        <label class="settings-switch-row settings-local-zone-enabled">
                            <input v-model="rule.enabled" data-field="enabled" type="checkbox" role="switch" :aria-describedby="'local-zone-' + rule.key + '-enabled-hint'">
                            <span>
                                <span>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ENABLED') }}</span>
                                <span :id="'local-zone-' + rule.key + '-enabled-hint'" class="settings-radio-text">
                                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ENABLED_HINT') }}
                                </span>
                            </span>
                        </label>

                        <div class="settings-field">
                            <label class="settings-field-label" :for="'local-zone-' + rule.key + '-zone'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ZONE') }} *</label>
                            <input
                                :id="'local-zone-' + rule.key + '-zone'"
                                v-model="rule.zone"
                                data-field="zone"
                                class="settings-input"
                                type="text"
                                required
                                autocomplete="off"
                                spellcheck="false"
                                :placeholder="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ZONE_PLACEHOLDER')"
                                :aria-invalid="fieldInvalid(rule, 'zone') ? 'true' : undefined"
                                :aria-describedby="fieldDescriptionIds(rule, 'local-zone-' + rule.key + '-zone-hint')"
                                @input="onZoneInputEvent(rule, $event)"
                            >
                            <span :id="'local-zone-' + rule.key + '-zone-hint'" class="settings-info-text settings-local-zone-hint">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ZONE_HINT') }}
                            </span>
                        </div>

                        <div class="settings-field">
                            <label class="settings-field-label" :for="'local-zone-' + rule.key + '-target'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.TARGET') }} *</label>
                            <input
                                :id="'local-zone-' + rule.key + '-target'"
                                v-model="rule.targetAddress"
                                data-field="target"
                                class="settings-input"
                                type="text"
                                required
                                autocomplete="off"
                                spellcheck="false"
                                :placeholder="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.TARGET_PLACEHOLDER')"
                                :aria-invalid="fieldInvalid(rule, 'targetAddress') ? 'true' : undefined"
                                :aria-describedby="fieldDescriptionIds(rule, 'local-zone-' + rule.key + '-target-hint')"
                                @input="onTargetInputEvent(rule, $event)"
                            >
                            <span :id="'local-zone-' + rule.key + '-target-hint'" class="settings-info-text settings-local-zone-hint">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.TARGET_HINT') }}
                            </span>
                        </div>

                        <div class="settings-field settings-local-zone-port">
                            <label class="settings-field-label" :for="'local-zone-' + rule.key + '-port'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.PORT') }}</label>
                            <input
                                :id="'local-zone-' + rule.key + '-port'"
                                v-model="rule.port"
                                data-field="port"
                                class="settings-input"
                                type="text"
                                inputmode="numeric"
                                autocomplete="off"
                                :aria-invalid="fieldInvalid(rule, 'port') ? 'true' : undefined"
                                :aria-describedby="fieldDescriptionIds(rule, 'local-zone-' + rule.key + '-port-hint')"
                            >
                            <span :id="'local-zone-' + rule.key + '-port-hint'" class="settings-info-text settings-local-zone-hint">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.PORT_HINT') }}
                            </span>
                        </div>

                        <div v-if="showInterface(rule)" class="settings-field">
                            <label class="settings-field-label" :for="'local-zone-' + rule.key + '-interface'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.INTERFACE') }} *</label>
                            <input
                                :id="'local-zone-' + rule.key + '-interface'"
                                v-model="rule.interfaceName"
                                data-field="interface"
                                class="settings-input"
                                type="text"
                                autocomplete="off"
                                spellcheck="false"
                                maxlength="15"
                                :placeholder="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.INTERFACE_PLACEHOLDER')"
                                :aria-invalid="fieldInvalid(rule, 'interfaceName') ? 'true' : undefined"
                                :aria-describedby="fieldDescriptionIds(rule, 'local-zone-' + rule.key + '-interface-hint')"
                            >
                            <span :id="'local-zone-' + rule.key + '-interface-hint'" class="settings-info-text settings-local-zone-hint">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.INTERFACE_HINT') }}
                            </span>
                        </div>

                        <div class="settings-field settings-local-zone-description">
                            <label class="settings-field-label" :for="'local-zone-' + rule.key + '-description'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.DESCRIPTION') }}</label>
                            <input
                                :id="'local-zone-' + rule.key + '-description'"
                                v-model="rule.description"
                                data-field="description"
                                class="settings-input"
                                type="text"
                                maxlength="200"
                                :placeholder="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.DESCRIPTION_PLACEHOLDER')"
                                :aria-invalid="fieldInvalid(rule, 'description') ? 'true' : undefined"
                                :aria-describedby="fieldDescriptionIds(rule, 'local-zone-' + rule.key + '-description-hint')"
                            >
                            <span :id="'local-zone-' + rule.key + '-description-hint'" class="settings-info-text settings-local-zone-hint">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.DESCRIPTION_HINT') }}
                            </span>
                        </div>
                    </div>

                    <fieldset class="settings-local-zone-profile-options">
                        <legend>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.PROFILE_LEGEND') }}</legend>
                        <label class="settings-checkbox">
                            <input
                                v-model="rule.allowTor"
                                data-field="allowTor"
                                type="checkbox"
                                :aria-describedby="'local-zone-' + rule.key + '-allow-tor-hint'"
                            >
                            <span>
                                <span>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ALLOW_TOR') }}</span>
                                <span :id="'local-zone-' + rule.key + '-allow-tor-hint'" class="settings-radio-text">
                                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ALLOW_TOR_HINT') }}
                                </span>
                            </span>
                        </label>
                        <label class="settings-checkbox">
                            <input
                                v-model="rule.allowVpn"
                                data-field="allowVpn"
                                type="checkbox"
                                :aria-describedby="'local-zone-' + rule.key + '-allow-vpn-hint'"
                            >
                            <span>
                                <span>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ALLOW_VPN') }}</span>
                                <span :id="'local-zone-' + rule.key + '-allow-vpn-hint'" class="settings-radio-text">
                                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.RULE.ALLOW_VPN_HINT') }}
                                </span>
                            </span>
                        </label>
                    </fieldset>

                    <div
                        v-if="ruleErrors(rule).length > 0"
                        :id="'local-zone-' + rule.key + '-errors'"
                        class="settings-local-zone-errors"
                        role="alert"
                    >
                        <p v-for="error in ruleErrors(rule)" :key="error.field + ':' + error.code" class="settings-field-error">
                            {{ validationErrorText(error) }}
                        </p>
                    </div>

                    <div class="settings-local-zone-diagnostics">
                        <div class="settings-local-zone-stats" role="group" :aria-label="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.TITLE')">
                            <template v-if="ruleStats(rule)">
                                <span><strong>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.HITS') }}:</strong> {{ ruleStats(rule)?.hits }}</span>
                                <span><strong>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.ERRORS') }}:</strong> {{ ruleStats(rule)?.errors }}</span>
                                <span><strong>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.LATENCY') }}:</strong> {{ statsLatency(ruleStats(rule)) }}</span>
                            </template>
                            <span v-else-if="!ruleIsSaved(rule)" class="settings-muted">
                                {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.UNSAVED') }}
                            </span>
                            <span v-else class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.NO_VALUE') }}</span>
                        </div>
                        <p v-if="ruleStats(rule)?.lastError" class="settings-warning-text settings-local-zone-last-error">
                            {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.STATS.LAST_ERROR') }}:
                            {{ testErrorText(ruleStats(rule)?.lastError) }}
                        </p>
                    </div>

                    <div class="settings-local-zone-test">
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            :id="testButtonId(rule)"
                            :aria-expanded="isTestOpen(rule) ? 'true' : 'false'"
                            :aria-controls="testPanelId(rule)"
                            @click="toggleTest(rule)"
                        >
                            {{ i18n.t(isTestOpen(rule) ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.TEST_CLOSE' : 'ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.TEST') }}
                        </button>
                        <div
                            v-show="isTestOpen(rule)"
                            :id="testPanelId(rule)"
                            class="settings-local-zone-test-panel"
                            role="region"
                            :aria-labelledby="testButtonId(rule)"
                        >
                            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.HINT') }}</p>
                            <div class="settings-local-zone-test-fields">
                                <div class="settings-field">
                                    <label class="settings-field-label" :for="'local-zone-' + rule.key + '-test-name'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NAME') }}</label>
                                    <input
                                        :id="'local-zone-' + rule.key + '-test-name'"
                                        v-model="testStateFor(rule).name"
                                        data-field="testName"
                                        class="settings-input"
                                        type="text"
                                        autocomplete="off"
                                        spellcheck="false"
                                        :placeholder="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NAME_PLACEHOLDER')"
                                        :aria-describedby="'local-zone-' + rule.key + '-test-name-hint'"
                                    >
                                    <span :id="'local-zone-' + rule.key + '-test-name-hint'" class="settings-info-text settings-local-zone-hint">
                                        {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NAME_HINT') }}
                                    </span>
                                </div>
                                <div class="settings-field settings-local-zone-test-type">
                                    <label class="settings-field-label" :for="'local-zone-' + rule.key + '-test-type'">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.TYPE') }}</label>
                                    <select :id="'local-zone-' + rule.key + '-test-type'" v-model="testStateFor(rule).type" data-field="testType" class="settings-select">
                                        <option v-for="queryType in LOCAL_DNS_ZONE_QUERY_TYPES" :key="queryType" :value="queryType">
                                            {{ queryType }}
                                        </option>
                                    </select>
                                </div>
                                <button
                                    type="button"
                                    class="eb-button eb-button-primary"
                                    :disabled="testStateFor(rule).running"
                                    @click="runTest(rule)"
                                >
                                    <span v-if="testStateFor(rule).running" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                                    {{ i18n.t(testStateFor(rule).running ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.TEST_RUNNING' : 'ADMINCONSOLE.DNS_LOCAL_ZONES.ACTION.TEST_RUN') }}
                                </button>
                            </div>
                            <p v-if="testStateFor(rule).error" class="settings-field-error" role="alert">{{ testStateFor(rule).error }}</p>
                            <div
                                v-if="testStateFor(rule).result"
                                class="settings-local-zone-test-result"
                                :class="testStateFor(rule).result?.success ? 'is-success' : 'is-failure'"
                                role="status"
                                aria-live="polite"
                            >
                                <div class="settings-local-zone-result-header">
                                    <h5>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.RESULT_TITLE') }}</h5>
                                    <span
                                        class="settings-local-zone-result-badge"
                                        :class="testStateFor(rule).result?.success ? 'is-success' : 'is-failure'"
                                    >
                                        {{ i18n.t(testStateFor(rule).result?.success ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.SUCCESS' : 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.FAILURE') }}
                                    </span>
                                </div>
                                <div class="settings-definition-grid">
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.STATUS') }}</span>
                                        <span class="settings-value">{{ testStatusText(testStateFor(rule).result) }}</span>
                                    </div>
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.RCODE') }}</span>
                                        <span class="settings-value">{{ rcodeLabel(testStateFor(rule).result) }}</span>
                                    </div>
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.LATENCY') }}</span>
                                        <span class="settings-value">{{ testLatency(testStateFor(rule).result) }}</span>
                                    </div>
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.TARGET') }}</span>
                                        <span class="settings-value">{{ testStateFor(rule).result?.target || i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_VALUE') }}</span>
                                    </div>
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.PROTOCOL') }}</span>
                                        <span class="settings-value">{{ protocolLabel(testStateFor(rule).result?.protocol) }}</span>
                                    </div>
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.QUERY_NAME') }}</span>
                                        <span class="settings-value">{{ testStateFor(rule).result?.name || i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_VALUE') }}</span>
                                    </div>
                                    <div class="settings-label-value">
                                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.QUERY_TYPE') }}</span>
                                        <span class="settings-value">{{ testStateFor(rule).result?.type || i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_VALUE') }}</span>
                                    </div>
                                </div>
                                <p v-if="testStateFor(rule).result?.error" class="settings-field-error">
                                    {{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR') }}:
                                    {{ testErrorText(testStateFor(rule).result?.error) }}
                                </p>
                                <table
                                    v-if="testAnswers(rule).length > 0"
                                    class="settings-table settings-table-compact settings-local-zone-answer-table"
                                    :aria-label="i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ANSWERS')"
                                >
                                    <thead>
                                        <tr>
                                            <th>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ANSWER_NAME') }}</th>
                                            <th>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ANSWER_TYPE') }}</th>
                                            <th>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ANSWER_TTL') }}</th>
                                            <th>{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ANSWER_DATA') }}</th>
                                        </tr>
                                    </thead>
                                    <tbody>
                                        <tr v-for="(answer, answerIndex) in testAnswers(rule)" :key="answerIndex">
                                            <td>{{ answer.name || '-' }}</td>
                                            <td>{{ answer.type || '-' }}</td>
                                            <td>{{ typeof answer.ttl === 'number' ? answer.ttl : '-' }}</td>
                                            <td class="settings-break">{{ answer.data || '-' }}</td>
                                        </tr>
                                    </tbody>
                                </table>
                                <p v-else class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.NO_ANSWERS') }}</p>
                            </div>
                        </div>
                    </div>
                </article>
            </div>
        </template>
    </div>
</template>
