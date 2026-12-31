export type BackupCompletionKind = 'dialog' | 'restore';

export interface BackupCompletionRecord {
    kind: BackupCompletionKind;
    warnings: Array<Record<string, any>>;
    fileName?: string;
}

const STORAGE_KEY = 'eblocker.backupCompletion';

// In-app reauthentication can resume even if sessionStorage is blocked or full.
let fallback: BackupCompletionRecord | undefined;

function getStorage(): Storage | undefined {
    try {
        return typeof sessionStorage !== 'undefined' ? sessionStorage : undefined;
    } catch (e) {
        return undefined;
    }
}

export function saveBackupCompletion(record: BackupCompletionRecord): void {
    fallback = record;
    const storage = getStorage();
    if (!storage) {
        return;
    }
    try {
        storage.setItem(STORAGE_KEY, JSON.stringify({
            kind: record.kind,
            warnings: Array.isArray(record.warnings) ? record.warnings : [],
            fileName: record.fileName
        }));
        fallback = undefined;
    } catch (e) {
        // Only USB imports have a backend completion status.
    }
}

export function readBackupCompletion(): BackupCompletionRecord | undefined {
    if (fallback) {
        return fallback;
    }
    const storage = getStorage();
    if (!storage) {
        return undefined;
    }
    try {
        const raw = storage.getItem(STORAGE_KEY);
        if (!raw) {
            return undefined;
        }
        const parsed = JSON.parse(raw);
        if (!parsed || (parsed.kind !== 'dialog' && parsed.kind !== 'restore')) {
            return undefined;
        }
        return {
            kind: parsed.kind,
            warnings: Array.isArray(parsed.warnings) ? parsed.warnings : [],
            fileName: typeof parsed.fileName === 'string' ? parsed.fileName : undefined
        };
    } catch (e) {
        return undefined;
    }
}

export function takeBackupCompletion(kind: BackupCompletionKind): BackupCompletionRecord | undefined {
    const record = readBackupCompletion();
    if (record && record.kind === kind) {
        clearBackupCompletion();
        return record;
    }
    return undefined;
}

export function clearBackupCompletion(): void {
    fallback = undefined;
    const storage = getStorage();
    if (!storage) {
        return;
    }
    try {
        storage.removeItem(STORAGE_KEY);
    } catch (e) {
        // ignore
    }
}
