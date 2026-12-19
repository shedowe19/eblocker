/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

const RE_FILENAME_STAR = /filename\*\s*=\s*(?:UTF-8'')?([^;]+)/i;
const RE_FILENAME_QUOTED = /filename\s*=\s*"([^"]*)"/i;
const RE_FILENAME = /filename\s*=\s*([^;]+)/i;
const REVOKE_DELAY_MS = 1000;

function decodeFilename(value: string, defaultFilename: string): string {
    const trimmed = value.trim().replace(/^"|"$/g, '');
    if (trimmed.length === 0) {
        return defaultFilename;
    }
    try {
        return decodeURIComponent(trimmed);
    } catch (e) {
        return trimmed;
    }
}

export function extractFilename(contentDisposition: string | null | undefined, defaultFilename: string): string {
    if (typeof contentDisposition !== 'string' || contentDisposition.length === 0) {
        return defaultFilename;
    }
    let match = RE_FILENAME_STAR.exec(contentDisposition);
    if (match) {
        return decodeFilename(match[1], defaultFilename);
    }
    match = RE_FILENAME_QUOTED.exec(contentDisposition) || RE_FILENAME.exec(contentDisposition);
    if (match) {
        return decodeFilename(match[1], defaultFilename);
    }
    return defaultFilename;
}

export interface DownloadOptions {
    timeoutMs?: number;
    contentType?: string;
}

export interface BlobDownload {
    blob: Blob;
    filename: string;
    contentType: string;
}

/*
 * Authenticated blob downloads. The JWT is sent as Authorization header by
 * AdminApiClient; tokens are never added to URLs.
 */
export class FileDownloadService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    extractFilename(contentDisposition: string | null | undefined, defaultFilename: string): string {
        return extractFilename(contentDisposition, defaultFilename);
    }

    async fetchBlob(path: string, defaultFilename: string, options: DownloadOptions = {}): Promise<BlobDownload> {
        const result = await this.api.downloadBlob(path, options.timeoutMs);
        const headerValue = result.response.headers && typeof result.response.headers.get === 'function'
            ? result.response.headers.get('Content-Disposition')
            : null;
        const filename = extractFilename(headerValue, defaultFilename);
        const contentType = options.contentType || result.contentType || 'application/octet-stream';
        return { blob: result.blob, filename, contentType };
    }

    async download(path: string, defaultFilename: string, options: DownloadOptions = {}): Promise<string> {
        try {
            const result = await this.fetchBlob(path, defaultFilename, options);
            if (!this.triggerDownload(result.blob, result.contentType, result.filename)) {
                this.logger.error('Cannot download file: browser does not support Blob downloads');
                throw 'download-not-supported';
            }
            return result.filename;
        } catch (error) {
            this.logger.error('Error downloading file from ' + path, error);
            throw error;
        }
    }

    triggerDownload(blob: Blob, contentType: string, filename: string): boolean {
        if (typeof window === 'undefined' || !window.URL ||
            typeof window.URL.createObjectURL !== 'function' ||
            !window.document || typeof window.document.createElement !== 'function') {
            return false;
        }
        const typedBlob = blob.type ? blob : new Blob([blob], { type: contentType || 'application/octet-stream' });
        const url = window.URL.createObjectURL(typedBlob);
        const anchor = window.document.createElement('a');
        anchor.href = url;
        anchor.download = filename;
        anchor.style.display = 'none';
        window.document.body.appendChild(anchor);
        try {
            anchor.click();
        } finally {
            window.document.body.removeChild(anchor);
            window.setTimeout(() => {
                if (typeof window.URL.revokeObjectURL === 'function') {
                    window.URL.revokeObjectURL(url);
                }
            }, REVOKE_DELAY_MS);
        }
        return true;
    }
}
