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
import { ApiError } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import type { AdminApiClient } from './AdminApi';
import type { RegistrationService } from './registration';
import {
    calculateAge,
    displayHours,
    displayMinutes,
    formatLocaleDate,
    getDeviceDisplayName,
    sortByProperty
} from './utils';
import type { Logger } from '../logger';
import type {
    AccessContingent,
    UserData,
    UserProfileData,
    UsageByDay,
    DeviceData
} from '../types';

export const USER_ROLES = {
    CHILD: 'CHILD',
    PARENT: 'PARENT',
    OTHER: 'OTHER'
} as const;

const USERS_PATH = '/api/adminconsole/users';

export function emptyUser(): UserData {
    return {
        id: undefined,
        system: false,
        name: '',
        nameKey: 'PARENTAL_CONTROL_USER_NAME',
        userRole: USER_ROLES.CHILD,
        associatedProfileId: 1
    };
}

export class UserService {
    private userCache: Promise<{ data: UserData[] }> | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly notifications: NotificationStore,
        private readonly profiles: UserProfileService,
        private readonly logger: Logger
    ) {}

    getUserRoles(): typeof USER_ROLES {
        return USER_ROLES;
    }

    private stripDownUser(user: UserData): Record<string, unknown> {
        if (!user) {
            return {};
        }
        let javaDate: number[] | undefined;
        if (user.birthday) {
            const date = typeof user.birthday === 'number' ? new Date(user.birthday) : undefined;
            if (date && !isNaN(date.getTime())) {
                javaDate = [date.getFullYear(), date.getMonth() + 1, date.getDate()];
            }
        }
        return {
            id: user.id,
            name: user.name,
            nameKey: user.nameKey,
            associatedProfileId: user.associatedProfileId,
            containsPin: user.newPin !== undefined && user.newPin !== '',
            newPin: user.newPin,
            birthday: javaDate,
            userRole: user.userRole
        };
    }

    private normalizeUser(user: UserData | undefined): UserData | undefined {
        if (user === undefined) {
            return undefined;
        }
        if (Array.isArray(user.birthday)) {
            const b = user.birthday as unknown as number[];
            const date = new Date(b[0], b[1] - 1, b[2], 0, 0, 0, 0);
            user.birthday = date.getTime();
        }
        if (user.nameKey === 'SHARED.USER.NAME.STANDARD_USER') {
            user.type = '~';
        } else {
            const key = 'SHARED.USER.TYPE.' + user.userRole;
            user.type = this.i18n.has(key) ? this.i18n.t(key) : key;
        }
        user.assignedToDevices = [];
        return user;
    }

    saveNewUser(user: UserData): Promise<UserData> {
        return this.api.post<UserData>(USERS_PATH, this.stripDownUser(user)).then((response) => {
            this.invalidateCache();
            return this.normalizeUser(response.data) as UserData;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_NEW', error);
            throw error;
        });
    }

    getAll(reload: boolean = false): Promise<{ data: UserData[] }> {
        if (this.userCache && !reload) {
            return this.userCache;
        }
        const promise = this.api.get<UserData[]>(USERS_PATH).then((response) => {
            const users = response.data || [];
            users.forEach((user) => this.normalizeUser(user));
            return { data: users };
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.GET_ALL', error);
            this.userCache = undefined;
            throw error;
        });
        this.userCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.userCache = undefined;
    }

    updateUser(user: UserData): Promise<UserData | undefined> {
        return this.api.put<UserData>(USERS_PATH, this.stripDownUser(user)).then((response) => {
            this.invalidateCache();
            return this.normalizeUser(response.data);
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
            throw error;
        });
    }

    updateUserDashboardView(id: number | undefined): Promise<boolean> {
        return this.api.put(USERS_PATH + '/dashboard/update/' + id).then(() => {
            this.invalidateCache();
            return true;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
            throw false;
        });
    }

    updateDashboardViewOfAllDefaultSystemUsers(): Promise<boolean> {
        return this.api.put(USERS_PATH + '/dashboard/updateall').then(() => {
            this.invalidateCache();
            return true;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
            throw false;
        });
    }

    deleteUser(id: number | undefined): Promise<boolean> {
        return this.api.delete(USERS_PATH + '/' + id).then(() => {
            this.invalidateCache();
            return true;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.DELETE_USER', error);
            return false;
        });
    }

    deleteAllUsers(ids: Array<number | undefined>): Promise<boolean> {
        return this.api.post(USERS_PATH + '/all', ids).then(() => {
            this.invalidateCache();
            return true;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.DELETE_USER', error);
            return false;
        });
    }

    savePin(user: UserData): Promise<void> {
        return this.api.post(USERS_PATH + '/' + user.id + '/pin', this.stripDownUser(user)).then(() => undefined).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SET_PIN', error);
            throw error;
        });
    }

    resetPin(id: number | undefined): Promise<unknown> {
        return this.api.delete(USERS_PATH + '/' + id + '/pin').then((response) => {
            this.notifications.info('ADMINCONSOLE.USER_SERVICE.INFO.RESET_PIN');
            return response;
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.RESET_PIN', error);
            throw error;
        });
    }

    uniqueName(name: string, id?: number | string): Promise<unknown> {
        const url = USERS_PATH + '/unique?name=' + encodeURIComponent(name) +
            (id !== undefined && id !== null ? '&id=' + encodeURIComponent(String(id)) : '');
        return this.api.get(url).catch((error) => {
            if (error instanceof ApiError && error.status === 409) {
                throw error;
            }
            this.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.CHECK_NAME', error);
            throw error;
        });
    }

    processUserDeviceAssociations(userList: UserData[], deviceList: DeviceData[]): void {
        const userMap: Record<string, UserData> = {};
        let standardUserId: number | undefined;
        const unassignedDevices: DeviceData[] = [];

        userList.forEach((user) => {
            user.assignedToDevices = [];
            user.operatingDevices = [];
            user.isOnline = 0;
            if (user.id !== undefined) {
                userMap[String(user.id)] = user;
            }
            if (user.nameKey === 'SHARED.USER.NAME.STANDARD_USER') {
                standardUserId = user.id;
            }
        });

        deviceList.forEach((device) => {
            if (!device.isEblocker && !device.isGateway) {
                if (device.assignedUser === device.defaultSystemUser) {
                    unassignedDevices.push(device);
                }
                device.displayName = getDeviceDisplayName(device);
                const assigned = device.assignedUser !== undefined ? userMap[String(device.assignedUser)] : undefined;
                const operating = device.operatingUser !== undefined ? userMap[String(device.operatingUser)] : undefined;
                if (assigned) {
                    assigned.assignedToDevices!.push(device);
                    if (device.isOnline) {
                        assigned.isOnline = 1;
                    }
                }
                if (operating) {
                    operating.operatingDevices!.push(device);
                    if (device.isOnline && assigned) {
                        assigned.isOnline = 1;
                    }
                }
            }
        });

        if (standardUserId !== undefined && userMap[String(standardUserId)]) {
            const standardUser = userMap[String(standardUserId)];
            unassignedDevices.forEach((dev) => {
                if (dev.isOnline) {
                    standardUser.isOnline = 1;
                }
            });
            standardUser.assignedToDevices = unassignedDevices;
        }
    }

    async createUserWithProfile(userParam: UserData): Promise<UserData | undefined> {
        this.logger.debug('Get empty profile.');
        const emptyProfile = this.profiles.getEmptyProfile();
        let newProfile: UserProfileData;
        if (userParam.userRole === USER_ROLES.CHILD) {
            const age = typeof userParam.birthday === 'number' ? calculateAge(userParam.birthday) || 0 : 0;
            newProfile = this.profiles.getProfileWithParentalControlPresets(emptyProfile, age);
        } else {
            newProfile = emptyProfile;
        }
        let newUser: UserData = { ...userParam };
        const savedUser = await this.saveNewUser(newUser);
        this.logger.debug('Saved user with ID ' + savedUser.id);
        newProfile.name = 'PROFILE_FOR_USER_' + savedUser.id;
        newUser = { ...savedUser };
        const savedProfile = await this.profiles.saveNewProfile(newProfile);
        this.logger.debug('Saved profile with ID ' + savedProfile.id);
        newUser.associatedProfileId = savedProfile.id;
        this.profiles.invalidateCache();
        const updated = await this.updateUser(newUser);
        this.logger.debug('Updated user with ID ' + newUser.id + ' and associated profile ID ' + newUser.associatedProfileId);
        return updated;
    }

    getEmptyUser(): UserData {
        return emptyUser();
    }
}

const PROFILE_PATH = '/api/adminconsole/userprofiles';
const BONUS_TIME_PATH = '/api/adminconsole/userprofile/bonustime/';

export function normalizeMaxUsageTimeByDay(profile: UserProfileData): UsageByDay[] {
    const get = (day: string, maxUsage?: Record<string, number>): number => {
        return maxUsage && maxUsage[day] !== undefined ? maxUsage[day] : 60;
    };
    return [
        { day: 'MONDAY', label: 'PARENTAL_CONTROL_DAY_1', index: 0, minutes: get('MONDAY', profile.maxUsageTimeByDay) },
        { day: 'TUESDAY', label: 'PARENTAL_CONTROL_DAY_2', index: 1, minutes: get('TUESDAY', profile.maxUsageTimeByDay) },
        { day: 'WEDNESDAY', label: 'PARENTAL_CONTROL_DAY_3', index: 2, minutes: get('WEDNESDAY', profile.maxUsageTimeByDay) },
        { day: 'THURSDAY', label: 'PARENTAL_CONTROL_DAY_4', index: 3, minutes: get('THURSDAY', profile.maxUsageTimeByDay) },
        { day: 'FRIDAY', label: 'PARENTAL_CONTROL_DAY_5', index: 4, minutes: get('FRIDAY', profile.maxUsageTimeByDay) },
        { day: 'SATURDAY', label: 'PARENTAL_CONTROL_DAY_6', index: 5, minutes: get('SATURDAY', profile.maxUsageTimeByDay) },
        { day: 'SUNDAY', label: 'PARENTAL_CONTROL_DAY_7', index: 6, minutes: get('SUNDAY', profile.maxUsageTimeByDay) }
    ];
}

export class UserProfileService {
    private profileCache: Promise<{ data: UserProfileData[] }> | undefined;
    private allProfiles: UserProfileData[] = [];

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly registration: RegistrationService,
        private readonly logger: Logger
    ) {}

    private stripMaxUsageTimeByDay(profile: UserProfileData): Record<string, number> {
        const normalized = profile.normalizedMaxUsageTimeByDay || [];
        return {
            MONDAY: normalized[0] ? normalized[0].minutes : 60,
            TUESDAY: normalized[1] ? normalized[1].minutes : 60,
            WEDNESDAY: normalized[2] ? normalized[2].minutes : 60,
            THURSDAY: normalized[3] ? normalized[3].minutes : 60,
            FRIDAY: normalized[4] ? normalized[4].minutes : 60,
            SATURDAY: normalized[5] ? normalized[5].minutes : 60,
            SUNDAY: normalized[6] ? normalized[6].minutes : 60
        };
    }

    private stripDownProfile(profile: UserProfileData): Record<string, unknown> {
        if (!profile) {
            return {};
        }
        return {
            id: profile.id,
            name: profile.name,
            description: profile.description,
            controlmodeUrls: profile.controlmodeUrls,
            controlmodeTime: profile.controlmodeTime,
            controlmodeMaxUsage: profile.controlmodeMaxUsage,
            forSingleUser: profile.forSingleUser,
            internetAccessRestrictionMode: profile.internetAccessRestrictionMode,
            accessibleSitesPackages: profile.accessibleSitesPackages,
            inaccessibleSitesPackages: profile.inaccessibleSitesPackages,
            internetAccessContingents: profile.internetAccessContingents,
            maxUsageTimeByDay: this.stripMaxUsageTimeByDay(profile),
            parentalControlSettingValidated: profile.parentalControlSettingValidated
        };
    }

    normalizeProfile(profile: UserProfileData | undefined): UserProfileData | undefined {
        if (profile === undefined) {
            return undefined;
        }
        if (profile.nameKey !== undefined) {
            const key = 'ADMINCONSOLE.PARENTAL_CONTROL.DEFAULT_PROFILE.' + profile.nameKey;
            profile.name = this.i18n.has(key) ? this.i18n.t(key) : key;
        }
        if (profile.descriptionKey !== undefined) {
            const key = 'ADMINCONSOLE.PARENTAL_CONTROL.DEFAULT_PROFILE.' + profile.descriptionKey;
            profile.description = this.i18n.has(key) ? this.i18n.t(key) : key;
        }
        if (Array.isArray(profile.internetAccessContingents)) {
            profile.internetAccessContingents.forEach((contingent, index) => {
                contingent.id = index;
            });
        }
        profile.assignedToUsers = [];
        profile.normalizedMaxUsageTimeByDay = normalizeMaxUsageTimeByDay(profile);
        return profile;
    }

    saveNewProfile(profile: UserProfileData): Promise<UserProfileData> {
        return this.api.post<UserProfileData>(PROFILE_PATH, this.stripDownProfile(profile)).then((response) => {
            return this.normalizeProfile(response.data) as UserProfileData;
        }).catch((error) => {
            throw error;
        });
    }

    saveProfile(profile: UserProfileData): Promise<UserProfileData> {
        const tmp: UserProfileData = { ...profile };
        delete tmp.tmpUsageToday;
        delete tmp.tmpActivatedFilterList;
        return this.api.put<UserProfileData>(PROFILE_PATH, this.stripDownProfile(tmp)).then((response) => {
            this.invalidateCache();
            return this.normalizeProfile(response.data) as UserProfileData;
        }).catch((error) => {
            throw error;
        });
    }

    getAll(reload: boolean = false): Promise<{ data: UserProfileData[] }> {
        if (this.profileCache && !reload) {
            return this.profileCache;
        }
        const promise = this.api.get<UserProfileData[]>(PROFILE_PATH).then((response) => {
            this.allProfiles = (response.data || []).map((profile) => this.normalizeProfile(profile) as UserProfileData);
            return { data: this.allProfiles };
        }).catch((error) => {
            this.profileCache = undefined;
            throw error;
        });
        this.profileCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.profileCache = undefined;
    }

    addBonusTimeForToday(profileId: number | undefined, minutes: number): Promise<unknown> {
        return this.api.post(BONUS_TIME_PATH + profileId, minutes).catch((error) => {
            this.logger.error('Unable to add bonus time for profile ' + profileId);
            throw error;
        });
    }

    getBonusTimeForToday(profile: UserProfileData | undefined): { dateTime?: number[]; bonusMinutes?: number } | null {
        if (profile && profile.bonusTimeUsage && Array.isArray(profile.bonusTimeUsage.dateTime) &&
            profile.bonusTimeUsage.dateTime.length >= 3) {
            const dt = profile.bonusTimeUsage.dateTime;
            const today = new Date(Date.now());
            if (today.getFullYear() === dt[0] && (today.getMonth() + 1) === dt[1] && today.getDate() === dt[2]) {
                return profile.bonusTimeUsage;
            }
        }
        return null;
    }

    resetBonusTimeForToday(profileId: number | undefined): Promise<unknown> {
        return this.api.delete(BONUS_TIME_PATH + profileId).catch((error) => {
            this.logger.error('Unable to remove bonus time for profile ' + profileId);
            throw error;
        });
    }

    getProfileWithParentalControlPresets(templateProfile: UserProfileData, age: number): UserProfileData {
        const builtinProfiles = this.allProfiles.filter((profile) => profile.builtin);
        let nameKey = 'PARENTAL_CONTROL_DEFAULT_PROFILE_NAME';
        if (age < 6) {
            nameKey = 'PARENTAL_CONTROL_FRAG_FINN_PROFILE_NAME';
        } else if (age < 12) {
            nameKey = 'PARENTAL_CONTROL_FULL_2_PROFILE_NAME';
        } else if (age < 15) {
            nameKey = 'PARENTAL_CONTROL_MED_2_PROFILE_NAME';
        } else if (age < 18) {
            nameKey = 'PARENTAL_CONTROL_MED_PROFILE_NAME';
        }
        const preset = builtinProfiles.find((profile) => profile.nameKey === nameKey);
        if (!preset) {
            return { ...templateProfile };
        }
        const result: UserProfileData = JSON.parse(JSON.stringify(preset));
        result.id = templateProfile.id;
        result.name = templateProfile.name;
        result.description = templateProfile.description;
        result.nameKey = templateProfile.nameKey;
        result.descriptionKey = templateProfile.descriptionKey;
        result.hidden = templateProfile.hidden;
        result.standard = templateProfile.standard;
        result.builtin = templateProfile.builtin;
        result.parentalControlSettingValidated = false;
        return result;
    }

    normalizeMaxUsageTimeByDay(profile: UserProfileData): UsageByDay[] {
        return normalizeMaxUsageTimeByDay(profile);
    }

    getEmptyProfile(): UserProfileData {
        return {
            id: undefined,
            builtin: false,
            name: '',
            description: '',
            controlmodeUrls: false,
            controlmodeTime: false,
            internetAccessRestrictionMode: 1,
            accessibleSitesPackages: [],
            inaccessibleSitesPackages: [],
            internetAccessContingents: [],
            appliedToUsers: [],
            normalizedMaxUsageTimeByDay: normalizeMaxUsageTimeByDay({})
        };
    }

    deleteProfile(id: number | undefined): Promise<unknown> {
        return this.api.delete(PROFILE_PATH + '/' + id).catch((error) => {
            throw error;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    deleteAllProfiles(ids: Array<number | undefined>): Promise<unknown> {
        return this.api.post(PROFILE_PATH + '/all', ids).catch((error) => {
            throw error;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    isLicensed(): boolean {
        return this.registration.hasProductKey('FAM');
    }
}

const FILTER_LIST_PATH = '/api/adminconsole/filterlists';

export class FilterService {
    private filterCache: Promise<{ data: Array<Record<string, any>> }> | undefined;

    constructor(
        private readonly api: AdminApiClient,
        private readonly i18n: I18n,
        private readonly notifications: NotificationStore,
        private readonly logger: Logger
    ) {}

    normalizeFilterList(filterlist: Record<string, any>): Record<string, any> {
        const lang = this.i18n.locale.value;
        if (filterlist.builtin === false) {
            filterlist.localizedName = filterlist.customerCreatedName !== undefined ? filterlist.customerCreatedName : '';
            filterlist.localizedDescription = filterlist.customerCreatedDescription !== undefined
                ? filterlist.customerCreatedDescription
                : '';
        } else {
            if (filterlist.name !== undefined) {
                const name = filterlist.name;
                filterlist.localizedName = typeof name === 'object' && name
                    ? this.i18n.t(name[lang] || name.en || '')
                    : this.i18n.t(String(name));
            } else {
                filterlist.localizedName = filterlist.customerCreatedName;
            }
            if (filterlist.description !== undefined) {
                const desc = filterlist.description;
                filterlist.localizedDescription = typeof desc === 'object' && desc
                    ? this.i18n.t(desc[lang] || desc.en || '')
                    : this.i18n.t(String(desc));
            } else {
                filterlist.localizedDescription = filterlist.customerCreatedDescription;
            }
        }
        if (filterlist.lastUpdate !== undefined && filterlist.lastUpdate !== null) {
            filterlist.displayLastUpdate = formatLocaleDate(filterlist.lastUpdate,
                'ADMINCONSOLE.SERVICE.FILTER_SERVICE.DATE_FORMAT', this.i18n);
        }
        return filterlist;
    }

    getFilterMetaData(): Promise<unknown> {
        return this.api.get(FILTER_LIST_PATH + '/meta').catch((error) => {
            return error;
        });
    }

    getAllFilterLists(reload: boolean = false): Promise<{ data: Array<Record<string, any>> }> {
        if (this.filterCache && !reload) {
            return this.filterCache;
        }
        const promise = this.api.get<Array<Record<string, any>>>(FILTER_LIST_PATH).then((response) => {
            const filterlists = response.data || [];
            filterlists.forEach((list) => this.normalizeFilterList(list));
            return { data: filterlists };
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.FILTER_SERVICE.ERROR_SERVICE_PARENTAL_CONTROL_GET_FILTERLISTS', error);
            this.filterCache = undefined;
            throw error;
        });
        this.filterCache = promise;
        return promise;
    }

    invalidateCache(): void {
        this.filterCache = undefined;
    }

    async parseAndSaveFilterList(filterlist: Record<string, any>, filterType: string): Promise<any> {
        filterlist.domains = [];
        if (filterlist.filteredDomains !== undefined) {
            const lines = String(filterlist.filteredDomains).split('\n');
            lines.forEach((line) => {
                const domain = line.trim();
                if (domain.length > 0) {
                    filterlist.domains.push(domain);
                }
            });
        }
        filterlist.customerCreatedName = filterlist.localizedName;
        filterlist.customerCreatedDescription = filterlist.localizedDescription;
        return this.saveFilterList(filterlist, filterType);
    }

    saveFilterList(filterlist: Record<string, any>, filterType: string): Promise<any> {
        const request = filterlist.id !== undefined
            ? this.api.put(FILTER_LIST_PATH + '/' + filterlist.id + '/update?filterType=' + encodeURIComponent(filterType), filterlist)
            : this.api.post(FILTER_LIST_PATH + '?filterType=' + encodeURIComponent(filterType), filterlist);
        return request.then((response) => response.data).catch((error) => {
            const key = filterlist.id !== undefined
                ? 'ADMINCONSOLE.SERVICE.FILTER_SERVICE.ERROR_SERVICE_FILTERLIST_UPDATE'
                : 'ADMINCONSOLE.SERVICE.FILTER_SERVICE.ERROR_SERVICE_FILTERLIST_CREATE';
            this.notifications.error(key, error);
            throw error;
        }).finally(() => {
            this.invalidateCache();
        });
    }

    deleteFilterList(id: number): Promise<boolean> {
        return this.api.delete(FILTER_LIST_PATH + '/' + id).then(() => true).catch(() => false).finally(() => {
            this.invalidateCache();
        });
    }

    getDomainList(id: number): Promise<string | undefined> {
        return this.api.get<string[] | string>(FILTER_LIST_PATH + '/' + id + '/domains').then((response) => {
            if (response.data === '') {
                return '';
            }
            return Array.isArray(response.data) ? response.data.join('\n') : String(response.data || '');
        }).catch((error) => {
            this.notifications.error('ADMINCONSOLE.SERVICE.FILTER_SERVICE.ERROR_SERVICE_FILTERLIST_DOMAINS_GET', error);
            return undefined;
        });
    }

    async uniqueName(name: string, id: number | undefined, filterType: string): Promise<void> {
        const url = FILTER_LIST_PATH + '/unique?name=' + encodeURIComponent(name) +
            (id !== undefined ? '&id=' + id : '') + '&filterType=' + encodeURIComponent(filterType);
        try {
            await this.api.get(url);
        } catch (error) {
            if (error instanceof ApiError && error.status === 409) {
                throw error;
            }
            // other errors resolve like legacy
        }
    }
}

export function getContingentDayKey(contingent: AccessContingent): string {
    return 'SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.PARENTAL_CONTROL_DAY_' + contingent.onDay;
}

export function sortContingents(list: AccessContingent[]): AccessContingent[] {
    return list.slice().sort((a, b) => a.onDay - b.onDay || a.fromMinutes - b.fromMinutes || a.tillMinutes - b.tillMinutes);
}

export {
    calculateAge,
    displayHours,
    displayMinutes,
    getDeviceDisplayName,
    sortByProperty
};
