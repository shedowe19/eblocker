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
import { FILTER_TYPE } from '../../shared/constants/filterTypes';
import type { ProductInfo } from '../../shared/types';
import type {
    DashboardCardModel,
    DashboardDevice,
    DashboardProfile,
    PauseStatus,
    SslStatus,
    VpnHomeStatus
} from '../types';
import type { DeviceSelectorService } from './DeviceSelectorService';
import type { DeviceService } from './DeviceService';
import type { PauseService } from './PauseService';
import type { SslService } from './SslService';
import type { UserProfileService } from './UserProfileService';
import type { VpnHomeService } from './VpnHomeService';

export class CardAvailabilityService {
    private device: DashboardDevice = {};
    private globalSslState = false;
    private profile: DashboardProfile = {};
    private pause: PauseStatus = {};
    private vpnHomeStatus: VpnHomeStatus = {};

    constructor(
        private readonly deviceService: DeviceService,
        private readonly sslService: SslService,
        private readonly userProfileService: UserProfileService,
        private readonly pauseService: PauseService,
        private readonly vpnHomeService: VpnHomeService,
        private readonly deviceSelector: DeviceSelectorService
    ) {}

    async updateData(): Promise<void> {
        const results = await Promise.allSettled([
            this.getDevice(),
            this.getSslState(),
            this.getUserProfile(),
            this.getPause(),
            this.getVpnHomeStatus()
        ]);
        // Individual failures keep the previous (or default) state so that
        // one unavailable endpoint does not break the complete dashboard.
        return results.length > 0 ? undefined : undefined;
    }

    private async getDevice(): Promise<void> {
        const response = await this.deviceService.getDevice();
        this.device = response.data || {};
    }

    private async getSslState(): Promise<void> {
        const response = await this.sslService.getSslStatus();
        this.globalSslState = response.data ? response.data.globalSslStatus === true : false;
    }

    private async getUserProfile(): Promise<void> {
        const response = await this.userProfileService.getCurrentUsersProfile();
        this.profile = response.data || {};
    }

    private async getPause(): Promise<void> {
        const response = await this.pauseService.getPause();
        this.pause = response.data || {};
    }

    private async getVpnHomeStatus(): Promise<void> {
        const response = await this.vpnHomeService.loadStatus();
        this.vpnHomeStatus = response.data || {};
    }

    private isInternetAccessLocked(device: DashboardDevice): boolean {
        return device.operatingUser === 2;
    }

    private hasFeature(feature: string | undefined, productInfo: ProductInfo | undefined): boolean {
        if (feature === 'WOL') {
            return true;
        }
        if (!productInfo || !Array.isArray(productInfo.productFeatures)) {
            return false;
        }
        return productInfo.productFeatures.indexOf(feature as string) > -1;
    }

    isCardAvailable(card: DashboardCardModel, productInfo: ProductInfo | undefined): boolean {
        const device = this.device || {};
        const profile = this.profile || {};
        const vpnHomeStatus = this.vpnHomeStatus || {};
        if (!this.hasFeature(card.requiredFeature, productInfo)) {
            return false;
        } else if (card.name === 'DNS_STATISTICS') {
            return this.isDnsCardAvailable(device) || this.isInternetAccessLocked(device);
        } else if (card.name === 'WHITELIST') {
            return this.isPatternFilterCardAvailable(this.globalSslState, device) ||
                this.isInternetAccessLocked(device);
        } else if (card.name === 'SSL') {
            return this.isSslCardAvailable() || this.isInternetAccessLocked(device);
        } else if (card.name === 'ONLINE_TIME') {
            return this.isOnlineTimeCardAvailable(device, profile) || this.isInternetAccessLocked(device);
        } else if (card.name === 'PAUSE') {
            return this.isPauseCardAvailable(device) || this.isInternetAccessLocked(device);
        } else if (card.name === 'MOBILE') {
            return this.isMobileCardAvailable(vpnHomeStatus, device) || this.isInternetAccessLocked(device);
        } else if (card.name === 'USER') {
            return this.isUserCardAvailable(device);
        } else if (card.name === 'ICON') {
            return this.isIconCardAvailable(device, this.globalSslState) || this.isInternetAccessLocked(device);
        } else if (card.name === 'FRAG_FINN') {
            return this.isFragFinnCardAvailable(profile);
        } else if (card.name === 'CONNECTION_TEST') {
            return this.isConnectionTestCardAvailable(device);
        } else if (card.name === 'PARENTAL_CONTROL') {
            return this.isParentalControlCardAvailable();
        } else if (card.name === 'ANONYMIZATION') {
            return this.isAnonymizationCardAvailable();
        } else if (card.name === 'FILTER') {
            return false;
        }
        return true;
    }

    private isPatternFilterCardAvailable(globalSslState: boolean, device: DashboardDevice): boolean {
        return device.filterMode !== FILTER_TYPE.DNS &&
            (device.filterMode !== FILTER_TYPE.AUTOMATIC || (globalSslState && device.sslEnabled === true)) &&
            this.deviceSelector.isLocalDevice();
    }

    private isSslCardAvailable(): boolean {
        return this.globalSslState && this.deviceSelector.isLocalDevice();
    }

    private isDnsCardAvailable(device: DashboardDevice): boolean {
        return device.filterMode !== FILTER_TYPE.NONE;
    }

    private isOnlineTimeCardAvailable(device: DashboardDevice, profile: DashboardProfile): boolean {
        return device.enabled === true && (profile.controlmodeTime === true || profile.controlmodeMaxUsage === true);
    }

    private isPauseCardAvailable(device: DashboardDevice): boolean {
        if (this.deviceSelector.isLocalDevice()) {
            return device.enabled === true || device.paused === true;
        }
        const remoteDevice = this.deviceSelector.getSelectedDevice();
        return !!remoteDevice && (remoteDevice.enabled === true || remoteDevice.paused === true);
    }

    private isMobileCardAvailable(vpnHomeStatus: VpnHomeStatus, device: DashboardDevice): boolean {
        return vpnHomeStatus.isRunning === true && device.mobileState === true &&
            this.deviceSelector.isLocalDevice();
    }

    private isUserCardAvailable(device: DashboardDevice): boolean {
        return device.assignedUser !== device.defaultSystemUser &&
            this.deviceSelector.isLocalDevice();
    }

    private isIconCardAvailable(device: DashboardDevice, sslGlobal: boolean): boolean {
        return (!device.controlBarAutoMode || (device.sslEnabled === true && sslGlobal)) &&
            this.deviceSelector.isLocalDevice();
    }

    private isFragFinnCardAvailable(profile: DashboardProfile): boolean {
        return profile.controlmodeUrls === true;
    }

    private isConnectionTestCardAvailable(device: DashboardDevice): boolean {
        return device.enabled === true && this.deviceSelector.isLocalDevice() && !device.paused;
    }

    private isParentalControlCardAvailable(): boolean {
        return this.deviceSelector.isLocalDevice();
    }

    private isAnonymizationCardAvailable(): boolean {
        return this.deviceSelector.isLocalDevice();
    }

    onlyShowInDropdown(card: DashboardCardModel): boolean {
        if (card.name === 'PAUSE') {
            return this.pause !== undefined && this.pause !== null &&
                this.pause.pausingAllowed !== undefined && !this.pause.pausingAllowed;
        }
        return false;
    }

    getTooltipForDisableState(card: DashboardCardModel): string | undefined {
        if (card.name === 'PAUSE') {
            return this.pause !== undefined && this.pause !== null &&
                this.pause.pausingAllowed !== undefined && !this.pause.pausingAllowed
                ? 'PAUSE.CARD.TOOLTIP_MENU'
                : undefined;
        }
        return undefined;
    }
}
