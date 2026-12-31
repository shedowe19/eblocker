import type { I18n } from '../../shared/i18n';

const REDACTION_CLASS_ORDER = [
    'ipv4',
    'ipv6',
    'net',
    'mac',
    'bssid',
    'host',
    'device',
    'user',
    'email',
    'ssid',
    'client',
    'gateway',
    'dns',
    'resolver',
    'url',
    'serial',
    'devid',
    'list',
    'file',
    'fields_dropped'
];

const REDACTION_CLASS_ORDER_INDEX = new Map<string, number>(
    REDACTION_CLASS_ORDER.map((key, index) => [key, index])
);

const REDACTION_CLASS_ALIASES: Record<string, string> = {
    gw: 'gateway',
    ip: 'ipv4',
    ip6: 'ipv6',
    network: 'net'
};

const SECRET_KEY_PATTERN = /secret/i;

const DETAIL_RAW_WARNING = 'DETAIL profile contains raw local diagnostic data. Keep this archive local and do not '
    + 'upload it. Secrets are removed by SecretGuard in every profile.';
const SUPPORT_INFO_WARNING = 'SUPPORT replaces identifiers with consistent tokens and includes curated log excerpts '
    + 'of at most 500 lines per file. Free-text redaction is heuristic; review manifest.json before sharing.';
const SUPPORT_HOSTNAME_MISSING_WARNING = 'SUPPORT could not determine the local OS hostname (/etc/hostname or '
    + '/proc/sys/kernel/hostname); bare hostname redaction may be incomplete.';
const SUPPORT_SHORT_HOSTNAME_MISSING_WARNING = 'SUPPORT could not determine the short hostname label; '
    + 'bare short-hostname redaction may be incomplete.';

const STATIC_SERVER_WARNING_KEYS = new Map<string, string>([
    [DETAIL_RAW_WARNING, 'ADMINCONSOLE.REPORT.SERVER_WARNING.DETAIL_RAW'],
    [SUPPORT_INFO_WARNING, 'ADMINCONSOLE.REPORT.SERVER_WARNING.SUPPORT_INFO'],
    [SUPPORT_HOSTNAME_MISSING_WARNING, 'ADMINCONSOLE.REPORT.SERVER_WARNING.SUPPORT_HOSTNAME_MISSING'],
    [SUPPORT_SHORT_HOSTNAME_MISSING_WARNING, 'ADMINCONSOLE.REPORT.SERVER_WARNING.SUPPORT_SHORT_HOSTNAME_MISSING']
]);

const PENDING_REDACTION_PATTERN = /^This build withholds (\d+) section(?:\(s\)|s)? whose automatic redaction or summarization is pending \(fail-closed\)\. See manifest withheld entries\.$/;
const VERIFICATION_FAILED_PATTERN = /^Post-redaction verification failed for (\d+) section(?:\(s\)|s)?; they were withheld fail-closed\.$/;
const WITHHELD_SUMMARY_PATTERN = /^Withheld entries: (\d+) \(pending_redaction=(\d+), unclassified=(\d+), key_material=(\d+), withheld=(\d+)\)\.$/;
const UNCLASSIFIED_DETAIL_PATTERN = /^Unclassified entries included in DETAIL: (\d+)\. Review manifest\.json before sharing\.$/;
const SECRETS_EXCLUDED_PATTERN = /^SecretGuard: (\d+) secret span(?:\(s\)|s)? excluded\.$/;

export interface RedactionSummaryItem {
    key: string;
    label: string;
    count: number;
}

function normalizeKey(key: string): string {
    return String(key ?? '').trim().toLowerCase();
}

function normalizeClassKey(key: string): string {
    const lower = normalizeKey(key);
    return REDACTION_CLASS_ALIASES[lower] ?? lower;
}

export function isSecretCounterKey(key: string): boolean {
    return SECRET_KEY_PATTERN.test(String(key ?? ''));
}

export function redactionLabel(key: string, i18n: I18n): string {
    const classKey = normalizeClassKey(key);
    const translationKey = 'ADMINCONSOLE.REPORT.REDACTION_CLASS.' + classKey;
    return i18n.has(translationKey) ? i18n.t(translationKey) : key;
}

export function compareRedactionKeys(a: string, b: string): number {
    const orderA = REDACTION_CLASS_ORDER_INDEX.get(normalizeClassKey(a));
    const orderB = REDACTION_CLASS_ORDER_INDEX.get(normalizeClassKey(b));
    const rankA = orderA === undefined ? REDACTION_CLASS_ORDER.length : orderA;
    const rankB = orderB === undefined ? REDACTION_CLASS_ORDER.length : orderB;
    if (rankA !== rankB) {
        return rankA - rankB;
    }
    const classA = normalizeClassKey(a);
    const classB = normalizeClassKey(b);
    const byClass = classA.localeCompare(classB);
    if (byClass !== 0) {
        return byClass;
    }
    const lowerA = normalizeKey(a);
    const lowerB = normalizeKey(b);
    const canonicalA = lowerA === classA ? 0 : 1;
    const canonicalB = lowerB === classB ? 0 : 1;
    if (canonicalA !== canonicalB) {
        return canonicalA - canonicalB;
    }
    const byLower = lowerA.localeCompare(lowerB);
    return byLower !== 0 ? byLower : String(a ?? '').localeCompare(String(b ?? ''));
}

export function sortRedactionKeys(keys: string[]): string[] {
    return [...keys].sort(compareRedactionKeys);
}

function numericCount(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

export function replacementSummaryItems(
    counts: Record<string, unknown> | undefined | null,
    i18n: I18n
): RedactionSummaryItem[] {
    if (!counts || typeof counts !== 'object') {
        return [];
    }
    return sortRedactionKeys(Object.keys(counts))
        .filter((key) => !isSecretCounterKey(key))
        .map((key) => {
            const count = numericCount(counts[key]);
            return { key, label: redactionLabel(key, i18n), count: count === undefined ? 0 : count };
        })
        .filter((item) => item.count > 0);
}

export function countSecretSpans(counts: Record<string, unknown> | undefined | null): number {
    if (!counts || typeof counts !== 'object') {
        return 0;
    }
    return Object.keys(counts).reduce((sum, key) => {
        if (!isSecretCounterKey(key)) {
            return sum;
        }
        return sum + (numericCount(counts[key]) ?? 0);
    }, 0);
}

export function localizeWithheldReason(reason: string | undefined | null, i18n: I18n): string {
    if (typeof reason !== 'string' || reason.trim().length === 0) {
        return i18n.t('ADMINCONSOLE.REPORT.PREVIEW.NO_REASON');
    }
    const trimmed = reason.trim();
    const key = 'ADMINCONSOLE.REPORT.WITHHELD_REASON.' + trimmed.toUpperCase();
    return i18n.has(key) ? i18n.t(key) : trimmed;
}

export function localizeServerWarning(warning: unknown, i18n: I18n): string {
    if (typeof warning !== 'string') {
        return warning === undefined || warning === null ? '' : String(warning);
    }
    const normalized = warning.trim().replace(/\s+/g, ' ');
    const staticKey = STATIC_SERVER_WARNING_KEYS.get(normalized);
    if (staticKey) {
        return i18n.t(staticKey);
    }
    let match = PENDING_REDACTION_PATTERN.exec(normalized);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.PENDING_REDACTION', { count: Number(match[1]) });
    }
    match = VERIFICATION_FAILED_PATTERN.exec(normalized);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.VERIFICATION_FAILED', { count: Number(match[1]) });
    }
    match = WITHHELD_SUMMARY_PATTERN.exec(normalized);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.WITHHELD_SUMMARY', {
            count: Number(match[1]),
            pending: Number(match[2]),
            unclassified: Number(match[3]),
            keyMaterial: Number(match[4]),
            withheld: Number(match[5])
        });
    }
    match = UNCLASSIFIED_DETAIL_PATTERN.exec(normalized);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.UNCLASSIFIED_DETAIL', { count: Number(match[1]) });
    }
    match = SECRETS_EXCLUDED_PATTERN.exec(normalized);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.SECRETS_EXCLUDED', { count: Number(match[1]) });
    }
    return warning;
}
