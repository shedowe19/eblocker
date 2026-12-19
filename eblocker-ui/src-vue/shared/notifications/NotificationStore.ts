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
import { reactive } from 'vue';

export type NotificationKind = 'info' | 'warning' | 'error';

export interface NotificationItem {
    id: number;
    kind: NotificationKind;
    messageKey: string;
    params: Record<string, unknown>;
    title?: string;
    timer?: ReturnType<typeof setTimeout>;
}

const DEFAULT_HIDE_DELAY = 3000;

export class NotificationStore {
    readonly items = reactive<NotificationItem[]>([]);
    private nextId = 1;

    info(messageKey: string, params: Record<string, unknown> = {}, delay: number = DEFAULT_HIDE_DELAY): number {
        return this.add('info', messageKey, params, delay);
    }

    warning(messageKey: string, params: Record<string, unknown> = {}, delay: number = DEFAULT_HIDE_DELAY): number {
        return this.add('warning', messageKey, params, delay);
    }

    error(messageKey: string, data?: unknown, delay: number = 0): number {
        const response = (data && typeof data === 'object' ? data : {}) as Record<string, unknown>;
        const status = typeof response.status === 'number' ? response.status : undefined;
        const msg = typeof response.statusText === 'string'
            ? response.statusText
            : response.message && typeof response.message === 'string' ? response.message : undefined;
        const details = response.data;
        const params: Record<string, unknown> = {
            status,
            msg,
            details
        };
        let title: string | undefined;
        if (status !== undefined || msg) {
            title = [status, msg].filter((part) => part !== undefined && part !== '').join(' - ');
            if (typeof details === 'string' && details.length > 0) {
                title += ' - ' + details;
            }
        }
        return this.add('error', messageKey, params, delay, title);
    }

    remove(id: number): void {
        const index = this.items.findIndex((item) => item.id === id);
        if (index !== -1) {
            const item = this.items[index];
            if (item.timer !== undefined) {
                clearTimeout(item.timer);
            }
            this.items.splice(index, 1);
        }
    }

    clear(): void {
        this.items.forEach((item) => {
            if (item.timer !== undefined) {
                clearTimeout(item.timer);
            }
        });
        this.items.splice(0, this.items.length);
    }

    private add(
        kind: NotificationKind,
        messageKey: string,
        params: Record<string, unknown>,
        delay: number,
        title?: string
    ): number {
        const id = this.nextId++;
        const item: NotificationItem = {
            id,
            kind,
            messageKey,
            params,
            title
        };
        if (delay > 0) {
            item.timer = setTimeout(() => {
                this.remove(id);
            }, delay);
        }
        this.items.push(item);
        return id;
    }
}
