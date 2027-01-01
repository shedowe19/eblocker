import type { AnalysisContext } from '../../services/analysisContext';
import { isSafeReturnTo, openInDoctor, relativeCurrentRoute, returnToHashTarget, serializeAnalysisContextQuery } from '../../services/analysisContext';
import { isStatisticsView } from '../../services/statistics';
import { createDefaultAnalysisContext } from '../../services/analysisContext';
import type { I18n } from '../../../shared/i18n';

export interface DoctorDevice {
    id: string;
    name: string;
    ips?: string[];
}

export const DOCTOR_STATISTICS_VIEW_KEYS: Record<string, string> = {
    overview: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.OVERVIEW',
    devices: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.DEVICES',
    dns: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.DNS',
    firewall: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.FIREWALL',
    https: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.HTTPS',
    'vpn-tor': 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.VPN_TOR',
    system: 'ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.SYSTEM'
};

const PRESET_KEYS: Record<string, string> = {
    '15m': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_15M',
    '1h': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_1H',
    '6h': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_6H',
    '24h': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_24H',
    '7d': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_7D'
};

const COMPARE_KEYS: Record<string, string> = {
    previous: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_PREVIOUS',
    sameTimeYesterday: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_SAME_TIME_YESTERDAY',
    sameTimeLastWeek: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_SAME_TIME_LAST_WEEK',
    none: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_NONE'
};

const UNIT_KEYS: Record<string, string> = {
    auto: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_AUTO',
    minute: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_MINUTE',
    hour: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_HOUR',
    day: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_DAY'
};

export function doctorRangeLabel(context: AnalysisContext, i18n: I18n): string {
    const range = context.range || {};
    if (range.from && range.to) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.RANGE_CUSTOM', { from: range.from, to: range.to });
    }
    const key = PRESET_KEYS[range.preset || '1h'];
    return i18n.t(key || PRESET_KEYS['1h']);
}

export function doctorCompareLabel(context: AnalysisContext, i18n: I18n): string {
    return i18n.t(COMPARE_KEYS[context.compare || 'previous'] || COMPARE_KEYS.previous);
}

export function doctorUnitLabel(context: AnalysisContext, i18n: I18n): string {
    return i18n.t(UNIT_KEYS[context.unit || 'auto'] || UNIT_KEYS.auto);
}

export function doctorDeviceLabel(devices: DoctorDevice[], deviceId: string | null | undefined, i18n: I18n): string {
    if (!deviceId) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.DEVICE_ALL');
    }
    const device = devices.find((entry) => entry.id === deviceId);
    if (!device) {
        return deviceId;
    }
    const ips = Array.isArray(device.ips) && device.ips.length > 0 ? ' (' + device.ips.join(', ') + ')' : '';
    return (device.name || device.id) + ips;
}

export function doctorContextSummary(context: AnalysisContext, i18n: I18n): string {
    const parts = [doctorRangeLabel(context, i18n), doctorCompareLabel(context, i18n), doctorUnitLabel(context, i18n)];
    return parts.join(' · ');
}

export function parseHashQueryString(queryString: string): Record<string, string> {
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

export function doctorLocationQuery(): Record<string, string> {
    if (typeof window === 'undefined') {
        return {};
    }
    const hash = window.location.hash || '';
    const index = hash.indexOf('?');
    if (index !== -1) {
        return parseHashQueryString(hash.slice(index + 1));
    }
    return {};
}

export function writeDoctorLocationQuery(patch: Record<string, string | null>): void {
    if (typeof window === 'undefined') {
        return;
    }
    const location = window.location;
    const hash = location.hash || '';
    const queryIndex = hash.indexOf('?');
    if (!hash || !/^#!?\/doctor(?:\/)?(?:\?|$)/.test(hash)) {
        if (Object.keys(patch).length === 0) {
            return;
        }
    }
    const hashPath = queryIndex === -1
        ? (hash && /^#!?\/doctor/.test(hash) ? hash : '#!/doctor')
        : hash.slice(0, queryIndex);
    const query = parseHashQueryString(queryIndex === -1 ? '' : hash.slice(queryIndex + 1));
    Object.keys(patch).forEach((key) => {
        const value = patch[key];
        if (value === null || value === undefined || value === '') {
            delete query[key];
        } else {
            query[key] = String(value);
        }
    });
    const qs = Object.keys(query)
        .filter((key) => query[key] !== undefined && query[key] !== '')
        .map((key) => encodeURIComponent(key) + '=' + encodeURIComponent(query[key]))
        .join('&');
    const nextHash = hashPath + (qs ? '?' + qs : '');
    window.history.replaceState(null, '', location.pathname + location.search + nextHash);
}

export function originLabelForReturnTo(returnTo: string | null | undefined, i18n: I18n): string {
    if (!isSafeReturnTo(returnTo)) {
        return '';
    }
    const hashTarget = returnToHashTarget(returnTo);
    if (!hashTarget) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_PREVIOUS');
    }
    const queryIndex = hashTarget.indexOf('?');
    const query = parseHashQueryString(queryIndex === -1 ? '' : hashTarget.slice(queryIndex + 1));
    const path = (queryIndex === -1 ? hashTarget : hashTarget.slice(0, queryIndex)).replace(/^#!/, '');
    if (path.startsWith('/developer')) {
        if (isStatisticsView(query.view)) {
            const viewKey = DOCTOR_STATISTICS_VIEW_KEYS[query.view];
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_STATISTICS_VIEW', {
                view: i18n.t(viewKey)
            });
        }
        if (query.tab === 'statistics') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_STATISTICS');
        }
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_DEVELOPER');
    }
    if (path.startsWith('/doctor')) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_PREVIOUS');
    }
    if (path.startsWith('/https/manualrecording')) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_MANUAL_RECORDING');
    }
    if (path.startsWith('/https/fails')) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_SSL_FAILS');
    }
    if (path.startsWith('/system/diagnostics')) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_DIAGNOSTICS');
    }
    if (path.startsWith('/devices')) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_DEVICE');
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ORIGIN_PREVIOUS');
}

export function doctorDeepLink(tool: string, context: AnalysisContext, returnTo?: string): string {
    const safeReturnTo = returnTo && isSafeReturnTo(returnTo) ? returnTo : undefined;
    return openInDoctor(tool, context, { returnTo: safeReturnTo });
}

export function doctorLinkWithCurrentLocation(tool: string, context?: AnalysisContext): string {
    const returnTo = relativeCurrentRoute();
    return openInDoctor(tool, context || createDefaultAnalysisContext(), {
        returnTo: isSafeReturnTo(returnTo) ? returnTo : undefined
    });
}

export function doctorHrefForStatistics(tool: string, context: AnalysisContext): string {
    const returnTo = relativeCurrentRoute();
    return openInDoctor(tool, context, {
        returnTo: isSafeReturnTo(returnTo) ? returnTo : undefined
    });
}

export function doctorTorHrefForStatistics(context: AnalysisContext): string {
    const params = new URLSearchParams();
    params.set('view', 'tor');
    const contextQuery = serializeAnalysisContextQuery(context);
    Object.keys(contextQuery).forEach((key) => params.set(key, contextQuery[key]));
    const returnTo = relativeCurrentRoute();
    if (isSafeReturnTo(returnTo)) {
        params.set('returnTo', returnTo);
    }
    return '/settings/#!/doctor?' + params.toString();
}

export function openInDoctorLabel(i18n: I18n): string {
    const key = 'ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.OPEN_IN_DOCTOR';
    if (typeof i18n.has === 'function') {
        return i18n.has(key) ? i18n.t(key) : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.START_BUTTON');
    }
    return i18n.t(key);
}

export function doctorRunsLink(): string {
    return '/settings/#!/doctor?view=runs';
}

export function navigateHash(target: string): void {
    if (typeof window === 'undefined') {
        return;
    }
    try {
        window.location.hash = target.startsWith('#') ? target : '#' + target;
    } catch (e) {
        // ignore navigation failures in restricted environments
    }
}
