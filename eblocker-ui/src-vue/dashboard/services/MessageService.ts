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
import { ApiError, type ApiClient, type ApiResponse } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { Logger } from '../logger';
import type { DashboardMessage } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/messages';

export class MessageService {
    private readonly cache = new DataCache();
    private syncTimer: ReturnType<typeof setInterval> | undefined;
    private numberOfAlerts = 0;
    private numberOfInfo = 0;

    constructor(
        private readonly api: ApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    getMessages(reload?: boolean): Promise<ApiResponse<DashboardMessage[]>> {
        return this.cache.load(reload, async () => {
            const response = await this.api.get<DashboardMessage[]>(PATH);
            const raw = Array.isArray(response.data) ? response.data : [];
            const language = this.i18n.locale.value;
            const messages = raw.map((message) => {
                const copy: DashboardMessage = { ...message };
                if (copy.titleKey === undefined && copy.titles) {
                    copy.title = copy.titles[language];
                }
                if (copy.contentKey === undefined && copy.contents) {
                    copy.content = copy.contents[language];
                }
                return copy;
            });
            this.updateMessageCount(messages);
            return { ...response, data: messages };
        }, (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            this.logger.error('Cannot load messages: ', status);
        });
    }

    getNumberOfAlerts(): number {
        return this.numberOfAlerts;
    }

    getNumberOfInfo(): number {
        return this.numberOfInfo;
    }

    sortMessagesByDate(messages: DashboardMessage[]): DashboardMessage[] {
        return messages.slice().sort((x, y) => {
            const xDate = String(x.date || '');
            const yDate = String(y.date || '');
            if (xDate > yDate) {
                return 1;
            }
            if (xDate < yDate) {
                return -1;
            }
            return 0;
        });
    }

    sortMessagesBySeverity(messages: DashboardMessage[]): DashboardMessage[] {
        return messages.slice().sort((x, y) => {
            if (x.messageSeverity === 'ALERT' && y.messageSeverity === 'INFO') {
                return 1;
            }
            if (x.messageSeverity === 'INFO' && y.messageSeverity === 'ALERT') {
                return -1;
            }
            return 0;
        });
    }

    async updateDoNotShowAgain(id: number, doNotShowAgainStatus?: boolean): Promise<ApiResponse<unknown> | undefined> {
        const doNotShowAgain = doNotShowAgainStatus !== undefined ? !doNotShowAgainStatus : true;
        try {
            const response = await this.api.put<unknown>('/messages/donotshowagain', {
                messageId: id,
                doNotShowAgain
            });
            this.logger.info('Successfully called donotshowagain for message ' + id);
            return response;
        } catch (error) {
            this.logger.error('Failed to call donotshowagain for message ' + id, error);
            return undefined;
        }
    }

    async hideMessage(id: number): Promise<void> {
        try {
            await this.api.post<unknown>('/messages/hide', { messageId: id });
            await this.getMessages(true).catch(() => undefined);
        } catch (error) {
            this.logger.error('Failed to call hide message for ' + id + '. Server responded: ', error);
        }
    }

    async executeAction(id: number): Promise<void> {
        await this.api.post<unknown>('/messages/action', { messageId: id });
        await this.getMessages(true).catch(() => undefined);
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getMessages(true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }

    private updateMessageCount(messages: DashboardMessage[]): void {
        this.numberOfAlerts = 0;
        this.numberOfInfo = 0;
        messages.forEach((message) => {
            if (message.messageSeverity === 'ALERT') {
                this.numberOfAlerts++;
            } else if (message.messageSeverity === 'INFO') {
                this.numberOfInfo++;
            } else {
                this.logger.debug('Found undefined severity value: ', message);
            }
        });
    }
}
