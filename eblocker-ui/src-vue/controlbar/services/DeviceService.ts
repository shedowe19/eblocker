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
import type { ApiClient, ApiResponse } from '../../shared/api/http';
import { FILTER_TYPE } from '../../shared/constants/filterTypes';
import type { Logger } from '../logger';
import type { ControlbarDevice, PauseStatus } from '../types';

const PATH = '/api/controlbar/device';
const PATH_PAUSE = '/api/device/';

export type FilterMode = 'AUTOMATIC' | 'PLUG_AND_PLAY' | 'PLUG_AND_PLAY_NO_SSL' | 'ADVANCED' | 'NONE';

export class DeviceService {
    private currentDeviceCache: Promise<ApiResponse<ControlbarDevice>> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    getDevice(): Promise<ApiResponse<ControlbarDevice>> {
        if (this.currentDeviceCache === undefined) {
            this.currentDeviceCache = this.api.get<ControlbarDevice>(PATH).catch((error) => {
                // Do not cache rejected requests so a later call can retry.
                this.currentDeviceCache = undefined;
                throw error;
            });
        }
        return this.currentDeviceCache;
    }

    getCurrentDevice(): Promise<ApiResponse<ControlbarDevice>> {
        return this.getDevice();
    }

    async getShowPauseDialogFlag(): Promise<ApiResponse<boolean>> {
        try {
            return await this.api.get<boolean>(PATH_PAUSE + 'dialogStatus');
        } catch (error) {
            this.logger.error('Unable to get pause dialog status flag ', error);
            throw error;
        }
    }

    async getPauseDialogDoNotShowAgainFlag(): Promise<ApiResponse<boolean>> {
        try {
            return await this.api.get<boolean>(PATH_PAUSE + 'dialogStatusDoNotShowAgain');
        } catch (error) {
            this.logger.error('Unable to get pause dialog do not show again flag ', error);
            throw error;
        }
    }

    async getPauseStatus(): Promise<ApiResponse<PauseStatus>> {
        try {
            return await this.api.get<PauseStatus>(PATH_PAUSE + 'pauseStatus');
        } catch (error) {
            this.logger.error('Unable to get pause status ', error);
            throw error;
        }
    }

    async updateShowPauseDialogFlag(param: boolean): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post(PATH_PAUSE + 'dialogStatus', { showPauseDialog: param });
        } catch (error) {
            this.logger.error('Unable to set show pause dialog flag  ', error);
            throw error;
        }
    }

    async updatePauseDialogDoNotShowAgainFlag(param: boolean): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post(PATH_PAUSE + 'dialogStatusDoNotShowAgain', {
                doNotShowPauseDialogAgain: param
            });
        } catch (error) {
            this.logger.error('Unable to set pause dialog do not show again flag  ', error);
            throw error;
        }
    }

    async updatePlugAndPlayAdsEnabledStatus(id: unknown, bool: boolean): Promise<ApiResponse<unknown> | unknown> {
        try {
            return await this.api.put(PATH + '/ads/' + String(id), bool);
        } catch (error) {
            return error;
        }
    }

    async updatePlugAndPlayTrackersEnabledStatus(id: unknown, bool: boolean): Promise<ApiResponse<unknown> | unknown> {
        try {
            return await this.api.put(PATH + '/trackers/' + String(id), bool);
        } catch (error) {
            return error;
        }
    }

    getFilterMode(
        mode: string | undefined,
        globalSslState: boolean | undefined,
        device: ControlbarDevice
    ): FilterMode {
        // Not automatic mode and SSL disabled either globally or on device (plug and play has different view)
        if (mode === FILTER_TYPE.DNS && (!globalSslState || !device.sslEnabled)) {
            return (mode + '_NO_SSL') as FilterMode;
        } else if (mode !== FILTER_TYPE.AUTOMATIC && globalSslState && device.sslEnabled) {
            return mode as FilterMode;
        }
        return globalSslState && device.sslEnabled ? FILTER_TYPE.PATTERN : FILTER_TYPE.DNS;
    }
}
