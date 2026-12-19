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
import type { Logger } from '../logger';
import type { BonusTimeUsage, DashboardProfile, SearchEngineConfig } from '../types';
import { DataCache } from './DataCaching';

const PATH = '/api/userprofile';
const PATH_PC_PROFILES = '/api/dashboard/userprofiles';
const PATH_PC_SEARCH_ENGINE = '/api/dashboard/searchEngineConfig';
const PATH_SET_CONTROL_MODE_MAX_USAGE = '/api/dashboard/userprofile/maxusage/';
const PATH_SET_CONTROL_MODE_CONTENT_FILTER = '/api/dashboard/userprofile/contentfilter/';
const PATH_SET_INTERNET_ACCESS_STATUS = '/api/dashboard/userprofile/inetnetaccess/';
const PATH_SET_INTERNET_BONUS_TIME = '/api/dashboard/userprofile/bonustime/';
const CONFIG = { timeoutMs: 3000 };
const SYNC_INTERVAL = 10000;

export class UserProfileService {
    private readonly profileCache = new DataCache();
    private readonly profilesCache = new DataCache();
    private cachedProfiles: DashboardProfile[] | undefined;
    private syncTimer: ReturnType<typeof setInterval> | undefined;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger
    ) {}

    loadProfile(reload?: boolean): Promise<ApiResponse<DashboardProfile>> {
        return this.profileCache.load(reload, () => this.api.get<DashboardProfile>(PATH, CONFIG), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting profile from the eBlocker failed with status ' + status + ' - ' + String(data));
        });
    }

    getUserProfiles(reload?: boolean): Promise<ApiResponse<DashboardProfile[]>> {
        return this.profilesCache.load(reload, async () => {
            const response = await this.api.get<DashboardProfile[]>(PATH_PC_PROFILES, CONFIG);
            this.cachedProfiles = Array.isArray(response.data) ? response.data : [];
            return { ...response, data: this.cachedProfiles };
        }, (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Getting user profiles failed with status ' + status + ' - ' + String(data));
        });
    }

    invalidateCache(): void {
        this.profilesCache.clear();
        this.profileCache.clear();
    }

    getUserProfileById(id: unknown): DashboardProfile | undefined {
        if (!Array.isArray(this.cachedProfiles) || id === undefined || id === null) {
            return undefined;
        }
        return this.cachedProfiles.find((profile) => profile.id === id || String(profile.id) === String(id));
    }

    async getSearchEngineConfig(): Promise<ApiResponse<Record<string, SearchEngineConfig>>> {
        try {
            return await this.api.get<Record<string, SearchEngineConfig>>(PATH_PC_SEARCH_ENGINE);
        } catch (error) {
            this.logger.error('Unable to get filter lists', error);
            throw error;
        }
    }

    getCurrentUsersProfile(reload?: boolean): Promise<ApiResponse<DashboardProfile>> {
        return this.loadProfile(reload);
    }

    async setControlModeMaxUsage(id: unknown, value: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>(PATH_SET_CONTROL_MODE_MAX_USAGE + id, value);
        } catch (error) {
            this.logger.error('Unable to set ControlModeMaxUsage for profile ' + id, error);
            throw error;
        }
    }

    async setControlModeContentFilter(profileId: unknown, value: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>(PATH_SET_CONTROL_MODE_CONTENT_FILTER + profileId, value);
        } catch (error) {
            this.logger.error('Unable to set ControlModeContentFilter for profile ' + profileId, error);
            throw error;
        }
    }

    async setInternetAccessStatus(profileId: unknown, value: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>(PATH_SET_INTERNET_ACCESS_STATUS + profileId, value);
        } catch (error) {
            this.logger.error('Unable to set internet access status for profile ' + profileId);
            throw error;
        }
    }

    async getInternetAccessStatus(profileId: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.get<unknown>(PATH_SET_INTERNET_ACCESS_STATUS + profileId);
        } catch (error) {
            this.logger.error('Unable to get internet access status for profile ' + profileId);
            throw error;
        }
    }

    async addBonusTimeForToday(profileId: unknown, minutes: number): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.post<unknown>(PATH_SET_INTERNET_BONUS_TIME + profileId, minutes);
        } catch (error) {
            this.logger.error('Unable to add bonus time for profile ' + profileId);
            throw error;
        }
    }

    getBonusTimeForToday(profile: DashboardProfile | undefined): BonusTimeUsage | null {
        if (!profile || !profile.bonusTimeUsage) {
            return null;
        }
        const bonus = profile.bonusTimeUsage;
        if (Array.isArray(bonus.dateTime) && bonus.dateTime.length >= 3) {
            const dt = bonus.dateTime;
            const today = new Date(Date.now());
            if (today.getFullYear() === dt[0] &&
                today.getMonth() + 1 === dt[1] &&
                today.getDate() === dt[2]) {
                return bonus;
            }
        }
        return null;
    }

    async resetBonusTimeForToday(profileId: unknown): Promise<ApiResponse<unknown>> {
        try {
            return await this.api.delete<unknown>(PATH_SET_INTERNET_BONUS_TIME + profileId);
        } catch (error) {
            this.logger.error('Unable to remove bonus time for profile ' + profileId);
            throw error;
        }
    }

    start(interval: number = SYNC_INTERVAL): void {
        if (this.syncTimer !== undefined || typeof interval !== 'number') {
            return;
        }
        this.syncTimer = setInterval(() => {
            void this.loadProfile(true).catch(() => undefined);
            void this.getUserProfiles(true).catch(() => undefined);
        }, interval);
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }
}
