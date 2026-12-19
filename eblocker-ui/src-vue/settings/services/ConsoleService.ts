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
import { ref } from 'vue';
import { writePauseHandoff } from '../../shared/utils/pause-handoff';
import type { I18n } from '../../shared/i18n';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

const PATH = '/api/adminconsole/console/ip';
const DASHBOARD_PAUSE_PATH = '/dashboard/#!/action/pause';

export interface DashboardNavigator {
    getToken(): string | undefined;
}

export class ConsoleService {
    private consoleUrl: string | undefined;
    private dashboardUrl: string | undefined;
    private setupUrl: string | undefined;
    readonly pageSpinner = ref(false);
    readonly globalSpinner = ref(false);
    readonly navBarInitiallyOpen = ref<boolean | undefined>(undefined);

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly logger: Logger
    ) {}

    init(): Promise<string | undefined> {
        return this.api.get<string>(PATH, {
            headers: { Scheme: typeof window !== 'undefined' ? window.location.protocol : 'https:' }
        }).then((response) => {
            if (typeof response.data === 'string') {
                this.consoleUrl = response.data;
                this.dashboardUrl = this.consoleUrl + '/dashboard/';
                this.setupUrl = this.consoleUrl + '/setup/';
                return this.consoleUrl;
            }
            return undefined;
        }).catch((response) => {
            this.logger.error('Error while getting server url ', response);
            // Quickfix from legacy: do not reject, or app will not load on init / booting.
            return undefined;
        });
    }

    isInitialized(): boolean {
        return typeof this.consoleUrl === 'string' &&
            typeof this.dashboardUrl === 'string' &&
            typeof this.setupUrl === 'string';
    }

    goToConsoleAnon(openInCurrentTab: boolean): void {
        if (!this.consoleUrl) {
            return;
        }
        if (openInCurrentTab) {
            window.location.href = this.consoleUrl;
        } else {
            window.open(this.consoleUrl + '/#/anonymization', 'eblocker.console.anon');
        }
    }

    goToDashboard(openInCurrentTab: boolean, scrollToCard?: string): void {
        if (!this.dashboardUrl) {
            return;
        }
        const goToUrl = typeof scrollToCard === 'string'
            ? this.dashboardUrl + '#!/action/scroll/' + scrollToCard
            : this.dashboardUrl;
        if (openInCurrentTab) {
            window.location.href = goToUrl;
        } else {
            window.open(goToUrl, 'eblocker.dashboard');
        }
    }

    goToSetup(openInCurrentTab: boolean): void {
        if (!this.setupUrl) {
            return;
        }
        if (openInCurrentTab) {
            window.location.href = this.setupUrl;
        } else {
            window.open(this.setupUrl, 'eblocker.setup');
        }
    }

    goToDashboardMobileWizard(openInCurrentTab: boolean): void {
        if (!this.dashboardUrl) {
            return;
        }
        const goToUrl = this.dashboardUrl + '#!/wizard/eblockerMobile';
        if (openInCurrentTab) {
            window.location.href = goToUrl;
        } else {
            window.open(goToUrl, 'eblocker.dashboard');
        }
    }

    goToStaticHelp(): void {
        const goToUrl = this.i18n.t('ADMINCONSOLE.TOOLBAR.CONTENT.HELP.URL');
        window.open(goToUrl, 'eblocker.staticHelp');
    }

    showDashboardButton(): boolean {
        return this.dashboardUrl !== undefined;
    }

    getDashboardUrl(): string | undefined {
        return this.dashboardUrl;
    }

    getDashboardPausedUrl(): string {
        return DASHBOARD_PAUSE_PATH;
    }

    preparePauseNavigation(security: DashboardNavigator): string {
        if (!writePauseHandoff(window, security.getToken())) {
            this.logger.warn('Could not store pause token for dashboard handoff');
        }
        return DASHBOARD_PAUSE_PATH;
    }

    goToPausedDashboard(openInCurrentTab: boolean, security: DashboardNavigator): void {
        this.preparePauseNavigation(security);
        if (openInCurrentTab) {
            window.location.href = DASHBOARD_PAUSE_PATH;
        } else {
            window.open(DASHBOARD_PAUSE_PATH, 'eblocker.dashboard.paused');
        }
    }

    initiallyShowNavBar(value?: boolean): boolean {
        if (value !== undefined) {
            this.navBarInitiallyOpen.value = value;
        }
        return this.navBarInitiallyOpen.value === true;
    }

    isPageSpinner(value?: boolean): boolean {
        if (value !== undefined) {
            this.pageSpinner.value = value;
        }
        return this.pageSpinner.value;
    }

    isGlobalSpinner(value?: boolean): boolean {
        if (value !== undefined) {
            this.globalSpinner.value = value;
        }
        return this.globalSpinner.value;
    }
}
