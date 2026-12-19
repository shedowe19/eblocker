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
import type { ApiClient } from '../../shared/api/http';
import type { SecurityService } from '../../shared/api/session';
import {
    createPauseHandoff,
    isPauseHandoffValid,
    parsePauseHandoffRequest,
    PAUSE_HANDOFF_RESPONSE_TYPE,
    writePauseHandoff,
    type PauseHandoff,
    type PauseHandoffResponseMessage
} from '../../shared/utils/pause-handoff';
import { DASHBOARD_PAUSE_PATH } from '../constants';
import type { Logger } from '../logger';

export class ConsoleService {
    private consoleUrl: string | undefined;
    private dashboardUrl: string | undefined;
    private dashboardPauseUrl: string = DASHBOARD_PAUSE_PATH;
    private pendingPauseHandoff: PauseHandoff | undefined;
    private pausePopup: Window | null = null;
    private pauseHandoffListener: ((event: MessageEvent) => void) | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly session: SecurityService,
        private readonly logger: Logger
    ) {}

    async init(): Promise<string | undefined> {
        try {
            const scheme = typeof window !== 'undefined' ? window.location.protocol : '';
            const response = await this.api.get<unknown>('/api/controlbar/console/ip', {
                headers: { Scheme: scheme }
            });
            if (typeof response.data === 'string') {
                this.consoleUrl = response.data;
                this.dashboardUrl = this.consoleUrl + '/dashboard/';
                // Same-origin dashboard path: the pause token is handed over via localStorage.
                this.dashboardPauseUrl = DASHBOARD_PAUSE_PATH;
                return this.consoleUrl;
            }
        } catch (error) {
            this.logger.error('Error while getting server url ', error);
        }
        return undefined;
    }

    goToConsole(openInCurrentTab: boolean): void {
        const url = this.consoleUrl || '/';
        if (openInCurrentTab) {
            window.location.href = url;
        } else {
            window.open(url, 'eblocker.console');
        }
    }

    goToConsoleAnon(openInCurrentTab: boolean): void {
        const base = this.consoleUrl || '';
        if (openInCurrentTab) {
            window.location.href = base || '/';
        } else {
            window.open((base || '') + '/#!/anonymization', 'eblocker.console.anon');
        }
    }

    goToDashboard(openInCurrentTab: boolean): void {
        const url = this.dashboardUrl || '/dashboard/';
        if (openInCurrentTab) {
            window.location.href = url;
        } else {
            window.open(url, 'eblocker.dashboard');
        }
    }

    preparePauseNavigation(): string {
        const token = this.session.getToken();
        const handoff = createPauseHandoff(token);
        if (handoff) {
            this.pendingPauseHandoff = handoff;
            this.ensurePauseHandoffListener();
        }
        // Same-site/top-level fallback; cross-site iframes hand the token over
        // to the opened popup via postMessage instead (storage partitioning).
        if (!writePauseHandoff(typeof window !== 'undefined' ? window : undefined, token)) {
            this.logger.warn('Could not store pause token for dashboard handoff');
        }
        return this.dashboardPauseUrl;
    }

    openPausePopup(windowName: string, url: string = this.dashboardPauseUrl): Window | null {
        const popup = window.open(url, windowName);
        this.pausePopup = popup || null;
        if (popup) {
            this.ensurePauseHandoffListener();
        }
        return popup;
    }

    goToPausedDashboard(openInCurrentTab: boolean): void {
        const url = this.preparePauseNavigation();
        if (openInCurrentTab) {
            window.location.href = url;
        } else {
            this.openPausePopup('eblocker.dashboard.paused', url);
        }
    }

    dispose(): void {
        if (this.pauseHandoffListener && typeof window !== 'undefined') {
            window.removeEventListener('message', this.pauseHandoffListener);
        }
        this.pauseHandoffListener = undefined;
        this.pendingPauseHandoff = undefined;
        this.pausePopup = null;
    }

    private ensurePauseHandoffListener(): void {
        if (this.pauseHandoffListener || typeof window === 'undefined') {
            return;
        }
        this.pauseHandoffListener = (event: MessageEvent) => {
            this.handlePauseHandoffRequest(event);
        };
        window.addEventListener('message', this.pauseHandoffListener);
    }

    private handlePauseHandoffRequest(event: MessageEvent): void {
        if (typeof window === 'undefined') {
            return;
        }
        const ownOrigin = window.location.origin;
        const requestId = parsePauseHandoffRequest(event, this.pausePopup, ownOrigin);
        if (!requestId) {
            return;
        }
        const handoff = this.pendingPauseHandoff;
        if (!handoff || !isPauseHandoffValid(handoff)) {
            this.pendingPauseHandoff = undefined;
            return;
        }
        // One-time consumption: the token is only sent once to the registered popup.
        this.pendingPauseHandoff = undefined;
        const response: PauseHandoffResponseMessage = {
            type: PAUSE_HANDOFF_RESPONSE_TYPE,
            requestId,
            token: handoff.token,
            expiresAt: handoff.expiresAt
        };
        try {
            (event.source as Window).postMessage(response, ownOrigin);
        } catch (error) {
            this.logger.warn('Could not send pause token to dashboard popup', error);
        }
    }

    getDashboardUrl(): string | undefined {
        return this.dashboardUrl;
    }

    getDashboardPausedUrl(): string {
        return this.dashboardPauseUrl;
    }
}
