<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import {
    createAnalysisContextStore,
    type AnalysisContextPatch
} from '../../services/analysisContext';
import {
    STATISTICS_VIEWS,
    StatisticsService,
    isStatisticsAborted,
    isStatisticsInactiveError,
    isStatisticsView,
    statisticsErrorKey,
    type AnalysisContextEchoDto,
    type DevicesResponseDto,
    type DnsResponseDto,
    type FirewallResponseDto,
    type HttpsResponseDto,
    type OverviewResponseDto,
    type StatisticsView,
    type SystemResponseDto,
    type VpnTorResponseDto
} from '../../services/statistics';
import AnalysisToolbar, { type AnalysisToolbarDevice } from './AnalysisToolbar.vue';
import DoctorActiveIndicator from '../doctor/DoctorActiveIndicator.vue';
import StatisticsDevicesPanel from './statistics/StatisticsDevicesPanel.vue';
import StatisticsDnsPanel from './statistics/StatisticsDnsPanel.vue';
import StatisticsFirewallPanel from './statistics/StatisticsFirewallPanel.vue';
import StatisticsHttpsPanel from './statistics/StatisticsHttpsPanel.vue';
import StatisticsOverviewPanel from './statistics/StatisticsOverviewPanel.vue';
import StatisticsSystemPanel from './statistics/StatisticsSystemPanel.vue';
import StatisticsVpnTorPanel from './statistics/StatisticsVpnTorPanel.vue';

interface PanelState {
    loading: boolean;
    error: string | null;
    data: unknown;
}

const VIEW_SESSION_KEY = 'eblocker.statistics.view.v1';

const SUBTABS: Array<{ view: StatisticsView; labelKey: string }> = [
    { view: 'overview', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.OVERVIEW' },
    { view: 'devices', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.DEVICES' },
    { view: 'dns', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.DNS' },
    { view: 'firewall', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.FIREWALL' },
    { view: 'https', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.HTTPS' },
    { view: 'vpn-tor', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.VPN_TOR' },
    { view: 'system', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.SYSTEM' }
];

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const contextStore = createAnalysisContextStore({ scope: 'statistics' });
const activeView = ref<StatisticsView>('overview');
const devices = ref<AnalysisToolbarDevice[]>([]);
const gated = ref(false);
const disposed = ref(false);

const panels = reactive<Record<StatisticsView, PanelState>>({
    overview: { loading: false, error: null, data: null },
    devices: { loading: false, error: null, data: null },
    dns: { loading: false, error: null, data: null },
    firewall: { loading: false, error: null, data: null },
    https: { loading: false, error: null, data: null },
    'vpn-tor': { loading: false, error: null, data: null },
    system: { loading: false, error: null, data: null }
});
const controllers: Partial<Record<StatisticsView, AbortController>> = {};

const statisticsService = (ctx as unknown as { statistics?: StatisticsService }).statistics
    || new StatisticsService(ctx.api, ctx.logger);

const developerActive = computed(() => {
    const developer = ctx.developer as unknown as {
        isActive?: () => boolean;
        state?: { active?: boolean };
    } | undefined;
    if (!developer) {
        return true;
    }
    if (typeof developer.isActive === 'function') {
        return developer.isActive();
    }
    const state = developer.state;
    return !state || state.active !== false;
});
const inactive = computed(() => !developerActive.value || gated.value);
const contextKey = computed(() => JSON.stringify(contextStore.context));
const requestedContext = computed(() => contextStore.context);
const anyLoading = computed(() => STATISTICS_VIEWS.some((view) => panels[view].loading));

const activeData = computed<Record<string, unknown> | null>(() => panels[activeView.value].data as Record<string, unknown> | null);
const activeEcho = computed<AnalysisContextEchoDto | null>(() => {
    const active = activeData.value?.context as AnalysisContextEchoDto | undefined;
    if (active) {
        return active;
    }
    for (const view of STATISTICS_VIEWS) {
        const data = panels[view].data as Record<string, unknown> | null;
        if (data?.context) {
            return data.context as AnalysisContextEchoDto;
        }
    }
    return null;
});
const activeDeviceFilter = computed(() => activeData.value?.deviceFilter as { supported?: boolean } | undefined);
const deviceSupported = computed(() => {
    if (activeView.value === 'dns' || activeView.value === 'system') {
        return false;
    }
    return activeDeviceFilter.value?.supported !== false;
});

const overviewData = computed(() => panels.overview.data as OverviewResponseDto | null);
const devicesData = computed(() => panels.devices.data as DevicesResponseDto | null);
const dnsData = computed(() => panels.dns.data as DnsResponseDto | null);
const firewallData = computed(() => panels.firewall.data as FirewallResponseDto | null);
const httpsData = computed(() => panels.https.data as HttpsResponseDto | null);
const vpnTorData = computed(() => panels['vpn-tor'].data as VpnTorResponseDto | null);
const systemData = computed(() => panels.system.data as SystemResponseDto | null);

function parseQueryString(queryString: string): Record<string, string> {
    const result: Record<string, string> = {};
    if (!queryString) {
        return result;
    }
    queryString.split('&').forEach((pair) => {
        if (!pair) {
            return;
        }
        const index = pair.indexOf('=');
        const rawKey = index === -1 ? pair : pair.slice(0, index);
        const rawValue = index === -1 ? '' : pair.slice(index + 1);
        try {
            result[decodeURIComponent(rawKey.replace(/\+/g, ' '))] =
                decodeURIComponent(rawValue.replace(/\+/g, ' '));
        } catch (e) {
            result[rawKey] = rawValue;
        }
    });
    return result;
}

function locationQueryFromHash(): Record<string, string> {
    if (typeof window === 'undefined') {
        return {};
    }
    const hash = window.location.hash || '';
    const index = hash.indexOf('?');
    if (index !== -1) {
        return parseQueryString(hash.slice(index + 1));
    }
    return {};
}

function developerHashOwnsQuery(): boolean {
    if (typeof window === 'undefined') {
        return false;
    }
    const hash = window.location.hash || '';
    return hash.length > 0 && /^#!?\/developer(?:\/)?(?:\?|$)/.test(hash);
}

function routeQuery(): Record<string, string> {
    // history.replaceState updates the hash without updating router.current.
    // When the developer route is present in the hash, the hash is the single
    // source of truth; merging the stale router query would resurrect params
    // removed from the URL (e.g. cleared device filters or replaced ranges).
    if (developerHashOwnsQuery()) {
        return locationQueryFromHash();
    }
    const current = ctx.router?.current?.value;
    const paramsQuery = current && current.params && typeof current.params.query === 'object'
        ? current.params.query as Record<string, string>
        : {};
    const directQuery = current && current.query && typeof current.query === 'object'
        ? current.query as Record<string, string>
        : {};
    return { ...paramsQuery, ...directQuery };
}

function writeLocationQuery(patch: Record<string, string | null>): void {
    if (typeof window === 'undefined') {
        return;
    }
    const location = window.location;
    const hash = location.hash || '';
    const queryIndex = hash.indexOf('?');
    const hashPath = queryIndex === -1 ? hash : hash.slice(0, queryIndex);
    const query = locationQueryFromHash();
    Object.keys(patch).forEach((key) => {
        const value = patch[key];
        if (value === null || value === undefined || value === '') {
            delete query[key];
        } else {
            query[key] = String(value);
        }
    });
    const qs = Object.keys(query)
        .filter((key) => query[key] !== undefined && query[key] !== null && query[key] !== '')
        .map((key) => encodeURIComponent(key) + '=' + encodeURIComponent(query[key]))
        .join('&');
    const nextHash = (hashPath || '#!/developer') + (qs ? '?' + qs : '');
    window.history.replaceState(null, '', location.pathname + location.search + nextHash);
}

function storedView(): StatisticsView | undefined {
    try {
        const value = typeof sessionStorage !== 'undefined' ? sessionStorage.getItem(VIEW_SESSION_KEY) : null;
        return isStatisticsView(value) ? value : undefined;
    } catch (e) {
        return undefined;
    }
}

function rememberView(view: StatisticsView): void {
    try {
        if (typeof sessionStorage !== 'undefined') {
            sessionStorage.setItem(VIEW_SESSION_KEY, view);
        }
    } catch (e) {
        // sessionStorage may be unavailable
    }
}

function syncUrl(view: StatisticsView = activeView.value): void {
    writeLocationQuery({ tab: 'statistics', view });
    contextStore.writeUrl();
}

function selectView(view: StatisticsView): void {
    if (!isStatisticsView(view)) {
        return;
    }
    activeView.value = view;
    rememberView(view);
    syncUrl(view);
    void nextTick(() => {
        const element = document.getElementById('statistics-subtab-' + view);
        if (element instanceof HTMLElement && document.activeElement && document.activeElement.getAttribute('role') === 'tab') {
            element.focus();
        }
    });
}

function onSubtabKeydown(event: KeyboardEvent, view: StatisticsView): void {
    const index = SUBTABS.findIndex((entry) => entry.view === view);
    let nextIndex = index;
    if (event.key === 'ArrowRight') {
        nextIndex = (index + 1) % SUBTABS.length;
    } else if (event.key === 'ArrowLeft') {
        nextIndex = (index - 1 + SUBTABS.length) % SUBTABS.length;
    } else if (event.key === 'Home') {
        nextIndex = 0;
    } else if (event.key === 'End') {
        nextIndex = SUBTABS.length - 1;
    } else {
        return;
    }
    event.preventDefault();
    const nextView = SUBTABS[nextIndex].view;
    activeView.value = nextView;
    rememberView(nextView);
    syncUrl(nextView);
    void nextTick(() => {
        const element = document.getElementById('statistics-subtab-' + nextView);
        if (element instanceof HTMLElement) {
            element.focus();
        }
    });
}

function abortAll(): void {
    (Object.keys(controllers) as StatisticsView[]).forEach((view) => {
        controllers[view]?.abort();
        delete controllers[view];
    });
}

async function loadPanel(view: StatisticsView): Promise<void> {
    if (disposed.value || inactive.value) {
        return;
    }
    controllers[view]?.abort();
    const controller = new AbortController();
    controllers[view] = controller;
    const state = panels[view];
    state.loading = true;
    state.error = null;
    try {
        const response = await statisticsService.getPanel(view, contextStore.context, controller.signal);
        if (disposed.value || controller.signal.aborted) {
            return;
        }
        state.data = response.data;
        state.loading = false;
    } catch (error) {
        if (disposed.value || controller.signal.aborted || isStatisticsAborted(error)) {
            return;
        }
        if (isStatisticsInactiveError(error)) {
            markInactive();
            return;
        }
        state.error = statisticsErrorKey(error);
        state.loading = false;
    } finally {
        if (controllers[view] === controller) {
            delete controllers[view];
        }
    }
}

function loadAll(): void {
    if (disposed.value || inactive.value) {
        return;
    }
    STATISTICS_VIEWS.forEach((view) => {
        void loadPanel(view);
    });
}

function retryPanel(view: StatisticsView): void {
    void loadPanel(view);
}

function clearPanelData(): void {
    STATISTICS_VIEWS.forEach((view) => {
        panels[view].data = null;
        panels[view].error = null;
        panels[view].loading = false;
    });
}

function refreshAll(): void {
    if (inactive.value) {
        return;
    }
    void loadDevices();
    loadAll();
}

function refreshActive(): void {
    if (inactive.value) {
        return;
    }
    const view = activeView.value;
    if (panels[view].loading) {
        return;
    }
    void loadPanel(view);
}

function markInactive(): void {
    gated.value = true;
    abortAll();
    clearPanelData();
    const developer = ctx.developer as unknown as { state?: { active?: boolean } } | undefined;
    if (developer?.state && developer.state.active !== false) {
        developer.state.active = false;
    }
}

function updateContext(patch: AnalysisContextPatch): void {
    contextStore.update(patch);
}

function resetContext(): void {
    contextStore.reset();
    syncUrl(activeView.value);
}

async function loadDevices(): Promise<void> {
    const deviceService = (ctx as unknown as {
        device?: { getAll?: (reload?: boolean) => Promise<{ data?: unknown[] }> };
    }).device;
    if (!deviceService || typeof deviceService.getAll !== 'function') {
        return;
    }
    try {
        const response = await deviceService.getAll();
        const list = Array.isArray(response?.data) ? response.data : [];
        devices.value = list.map((entry) => {
            const record = entry as Record<string, unknown>;
            const id = String(record.id ?? '');
            const name = typeof record.name === 'string' && record.name.length > 0 ? record.name : id;
            const ips = Array.isArray(record.ipAddresses)
                ? record.ipAddresses.filter((ip): ip is string => typeof ip === 'string')
                : [];
            return { id, name, ips };
        }).filter((entry) => entry.id.length > 0)
            .sort((a, b) => a.name.localeCompare(b.name));
    } catch (e) {
        devices.value = [];
    }
}

function onWindowFocus(): void {
    if (disposed.value || inactive.value || anyLoading.value) {
        return;
    }
    if (typeof document !== 'undefined' && document.hidden) {
        return;
    }
    refreshActive();
}

function onHashChange(): void {
    if (disposed.value) {
        return;
    }
    const hash = typeof window !== 'undefined' ? (window.location.hash || '') : '';
    if (!hash.includes('developer')) {
        return;
    }
    const query = routeQuery();
    if (isStatisticsView(query.view) && query.view !== activeView.value) {
        activeView.value = query.view;
        rememberView(query.view);
    }
    contextStore.hydrateFromQuery(query, 'statistics');
    syncUrl(activeView.value);
}

let lastContextKey: string | null = null;
watch(contextKey, (next) => {
    if (disposed.value || inactive.value) {
        return;
    }
    if (lastContextKey === null) {
        lastContextKey = next;
        return;
    }
    if (next === lastContextKey) {
        return;
    }
    lastContextKey = next;
    abortAll();
    clearPanelData();
    loadAll();
});

watch(inactive, (value) => {
    if (value) {
        abortAll();
        clearPanelData();
    } else if (!disposed.value) {
        void loadDevices();
        loadAll();
    }
});

onMounted(() => {
    const query = routeQuery();
    contextStore.hydrateFromQuery(query, 'statistics');
    lastContextKey = contextKey.value;
    const initialView = isStatisticsView(query.view) ? query.view : (storedView() || 'overview');
    activeView.value = initialView;
    rememberView(initialView);
    syncUrl(initialView);
    window.addEventListener('focus', onWindowFocus);
    window.addEventListener('hashchange', onHashChange);
    void loadDevices();
    if (!inactive.value) {
        loadAll();
    }
});

onBeforeUnmount(() => {
    disposed.value = true;
    abortAll();
    window.removeEventListener('focus', onWindowFocus);
    window.removeEventListener('hashchange', onHashChange);
});
</script>

<template>
    <div class="settings-statistics-hub">
        <div v-if="inactive" class="config-frame settings-statistics-gating" data-statistics-inactive>
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.GATING.TITLE') }}</h4>
            <div class="settings-warning-banner settings-statistics-gating-alert" role="alert">
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.GATING.TEXT') }}</p>
            </div>
        </div>
        <template v-else>
            <div class="settings-tabs settings-statistics-subtabs" role="tablist" :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.ARIA_LABEL')">
                <button
                    v-for="entry in SUBTABS"
                    :id="'statistics-subtab-' + entry.view"
                    :key="entry.view"
                    type="button"
                    role="tab"
                    class="settings-tab settings-statistics-subtab"
                    :class="{ 'is-active': activeView === entry.view }"
                    :aria-selected="activeView === entry.view ? 'true' : 'false'"
                    :aria-controls="'statistics-panel-' + entry.view"
                    :tabindex="activeView === entry.view ? 0 : -1"
                    @click="selectView(entry.view)"
                    @keydown="onSubtabKeydown($event, entry.view)"
                >
                    {{ i18n.t(entry.labelKey) }}
                </button>
            </div>

            <DoctorActiveIndicator />

            <AnalysisToolbar
                :context="requestedContext"
                :unsupported="contextStore.unsupported"
                :echo="activeEcho"
                :devices="devices"
                :view="activeView"
                :device-supported="deviceSupported"
                :refreshing="anyLoading"
                @update="updateContext"
                @reset="resetContext"
                @refresh="refreshAll"
            />

            <div
                v-if="activeView === 'overview'"
                id="statistics-panel-overview"
                role="tabpanel"
                aria-labelledby="statistics-subtab-overview"
                tabindex="0"
            >
                <StatisticsOverviewPanel
                    :data="overviewData"
                    :requested-context="requestedContext"
                    :loading="panels.overview.loading"
                    :error="panels.overview.error"
                    @retry="retryPanel('overview')"
                    @navigate="selectView"
                />
            </div>
            <div
                v-else-if="activeView === 'devices'"
                id="statistics-panel-devices"
                role="tabpanel"
                aria-labelledby="statistics-subtab-devices"
                tabindex="0"
            >
                <StatisticsDevicesPanel
                    :data="devicesData"
                    :requested-context="requestedContext"
                    :loading="panels.devices.loading"
                    :error="panels.devices.error"
                    @retry="retryPanel('devices')"
                />
            </div>
            <div
                v-else-if="activeView === 'dns'"
                id="statistics-panel-dns"
                role="tabpanel"
                aria-labelledby="statistics-subtab-dns"
                tabindex="0"
            >
                <StatisticsDnsPanel
                    :data="dnsData"
                    :requested-context="requestedContext"
                    :loading="panels.dns.loading"
                    :error="panels.dns.error"
                    @retry="retryPanel('dns')"
                />
            </div>
            <div
                v-else-if="activeView === 'firewall'"
                id="statistics-panel-firewall"
                role="tabpanel"
                aria-labelledby="statistics-subtab-firewall"
                tabindex="0"
            >
                <StatisticsFirewallPanel
                    :data="firewallData"
                    :requested-context="requestedContext"
                    :loading="panels.firewall.loading"
                    :error="panels.firewall.error"
                    @retry="retryPanel('firewall')"
                />
            </div>
            <div
                v-else-if="activeView === 'https'"
                id="statistics-panel-https"
                role="tabpanel"
                aria-labelledby="statistics-subtab-https"
                tabindex="0"
            >
                <StatisticsHttpsPanel
                    :data="httpsData"
                    :requested-context="requestedContext"
                    :loading="panels.https.loading"
                    :error="panels.https.error"
                    @retry="retryPanel('https')"
                />
            </div>
            <div
                v-else-if="activeView === 'vpn-tor'"
                id="statistics-panel-vpn-tor"
                role="tabpanel"
                aria-labelledby="statistics-subtab-vpn-tor"
                tabindex="0"
            >
                <StatisticsVpnTorPanel
                    :data="vpnTorData"
                    :requested-context="requestedContext"
                    :loading="panels['vpn-tor'].loading"
                    :error="panels['vpn-tor'].error"
                    :live-tor-status="!inactive"
                    :developer-active="!inactive"
                    @retry="retryPanel('vpn-tor')"
                />
            </div>
            <div
                v-else
                id="statistics-panel-system"
                role="tabpanel"
                aria-labelledby="statistics-subtab-system"
                tabindex="0"
            >
                <StatisticsSystemPanel
                    :data="systemData"
                    :requested-context="requestedContext"
                    :loading="panels.system.loading"
                    :error="panels.system.error"
                    @retry="retryPanel('system')"
                />
            </div>
        </template>
    </div>
</template>
