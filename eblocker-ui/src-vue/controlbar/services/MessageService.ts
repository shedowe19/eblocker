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
import { ref, type Ref } from 'vue';
import { ApiError, type ApiClient } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { Logger } from '../logger';
import type { ControlbarMessage } from '../types';

const PATH = '/api/messages';

export function dateSortFunction(x: ControlbarMessage, y: ControlbarMessage): number {
    const xDate = x.date || '';
    const yDate = y.date || '';
    if (xDate > yDate) {
        return 1;
    }
    if (xDate < yDate) {
        return -1;
    }
    return 0;
}

export function severitySortFunction(x: ControlbarMessage, y: ControlbarMessage): number {
    if (x.messageSeverity === 'ALERT' && y.messageSeverity === 'INFO') {
        return 1;
    }
    if (x.messageSeverity === 'INFO' && y.messageSeverity === 'ALERT') {
        return -1;
    }
    return 0;
}

export class MessageService {
    readonly messages: Ref<ControlbarMessage[]> = ref<ControlbarMessage[]>([]);
    private messagePromise: Promise<ControlbarMessage[]> | undefined;
    private rejected = false;

    constructor(
        private readonly api: ApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    getMessages(reload: boolean = false): Promise<ControlbarMessage[]> {
        if (this.messagePromise === undefined || reload || this.rejected) {
            this.rejected = false;
            this.messagePromise = this.loadMessages().catch((error) => {
                this.rejected = true;
                this.messagePromise = undefined;
                throw error;
            });
        }
        return this.messagePromise;
    }

    private async loadMessages(): Promise<ControlbarMessage[]> {
        try {
            const response = await this.api.get<ControlbarMessage[]>(PATH);
            const messages = Array.isArray(response.data) ? response.data : [];
            const processed = this.getMessagesForThisSession(messages);
            this.messages.value = processed;
            return processed;
        } catch (error) {
            const status = error instanceof ApiError ? error.status : 0;
            this.logger.error('Cannot load messages: ', status);
            throw error;
        }
    }

    private getMessagesForThisSession(messages: ControlbarMessage[]): ControlbarMessage[] {
        const locale = this.i18n.locale.value;
        return messages.map((raw) => {
            const message: ControlbarMessage = { ...raw };
            if (message.titleKey === undefined) {
                message.title = message.titles ? message.titles[locale] : undefined;
            }
            if (message.contentKey === undefined) {
                message.content = message.contents ? message.contents[locale] : undefined;
            }
            if (message.doNotShowAgain === undefined) {
                message.doNotShowAgain = false;
            }
            return message;
        });
    }

    sortMessagesByDate(messages: ControlbarMessage[]): ControlbarMessage[] {
        return messages.sort(dateSortFunction);
    }

    sortMessagesBySeverity(messages: ControlbarMessage[]): ControlbarMessage[] {
        return messages.sort(severitySortFunction);
    }

    async updateDoNotShowAgain(id: number, doNotShowAgainStatus: boolean = true): Promise<void> {
        try {
            await this.api.put<unknown>(PATH + '/donotshowagain', {
                messageId: id,
                doNotShowAgain: doNotShowAgainStatus
            });
            this.logger.info('Successfully called donotshowagain for message ' + id);
        } catch (error) {
            this.logger.error('Failed to call donotshowagain for message ' + id, error);
            throw error;
        }
    }

    async hideMessage(id: number): Promise<void> {
        try {
            await this.api.post<unknown>(PATH + '/hide', { messageId: id });
            this.removeMessage(id);
        } catch (error) {
            this.logger.error('Failed to call hide message for ' + id + '. Server responded: ', error);
            throw error;
        }
    }

    async executeAction(id: number): Promise<void> {
        try {
            await this.api.post<unknown>(PATH + '/action', { messageId: id });
            this.removeMessage(id);
        } catch (error) {
            this.logger.error('Failed to execute action with id ' + id, error);
            throw error;
        }
    }

    removeMessage(messageId: number): void {
        const index = this.messages.value.findIndex((message) => message.id === messageId);
        if (index !== -1) {
            this.messages.value.splice(index, 1);
        }
    }

    hasAlertMessage(): boolean {
        return this.messages.value.some((message) => message.messageSeverity === 'ALERT');
    }

    reset(): void {
        this.messagePromise = undefined;
        this.rejected = false;
        this.messages.value = [];
    }
}
