<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import type { DeviceData } from '../../types';
import {
    canonicalizeWireGuardProviderAddress,
    canonicalizeWireGuardProviderDnsServer,
    DEVELOPER_ERROR_PREFIX,
    formatDeveloperBytes,
    formatDeveloperUptime,
    isValidWireGuardProviderKey,
    normalizeWireGuardEndpointHost,
    normalizeWireGuardProviderDnsMode,
    normalizeWireGuardProviderRoutingMode,
    parseWireGuardProviderRoutingMode,
    validateWireGuardProviderCustomRoutes,
    wireGuardProviderCheckLabelKey,
    wireGuardProviderEffectiveAllowedIps,
    wireGuardProviderEffectiveMtu,
    wireGuardProviderErrorInfo,
    wireGuardProviderFieldErrorKey,
    wireGuardProviderImportWarningKey,
    wireGuardProviderTextBytes,
    WIREGUARD_PROVIDER_DEFAULT_MTU_IPV4,
    WIREGUARD_PROVIDER_DEFAULT_MTU_IPV6,
    WIREGUARD_PROVIDER_DNS_MODES,
    WIREGUARD_PROVIDER_KEY_PATTERN,
    WIREGUARD_PROVIDER_MAX_ADDRESSES,
    WIREGUARD_PROVIDER_MAX_BODY_BYTES,
    WIREGUARD_PROVIDER_MAX_DESCRIPTION_LENGTH,
    WIREGUARD_PROVIDER_MAX_DNS_SERVERS,
    WIREGUARD_PROVIDER_MAX_MTU,
    WIREGUARD_PROVIDER_MAX_NAME_LENGTH,
    WIREGUARD_PROVIDER_MAX_PEERS,
    WIREGUARD_PROVIDER_MIN_MTU,
    WIREGUARD_PROVIDER_ROUTING_MODES,
    WIREGUARD_PROVIDER_SECRET_MASK,
    WIREGUARD_PROVIDER_STATES,
    type WireGuardPreflightCheck,
    type WireGuardProviderDeviceConflict,
    type WireGuardProviderDnsMode,
    type WireGuardProviderErrorInfo,
    type WireGuardProviderFieldError,
    type WireGuardProviderImportResult,
    type WireGuardProviderPreflightReport,
    type WireGuardProviderProfile,
    type WireGuardProviderProfileInput,
    type WireGuardProviderReasonDetail,
    type WireGuardProviderRoutingMode,
    type WireGuardProviderStatus
} from '../../services/developer';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const KEY = 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.';
const INACTIVE_KEY = DEVELOPER_ERROR_PREFIX + 'INACTIVE';
const POLL_INTERVAL_MS = 5000;

interface PeerDraft {
    publicKey: string;
    endpoint: string;
    port: string;
    persistentKeepalive: string;
    presharedKey: string;
    clearPresharedKey: boolean;
    hasExistingPresharedKey: boolean;
}

interface ProviderFormDraft {
    name: string;
    description: string;
    privateKey: string;
    addressesText: string;
    dnsMode: WireGuardProviderDnsMode;
    dnsServersText: string;
    mtuText: string;
    routingMode: WireGuardProviderRoutingMode;
    customAllowedIpsText: string;
    killSwitch: boolean;
    acceptDnsLeak: boolean;
    editingDeviceIds: string[];
    existingHasPrivateKey: boolean;
    existingPublicKey: string;
    peers: PeerDraft[];
}

type FormMode = 'create' | 'edit';

function emptyPeer(): PeerDraft {
    return {
        publicKey: '',
        endpoint: '',
        port: '51820',
        persistentKeepalive: '25',
        presharedKey: '',
        clearPresharedKey: false,
        hasExistingPresharedKey: false
    };
}

function emptyForm(): ProviderFormDraft {
    return {
        name: '',
        description: '',
        privateKey: '',
        addressesText: '',
        dnsMode: 'PROFILE',
        dnsServersText: '',
        mtuText: '',
        routingMode: 'FULL_TUNNEL',
        customAllowedIpsText: '',
        killSwitch: true,
        acceptDnsLeak: false,
        editingDeviceIds: [],
        existingHasPrivateKey: false,
        existingPublicKey: '',
        peers: [emptyPeer()]
    };
}

const gated = ref(false);
const initialized = ref(false);
let initializing = false;
let disposed = false;
let pollTimer: number | undefined;
let statusRequestSeq = 0;
let statusReloadQueued = false;
let statusQueuedNonSilent = false;
let statusWaiters: Array<() => void> = [];
let profilesRequestSeq = 0;
let profilesReloadQueued = false;
let profilesQueuedNonSilent = false;
let profilesWaiters: Array<() => void> = [];
let devicesRequestSeq = 0;
let devicesReloadQueued = false;
let devicesQueuedNonSilent = false;
let devicesQueuedReload = false;
let devicesWaiters: Array<() => void> = [];
const refreshing = ref(false);

const developerActive = computed(() => {
    const developer = ctx.developer;
    if (typeof developer.isActive === 'function') {
        return developer.isActive();
    }
    const state = developer.state;
    return !state || state.active !== false;
});
const isDeveloperInactive = computed(() => !developerActive.value || gated.value);

const gatingAlert = ref<HTMLElement | null>(null);
const statusHeading = ref<HTMLElement | null>(null);
const statusAlert = ref<HTMLElement | null>(null);
const profilesHeading = ref<HTMLElement | null>(null);
const profilesAlert = ref<HTMLElement | null>(null);
const profileNoticeRef = ref<HTMLElement | null>(null);
const profileErrorRef = ref<HTMLElement | null>(null);
const formHeading = ref<HTMLElement | null>(null);
const formAlert = ref<HTMLElement | null>(null);
const importHeading = ref<HTMLElement | null>(null);
const importAlert = ref<HTMLElement | null>(null);
const importResultRef = ref<HTMLElement | null>(null);
const preflightHeading = ref<HTMLElement | null>(null);
const preflightAlert = ref<HTMLElement | null>(null);
const devicesAlertRef = ref<HTMLElement | null>(null);
const devicesLoadAlertRef = ref<HTMLElement | null>(null);
const devicesConflictRef = ref<HTMLElement | null>(null);
const devicesNoticeRef = ref<HTMLElement | null>(null);
const resetAlert = ref<HTMLElement | null>(null);
const resetNoticeRef = ref<HTMLElement | null>(null);
const qrHeading = ref<HTMLElement | null>(null);
let qrReturnFocusId = '';

const status = ref<WireGuardProviderStatus | null>(null);
const statusLoading = ref(false);
const statusLoaded = ref(false);
const statusError = ref<WireGuardProviderErrorInfo | null>(null);

const profiles = ref<WireGuardProviderProfile[]>([]);
const profilesLoading = ref(false);
const profilesLoaded = ref(false);
const profilesError = ref<WireGuardProviderErrorInfo | null>(null);
const profileBusy = ref<Record<number, string>>({});
const profileNotice = ref<{ profileId?: number; key: string; params: Record<string, unknown> } | null>(null);
const profileError = ref<{ profileId?: number; info: WireGuardProviderErrorInfo } | null>(null);

const trackedDevices = ref<DeviceData[]>([]);
const devicesLoaded = ref(false);
const devicesLoading = ref(false);
const devicesLoadError = ref<WireGuardProviderErrorInfo | null>(null);

const formOpen = ref(false);
const formMode = ref<FormMode>('create');
const formProfileId = ref<number | null>(null);
const form = ref<ProviderFormDraft>(emptyForm());
const formBusy = ref(false);
const formError = ref<WireGuardProviderErrorInfo | null>(null);
const formFieldErrors = ref<Record<string, string>>({});
const formBackendErrors = ref<string[]>([]);

const importOpen = ref(false);
const importText = ref('');
const importName = ref('');
const importBusy = ref('');
const importResult = ref<WireGuardProviderImportResult | null>(null);
const importError = ref<WireGuardProviderErrorInfo | null>(null);
const importFileError = ref('');
const importPreviewedText = ref('');

const preflightProfileId = ref<number | null>(null);
const preflightReport = ref<WireGuardProviderPreflightReport | null>(null);
const preflightLoading = ref(false);
const preflightError = ref<WireGuardProviderErrorInfo | null>(null);

const devicesProfileId = ref<number | null>(null);
const devicesSelection = ref<string[]>([]);
const devicesBusy = ref(false);
const devicesError = ref<WireGuardProviderErrorInfo | null>(null);
const devicesNotice = ref('');
const devicesConflict = ref<WireGuardProviderDeviceConflict[] | null>(null);
const devicesConflictError = ref<WireGuardProviderErrorInfo | null>(null);

const profileConfigBusy = ref<Record<number, string>>({});
const resetBusy = ref(false);
const resetError = ref<WireGuardProviderErrorInfo | null>(null);
const resetNotice = ref('');
const qr = ref<{ profileId: number; profileName: string; filename: string; url: string } | null>(null);

function focusRef(target: { value: HTMLElement | null }): void {
    void nextTick(() => {
        if (target.value && typeof target.value.focus === 'function') {
            target.value.focus();
        }
    });
}

function focusPreflightHeading(): void {
    focusRef(preflightHeading);
}

function t(key: string, params: Record<string, unknown> = {}): string {
    return i18n.t(key, params);
}

function localErrorInfo(
    key: string,
    params: Record<string, unknown> = {},
    extra: Partial<WireGuardProviderErrorInfo> = {}
): WireGuardProviderErrorInfo {
    return { key, params, errors: [], conflicts: [], ...extra };
}

function errorText(info: WireGuardProviderErrorInfo | null): string {
    if (!info) {
        return '';
    }
    return t(info.key, info.params || {});
}

function errorDetailText(info: WireGuardProviderErrorInfo | null): string {
    if (!info || !info.reasonDetail) {
        return '';
    }
    const detail: WireGuardProviderReasonDetail = info.reasonDetail;
    const params: Record<string, unknown> = { ...(detail.params || {}) };
    if (detail.checkKey) {
        params.check = t(detail.checkKey);
    }
    return t(detail.key, params);
}

function fieldError(field: string): string {
    return formFieldErrors.value[field] || '';
}

function hasFieldError(field: string): boolean {
    return Boolean(formFieldErrors.value[field]);
}

function yesNo(value: unknown): string {
    if (typeof value !== 'boolean') {
        return t(KEY + 'COMMON.NOT_AVAILABLE');
    }
    return t(value ? KEY + 'COMMON.YES' : KEY + 'COMMON.NO');
}

function stateLabel(state: unknown): string {
    if (typeof state !== 'string' || state.trim().length === 0) {
        return '—';
    }
    const normalized = state.trim().toUpperCase();
    if (WIREGUARD_PROVIDER_STATES.indexOf(normalized as any) !== -1) {
        return t(KEY + 'STATE.' + normalized);
    }
    return state.trim();
}

function stateSymbol(state: unknown): string {
    switch (typeof state === 'string' ? state.trim().toUpperCase() : '') {
    case 'DISABLED':
        return '○';
    case 'STARTING':
        return '…';
    case 'CONNECTED':
        return '●';
    case 'DEGRADED':
        return '!';
    case 'SWITCHING':
        return '⇄';
    case 'ERROR':
        return '✕';
    case 'STOPPING':
        return '…';
    default:
        return '·';
    }
}

function stateClass(state: unknown): string {
    const normalized = typeof state === 'string' ? state.trim().toLowerCase() : '';
    return WIREGUARD_PROVIDER_STATES.indexOf(normalized.toUpperCase() as any) !== -1
        ? 'is-' + normalized
        : 'is-unknown';
}

function routingModeLabel(mode: unknown): string {
    const parsed = parseWireGuardProviderRoutingMode(mode);
    if (parsed) {
        return t(KEY + 'ROUTING_MODE.' + parsed);
    }
    return typeof mode === 'string' && mode.trim().length > 0 ? mode.trim() : '—';
}

function dnsModeLabel(mode: unknown): string {
    if (typeof mode !== 'string' || mode.trim().length === 0) {
        return '—';
    }
    const normalized = mode.trim().toUpperCase();
    if (normalized === 'PROFILE') {
        return t(KEY + 'DNS_MODE.PROFILE');
    }
    if (normalized === 'DEFAULT') {
        return t(KEY + 'DNS_MODE.DEFAULT');
    }
    return mode.trim();
}

function formatList(values: string[] | undefined, separator: string = ', '): string {
    if (!Array.isArray(values) || values.length === 0) {
        return '—';
    }
    return values.join(separator);
}

function profileDisplayName(profile: WireGuardProviderProfile | null | undefined): string {
    if (!profile) {
        return t(KEY + 'COMMON.NOT_AVAILABLE');
    }
    const name = typeof profile.name === 'string' ? profile.name.trim() : '';
    return name.length > 0 ? name : t(KEY + 'PROFILES.UNNAMED', { id: profile.id });
}

function deviceLabel(deviceId: string): string {
    const device = trackedDevices.value.find((entry) => entry.id === deviceId);
    const name = device && typeof device.name === 'string' ? device.name.trim() : '';
    return name.length > 0 ? name : deviceId;
}

function formatDeviceIds(ids: string[] | undefined): string {
    if (!Array.isArray(ids) || ids.length === 0) {
        return t(KEY + 'COMMON.NONE');
    }
    return ids.map(deviceLabel).join(', ');
}

function deviceOptionName(device: DeviceData): string {
    const name = typeof device.name === 'string' ? device.name.trim() : '';
    return name.length > 0 ? name : String(device.id || '');
}

function deviceOptionIp(device: DeviceData): string {
    if (typeof device.displayIpAddresses === 'string' && device.displayIpAddresses.length > 0) {
        return device.displayIpAddresses;
    }
    return Array.isArray(device.ipAddresses) ? device.ipAddresses.join(', ') : '';
}

function conflictReasonLabel(reason: unknown): string {
    const normalized = typeof reason === 'string' ? reason.trim().toUpperCase() : '';
    if (normalized === 'TOR' || normalized === 'VPN_CONNECT' || normalized === 'WIREGUARD_PROVIDER') {
        return t(KEY + 'DEVICES.REASON_' + normalized);
    }
    return t(KEY + 'DEVICES.REASON_UNKNOWN');
}

const LAST_ERROR_KEYS: Record<string, string> = {
    handshake_stale: 'STATUS.LAST_ERRORS.HANDSHAKE_STALE',
    interface_missing: 'STATUS.LAST_ERRORS.INTERFACE_MISSING',
    disable_failed: 'STATUS.LAST_ERRORS.DISABLE_FAILED',
    profile_restart_failed: 'STATUS.LAST_ERRORS.PROFILE_RESTART_FAILED',
    wireguard_server_active: 'STATUS.LAST_ERRORS.WIREGUARD_SERVER_ACTIVE',
    fwmark_exhausted: 'REASON.FWMARK_EXHAUSTED',
    firewall_failed: 'REASON.FIREWALL_FAILED',
    helper_up_failed: 'REASON.HELPER_UP_FAILED',
    route_failed: 'REASON.ROUTE_FAILED',
    squid_failed: 'REASON.SQUID_FAILED',
    probe_failed: 'REASON.PROBE_FAILED',
    dns_failed: 'REASON.DNS_FAILED',
    interrupted: 'REASON.INTERRUPTED',
    enable_failed: 'REASON.ENABLE_FAILED',
    handshake_timeout: 'REASON.HANDSHAKE_TIMEOUT',
    profile_switch_failed: 'REASON.PROFILE_SWITCH_FAILED'
};

function lastErrorDisplay(code: string | null | undefined): string {
    if (typeof code !== 'string' || code.trim().length === 0) {
        return '';
    }
    const mapped = LAST_ERROR_KEYS[code.trim()];
    if (mapped) {
        return t(KEY + mapped);
    }
    return t(KEY + 'STATUS.LAST_ERRORS.UNKNOWN');
}

const statusState = computed(() => status.value ? status.value.state : '');

const transitionActive = computed(() => {
    const current = statusState.value;
    return current === 'STARTING' || current === 'SWITCHING' || current === 'STOPPING';
});

const serverModeActive = computed(() => {
    const mode = status.value ? status.value.serverMode : null;
    return typeof mode === 'string' && mode.trim().length > 0 && mode.trim().toUpperCase() !== 'AUS';
});

const lastErrorText = computed(() => lastErrorDisplay(status.value ? status.value.lastError : null));

const resolvedEndpointText = computed(() => {
    const current = status.value;
    if (!current) {
        return '—';
    }
    const ip = typeof current.endpointResolvedIp === 'string' ? current.endpointResolvedIp : '';
    const port = current.endpointPort;
    if (ip.length === 0 && port == null) {
        return '—';
    }
    const formatted = ip.indexOf(':') >= 0 ? '[' + ip + ']' : ip;
    if (port == null) {
        return formatted || '—';
    }
    return (formatted || '—') + ':' + port;
});

const endpointHostText = computed(() => {
    const host = status.value ? status.value.endpointHost : null;
    return typeof host === 'string' && host.length > 0 ? host : '—';
});

const handshakeAgeText = computed(() => {
    const current = status.value;
    if (!current) {
        return '—';
    }
    if (typeof current.latestHandshakeAgeSeconds === 'number') {
        return formatDeveloperUptime(current.latestHandshakeAgeSeconds);
    }
    return t(KEY + 'STATUS.NO_HANDSHAKE');
});

const rxText = computed(() => {
    const value = status.value ? status.value.rxBytes : undefined;
    return typeof value === 'number' ? formatDeveloperBytes(value) : '—';
});

const txText = computed(() => {
    const value = status.value ? status.value.txBytes : undefined;
    return typeof value === 'number' ? formatDeveloperBytes(value) : '—';
});

const retryInText = computed(() => {
    const value = status.value ? status.value.retryInSeconds : null;
    if (typeof value === 'number') {
        return t(KEY + 'STATUS.RETRY_SECONDS', { seconds: value });
    }
    return t(KEY + 'STATUS.RETRY_NONE');
});

const retryAttemptText = computed(() => {
    const value = status.value ? status.value.retryAttempt : undefined;
    return typeof value === 'number' ? String(value) : '—';
});

const showRetryWarning = computed(() => {
    const current = status.value;
    if (!current) {
        return false;
    }
    return typeof current.retryInSeconds === 'number'
        || (typeof current.retryAttempt === 'number' && current.retryAttempt > 0);
});

const guardActiveText = computed(() => yesNo(status.value ? status.value.guardActive : undefined));

const capabilitiesText = computed(() => {
    const caps = status.value ? status.value.capabilities : undefined;
    if (!caps) {
        return '—';
    }
    const parts: string[] = [];
    const labels: Array<[string, boolean | undefined]> = [
        ['CAP.IPV4', caps.ipv4Tunnel],
        ['CAP.IPV6', caps.ipv6Tunnel],
        ['CAP.DNS', caps.dnsResolver],
        ['CAP.DNS_LEAK', caps.dnsLeakValidation],
        ['CAP.KILL_SWITCH', caps.killSwitchPolicy],
        ['CAP.RETRY', caps.degradedRetry],
        ['CAP.SWITCHING', caps.profileSwitching],
        ['CAP.DEVICES', caps.deviceAssignment],
        ['CAP.EXPORT', caps.clientConfigExport]
    ];
    labels.forEach(([key, value]) => {
        if (value === true) {
            parts.push(t(KEY + key));
        }
    });
    if (parts.length === 0) {
        return t(KEY + 'CAP.NONE');
    }
    return parts.join(', ');
});

const helperText = computed(() => {
    const helper = status.value ? status.value.helper : null;
    if (!helper) {
        return t(KEY + 'STATUS.HELPER_UNAVAILABLE');
    }
    return t(KEY + 'STATUS.HELPER_SUMMARY', {
        iface: helper.iface || 'wg1',
        wg: helper.wg || '—',
        peers: typeof helper.peers === 'number' ? helper.peers : '—',
        module: yesNo(helper.moduleAvailable),
        tools: yesNo(helper.toolsAvailable)
    });
});

const activeProfile = computed(() => {
    const current = status.value;
    if (!current || current.activeProfileId == null) {
        return null;
    }
    return profiles.value.find((profile) => profile.id === current.activeProfileId) || null;
});

const activeProfileText = computed(() => {
    const current = status.value;
    if (!current || current.activeProfileId == null) {
        return '—';
    }
    const name = typeof current.activeProfileName === 'string' && current.activeProfileName.trim().length > 0
        ? current.activeProfileName.trim()
        : (activeProfile.value ? profileDisplayName(activeProfile.value) : '');
    return name.length > 0 ? name + ' (#' + current.activeProfileId + ')' : '#' + current.activeProfileId;
});

const preflightProfile = computed(() => {
    if (preflightProfileId.value == null) {
        return null;
    }
    return profiles.value.find((profile) => profile.id === preflightProfileId.value) || null;
});

const preflightSummaryText = computed(() => {
    const report = preflightReport.value;
    if (!report) {
        return '';
    }
    if (report.blocked) {
        return t(KEY + 'PREFLIGHT.RESULT_BLOCKED');
    }
    if ((report.warnings || 0) > 0 || report.requiresConfirmation) {
        return t(KEY + 'PREFLIGHT.RESULT_WARNINGS', { count: report.warnings || 0 });
    }
    return t(KEY + 'PREFLIGHT.RESULT_PASSED');
});

const preflightSummaryClass = computed(() => {
    const report = preflightReport.value;
    if (!report) {
        return '';
    }
    if (report.blocked) {
        return 'settings-field-error';
    }
    if ((report.warnings || 0) > 0 || report.requiresConfirmation) {
        return 'settings-warning-text';
    }
    return 'settings-success-text';
});

const importCanCommit = computed(() => {
    return importResult.value !== null && importResult.value.valid === true
        && importPreviewedText.value === importText.value
        && importBusy.value === ''
        && !isDeveloperInactive.value;
});

const formEffectiveMtuPreview = computed(() => {
    const addresses = splitList(form.value.addressesText)
        .map((entry) => canonicalizeWireGuardProviderAddress(entry))
        .filter((entry): entry is string => entry !== null);
    const custom = form.value.routingMode === 'CUSTOM'
        ? validateWireGuardProviderCustomRoutes(splitList(form.value.customAllowedIpsText))
        : null;
    const customEntries = custom && custom.ok ? custom.entries : splitList(form.value.customAllowedIpsText);
    const mtuTrim = String(form.value.mtuText ?? '').trim();
    const configured = /^\d+$/.test(mtuTrim) ? Number(mtuTrim) : null;
    return wireGuardProviderEffectiveMtu(addresses, configured, form.value.routingMode, customEntries);
});

const formResolvedAllowedIps = computed(() => {
    const addresses = splitList(form.value.addressesText)
        .map((entry) => canonicalizeWireGuardProviderAddress(entry))
        .filter((entry): entry is string => entry !== null);
    const custom = form.value.routingMode === 'CUSTOM'
        ? validateWireGuardProviderCustomRoutes(splitList(form.value.customAllowedIpsText))
        : null;
    const customEntries = custom && custom.ok ? custom.entries : splitList(form.value.customAllowedIpsText);
    return wireGuardProviderEffectiveAllowedIps(addresses, form.value.routingMode, customEntries);
});

const formDnsLeakRisk = computed(() => {
    const draft = form.value;
    return draft.routingMode === 'FULL_TUNNEL' && draft.dnsMode === 'DEFAULT'
        && draft.killSwitch === true && draft.acceptDnsLeak !== true;
});

const formMtuAutoHint = computed(() => {
    return t(KEY + 'FORM.MTU_AUTO_HINT', {
        ipv4: WIREGUARD_PROVIDER_DEFAULT_MTU_IPV4,
        ipv6: WIREGUARD_PROVIDER_DEFAULT_MTU_IPV6
    });
});

const customRouteErrorEntries = computed(() => {
    const entries: Array<{ field: string; index: number; message: string }> = [];
    Object.keys(formFieldErrors.value).forEach((field) => {
        const match = /^customAllowedIps\[(\d+)\]$/.exec(field);
        if (match) {
            entries.push({
                field,
                index: Number(match[1]),
                message: formFieldErrors.value[field]
            });
        }
    });
    return entries.sort((a, b) => a.index - b.index);
});

function splitList(text: string): string[] {
    if (typeof text !== 'string' || text.trim().length === 0) {
        return [];
    }
    return text.split(/[\n,]+/).map((entry) => entry.trim()).filter((entry) => entry.length > 0);
}

function hasControlCharacters(value: string): boolean {
    return /[\u0000-\u001f\u007f-\u009f]/.test(value);
}

function profileBusyFor(profileId: number): string {
    return profileBusy.value[profileId] || '';
}

function profileConfigBusyFor(profileId: number): string {
    return profileConfigBusy.value[profileId] || '';
}

function setProfileBusy(profileId: number, action: string): void {
    profileBusy.value = { ...profileBusy.value, [profileId]: action };
}

function clearProfileBusy(profileId: number): void {
    const next = { ...profileBusy.value };
    delete next[profileId];
    profileBusy.value = next;
}

function setProfileConfigBusy(profileId: number, action: string): void {
    profileConfigBusy.value = { ...profileConfigBusy.value, [profileId]: action };
}

function clearProfileConfigBusy(profileId: number): void {
    const next = { ...profileConfigBusy.value };
    delete next[profileId];
    profileConfigBusy.value = next;
}

function isProfileRuntimeActive(profile: WireGuardProviderProfile): boolean {
    const current = status.value;
    return Boolean(current && current.activeProfileId === profile.id && current.state !== 'DISABLED');
}

function clearProfileMessages(): void {
    profileNotice.value = null;
    profileError.value = null;
}

function setProfileError(profileId: number | undefined, info: WireGuardProviderErrorInfo): void {
    profileError.value = { profileId, info };
    profileNotice.value = null;
}

function handleInactive(info: WireGuardProviderErrorInfo): boolean {
    if (info.key === INACTIVE_KEY) {
        gated.value = true;
        clearSensitiveState();
        focusRef(gatingAlert);
        return true;
    }
    return false;
}

function clearSensitiveState(): void {
    clearQr();
    status.value = null;
    statusError.value = null;
    statusLoaded.value = false;
    profiles.value = [];
    profilesError.value = null;
    profilesLoaded.value = false;
    profileNotice.value = null;
    profileError.value = null;
    profileBusy.value = {};
    profileConfigBusy.value = {};
    formOpen.value = false;
    form.value = emptyForm();
    formFieldErrors.value = {};
    formBackendErrors.value = [];
    formError.value = null;
    importOpen.value = false;
    importText.value = '';
    importName.value = '';
    importResult.value = null;
    importError.value = null;
    importFileError.value = '';
    importPreviewedText.value = '';
    preflightProfileId.value = null;
    preflightReport.value = null;
    preflightError.value = null;
    devicesProfileId.value = null;
    devicesSelection.value = [];
    devicesError.value = null;
    devicesNotice.value = '';
    devicesConflict.value = null;
    devicesConflictError.value = null;
    trackedDevices.value = [];
    devicesLoaded.value = false;
    resetError.value = null;
    resetNotice.value = '';
    initialized.value = false;
}

function applyStatus(raw: WireGuardProviderStatus): void {
    status.value = raw;
    statusLoaded.value = true;
    statusError.value = null;
}

function applyAuthoritativeStatus(raw: WireGuardProviderStatus): void {
    // An action result is fresher than any status read that started before it.
    statusRequestSeq++;
    applyStatus(raw);
}

function invalidateProfilesRequests(): void {
    // An action result is fresher than any profile list read that started before it.
    profilesRequestSeq++;
}

function isErrorRetryProfile(profile: WireGuardProviderProfile): boolean {
    const current = status.value;
    return Boolean(current && current.state === 'ERROR' && current.activeProfileId === profile.id);
}

function replaceProfile(updated: WireGuardProviderProfile): void {
    if (!updated || typeof updated.id !== 'number') {
        return;
    }
    const index = profiles.value.findIndex((profile) => profile.id === updated.id);
    if (index !== -1) {
        const next = profiles.value.slice();
        next.splice(index, 1, updated);
        profiles.value = next;
    }
}

function reconcileOpenPanels(): void {
    const ids = profiles.value.map((profile) => profile.id);
    if (formOpen.value && formMode.value === 'edit' && formProfileId.value != null
        && ids.indexOf(formProfileId.value) === -1) {
        closeForm();
    }
    if (preflightProfileId.value != null && ids.indexOf(preflightProfileId.value) === -1) {
        preflightProfileId.value = null;
        preflightReport.value = null;
        preflightError.value = null;
    }
    if (devicesProfileId.value != null && ids.indexOf(devicesProfileId.value) === -1) {
        closeDevicesPanel();
    }
    if (qr.value && ids.indexOf(qr.value.profileId) === -1) {
        clearQr();
    }
}

async function loadStatus(silent: boolean = false): Promise<void> {
    if (isDeveloperInactive.value) {
        return;
    }
    if (statusLoading.value) {
        // A refresh was requested while a read is in flight: invalidate the
        // in-flight response and chain a fresh request once it settles.
        statusReloadQueued = true;
        statusQueuedNonSilent = statusQueuedNonSilent || !silent;
        statusRequestSeq++;
        await new Promise<void>((resolve) => {
            statusWaiters.push(resolve);
        });
        return;
    }
    statusLoading.value = true;
    statusReloadQueued = false;
    statusQueuedNonSilent = false;
    let currentSilent = silent;
    let currentSeq = ++statusRequestSeq;
    try {
        while (true) {
            if (!currentSilent) {
                statusError.value = null;
            }
            try {
                const response = await ctx.developer.getWireGuardProviderStatus();
                if (disposed || isDeveloperInactive.value) {
                    break;
                }
                if (currentSeq === statusRequestSeq) {
                    applyStatus(response.data);
                }
            } catch (error) {
                if (disposed) {
                    break;
                }
                const info = wireGuardProviderErrorInfo(error);
                if (handleInactive(info)) {
                    break;
                }
                if (currentSeq === statusRequestSeq && (!currentSilent || !status.value)) {
                    statusError.value = info;
                }
            }
            if (!statusReloadQueued || disposed || isDeveloperInactive.value) {
                break;
            }
            statusReloadQueued = false;
            currentSilent = !statusQueuedNonSilent;
            statusQueuedNonSilent = false;
            currentSeq = ++statusRequestSeq;
        }
    } finally {
        statusLoading.value = false;
        const waiters = statusWaiters;
        statusWaiters = [];
        waiters.forEach((resolve) => resolve());
    }
}

async function loadProfiles(silent: boolean = false): Promise<void> {
    if (isDeveloperInactive.value) {
        return;
    }
    if (profilesLoading.value) {
        profilesReloadQueued = true;
        profilesQueuedNonSilent = profilesQueuedNonSilent || !silent;
        profilesRequestSeq++;
        await new Promise<void>((resolve) => {
            profilesWaiters.push(resolve);
        });
        return;
    }
    profilesLoading.value = true;
    profilesReloadQueued = false;
    profilesQueuedNonSilent = false;
    let currentSilent = silent;
    let currentSeq = ++profilesRequestSeq;
    try {
        while (true) {
            if (!currentSilent) {
                profilesError.value = null;
            }
            try {
                const response = await ctx.developer.getWireGuardProviderProfiles();
                if (disposed || isDeveloperInactive.value) {
                    break;
                }
                if (currentSeq === profilesRequestSeq) {
                    profiles.value = Array.isArray(response.data) ? response.data : [];
                    profilesLoaded.value = true;
                    reconcileOpenPanels();
                }
            } catch (error) {
                if (disposed) {
                    break;
                }
                const info = wireGuardProviderErrorInfo(error);
                if (handleInactive(info)) {
                    break;
                }
                if (currentSeq === profilesRequestSeq) {
                    profilesError.value = info;
                }
            }
            if (!profilesReloadQueued || disposed || isDeveloperInactive.value) {
                break;
            }
            profilesReloadQueued = false;
            currentSilent = !profilesQueuedNonSilent;
            profilesQueuedNonSilent = false;
            currentSeq = ++profilesRequestSeq;
        }
    } finally {
        profilesLoading.value = false;
        const waiters = profilesWaiters;
        profilesWaiters = [];
        waiters.forEach((resolve) => resolve());
    }
}

async function loadTrackedDevices(reload: boolean = false, silent: boolean = false): Promise<void> {
    const deviceService = ctx.device;
    if (!deviceService || typeof deviceService.getAll !== 'function') {
        trackedDevices.value = [];
        devicesLoaded.value = true;
        return;
    }
    if (devicesLoading.value) {
        devicesReloadQueued = true;
        devicesQueuedNonSilent = devicesQueuedNonSilent || !silent;
        devicesQueuedReload = devicesQueuedReload || reload || !silent;
        devicesRequestSeq++;
        await new Promise<void>((resolve) => {
            devicesWaiters.push(resolve);
        });
        return;
    }
    devicesLoading.value = true;
    devicesReloadQueued = false;
    devicesQueuedNonSilent = false;
    devicesQueuedReload = false;
    let currentSilent = silent;
    let currentReload = reload;
    let currentSeq = ++devicesRequestSeq;
    try {
        while (true) {
            if (!currentSilent) {
                devicesLoadError.value = null;
            }
            try {
                const response = await deviceService.getAll(currentReload);
                if (disposed) {
                    break;
                }
                if (currentSeq === devicesRequestSeq) {
                    const list = Array.isArray(response.data) ? response.data : [];
                    trackedDevices.value = list.filter((device) => device && typeof device.id === 'string' && device.id.length > 0);
                    devicesLoaded.value = true;
                }
            } catch (error) {
                if (disposed) {
                    break;
                }
                if (currentSeq === devicesRequestSeq) {
                    devicesLoadError.value = wireGuardProviderErrorInfo(error);
                }
            }
            if (!devicesReloadQueued || disposed || isDeveloperInactive.value) {
                break;
            }
            devicesReloadQueued = false;
            currentSilent = !devicesQueuedNonSilent;
            devicesQueuedNonSilent = false;
            currentReload = devicesQueuedReload;
            devicesQueuedReload = false;
            currentSeq = ++devicesRequestSeq;
        }
    } finally {
        devicesLoading.value = false;
        const waiters = devicesWaiters;
        devicesWaiters = [];
        waiters.forEach((resolve) => resolve());
    }
}

async function loadInitial(): Promise<void> {
    if (isDeveloperInactive.value || initialized.value || initializing) {
        return;
    }
    initializing = true;
    try {
        await Promise.allSettled([loadStatus(false), loadProfiles(false)]);
        initialized.value = true;
        if (!isDeveloperInactive.value) {
            void loadTrackedDevices(false, true);
        }
    } finally {
        initializing = false;
    }
}

async function refreshAll(): Promise<void> {
    if (isDeveloperInactive.value || refreshing.value) {
        return;
    }
    refreshing.value = true;
    try {
        await Promise.allSettled([loadStatus(false), loadProfiles(false), loadTrackedDevices(true, true)]);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        if (preflightProfileId.value != null) {
            await fetchPreflight(preflightProfileId.value);
        }
        if (devicesProfileId.value != null) {
            syncDevicesSelection();
        }
    } finally {
        refreshing.value = false;
    }
}

function onPollTick(): void {
    if (disposed || isDeveloperInactive.value || !initialized.value || refreshing.value) {
        return;
    }
    if (typeof document !== 'undefined' && document.visibilityState === 'hidden') {
        return;
    }
    if (!statusLoading.value && !profilesLoading.value) {
        void loadStatus(true);
    }
}

function syncDevicesSelection(): void {
    const profile = profiles.value.find((entry) => entry.id === devicesProfileId.value);
    devicesSelection.value = profile ? profile.deviceIds.slice() : [];
}

function openDevicesPanel(profile: WireGuardProviderProfile): void {
    if (devicesProfileId.value === profile.id) {
        closeDevicesPanel();
        return;
    }
    devicesProfileId.value = profile.id;
    devicesSelection.value = profile.deviceIds.slice();
    devicesError.value = null;
    devicesNotice.value = '';
    devicesConflict.value = null;
    devicesConflictError.value = null;
    void loadTrackedDevices(devicesLoaded.value === false);
}

function closeDevicesPanel(): void {
    devicesProfileId.value = null;
    devicesSelection.value = [];
    devicesError.value = null;
    devicesNotice.value = '';
    devicesConflict.value = null;
    devicesConflictError.value = null;
    devicesBusy.value = false;
}

function onDeviceToggle(deviceId: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    const next = devicesSelection.value.filter((entry) => entry !== deviceId);
    if (checked) {
        next.push(deviceId);
    }
    devicesSelection.value = next;
    devicesConflict.value = null;
    devicesConflictError.value = null;
}

async function saveDevices(profile: WireGuardProviderProfile, force: boolean = false): Promise<void> {
    if (devicesBusy.value || isDeveloperInactive.value) {
        return;
    }
    devicesError.value = null;
    devicesNotice.value = '';
    devicesBusy.value = true;
    try {
        const response = await ctx.developer.setWireGuardProviderDevices(
            profile.id, devicesSelection.value.slice(), force === true
        );
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        devicesConflict.value = null;
        devicesConflictError.value = null;
        invalidateProfilesRequests();
        replaceProfile(response.data);
        devicesSelection.value = response.data.deviceIds.slice();
        devicesNotice.value = t(KEY + 'DEVICES.SAVED', { name: profileDisplayName(response.data) });
        ctx.notifications.info(KEY + 'DEVICES.SAVED', { name: profileDisplayName(response.data) });
        focusRef(devicesNoticeRef);
        await loadProfiles(true);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        if (info.conflicts.length > 0 && !force) {
            devicesConflict.value = info.conflicts;
            devicesConflictError.value = info;
            focusRef(devicesConflictRef);
            return;
        }
        devicesError.value = info;
        focusRef(devicesAlertRef);
    } finally {
        devicesBusy.value = false;
    }
}

async function confirmForceDevices(profile: WireGuardProviderProfile): Promise<void> {
    if (devicesBusy.value || isDeveloperInactive.value) {
        return;
    }
    const conflicts = devicesConflict.value || [];
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'DEVICES.CONFLICT_CONFIRM.TITLE',
            textKey: KEY + 'DEVICES.CONFLICT_CONFIRM.TEXT',
            textParams: { count: conflicts.length },
            okKey: KEY + 'DEVICES.CONFLICT_CONFIRM.OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    await saveDevices(profile, true);
}

function cancelForceDevices(): void {
    devicesConflict.value = null;
    devicesConflictError.value = null;
}

function firstFailedCheckDetail(report: WireGuardProviderPreflightReport | null): WireGuardProviderReasonDetail | undefined {
    if (!report) {
        return undefined;
    }
    const failed = report.checks.find((check) => check.status === 'FAIL');
    if (!failed) {
        return undefined;
    }
    return {
        key: KEY + 'REASON.CHECK_FAILED',
        params: { value: failed.value || '' },
        checkKey: wireGuardProviderCheckLabelKey(failed)
    };
}

async function fetchPreflight(profileId: number): Promise<WireGuardProviderPreflightReport | null> {
    if (preflightLoading.value) {
        return null;
    }
    preflightProfileId.value = profileId;
    preflightLoading.value = true;
    preflightError.value = null;
    try {
        const response = await ctx.developer.getWireGuardProviderPreflight(profileId);
        if (disposed || isDeveloperInactive.value) {
            return null;
        }
        preflightReport.value = response.data;
        return response.data;
    } catch (error) {
        if (disposed) {
            return null;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return null;
        }
        preflightReport.value = null;
        preflightError.value = info;
        return null;
    } finally {
        preflightLoading.value = false;
    }
}

async function runPreflight(profile: WireGuardProviderProfile): Promise<void> {
    if (preflightLoading.value || isDeveloperInactive.value) {
        return;
    }
    clearProfileMessages();
    await fetchPreflight(profile.id);
    if (preflightReport.value) {
        focusRef(preflightHeading);
    } else if (preflightError.value) {
        focusRef(preflightAlert);
    }
}

function clearPreflight(): void {
    preflightProfileId.value = null;
    preflightReport.value = null;
    preflightError.value = null;
    preflightLoading.value = false;
}

function otherActiveProfile(profileId: number): WireGuardProviderProfile | null {
    const current = status.value;
    if (!current || current.activeProfileId == null || current.activeProfileId === profileId) {
        return null;
    }
    if (['STARTING', 'CONNECTED', 'DEGRADED', 'SWITCHING', 'STOPPING'].indexOf(current.state) === -1) {
        return null;
    }
    return profiles.value.find((profile) => profile.id === current.activeProfileId) || null;
}

async function enableProfile(profile: WireGuardProviderProfile): Promise<void> {
    if (isDeveloperInactive.value || profileBusyFor(profile.id) !== '') {
        return;
    }
    clearProfileMessages();
    setProfileBusy(profile.id, 'checking');
    try {
        const report = await fetchPreflight(profile.id);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        if (!report) {
            setProfileError(profile.id, preflightError.value || localErrorInfo(KEY + 'ERROR.PREFLIGHT_FAILED'));
            focusRef(profileErrorRef);
            return;
        }
        if (report.blocked) {
            setProfileError(profile.id, localErrorInfo(KEY + 'ERROR.PREFLIGHT_BLOCKED', {}, {
                preflight: report,
                reasonDetail: firstFailedCheckDetail(report)
            }));
            focusRef(profileErrorRef);
            return;
        }
        setProfileBusy(profile.id, 'enabling');
        const other = otherActiveProfile(profile.id);
        const retryError = other === null && isErrorRetryProfile(profile) && profile.enabled === true;
        const warnings = report.warnings || 0;
        const name = profileDisplayName(profile);
        try {
            if (other) {
                await ctx.dialogService.confirm({
                    titleKey: KEY + 'CONFIRM.SWITCH_TITLE',
                    titleText: t(KEY + 'CONFIRM.SWITCH_TITLE', { to: name }),
                    textKey: warnings > 0 ? KEY + 'CONFIRM.SWITCH_TEXT_WARNINGS' : KEY + 'CONFIRM.SWITCH_TEXT',
                    textParams: { from: profileDisplayName(other), to: name, count: warnings },
                    okKey: KEY + 'CONFIRM.SWITCH_OK',
                    cancelKey: KEY + 'COMMON.CANCEL',
                    danger: true
                });
            } else if (retryError) {
                await ctx.dialogService.confirm({
                    titleKey: KEY + 'CONFIRM.RETRY_TITLE',
                    titleText: t(KEY + 'CONFIRM.RETRY_TITLE', { name }),
                    textKey: KEY + 'CONFIRM.RETRY_TEXT',
                    textParams: { name },
                    okKey: KEY + 'CONFIRM.RETRY_OK',
                    cancelKey: KEY + 'COMMON.CANCEL',
                    danger: true
                });
            } else {
                await ctx.dialogService.confirm({
                    titleKey: KEY + 'CONFIRM.ENABLE_TITLE',
                    titleText: t(KEY + 'CONFIRM.ENABLE_TITLE', { name }),
                    textKey: warnings > 0 ? KEY + 'CONFIRM.ENABLE_TEXT_WARNINGS' : KEY + 'CONFIRM.ENABLE_TEXT',
                    textParams: { name, count: warnings },
                    okKey: KEY + 'CONFIRM.ENABLE_OK',
                    cancelKey: KEY + 'COMMON.CANCEL',
                    danger: false
                });
            }
        } catch (cancelled) {
            return;
        }
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        try {
            const response = await ctx.developer.setWireGuardProviderEnabled(profile.id, true);
            if (disposed || isDeveloperInactive.value) {
                return;
            }
            applyAuthoritativeStatus(response.data);
            invalidateProfilesRequests();
            const noticeKey = other ? KEY + 'PROFILES.SWITCHED' : KEY + 'PROFILES.ENABLED';
            const noticeParams = { name, from: other ? profileDisplayName(other) : '' };
            profileNotice.value = { profileId: profile.id, key: noticeKey, params: noticeParams };
            ctx.notifications.info(noticeKey, noticeParams);
            focusRef(profileNoticeRef);
            await Promise.allSettled([loadProfiles(true), loadTrackedDevices(false, true)]);
        } catch (error) {
            if (disposed) {
                return;
            }
            const info = wireGuardProviderErrorInfo(error);
            if (handleInactive(info)) {
                return;
            }
            setProfileError(profile.id, info);
            if (info.preflight) {
                preflightProfileId.value = profile.id;
                preflightReport.value = info.preflight;
                preflightError.value = null;
            }
            focusRef(profileErrorRef);
            await Promise.allSettled([loadStatus(true), loadProfiles(true)]);
        }
    } finally {
        clearProfileBusy(profile.id);
    }
}

async function disableProfile(profile: WireGuardProviderProfile): Promise<void> {
    if (isDeveloperInactive.value || profileBusyFor(profile.id) !== '') {
        return;
    }
    clearProfileMessages();
    const name = profileDisplayName(profile);
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'CONFIRM.DISABLE_TITLE',
            titleText: t(KEY + 'CONFIRM.DISABLE_TITLE', { name }),
            textKey: KEY + 'CONFIRM.DISABLE_TEXT',
            textParams: { name },
            okKey: KEY + 'CONFIRM.DISABLE_OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    setProfileBusy(profile.id, 'disabling');
    try {
        const response = await ctx.developer.setWireGuardProviderEnabled(profile.id, false);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        applyAuthoritativeStatus(response.data);
        invalidateProfilesRequests();
        profileNotice.value = { profileId: profile.id, key: KEY + 'PROFILES.DISABLED', params: { name } };
        ctx.notifications.info(KEY + 'PROFILES.DISABLED', { name });
        focusRef(profileNoticeRef);
        await Promise.allSettled([loadProfiles(true), loadStatus(true)]);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        setProfileError(profile.id, info);
        focusRef(profileErrorRef);
        await Promise.allSettled([loadStatus(true), loadProfiles(true)]);
    } finally {
        clearProfileBusy(profile.id);
    }
}

async function deleteProfile(profile: WireGuardProviderProfile): Promise<void> {
    if (isDeveloperInactive.value || profileBusyFor(profile.id) !== '') {
        return;
    }
    clearProfileMessages();
    const name = profileDisplayName(profile);
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'CONFIRM.DELETE_TITLE',
            titleText: t(KEY + 'CONFIRM.DELETE_TITLE', { name }),
            textKey: KEY + 'CONFIRM.DELETE_TEXT',
            textParams: { name },
            okKey: KEY + 'CONFIRM.DELETE_OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    setProfileBusy(profile.id, 'deleting');
    try {
        await ctx.developer.deleteWireGuardProviderProfile(profile.id);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        if (formProfileId.value === profile.id) {
            closeForm();
        }
        if (devicesProfileId.value === profile.id) {
            closeDevicesPanel();
        }
        if (preflightProfileId.value === profile.id) {
            clearPreflight();
        }
        if (qr.value && qr.value.profileId === profile.id) {
            clearQr();
        }
        invalidateProfilesRequests();
        profileNotice.value = { key: KEY + 'PROFILES.DELETED', params: { name } };
        ctx.notifications.info(KEY + 'PROFILES.DELETED', { name });
        focusRef(profileNoticeRef);
        await Promise.allSettled([loadProfiles(true), loadStatus(true)]);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        setProfileError(profile.id, info);
        focusRef(profileErrorRef);
    } finally {
        clearProfileBusy(profile.id);
    }
}

async function regenerateKeypair(profile: WireGuardProviderProfile): Promise<void> {
    if (isDeveloperInactive.value || profileConfigBusyFor(profile.id) !== '') {
        return;
    }
    clearProfileMessages();
    const name = profileDisplayName(profile);
    const hasPeers = profile.peers.length > 0;
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'KEYPAIR.CONFIRM_TITLE',
            textKey: hasPeers ? KEY + 'KEYPAIR.CONFIRM_TEXT_PEERS' : KEY + 'KEYPAIR.CONFIRM_TEXT',
            textParams: { name },
            okKey: KEY + 'KEYPAIR.CONFIRM_OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    setProfileConfigBusy(profile.id, 'keypair');
    try {
        const response = await ctx.developer.generateWireGuardProviderKeypair(profile.id, hasPeers);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        const publicKey = response.data.publicKey || '';
        invalidateProfilesRequests();
        profileNotice.value = {
            profileId: profile.id,
            key: KEY + 'KEYPAIR.DONE',
            params: { name, key: publicKey }
        };
        ctx.notifications.info(KEY + 'KEYPAIR.DONE', { name, key: publicKey });
        focusRef(profileNoticeRef);
        await Promise.allSettled([loadProfiles(true), loadStatus(true)]);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        setProfileError(profile.id, info);
        focusRef(profileErrorRef);
        await Promise.allSettled([loadStatus(true), loadProfiles(true)]);
    } finally {
        clearProfileConfigBusy(profile.id);
    }
}

async function downloadClientConfig(profile: WireGuardProviderProfile): Promise<void> {
    if (isDeveloperInactive.value || profileConfigBusyFor(profile.id) !== '') {
        return;
    }
    clearProfileMessages();
    const name = profileDisplayName(profile);
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'EXPORT.CONFIRM_TITLE',
            textKey: KEY + 'EXPORT.CONFIRM_TEXT',
            textParams: { name },
            okKey: KEY + 'EXPORT.CONFIRM_OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    setProfileConfigBusy(profile.id, 'config');
    try {
        const response = await ctx.developer.getWireGuardProviderClientConfig(profile.id);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        const configuration = response.data && typeof response.data.configuration === 'string'
            ? response.data.configuration : '';
        if (configuration.length === 0) {
            throw DEVELOPER_ERROR_PREFIX + 'WIREGUARD_PROVIDER_CLIENT_CONFIG_UNAVAILABLE';
        }
        // The configuration contains private/preshared keys: hand it straight
        // to the browser download and never keep it in component state or logs.
        const blob = new Blob([configuration], { type: 'text/plain;charset=utf-8' });
        const filename = 'wireguard-provider-' + profile.id + '.conf';
        const saved = ctx.fileDownload.triggerDownload(blob, 'text/plain', filename);
        if (!saved) {
            throw DEVELOPER_ERROR_PREFIX + 'UNKNOWN';
        }
        profileNotice.value = { profileId: profile.id, key: KEY + 'EXPORT.DOWNLOADED', params: { name, filename } };
        ctx.notifications.info(KEY + 'EXPORT.DOWNLOADED', { name, filename });
        focusRef(profileNoticeRef);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        setProfileError(profile.id, info);
        focusRef(profileErrorRef);
    } finally {
        clearProfileConfigBusy(profile.id);
    }
}

function clearQr(): void {
    const current = qr.value;
    if (current && typeof window !== 'undefined' && window.URL
        && typeof window.URL.revokeObjectURL === 'function') {
        window.URL.revokeObjectURL(current.url);
    }
    qr.value = null;
}

function closeQr(): void {
    const returnId = qrReturnFocusId;
    clearQr();
    qrReturnFocusId = '';
    void nextTick(() => {
        if (returnId && typeof document !== 'undefined') {
            const element = document.getElementById(returnId);
            if (element instanceof HTMLElement) {
                element.focus();
            }
        }
    });
}

function onQrKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
        event.preventDefault();
        closeQr();
    }
}

async function showQr(profile: WireGuardProviderProfile): Promise<void> {
    if (isDeveloperInactive.value || profileConfigBusyFor(profile.id) !== '') {
        return;
    }
    clearProfileMessages();
    clearQr();
    const name = profileDisplayName(profile);
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'EXPORT.CONFIRM_TITLE',
            textKey: KEY + 'EXPORT.CONFIRM_TEXT',
            textParams: { name },
            okKey: KEY + 'EXPORT.CONFIRM_OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    setProfileConfigBusy(profile.id, 'qr');
    try {
        const result = await ctx.developer.getWireGuardProviderQrCode(profile.id);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        if (!result || !result.blob || typeof result.blob.size !== 'number' || result.blob.size === 0) {
            throw DEVELOPER_ERROR_PREFIX + 'WIREGUARD_PROVIDER_CLIENT_CONFIG_UNAVAILABLE';
        }
        if (typeof window === 'undefined' || !window.URL || typeof window.URL.createObjectURL !== 'function') {
            throw DEVELOPER_ERROR_PREFIX + 'UNKNOWN';
        }
        const url = window.URL.createObjectURL(result.blob);
        qrReturnFocusId = 'wg-provider-qr-btn-' + profile.id;
        qr.value = {
            profileId: profile.id,
            profileName: name,
            filename: result.filename || ('wireguard-provider-' + profile.id + '.png'),
            url
        };
        focusRef(qrHeading);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        setProfileError(profile.id, info);
        focusRef(profileErrorRef);
    } finally {
        clearProfileConfigBusy(profile.id);
    }
}

async function resetProvider(): Promise<void> {
    if (resetBusy.value || isDeveloperInactive.value) {
        return;
    }
    resetError.value = null;
    resetNotice.value = '';
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'RESET.CONFIRM_TITLE',
            textKey: KEY + 'RESET.CONFIRM_TEXT',
            okKey: KEY + 'RESET.CONFIRM_OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    resetBusy.value = true;
    try {
        const response = await ctx.developer.resetWireGuardProvider();
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        clearQr();
        closeForm();
        closeImport();
        closeDevicesPanel();
        clearPreflight();
        clearProfileMessages();
        invalidateProfilesRequests();
        profiles.value = [];
        profilesLoaded.value = true;
        profilesError.value = null;
        applyAuthoritativeStatus(response.data);
        resetNotice.value = KEY + 'RESET.DONE';
        ctx.notifications.info(KEY + 'RESET.DONE');
        focusRef(resetNoticeRef);
        await Promise.allSettled([loadProfiles(true), loadStatus(true)]);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        resetError.value = info;
        focusRef(resetAlert);
    } finally {
        resetBusy.value = false;
    }
}

function openCreateForm(): void {
    if (isDeveloperInactive.value) {
        return;
    }
    clearProfileMessages();
    formMode.value = 'create';
    formProfileId.value = null;
    form.value = emptyForm();
    formFieldErrors.value = {};
    formBackendErrors.value = [];
    formError.value = null;
    formOpen.value = true;
    focusRef(formHeading);
}

function openEditForm(profile: WireGuardProviderProfile): void {
    if (isDeveloperInactive.value) {
        return;
    }
    clearProfileMessages();
    formMode.value = 'edit';
    formProfileId.value = profile.id;
    form.value = {
        name: profile.name || '',
        description: profile.description || '',
        privateKey: '',
        addressesText: (profile.addresses || []).join('\n'),
        dnsMode: normalizeWireGuardProviderDnsMode(profile.dnsMode),
        dnsServersText: (profile.dnsServers || []).join('\n'),
        mtuText: typeof profile.mtu === 'number' ? String(profile.mtu) : '',
        routingMode: normalizeWireGuardProviderRoutingMode(profile.routingMode),
        customAllowedIpsText: (profile.customAllowedIps || []).join('\n'),
        killSwitch: profile.killSwitch !== false,
        acceptDnsLeak: profile.acceptDnsLeak === true,
        editingDeviceIds: (profile.deviceIds || []).slice(),
        existingHasPrivateKey: profile.hasPrivateKey === true,
        existingPublicKey: profile.publicKey || '',
        peers: (profile.peers && profile.peers.length > 0 ? profile.peers : [null]).map((peer) => ({
            publicKey: peer && typeof peer.publicKey === 'string' ? peer.publicKey : '',
            endpoint: peer && typeof peer.endpoint === 'string' ? peer.endpoint : '',
            port: peer && typeof peer.port === 'number' && peer.port > 0 ? String(peer.port) : '51820',
            persistentKeepalive: peer && typeof peer.persistentKeepalive === 'number'
                ? String(peer.persistentKeepalive) : '25',
            presharedKey: '',
            clearPresharedKey: false,
            hasExistingPresharedKey: Boolean(peer && peer.hasPresharedKey === true)
        }))
    };
    formFieldErrors.value = {};
    formBackendErrors.value = [];
    formError.value = null;
    formOpen.value = true;
    focusRef(formHeading);
}

function closeForm(): void {
    formOpen.value = false;
    formMode.value = 'create';
    formProfileId.value = null;
    form.value = emptyForm();
    formFieldErrors.value = {};
    formBackendErrors.value = [];
    formError.value = null;
    formBusy.value = false;
}

function addPeer(): void {
    if (form.value.peers.length >= WIREGUARD_PROVIDER_MAX_PEERS) {
        return;
    }
    form.value.peers.push(emptyPeer());
}

function removePeer(index: number): void {
    if (form.value.peers.length <= 1) {
        return;
    }
    form.value.peers.splice(index, 1);
}

async function onAcceptDnsLeakChange(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    if (!input.checked) {
        form.value.acceptDnsLeak = false;
        return;
    }
    try {
        await ctx.dialogService.confirm({
            titleKey: KEY + 'FORM.DNS_LEAK_CONFIRM.TITLE',
            textKey: KEY + 'FORM.DNS_LEAK_CONFIRM.TEXT',
            okKey: KEY + 'FORM.DNS_LEAK_CONFIRM.OK',
            cancelKey: KEY + 'COMMON.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        form.value.acceptDnsLeak = false;
        input.checked = false;
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        form.value.acceptDnsLeak = false;
        input.checked = false;
        return;
    }
    form.value.acceptDnsLeak = true;
    input.checked = true;
}

function validateAndBuildInput(): { input: WireGuardProviderProfileInput | null; fieldErrors: Record<string, string> } {
    const errors: Record<string, string> = {};
    const set = (field: string, code: string): void => {
        if (!errors[field]) {
            errors[field] = t(wireGuardProviderFieldErrorKey(code), { field });
        }
    };
    const draft = form.value;
    const name = draft.name.trim();
    if (name.length === 0) {
        set('name', 'name_required');
    } else if (name.length > WIREGUARD_PROVIDER_MAX_NAME_LENGTH) {
        set('name', 'name_too_long');
    } else if (hasControlCharacters(name)) {
        set('name', 'name_invalid');
    }
    if (draft.description.length > WIREGUARD_PROVIDER_MAX_DESCRIPTION_LENGTH) {
        set('description', 'description_too_long');
    } else if (hasControlCharacters(draft.description)) {
        set('description', 'description_invalid');
    }
    let privateKey: string | undefined;
    const pk = String(draft.privateKey ?? '');
    if (pk.length > 0) {
        if (pk === WIREGUARD_PROVIDER_SECRET_MASK) {
            if (formMode.value === 'edit' && draft.existingHasPrivateKey) {
                privateKey = pk;
            } else {
                set('privateKey', 'masked_secret_without_existing');
            }
        } else if (!isValidWireGuardProviderKey(pk)) {
            set('privateKey', 'invalid_key');
        } else {
            privateKey = pk;
        }
    }
    const rawAddresses = splitList(draft.addressesText);
    const addresses: string[] = [];
    if (rawAddresses.length === 0) {
        set('addresses', 'addresses_required');
    } else if (rawAddresses.length > WIREGUARD_PROVIDER_MAX_ADDRESSES) {
        set('addresses', 'addresses_too_many');
    }
    rawAddresses.forEach((entry, index) => {
        const canonical = canonicalizeWireGuardProviderAddress(entry);
        if (canonical === null) {
            set('addresses[' + index + ']', 'invalid_address');
        } else if (addresses.indexOf(canonical) === -1) {
            addresses.push(canonical);
        }
    });
    let dnsServers: string[] = [];
    if (draft.dnsMode === 'PROFILE') {
        const rawDns = splitList(draft.dnsServersText);
        if (rawDns.length === 0) {
            set('dnsServers', 'dns_servers_required');
        } else if (rawDns.length > WIREGUARD_PROVIDER_MAX_DNS_SERVERS) {
            set('dnsServers', 'dns_servers_too_many');
        }
        rawDns.forEach((entry, index) => {
            const canonical = canonicalizeWireGuardProviderDnsServer(entry);
            if (canonical === null) {
                set('dnsServers[' + index + ']', 'invalid_dns_server');
            } else if (dnsServers.indexOf(canonical) === -1) {
                dnsServers.push(canonical);
            }
        });
    }
    let mtu: number | null = null;
    const mtuTrim = String(draft.mtuText ?? '').trim();
    if (mtuTrim.length > 0) {
        if (!/^\d+$/.test(mtuTrim)) {
            set('mtu', 'mtu_out_of_range');
        } else {
            const parsed = Number(mtuTrim);
            if (parsed < WIREGUARD_PROVIDER_MIN_MTU || parsed > WIREGUARD_PROVIDER_MAX_MTU) {
                set('mtu', 'mtu_out_of_range');
            } else {
                mtu = parsed;
            }
        }
    }
    const routingMode = parseWireGuardProviderRoutingMode(draft.routingMode) || 'FULL_TUNNEL';
    let customAllowedIps: string[] = [];
    if (routingMode === 'CUSTOM') {
        const rawRoutes = splitList(draft.customAllowedIpsText);
        const result = validateWireGuardProviderCustomRoutes(rawRoutes);
        if (!result.ok) {
            if (result.reason === 'empty' || result.reason === 'emptyEntry') {
                set('customAllowedIps', 'custom_routes_required');
            } else if (result.reason === 'tooMany') {
                set('customAllowedIps', 'custom_routes_too_many');
            } else if (result.reason === 'tooLong') {
                set('customAllowedIps', 'custom_routes_too_long');
            } else if (result.reason === 'ambiguousFullTunnel') {
                set('customAllowedIps', 'ambiguous_full_tunnel');
            } else {
                set('customAllowedIps', 'invalid_cidr');
            }
        } else {
            customAllowedIps = result.entries;
        }
    }
    const peers: WireGuardProviderProfileInput['peers'] = [];
    const seenKeys = new Set<string>();
    if (draft.peers.length === 0 || draft.peers.length > WIREGUARD_PROVIDER_MAX_PEERS) {
        set('peers', 'peer_count_invalid');
    }
    draft.peers.forEach((peer, index) => {
        const prefix = 'peers[' + index + ']';
        let peerValid = true;
        const publicKey = peer.publicKey.trim();
        if (!isValidWireGuardProviderKey(publicKey)) {
            set(prefix + '.publicKey', 'invalid_key');
            peerValid = false;
        } else if (seenKeys.has(publicKey)) {
            set(prefix + '.publicKey', 'duplicate_public_key');
            peerValid = false;
        } else {
            seenKeys.add(publicKey);
        }
        const endpoint = normalizeWireGuardEndpointHost(peer.endpoint);
        if (endpoint === null) {
            set(prefix + '.endpoint', 'invalid_endpoint');
            peerValid = false;
        }
        const portText = String(peer.port ?? '').trim();
        let port = 0;
        if (!/^\d+$/.test(portText) || Number(portText) < 1 || Number(portText) > 65535) {
            set(prefix + '.port', 'invalid_port');
            peerValid = false;
        } else {
            port = Number(portText);
        }
        let keepalive = 0;
        const keepaliveText = String(peer.persistentKeepalive ?? '').trim();
        if (keepaliveText.length > 0) {
            if (!/^\d+$/.test(keepaliveText) || Number(keepaliveText) > 65535) {
                set(prefix + '.persistentKeepalive', 'invalid_keepalive');
                peerValid = false;
            } else {
                keepalive = Number(keepaliveText);
            }
        }
        const psk = String(peer.presharedKey ?? '');
        const clear = peer.clearPresharedKey === true;
        let pskOut: string | undefined;
        if (clear && psk.length > 0 && psk !== WIREGUARD_PROVIDER_SECRET_MASK) {
            set(prefix + '.presharedKey', 'conflicting_secret_clear');
            peerValid = false;
        } else if (!clear && psk.length > 0) {
            if (psk === WIREGUARD_PROVIDER_SECRET_MASK) {
                if (!peer.hasExistingPresharedKey) {
                    set(prefix + '.presharedKey', 'masked_secret_without_existing');
                    peerValid = false;
                } else {
                    pskOut = psk;
                }
            } else if (!WIREGUARD_PROVIDER_KEY_PATTERN.test(psk)) {
                set(prefix + '.presharedKey', 'invalid_key');
                peerValid = false;
            } else {
                pskOut = psk;
            }
        }
        if (peerValid) {
            const peerInput: WireGuardProviderProfileInput['peers'][number] = {
                publicKey,
                endpoint: endpoint || peer.endpoint.trim(),
                port,
                persistentKeepalive: keepalive
            };
            if (clear) {
                peerInput.clearPresharedKey = true;
            } else if (pskOut !== undefined) {
                peerInput.presharedKey = pskOut;
            }
            peers.push(peerInput);
        }
    });
    if (Object.keys(errors).length > 0) {
        return { input: null, fieldErrors: errors };
    }
    const input: WireGuardProviderProfileInput = {
        name,
        description: draft.description,
        addresses,
        dnsServers: draft.dnsMode === 'PROFILE' ? dnsServers : [],
        dnsMode: draft.dnsMode,
        mtu,
        routingMode,
        customAllowedIps: routingMode === 'CUSTOM' ? customAllowedIps : [],
        killSwitch: draft.killSwitch === true,
        acceptDnsLeak: draft.acceptDnsLeak === true,
        deviceIds: formMode.value === 'edit' ? draft.editingDeviceIds.slice() : [],
        peers
    };
    if (privateKey !== undefined) {
        input.privateKey = privateKey;
    }
    return { input, fieldErrors: {} };
}

function localizedFieldError(error: WireGuardProviderFieldError): string {
    let base = t(wireGuardProviderFieldErrorKey(error.code), { field: error.field || '' });
    if (typeof error.line === 'number' && error.line > 0) {
        base = t(KEY + 'FIELD_ERRORS.LINE_PREFIX', { line: error.line }) + ' ' + base;
    }
    return base;
}

function applyFormBackendErrors(errors: WireGuardProviderFieldError[]): string[] {
    const mapped: Record<string, string> = {};
    const general: string[] = [];
    errors.forEach((error) => {
        const field = typeof error.field === 'string' ? error.field.trim() : '';
        if (field.length > 0 && field !== 'body' && field !== 'profile' && field !== 'force'
            && !field.startsWith('deviceIds')) {
            mapped[field] = localizedFieldError(error);
        } else {
            general.push(localizedFieldError(error));
        }
    });
    formFieldErrors.value = mapped;
    return general;
}

async function submitForm(): Promise<void> {
    if (formBusy.value || isDeveloperInactive.value) {
        return;
    }
    formError.value = null;
    formBackendErrors.value = [];
    const result = validateAndBuildInput();
    formFieldErrors.value = result.fieldErrors;
    if (!result.input) {
        focusRef(formAlert);
        return;
    }
    formBusy.value = true;
    try {
        let force = false;
        let saved: WireGuardProviderProfile | null = null;
        let attempts = 0;
        while (attempts < 2 && saved === null) {
            attempts += 1;
            try {
                const input: WireGuardProviderProfileInput = force ? { ...result.input, force: true } : result.input;
                const response = formMode.value === 'edit' && formProfileId.value != null
                    ? await ctx.developer.updateWireGuardProviderProfile(formProfileId.value, input)
                    : await ctx.developer.createWireGuardProviderProfile(input);
                saved = response.data;
            } catch (error) {
                if (disposed) {
                    return;
                }
                const info = wireGuardProviderErrorInfo(error);
                if (handleInactive(info)) {
                    return;
                }
                if (info.conflicts.length > 0 && info.errorCode === 'device_conflict' && !force) {
                    try {
                        await ctx.dialogService.confirm({
                            titleKey: KEY + 'DEVICES.CONFLICT_CONFIRM.TITLE',
                            textKey: KEY + 'DEVICES.CONFLICT_CONFIRM.TEXT',
                            textParams: { count: info.conflicts.length },
                            okKey: KEY + 'DEVICES.CONFLICT_CONFIRM.OK',
                            cancelKey: KEY + 'COMMON.CANCEL',
                            danger: true
                        });
                    } catch (cancelled) {
                        return;
                    }
                    if (disposed || isDeveloperInactive.value) {
                        return;
                    }
                    force = true;
                    continue;
                }
                if (info.errors.length > 0) {
                    formBackendErrors.value = applyFormBackendErrors(info.errors);
                    if (Object.keys(formFieldErrors.value).length === 0 && formBackendErrors.value.length === 0) {
                        formBackendErrors.value = [errorText(info)];
                    }
                }
                formError.value = info;
                focusRef(formAlert);
                return;
            }
        }
        if (disposed || isDeveloperInactive.value || !saved) {
            return;
        }
        const wasEdit = formMode.value === 'edit';
        const savedName = profileDisplayName(saved);
        invalidateProfilesRequests();
        closeForm();
        profileNotice.value = {
            profileId: saved.id,
            key: wasEdit ? KEY + 'PROFILES.UPDATED' : KEY + 'PROFILES.CREATED',
            params: { name: savedName }
        };
        ctx.notifications.info(wasEdit ? KEY + 'PROFILES.UPDATED' : KEY + 'PROFILES.CREATED', { name: savedName });
        focusRef(profileNoticeRef);
        await Promise.allSettled([loadProfiles(true), loadStatus(true)]);
    } finally {
        formBusy.value = false;
    }
}

function resetImportPreview(): void {
    importResult.value = null;
    importError.value = null;
    importFileError.value = '';
    importPreviewedText.value = '';
}

function toggleImport(): void {
    if (importOpen.value) {
        closeImport();
    } else {
        importOpen.value = true;
        importError.value = null;
        focusRef(importHeading);
    }
}

function closeImport(): void {
    importOpen.value = false;
    importText.value = '';
    importName.value = '';
    importResult.value = null;
    importError.value = null;
    importFileError.value = '';
    importPreviewedText.value = '';
    importBusy.value = '';
}

function onImportTextInput(event: Event): void {
    importText.value = (event.target as HTMLTextAreaElement).value;
    resetImportPreview();
}

async function onImportFileChange(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files && input.files.length > 0 ? input.files[0] : null;
    if (!file) {
        return;
    }
    resetImportPreview();
    if (typeof file.size === 'number' && file.size > WIREGUARD_PROVIDER_MAX_BODY_BYTES) {
        importFileError.value = t(KEY + 'IMPORT.FILE_TOO_LARGE', {
            max: Math.floor(WIREGUARD_PROVIDER_MAX_BODY_BYTES / 1024)
        });
        focusRef(importAlert);
        return;
    }
    try {
        const text = typeof file.text === 'function' ? await file.text() : await readFileText(file);
        if (disposed) {
            return;
        }
        if (wireGuardProviderTextBytes(text) > WIREGUARD_PROVIDER_MAX_BODY_BYTES) {
            importFileError.value = t(KEY + 'IMPORT.FILE_TOO_LARGE', {
                max: Math.floor(WIREGUARD_PROVIDER_MAX_BODY_BYTES / 1024)
            });
            focusRef(importAlert);
            return;
        }
        importText.value = text;
        importPreviewedText.value = '';
        importResult.value = null;
        importError.value = null;
    } catch (error) {
        importFileError.value = t(KEY + 'IMPORT.FILE_READ_ERROR');
        focusRef(importAlert);
    }
}

function readFileText(file: File): Promise<string> {
    return new Promise((resolve, reject) => {
        const reader = new FileReader();
        reader.onload = () => resolve(typeof reader.result === 'string' ? reader.result : '');
        reader.onerror = () => reject(reader.error || new Error('read failed'));
        reader.readAsText(file);
    });
}

async function previewImport(): Promise<void> {
    if (importBusy.value !== '' || isDeveloperInactive.value) {
        return;
    }
    resetImportPreview();
    if (importText.value.length === 0) {
        importError.value = localErrorInfo(KEY + 'IMPORT.EMPTY');
        focusRef(importAlert);
        return;
    }
    if (wireGuardProviderTextBytes(importText.value) > WIREGUARD_PROVIDER_MAX_BODY_BYTES) {
        importError.value = localErrorInfo(KEY + 'ERROR.BODY_TOO_LARGE');
        focusRef(importAlert);
        return;
    }
    importBusy.value = 'preview';
    try {
        const response = await ctx.developer.importWireGuardProviderConf(importText.value, importName.value, false);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        importResult.value = response.data;
        importPreviewedText.value = importText.value;
        focusRef(importResultRef);
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        importError.value = info;
        focusRef(importAlert);
    } finally {
        importBusy.value = '';
    }
}

async function commitImport(): Promise<void> {
    if (importBusy.value !== '' || !importCanCommit.value) {
        return;
    }
    importBusy.value = 'commit';
    try {
        const response = await ctx.developer.importWireGuardProviderConf(importText.value, importName.value, true);
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        const result = response.data;
        if (result.committed && result.profile) {
            const created = result.profile;
            const name = profileDisplayName(created);
            invalidateProfilesRequests();
            // Clear the raw wg-quick text (contains keys) from component state.
            importOpen.value = false;
            importText.value = '';
            importName.value = '';
            importResult.value = null;
            importPreviewedText.value = '';
            profileNotice.value = {
                profileId: created.id,
                key: KEY + 'IMPORT.COMMITTED',
                params: { name, id: created.id }
            };
            ctx.notifications.info(KEY + 'IMPORT.COMMITTED', { name, id: created.id });
            focusRef(profileNoticeRef);
            await Promise.allSettled([loadProfiles(true), loadStatus(true)]);
        } else {
            importResult.value = result;
            importPreviewedText.value = importText.value;
            focusRef(importResultRef);
        }
    } catch (error) {
        if (disposed) {
            return;
        }
        const info = wireGuardProviderErrorInfo(error);
        if (handleInactive(info)) {
            return;
        }
        importError.value = info;
        focusRef(importAlert);
    } finally {
        importBusy.value = '';
    }
}

function checkStatusLabel(statusValue: string): string {
    const normalized = typeof statusValue === 'string' ? statusValue.trim().toUpperCase() : '';
    if (normalized === 'PASS' || normalized === 'WARN' || normalized === 'FAIL') {
        return t(KEY + 'PREFLIGHT.STATUS.' + normalized);
    }
    return '—';
}

function checkStatusSymbol(statusValue: string): string {
    switch (statusValue) {
    case 'PASS':
        return '✓';
    case 'WARN':
        return '!';
    case 'FAIL':
        return '✕';
    default:
        return '·';
    }
}

function checkStatusClass(statusValue: string): string {
    switch (statusValue) {
    case 'PASS':
        return 'is-pass';
    case 'WARN':
        return 'is-warn';
    case 'FAIL':
        return 'is-fail';
    default:
        return 'is-unknown';
    }
}

function preflightCheckLabel(check: WireGuardPreflightCheck): string {
    return t(wireGuardProviderCheckLabelKey(check));
}

function importErrorText(error: WireGuardProviderFieldError): string {
    return localizedFieldError(error);
}

function importWarningText(warning: { code?: string | null; line?: number | null }): string {
    let base = t(wireGuardProviderImportWarningKey(warning.code));
    if (typeof warning.line === 'number' && warning.line > 0) {
        base = t(KEY + 'FIELD_ERRORS.LINE_PREFIX', { line: warning.line }) + ' ' + base;
    }
    return base;
}

function profileMtuText(profile: WireGuardProviderProfile): string {
    return t(KEY + 'PROFILE.MTU_SUMMARY', {
        configured: typeof profile.mtu === 'number' ? String(profile.mtu) : t(KEY + 'PROFILE.MTU_AUTO'),
        effective: typeof profile.effectiveMtu === 'number' ? String(profile.effectiveMtu) : '—'
    });
}

function profileAllowedIpsText(profile: WireGuardProviderProfile): string {
    if (Array.isArray(profile.effectiveAllowedIps) && profile.effectiveAllowedIps.length > 0) {
        return profile.effectiveAllowedIps.join(', ');
    }
    const fallback = wireGuardProviderEffectiveAllowedIps(
        profile.addresses,
        normalizeWireGuardProviderRoutingMode(profile.routingMode),
        profile.customAllowedIps
    );
    return fallback.length > 0 ? fallback.join(', ') : '—';
}

onMounted(() => {
    if (developerActive.value) {
        void loadInitial();
    }
    if (typeof window !== 'undefined' && typeof window.setInterval === 'function') {
        pollTimer = window.setInterval(onPollTick, POLL_INTERVAL_MS);
    }
});

onBeforeUnmount(() => {
    disposed = true;
    if (pollTimer !== undefined && typeof window !== 'undefined' && typeof window.clearInterval === 'function') {
        window.clearInterval(pollTimer);
    }
    pollTimer = undefined;
    clearQr();
});

watch(developerActive, (active) => {
    if (!active) {
        gated.value = false;
        clearSensitiveState();
    } else if (!gated.value) {
        void loadInitial();
    }
});
</script>

<template>
    <div class="settings-developer-wireguard-provider settings-wireguard-provider settings-developer-tab">
        <div v-if="isDeveloperInactive" class="config-frame settings-wireguard-gating" data-testid="wg-provider-gating">
            <div
                ref="gatingAlert"
                class="settings-warning-banner settings-wireguard-gating-alert"
                role="alert"
                tabindex="-1"
            >
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.GATING.TEXT') }}</p>
            </div>
        </div>

        <template v-else>
            <section
                class="config-frame settings-wireguard-provider-status"
                aria-labelledby="wg-provider-status-title"
                data-testid="wg-provider-status"
            >
                <div class="settings-config-header">
                    <h4 id="wg-provider-status-title" ref="statusHeading" tabindex="-1">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.TITLE') }}
                    </h4>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary settings-wireguard-refresh"
                        data-testid="wg-provider-refresh"
                        :disabled="refreshing || isDeveloperInactive"
                        @click="refreshAll"
                    >
                        {{ statusLoading || refreshing
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.REFRESHING')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.REFRESH') }}
                    </button>
                </div>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.SUBTITLE') }}</p>

                <p v-if="statusLoading && !status" class="settings-info-text" role="status">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.LOADING') }}
                </p>

                <div
                    v-if="statusError"
                    ref="statusAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ errorText(statusError) }}</p>
                    <p v-if="errorDetailText(statusError)" class="settings-wireguard-provider-detail">
                        {{ errorDetailText(statusError) }}
                    </p>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-testid="wg-provider-status-retry"
                        :disabled="statusLoading || isDeveloperInactive"
                        @click="loadStatus(false)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.RETRY') }}
                    </button>
                </div>

                <template v-if="status">
                    <div
                        v-if="serverModeActive"
                        class="settings-warning-banner settings-wireguard-alert"
                        role="status"
                        data-testid="wg-provider-server-mode-banner"
                    >
                        <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.SERVER_MODE', { mode: status.serverMode || '—' }) }}</p>
                    </div>

                    <div class="settings-wireguard-provider-warnings" aria-live="polite">
                        <div
                            v-if="statusState === 'DEGRADED'"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="alert"
                            data-testid="wg-provider-warning-degraded"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.DEGRADED') }}</p>
                            <p v-if="lastErrorText" class="settings-wireguard-provider-detail">{{ lastErrorText }}</p>
                        </div>
                        <div
                            v-if="statusState === 'SWITCHING'"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="status"
                            data-testid="wg-provider-warning-switching"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.SWITCHING') }}</p>
                        </div>
                        <div
                            v-if="statusState === 'ERROR'"
                            class="settings-field-error settings-wireguard-alert"
                            role="alert"
                            data-testid="wg-provider-warning-error"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.ERROR') }}</p>
                            <p v-if="lastErrorText" class="settings-wireguard-provider-detail">{{ lastErrorText }}</p>
                        </div>
                        <div
                            v-if="statusState === 'STOPPING'"
                            class="settings-info-text settings-wireguard-alert"
                            role="status"
                            data-testid="wg-provider-warning-stopping"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.STOPPING') }}</p>
                        </div>
                        <div
                            v-if="showRetryWarning"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="status"
                            data-testid="wg-provider-warning-retry"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.RETRY', { attempt: status.retryAttempt ?? 0, seconds: status.retryInSeconds ?? 0 }) }}</p>
                        </div>
                        <div
                            v-if="status.ipv6Blocked === true"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="alert"
                            data-testid="wg-provider-warning-ipv6-blocked"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.IPV6_BLOCKED') }}</p>
                        </div>
                        <div
                            v-if="status.killSwitchConfigured === false"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="alert"
                            data-testid="wg-provider-warning-killswitch-off"
                        >
                            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.KILLSWITCH_OFF') }}</p>
                        </div>
                        <p
                            v-if="status.guardActive === true && status.killSwitchConfigured === true"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="status"
                            data-testid="wg-provider-guard-active"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.WARN.GUARD_ACTIVE') }}
                        </p>
                    </div>

                    <dl class="settings-definition-grid settings-wireguard-status-grid">
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.STATE') }}</dt>
                            <dd class="settings-value">
                                <span
                                    class="settings-wireguard-provider-state-chip"
                                    :class="stateClass(status.state)"
                                    data-testid="wg-provider-state"
                                >
                                    <span aria-hidden="true">{{ stateSymbol(status.state) }}</span>
                                    <span>{{ stateLabel(status.state) }}</span>
                                </span>
                            </dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ENABLED') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-enabled">{{ yesNo(status.enabled) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ACTIVE_PROFILE') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-active-profile">{{ activeProfileText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.INTERFACE') }}</dt>
                            <dd class="settings-value settings-break">{{ status.interfaceName || '—' }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ROUTE') }}</dt>
                            <dd class="settings-value">{{ status.route != null ? status.route : '—' }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ADDRESSES') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-addresses">
                                <code v-for="address in status.addresses" :key="address" class="settings-wireguard-ip">{{ address }} </code>
                                <span v-if="status.addresses.length === 0">—</span>
                            </dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ENDPOINT_HOST') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-endpoint-host">{{ endpointHostText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ENDPOINT_RESOLVED') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-endpoint-resolved">{{ resolvedEndpointText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.HANDSHAKE_AGE') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-handshake-age">{{ handshakeAgeText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.RX') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-rx">{{ rxText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.TX') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-tx">{{ txText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.GUARD_ACTIVE') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-guard-active-value">{{ guardActiveText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.KILL_SWITCH_ACTIVE') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-kill-switch-active">{{ yesNo(status.killSwitchActive) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.KILL_SWITCH_CONFIGURED') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-kill-switch-configured">{{ yesNo(status.killSwitchConfigured) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.IPV6_BLOCKED') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-ipv6-blocked">{{ yesNo(status.ipv6Blocked) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.DNS_MODE') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-dns-mode">{{ dnsModeLabel(status.dnsMode) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.DNS_RESOLVER_ATTACHED') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-dns-resolver-attached">{{ yesNo(status.dnsResolverAttached) }}</dd>
                        </div>
                        <div class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.ASSIGNED_DEVICES') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-assigned-devices">
                                {{ formatDeviceIds(status.assignedDeviceIds) }}
                            </dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.RETRY_ATTEMPT') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-retry-attempt">{{ retryAttemptText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.RETRY_IN') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-retry-in">{{ retryInText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.SERVER_MODE') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-server-mode">{{ status.serverMode || '—' }}</dd>
                        </div>
                        <div class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.LAST_ERROR') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-last-error">
                                <span v-if="lastErrorText" class="settings-field-error">{{ lastErrorText }}</span>
                                <span v-else>—</span>
                            </dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.CAPABILITIES_PHASE') }}</dt>
                            <dd class="settings-value" data-testid="wg-provider-capabilities-phase">{{ status.capabilities?.phase || '—' }}</dd>
                        </div>
                        <div class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.CAPABILITIES') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-capabilities">{{ capabilitiesText }}</dd>
                        </div>
                        <div class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.HELPER') }}</dt>
                            <dd class="settings-value settings-break" data-testid="wg-provider-helper">{{ helperText }}</dd>
                        </div>
                    </dl>
                </template>
            </section>

            <section
                class="config-frame settings-wireguard-provider-profiles"
                aria-labelledby="wg-provider-profiles-title"
                data-testid="wg-provider-profiles"
            >
                <div class="settings-config-header">
                    <h4 id="wg-provider-profiles-title" ref="profilesHeading" tabindex="-1">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.TITLE') }}
                    </h4>
                    <div class="settings-inline-actions settings-wireguard-provider-header-actions">
                        <button
                            type="button"
                            class="eb-button eb-button-primary"
                            data-testid="wg-provider-new-profile"
                            :disabled="isDeveloperInactive"
                            @click="openCreateForm"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.NEW') }}
                        </button>
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            data-testid="wg-provider-import-toggle"
                            :disabled="isDeveloperInactive"
                            @click="toggleImport"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.IMPORT') }}
                        </button>
                    </div>
                </div>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.HINT') }}</p>

                <div
                    v-if="profilesError"
                    ref="profilesAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ errorText(profilesError) }}</p>
                    <p v-if="errorDetailText(profilesError)" class="settings-wireguard-provider-detail">
                        {{ errorDetailText(profilesError) }}
                    </p>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-testid="wg-provider-profiles-retry"
                        :disabled="profilesLoading || isDeveloperInactive"
                        @click="loadProfiles(false)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.RETRY') }}
                    </button>
                </div>

                <p
                    v-if="profileNotice"
                    ref="profileNoticeRef"
                    class="settings-success-text"
                    role="status"
                    aria-live="polite"
                    tabindex="-1"
                    data-testid="wg-provider-profile-notice"
                >
                    {{ i18n.t(profileNotice.key, profileNotice.params) }}
                </p>
                <div
                    v-if="profileError"
                    ref="profileErrorRef"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                    data-testid="wg-provider-profile-error"
                >
                    <p>{{ errorText(profileError.info) }}</p>
                    <p v-if="errorDetailText(profileError.info)" class="settings-wireguard-provider-detail">
                        {{ errorDetailText(profileError.info) }}
                    </p>
                    <ul v-if="profileError.info.errors.length > 0" class="settings-wireguard-provider-error-list">
                        <li v-for="(entry, index) in profileError.info.errors" :key="index">
                            {{ localizedFieldError(entry) }}
                        </li>
                    </ul>
                    <button
                        v-if="profileError.info.preflight"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-testid="wg-provider-profile-error-preflight"
                        @click="focusPreflightHeading"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.TITLE') }}
                    </button>
                </div>

                <section
                    v-if="formOpen"
                    class="settings-wireguard-provider-form"
                    aria-labelledby="wg-provider-form-title"
                    data-testid="wg-provider-form"
                >
                    <h5 id="wg-provider-form-title" ref="formHeading" tabindex="-1">
                        {{ formMode === 'edit'
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.EDIT_TITLE')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.CREATE_TITLE') }}
                    </h5>
                    <div
                        v-if="formError"
                        ref="formAlert"
                        class="settings-field-error settings-wireguard-alert"
                        role="alert"
                        tabindex="-1"
                        data-testid="wg-provider-form-error"
                    >
                        <p>{{ errorText(formError) }}</p>
                        <p v-if="errorDetailText(formError)" class="settings-wireguard-provider-detail">
                            {{ errorDetailText(formError) }}
                        </p>
                        <ul v-if="formBackendErrors.length > 0" class="settings-wireguard-provider-error-list">
                            <li v-for="(entry, index) in formBackendErrors" :key="index">{{ entry }}</li>
                        </ul>
                    </div>

                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-name">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.NAME') }}
                        </label>
                        <input
                            id="wg-provider-form-name"
                            v-model="form.name"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            data-testid="wg-provider-form-name"
                            :aria-invalid="hasFieldError('name')"
                            aria-describedby="wg-provider-form-name-error"
                        >
                        <p v-if="fieldError('name')" id="wg-provider-form-name-error" class="settings-field-error" role="alert">
                            {{ fieldError('name') }}
                        </p>
                    </div>

                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-description">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DESCRIPTION') }}
                        </label>
                        <input
                            id="wg-provider-form-description"
                            v-model="form.description"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            data-testid="wg-provider-form-description"
                            :aria-invalid="hasFieldError('description')"
                            aria-describedby="wg-provider-form-description-error"
                        >
                        <p v-if="fieldError('description')" id="wg-provider-form-description-error" class="settings-field-error" role="alert">
                            {{ fieldError('description') }}
                        </p>
                    </div>

                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-private-key">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PRIVATE_KEY') }}
                        </label>
                        <input
                            id="wg-provider-form-private-key"
                            v-model="form.privateKey"
                            class="settings-input"
                            type="password"
                            autocomplete="new-password"
                            spellcheck="false"
                            :placeholder="form.existingHasPrivateKey
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PRIVATE_KEY_KEEP_PLACEHOLDER')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PRIVATE_KEY_GENERATE_PLACEHOLDER')"
                            data-testid="wg-provider-form-private-key"
                            :aria-invalid="hasFieldError('privateKey')"
                            aria-describedby="wg-provider-form-private-key-hint wg-provider-form-private-key-error"
                        >
                        <p id="wg-provider-form-private-key-hint" class="settings-info-text">
                            {{ form.existingHasPrivateKey
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PRIVATE_KEY_HINT_EDIT')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PRIVATE_KEY_HINT_CREATE') }}
                        </p>
                        <p v-if="form.existingPublicKey" class="settings-info-text settings-break">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PUBLIC_KEY') }}:
                            <code class="settings-wireguard-key" data-testid="wg-provider-form-public-key">{{ form.existingPublicKey }}</code>
                        </p>
                        <p v-if="fieldError('privateKey')" id="wg-provider-form-private-key-error" class="settings-field-error" role="alert">
                            {{ fieldError('privateKey') }}
                        </p>
                    </div>

                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-addresses">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ADDRESSES') }}
                        </label>
                        <textarea
                            id="wg-provider-form-addresses"
                            v-model="form.addressesText"
                            class="settings-input settings-wireguard-provider-textarea"
                            rows="3"
                            spellcheck="false"
                            autocomplete="off"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ADDRESSES_PLACEHOLDER')"
                            data-testid="wg-provider-form-addresses"
                            :aria-invalid="hasFieldError('addresses') || hasFieldError('addresses[0]')"
                            aria-describedby="wg-provider-form-addresses-hint wg-provider-form-addresses-error"
                        ></textarea>
                        <p id="wg-provider-form-addresses-hint" class="settings-info-text">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ADDRESSES_HINT') }}
                        </p>
                        <p v-if="fieldError('addresses')" id="wg-provider-form-addresses-error" class="settings-field-error" role="alert">
                            {{ fieldError('addresses') }}
                        </p>
                        <p
                            v-for="index in form.addressesText.split(/[\n,]+/).filter((entry) => entry.trim().length > 0).length"
                            :key="'address-error-' + index"
                            v-show="fieldError('addresses[' + (index - 1) + ']')"
                            class="settings-field-error"
                            role="alert"
                        >
                            {{ fieldError('addresses[' + (index - 1) + ']') }}
                        </p>
                    </div>

                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-dns-mode">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_MODE') }}
                        </label>
                        <select
                            id="wg-provider-form-dns-mode"
                            v-model="form.dnsMode"
                            class="settings-input"
                            data-testid="wg-provider-form-dns-mode"
                        >
                            <option v-for="mode in WIREGUARD_PROVIDER_DNS_MODES" :key="mode" :value="mode">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DNS_MODE.' + mode) }}
                            </option>
                        </select>
                        <p class="settings-info-text">
                            {{ form.dnsMode === 'PROFILE'
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_MODE_PROFILE_HINT')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_MODE_DEFAULT_HINT') }}
                        </p>
                    </div>

                    <div v-if="form.dnsMode === 'PROFILE'" class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-dns-servers">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_SERVERS') }}
                        </label>
                        <textarea
                            id="wg-provider-form-dns-servers"
                            v-model="form.dnsServersText"
                            class="settings-input settings-wireguard-provider-textarea"
                            rows="2"
                            spellcheck="false"
                            autocomplete="off"
                            placeholder="1.1.1.1&#10;2606:4700:4700::1111"
                            data-testid="wg-provider-form-dns-servers"
                            :aria-invalid="hasFieldError('dnsServers') || hasFieldError('dnsServers[0]')"
                            aria-describedby="wg-provider-form-dns-servers-hint wg-provider-form-dns-servers-error"
                        ></textarea>
                        <p id="wg-provider-form-dns-servers-hint" class="settings-info-text">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_SERVERS_HINT') }}
                        </p>
                        <p v-if="fieldError('dnsServers')" id="wg-provider-form-dns-servers-error" class="settings-field-error" role="alert">
                            {{ fieldError('dnsServers') }}
                        </p>
                        <p
                            v-for="index in form.dnsServersText.split(/[\n,]+/).filter((entry) => entry.trim().length > 0).length"
                            :key="'dns-error-' + index"
                            v-show="fieldError('dnsServers[' + (index - 1) + ']')"
                            class="settings-field-error"
                            role="alert"
                        >
                            {{ fieldError('dnsServers[' + (index - 1) + ']') }}
                        </p>
                    </div>

                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-form-mtu">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.MTU') }}
                        </label>
                        <input
                            id="wg-provider-form-mtu"
                            v-model="form.mtuText"
                            class="settings-input"
                            type="text"
                            inputmode="numeric"
                            autocomplete="off"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.MTU_PLACEHOLDER')"
                            data-testid="wg-provider-form-mtu"
                            :aria-invalid="hasFieldError('mtu')"
                            aria-describedby="wg-provider-form-mtu-hint wg-provider-form-mtu-error"
                        >
                        <p id="wg-provider-form-mtu-hint" class="settings-info-text">
                            {{ formMtuAutoHint }} ({{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.MTU_EFFECTIVE_PREVIEW', { mtu: formEffectiveMtuPreview }) }})
                        </p>
                        <p v-if="fieldError('mtu')" id="wg-provider-form-mtu-error" class="settings-field-error" role="alert">
                            {{ fieldError('mtu') }}
                        </p>
                    </div>

                    <fieldset class="settings-wireguard-provider-fieldset">
                        <legend>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ROUTING_TITLE') }}</legend>
                        <label class="settings-field-label" for="wg-provider-form-routing-mode">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ROUTING_MODE') }}
                        </label>
                        <select
                            id="wg-provider-form-routing-mode"
                            v-model="form.routingMode"
                            class="settings-input"
                            data-testid="wg-provider-form-routing-mode"
                        >
                            <option v-for="mode in WIREGUARD_PROVIDER_ROUTING_MODES" :key="mode" :value="mode">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.ROUTING_MODE.' + mode) }}
                            </option>
                        </select>
                        <p class="settings-info-text" data-testid="wg-provider-form-routing-hint">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.ROUTING_HINT.' + form.routingMode) }}
                        </p>

                        <template v-if="form.routingMode === 'CUSTOM'">
                            <label class="settings-field-label" for="wg-provider-form-custom-routes">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.CUSTOM_ROUTES') }}
                            </label>
                            <textarea
                                id="wg-provider-form-custom-routes"
                                v-model="form.customAllowedIpsText"
                                class="settings-input settings-wireguard-provider-textarea"
                                rows="3"
                                spellcheck="false"
                                autocomplete="off"
                                placeholder="10.20.0.0/16&#10;fd00:1234::/32"
                                data-testid="wg-provider-form-custom-routes"
                                :aria-invalid="hasFieldError('customAllowedIps') || customRouteErrorEntries.length > 0"
                                :aria-describedby="'wg-provider-form-custom-routes-hint wg-provider-form-custom-routes-error' + (customRouteErrorEntries.length > 0 ? ' wg-provider-form-custom-routes-entry-errors' : '')"
                            ></textarea>
                            <p id="wg-provider-form-custom-routes-hint" class="settings-info-text">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.CUSTOM_ROUTES_HINT') }}
                            </p>
                            <div
                                v-if="fieldError('customAllowedIps') || customRouteErrorEntries.length > 0"
                                id="wg-provider-form-custom-routes-error"
                                class="settings-field-error settings-wireguard-alert"
                                role="alert"
                            >
                                <p v-if="fieldError('customAllowedIps')">{{ fieldError('customAllowedIps') }}</p>
                                <ul
                                    v-if="customRouteErrorEntries.length > 0"
                                    id="wg-provider-form-custom-routes-entry-errors"
                                    class="settings-wireguard-provider-error-list"
                                    data-testid="wg-provider-form-custom-routes-entry-errors"
                                >
                                    <li
                                        v-for="entry in customRouteErrorEntries"
                                        :key="entry.field"
                                        :data-testid="'wg-provider-form-custom-routes-entry-error-' + entry.index"
                                    >
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.CUSTOM_ROUTE_ENTRY_PREFIX', { index: entry.index + 1 }) }} {{ entry.message }}
                                    </li>
                                </ul>
                            </div>
                        </template>

                        <dl class="settings-wireguard-routing-resolved">
                            <div class="settings-label-value">
                                <dt class="settings-label">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.RESOLVED_ALLOWED_IPS') }}
                                </dt>
                                <dd class="settings-value settings-break">
                                    <code class="settings-wireguard-ip" data-testid="wg-provider-form-resolved-allowed-ips">{{ formResolvedAllowedIps.join(', ') }}</code>
                                </dd>
                            </div>
                        </dl>
                    </fieldset>

                    <div class="settings-wireguard-provider-field settings-wireguard-provider-checkbox-row">
                        <input
                            id="wg-provider-form-kill-switch"
                            v-model="form.killSwitch"
                            type="checkbox"
                            data-testid="wg-provider-form-kill-switch"
                        >
                        <label for="wg-provider-form-kill-switch">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.KILL_SWITCH') }}
                            <span class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.KILL_SWITCH_HINT') }}</span>
                        </label>
                    </div>
                    <p
                        v-if="!form.killSwitch"
                        class="settings-warning-banner settings-wireguard-alert"
                        role="alert"
                        data-testid="wg-provider-form-killswitch-off-warning"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.KILL_SWITCH_OFF_WARNING') }}
                    </p>

                    <div class="settings-wireguard-provider-field settings-wireguard-provider-checkbox-row">
                        <input
                            id="wg-provider-form-accept-dns-leak"
                            type="checkbox"
                            :checked="form.acceptDnsLeak"
                            data-testid="wg-provider-form-accept-dns-leak"
                            @change="onAcceptDnsLeakChange"
                        >
                        <label for="wg-provider-form-accept-dns-leak">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ACCEPT_DNS_LEAK') }}
                        </label>
                    </div>
                    <p class="settings-info-text">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.ACCEPT_DNS_LEAK_HINT') }}
                    </p>
                    <p
                        v-if="form.acceptDnsLeak"
                        class="settings-warning-banner settings-wireguard-alert"
                        role="alert"
                        data-testid="wg-provider-form-dns-leak-accepted"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_LEAK_ACCEPTED_WARNING') }}
                    </p>
                    <p
                        v-if="formDnsLeakRisk"
                        class="settings-warning-banner settings-wireguard-alert"
                        role="status"
                        data-testid="wg-provider-form-dns-leak-risk"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_LEAK_RISK_WARNING') }}
                    </p>

                    <fieldset class="settings-wireguard-provider-fieldset">
                        <legend>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEERS_TITLE') }}</legend>
                        <p v-if="fieldError('peers')" class="settings-field-error" role="alert">{{ fieldError('peers') }}</p>
                        <div
                            v-for="(peer, index) in form.peers"
                            :key="'peer-' + index"
                            class="settings-wireguard-provider-peer"
                            :data-testid="'wg-provider-form-peer-' + index"
                        >
                            <div class="settings-wireguard-provider-peer-header">
                                <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_TITLE', { index: index + 1 }) }}</h6>
                                <button
                                    type="button"
                                    class="eb-button eb-button-secondary"
                                    :data-testid="'wg-provider-form-peer-remove-' + index"
                                    :disabled="form.peers.length <= 1"
                                    @click="removePeer(index)"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_REMOVE') }}
                                </button>
                            </div>
                            <p v-if="fieldError('peers[' + index + ']')" class="settings-field-error" role="alert">
                                {{ fieldError('peers[' + index + ']') }}
                            </p>
                            <div class="settings-wireguard-provider-grid">
                                <div class="settings-wireguard-provider-field">
                                    <label class="settings-field-label" :for="'wg-provider-peer-key-' + index">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_PUBLIC_KEY') }}
                                    </label>
                                    <input
                                        :id="'wg-provider-peer-key-' + index"
                                        v-model="peer.publicKey"
                                        class="settings-input"
                                        type="text"
                                        autocomplete="off"
                                        spellcheck="false"
                                        :data-testid="'wg-provider-form-peer-key-' + index"
                                        :aria-invalid="hasFieldError('peers[' + index + '].publicKey')"
                                    >
                                    <p v-if="fieldError('peers[' + index + '].publicKey')" class="settings-field-error" role="alert">
                                        {{ fieldError('peers[' + index + '].publicKey') }}
                                    </p>
                                </div>
                                <div class="settings-wireguard-provider-field">
                                    <label class="settings-field-label" :for="'wg-provider-peer-endpoint-' + index">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_ENDPOINT') }}
                                    </label>
                                    <input
                                        :id="'wg-provider-peer-endpoint-' + index"
                                        v-model="peer.endpoint"
                                        class="settings-input"
                                        type="text"
                                        autocomplete="off"
                                        spellcheck="false"
                                        :data-testid="'wg-provider-form-peer-endpoint-' + index"
                                        :aria-invalid="hasFieldError('peers[' + index + '].endpoint')"
                                    >
                                    <p v-if="fieldError('peers[' + index + '].endpoint')" class="settings-field-error" role="alert">
                                        {{ fieldError('peers[' + index + '].endpoint') }}
                                    </p>
                                </div>
                                <div class="settings-wireguard-provider-field">
                                    <label class="settings-field-label" :for="'wg-provider-peer-port-' + index">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_PORT') }}
                                    </label>
                                    <input
                                        :id="'wg-provider-peer-port-' + index"
                                        v-model="peer.port"
                                        class="settings-input"
                                        type="text"
                                        inputmode="numeric"
                                        :data-testid="'wg-provider-form-peer-port-' + index"
                                        :aria-invalid="hasFieldError('peers[' + index + '].port')"
                                    >
                                    <p v-if="fieldError('peers[' + index + '].port')" class="settings-field-error" role="alert">
                                        {{ fieldError('peers[' + index + '].port') }}
                                    </p>
                                </div>
                                <div class="settings-wireguard-provider-field">
                                    <label class="settings-field-label" :for="'wg-provider-peer-keepalive-' + index">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_KEEPALIVE') }}
                                    </label>
                                    <input
                                        :id="'wg-provider-peer-keepalive-' + index"
                                        v-model="peer.persistentKeepalive"
                                        class="settings-input"
                                        type="text"
                                        inputmode="numeric"
                                        :data-testid="'wg-provider-form-peer-keepalive-' + index"
                                        :aria-invalid="hasFieldError('peers[' + index + '].persistentKeepalive')"
                                    >
                                    <p v-if="fieldError('peers[' + index + '].persistentKeepalive')" class="settings-field-error" role="alert">
                                        {{ fieldError('peers[' + index + '].persistentKeepalive') }}
                                    </p>
                                </div>
                                <div class="settings-wireguard-provider-field">
                                    <label class="settings-field-label" :for="'wg-provider-peer-psk-' + index">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_PRESHARED_KEY') }}
                                    </label>
                                    <input
                                        :id="'wg-provider-peer-psk-' + index"
                                        v-model="peer.presharedKey"
                                        class="settings-input"
                                        type="password"
                                        autocomplete="new-password"
                                        spellcheck="false"
                                        :placeholder="peer.hasExistingPresharedKey
                                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_PSK_KEEP_PLACEHOLDER')
                                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_PSK_EMPTY_PLACEHOLDER')"
                                        :data-testid="'wg-provider-form-peer-psk-' + index"
                                        :aria-invalid="hasFieldError('peers[' + index + '].presharedKey')"
                                    >
                                    <p class="settings-info-text">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_PSK_HINT') }}
                                    </p>
                                    <p v-if="fieldError('peers[' + index + '].presharedKey')" class="settings-field-error" role="alert">
                                        {{ fieldError('peers[' + index + '].presharedKey') }}
                                    </p>
                                </div>
                            </div>
                            <div
                                v-if="peer.hasExistingPresharedKey || peer.presharedKey.length > 0"
                                class="settings-wireguard-provider-checkbox-row"
                            >
                                <input
                                    :id="'wg-provider-peer-clear-psk-' + index"
                                    v-model="peer.clearPresharedKey"
                                    type="checkbox"
                                    :data-testid="'wg-provider-form-peer-clear-psk-' + index"
                                >
                                <label :for="'wg-provider-peer-clear-psk-' + index">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_CLEAR_PSK') }}
                                </label>
                            </div>
                        </div>
                        <div class="settings-inline-actions">
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                data-testid="wg-provider-form-add-peer"
                                :disabled="form.peers.length >= 8"
                                @click="addPeer"
                            >
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_ADD') }}
                            </button>
                        </div>
                    </fieldset>

                    <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DEVICES_HINT') }}</p>

                    <div class="settings-inline-actions">
                        <button
                            type="button"
                            class="eb-button eb-button-primary"
                            data-testid="wg-provider-form-save"
                            :disabled="formBusy || isDeveloperInactive || transitionActive"
                            @click="submitForm"
                        >
                            {{ formBusy
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.SAVING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.SAVE') }}
                        </button>
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            data-testid="wg-provider-form-cancel"
                            :disabled="formBusy"
                            @click="closeForm"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.COMMON.CANCEL') }}
                        </button>
                    </div>
                </section>

                <section
                    v-if="importOpen"
                    class="settings-wireguard-provider-import"
                    aria-labelledby="wg-provider-import-title"
                    data-testid="wg-provider-import"
                >
                    <h5 id="wg-provider-import-title" ref="importHeading" tabindex="-1">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.TITLE') }}
                    </h5>
                    <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.HINT') }}</p>
                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-import-name">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.NAME') }}
                        </label>
                        <input
                            id="wg-provider-import-name"
                            v-model="importName"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            data-testid="wg-provider-import-name"
                        >
                    </div>
                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-import-file">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.FILE') }}
                        </label>
                        <input
                            id="wg-provider-import-file"
                            class="settings-wireguard-provider-file"
                            type="file"
                            accept=".conf,text/plain"
                            data-testid="wg-provider-import-file"
                            @change="onImportFileChange"
                        >
                        <p v-if="importFileError" class="settings-field-error" role="alert" data-testid="wg-provider-import-file-error">
                            {{ importFileError }}
                        </p>
                    </div>
                    <div class="settings-wireguard-provider-field">
                        <label class="settings-field-label" for="wg-provider-import-text">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.CONFIG') }}
                        </label>
                        <textarea
                            id="wg-provider-import-text"
                            class="settings-input settings-wireguard-provider-textarea"
                            rows="8"
                            spellcheck="false"
                            autocomplete="off"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.CONFIG_PLACEHOLDER')"
                            :value="importText"
                            data-testid="wg-provider-import-text"
                            aria-describedby="wg-provider-import-text-hint"
                            @input="onImportTextInput"
                        ></textarea>
                        <p id="wg-provider-import-text-hint" class="settings-info-text">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.CONFIG_HINT', { max: 64 }) }}
                        </p>
                    </div>

                    <div
                        v-if="importError"
                        ref="importAlert"
                        class="settings-field-error settings-wireguard-alert"
                        role="alert"
                        tabindex="-1"
                        data-testid="wg-provider-import-error"
                    >
                        <p>{{ errorText(importError) }}</p>
                        <p v-if="errorDetailText(importError)" class="settings-wireguard-provider-detail">
                            {{ errorDetailText(importError) }}
                        </p>
                    </div>

                    <div
                        v-if="importResult"
                        ref="importResultRef"
                        class="settings-wireguard-provider-import-result"
                        role="region"
                        :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.PREVIEW_REGION_ARIA')"
                        tabindex="-1"
                        data-testid="wg-provider-import-result"
                    >
                        <p
                            :class="importResult.valid ? 'settings-success-text' : 'settings-field-error'"
                            role="status"
                            data-testid="wg-provider-import-status"
                        >
                            {{ importResult.valid
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.VALID')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.INVALID') }}
                        </p>
                        <ul v-if="importResult.errors.length > 0" class="settings-wireguard-provider-error-list" data-testid="wg-provider-import-errors">
                            <li v-for="(entry, index) in importResult.errors" :key="'import-error-' + index">
                                {{ importErrorText(entry) }}
                            </li>
                        </ul>
                        <ul v-if="importResult.warnings.length > 0" class="settings-wireguard-provider-warning-list" data-testid="wg-provider-import-warnings">
                            <li v-for="(warning, index) in importResult.warnings" :key="'import-warning-' + index">
                                {{ importWarningText(warning) }}
                            </li>
                        </ul>
                        <div v-if="importResult.preview" data-testid="wg-provider-import-preview">
                            <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.PREVIEW_TITLE') }}</h6>
                            <dl class="settings-definition-grid settings-wireguard-status-grid">
                                <div class="settings-label-value">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.NAME') }}</dt>
                                    <dd class="settings-value settings-break">{{ profileDisplayName(importResult.preview) }}</dd>
                                </div>
                                <div class="settings-label-value">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PUBLIC_KEY') }}</dt>
                                    <dd class="settings-value settings-break">
                                        <code v-if="importResult.preview.publicKey" class="settings-wireguard-key">{{ importResult.preview.publicKey }}</code>
                                        <span v-else>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.NO_PUBLIC_KEY') }}</span>
                                    </dd>
                                </div>
                                <div class="settings-label-value">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.KEYS') }}</dt>
                                    <dd class="settings-value">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.KEYS_SUMMARY', {
                                            priv: yesNo(importResult.preview.hasPrivateKey),
                                            psk: yesNo(importResult.preview.hasPresharedKey)
                                        }) }}
                                    </dd>
                                </div>
                                <div class="settings-label-value settings-wireguard-wide">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ADDRESSES') }}</dt>
                                    <dd class="settings-value settings-break">{{ formatList(importResult.preview.addresses) }}</dd>
                                </div>
                                <div class="settings-label-value">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.DNS') }}</dt>
                                    <dd class="settings-value settings-break">{{ formatList(importResult.preview.dnsServers) }}</dd>
                                </div>
                                <div class="settings-label-value">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ROUTING') }}</dt>
                                    <dd class="settings-value">{{ routingModeLabel(importResult.preview.routingMode) }}</dd>
                                </div>
                                <div class="settings-label-value">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.MTU') }}</dt>
                                    <dd class="settings-value">{{ profileMtuText(importResult.preview) }}</dd>
                                </div>
                                <div class="settings-label-value settings-wireguard-wide">
                                    <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEERS_TITLE') }}</dt>
                                    <dd class="settings-value settings-break">
                                        <span v-for="(peer, index) in importResult.preview.peers" :key="'preview-peer-' + index" class="settings-wireguard-provider-preview-peer">
                                            <code class="settings-wireguard-key">{{ peer.publicKey || '—' }}</code>
                                            {{ peer.endpoint }}:{{ peer.port }} ({{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_KEEPALIVE_SHORT', { seconds: peer.persistentKeepalive ?? 0 }) }}, {{ yesNo(peer.hasPresharedKey) }})
                                        </span>
                                    </dd>
                                </div>
                            </dl>
                        </div>
                    </div>

                    <div class="settings-inline-actions">
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            data-testid="wg-provider-import-preview"
                            :disabled="importBusy !== '' || isDeveloperInactive"
                            @click="previewImport"
                        >
                            {{ importBusy === 'preview'
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.PREVIEWING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.PREVIEW') }}
                        </button>
                        <button
                            type="button"
                            class="eb-button eb-button-primary"
                            data-testid="wg-provider-import-commit"
                            :disabled="!importCanCommit"
                            @click="commitImport"
                        >
                            {{ importBusy === 'commit'
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.COMMITTING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.IMPORT.COMMIT') }}
                        </button>
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            data-testid="wg-provider-import-close"
                            :disabled="importBusy !== ''"
                            @click="closeImport"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.COMMON.CLOSE') }}
                        </button>
                    </div>
                </section>

                <p v-if="profilesLoading && !profilesLoaded" class="settings-info-text" role="status" data-testid="wg-provider-profiles-loading">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.LOADING') }}
                </p>
                <p
                    v-else-if="profilesLoaded && profiles.length === 0"
                    class="settings-info-text"
                    data-testid="wg-provider-profiles-empty"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.EMPTY') }}
                </p>

                <div v-if="profiles.length > 0" class="settings-wireguard-provider-profile-list">
                    <article
                        v-for="profile in profiles"
                        :key="profile.id"
                        class="settings-wireguard-provider-profile"
                        :data-testid="'wg-provider-profile-' + profile.id"
                    >
                        <div class="settings-wireguard-provider-profile-header">
                            <h5 class="settings-break">{{ profileDisplayName(profile) }}</h5>
                            <div class="settings-wireguard-provider-chips">
                                <span class="settings-wireguard-provider-chip" :data-testid="'wg-provider-profile-enabled-' + profile.id">
                                    {{ profile.enabled
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ENABLED_CHIP')
                                        : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.DISABLED_CHIP') }}
                                </span>
                                <span
                                    v-if="isProfileRuntimeActive(profile)"
                                    class="settings-wireguard-provider-chip settings-wireguard-provider-state-chip"
                                    :class="stateClass(status ? status.state : '')"
                                    :data-testid="'wg-provider-profile-state-' + profile.id"
                                >
                                    <span aria-hidden="true">{{ stateSymbol(status ? status.state : '') }}</span>
                                    <span>{{ stateLabel(status ? status.state : '') }}</span>
                                </span>
                                <span
                                    v-if="profile.hasPrivateKey !== true"
                                    class="settings-wireguard-provider-chip is-warn"
                                    :data-testid="'wg-provider-profile-no-key-' + profile.id"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.NO_PRIVATE_KEY_CHIP') }}
                                </span>
                            </div>
                        </div>
                        <p v-if="profile.description" class="settings-info-text settings-break" :data-testid="'wg-provider-profile-description-' + profile.id">
                            {{ profile.description }}
                        </p>

                        <div class="settings-inline-actions settings-wireguard-provider-actions">
                            <button
                                v-if="profile.enabled !== true || isErrorRetryProfile(profile)"
                                type="button"
                                class="eb-button eb-button-primary"
                                :data-testid="'wg-provider-enable-' + profile.id"
                                :disabled="profileBusyFor(profile.id) !== '' || isDeveloperInactive || transitionActive"
                                @click="enableProfile(profile)"
                            >
                                {{ profileBusyFor(profile.id) === 'enabling'
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.ENABLING')
                                    : profileBusyFor(profile.id) === 'checking'
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.CHECKING')
                                        : isErrorRetryProfile(profile) && profile.enabled === true
                                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.RETRY_ENABLE')
                                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.ENABLE') }}
                            </button>
                            <button
                                v-if="profile.enabled === true || isProfileRuntimeActive(profile)"
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-testid="'wg-provider-disable-' + profile.id"
                                :disabled="profileBusyFor(profile.id) !== '' || isDeveloperInactive || transitionActive"
                                @click="disableProfile(profile)"
                            >
                                {{ profileBusyFor(profile.id) === 'disabling'
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.DISABLING')
                                    : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.DISABLE') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-testid="'wg-provider-preflight-' + profile.id"
                                :disabled="profileBusyFor(profile.id) !== '' || preflightLoading || isDeveloperInactive"
                                @click="runPreflight(profile)"
                            >
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.RUN') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-testid="'wg-provider-devices-toggle-' + profile.id"
                                :disabled="isDeveloperInactive"
                                @click="openDevicesPanel(profile)"
                            >
                                {{ devicesProfileId === profile.id
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.CLOSE')
                                    : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.TITLE') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-testid="'wg-provider-edit-' + profile.id"
                                :disabled="profileBusyFor(profile.id) !== '' || isDeveloperInactive || transitionActive"
                                @click="openEditForm(profile)"
                            >
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.EDIT') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-testid="'wg-provider-config-' + profile.id"
                                :disabled="profileConfigBusyFor(profile.id) !== '' || isDeveloperInactive"
                                @click="downloadClientConfig(profile)"
                            >
                                {{ profileConfigBusyFor(profile.id) === 'config'
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.DOWNLOADING')
                                    : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.DOWNLOAD') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :id="'wg-provider-qr-btn-' + profile.id"
                                :data-testid="'wg-provider-qr-btn-' + profile.id"
                                :disabled="profileConfigBusyFor(profile.id) !== '' || isDeveloperInactive"
                                @click="showQr(profile)"
                            >
                                {{ profileConfigBusyFor(profile.id) === 'qr'
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.SHOWING_QR')
                                    : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.SHOW_QR') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-testid="'wg-provider-keypair-' + profile.id"
                                :disabled="profileConfigBusyFor(profile.id) !== '' || isDeveloperInactive || transitionActive"
                                @click="regenerateKeypair(profile)"
                            >
                                {{ profileConfigBusyFor(profile.id) === 'keypair'
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.KEYPAIR.BUSY')
                                    : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.KEYPAIR.ACTION') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-danger-outline"
                                :data-testid="'wg-provider-delete-' + profile.id"
                                :disabled="profileBusyFor(profile.id) !== '' || isDeveloperInactive || transitionActive"
                                @click="deleteProfile(profile)"
                            >
                                {{ profileBusyFor(profile.id) === 'deleting'
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.DELETING')
                                    : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILES.DELETE') }}
                            </button>
                        </div>

                        <dl class="settings-definition-grid settings-wireguard-status-grid">
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ID') }}</dt>
                                <dd class="settings-value">{{ profile.id }}</dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.NAME') }}</dt>
                                <dd class="settings-value settings-break">{{ profileDisplayName(profile) }}</dd>
                            </div>
                            <div class="settings-label-value settings-wireguard-wide">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PUBLIC_KEY') }}</dt>
                                <dd class="settings-value settings-break">
                                    <code v-if="profile.publicKey" class="settings-wireguard-key" :data-testid="'wg-provider-profile-public-key-' + profile.id">{{ profile.publicKey }}</code>
                                    <span v-else>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.NO_PUBLIC_KEY') }}</span>
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.KEYS') }}</dt>
                                <dd class="settings-value" :data-testid="'wg-provider-profile-keys-' + profile.id">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.KEYS_SUMMARY', {
                                        priv: yesNo(profile.hasPrivateKey),
                                        psk: yesNo(profile.hasPresharedKey)
                                    }) }}
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ADDRESSES') }}</dt>
                                <dd class="settings-value settings-break" :data-testid="'wg-provider-profile-addresses-' + profile.id">
                                    {{ formatList(profile.addresses) }}
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.DNS') }}</dt>
                                <dd class="settings-value settings-break" :data-testid="'wg-provider-profile-dns-' + profile.id">
                                    {{ formatList(profile.dnsServers) }} ({{ dnsModeLabel(profile.dnsMode) }})
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.MTU') }}</dt>
                                <dd class="settings-value" :data-testid="'wg-provider-profile-mtu-' + profile.id">
                                    {{ profileMtuText(profile) }}
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ROUTING') }}</dt>
                                <dd class="settings-value" :data-testid="'wg-provider-profile-routing-' + profile.id">
                                    {{ routingModeLabel(profile.routingMode) }}
                                </dd>
                            </div>
                            <div class="settings-label-value settings-wireguard-wide">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.EFFECTIVE_ALLOWED_IPS') }}</dt>
                                <dd class="settings-value settings-break" :data-testid="'wg-provider-profile-allowed-ips-' + profile.id">
                                    <code class="settings-wireguard-ip">{{ profileAllowedIpsText(profile) }}</code>
                                </dd>
                            </div>
                            <div v-if="normalizeWireGuardProviderRoutingMode(profile.routingMode) === 'CUSTOM'" class="settings-label-value settings-wireguard-wide">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.CUSTOM_ROUTES') }}</dt>
                                <dd class="settings-value settings-break" :data-testid="'wg-provider-profile-custom-routes-' + profile.id">
                                    <code class="settings-wireguard-ip">{{ formatList(profile.customAllowedIps) }}</code>
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.KILL_SWITCH') }}</dt>
                                <dd class="settings-value" :data-testid="'wg-provider-profile-kill-switch-' + profile.id">
                                    {{ yesNo(profile.killSwitch) }}
                                </dd>
                            </div>
                            <div class="settings-label-value">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.ACCEPT_DNS_LEAK') }}</dt>
                                <dd class="settings-value" :data-testid="'wg-provider-profile-accept-dns-leak-' + profile.id">
                                    {{ yesNo(profile.acceptDnsLeak) }}
                                </dd>
                            </div>
                            <div class="settings-label-value settings-wireguard-wide">
                                <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.DEVICES') }}</dt>
                                <dd class="settings-value settings-break" :data-testid="'wg-provider-profile-devices-' + profile.id">
                                    {{ formatDeviceIds(profile.deviceIds) }}
                                </dd>
                            </div>
                        </dl>

                        <p
                            v-if="profile.killSwitch === false"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="status"
                            :data-testid="'wg-provider-profile-killswitch-off-warning-' + profile.id"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.KILL_SWITCH_OFF_WARNING') }}
                        </p>
                        <p
                            v-if="profile.acceptDnsLeak === true"
                            class="settings-warning-banner settings-wireguard-alert"
                            role="status"
                            :data-testid="'wg-provider-profile-dns-leak-warning-' + profile.id"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.DNS_LEAK_ACCEPTED_WARNING') }}
                        </p>

                        <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEERS_TITLE') }}</h6>
                        <div class="settings-wireguard-table-scroll">
                            <table class="settings-wireguard-provider-peers-table">
                                <caption class="settings-wireguard-visually-hidden">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEERS_CAPTION', { name: profileDisplayName(profile) }) }}
                                </caption>
                                <thead>
                                    <tr>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEER_PUBLIC_KEY') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEER_ENDPOINT') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEER_PORT') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEER_KEEPALIVE') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.PEER_PSK') }}</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    <tr v-for="(peer, index) in profile.peers" :key="'profile-peer-' + index">
                                        <td><code class="settings-wireguard-key" :data-testid="'wg-provider-profile-peer-key-' + profile.id + '-' + index">{{ peer.publicKey || '—' }}</code></td>
                                        <td class="settings-break">{{ peer.endpoint || '—' }}</td>
                                        <td>{{ peer.port ?? '—' }}</td>
                                        <td>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.PEER_KEEPALIVE_SHORT', { seconds: peer.persistentKeepalive ?? 0 }) }}</td>
                                        <td :data-testid="'wg-provider-profile-peer-psk-' + profile.id + '-' + index">{{ yesNo(peer.hasPresharedKey) }}</td>
                                    </tr>
                                    <tr v-if="profile.peers.length === 0">
                                        <td colspan="5">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PROFILE.NO_PEERS') }}</td>
                                    </tr>
                                </tbody>
                            </table>
                        </div>

                        <section
                            v-if="devicesProfileId === profile.id"
                            class="settings-wireguard-provider-devices"
                            :aria-labelledby="'wg-provider-devices-title-' + profile.id"
                            :data-testid="'wg-provider-devices-' + profile.id"
                        >
                            <h6 :id="'wg-provider-devices-title-' + profile.id">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.HEADING', { name: profileDisplayName(profile) }) }}
                            </h6>
                            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.HINT') }}</p>
                            <div
                                v-if="devicesLoadError"
                                ref="devicesLoadAlertRef"
                                class="settings-field-error settings-wireguard-alert"
                                role="alert"
                                tabindex="-1"
                            >
                                <p>{{ errorText(devicesLoadError) }}</p>
                                <button
                                    type="button"
                                    class="eb-button eb-button-secondary"
                                    data-testid="wg-provider-devices-retry"
                                    :disabled="devicesLoading || isDeveloperInactive"
                                    @click="loadTrackedDevices(true)"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.STATUS.RETRY') }}
                                </button>
                            </div>
                            <p v-if="devicesLoading && !devicesLoaded" class="settings-info-text" role="status">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.LOADING') }}
                            </p>
                            <p
                                v-else-if="devicesLoaded && trackedDevices.length === 0"
                                class="settings-info-text"
                                :data-testid="'wg-provider-devices-empty-' + profile.id"
                            >
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.EMPTY') }}
                            </p>
                            <div v-else class="settings-wireguard-provider-device-list">
                                <div
                                    v-for="device in trackedDevices"
                                    :key="'device-' + device.id"
                                    class="settings-wireguard-provider-checkbox-row"
                                >
                                    <input
                                        :id="'wg-provider-device-' + profile.id + '-' + device.id"
                                        type="checkbox"
                                        :checked="devicesSelection.indexOf(String(device.id)) !== -1"
                                        :data-testid="'wg-provider-device-' + profile.id + '-' + device.id"
                                        :disabled="devicesBusy || isDeveloperInactive"
                                        @change="onDeviceToggle(String(device.id), $event)"
                                    >
                                    <label :for="'wg-provider-device-' + profile.id + '-' + device.id">
                                        {{ deviceOptionName(device) }}
                                        <span v-if="deviceOptionIp(device)" class="settings-info-text">({{ deviceOptionIp(device) }})</span>
                                    </label>
                                </div>
                            </div>

                            <div
                                v-if="devicesConflict"
                                ref="devicesConflictRef"
                                class="settings-warning-banner settings-wireguard-alert"
                                role="alert"
                                tabindex="-1"
                                :data-testid="'wg-provider-devices-conflict-' + profile.id"
                            >
                                <p>{{ errorText(devicesConflictError) }}</p>
                                <ul class="settings-wireguard-provider-error-list">
                                    <li v-for="(conflict, index) in devicesConflict" :key="'conflict-' + index">
                                        {{ conflict.deviceName || conflict.deviceId }} — {{ conflictReasonLabel(conflict.reason) }}
                                    </li>
                                </ul>
                                <div class="settings-inline-actions">
                                    <button
                                        type="button"
                                        class="eb-button eb-button-primary"
                                        :data-testid="'wg-provider-devices-force-' + profile.id"
                                        :disabled="devicesBusy || isDeveloperInactive || transitionActive"
                                        @click="confirmForceDevices(profile)"
                                    >
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.CONFLICT_FORCE') }}
                                    </button>
                                    <button
                                        type="button"
                                        class="eb-button eb-button-secondary"
                                        :data-testid="'wg-provider-devices-force-cancel-' + profile.id"
                                        :disabled="devicesBusy"
                                        @click="cancelForceDevices"
                                    >
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.COMMON.CANCEL') }}
                                    </button>
                                </div>
                            </div>

                            <div
                                v-if="devicesError"
                                ref="devicesAlertRef"
                                class="settings-field-error settings-wireguard-alert"
                                role="alert"
                                tabindex="-1"
                            >
                                <p>{{ errorText(devicesError) }}</p>
                                <p v-if="errorDetailText(devicesError)" class="settings-wireguard-provider-detail">
                                    {{ errorDetailText(devicesError) }}
                                </p>
                            </div>
                            <p
                                v-if="devicesNotice"
                                ref="devicesNoticeRef"
                                class="settings-success-text"
                                role="status"
                                aria-live="polite"
                                tabindex="-1"
                                :data-testid="'wg-provider-devices-notice-' + profile.id"
                            >
                                {{ devicesNotice }}
                            </p>
                            <div class="settings-inline-actions">
                                <button
                                    type="button"
                                    class="eb-button eb-button-primary"
                                    :data-testid="'wg-provider-devices-save-' + profile.id"
                                    :disabled="devicesBusy || isDeveloperInactive || transitionActive"
                                    @click="saveDevices(profile, false)"
                                >
                                    {{ devicesBusy
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.SAVING')
                                        : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.SAVE') }}
                                </button>
                                <button
                                    type="button"
                                    class="eb-button eb-button-secondary"
                                    :data-testid="'wg-provider-devices-close-' + profile.id"
                                    :disabled="devicesBusy"
                                    @click="closeDevicesPanel"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.COMMON.CLOSE') }}
                                </button>
                            </div>
                        </section>
                    </article>
                </div>
            </section>

            <section
                v-if="preflightProfileId != null || preflightLoading || preflightError"
                class="config-frame settings-wireguard-provider-preflight"
                aria-labelledby="wg-provider-preflight-title"
                data-testid="wg-provider-preflight-panel"
            >
                <h4 id="wg-provider-preflight-title" ref="preflightHeading" tabindex="-1">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.TITLE') }}
                    <span v-if="preflightProfile">— {{ profileDisplayName(preflightProfile) }}</span>
                </h4>
                <p v-if="preflightLoading" class="settings-info-text" role="status">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.LOADING') }}
                </p>
                <div
                    v-if="preflightError"
                    ref="preflightAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ errorText(preflightError) }}</p>
                    <p v-if="errorDetailText(preflightError)" class="settings-wireguard-provider-detail">
                        {{ errorDetailText(preflightError) }}
                    </p>
                    <button
                        v-if="preflightProfileId != null"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-testid="wg-provider-preflight-retry"
                        :disabled="preflightLoading || isDeveloperInactive"
                        @click="fetchPreflight(preflightProfileId as number)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.RERUN') }}
                    </button>
                </div>
                <template v-if="preflightReport">
                    <p :class="preflightSummaryClass" role="status" data-testid="wg-provider-preflight-summary">
                        {{ preflightSummaryText }}
                    </p>
                    <div class="settings-wireguard-table-scroll">
                        <table class="settings-wireguard-provider-preflight-table">
                            <caption class="settings-wireguard-visually-hidden">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.CAPTION') }}
                            </caption>
                            <thead>
                                <tr>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.COL_STATUS') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.COL_CHECK') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.COL_VALUE') }}</th>
                                </tr>
                            </thead>
                            <tbody>
                                <tr
                                    v-for="check in preflightReport.checks"
                                    :key="'check-' + check.id"
                                    :data-testid="'wg-provider-preflight-check-' + check.id"
                                >
                                    <td>
                                        <span class="settings-wireguard-provider-check-status" :class="checkStatusClass(check.status)">
                                            <span aria-hidden="true">{{ checkStatusSymbol(check.status) }}</span>
                                            <span>{{ checkStatusLabel(check.status) }}</span>
                                        </span>
                                    </td>
                                    <td>{{ preflightCheckLabel(check) }}</td>
                                    <td><code class="settings-wireguard-ip settings-break">{{ check.value || '—' }}</code></td>
                                </tr>
                            </tbody>
                        </table>
                    </div>
                    <p v-if="preflightReport.requiresConfirmation" class="settings-warning-text" role="status">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.PREFLIGHT.CONFIRMATION_NOTE') }}
                    </p>
                </template>
            </section>

            <section class="config-frame settings-wireguard-provider-reset" aria-labelledby="wg-provider-reset-title">
                <h4 id="wg-provider-reset-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.RESET.TITLE') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.RESET.HINT') }}</p>
                <div
                    v-if="resetError"
                    ref="resetAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ errorText(resetError) }}</p>
                    <p v-if="errorDetailText(resetError)" class="settings-wireguard-provider-detail">
                        {{ errorDetailText(resetError) }}
                    </p>
                </div>
                <p
                    v-if="resetNotice"
                    ref="resetNoticeRef"
                    class="settings-success-text"
                    role="status"
                    aria-live="polite"
                    tabindex="-1"
                    data-testid="wg-provider-reset-notice"
                >
                    {{ i18n.t(resetNotice) }}
                </p>
                <div class="settings-inline-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-danger-outline"
                        data-testid="wg-provider-reset"
                        :disabled="resetBusy || isDeveloperInactive || transitionActive"
                        @click="resetProvider"
                    >
                        {{ resetBusy
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.RESET.BUSY')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.RESET.ACTION') }}
                    </button>
                </div>
            </section>

            <div
                v-if="qr"
                class="settings-wireguard-provider-modal-backdrop"
                data-testid="wg-provider-qr-modal"
                @click.self="closeQr"
            >
                <div
                    class="settings-wireguard-provider-modal"
                    role="dialog"
                    aria-modal="true"
                    aria-labelledby="wg-provider-qr-title"
                    @keydown="onQrKeydown"
                >
                    <h5 id="wg-provider-qr-title" ref="qrHeading" tabindex="-1">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.QR_TITLE', { name: qr.profileName }) }}
                    </h5>
                    <p class="settings-warning-banner settings-wireguard-alert" role="alert">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.QR_WARNING') }}
                    </p>
                    <img
                        :src="qr.url"
                        :alt="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.QR_ALT', { name: qr.profileName })"
                        class="settings-wireguard-provider-qr-image"
                    >
                    <p class="settings-info-text settings-break">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.QR_FILENAME') }}:
                        <code class="settings-wireguard-key" data-testid="wg-provider-qr-filename">{{ qr.filename }}</code>
                    </p>
                    <div class="settings-inline-actions">
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            data-testid="wg-provider-qr-close"
                            @click="closeQr"
                        >
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.COMMON.CLOSE') }}
                        </button>
                    </div>
                </div>
            </div>
        </template>
    </div>
</template>

<style scoped>
.settings-developer-wireguard-provider {
    display: flex;
    flex-direction: column;
    gap: 16px;
    min-width: 0;
}

.settings-wireguard-provider h4:focus,
.settings-wireguard-provider h4:focus-visible,
.settings-wireguard-provider h5:focus,
.settings-wireguard-provider h5:focus-visible,
.settings-wireguard-provider h6:focus,
.settings-wireguard-provider h6:focus-visible,
.settings-wireguard-provider [tabindex="-1"]:focus,
.settings-wireguard-provider [tabindex="-1"]:focus-visible {
    outline: 2px solid var(--settings-orange);
    outline-offset: 2px;
}

.settings-wireguard-provider .settings-definition-grid {
    margin: 0;
}

.settings-wireguard-provider .settings-definition-grid dt,
.settings-wireguard-provider .settings-definition-grid dd {
    margin: 0;
}

.settings-wireguard-provider-wide {
    grid-column: 1 / -1;
}

.settings-wireguard-provider-detail {
    margin: 4px 0 0;
    overflow-wrap: anywhere;
}

.settings-wireguard-key,
.settings-wireguard-ip {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.82rem;
    overflow-wrap: anywhere;
}

.settings-wireguard-provider-state-chip {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 3px 10px;
    border-radius: 999px;
    border: 1px solid currentColor;
    font-weight: 600;
    line-height: 1.4;
    background: var(--eb-bg-subtle, #f8f9fb);
    color: var(--settings-text, #1f2328);
}

.settings-wireguard-provider-state-chip.is-connected {
    color: #0a5c2e;
    background: #e9f7ef;
}

.settings-wireguard-provider-state-chip.is-degraded,
.settings-wireguard-provider-state-chip.is-switching,
.settings-wireguard-provider-state-chip.is-starting,
.settings-wireguard-provider-state-chip.is-stopping {
    color: #7a4a00;
    background: #fff6e5;
}

.settings-wireguard-provider-state-chip.is-error {
    color: #9b1c1c;
    background: #fdeeee;
}

.settings-wireguard-provider-chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
}

.settings-wireguard-provider-chip {
    display: inline-flex;
    align-items: center;
    padding: 2px 8px;
    border-radius: 999px;
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.24));
    background: var(--eb-bg-subtle, #f8f9fb);
    font-size: 0.85rem;
    line-height: 1.4;
}

.settings-wireguard-provider-chip.is-warn {
    border-color: #b45309;
    color: #7a4a00;
    background: #fff6e5;
}

.settings-wireguard-provider-header-actions {
    flex-wrap: wrap;
}

.settings-wireguard-provider-profile-list {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-width: 0;
}

.settings-wireguard-provider-profile,
.settings-wireguard-provider-form,
.settings-wireguard-provider-import {
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    border-radius: 4px;
    padding: 14px;
    background: var(--eb-bg-subtle, #f8f9fb);
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-width: 0;
}

.settings-wireguard-provider-profile-header {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
}

.settings-wireguard-provider-profile-header h5,
.settings-wireguard-provider-form h5,
.settings-wireguard-provider-import h5 {
    margin: 0;
}

.settings-wireguard-provider-profile h6,
.settings-wireguard-provider-form h6,
.settings-wireguard-provider-import h6 {
    margin: 6px 0 4px;
}

.settings-wireguard-provider-actions {
    flex-wrap: wrap;
}

.settings-wireguard-provider-field {
    display: flex;
    flex-direction: column;
    gap: 6px;
    min-width: 0;
}

.settings-wireguard-provider-field .settings-input,
.settings-wireguard-provider-field textarea,
.settings-wireguard-provider-field select {
    width: 100%;
    box-sizing: border-box;
    min-height: 44px;
}

.settings-wireguard-provider-textarea {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.85rem;
    resize: vertical;
}

.settings-wireguard-provider-fieldset {
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    border-radius: 4px;
    padding: 10px 12px;
    margin: 0;
    display: flex;
    flex-direction: column;
    gap: 10px;
    min-width: 0;
}

.settings-wireguard-provider-fieldset legend {
    padding: 0 4px;
    font-weight: 600;
}

.settings-wireguard-provider-grid {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
    gap: 10px;
    min-width: 0;
}

.settings-wireguard-provider-peer {
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    border-radius: 4px;
    padding: 10px;
    display: flex;
    flex-direction: column;
    gap: 8px;
    min-width: 0;
    background: var(--eb-bg, #ffffff);
}

.settings-wireguard-provider-peer-header {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
}

.settings-wireguard-provider-checkbox-row {
    display: flex;
    align-items: center;
    gap: 10px;
    min-height: 44px;
}

.settings-wireguard-provider-checkbox-row input[type="checkbox"] {
    width: 20px;
    height: 20px;
    min-width: 20px;
    min-height: 20px;
    margin: 0;
}

.settings-wireguard-provider-checkbox-row label {
    cursor: pointer;
    overflow-wrap: anywhere;
}

.settings-wireguard-provider .eb-button {
    min-height: 44px;
}

.settings-wireguard-provider-file {
    min-height: 44px;
    max-width: 100%;
}

.settings-wireguard-provider-error-list,
.settings-wireguard-provider-warning-list {
    margin: 0;
    padding-left: 20px;
}

.settings-wireguard-provider-error-list li,
.settings-wireguard-provider-warning-list li {
    margin: 2px 0;
    overflow-wrap: anywhere;
}

.settings-wireguard-table-scroll {
    width: 100%;
    max-width: 100%;
    overflow-x: auto;
    -webkit-overflow-scrolling: touch;
}

.settings-wireguard-provider-peers-table,
.settings-wireguard-provider-preflight-table {
    width: 100%;
    min-width: 520px;
    border-collapse: collapse;
    font-size: 0.9rem;
}

.settings-wireguard-provider-peers-table th,
.settings-wireguard-provider-peers-table td,
.settings-wireguard-provider-preflight-table th,
.settings-wireguard-provider-preflight-table td {
    text-align: left;
    padding: 6px 8px;
    border-bottom: 1px solid var(--settings-border, rgba(31, 35, 40, 0.12));
    vertical-align: top;
    overflow-wrap: anywhere;
}

.settings-wireguard-provider-check-status {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    font-weight: 600;
    white-space: nowrap;
}

.settings-wireguard-provider-check-status.is-pass {
    color: #0a5c2e;
}

.settings-wireguard-provider-check-status.is-warn {
    color: #7a4a00;
}

.settings-wireguard-provider-check-status.is-fail {
    color: #9b1c1c;
}

.settings-wireguard-provider-devices {
    border-top: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    padding-top: 10px;
    display: flex;
    flex-direction: column;
    gap: 8px;
}

.settings-wireguard-provider-device-list {
    display: flex;
    flex-direction: column;
    gap: 2px;
}

.settings-wireguard-provider-import-result {
    display: flex;
    flex-direction: column;
    gap: 8px;
}

.settings-wireguard-provider-preview-peer {
    display: block;
    margin-bottom: 2px;
}

.settings-wireguard-provider-modal-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(15, 23, 42, 0.55);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 16px;
    z-index: 1000;
}

.settings-wireguard-provider-modal {
    background: var(--eb-bg, #ffffff);
    color: var(--settings-text, #1f2328);
    border-radius: 6px;
    padding: 16px;
    max-width: 420px;
    width: 100%;
    max-height: 90vh;
    overflow: auto;
    display: flex;
    flex-direction: column;
    gap: 10px;
    box-shadow: 0 12px 32px rgba(0, 0, 0, 0.25);
}

.settings-wireguard-provider-modal h5 {
    margin: 0;
}

.settings-wireguard-provider-qr-image {
    width: 100%;
    max-width: 320px;
    height: auto;
    align-self: center;
    image-rendering: pixelated;
    background: #ffffff;
}

.settings-wireguard-visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
}

@media (max-width: 600px) {
    .settings-wireguard-provider-profile,
    .settings-wireguard-provider-form,
    .settings-wireguard-provider-import {
        padding: 10px;
    }

    .settings-wireguard-provider-grid {
        grid-template-columns: 1fr;
    }

    .settings-wireguard-provider-actions .eb-button,
    .settings-wireguard-provider-header-actions .eb-button {
        flex: 1 1 auto;
    }

    .settings-wireguard-provider-modal {
        max-width: 100%;
    }
}

@media (prefers-reduced-motion: reduce) {
    .settings-wireguard-provider *,
    .settings-wireguard-provider-modal-backdrop * {
        transition: none !important;
        animation: none !important;
        scroll-behavior: auto !important;
    }
}
</style>
