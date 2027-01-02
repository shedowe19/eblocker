<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import { isIpv4Address } from '../../services/utils';
import type { DeviceData, UserData, VpnProfile } from '../../types';
import DevicePersonalFirewall from '../DevicePersonalFirewall.vue';
import type {
    CentralConflict,
    CentralDomainRulePreview,
    CentralDomainRuleRequest,
    CentralDomainRuleView,
    CentralProtectionRequirement
} from '../../services/centralDomainRules';
import { centralRuleErrorText } from '../../services/centralDomainRules';
import {
    TorStatusService,
    torStrictEndpointErrorKey,
    torStrictModeReasonKey,
    torStrictStateKey,
    type TorStatusResponseDto
} from '../../services/torStatus';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const device = reactive<DeviceData>({});
const users = ref<UserData[]>([]);
const vpnHomeStatus = ref<Record<string, any>>({ isRunning: false, isFirstStart: false, host: null });
const vpnHomeCertificates = ref<string[]>([]);
const tableData = ref<DeviceData[]>([]);
const selectedTab = ref('device');
const isUpdatingDevice = ref(false);
const spinnerDelay = ref(false);
const dhcpActive = ref(false);
const sslGloballyEnabled = ref(false);
const pauseRemaining = ref<number | undefined>(undefined);
const pausingAllowed = ref<boolean | undefined>(undefined);
const pauseStatusPending = ref(false);
const deviceName = ref('');
const deviceStaticIpV4 = ref('');
const tmpMobileState = ref(false);
const osTypes = [
    { type: 'WINDOWS', name: 'windows', value: 'Windows' },
    { type: 'MAC', name: 'mac', value: 'MacOS' },
    { type: 'IOS', name: 'ios', value: 'iOS' },
    { type: 'ANDROID', name: 'android', value: 'Android' },
    { type: 'OTHER', name: 'other', value: 'SHARED.MOBILE.DEVICE_TYPE.OTHER' }
];
const operatingSystemType = ref(osTypes[4]);
const isEnablingDevice = ref(false);
const isDisablingDevice = ref(false);
const isDownloadingConf = ref(false);
const profiles = ref<Array<Record<string, any>>>([]);
const selectedProfile = ref<Record<string, any> | undefined>(undefined);
const torConfig = ref<Record<string, any> | undefined>(undefined);
const isTorEnabled = ref(false);
const vpnStatus = ref<Record<string, any> | undefined>(undefined);
const vpnConnection = ref<{ profile: Record<string, any>; elapsed: number; status?: Record<string, any> } | null>(null);
const vpnIsDisconnecting = ref(false);
const updatingTor = ref(false);
const strictStatus = ref<TorStatusResponseDto | null>(null);
const strictStatusLoading = ref(false);
const strictStatusFailed = ref(false);
const updatingStrict = ref(false);
const strictErrorKey = ref('');
const strictNoticeKey = ref('');
const torStatusService = new TorStatusService(ctx.api, ctx.logger);
let strictStatusDeviceId: string | undefined;
let strictStatusRequestId = 0;
const startingPoller = ref(false);
const selectedUserAgent = ref('');
const customUserAgent = ref('');
const userAgentList = ref<string[]>([]);
let updateDeviceInterval: ReturnType<typeof setInterval> | undefined;
let updateAnonInterval: ReturnType<typeof setInterval> | undefined;
let countdownTimer: ReturnType<typeof setInterval> | undefined;
let vpnPoller: ReturnType<typeof setTimeout> | ReturnType<typeof setInterval> | undefined;
let spinnerTimer: ReturnType<typeof setTimeout> | undefined;

const torObject = { id: 'tor', label: 'Tor', name: 'SHARED.ANONYMIZATION.IP_ANON.LABEL_TOR' };
const isGatewayOrEblocker = computed(() => device.isGateway === true || device.isEblocker === true);
const showFixedIpMultipleIpv4Warning = computed(() => dhcpActive.value === true &&
    device.ipAddressFixed === true &&
    (Array.isArray(device.ipAddresses) ? device.ipAddresses : [])
        .filter((address) => typeof address === 'string' && isIpv4Address(address)).length > 1);
const editable = computed(() => typeof device === 'object' && !device.isEblocker);
const devicePausedOrEnabled = computed(() => device.enabled === true || device.paused === true);
const isTorRouted = computed(() => isTorEnabled.value === true);
const strictToggleVisible = computed(() => isTorRouted.value || device.torStrictMode === true);
const strictEligible = computed(() => device.enabled === true && isTorRouted.value);
const strictToggleDisabled = computed(() => updatingStrict.value
    || (!strictEligible.value && device.torStrictMode !== true));
const strictModeData = computed(() => strictStatus.value?.strictMode || null);
const strictStateValue = computed(() => {
    const mode = strictModeData.value;
    if (!mode) {
        if (device.torStrictMode !== true) {
            return 'disabled';
        }
        return (strictStatusFailed.value || strictStatusLoading.value) ? 'unavailable' : 'enabled';
    }
    if (typeof mode.state === 'string' && mode.state.length > 0) {
        return mode.state;
    }
    if (mode.enabled !== true) {
        return 'disabled';
    }
    return mode.enforced === true ? 'active' : 'unknown';
});
const strictStateTone = computed(() => {
    switch (strictStateValue.value) {
        case 'active':
            return 'tor-status-badge-ok';
        case 'outage':
            return 'tor-status-badge-error';
        case 'unknown':
            return 'tor-status-badge-warn';
        default:
            return 'tor-status-badge-neutral';
    }
});
const strictStateLabel = computed(() => {
    if (!strictModeData.value) {
        if (device.torStrictMode !== true) {
            return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.FLAG_OFF');
        }
        if (strictStatusFailed.value || strictStatusLoading.value) {
            return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_UNAVAILABLE');
        }
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.FLAG_ON');
    }
    const key = torStrictStateKey(strictStateValue.value);
    return i18n.has(key) ? i18n.t(key) : i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.STATE.UNKNOWN');
});
const strictStateDetail = computed(() => {
    const mode = strictModeData.value;
    if (!mode) {
        if (device.torStrictMode === true && (strictStatusFailed.value || strictStatusLoading.value)) {
            return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_UNAVAILABLE_DETAIL');
        }
        return '';
    }
    if (mode.enforced === true) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_ENFORCED');
    }
    if (mode.reason) {
        const key = torStrictModeReasonKey(mode.reason);
        if (i18n.has(key)) {
            return i18n.t(key);
        }
    }
    if (mode.supported === false) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_UNSUPPORTED');
    }
    if (mode.enabled === true) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_PENDING');
    }
    return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_DISABLED');
});
const strictHint = computed(() => {
    if (!strictEligible.value && device.torStrictMode !== true) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_NOT_ELIGIBLE');
    }
    if (device.torStrictMode !== true) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_ELIGIBLE');
    }
    const mode = strictModeData.value;
    if (!mode) {
        return i18n.t(strictStatusFailed.value || strictStatusLoading.value
            ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_STATUS_UNAVAILABLE'
            : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_ENABLED');
    }
    if (mode.enforced === true) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_ENFORCED');
    }
    if (mode.reason === 'enforcement_failed') {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_FAILED');
    }
    if (mode.reason === 'enforcement_pending' || mode.enabled === true) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_PENDING');
    }
    return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.HINT_UNAVAILABLE');
});
const strictErrorText = computed(() => (strictErrorKey.value ? i18n.t(strictErrorKey.value) : ''));
const strictNoticeText = computed(() => (strictNoticeKey.value ? i18n.t(strictNoticeKey.value) : ''));
const deviceHeading = computed(() => device.name || device.displayName || '');
const pauseLabel = computed(() => {
    if (!device.paused) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_NOT_PAUSE_EBLOCKER');
    }
    if (typeof pauseRemaining.value === 'number' && pauseRemaining.value > 0) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_PAUSE_EBLOCKER_COUNTDOWN', {
            min: Math.floor(pauseRemaining.value / 60),
            sec: String(pauseRemaining.value % 60).padStart(2, '0')
        });
    }
    return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_PAUSE_EBLOCKER');
});

const tabs = computed(() => {
    const result: Array<{ id: string; labelKey: string; disabled?: boolean }> = [
        { id: 'device', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.DEVICE.TAB_LABEL' }
    ];
    if (!devicePausedOrEnabled.value || isGatewayOrEblocker.value) {
        return result;
    }
    if (hasFeature('FAM')) {
        result.push({ id: 'users', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.USERS.TAB_LABEL' });
    }
    result.push({ id: 'anon', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.TAB_LABEL', disabled: !hasFeature('BAS') });
    result.push({
        id: 'mobile',
        labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.TAB_LABEL',
        disabled: !(vpnHomeStatus.value.isRunning === true && hasFeature('PRO'))
    });
    result.push({ id: 'filters', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.TAB_LABEL', disabled: !hasFeature('PRO') });
    result.push({ id: 'personalFirewall', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.PERSONAL_FIREWALL.TAB_LABEL', disabled: !hasFeature('PRO') });
    result.push({ id: 'rules', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.TAB_LABEL' });
    if (sslGloballyEnabled.value) {
        result.push({ id: 'https', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.HTTPS.TAB_LABEL', disabled: !hasFeature('PRO') });
    }
    result.push({ id: 'icon', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.TAB_LABEL' });
    result.push({ id: 'messages', labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.TAB_LABEL', disabled: !hasFeature('BAS') });
    return result;
});

function hasFeature(key: string): boolean {
    return ctx.registration.hasProductKey(key);
}

function isCustomAgentValid(value: string | undefined): boolean {
    return /^.*\S+.*$/.test(value || '');
}

function isMobileDevice(userAgentName: string): boolean {
    return userAgentName === 'iPad' || userAgentName === 'iPhone' || userAgentName === 'Android';
}

function displayErrorNotification(key: string, error?: unknown): void {
    ctx.notifications.error(key, error);
}

/* ***** pagination ***** */
const currentIndex = computed(() => tableData.value.findIndex((entry) => entry.id === device.id));

function navigateDevice(direction: number): void {
    const index = currentIndex.value;
    if (index === -1) {
        return;
    }
    const next = tableData.value[index + direction];
    if (next) {
        onChangeDevice(next);
    }
}

function goBack(): void {
    ctx.router.goToState('devices');
}

function onChangeDevice(entry: DeviceData): void {
    strictStatusRequestId += 1;
    strictStatus.value = null;
    strictStatusDeviceId = undefined;
    strictStatusFailed.value = false;
    strictErrorKey.value = '';
    strictNoticeKey.value = '';
    updatingStrict.value = false;
    setupDevice(entry);
    initCentralRulesForDevice(entry);
    resetPauseTimer();
    updateAnonData();
}

/* ***** central domain rules ***** */
const centralDomain = ref('');
const centralAction = ref<'ALLOW' | 'BLOCK'>('BLOCK');
const centralIncludeSubdomains = ref(false);
const centralScope = ref<'DEVICE' | 'USER'>('DEVICE');
const centralTargetUserId = ref<number | undefined>(undefined);
const centralRules = ref<CentralDomainRuleView[]>([]);
const centralRulesLoading = ref(false);
const centralRulesError = ref('');
const centralPreview = ref<CentralDomainRulePreview | null>(null);
const centralPreviewRequest = ref<CentralDomainRuleRequest | null>(null);
const centralBusy = ref(false);
const centralFormError = ref('');
const centralNotice = ref('');
const centralLastAppliedRuleId = ref<number | null>(null);
const centralPrefilledFromHttps = ref(false);
const centralPrefillSource = ref<'https' | 'decisions' | ''>('');
const centralHighlightDomain = ref('');
let centralDeviceId: string | undefined;
let centralRulesRequestId = 0;
let centralPreviewRequestId = 0;

function initCentralRulesForDevice(entry: DeviceData | undefined): void {
    centralDeviceId = entry && entry.id !== undefined && entry.id !== null ? String(entry.id) : undefined;
    const targetUser = entry ? (entry.operatingUser ?? entry.assignedUser ?? entry.defaultSystemUser) : undefined;
    centralTargetUserId.value = typeof targetUser === 'number' ? targetUser : undefined;
    centralDomain.value = '';
    centralAction.value = 'BLOCK';
    centralIncludeSubdomains.value = false;
    centralScope.value = 'DEVICE';
    centralPreview.value = null;
    centralPreviewRequest.value = null;
    centralFormError.value = '';
    centralNotice.value = '';
    centralLastAppliedRuleId.value = null;
    centralPrefilledFromHttps.value = false;
    centralPrefillSource.value = '';
    centralHighlightDomain.value = '';
    centralBusy.value = false;
    centralPreviewRequestId++;
    void loadCentralRules();
}

function isCentralRuleHighlighted(entry: CentralDomainRuleView): boolean {
    const highlight = centralHighlightDomain.value;
    if (!highlight || !entry || !entry.rule || !entry.rule.domain) {
        return false;
    }
    const domain = String(entry.rule.domain).toLowerCase();
    const target = highlight.toLowerCase();
    return target === domain || (entry.rule.includeSubdomains === true && target.endsWith('.' + domain));
}

function applyRoutePrefill(
    param: Record<string, any> | undefined,
    query: Record<string, string>
): void {
    const initialTab = typeof param?.initialTab === 'string'
        ? param.initialTab
        : (typeof query.tab === 'string' ? query.tab : '');
    if (initialTab && tabs.value.some((tab) => tab.id === initialTab && !tab.disabled)) {
        selectedTab.value = initialTab;
    }
    const prefill = param && typeof param.prefill === 'object' && param.prefill !== null
        ? param.prefill as Record<string, any>
        : {};
    const domain = typeof prefill.domain === 'string' && prefill.domain.length > 0
        ? prefill.domain
        : (typeof query.domain === 'string' ? query.domain : '');
    if (domain.trim().length > 0) {
        centralDomain.value = domain.trim();
        const action = prefill.action !== undefined ? prefill.action : query.action;
        centralAction.value = action === 'ALLOW' ? 'ALLOW' : 'BLOCK';
        const includeSubdomains = prefill.includeSubdomains !== undefined
            ? prefill.includeSubdomains === true
            : query.includeSubdomains === 'true';
        centralIncludeSubdomains.value = includeSubdomains;
        centralScope.value = 'DEVICE';
        centralPrefilledFromHttps.value = true;
        centralPrefillSource.value = prefill.source === 'decisions' || query.source === 'decisions'
            ? 'decisions'
            : 'https';
        centralPreview.value = null;
        centralPreviewRequest.value = null;
        centralFormError.value = '';
        centralNotice.value = '';
        centralPreviewRequestId++;
    }
    const highlight = typeof param?.highlightDomain === 'string' && param.highlightDomain.length > 0
        ? param.highlightDomain
        : (typeof query.highlight === 'string' ? query.highlight : '');
    centralHighlightDomain.value = highlight;
}

function userDisplayName(userId: number | undefined): string {
    if (userId === undefined || userId === null) {
        return '-';
    }
    const user = users.value.find((entry) => entry.id === userId);
    if (!user) {
        return '#' + userId;
    }
    if (typeof user.name === 'string' && user.name.length > 0) {
        return user.name;
    }
    if (typeof user.nameKey === 'string' && user.nameKey.length > 0) {
        return i18n.t(user.nameKey, { name: user.name || '' });
    }
    return '#' + userId;
}

const centralPreviewDeviceName = computed(() => {
    const preview = centralPreview.value;
    const affectedName = preview && Array.isArray(preview.affectedDevices) && preview.affectedDevices.length > 0
        ? preview.affectedDevices[0].name
        : '';
    return String(affectedName || device.displayName || device.name || deviceHeading.value
        || (device.id !== undefined && device.id !== null ? device.id : '') || '');
});

const centralPreviewScopeText = computed(() => {
    const preview = centralPreview.value;
    if (!preview) {
        return '';
    }
    if (preview.scope === 'USER') {
        const userId = preview.userId ?? centralTargetUserId.value;
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.USER') + ' – ' + userDisplayName(userId);
    }
    const name = centralPreviewDeviceName.value;
    return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.DEVICE') + (name ? ' – ' + name : '');
});

const centralConfirmLabel = computed(() => {
    const preview = centralPreview.value;
    if (!preview) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.BUTTON.CONFIRM');
    }
    if (preview.scope === 'USER') {
        const userId = preview.userId ?? centralTargetUserId.value;
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.BUTTON.CONFIRM_USER', {
            user: userDisplayName(userId)
        });
    }
    return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.BUTTON.CONFIRM_DEVICE', {
        device: centralPreviewDeviceName.value || '-'
    });
});

async function loadCentralRules(): Promise<void> {
    const requestId = ++centralRulesRequestId;
    centralRulesLoading.value = true;
    centralRulesError.value = '';
    try {
        const list = await ctx.centralDomainRules.listRules();
        if (requestId !== centralRulesRequestId) {
            return;
        }
        centralRules.value = Array.isArray(list) ? list : [];
    } catch (error) {
        if (requestId === centralRulesRequestId) {
            ctx.logger.error('Could not load central domain rules', error);
            centralRulesError.value = centralRuleErrorText(i18n, error, 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.LOAD_ERROR');
        }
    } finally {
        if (requestId === centralRulesRequestId) {
            centralRulesLoading.value = false;
        }
    }
}

function buildCentralRuleRequest(confirmConflict: boolean): CentralDomainRuleRequest {
    return {
        domain: centralDomain.value,
        action: centralAction.value,
        includeSubdomains: centralIncludeSubdomains.value,
        scope: centralScope.value,
        deviceId: centralDeviceId,
        userId: centralScope.value === 'USER' ? centralTargetUserId.value : undefined,
        confirmConflict
    };
}

async function previewCentralRule(): Promise<void> {
    if (centralBusy.value) {
        return;
    }
    centralFormError.value = '';
    centralNotice.value = '';
    if (!centralDomain.value || centralDomain.value.trim().length === 0) {
        centralFormError.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.DOMAIN_REQUIRED');
        return;
    }
    if (centralScope.value === 'USER' && (centralTargetUserId.value === undefined || centralTargetUserId.value === null)) {
        centralFormError.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.USER_REQUIRED');
        return;
    }
    const request = buildCentralRuleRequest(false);
    const requestId = ++centralPreviewRequestId;
    const requestDeviceId = centralDeviceId;
    centralBusy.value = true;
    try {
        const preview = await ctx.centralDomainRules.preview(request);
        if (requestId !== centralPreviewRequestId || requestDeviceId !== centralDeviceId) {
            return;
        }
        if (!preview || !preview.domain) {
            centralFormError.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.INVALID');
            centralPreview.value = null;
            centralPreviewRequest.value = null;
            return;
        }
        centralPreview.value = preview;
        centralPreviewRequest.value = request;
    } catch (error) {
        if (requestId === centralPreviewRequestId && requestDeviceId === centralDeviceId) {
            ctx.logger.error('Could not preview central domain rule', error);
            centralFormError.value = centralRuleErrorText(i18n, error, 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.PREVIEW');
            centralPreview.value = null;
            centralPreviewRequest.value = null;
        }
    } finally {
        if (requestId === centralPreviewRequestId) {
            centralBusy.value = false;
        }
    }
}

function cancelCentralPreview(): void {
    centralPreviewRequestId++;
    centralPreview.value = null;
    centralPreviewRequest.value = null;
    centralFormError.value = '';
}

// A preview and its confirm button are bound to the previewed request snapshot.
// Any edit to the form invalidates them so a fresh preview is required first.
watch(
    [centralScope, centralTargetUserId, centralAction, centralDomain, centralIncludeSubdomains],
    () => {
        if (!centralPreview.value && !centralPreviewRequest.value) {
            return;
        }
        centralPreviewRequestId++;
        centralPreview.value = null;
        centralPreviewRequest.value = null;
        centralFormError.value = '';
    }
);

async function confirmCentralRule(): Promise<void> {
    const preview = centralPreview.value;
    const baseRequest = centralPreviewRequest.value;
    if (!preview || !baseRequest || centralBusy.value) {
        return;
    }
    if (preview.blocked) {
        centralFormError.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.DUPLICATE');
        return;
    }
    const request: CentralDomainRuleRequest = {
        ...baseRequest,
        confirmConflict: preview.requiresConfirmation === true
    };
    const requestDeviceId = centralDeviceId;
    centralBusy.value = true;
    centralFormError.value = '';
    centralNotice.value = '';
    try {
        const response = await ctx.centralDomainRules.apply(request);
        if (requestDeviceId !== centralDeviceId) {
            return;
        }
        const saved = response.data;
        centralPreview.value = null;
        centralPreviewRequest.value = null;
        centralDomain.value = '';
        centralIncludeSubdomains.value = false;
        centralPrefilledFromHttps.value = false;
        centralPrefillSource.value = '';
        centralLastAppliedRuleId.value = saved && saved.rule && typeof saved.rule.id === 'number' ? saved.rule.id : null;
        centralNotice.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.APPLY_SUCCESS', { domain: preview.domain });
        await loadCentralRules();
    } catch (error) {
        if (requestDeviceId === centralDeviceId) {
            ctx.logger.error('Could not apply central domain rule', error);
            centralFormError.value = centralRuleErrorText(i18n, error, 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.APPLY');
            centralPreview.value = null;
            centralPreviewRequest.value = null;
            await loadCentralRules();
        }
    } finally {
        centralBusy.value = false;
    }
}

async function undoCentralRule(ruleId?: number | null): Promise<void> {
    const id = ruleId === undefined || ruleId === null ? centralLastAppliedRuleId.value : ruleId;
    if (id === null || id === undefined || centralBusy.value) {
        return;
    }
    const requestDeviceId = centralDeviceId;
    centralBusy.value = true;
    centralFormError.value = '';
    centralNotice.value = '';
    try {
        await ctx.centralDomainRules.undoRule(id);
        if (requestDeviceId !== centralDeviceId) {
            return;
        }
        centralLastAppliedRuleId.value = null;
        centralNotice.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.UNDO_SUCCESS');
        await loadCentralRules();
    } catch (error) {
        if (requestDeviceId === centralDeviceId) {
            ctx.logger.error('Could not undo central domain rule', error);
            centralFormError.value = centralRuleErrorText(i18n, error, 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.UNDO');
            await loadCentralRules();
        }
    } finally {
        centralBusy.value = false;
    }
}

async function removeCentralRule(ruleId?: number): Promise<void> {
    if (ruleId === undefined || ruleId === null || centralBusy.value) {
        return;
    }
    const requestDeviceId = centralDeviceId;
    centralBusy.value = true;
    centralFormError.value = '';
    centralNotice.value = '';
    try {
        await ctx.centralDomainRules.deleteRule(ruleId);
        if (requestDeviceId !== centralDeviceId) {
            return;
        }
        if (centralLastAppliedRuleId.value === ruleId) {
            centralLastAppliedRuleId.value = null;
        }
        centralNotice.value = i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.REMOVE_SUCCESS');
        await loadCentralRules();
    } catch (error) {
        if (requestDeviceId === centralDeviceId) {
            ctx.logger.error('Could not remove central domain rule', error);
            centralFormError.value = centralRuleErrorText(i18n, error, 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.REMOVE');
            await loadCentralRules();
        }
    } finally {
        centralBusy.value = false;
    }
}

function centralConflictText(conflict: CentralConflict): string {
    const base = 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.CONFLICTS.';
    const domain = conflict.domain || '';
    const action = conflict.action === 'ALLOW'
        ? i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.ALLOW')
        : i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.BLOCK');
    switch (conflict.type) {
        case 'DUPLICATE':
            return i18n.t(base + 'DUPLICATE', { domain });
        case 'OPPOSITE_CENTRAL':
            return i18n.t(base + 'OPPOSITE_CENTRAL', { domain, action, id: conflict.ruleId ?? '' });
        case 'SAME_ACTION_OVERLAP':
            return i18n.t(base + 'SAME_ACTION_OVERLAP', { domain, action, id: conflict.ruleId ?? '' });
        case 'LOCAL_ALLOW':
            return i18n.t(base + 'LOCAL_ALLOW', { domain, user: conflict.localUserName || ('#' + (conflict.localUserId ?? '')) });
        case 'LOCAL_BLOCK':
            return i18n.t(base + 'LOCAL_BLOCK', { domain, user: conflict.localUserName || ('#' + (conflict.localUserId ?? '')) });
        default:
            return '';
    }
}

function centralProtectionText(requirement: CentralProtectionRequirement): string {
    const key = 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PROTECTION.' + requirement.code;
    return i18n.t(key, { device: requirement.deviceName || requirement.deviceId || '' });
}

function deviceMatchLabel(matchedBy: string[] | undefined): string {
    const labels: string[] = [];
    (matchedBy || []).forEach((code) => {
        if (code === 'OPERATING_USER') {
            labels.push(i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.VIA_OPERATING_USER'));
        } else if (code === 'ASSIGNED_USER') {
            labels.push(i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.VIA_ASSIGNED_USER'));
        } else {
            labels.push(i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.VIA_DEVICE'));
        }
    });
    return labels.join(', ');
}

function affectedDeviceNames(devices: Array<{ id?: string; name?: string }> | undefined): string {
    return (devices || []).map((device) => device.name || device.id || '-').join(', ');
}

/* ***** device setup ***** */
function setDisplayValues(entry: DeviceData): void {
    ctx.device.setDisplayValues(entry);
    deviceName.value = entry.name || '';
    deviceStaticIpV4.value = entry.staticIpAddress || '';
}

function getVendor(vendor: string | undefined, hardwareAddress: string | undefined): string {
    if (typeof vendor === 'string' && vendor.length > 0) {
        return vendor;
    }
    if (hardwareAddress && hardwareAddress.length > 1 && '26ae'.includes(hardwareAddress[1].toLowerCase())) {
        return i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_VENDOR_PRIVATE_MAC');
    }
    return vendor || '-';
}

function setupDevice(entry: DeviceData, _betterPerformance: boolean = false): void {
    if (!entry || typeof entry !== 'object') {
        return;
    }
    Object.assign(device, JSON.parse(JSON.stringify(entry)));
    device.pausedOrEnabled = device.enabled === true || device.paused === true;
    tmpMobileState.value = device.mobileState === true;
    device.hasCertificate = Array.isArray(vpnHomeCertificates.value) && vpnHomeCertificates.value.indexOf(String(device.id)) > -1;
    device.displayName = device.name || device.vendor || (Array.isArray(device.ipAddresses) && device.ipAddresses[0]) || '';
    setDisplayValues(device);
    const operating = users.value.find((user) => user.id === device.operatingUser);
    if (operating) {
        device.operatingUserEntity = operating;
    }
    if (device.messageShowInfo && device.messageShowAlert) {
        device.messageSeverity = 'ALL';
    } else if (device.messageShowAlert) {
        device.messageSeverity = 'ALERT_ONLY';
    } else {
        device.messageSeverity = 'NONE';
    }
    device.displayVendor = getVendor(device.vendor, device.hardwareAddress);
    device.displayVendorValue = device.vendor;
    getCloakedUserAgentByDeviceId(device);
    updatePauseStatus(true, device.id);
    getSslStatus(true);
    if (!_betterPerformance) {
        getDhcpStatus();
        getUserAgentList();
    }
}

function getSslStatus(reload: boolean): void {
    ctx.ssl.getStatus(reload).then((response) => {
        sslGloballyEnabled.value = response.data === true;
    }).catch((error) => {
        ctx.logger.error('unable to get ssl state ', error);
    });
}

function getDhcpStatus(): void {
    ctx.network.getDhcpState().then((response) => {
        dhcpActive.value = response.data === true;
    }).catch((error) => {
        ctx.logger.error('unable to get dhcp state ', error);
    });
}

/* ***** polling ***** */
function startUpdateDevice(): void {
    if (updateDeviceInterval !== undefined) {
        return;
    }
    updateDeviceInterval = setInterval(() => {
        if (typeof device.id === 'string' && !device.isEblocker) {
            ctx.device.getById(device.id).then((response) => {
                setupDevice(response.data, true);
            }).catch(() => undefined);
        }
    }, 4000);
}

function startUpdateAnon(): void {
    if (updateAnonInterval !== undefined) {
        return;
    }
    updateAnonInterval = setInterval(updateAnonData, 4000);
}

function stopPollers(): void {
    if (updateDeviceInterval !== undefined) {
        clearInterval(updateDeviceInterval);
        updateDeviceInterval = undefined;
    }
    if (updateAnonInterval !== undefined) {
        clearInterval(updateAnonInterval);
        updateAnonInterval = undefined;
    }
    if (countdownTimer !== undefined) {
        clearInterval(countdownTimer);
        countdownTimer = undefined;
    }
    if (vpnPoller !== undefined) {
        clearInterval(vpnPoller as ReturnType<typeof setInterval>);
        vpnPoller = undefined;
    }
    if (spinnerTimer !== undefined) {
        clearTimeout(spinnerTimer);
        spinnerTimer = undefined;
    }
}

/* ***** editing ***** */
function editName(): void {
    if (!editable.value) {
        return;
    }
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_NAME',
        value: device.name || '',
        maxLength: 50,
        minLength: 1
    }).then((name) => {
        device.name = name;
        deviceName.value = name;
        onChange(device);
    }).catch(() => undefined);
}

function editIpV4(): void {
    if (!dhcpActive.value || device.isGateway || device.isEblocker) {
        return;
    }
    ctx.dialogService.edit({
        labelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_STATIC_IPV4',
        value: device.staticIpAddress || '',
        maxLength: 15,
        minLength: 0,
        uniqueCheck: (value: string) => {
            if (value && !isIpv4Address(value)) {
                return Promise.reject('invalid-format');
            }
            return Promise.resolve();
        }
    }).then((ip) => {
        device.staticIpAddress = ip || null;
        deviceStaticIpV4.value = ip || '';
        onChange(device);
    }).catch(() => undefined);
}

function onChange(entry: DeviceData): Promise<void> {
    isUpdatingDevice.value = true;
    spinnerDelay.value = true;
    if (!entry.displayIconOn) {
        entry.iconMode = 'OFF';
    } else if (entry.displayIconFiveSeconds) {
        entry.iconMode = entry.displayIconBrowserOnly ? 'FIVE_SECONDS_BROWSER_ONLY' : 'FIVE_SECONDS';
    } else {
        entry.iconMode = entry.displayIconBrowserOnly ? 'ON' : 'ON_ALL_DEVICES';
    }
    return ctx.device.update(entry.id, entry).then((response) => {
        setupDevice(response.data, true);
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
    }).finally(() => {
        isUpdatingDevice.value = false;
        if (spinnerTimer !== undefined) {
            clearTimeout(spinnerTimer);
        }
        spinnerTimer = setTimeout(() => {
            spinnerDelay.value = false;
        }, 500);
    });
}

function onChangeEnabled(entry: DeviceData): void {
    isUpdatingDevice.value = true;
    entry.enabled = entry.pausedOrEnabled === true;
    if (entry.paused) {
        ctx.pause.setPause(0, entry.id).then(() => {
            stopPauseTimer();
            onChange(entry);
        }).catch(() => onChange(entry));
    } else {
        onChange(entry);
    }
    ctx.device.invalidateCache();
}

function onChangePaused(entry: DeviceData): void {
    pauseStatusPending.value = true;
    const promise = entry.paused
        ? ctx.pause.setPause(300, entry.id).then(() => {
            pauseRemaining.value = 300;
            startPauseTimer();
        })
        : ctx.pause.setPause(0, entry.id).then(() => stopPauseTimer());
    promise.catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
    }).finally(() => {
        pauseStatusPending.value = false;
    });
}

function stopPauseTimer(): void {
    if (countdownTimer !== undefined) {
        clearInterval(countdownTimer);
        countdownTimer = undefined;
    }
    if (typeof device === 'object' && device.id !== undefined) {
        device.paused = false;
    }
    pauseRemaining.value = undefined;
}

function updatePauseStatus(reload: boolean, deviceId: unknown): void {
    ctx.pause.getPause(reload, deviceId as string).then((pause) => {
        pauseRemaining.value = pause.pausing;
        pausingAllowed.value = pause.pausingAllowed;
        if (pause.pausing === 0) {
            if (countdownTimer !== undefined) {
                clearInterval(countdownTimer);
                countdownTimer = undefined;
            }
            device.paused = false;
        } else if (pause.pausing > 0) {
            device.paused = true;
            startPauseTimer();
        }
    }).catch(() => undefined);
}

function countDownPause(): void {
    if (typeof pauseRemaining.value === 'number') {
        pauseRemaining.value--;
        if (pauseRemaining.value <= 0) {
            stopPauseTimer();
            return;
        }
    }
    if (pauseRemaining.value === undefined || pauseRemaining.value % 10 === 0) {
        if (device.id !== undefined) {
            updatePauseStatus(true, device.id);
        }
    }
}

function startPauseTimer(): void {
    if (countdownTimer !== undefined) {
        return;
    }
    countdownTimer = setInterval(countDownPause, 1000);
}

function resetPauseTimer(): void {
    stopPauseTimer();
    if (device.id !== undefined) {
        updatePauseStatus(true, device.id);
    }
}

function onResetDevice(): void {
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.RESET_DEVICE_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.RESET_DEVICE_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.RESET_DEVICE_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.RESET_DEVICE_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        ctx.device.resetDevice(device).then((response) => {
            setupDevice(response.data, false);
        }).catch(() => undefined);
    }).catch(() => undefined);
}

function onChangeOwner(): void {
    device.operatingUser = device.assignedUser;
    onChange(device);
}

function logoutOperatingUser(): void {
    device.operatingUser = device.assignedUser;
    device.operatingUserEntity = device.assignedUserEntity;
    onChange(device);
}

function updateMessageSeverity(): void {
    if (device.messageSeverity === 'NONE') {
        device.messageShowInfo = false;
        device.messageShowAlert = false;
    } else if (device.messageSeverity === 'ALERT_ONLY') {
        device.messageShowInfo = false;
        device.messageShowAlert = true;
    } else if (device.messageSeverity === 'ALL') {
        device.messageShowInfo = true;
        device.messageShowAlert = true;
    }
    onChange(device);
}

function onChangeHttps(): void {
    let showDialog = false;
    let textKey: string | undefined;
    let additionalKey: string | undefined;
    let moreAdditionalKey: string | undefined;
    if (device.filterMode === 'AUTOMATIC') {
        showDialog = true;
        textKey = 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.TEXT_IS_AUTO';
    } else if (device.filterMode === 'ADVANCED') {
        showDialog = true;
        textKey = 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.TEXT_IS_PATTERN';
    }
    if (!device.controlBarAutoMode && device.iconMode !== 'OFF') {
        showDialog = true;
        additionalKey = 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.TEXT_CONTROLBAR_ON';
    } else if (device.controlBarAutoMode) {
        showDialog = true;
        additionalKey = 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.TEXT_CONTROLBAR_AUTO';
    }
    if (selectedUserAgent.value !== 'Off' && selectedUserAgent.value !== '') {
        showDialog = true;
        moreAdditionalKey = 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.TEXT_CLOAKING_ON';
    }
    if (showDialog && !device.sslEnabled) {
        ctx.dialogService.information({
            titleKey: 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.TITLE',
            textKey,
            additionalTextKey: additionalKey,
            moreAdditionalTextKey: moreAdditionalKey,
            okKey: 'ADMINCONSOLE.DIALOG.SSL_DEVICE_DISABLE_WARNING.ACTION.OK'
        }).catch(() => undefined);
    }
    onChange(device);
}

/* ***** IP anonymization / cloaking ***** */
function loadVpnProfiles(): Promise<void> {
    return ctx.vpn.getProfiles().then((response) => {
        const list = (response.data || []).filter((profile: VpnProfile) => !profile.temporary && profile.enabled)
            .sort((a: VpnProfile, b: VpnProfile) => String(a.name || '').localeCompare(String(b.name || '')));
        profiles.value = [torObject, ...list as unknown as Array<Record<string, any>>];
    }).catch((error) => {
        ctx.logger.error('Error loading VPN profiles', error);
    });
}

function loadTorConfig(): Promise<void> {
    if (device.id === undefined) {
        return Promise.resolve();
    }
    return ctx.tor.getDeviceConfig(device.id).then((response) => {
        torConfig.value = response.data;
        isTorEnabled.value = !!response.data && response.data.sessionUseTor === true;
    }).catch((error) => {
        ctx.logger.error('Error loading tor config', error);
    });
}

function loadVpnConfig(deviceId: string | number | undefined): Promise<void> {
    return ctx.vpn.getVpnStatusByDeviceId(deviceId).then((response) => {
        if (response.status === 200) {
            vpnStatus.value = response.data || undefined;
        } else if (response.status === 204) {
            vpnStatus.value = undefined;
        }
    }).catch((error) => {
        ctx.logger.error('Error loading VPN status', error);
    });
}

function updateAnonData(): void {
    if (device.isEblocker || device.isGateway || device.id === undefined) {
        return;
    }
    Promise.all([loadVpnProfiles(), loadVpnConfig(device.id), loadTorConfig()]).then(() => {
        if (vpnStatus.value && vpnStatus.value.active) {
            selectedProfile.value = getVpnProfileById(vpnStatus.value.profileId);
        }
        if (torConfig.value && torConfig.value.sessionUseTor) {
            selectedProfile.value = torObject;
        }
        if (!strictToggleVisible.value) {
            strictStatusRequestId += 1;
            strictStatus.value = null;
            strictStatusDeviceId = undefined;
            strictStatusLoading.value = false;
            strictStatusFailed.value = false;
        } else if (!strictStatus.value && !strictStatusLoading.value) {
            loadStrictStatus();
        }
    }).catch(() => undefined);
}

function loadStrictStatus(force: boolean = false): void {
    if (device.id === undefined || !strictToggleVisible.value) {
        strictStatusRequestId += 1;
        strictStatus.value = null;
        strictStatusDeviceId = undefined;
        strictStatusLoading.value = false;
        strictStatusFailed.value = false;
        return;
    }
    const id = String(device.id);
    if (!force && strictStatusDeviceId === id && strictStatus.value) {
        return;
    }
    if (strictStatusDeviceId !== id) {
        strictStatus.value = null;
        strictStatusFailed.value = false;
        strictStatusDeviceId = id;
    }
    const requestId = ++strictStatusRequestId;
    strictStatusLoading.value = true;
    // Keep a previous failure flagged until the retry succeeds so a persistent
    // failure never briefly falls back to the optimistic "Enabled" state.
    torStatusService.getStatus(id).then((response) => {
        if (requestId !== strictStatusRequestId || String(device.id) !== id) {
            return;
        }
        strictStatus.value = response?.data && typeof response.data === 'object' ? response.data : null;
        strictStatusFailed.value = false;
    }).catch(() => {
        if (requestId === strictStatusRequestId && String(device.id) === id) {
            strictStatus.value = null;
            strictStatusFailed.value = true;
        }
    }).finally(() => {
        if (requestId === strictStatusRequestId) {
            strictStatusLoading.value = false;
        }
    });
}

function clearStrictModeLocally(noticeKey: string): void {
    if (device.torStrictMode !== true) {
        return;
    }
    device.torStrictMode = false;
    strictStatusRequestId += 1;
    strictStatus.value = null;
    strictStatusDeviceId = undefined;
    strictStatusLoading.value = false;
    strictStatusFailed.value = false;
    strictErrorKey.value = '';
    strictNoticeKey.value = noticeKey;
    ctx.device.invalidateCache();
}

function strictSuccessNoticeKey(enabled: boolean): string {
    return enabled
        ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.NOTICE_ENABLED'
        : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.NOTICE_DISABLED';
}

async function applyStrictMode(enabled: boolean): Promise<void> {
    if (device.id === undefined || updatingStrict.value) {
        return;
    }
    updatingStrict.value = true;
    strictErrorKey.value = '';
    strictNoticeKey.value = '';
    try {
        const response = await ctx.tor.setStrictMode(
            device.id,
            enabled ? { enabled: true, confirm: true } : { enabled: false }
        );
        const data = response?.data && typeof response.data === 'object'
            ? response.data as Record<string, any>
            : {};
        if (data.device && typeof data.device === 'object') {
            setupDevice(data.device as DeviceData, true);
            if (typeof (data.device as DeviceData).torStrictMode !== 'boolean') {
                device.torStrictMode = enabled;
            }
        } else {
            device.torStrictMode = enabled;
        }
        if (data.strictMode && typeof data.strictMode === 'object') {
            strictStatus.value = {
                ...(strictStatus.value || {}),
                deviceId: String(device.id),
                strictMode: data.strictMode
            };
            strictStatusDeviceId = String(device.id);
            strictStatusFailed.value = false;
        } else {
            loadStrictStatus(true);
        }
        strictNoticeKey.value = strictSuccessNoticeKey(enabled);
        ctx.device.invalidateCache();
    } catch (error) {
        strictErrorKey.value = torStrictEndpointErrorKey(error);
        ctx.logger.warn('Unable to update strict Tor mode', error);
    } finally {
        updatingStrict.value = false;
    }
}

async function onStrictToggleChange(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const wasEnabled = device.torStrictMode === true;
    input.checked = wasEnabled;
    if (updatingStrict.value || device.id === undefined) {
        return;
    }
    strictErrorKey.value = '';
    strictNoticeKey.value = '';
    if (wasEnabled) {
        await applyStrictMode(false);
        return;
    }
    if (!strictEligible.value) {
        return;
    }
    try {
        await ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CONFIRM.TEXT',
            additionalTextKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CONFIRM.WARN_BLOCKS',
            moreAdditionalTextKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CONFIRM.WARN_LOCKOUT_CLEAR',
            okKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CONFIRM.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        input.checked = false;
        return;
    }
    await applyStrictMode(true);
}

function getVpnProfileById(profileId: unknown): Record<string, any> | undefined {
    return profiles.value.find((profile) => profile.id === profileId);
}

function getVpnNameByProfileId(profileId: unknown): string {
    if (!device.useAnonymizationService && isTorEnabled.value && selectedProfile.value) {
        return String(selectedProfile.value.name || '');
    }
    const profile = profiles.value.find((item) => item.id === profileId);
    return profile ? String(profile.name || 'unknown') : 'unknown';
}

function saveTorConfig(activate: boolean): Promise<void> {
    if (device.id === undefined) {
        return Promise.resolve();
    }
    updatingTor.value = true;
    return ctx.tor.setDeviceConfig({ sessionUseTor: activate }, device.id).then(() => {
        isTorEnabled.value = activate;
        if (!torConfig.value) {
            torConfig.value = {};
        }
        torConfig.value.sessionUseTor = activate;
        if (!activate) {
            clearStrictModeLocally('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CLEARED_BY_TOR_OFF');
        } else {
            loadStrictStatus(true);
        }
    }).catch((error) => {
        ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_ERROR', error);
    }).finally(() => {
        updatingTor.value = false;
    });
}

function saveVpnStatus(profile: Record<string, any>, activate: boolean): Promise<void> {
    if (device.id === undefined) {
        return Promise.resolve();
    }
    return ctx.vpn.setVpnDeviceStatus(profile as VpnProfile, device.id, activate).then(() => {
        if (!activate) {
            ctx.notifications.warning('SHARED.ANONYMIZATION.NOTIFICATION.CONNECTION_DOWN',
                { name: getVpnNameByProfileId(profile.id) });
        }
    }).catch((error) => {
        ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_ERROR', error);
    });
}

function deactivateVpnIfEnabled(): void {
    if (vpnStatus.value && vpnStatus.value.active) {
        vpnIsDisconnecting.value = true;
        const profile = getVpnProfileById(vpnStatus.value.profileId) || selectedProfile.value;
        if (profile) {
            saveVpnStatus(profile, false).finally(() => {
                vpnIsDisconnecting.value = false;
                vpnStatus.value = undefined;
            });
        } else {
            vpnIsDisconnecting.value = false;
        }
    }
}

function updateShowWarningsTorActivation(showWarnings: boolean): Promise<void> {
    device.areDeviceMessagesSettingsDefault = showWarnings;
    return onChange(device);
}

function toggleTor(): void {
    if (torConfig.value && torConfig.value.sessionUseTor) {
        saveTorConfig(false);
    } else if (device.areDeviceMessagesSettingsDefault) {
        ctx.dialogService.openTorActivation(true).then((showWarnings) => {
            deactivateVpnIfEnabled();
            return updateShowWarningsTorActivation(showWarnings).then(() => saveTorConfig(true));
        }).catch((showWarnings) => {
            isTorEnabled.value = false;
            return updateShowWarningsTorActivation(!!showWarnings).then(() => saveTorConfig(false));
        });
    } else {
        deactivateVpnIfEnabled();
        saveTorConfig(true);
    }
}

function toggleAnon(profile: Record<string, any> | undefined): void {
    if (!profile) {
        return;
    }
    if (profile.id === 'tor') {
        toggleTor();
    } else {
        toggleVpn(profile);
    }
}

function cancelVpnConnectionPoller(): void {
    if (vpnPoller !== undefined) {
        clearInterval(vpnPoller as ReturnType<typeof setInterval>);
        vpnPoller = undefined;
    }
    vpnConnection.value = null;
}

function cancelVpnConnectionAttempt(profile: Record<string, any>): void {
    cancelVpnConnectionPoller();
    saveVpnStatus(profile, false);
}

function startVpnConnectionPoller(profile: Record<string, any>): void {
    if (device.id === undefined) {
        return;
    }
    cancelVpnConnectionPoller();
    startingPoller.value = true;
    vpnConnection.value = { profile, elapsed: 0 };
    ctx.vpn.setVpnDeviceStatus(profile as VpnProfile, device.id, true).then(() => {
        startingPoller.value = false;
        clearStrictModeLocally('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.CLEARED_BY_VPN_ON');
        vpnPoller = setInterval(() => {
            if (!vpnConnection.value) {
                return;
            }
            vpnConnection.value.elapsed += 2000;
            if (vpnConnection.value.elapsed >= 60000) {
                ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_TIMEOUT');
                cancelVpnConnectionPoller();
                saveVpnStatus(profile, false);
                return;
            }
            ctx.vpn.getVpnStatus(profile as VpnProfile).then((response) => {
                const status = response.data || {};
                if (vpnConnection.value) {
                    vpnConnection.value.status = status;
                }
                if (status.up) {
                    cancelVpnConnectionPoller();
                } else if (status.exitStatus) {
                    ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_ERROR');
                    cancelVpnConnectionPoller();
                }
            }).catch((error) => {
                ctx.logger.error('Unable to get VPN status ', error);
            });
        }, 2000);
    }).catch((error) => {
        startingPoller.value = false;
        ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_ERROR', error);
    }).finally(() => {
        startingPoller.value = false;
    });
}

function toggleVpn(profile: Record<string, any>): void {
    const activate = !vpnStatus.value || vpnStatus.value.profileId !== profile.id;
    if (activate && torConfig.value && torConfig.value.sessionUseTor) {
        saveTorConfig(false);
    }
    if (activate) {
        startVpnConnectionPoller(profile);
    } else {
        saveVpnStatus(profile, false);
    }
}

function disconnectIpAnon(): void {
    if (torConfig.value && torConfig.value.sessionUseTor) {
        saveTorConfig(false);
    }
    deactivateVpnIfEnabled();
    selectedProfile.value = undefined;
}

function getNewTorIdentity(): void {
    ctx.tor.getNewTorIdentity().then(() => {
        ctx.notifications.info('SHARED.ANONYMIZATION.NOTIFICATION.TOR_ID_RENEW_SUCCESS');
    }).catch((error) => {
        ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.TOR_ID_RENEW_ERROR', error);
    });
}

function getUserAgentList(): void {
    ctx.cloaking.getUserAgents().then((response) => {
        userAgentList.value = (response.data || []).filter((agent) => agent !== 'Off');
    }).catch(() => undefined);
}

function getCloakedUserAgentByDeviceId(entry: DeviceData): Promise<void> {
    return ctx.cloaking.getCloakedUserAgentByDeviceId(entry.id, entry.assignedUser).then((response) => {
        const data = response.data || {};
        if (typeof data.agentName === 'string' && data.agentName !== selectedUserAgent.value) {
            selectedUserAgent.value = data.agentName;
        }
        if (!customUserAgent.value && typeof data.agentSpec === 'string') {
            customUserAgent.value = data.agentSpec;
        }
    }).catch(() => undefined);
}

function changeUserAgent(): void {
    if (typeof selectedUserAgent.value === 'string') {
        ctx.cloaking.setCloakedUserAgentByDeviceId({
            deviceId: device.id,
            userId: device.assignedUser,
            userAgentName: selectedUserAgent.value,
            userAgentValue: customUserAgent.value
        }).then(() => getCloakedUserAgentByDeviceId(device)).catch((error) => {
            ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_ERROR', error);
        });
    }
}

function updateCustomUserAgent(): void {
    device.isCustomUaInvalid = !isCustomAgentValid(customUserAgent.value);
    if (!device.isCustomUaInvalid) {
        changeUserAgent();
    }
}

function disableCloaking(): void {
    selectedUserAgent.value = 'Off';
    changeUserAgent();
}

/* ***** mobile ***** */
function isMobileConfigDownloadDisabled(): boolean {
    return !tmpMobileState.value || vpnHomeStatus.value.isFirstStart === true ||
        isEnablingDevice.value || isDisablingDevice.value || isDownloadingConf.value ||
        !operatingSystemType.value || !operatingSystemType.value.type;
}

function onChangeMobile(): void {
    if (tmpMobileState.value === false) {
        ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DIALOG.REVOKE_CERTIFICATE.TITLE',
            textKey: 'ADMINCONSOLE.DIALOG.REVOKE_CERTIFICATE.TEXT',
            okKey: 'ADMINCONSOLE.DIALOG.REVOKE_CERTIFICATE.ACTION.OK',
            cancelKey: 'ADMINCONSOLE.DIALOG.REVOKE_CERTIFICATE.ACTION.CANCEL'
        }).then(() => onChangeMobileDisable()).catch(() => {
            tmpMobileState.value = device.mobileState === true;
        });
    } else {
        ctx.dialogService.information({
            titleKey: 'ADMINCONSOLE.DIALOG.ADD_CERTIFICATE.TITLE',
            textKey: 'ADMINCONSOLE.DIALOG.ADD_CERTIFICATE.TEXT',
            okKey: 'ADMINCONSOLE.DIALOG.ADD_CERTIFICATE.ACTION.OK'
        }).then(() => onChangeMobileEnable()).catch(() => {
            tmpMobileState.value = device.mobileState === true;
        });
    }
}

function enableDeviceForMobile(): Promise<void> {
    if (vpnHomeStatus.value.isFirstStart || isEnablingDevice.value) {
        return Promise.resolve();
    }
    isEnablingDevice.value = true;
    return ctx.vpnHome.enableDevice(device.id).then(() => {
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME.NOTIFICATION.DEVICE_ENABLED');
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.ENABLE_DEVICE', error);
    }).finally(() => {
        isEnablingDevice.value = false;
    });
}

function disableDeviceForMobile(): Promise<void> {
    if (vpnHomeStatus.value.isFirstStart || isDisablingDevice.value) {
        return Promise.resolve();
    }
    isDisablingDevice.value = true;
    return ctx.vpnHome.disableDevice(device.id).then(() => {
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME.NOTIFICATION.DEVICE_DISABLED');
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.VPN_HOME.NOTIFICATION.DISABLE_DEVICE', error);
    }).finally(() => {
        isDisablingDevice.value = false;
    });
}

function onChangeMobileEnable(): Promise<void> {
    return enableDeviceForMobile().then(() => {
        device.mobileState = tmpMobileState.value;
        return onChange(device).finally(() => {
            tmpMobileState.value = device.mobileState === true;
        });
    });
}

function onChangeMobileDisable(): Promise<void> {
    return disableDeviceForMobile().then(() => {
        device.mobileState = tmpMobileState.value;
        return onChange(device).finally(() => {
            tmpMobileState.value = device.mobileState === true;
        });
    });
}

function onChangeMobilePrivateNetworkAccess(): void {
    ctx.vpnHome.setPrivateNetworkAccess(device.id, device.mobilePrivateNetworkAccess).then((response) => {
        device.mobilePrivateNetworkAccess = response.data as boolean;
    }).catch(() => undefined);
}

async function downloadClientConf(): Promise<void> {
    if (typeof vpnHomeStatus.value.host !== 'string' || vpnHomeStatus.value.host === '') {
        ctx.notifications.error('ADMINCONSOLE.VPN_HOME.NOTIFICATION.HOST_MISSING');
        return;
    }
    isDownloadingConf.value = true;
    try {
        await ctx.vpnHome.downloadClientConfig(device.id, operatingSystemType.value.type);
    } catch (error) {
        // notification handled by service
    } finally {
        isDownloadingConf.value = false;
    }
}

function goToDashboard(): void {
    ctx.console.goToDashboard(false, 'MOBILE_CARD');
}

function detectOperatingSystem(): typeof osTypes[number] {
    const agent = typeof navigator !== 'undefined' ? navigator.userAgent.toLowerCase() : '';
    if (agent.includes('windows')) {
        return osTypes[0];
    }
    if (agent.includes('mac') && !agent.includes('iphone') && !agent.includes('ipad')) {
        return osTypes[1];
    }
    if (agent.includes('iphone') || agent.includes('ipad')) {
        return osTypes[2];
    }
    if (agent.includes('android')) {
        return osTypes[3];
    }
    return osTypes[4];
}

onMounted(async () => {
    const current = ctx.router.current.value;
    const param = current.params.param as Record<string, any> | undefined;
    const query: Record<string, string> = {
        ...((current.params.query && typeof current.params.query === 'object') ? current.params.query as Record<string, string> : {}),
        ...((param && param.query && typeof param.query === 'object') ? param.query as Record<string, string> : {}),
        ...(current.query || {})
    };
    let entry = param && param.entry ? param.entry as DeviceData : undefined;
    let tableFromQuery: DeviceData[] | undefined;
    if (!entry) {
        const queryDeviceId = typeof query.deviceId === 'string' && query.deviceId.length > 0
            ? query.deviceId
            : (typeof param?.deviceId === 'string' ? param.deviceId : '');
        if (queryDeviceId) {
            try {
                if (ctx.device && typeof ctx.device.getAll === 'function') {
                    const allResponse = await ctx.device.getAll();
                    tableFromQuery = (allResponse.data || []) as DeviceData[];
                    entry = tableFromQuery.find((device) => String(device.id) === String(queryDeviceId));
                }
                if (!entry && ctx.device && typeof ctx.device.getById === 'function') {
                    const response = await ctx.device.getById(queryDeviceId);
                    entry = response?.data as DeviceData | undefined;
                }
            } catch (e) {
                entry = undefined;
            }
        }
    }
    if (!entry) {
        goBack();
        return;
    }
    if (param && typeof param.getTableData === 'function') {
        tableData.value = param.getTableData() || [];
    } else if (tableFromQuery && tableFromQuery.length > 0) {
        tableData.value = tableFromQuery;
    } else {
        tableData.value = [entry];
    }
    operatingSystemType.value = detectOperatingSystem();
    try {
        const [usersResponse, statusResponse] = await Promise.all([
            ctx.users.getAll(),
            ctx.vpnHome.loadStatus()
        ]);
        users.value = usersResponse.data;
        vpnHomeStatus.value = statusResponse.data || { isRunning: false, isFirstStart: false, host: null };
        if (vpnHomeStatus.value.isRunning) {
            try {
                const certResponse = await ctx.vpnHome.loadCertificates();
                vpnHomeCertificates.value = certResponse.data || [];
            } catch (e) {
                vpnHomeCertificates.value = [];
            }
        }
    } catch (e) {
        // keep defaults
    }
    setupDevice(entry, false);
    initCentralRulesForDevice(entry);
    applyRoutePrefill(param, query);
    updateAnonData();
    resetPauseTimer();
    startUpdateDevice();
    startUpdateAnon();
});

watch(() => ctx.router?.current?.value, (current) => {
    if (!current || current.name !== 'devicedetails') {
        return;
    }
    const param = current.params && current.params.param && typeof current.params.param === 'object'
        ? current.params.param as Record<string, any>
        : undefined;
    const query: Record<string, string> = {
        ...((current.params && current.params.query && typeof current.params.query === 'object')
            ? current.params.query as Record<string, string> : {}),
        ...((param && param.query && typeof param.query === 'object')
            ? param.query as Record<string, string> : {}),
        ...(current.query || {})
    };
    const queryDeviceId = typeof query.deviceId === 'string' ? query.deviceId : '';
    if (queryDeviceId && String(device.id ?? '') !== queryDeviceId) {
        return;
    }
    const hasRoutePrefill = (param && typeof param.initialTab === 'string')
        || typeof query.tab === 'string'
        || typeof query.domain === 'string'
        || typeof query.highlight === 'string'
        || (param && typeof param.prefill === 'object' && param.prefill !== null);
    if (hasRoutePrefill) {
        applyRoutePrefill(param, query);
    }
});

onBeforeUnmount(stopPollers);
</script>

<template>
    <div class="settings-child-view settings-device-details">
        <div class="settings-details-nav">
            <button type="button" class="eb-button eb-button-flat" @click="goBack">
                &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
            </button>
            <div class="settings-details-paginator">
                <button type="button" class="settings-icon-button" :disabled="currentIndex <= 0" :aria-label="i18n.t('ADMINCONSOLE.TABLE.PAGINATOR.PREVIOUS')" @click="navigateDevice(-1)">
                    &#8249;
                </button>
                <span>{{ device.displayName || deviceHeading }}</span>
                <button type="button" class="settings-icon-button" :disabled="currentIndex < 0 || currentIndex >= tableData.length - 1" :aria-label="i18n.t('ADMINCONSOLE.TABLE.PAGINATOR.NEXT')" @click="navigateDevice(1)">
                    &#8250;
                </button>
            </div>
        </div>

        <div v-if="isGatewayOrEblocker" class="config-frame">
            <p v-if="device.isGateway">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_IS_GATEWAY') }}</p>
            <p v-if="device.isEblocker">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_IS_EBLOCKER') }}</p>
        </div>
        <h4 v-else-if="deviceHeading">{{ deviceHeading }}</h4>

        <div class="config-frame settings-device-tabs-card">
            <div class="settings-tabs" role="tablist">
                <button
                    v-for="tab in tabs"
                    :key="tab.id"
                    type="button"
                    role="tab"
                    class="settings-tab"
                    :class="{ 'is-active': selectedTab === tab.id, 'is-disabled': tab.disabled }"
                    :disabled="tab.disabled"
                    :aria-selected="selectedTab === tab.id"
                    @click="selectedTab = tab.id"
                >
                    {{ i18n.t(tab.labelKey) }}
                </button>
            </div>

            <div class="settings-device-tab-body">
                <div v-if="selectedTab === 'device'">
                    <h4>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.DEVICE.HEADING') }}</h4>
                    <div class="settings-definition-grid">
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_NAME') }}</span>
                            <span class="settings-value">
                                {{ deviceName || '-' }}
                                <button v-if="editable" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editName">
                                    <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                                </button>
                            </span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_MAC') }}</span>
                            <span class="settings-value">{{ device.displayMacAddress || '-' }}</span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_VENDOR') }}</span>
                            <span class="settings-value">{{ device.displayVendor || '-' }}</span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_IP') }}</span>
                            <span class="settings-value settings-pre-line">{{ device.displayIpAddresses || '-' }}</span>
                        </div>
                        <div v-if="dhcpActive && !device.isGateway && !device.isEblocker" class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_STATIC_IPV4') }}</span>
                            <span class="settings-value">
                                {{ deviceStaticIpV4 || '-' }}
                                <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editIpV4">
                                    <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                                </button>
                            </span>
                        </div>
                    </div>
                    <template v-if="!isGatewayOrEblocker">
                        <hr class="settings-card-divider">
                        <label class="settings-switch-row">
                            <input type="checkbox" :checked="device.pausedOrEnabled === true" :disabled="isUpdatingDevice"
                                   @change="device.pausedOrEnabled = !device.pausedOrEnabled; onChangeEnabled(device)">
                            <span>{{ i18n.t(device.pausedOrEnabled
                                ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_ENABLED_EBLOCKER'
                                : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_DISABLED_EBLOCKER') }}</span>
                        </label>
                        <label v-if="pausingAllowed !== false" class="settings-switch-row">
                            <input type="checkbox" v-model="device.paused" :disabled="!devicePausedOrEnabled || pauseStatusPending || isUpdatingDevice"
                                   @change="onChangePaused(device)">
                            <span>{{ pauseLabel }}</span>
                        </label>
                        <p v-if="devicePausedOrEnabled && pausingAllowed === false" class="settings-muted">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_PAUSE_NOT_ALLOWED') }}
                        </p>
                        <p v-if="isUpdatingDevice || spinnerDelay" class="settings-info-text">
                            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_DEVICE_UPDATING') }}
                        </p>
                        <label v-if="dhcpActive" class="settings-switch-row">
                            <input type="checkbox" v-model="device.ipAddressFixed" @change="onChange(device)">
                            <span>{{ i18n.t(device.ipAddressFixed
                                ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_IP_ADDRESS_FIXED'
                                : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_IP_ADDRESS_NOT_FIXED') }}</span>
                        </label>
                        <p v-if="showFixedIpMultipleIpv4Warning" class="settings-warning-text">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.WARNING_FIXED_IP_MULTIPLE_IPV4') }}
                        </p>
                        <hr class="settings-card-divider">
                        <button type="button" class="eb-button eb-button-danger-outline" @click="onResetDevice">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.GENERAL.LABEL_RESET_DEVICE') }}
                        </button>
                    </template>
                </div>

                <div v-else-if="selectedTab === 'users'">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.USERS.LABEL_USER_SELECTION') }}</span>
                        <select v-model="device.assignedUser" class="settings-select" @change="onChangeOwner">
                            <option :value="device.defaultSystemUser">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.USERS.LABEL_USER_SELECTOR_SYSTEM_USER') }}</option>
                            <option v-for="user in users.filter(u => !u.system && u.nameKey !== 'SHARED.USER.NAME.STANDARD_USER').sort((a, b) => String(a.name).localeCompare(String(b.name)))"
                                    :key="user.id" :value="user.id">
                                {{ i18n.t(user.name || '') }}
                            </option>
                        </select>
                    </label>
                    <div v-if="device.operatingUser !== device.assignedUser" class="settings-inline-actions">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.USERS.LABEL_OPERATING_USER_SELECTION') }}</span>
                        <span>{{ device.operatingUserEntity ? i18n.t(device.operatingUserEntity.nameKey || '', { name: device.operatingUserEntity.name || '' }) : '' }}</span>
                        <button type="button" class="eb-button eb-button-flat" @click="logoutOperatingUser">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.USERS.ACTION.LOGOUT_OP_USER') }}
                        </button>
                    </div>
                </div>

                <div v-else-if="selectedTab === 'anon'">
                    <h4>{{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.TITLE') }}</h4>
                    <div class="settings-inline-fields">
                        <label class="settings-field">
                            <span class="settings-field-label">{{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.DROPDOWN_LABEL') }}</span>
                            <select v-model="selectedProfile" class="settings-select"
                                    :disabled="!!vpnConnection || vpnIsDisconnecting || updatingTor || startingPoller || (vpnStatus && vpnStatus.active && vpnStatus.up) || isTorEnabled">
                                <option v-for="profile in profiles" :key="String(profile.id)" :value="profile">{{ i18n.t(String(profile.name || '')) }}</option>
                            </select>
                        </label>
                        <span v-if="vpnConnection || vpnIsDisconnecting || startingPoller || updatingTor" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    </div>
                    <div class="settings-inline-actions">
                        <button v-if="!vpnConnection && !(vpnStatus && vpnStatus.active && vpnStatus.up) && !isTorEnabled"
                                type="button" class="eb-button eb-button-primary"
                                :disabled="!selectedProfile || vpnIsDisconnecting || startingPoller || updatingTor"
                                @click="toggleAnon(selectedProfile)">
                            {{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.ACTION.CONNECT') }}
                        </button>
                        <button v-if="!vpnConnection && ((vpnStatus && vpnStatus.active && vpnStatus.up) || isTorEnabled)"
                                type="button" class="eb-button eb-button-flat"
                                :disabled="vpnIsDisconnecting || startingPoller || updatingTor"
                                @click="disconnectIpAnon">
                            {{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.ACTION.DISCONNECT') }}
                        </button>
                        <button v-if="vpnConnection" type="button" class="eb-button eb-button-secondary"
                                @click="cancelVpnConnectionAttempt(vpnConnection.profile)">
                            {{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.ACTION.CANCEL_CONNECT') }}
                        </button>
                    </div>
                    <p v-if="(vpnStatus && vpnStatus.active && vpnStatus.up) || isTorEnabled" class="settings-success-text">
                        {{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.LABEL_CONNECTED') }} – {{ getVpnNameByProfileId(vpnStatus && vpnStatus.profileId) }}
                    </p>
                    <button v-if="isTorEnabled" type="button" class="eb-button eb-button-flat" @click="getNewTorIdentity">
                        {{ i18n.t('SHARED.ANONYMIZATION.IP_ANON.ACTION.RENEW_ID') }}
                    </button>

                    <template v-if="strictToggleVisible">
                        <hr class="settings-card-divider">
                        <section
                            class="settings-strict-tor-card"
                            data-device-strict-card
                            :data-device-strict-state="strictStateValue"
                            :data-device-strict-enabled="device.torStrictMode === true ? 'true' : 'false'"
                        >
                            <h4>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.TITLE') }}</h4>
                            <label class="settings-switch-row">
                                <input
                                    type="checkbox"
                                    :checked="device.torStrictMode === true"
                                    :disabled="strictToggleDisabled"
                                    data-device-strict-toggle
                                    @change="onStrictToggleChange"
                                >
                                <span>{{ i18n.t(device.torStrictMode === true
                                    ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.LABEL_ON'
                                    : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.LABEL_OFF') }}</span>
                            </label>
                            <span v-if="updatingStrict || strictStatusLoading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            <p class="settings-info-text" data-device-strict-hint>{{ strictHint }}</p>
                            <p class="settings-info-text" data-device-strict-state-line>
                                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.STATE_LABEL') }}:</span>
                                <span
                                    class="doctor-badge tor-status-badge"
                                    :class="strictStateTone"
                                    data-device-strict-state-badge
                                    :data-device-strict-state-value="strictStateValue"
                                >{{ strictStateLabel }}</span>
                                <template v-if="strictStateDetail"> · {{ strictStateDetail }}</template>
                            </p>
                            <p v-if="strictStateValue === 'outage'" class="tor-inline-warning" role="alert" data-device-strict-outage>
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.OUTAGE_WARNING') }}
                            </p>
                            <p
                                v-else-if="strictStateValue === 'unknown' && device.torStrictMode === true"
                                class="tor-inline-warning"
                                role="note"
                                data-device-strict-unknown
                            >
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.UNKNOWN_WARNING') }}
                            </p>
                            <p v-if="strictErrorText" class="settings-field-error" role="alert" data-device-strict-error>{{ strictErrorText }}</p>
                        </section>
                    </template>
                    <p v-if="strictNoticeText" class="settings-success-text" role="status" data-device-strict-notice>{{ strictNoticeText }}</p>

                    <template v-if="hasFeature('PRO')">
                        <hr class="settings-card-divider">
                        <h4>{{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.TITLE') }}</h4>
                        <label class="settings-field">
                            <span class="settings-field-label">{{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_AGENT') }}</span>
                            <select v-model="selectedUserAgent" class="settings-select" @change="changeUserAgent">
                                <option v-for="agent in userAgentList.slice().sort()" :key="agent" :value="agent">{{ agent }}</option>
                                <option value="Off">{{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_OFF') }}</option>
                                <option value="Custom">{{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.ACTION.CLOAKING_CUSTOM') }}</option>
                            </select>
                        </label>
                        <button v-if="selectedUserAgent !== 'Off' && selectedUserAgent !== ''" type="button" class="eb-button eb-button-flat" @click="disableCloaking">
                            {{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.ACTION.DISABLE_CLOAKING') }}
                        </button>
                        <label v-if="selectedUserAgent === 'Custom'" class="settings-field">
                            <span class="settings-field-label">{{ i18n.t(isCustomAgentValid(customUserAgent)
                                ? 'SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_NAME'
                                : 'SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_NAME_INVALID') }}</span>
                            <input v-model="customUserAgent" class="settings-input" type="text" size="50" @change="updateCustomUserAgent">
                        </label>
                        <p v-if="selectedUserAgent !== 'Off' && selectedUserAgent !== ''">
                            <span v-if="device.sslEnabled && sslGloballyEnabled" class="settings-success-text">{{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKED') }}</span>
                            <span v-else class="settings-warning-text">{{ i18n.t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKED_NO_HTTPS') }}</span>
                        </p>
                    </template>
                </div>

                <div v-else-if="selectedTab === 'mobile'">
                    <label class="settings-switch-row">
                        <input v-model="tmpMobileState" type="checkbox" :disabled="isEnablingDevice || isDisablingDevice" @change="onChangeMobile">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.LABEL_ENABLED') }}</span>
                    </label>
                    <span v-if="isEnablingDevice || isDisablingDevice" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    <label class="settings-switch-row">
                        <input v-model="device.mobilePrivateNetworkAccess" type="checkbox" @change="onChangeMobilePrivateNetworkAccess">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.LABEL_PRIVATE_NETWORK_ACCESS') }}</span>
                    </label>
                    <template v-if="tmpMobileState">
                        <div class="settings-inline-fields">
                            <button type="button" class="eb-button eb-button-primary" :disabled="isMobileConfigDownloadDisabled()" @click="downloadClientConf">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.ACTION.DOWNLOAD_CERT') }}
                            </button>
                            <label class="settings-field">
                                <span class="settings-field-label">{{ i18n.t('SHARED.MOBILE.DEVICE_TYPE.LABEL_SELECT') }}</span>
                                <select v-model="operatingSystemType" class="settings-select"
                                        :aria-label="i18n.t('SHARED.MOBILE.DEVICE_TYPE.LABEL_SELECT')">
                                    <option v-for="type in osTypes" :key="type.type" :value="type">{{ i18n.t(type.value) }}</option>
                                </select>
                            </label>
                        </div>
                        <p>
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.HINT_PRE') }}
                            <button type="button" class="settings-link-button" @click="goToDashboard">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.HINT_LINK') }}
                            </button>
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MOBILE.HINT_POST') }}
                        </p>
                    </template>
                </div>

                <div v-else-if="selectedTab === 'filters'">
                    <div class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.RADIO.LABEL') }}</span>
                        <label class="settings-radio">
                            <input v-model="device.filterMode" type="radio" value="NONE" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.RADIO.NONE') }}</span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="device.filterMode" type="radio" value="AUTOMATIC" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.RADIO.AUTOMATIC') }} <em>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.RADIO.RECOMMENDED') }}</em></span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="device.filterMode" type="radio" value="PLUG_AND_PLAY" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.RADIO.PLUG_AND_PLAY') }}</span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="device.filterMode" type="radio" value="ADVANCED" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.RADIO.PATTERN') }}</span>
                        </label>
                        <p v-if="(!sslGloballyEnabled || !device.sslEnabled) && device.filterMode === 'ADVANCED'" class="settings-warning-text">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.WARN_SSL') }}
                        </p>
                    </div>
                    <template v-if="device.malwareFilterEnabled !== undefined">
                        <hr class="settings-card-divider">
                        <div class="settings-field">
                            <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.MALWARE.LABEL') }}</span>
                            <label class="settings-radio">
                                <input v-model="device.malwareFilterEnabled" type="radio" :value="false" @change="onChange(device)">
                                <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.MALWARE.OFF') }}</span>
                            </label>
                            <label class="settings-radio">
                                <input v-model="device.malwareFilterEnabled" type="radio" :value="true" @change="onChange(device)">
                                <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.FILTERS.MALWARE.ON') }}</span>
                            </label>
                        </div>
                    </template>
                </div>

                <div v-else-if="selectedTab === 'personalFirewall'">
                    <DevicePersonalFirewall :device="device" />
                </div>

                <div v-else-if="selectedTab === 'rules'" class="settings-central-rules">
                    <h4>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.HEADING') }}</h4>
                    <p class="settings-muted">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.INTRO') }}</p>
                    <p class="settings-info-text central-rules-precedence">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PRECEDENCE') }}</p>
                    <p v-if="centralPrefilledFromHttps" class="settings-info-text central-rules-prefill-note" role="note">
                        {{ i18n.t(centralPrefillSource === 'decisions'
                            ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREFILL_FROM_DECISION'
                            : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREFILL_FROM_HTTPS') }}
                    </p>
                    <div class="settings-field">
                        <label for="central-rule-domain" class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.DOMAIN.LABEL') }}</label>
                        <input id="central-rule-domain" v-model="centralDomain" class="settings-input" type="text"
                               :disabled="centralBusy" :placeholder="i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.DOMAIN.PLACEHOLDER')"
                               @keyup.enter="previewCentralRule">
                    </div>
                    <div class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.LABEL') }}</span>
                        <label class="settings-radio">
                            <input v-model="centralAction" type="radio" value="BLOCK" :disabled="centralBusy">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.BLOCK') }}</span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="centralAction" type="radio" value="ALLOW" :disabled="centralBusy">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.ALLOW') }}</span>
                        </label>
                    </div>
                    <label class="settings-switch-row">
                        <input id="central-rule-subdomains" v-model="centralIncludeSubdomains" type="checkbox" :disabled="centralBusy">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SUBDOMAINS.LABEL') }}</span>
                    </label>
                    <div class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.LABEL') }}</span>
                        <label class="settings-radio">
                            <input v-model="centralScope" type="radio" value="DEVICE" :disabled="centralBusy">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.DEVICE') }}</span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="centralScope" type="radio" value="USER" :disabled="centralBusy">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.USER') }}</span>
                        </label>
                        <label v-if="centralScope === 'USER'" class="settings-field">
                            <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.USER_SELECT') }}</span>
                            <select id="central-rule-user" v-model="centralTargetUserId" class="settings-select" :disabled="centralBusy">
                                <option v-for="user in users" :key="String(user.id)" :value="user.id">{{ userDisplayName(user.id) }}</option>
                            </select>
                        </label>
                    </div>
                    <p v-if="centralFormError" class="settings-field-error central-rules-error" role="alert">{{ centralFormError }}</p>
                    <p v-if="centralNotice" class="settings-success-text central-rules-notice" role="status">
                        {{ centralNotice }}
                        <button v-if="centralLastAppliedRuleId !== null" type="button" class="eb-button eb-button-flat central-rules-undo-last"
                                :disabled="centralBusy" @click="undoCentralRule()">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.BUTTON.UNDO') }}
                        </button>
                    </p>
                    <div class="settings-inline-actions">
                        <button type="button" class="eb-button eb-button-primary central-rules-preview" :disabled="centralBusy" @click="previewCentralRule">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.BUTTON.PREVIEW') }}
                        </button>
                    </div>

                    <div v-if="centralPreview" class="settings-warning-banner central-rules-preview-panel" role="region">
                        <h5>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.HEADING') }}</h5>
                        <div class="settings-definition-grid">
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.DOMAIN') }}</span>
                                <span class="settings-value central-rules-preview-domain">{{ centralPreview.domain }}</span>
                            </div>
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.ACTION') }}</span>
                                <span class="settings-value central-rules-preview-action">
                                    {{ i18n.t(centralPreview.action === 'ALLOW'
                                        ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.ALLOW'
                                        : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.BLOCK') }}
                                </span>
                            </div>
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.SUBDOMAINS') }}</span>
                                <span class="settings-value central-rules-preview-subdomains">
                                    {{ i18n.t(centralPreview.includeSubdomains
                                        ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.YES'
                                        : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.NO') }}
                                </span>
                            </div>
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.SCOPE.LABEL') }}</span>
                                <span class="settings-value central-rules-preview-scope">{{ centralPreviewScopeText }}</span>
                            </div>
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.AFFECTED_DEVICES') }}</span>
                                <span class="settings-value">
                                    <ul class="central-rules-affected">
                                        <li v-for="affected in centralPreview.affectedDevices" :key="String(affected.id)">
                                            {{ affected.name || affected.id }}
                                            <span class="settings-muted">({{ deviceMatchLabel(affected.matchedBy) }})</span>
                                        </li>
                                    </ul>
                                </span>
                            </div>
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.CONFLICTS') }}</span>
                                <span class="settings-value">
                                    <ul v-if="centralPreview.conflicts.length > 0" class="central-rules-conflicts">
                                        <li v-for="(conflict, index) in centralPreview.conflicts" :key="index">{{ centralConflictText(conflict) }}</li>
                                    </ul>
                                    <span v-else class="central-rules-no-conflicts">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.NO_CONFLICTS') }}</span>
                                </span>
                            </div>
                            <div class="settings-label-value">
                                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.PROTECTION') }}</span>
                                <span class="settings-value">
                                    <ul class="central-rules-protection">
                                        <li v-for="(requirement, index) in centralPreview.protectionRequirements" :key="index">{{ centralProtectionText(requirement) }}</li>
                                    </ul>
                                </span>
                            </div>
                        </div>
                        <p v-if="centralPreview.blocked" class="settings-field-error central-rules-blocked">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.BLOCKED_DUPLICATE') }}</p>
                        <p v-else-if="centralPreview.requiresConfirmation" class="settings-warning-text central-rules-confirm-warning">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.PREVIEW.CONFIRM_REQUIRED') }}</p>
                        <div class="settings-inline-actions">
                            <button type="button" class="eb-button eb-button-primary central-rules-confirm"
                                    :data-confirm-scope="centralPreview.scope"
                                    :disabled="centralBusy || centralPreview.blocked" @click="confirmCentralRule">
                                {{ centralConfirmLabel }}
                            </button>
                            <button type="button" class="eb-button eb-button-flat central-rules-cancel" :disabled="centralBusy" @click="cancelCentralPreview">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.BUTTON.CANCEL') }}
                            </button>
                        </div>
                    </div>

                    <hr class="settings-card-divider">
                    <h5>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.HEADING') }}</h5>
                    <p v-if="centralRulesLoading" class="settings-info-text central-rules-loading">
                        <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                        {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.LOADING') }}
                    </p>
                    <p v-else-if="centralRulesError" class="settings-field-error central-rules-list-error">
                        {{ centralRulesError }}
                        <button type="button" class="eb-button eb-button-flat central-rules-retry" :disabled="centralBusy" @click="loadCentralRules">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.RETRY') }}
                        </button>
                    </p>
                    <p v-else-if="centralRules.length === 0" class="settings-muted central-rules-empty">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.EMPTY') }}</p>
                    <ul v-else class="central-rules-list">
                        <li v-for="entry in centralRules" :key="String(entry.rule.id)" class="central-rules-item" :class="{ 'ssl-rule-highlight': isCentralRuleHighlighted(entry) }">
                            <div class="central-rules-item-head">
                                <strong class="central-rules-item-title">
                                    {{ i18n.t(entry.rule.action === 'ALLOW'
                                        ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.ALLOW'
                                        : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ACTION.BLOCK') }}
                                    {{ entry.rule.domain }}
                                    <span v-if="entry.rule.includeSubdomains">({{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.SUBDOMAINS') }})</span>
                                </strong>
                                <span class="settings-muted central-rules-item-scope">
                                    {{ entry.rule.scope === 'USER'
                                        ? i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.SCOPE_USER') + ': ' + userDisplayName(entry.rule.userId)
                                        : i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.SCOPE_DEVICE') + ': ' + affectedDeviceNames(entry.affectedDevices) }}
                                </span>
                            </div>
                            <div class="settings-muted central-rules-item-affected">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.AFFECTED') }}: {{ affectedDeviceNames(entry.affectedDevices) }}
                            </div>
                            <ul v-if="entry.conflicts && entry.conflicts.length > 0" class="settings-warning-text central-rules-item-conflicts">
                                <li v-for="(conflict, index) in entry.conflicts" :key="index">{{ centralConflictText(conflict) }}</li>
                            </ul>
                            <div class="settings-inline-actions">
                                <button v-if="entry.canUndo" type="button" class="eb-button eb-button-flat central-rules-item-undo"
                                        :disabled="centralBusy" @click="undoCentralRule(entry.rule.id)">
                                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.UNDO_RESTORE') }}
                                </button>
                                <button type="button" class="eb-button eb-button-danger-outline central-rules-item-remove"
                                        :disabled="centralBusy" @click="removeCentralRule(entry.rule.id)">
                                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.LIST.REMOVE') }}
                                </button>
                            </div>
                        </li>
                    </ul>
                </div>

                <div v-else-if="selectedTab === 'https'">
                    <template v-if="sslGloballyEnabled && hasFeature('PRO')">
                        <label class="settings-switch-row">
                            <input v-model="device.sslEnabled" type="checkbox" @change="onChangeHttps">
                            <span>{{ i18n.t(device.sslEnabled
                                ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.HTTPS.LABEL_ENABLED_SSL'
                                : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.HTTPS.LABEL_DISABLED_SSL') }}</span>
                        </label>
                        <label v-if="device.sslEnabled" class="settings-switch-row">
                            <input v-model="device.sslRecordErrorsEnabled" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t(device.sslRecordErrorsEnabled
                                ? 'ADMINCONSOLE.DEVICES_LIST.DETAILS.HTTPS.LABEL_ENABLED_SSL_RECORD_ERRORS'
                                : 'ADMINCONSOLE.DEVICES_LIST.DETAILS.HTTPS.LABEL_DISABLED_SSL_RECORD_ERRORS') }}</span>
                        </label>
                    </template>
                </div>

                <div v-else-if="selectedTab === 'icon'">
                    <label class="settings-switch-row">
                        <input v-model="device.controlBarAutoMode" type="checkbox" @change="onChange(device)">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_AUTO_MODE') }}</span>
                    </label>
                    <p v-if="device.controlBarAutoMode && !sslGloballyEnabled" class="settings-warning-text">
                        {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_NO_GLOBAL_HTTPS_IN_AUTO') }}
                    </p>
                    <p v-if="device.controlBarAutoMode && sslGloballyEnabled && !device.sslEnabled" class="settings-warning-text">
                        {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_NO_HTTPS_IN_AUTO') }}
                    </p>
                    <template v-if="!device.controlBarAutoMode">
                        <label class="settings-switch-row">
                            <input v-model="device.displayIconOn" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_DISPLAY_ON') }}</span>
                        </label>
                        <p v-if="!sslGloballyEnabled || !device.sslEnabled" class="settings-warning-text">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_NO_HTTPS_IN_MANUAL') }}
                        </p>
                        <template v-if="device.displayIconOn">
                            <label class="settings-switch-row">
                                <input v-model="device.displayIconFiveSeconds" type="checkbox" @change="onChange(device)">
                                <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_DURATION') }}</span>
                            </label>
                            <label class="settings-switch-row">
                                <input v-model="device.displayIconBrowserOnly" type="checkbox" @change="onChange(device)">
                                <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_BROWSER_ONLY') }}</span>
                            </label>
                            <div class="settings-field">
                                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_ICON_HEADING') }}</span>
                                <label class="settings-radio">
                                    <input v-model="device.iconPosition" type="radio" value="LEFT" @change="onChange(device)">
                                    <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_ICON_LEFT') }}</span>
                                </label>
                                <label class="settings-radio">
                                    <input v-model="device.iconPosition" type="radio" value="RIGHT" @change="onChange(device)">
                                    <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_ICON_RIGHT') }}</span>
                                </label>
                            </div>
                            <p class="settings-muted">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.ICON.LABEL_ICON_WARNING_CACHE') }}</p>
                        </template>
                    </template>
                </div>

                <div v-else-if="selectedTab === 'messages'">
                    <div class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_MESSAGE') }}</span>
                        <label class="settings-radio">
                            <input v-model="device.messageSeverity" type="radio" value="ALL" @change="updateMessageSeverity">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_MESSAGE_ALL') }}</span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="device.messageSeverity" type="radio" value="ALERT_ONLY" @change="updateMessageSeverity">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_MESSAGE_ALERT') }}</span>
                        </label>
                        <label class="settings-radio">
                            <input v-model="device.messageSeverity" type="radio" value="NONE" @change="updateMessageSeverity">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_MESSAGE_NONE') }}</span>
                        </label>
                    </div>
                    <hr class="settings-card-divider">
                    <div class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_CONFIRM_DIALOG') }}</span>
                        <label class="settings-checkbox">
                            <input v-model="device.areDeviceMessagesSettingsDefault" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_SHOW_TOR_DIALOG') }}</span>
                        </label>
                        <label class="settings-checkbox">
                            <input v-model="device.showPauseDialog" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_SHOW_PAUSE_DIALOG') }}</span>
                        </label>
                        <label class="settings-checkbox">
                            <input v-model="device.showDnsFilterInfoDialog" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_SHOW_DNS_FILTER_CHANGE_DIALOG') }}</span>
                        </label>
                        <label class="settings-checkbox">
                            <input v-model="device.showBookmarkDialog" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_SHOW_BOOKMAKR_DIALOG') }}</span>
                        </label>
                        <label class="settings-checkbox">
                            <input v-model="device.showWelcomePage" type="checkbox" @change="onChange(device)">
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DETAILS.MESSAGES.LABEL_SHOW_WELCOME_PAGE') }}</span>
                        </label>
                    </div>
                </div>
            </div>
        </div>
    </div>
</template>
