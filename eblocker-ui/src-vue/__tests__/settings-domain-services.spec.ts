/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { AdminApiClient } from '../settings/services/AdminApi';
import { CloakingService, DeviceService, PauseService } from '../settings/services/devices';
import {
    FilterService,
    normalizeMaxUsageTimeByDay,
    sortContingents,
    USER_ROLES,
    UserProfileService,
    UserService
} from '../settings/services/parentalControl';
import {
    AnalysisToolService,
    BlockerService,
    CaptivePortalService,
    CompressionService,
    DnsStatisticsService,
    DoNotTrackService,
    getCurrentConfiguration,
    getRecommendedConfiguration,
    ManualRecordingService,
    ReferrerService,
    WebRtcService
} from '../settings/services/filters';
import {
    SslService,
    SslSuggestionsService,
    TrustedAppsService,
    TrustedDomainsService
} from '../settings/services/ssl';
import { DnsService, NetworkService } from '../settings/services/network';
import {
    DoctorService,
    TorService,
    UpnpService,
    VpnHomeService,
    VpnService
} from '../settings/services/anonymization';
import { PasswordService } from '../settings/services/PasswordService';
import { FileDownloadService } from '../settings/services/FileDownloadService';
import { RegistrationService } from '../settings/services/registration';
import {
    calculateAge,
    contains,
    displayHours,
    displayMinutes,
    formatDuration,
    formatLocaleDate,
    formatRelativeTimestamp,
    getContingentDayTranslationKey,
    getContingentDisplayTime,
    getDeviceDisplayName,
    getItemBy,
    ipv4ToNumber,
    isIpv4Address,
    isIpv6Address,
    passwordQuality,
    removeByProperty,
    sortByProperty,
    sortIpAddresses,
    sortingKeyIpAddress
} from '../settings/services/utils';
import { createMockFetch, type MockFetch } from './helpers';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

function makeI18n() {
    return createI18n(settingsMessages, 'en');
}

function makeApi(mock: MockFetch, token: string = 'jwt'): AdminApiClient {
    return new AdminApiClient(() => token, mock.fetchFn);
}

function makeBlobResponse(blob: Blob, headers: Record<string, string> = {}): Response {
    return {
        ok: true,
        status: 200,
        statusText: 'OK',
        headers: new Headers(headers),
        blob: async () => blob,
        text: async () => ''
    } as unknown as Response;
}

describe('Settings domain services', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
    });

    describe('DeviceService, CloakingService and PauseService', () => {
        it('normalizes and caches devices, formats display values and invalidates on changes', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/devices': {
                    body: [
                        { id: 1, name: 'Laptop', ipAddresses: ['192.168.3.20', '10.0.0.2'], lastSeen: 60 },
                        { id: 2, ipAddresses: [], vendor: 'Acme', hardwareAddress: 'aa:bb' }
                    ]
                },
                'PUT /api/adminconsole/devices/1': (request) => ({ body: request.body }),
                'GET /api/adminconsole/devices/1': { body: { id: 1, name: 'Single' } },
                'DELETE /api/adminconsole/devices/2': { body: {} },
                'PUT /api/adminconsole/devices/reset/1': { body: { id: 1, enabled: true } },
                'DELETE /api/adminconsole/devices/all/ALL': { body: {} },
                'GET /api/adminconsole/devices/scanningInterval': { body: 120 },
                'POST /api/adminconsole/devices/scanningInterval': { body: {} },
                'GET /api/adminconsole/devices/scan': { body: true },
                'POST /api/adminconsole/devices/scan': { body: {} },
                'GET /api/adminconsole/devices/autoEnableNewDevices': { body: true },
                'POST /api/adminconsole/devices/autoEnableNewDevices': { body: {} },
                'POST /api/adminconsole/devices/autoEnableNewDevicesAfterActivation': { body: {} }
            });
            const logger = makeLogger();
            const api = makeApi(mock);
            const service = new DeviceService(api, makeI18n(), logger);
            const response = await service.getAll();
            expect(response.data[0].displayIpAddresses).toBe('192.168.3.20, 10.0.0.2');
            expect(response.data[0].displayName).toBe('Laptop (192.168.3.20, 10.0.0.2)');
            expect(response.data[1].displayName).toBe('');
            await service.getAll();
            expect(mock.count('GET', '/api/adminconsole/devices')).toBe(1);
            await service.getAll(true);
            expect(mock.count('GET', '/api/adminconsole/devices')).toBe(2);

            const device: any = { id: 1, name: 'Laptop', ipAddresses: ['10.0.0.10', '192.168.3.2', 'fe80::1'], lastSeen: 0 };
            service.setDisplayValues(device);
            expect(device.displayIpAddress).toBe('10.0.0.10');
            expect(device.displayIpAddresses).toBe('10.0.0.10,\n192.168.3.2,\nfe80::1');
            expect(device.displayName).toBe('Laptop');
            expect(device.lastSeenString).toBe('-');
            expect(device.displayMacAddress).toBe('-');
            expect(device.displayVendor).toBe('-');
            const unnamed: any = { id: 2, name: undefined, vendor: 'Acme', hardwareAddress: 'aa:bb', lastSeen: Math.floor(Date.now() / 1000), ipAddresses: [] };
            service.setDisplayValues(unnamed);
            expect(unnamed.displayName).toBe('Acme');
            expect(unnamed.displayMacAddress).toBe('AA:BB');
            expect(unnamed.displayVendor).toBe('Acme');
            expect(unnamed.lastSeenString).toBe('a few seconds ago');
            const onlyIp: any = { id: 3, ipAddresses: ['10.0.0.5'] };
            service.setDisplayValues(onlyIp);
            expect(onlyIp.displayName).toBe('10.0.0.5');

            await service.update(1, { id: 1, name: 'Updated' } as any);
            expect(mock.find('PUT', '/api/adminconsole/devices/1')[0].body).toEqual({ id: 1, name: 'Updated' });
            expect((await service.getById(1)).data).toEqual({ id: 1, name: 'Single' });
            await service.deleteDevice(2);
            await expect(service.deleteDevice(404)).rejects.toBeInstanceOf(ApiError);
            await service.resetDevice({ id: 1 } as any);
            await service.deleteSeveralDevices('ALL');
            expect((await service.getScanningInterval()).data).toBe(120);
            await service.setScanningInterval(60);
            expect(mock.find('POST', '/api/adminconsole/devices/scanningInterval')[0].body).toBe(60);
            expect((await service.isScanningAvailable()).data).toBe(true);
            expect((await service.isAutoEnableNewDevices()).data).toBe(true);
            await service.setAutoEnableNewDevices(false);
            await service.setAutoEnableNewDevicesAfterActivation(true);
            await service.scan();
            expect(service.sortByProperty([{ id: 2 }, { id: 1 }], 'id').map((item) => item.id)).toEqual([1, 2]);
        });

        it('reassigns users to default devices and finds devices by user', async () => {
            const updates: Array<Record<string, unknown>> = [];
            const mock = createMockFetch({
                'PUT /api/adminconsole/devices/1': (request) => {
                    updates.push(request.body as Record<string, unknown>);
                    return { body: request.body };
                },
                'PUT /api/adminconsole/devices/2': (request) => {
                    updates.push(request.body as Record<string, unknown>);
                    return { body: request.body };
                }
            });
            const service = new DeviceService(makeApi(mock), makeI18n(), makeLogger());
            const devices: any[] = [
                { id: 1, assignedUser: 5, operatingUser: 5, defaultSystemUser: 2 },
                { id: 2, assignedUser: 2, operatingUser: 5, defaultSystemUser: 2 }
            ];
            expect(service.getDevicesAssignedOrOperatedByUser([{ id: 5 }], devices).map((d) => d.id)).toEqual([1, 2]);
            await service.reassignDefaultUserToDevices([{ id: 5 }], devices);
            expect(updates[0]).toMatchObject({ assignedUser: 2, operatingUser: 2 });
            expect(updates[1]).toMatchObject({ assignedUser: 2, operatingUser: 2 });
            await service.reassignDefaultUserToDevices([{ id: 99 }], [{ id: 1, defaultSystemUser: 2 }] as any);
            expect(updates).toHaveLength(3);
        });

        it('calls cloaking endpoints and caches pause status per device', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=2': { body: { agentName: 'Chrome' } },
                'PUT /api/adminconsole/useragent/cloaked': (request) => ({ body: request.body }),
                'GET /api/adminconsole/useragent/list': { body: ['Off', 'Chrome'] },
                'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 5, pausingAllowed: true } },
                'GET /api/adminconsole/device/pause?deviceId=2': { body: { pausing: 0, pausingAllowed: false } },
                'PUT /api/adminconsole/device/pause?deviceId=1': (request) => ({ body: request.body })
            });
            const logger = makeLogger();
            const api = makeApi(mock);
            const cloaking = new CloakingService(api, logger);
            expect((await cloaking.getCloakedUserAgentByDeviceId(1, 2)).data).toEqual({ agentName: 'Chrome' });
            await cloaking.setCloakedUserAgentByDeviceId({ deviceId: 1, userId: 2, userAgentName: 'Chrome' });
            expect(mock.find('PUT', '/api/adminconsole/useragent/cloaked')[0].body).toEqual({
                deviceId: 1, userId: 2, userAgentName: 'Chrome'
            });
            expect((await cloaking.getUserAgents()).data).toEqual(['Off', 'Chrome']);

            const pause = new PauseService(api, logger);
            expect(await pause.getPause(false, 1)).toEqual({ pausing: 5, pausingAllowed: true });
            expect(await pause.getPause(false, 1)).toEqual({ pausing: 5, pausingAllowed: true });
            expect(mock.count('GET', '/api/adminconsole/device/pause?deviceId=1')).toBe(1);
            expect(await pause.getPause(false, 2)).toEqual({ pausing: 0, pausingAllowed: false });
            await pause.getPause(true, 1);
            expect(mock.count('GET', '/api/adminconsole/device/pause?deviceId=1')).toBe(2);
            expect(await pause.setPause(10, 1)).toEqual({ pausing: 10 });
        });

        it('logs pause errors, removes failed cache entries and propagates backend data', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/device/pause?deviceId=1': { status: 403, body: 'forbidden' },
                'PUT /api/adminconsole/device/pause?deviceId=1': { status: 400, body: { reason: 'bad' } }
            });
            const logger = makeLogger();
            const pause = new PauseService(makeApi(mock), logger);
            await expect(pause.getPause(false, 1)).rejects.toBe('forbidden');
            await expect(pause.getPause(false, 1)).rejects.toBe('forbidden');
            expect(mock.count('GET', '/api/adminconsole/device/pause?deviceId=1')).toBe(2);
            await expect(pause.setPause(5, 1)).rejects.toEqual({ reason: 'bad' });
            expect(logger.error).toHaveBeenCalled();
        });
    });

    describe('UserService, UserProfileService and FilterService', () => {
        function makeProfilesStub() {
            return {
                getEmptyProfile: vi.fn(() => ({ id: undefined, name: '', description: '', normalizedMaxUsageTimeByDay: [] })),
                getProfileWithParentalControlPresets: vi.fn((profile, age) => ({ ...profile, presetAge: age })),
                saveNewProfile: vi.fn(async (profile) => ({ ...profile, id: 88 })),
                invalidateCache: vi.fn()
            };
        }

        it('loads, normalizes and caches users, saves and deletes users and manages PINs', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/users': {
                    body: [
                        { id: 1, name: 'Child', userRole: 'CHILD', birthday: [2015, 6, 15], nameKey: 'PARENTAL_CONTROL_USER_NAME' },
                        { id: 2, name: 'Standard', userRole: 'OTHER', nameKey: 'SHARED.USER.NAME.STANDARD_USER' }
                    ]
                },
                'POST /api/adminconsole/users': (request) => ({
                    body: { id: 3, ...(request.body as object), birthday: [2016, 1, 2] }
                }),
                'PUT /api/adminconsole/users': (request) => ({ body: request.body }),
                'PUT /api/adminconsole/users/dashboard/update/3': { body: {} },
                'PUT /api/adminconsole/users/dashboard/updateall': { body: {} },
                'DELETE /api/adminconsole/users/3': { body: {} },
                'POST /api/adminconsole/users/all': { body: {} },
                'POST /api/adminconsole/users/3/pin': { body: {} },
                'DELETE /api/adminconsole/users/3/pin': { body: {} },
                'GET /api/adminconsole/users/unique?name=Child': { status: 409, body: 'exists' },
                'GET /api/adminconsole/users/unique?name=Other&id=3': { body: {} }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = makeApi(mock);
            const profiles = makeProfilesStub() as unknown as UserProfileService;
            const service = new UserService(api, makeI18n(), notifications, profiles, logger);
            expect(service.getUserRoles()).toBe(USER_ROLES);
            const users = await service.getAll();
            expect(users.data[0].birthday).toBe(new Date(2015, 5, 15).getTime());
            expect(users.data[0].type).toBe('a');
            expect(users.data[0].assignedToDevices).toEqual([]);
            expect(users.data[1].type).toBe('~');
            await service.getAll();
            expect(mock.count('GET', '/api/adminconsole/users')).toBe(1);

            const saved = await service.saveNewUser({
                id: undefined,
                name: 'New',
                userRole: 'CHILD',
                birthday: new Date(2016, 0, 2).getTime(),
                newPin: '1234',
                associatedProfileId: 4
            });
            expect(mock.find('POST', '/api/adminconsole/users')[0].body).toMatchObject({
                name: 'New',
                containsPin: true,
                newPin: '1234',
                birthday: [2016, 1, 2],
                associatedProfileId: 4
            });
            expect(saved.id).toBe(3);
            expect(saved.birthday).toBe(new Date(2016, 0, 2).getTime());
            const updated = await service.updateUser({ id: 3, name: 'Updated', userRole: 'PARENT' });
            expect(updated?.name).toBe('Updated');
            expect(mock.find('PUT', '/api/adminconsole/users')[0].body).toEqual({
                id: 3,
                name: 'Updated',
                nameKey: undefined,
                associatedProfileId: undefined,
                containsPin: false,
                newPin: undefined,
                birthday: undefined,
                userRole: 'PARENT'
            });
            expect(await service.updateUserDashboardView(3)).toBe(true);
            expect(await service.updateDashboardViewOfAllDefaultSystemUsers()).toBe(true);
            expect(await service.deleteUser(3)).toBe(true);
            expect(await service.deleteAllUsers([1, 2])).toBe(true);
            await service.savePin({ id: 3, name: 'x', userRole: 'CHILD', newPin: '9999' });
            expect(mock.find('POST', '/api/adminconsole/users/3/pin')[0].body).toMatchObject({ newPin: '9999', containsPin: true });
            await service.resetPin(3);
            expect(notifications.items.length).toBe(1);

            await expect(service.uniqueName('Child')).rejects.toBeInstanceOf(ApiError);
            await expect(service.uniqueName('Other', 3)).resolves.toMatchObject({ data: {} });
            await service.uniqueName('ignored', 3).catch(() => undefined);
            mock.route('GET', '/api/adminconsole/users/unique?name=Fail', { status: 500, body: 'failed' });
            await service.uniqueName('Fail').catch(() => undefined);
            expect(notifications.items.length).toBe(3);
        });

        it('associates users with devices and creates users with preset profiles', async () => {
            const mock = createMockFetch({
                'POST /api/adminconsole/users': { body: { id: 10, name: 'Kid', userRole: 'CHILD', associatedProfileId: undefined } },
                'POST /api/adminconsole/userprofiles': (request) => ({ body: { id: 20, ...(request.body as object) } }),
                'PUT /api/adminconsole/users': (request) => ({ body: request.body })
            });
            const api = makeApi(mock);
            const notifications = new NotificationStore();
            const profileService = new UserProfileService(api, makeI18n(), { hasProductKey: () => true } as unknown as RegistrationService, makeLogger());
            const service = new UserService(api, makeI18n(), notifications, profileService, makeLogger());
            const users: any[] = [
                { id: 1, nameKey: 'PARENTAL_CONTROL_USER_NAME', assignedToDevices: [], operatingDevices: [] },
                { id: 2, nameKey: 'SHARED.USER.NAME.STANDARD_USER', assignedToDevices: [], operatingDevices: [] }
            ];
            const devices: any[] = [
                { id: 1, assignedUser: 1, operatingUser: 1, isOnline: true, ipAddresses: ['10.0.0.5'] },
                { id: 2, assignedUser: 2, defaultSystemUser: 2, isOnline: true, ipAddresses: ['10.0.0.6'] },
                { id: 3, assignedUser: 1, operatingUser: 2, isOnline: false, ipAddresses: ['10.0.0.7'] },
                { id: 4, isEblocker: true, assignedUser: 1, operatingUser: 1 }
            ];
            service.processUserDeviceAssociations(users, devices);
            expect(users[0].assignedToDevices?.map((d: any) => d.id)).toEqual([1, 3]);
            expect(users[0].operatingDevices?.map((d: any) => d.id)).toEqual([1]);
            expect(users[0].isOnline).toBe(1);
            expect(users[1].assignedToDevices?.map((d: any) => d.id)).toEqual([2]);
            expect(users[1].isOnline).toBe(1);
            expect(service.getEmptyUser()).toMatchObject({ system: false, name: '', userRole: 'CHILD', associatedProfileId: 1 });

            const presetSpy = vi.spyOn(profileService, 'getProfileWithParentalControlPresets');
            const created = await service.createUserWithProfile({
                id: undefined,
                name: 'Kid',
                userRole: 'CHILD',
                birthday: new Date(2015, 0, 1).getTime()
            });
            expect(presetSpy).toHaveBeenCalled();
            expect(created?.associatedProfileId).toBe(20);
        });

        it('handles user service errors with notifications and return values', async () => {
            const mock = createMockFetch({}, { status: 500, body: 'failed' });
            const notifications = new NotificationStore();
            const api = makeApi(mock);
            const service = new UserService(api, makeI18n(), notifications, makeProfilesStub() as unknown as UserProfileService, makeLogger());
            await expect(service.getAll()).rejects.toBeInstanceOf(ApiError);
            await expect(service.saveNewUser({})).rejects.toBeInstanceOf(ApiError);
            await expect(service.updateUser({})).rejects.toBeInstanceOf(ApiError);
            await expect(service.updateUserDashboardView(1)).rejects.toBe(false);
            await expect(service.updateDashboardViewOfAllDefaultSystemUsers()).rejects.toBe(false);
            expect(await service.deleteUser(1)).toBe(false);
            expect(await service.deleteAllUsers([1])).toBe(false);
            expect(notifications.items.length).toBeGreaterThanOrEqual(7);
        });

        it('normalizes profiles, caches them, saves stripped profiles and handles bonus time and presets', async () => {
            let currentDate = new Date(2026, 11, 18, 12, 0, 0);
            vi.useFakeTimers();
            vi.setSystemTime(currentDate);
            const mock = createMockFetch({
                'GET /api/adminconsole/userprofiles': {
                    body: [
                        {
                            id: 1,
                            nameKey: 'PARENTAL_CONTROL_DEFAULT_PROFILE_NAME',
                            descriptionKey: 'PARENTAL_CONTROL_DEFAULT_PROFILE_DESCRIPTION',
                            builtin: true,
                            internetAccessContingents: [
                                { onDay: 2, fromMinutes: 60, tillMinutes: 120 },
                                { onDay: 1, fromMinutes: 0, tillMinutes: 60 }
                            ],
                            maxUsageTimeByDay: { MONDAY: 30, TUESDAY: 45 },
                            bonusTimeUsage: { dateTime: [2026, 12, 18], bonusMinutes: 15 }
                        }
                    ]
                },
                'POST /api/adminconsole/userprofiles': (request) => ({ body: { id: 2, ...(request.body as object) } }),
                'PUT /api/adminconsole/userprofiles': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/userprofiles/2': { body: {} },
                'POST /api/adminconsole/userprofiles/all': { body: {} },
                'POST /api/adminconsole/userprofile/bonustime/2': { body: {} },
                'DELETE /api/adminconsole/userprofile/bonustime/2': { body: {} }
            });
            const registration = { hasProductKey: (key: string) => key === 'FAM' } as unknown as RegistrationService;
            const logger = makeLogger();
            const api = makeApi(mock);
            const service = new UserProfileService(api, makeI18n(), registration, logger);
            const all = await service.getAll();
            const profile = all.data[0];
            expect(profile.name).toContain('Standard Profile');
            expect(profile.description).toContain('automatically assigned');
            expect(profile.internetAccessContingents?.map((c) => c.id)).toEqual([0, 1]);
            expect(profile.normalizedMaxUsageTimeByDay?.map((day) => day.minutes)).toEqual([30, 45, 60, 60, 60, 60, 60]);
            await service.getAll();
            expect(mock.count('GET', '/api/adminconsole/userprofiles')).toBe(1);
            expect(service.isLicensed()).toBe(true);

            const saved = await service.saveProfile({
                ...profile,
                id: 2,
                tmpUsageToday: 4,
                tmpActivatedFilterList: {}
            });
            expect(saved.normalizedMaxUsageTimeByDay).toHaveLength(7);
            const sent = mock.find('PUT', '/api/adminconsole/userprofiles')[0].body as Record<string, any>;
            expect(sent.maxUsageTimeByDay).toEqual({
                MONDAY: 30, TUESDAY: 45, WEDNESDAY: 60, THURSDAY: 60, FRIDAY: 60, SATURDAY: 60, SUNDAY: 60
            });
            const created = await service.saveNewProfile({ ...service.getEmptyProfile(), name: 'New' });
            expect(created.id).toBe(2);
            await service.addBonusTimeForToday(2, 15);
            expect(mock.find('POST', '/api/adminconsole/userprofile/bonustime/2')[0].body).toBe(15);
            expect(service.getBonusTimeForToday(profile)).toEqual({ dateTime: [2026, 12, 18], bonusMinutes: 15 });
            expect(service.getBonusTimeForToday({ ...profile, bonusTimeUsage: { dateTime: [2026, 12, 17] } })).toBeNull();
            expect(service.getBonusTimeForToday(undefined)).toBeNull();
            await service.resetBonusTimeForToday(2);
            await service.deleteProfile(2);
            await service.deleteAllProfiles([2]);
            service.invalidateCache();
            expect(service.getEmptyProfile()).toMatchObject({
                controlmodeUrls: false,
                internetAccessRestrictionMode: 1,
                accessibleSitesPackages: [],
                inaccessibleSitesPackages: []
            });

            const preset = service.getProfileWithParentalControlPresets(service.getEmptyProfile(), 20);
            expect(preset.parentalControlSettingValidated).toBe(false);
            expect(preset.normalizedMaxUsageTimeByDay).toBeDefined();
            expect(service.getProfileWithParentalControlPresets({ ...service.getEmptyProfile(), id: 5 }, 20).id).toBe(5);
        });

        it('normalizes filter lists, caches, saves/updates, reads domains, deletes and validates unique names', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/filterlists': {
                    body: [
                        {
                            id: 1,
                            builtin: true,
                            name: { en: 'ADMINCONSOLE.FILTER_NAME', de: 'FILTER_DE' },
                            description: { en: 'Description EN' },
                            lastUpdate: '2026-12-18T10:00:00Z'
                        },
                        { id: 2, builtin: false, customerCreatedName: 'Custom', customerCreatedDescription: 'Own' }
                    ]
                },
                'POST /api/adminconsole/filterlists?filterType=DOMAIN': (request) => ({ body: { id: 5, ...(request.body as object) } }),
                'PUT /api/adminconsole/filterlists/1/update?filterType=DOMAIN': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/filterlists/1': { body: {} },
                'GET /api/adminconsole/filterlists/1/domains': { body: ['a.com', 'b.com'] },
                'GET /api/adminconsole/filterlists/2/domains': { body: '' },
                'GET /api/adminconsole/filterlists/3/domains': { body: 'plain.com' },
                'GET /api/adminconsole/filterlists/meta': { body: { categories: ['ADS'] } },
                'GET /api/adminconsole/filterlists/unique?name=Existing&filterType=DOMAIN': { status: 409, body: 'exists' },
                'GET /api/adminconsole/filterlists/unique?name=Other&id=2&filterType=DOMAIN': { body: {} }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = makeApi(mock);
            const service = new FilterService(api, makeI18n(), notifications, logger);
            const lists = await service.getAllFilterLists();
            expect(lists.data[0].localizedName).toBe('ADMINCONSOLE.FILTER_NAME');
            expect(lists.data[0].localizedDescription).toBe('Description EN');
            expect(lists.data[1].localizedName).toBe('Custom');
            expect(lists.data[1].localizedDescription).toBe('Own');
            expect(lists.data[0].displayLastUpdate).toBeTruthy();
            await service.getAllFilterLists();
            expect(mock.count('GET', '/api/adminconsole/filterlists')).toBe(1);

            const saved = await service.parseAndSaveFilterList({
                localizedName: 'My list',
                localizedDescription: 'Desc',
                filteredDomains: ' one.com \n\n two.com '
            }, 'DOMAIN');
            expect(saved.id).toBe(5);
            const postBody = mock.find('POST', '/api/adminconsole/filterlists?filterType=DOMAIN')[0].body as Record<string, any>;
            expect(postBody.domains).toEqual(['one.com', 'two.com']);
            expect(postBody.customerCreatedName).toBe('My list');
            expect(postBody.customerCreatedDescription).toBe('Desc');

            await service.saveFilterList({ id: 1, localizedName: 'Edit' }, 'DOMAIN');
            expect(mock.count('PUT', '/api/adminconsole/filterlists/1/update?filterType=DOMAIN')).toBe(1);
            expect(await service.getDomainList(1)).toBe('a.com\nb.com');
            expect(await service.getDomainList(2)).toBe('');
            expect(await service.getDomainList(3)).toBe('plain.com');
            expect(await service.deleteFilterList(1)).toBe(true);
            expect(await service.getFilterMetaData()).toMatchObject({ data: { categories: ['ADS'] } });
            await expect(service.uniqueName('Existing', undefined, 'DOMAIN')).rejects.toBeInstanceOf(ApiError);
            await expect(service.uniqueName('Other', 2, 'DOMAIN')).resolves.toBeUndefined();
            await service.uniqueName('ignored', 2, 'DOMAIN').catch(() => undefined);
            expect(sortContingents([
                { onDay: 2, fromMinutes: 10, tillMinutes: 20 },
                { onDay: 1, fromMinutes: 30, tillMinutes: 40 },
                { onDay: 1, fromMinutes: 0, tillMinutes: 5 }
            ]).map((item) => `${item.onDay}:${item.fromMinutes}`)).toEqual(['1:0', '1:30', '2:10']);
            expect(normalizeMaxUsageTimeByDay({ maxUsageTimeByDay: { MONDAY: 5 } })[0].minutes).toBe(5);
        });

        it('handles profile, filter list and unique name error paths', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/userprofiles': { status: 500, body: 'failed' },
                'POST /api/adminconsole/userprofile/bonustime/1': { status: 500, body: 'failed' },
                'DELETE /api/adminconsole/userprofile/bonustime/1': { status: 500, body: 'failed' },
                'GET /api/adminconsole/filterlists': { status: 500, body: 'failed' },
                'POST /api/adminconsole/filterlists?filterType=DOMAIN': { status: 400, body: 'bad' },
                'DELETE /api/adminconsole/filterlists/1': { status: 500, body: 'failed' },
                'GET /api/adminconsole/filterlists/1/domains': { status: 500, body: 'failed' },
                'GET /api/adminconsole/filterlists/unique?name=Fail&filterType=DOMAIN': { status: 500, body: 'failed' }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = makeApi(mock);
            const profiles = new UserProfileService(api, makeI18n(), { hasProductKey: () => false } as unknown as RegistrationService, logger);
            await expect(profiles.getAll()).rejects.toBeInstanceOf(ApiError);
            await expect(profiles.addBonusTimeForToday(1, 5)).rejects.toBeInstanceOf(ApiError);
            await expect(profiles.resetBonusTimeForToday(1)).rejects.toBeInstanceOf(ApiError);
            expect(profiles.isLicensed()).toBe(false);

            const filters = new FilterService(api, makeI18n(), notifications, logger);
            await expect(filters.getAllFilterLists()).rejects.toBeInstanceOf(ApiError);
            await expect(filters.saveFilterList({ localizedName: 'x' }, 'DOMAIN')).rejects.toBeInstanceOf(ApiError);
            expect(await filters.deleteFilterList(1)).toBe(false);
            expect(await filters.getDomainList(1)).toBeUndefined();
            await expect(filters.uniqueName('Fail', undefined, 'DOMAIN')).resolves.toBeUndefined();
            expect(notifications.items.length).toBeGreaterThanOrEqual(3);
        });
    });

    describe('Filters and recording services', () => {
        it('caches blockers by query and invalidates on CRUD and errors', async () => {
            const mock = createMockFetch({
                'GET /api/blockers/?type=DOMAIN&category=ADS': { body: [{ id: 1, name: 'Ads' }] },
                'POST /api/blockers/': (request) => ({ body: { id: 2, ...(request.body as object) } }),
                'PUT /api/blockers/2': (request) => ({ body: request.body }),
                'DELETE /api/blockers/2': { body: {} }
            });
            const api = makeApi(mock);
            const service = new BlockerService(api, makeLogger());
            expect((await service.getBlockers(false, { params: { type: 'DOMAIN', category: 'ADS' } })).data).toEqual([{ id: 1, name: 'Ads' }]);
            await service.getBlockers(false, { params: { type: 'DOMAIN', category: 'ADS' } });
            expect(mock.count('GET', '/api/blockers/?type=DOMAIN&category=ADS')).toBe(1);
            expect(service.getFormatList('PATTERN').map((f) => f.key)).toEqual(['EASYLIST', 'URLS']);
            expect(service.getFormatList('DOMAIN').map((f) => f.key)).toEqual([
                'AUTO', 'EASYLIST', 'DOMAINS', 'SQUID_ACL', 'ETC_HOSTS', 'REGEX', 'DNSMASQ', 'UNBOUND', 'RPZ'
            ]);
            expect(service.getFormatList(undefined)).toEqual([]);
            await service.createBlocker({ name: 'new' });
            expect(mock.find('POST', '/api/blockers/')[0].body).toEqual({ name: 'new' });
            await service.updateBlocker({ id: 2, name: 'edit' });
            await service.deleteBlocker(2);
            await service.getBlockers(false, { params: { type: 'DOMAIN', category: 'ADS' } });
            expect(mock.count('GET', '/api/blockers/?type=DOMAIN&category=ADS')).toBe(2);
        });

        it('persists simple filter settings and logs errors', async () => {
            const names = [
                ['/api/adminconsole/captiveportal', 'captivePortal', true],
                ['/api/adminconsole/compressionmode', 'compression', 'ALWAYS'],
                ['/api/adminconsole/dnt', 'doNotTrack', true],
                ['/api/adminconsole/referrer', 'referrer', true],
                ['/api/adminconsole/webrtc', 'webRtc', true]
            ] as const;
            const routes: Record<string, any> = {};
            names.forEach(([path]) => {
                routes['GET ' + path] = { body: { value: 1 } };
                routes['PUT ' + path] = (request: { body: unknown }) => ({ body: request.body });
            });
            const mock = createMockFetch(routes);
            const logger = makeLogger();
            const api = makeApi(mock);
            const services = [
                new CaptivePortalService(api, logger),
                new CompressionService(api, logger),
                new DoNotTrackService(api, logger),
                new ReferrerService(api, logger),
                new WebRtcService(api, logger)
            ];
            for (let i = 0; i < services.length; i++) {
                expect((await services[i].get()).data).toEqual({ value: 1 });
                const value = i === 1 ? 'ALWAYS' : true;
                expect((await services[i].set(value)).data).toBe(value);
            }
            const failingMock = createMockFetch({}, { status: 500, body: 'failed' });
            const failingApi = makeApi(failingMock);
            const failing = new CaptivePortalService(failingApi, logger);
            await expect(failing.get()).rejects.toBeInstanceOf(ApiError);
            await expect(failing.set({})).rejects.toBeInstanceOf(ApiError);
            expect(logger.error).toHaveBeenCalled();
        });

        it('drives analysis tool recording state and polling', async () => {
            vi.useFakeTimers();
            const mock = createMockFetch({
                'POST /api/adminconsole/recorder': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/recorder': { body: {} },
                'GET /api/adminconsole/recorder': { body: { recording: true } },
                'GET /api/adminconsole/recorder/results': { body: [{ id: 1 }] },
                'GET /api/adminconsole/recorder/whatifmode': { body: { mode: true } },
                'PUT /api/adminconsole/recorder/whatifmode': (request) => ({ body: request.body })
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = makeApi(mock);
            const service = new AnalysisToolService(api, notifications, logger);
            expect(await service.start({ deviceId: 1 })).toBe(true);
            expect(await service.stop()).toBe(true);
            expect(await service.getAll()).toEqual([{ id: 1 }]);
            expect(await service.getWhatIfMode()).toBe(true);
            await service.setWhatIfMode(false);
            expect(mock.find('PUT', '/api/adminconsole/recorder/whatifmode')[0].body).toEqual({ mode: false });
            const callback = vi.fn();
            service.activateStatusCheck(callback);
            service.activateStatusCheck(callback);
            await vi.advanceTimersByTimeAsync(2000);
            expect(callback).toHaveBeenCalledWith({ recording: true });
            service.deactivateStatusCheck();
            callback.mockClear();
            await vi.advanceTimersByTimeAsync(4000);
            expect(callback).not.toHaveBeenCalled();
            service.checkStatus(callback);
            service.checkStatus(callback);
        });

        it('returns errors/fallbacks from analysis tool endpoints', async () => {
            const mock = createMockFetch({}, { status: 500, body: 'failed' });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const service = new AnalysisToolService(makeApi(mock), notifications, logger);
            expect(await service.start({})).toBe(false);
            expect(await service.stop()).toBe(false);
            expect(await service.getAll()).toEqual([]);
            expect(await service.getWhatIfMode()).toBe(false);
            await service.setWhatIfMode(true);
            service.checkStatus(vi.fn());
            await settlePromises();
            await settlePromises();
            expect(notifications.items.length).toBeGreaterThanOrEqual(5);
            expect(logger.error).toHaveBeenCalled();
        });

        it('matches manual recording whitelisted domains/IPs, classifies results and polls status', async () => {
            vi.useFakeTimers();
            let resultCalls = 0;
            const mock = createMockFetch({
                'POST /api/adminconsole/recording/toggle': (request) => ({ body: request.body }),
                'GET /api/adminconsole/recording/result': () => {
                    resultCalls++;
                    return {
                        body: resultCalls === 1
                            ? [
                                { recordedDomain: 'sub.example.com' },
                                { recordedIp: '192.168.3.55' }
                            ]
                            : [{ recordedDomain: 'already.example.com', recommendation: 'RECOMMENDATION_WHITELIST' }]
                    };
                },
                'GET /api/adminconsole/recording/status': { body: true }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const service = new ManualRecordingService(makeApi(mock), notifications, logger);
            expect(await service.start({ deviceId: 3, timeLimit: 5, sizeLimit: 100 })).toBe(true);
            expect(mock.find('POST', '/api/adminconsole/recording/toggle')[0].body).toEqual({
                recordingStatus: 'start', targetID: 3, timeLimit: 5, sizeLimit: 100
            });
            expect(await service.stop()).toBe(true);
            expect(mock.find('POST', '/api/adminconsole/recording/toggle')[1].body).toEqual({ recordingStatus: 'stop' });

            const white = {
                'example.com': ['App1'],
                '192.168.3.0/24': ['RangeApp'],
                '192.168.3.55': ['IpApp']
            };
            const recorded: Array<Record<string, any>> = [
                { recordedDomain: 'already.example.com', recommendation: 'RECOMMENDATION_BUMP' }
            ];
            const results = await service.getResult(recorded as never, white);
            expect(results).toHaveLength(3);
            const domainEntry = results.find((entry) => entry.recordedDomain === 'sub.example.com');
            expect(domainEntry?.selectedDomain).toBe('example.com');
            expect(domainEntry?.whitelistedBy).toEqual([['App1']]);
            expect(domainEntry?.currentConfig).toBe('ALLOW');
            expect(domainEntry?.recommendedConfig).toBe('NONE');
            const ipEntry = results.find((entry) => entry.recordedIp === '192.168.3.55');
            expect(ipEntry?.whitelistedBy).toEqual(['IpApp', 'RangeApp']);
            expect(ipEntry?.flag).toBe('iprange');
            expect(ipEntry?.iprangemask).toBe(24);
            expect(ipEntry?.currentConfig).toBe('ALLOW');
            expect(recorded[0].recommendation).toBe('RECOMMENDATION_BUMP');

            await service.getResult(recorded as never, white);
            expect(recorded[0].recommendation).toBe('RECOMMENDATION_WHITELIST');
            expect(getRecommendedConfiguration(recorded[0])).toBe('ALLOW');

            const domainOnly: Record<string, any> = { recordedDomain: 'a.b.example.org' };
            service.domainWhitelistedBy(domainOnly, { 'example.org': ['OrgApp'], 'b.example.org': ['BApp'] });
            expect(domainOnly.selectedDomain).toBe('example.org');
            expect(domainOnly.whitelistedBy).toEqual([['BApp'], ['OrgApp']]);
            const ipOnly: Record<string, any> = { recordedIp: '10.0.0.5', iprangemask: 32 };
            service.ipWhitelistedBy(ipOnly, { '10.0.0.0/8': ['NetApp'], '10.0.0.5': ['SingleApp'] });
            expect(ipOnly.whitelistedBy).toEqual(['SingleApp', 'NetApp']);
            expect(ipOnly.iprangemask).toBe(8);
            expect(getCurrentConfiguration(undefined)).toBe('FILTER');
            expect(getCurrentConfiguration({ recordedDomain: 'x' })).toBe('FILTER');
            expect(getRecommendedConfiguration(undefined)).toBe('NONE');
            expect(getRecommendedConfiguration({ recommendation: 'RECOMMENDATION_BUMP' })).toBe('FILTER');
            expect(getRecommendedConfiguration({ recommendation: 'RECOMMENDATION_WHITELIST' })).toBe('ALLOW');

            const callback = vi.fn();
            service.activateStatusCheck(callback);
            await vi.advanceTimersByTimeAsync(2000);
            expect(callback).toHaveBeenCalledWith(true);
            service.deactivateStatusCheck();
        });

        it('handles manual recording failures and statistics errors', async () => {
            const mock = createMockFetch({}, { status: 500, body: 'failed' });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const service = new ManualRecordingService(makeApi(mock), notifications, logger);
            expect(await service.start({ deviceId: 1, timeLimit: 1, sizeLimit: 1 })).toBe(false);
            expect(await service.stop()).toBe(false);
            await expect(service.getResult([], {})).rejects.toBeInstanceOf(ApiError);
            service.checkStatus(vi.fn());
            await Promise.resolve();
            await Promise.resolve();
            expect(logger.error).toHaveBeenCalled();

            const stats = new DnsStatisticsService(makeApi(mock), logger);
            await expect(stats.getTotalStatistics('dns')).rejects.toBe('failed');
            expect(notifications.items.length).toBeGreaterThanOrEqual(2);
        });
    });

    describe('SSL services', () => {
        it('manages SSL status, renewal info, ATA, root CA, recording and whitelist data', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/ssl/status': { body: true },
                'POST /api/adminconsole/ssl/status': { body: {} },
                'GET /api/adminconsole/ssl/status/renewal': {
                    body: {
                        renewalCertificateAvailable: true,
                        caRenewWeeks: 6,
                        currentCertificate: {
                            distinguishedName: { commonName: 'eBlocker CA' },
                            notBefore: '2026-01-01T10:00:00Z',
                            notAfter: '2027-01-01T10:00:00Z'
                        },
                        renewalCertificate: {
                            distinguishedName: { commonName: 'eBlocker CA Renewal' },
                            notBefore: '2026-06-01T10:00:00Z',
                            notAfter: '2028-01-01T10:00:00Z'
                        }
                    }
                },
                'GET /api/adminconsole/ssl/certs/status': { body: true },
                'GET /api/adminconsole/ata/status': { body: true },
                'POST /api/adminconsole/ata/status': (request) => ({ body: request.body }),
                'GET /api/adminconsole/ssl/rootca': {
                    body: { notBefore: '2026-01-01T00:00:00Z', notAfter: '2027-01-01T00:00:00Z' }
                },
                'POST /api/adminconsole/ssl/rootca': (request) => ({ body: request.body }),
                'GET /api/adminconsole/ssl/rootca/options': { body: { keyLength: 4096 } },
                'GET /api/adminconsole/ssl/errors/recording': { body: { enabled: true } },
                'PUT /api/adminconsole/ssl/errors/recording': (request) => ({ body: request.body }),
                'GET /api/adminconsole/ssl/errors': { body: { domains: {}, modules: {} } },
                'DELETE /api/adminconsole/ssl/errors': { body: {} },
                'GET /api/adminconsole/trusteddomains/onlyenabled': {
                    body: [
                        { name: 'App A', whitelistedDomainsIps: ['example.com', '1.2.3.4'] },
                        { name: '', whitelistedDomainsIps: ['example.com', undefined] }
                    ]
                },
                'POST /api/adminconsole/ssl/whitelist': (request) => ({ body: request.body })
            });
            const i18n = makeI18n();
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = makeApi(mock);
            const ssl = new SslService(api, i18n, notifications, logger);
            expect((await ssl.getStatus()).data).toBe(true);
            await ssl.getStatus();
            expect(mock.count('GET', '/api/adminconsole/ssl/status')).toBe(1);
            await ssl.getStatus(true);
            expect(mock.count('GET', '/api/adminconsole/ssl/status')).toBe(2);
            await ssl.setStatus({ enabled: false, caOptions: { x: 1 } });
            expect(ssl.state.enabled).toBe(false);
            const renewal = await ssl.getUpdatedSettingsRenewalStatus();
            expect(renewal.renewalCertificateReady).toBe(true);
            expect(renewal.caRenewWeeks).toBe(6);
            expect(renewal.display.cn).toBe('eBlocker CA');
            expect(renewal.display.renewalCn).toBe('eBlocker CA Renewal');
            expect(renewal.display.validityNotAfter).toBeTruthy();
            expect((await ssl.getSslCertStatus()).data).toBe(true);
            expect(ssl.state.certificatesReady).toBe(true);
            expect(await ssl.getAtaStatus()).toBe(true);
            expect(await ssl.setAtaStatus(false)).toBe(false);
            const root = await ssl.getRootCa();
            expect(root.data.notAfter).not.toBe('2027-01-01T00:00:00Z');
            expect(ssl.state.rootCertificate.notAfter).toBe(root.data.notAfter);
            await ssl.setRootCa({ keyLength: 2048 });
            expect((await ssl.getRootCaOptions()).data).toEqual({ keyLength: 4096 });
            expect((await ssl.getSslErrorRecordingEnabled()).data).toEqual({ enabled: true });
            expect(ssl.state.recordingEnabled).toBe(true);
            await ssl.setSslErrorRecordingEnabled(false);
            expect(ssl.state.recordingEnabled).toBe(false);
            expect((await ssl.getErrors()).data).toEqual({ domains: {}, modules: {} });
            expect('clearErrors' in ssl).toBe(false);
            expect(await ssl.getAllWhitelistedDomains()).toEqual({
                'example.com': ['App A', '-'],
                '1.2.3.4': ['App A']
            });
            const module: any = { domainsText: 'a.com\nb.com' };
            await ssl.parseAndSave(module);
            expect(module.domains).toEqual(['a.com', 'b.com']);
            await ssl.save({ name: 'x' });
            ssl.setSslSettings({ ...ssl.getSslSettings(), enabled: true });
            expect(ssl.getSslSettings().enabled).toBe(true);
        });

        it('handles SSL error paths and empty whitelist fallback', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/ssl/status': { status: 500, body: 'failed' },
                'GET /api/adminconsole/ssl/status/renewal': { status: 500, body: 'failed' },
                'GET /api/adminconsole/trusteddomains/onlyenabled': { status: 500, body: 'failed' }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const ssl = new SslService(makeApi(mock), makeI18n(), notifications, logger);
            await expect(ssl.getStatus()).rejects.toBeInstanceOf(ApiError);
            await expect(ssl.getUpdatedSettingsRenewalStatus()).rejects.toBeInstanceOf(ApiError);
            expect(await ssl.getAllWhitelistedDomains()).toEqual({});
            expect(notifications.items.length).toBeGreaterThanOrEqual(2);
            expect(logger.error).toHaveBeenCalled();
        });

        it('loads, caches, initializes, parses, saves and toggles trusted apps', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/trustedapps/all': {
                    body: [
                        { id: 1, name: 'App', description: { en: 'English', de: 'Deutsch' }, whitelistedDomainsIps: ['a.com'] }
                    ]
                },
                'GET /api/adminconsole/trustedapps/id/1': { body: { id: 1, name: 'App' } },
                'PUT /api/adminconsole/trustedapps/id/1': (request) => ({ body: request.body }),
                'POST /api/adminconsole/trustedapps/id': (request) => ({ body: { id: 2, ...(request.body as object) } }),
                'PUT /api/adminconsole/trustedapps/enable': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/trustedapps/id/1': { body: {} },
                'GET /api/adminconsole/trustedapps/unique?name=Taken&id=1': { status: 409, body: 'exists' },
                'GET /api/adminconsole/trustedapps/unique?name=Free%20%26%20Co': { body: {} }
            });
            const api = makeApi(mock);
            const i18n = makeI18n();
            const service = new TrustedAppsService(api, i18n, makeLogger());
            const apps = await service.getAll();
            expect(apps.data[0].domainsIps).toBe('a.com');
            expect(apps.data[0].localizedDescription).toBe('English');
            await service.getAll();
            expect(mock.count('GET', '/api/adminconsole/trustedapps/all')).toBe(1);
            expect((await service.get(1)).data).toMatchObject({ name: 'App' });
            const toggled = { id: 1, enabled: true };
            await service.toggleAppModule(toggled);
            expect(mock.find('PUT', '/api/adminconsole/trustedapps/enable')[0].body).toEqual({ setEnabled: 'true', id: '1' });
            await service.parseAndSave({
                id: 1,
                domainsIps: ' a.com \n\n b.com ',
                localizedDescription: 'Desc'
            });
            const putBody = mock.find('PUT', '/api/adminconsole/trustedapps/id/1')[0].body as Record<string, any>;
            expect(putBody.whitelistedDomainsIps).toEqual(['a.com', 'b.com']);
            expect(putBody.description).toEqual({ en: 'Desc', de: 'Desc' });
            const created = await service.save({ id: undefined, name: 'New', domainsIps: '', localizedDescription: 'New desc' });
            expect(created.data.id).toBe(2);
            expect(mock.find('POST', '/api/adminconsole/trustedapps/id')[0].url).toBe('/api/adminconsole/trustedapps/id');
            await service.deleteById(1);
            await service.reset(1);
            expect(mock.count('DELETE', '/api/adminconsole/trustedapps/id/1')).toBe(2);
            await expect(service.uniqueName('Taken', 1)).rejects.toBeInstanceOf(ApiError);
            await expect(service.uniqueName('Free & Co')).resolves.toMatchObject({ data: {} });
            expect(mock.count('GET', '/api/adminconsole/trustedapps/unique?name=Free%20%26%20Co')).toBe(1);
            await service.getAll();
            expect(mock.count('GET', '/api/adminconsole/trustedapps/all')).toBe(2);
            i18n.setLanguage('de');
            expect(service.initModule({ id: 1, description: { de: 'Deutsch' } }).localizedDescription).toBe('Deutsch');
        });

        it('caches trusted domains, deletes entries and identifies the single entries module', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/trusteddomains/onlyenabled': { body: [{ id: 1, name: 'Domains' }] },
                'PUT /api/adminconsole/trusteddomains/delete': (request) => ({ body: request.body }),
                'PUT /api/adminconsole/trusteddomains/deleteall': (request) => ({ body: request.body })
            });
            const service = new TrustedDomainsService(makeApi(mock));
            expect((await service.getEnabledDomains()).data).toEqual([{ id: 1, name: 'Domains' }]);
            await service.getEnabledDomains();
            expect(mock.count('GET', '/api/adminconsole/trusteddomains/onlyenabled')).toBe(1);
            await service.deleteDomain({ domainIp: 'a.com' });
            expect(mock.find('PUT', '/api/adminconsole/trusteddomains/delete')[0].body).toEqual({ domainIp: 'a.com' });
            await service.getEnabledDomains();
            expect(mock.count('GET', '/api/adminconsole/trusteddomains/onlyenabled')).toBe(2);
            await service.deleteAllDomains([{ domainIp: 'a.com' }]);
            expect(service.isSingleEntriesModule({ id: 9998 })).toBe(true);
            expect(service.isSingleEntriesModule({ id: 1 })).toBe(false);
            service.invalidateCache();
            await service.getEnabledDomains();
            expect(mock.count('GET', '/api/adminconsole/trusteddomains/onlyenabled')).toBe(3);
        });

        it('loads SSL suggestions by joining errors with trusted apps and device names', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/trustedapps/all': {
                    body: [{ id: 5, name: 'App Five', enabled: true, whitelistedDomainsIps: [] }]
                },
                'GET /api/adminconsole/devices': {
                    body: [{ id: 1, name: 'Laptop', ipAddresses: ['10.0.0.2'] }]
                },
                'GET /api/adminconsole/ssl/errors': {
                    body: {
                        domains: {
                            'example.com': { deviceIds: [1, 99], lastOccurrence: 10 }
                        },
                        modules: {
                            '5': { deviceIds: [1], domains: ['a.com', 'b.com'], lastOccurrence: 20 },
                            '6': { deviceIds: [1], domains: ['c.com'], lastOccurrence: 30 }
                        }
                    }
                }
            });
            const i18n = makeI18n();
            const logger = makeLogger();
            const api = makeApi(mock);
            const notifications = new NotificationStore();
            const devices = new DeviceService(api, i18n, logger);
            const ssl = new SslService(api, i18n, notifications, logger);
            const trustedApps = new TrustedAppsService(api, i18n, logger);
            const suggestionsService = new SslSuggestionsService(trustedApps, devices, ssl);
            expect(suggestionsService.getSuggestions()).toBeUndefined();
            suggestionsService.resetSuggestions();
            expect(suggestionsService.getSuggestions()).toEqual({ domainsIps: [], modules: [] });
            const suggestions = await suggestionsService.loadSuggestions();
            expect(suggestions.domainsIps).toEqual([{
                domainIp: 'example.com',
                domain: 'example.com',
                kind: 'HOST',
                devices: 'Laptop (10.0.0.2)\n99',
                deviceIds: ['1', '99'],
                deviceList: [
                    { id: '1', name: 'Laptop', sslEnabled: false, sslRecordErrorsEnabled: false },
                    { id: '99', name: '99', sslEnabled: false, sslRecordErrorsEnabled: false }
                ],
                errors: [],
                rawErrors: [],
                occurrenceCount: 1,
                occurrences: [],
                firstOccurrence: 10000,
                lastOccurrence: 10000,
                windowDays: 7,
                existingRules: [],
                activeTest: null,
                dismissed: false
            }]);
            expect(suggestions.modules).toEqual([{
                id: '5',
                name: 'App Five',
                enabled: true,
                devices: 'Laptop (10.0.0.2)',
                domainsIps: 'a.com\nb.com',
                deviceIds: ['1'],
                deviceList: [
                    { id: '1', name: 'Laptop', sslEnabled: false, sslRecordErrorsEnabled: false }
                ],
                errors: [],
                rawErrors: [],
                occurrenceCount: 1,
                occurrences: [],
                firstOccurrence: 20000,
                lastOccurrence: 20000,
                windowDays: 7,
                existingRules: [],
                dismissed: false
            }]);
        });
    });

    describe('Network and DNS services', () => {
        it('loads and saves network and IPv6 config, maps backend errors and translates lease times', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/network': { body: { ipAddress: '192.168.3.10' } },
                'PUT /api/adminconsole/network': (request) => ({ body: request.body }),
                'GET /api/adminconsole/network/ip6': { body: { localAddresses: ['fe80::1'] } },
                'PUT /api/adminconsole/network/ip6': (request) => ({ body: request.body }),
                'GET /api/adminconsole/network/dhcpservers': { body: ['192.168.3.1'] },
                'GET /api/adminconsole/network/dhcpstate': { body: true },
                'GET /api/adminconsole/network/setupPageInfo': { body: { automatic: true } }
            });
            const i18n = makeI18n();
            const service = new NetworkService(makeApi(mock), i18n);
            expect((await service.getNetworkConfig()).data.ipAddress).toBe('192.168.3.10');
            await service.setNetworkConfig({ automatic: true });
            expect(mock.find('PUT', '/api/adminconsole/network')[0].body).toEqual({ automatic: true });
            expect((await service.getNetworkIp6Config()).data).toEqual({ localAddresses: ['fe80::1'] });
            await service.setNetworkIp6Config({ routerAdvertisementsEnabled: true });
            expect((await service.getDhcpServers()).data).toEqual(['192.168.3.1']);
            expect((await service.getDhcpState()).data).toBe(true);
            expect((await service.getSetupInfo()).data).toEqual({ automatic: true });

            const key = 'ADMINCONSOLE.SERVICE.NETWORK.ERROR.IP_ADDRESS_WRONG_NETWORK';
            expect(service.processBackendErrors([
                'error.network.ipAddress.wrongNetwork',
                'error.network.gateway.wrongNetwork',
                'error.network.dhcpRangeFirst.wrongNetwork',
                'error.network.dhcpRangeLast.wrongNetwork',
                'error.network.networkMask.invalid'
            ])).toEqual({
                ipAddress: key, gateway: key, firstDHCP: key, lastDHCP: key, networkMask: key
            });
            expect(service.processBackendErrors('error.network.dhcp.wrongNetwork, error.network.dhcp.invalidRange')).toEqual({
                firstDHCP: key, lastDHCP: key
            });
            expect(service.processBackendErrors(undefined)).toEqual({});
            const leaseTimes = service.getDhcpLeaseTimes();
            expect(Object.keys(leaseTimes)).toEqual(['600', '1800', '3600', '21600', '86400', '432000', '864000']);
            expect(service.getDhcpLeaseTimeTranslation(86400)).toBe(leaseTimes['86400']);
            expect(service.getDhcpLeaseTimeTranslation(100)).toBe('');
        });

        it('handles DNS status, configuration, records, stats and ordering helpers', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/dns/status': { body: true },
                'PUT /api/adminconsole/dns/status': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/dns/cache': { body: {} },
                'GET /api/adminconsole/dns/config/resolvers': {
                    body: { defaultResolver: 'dhcp', dhcpNameServers: ['192.168.3.1'], customNameServers: [] }
                },
                'PUT /api/adminconsole/dns/config/resolvers': (request) => ({ body: request.body }),
                'POST /api/adminconsole/dns/config/resolvers/test': (request: any) => ({
                    body: { reachable: request.body.server === '9.9.9.9', responseTimeMs: 3 }
                }),
                'GET /api/adminconsole/dns/config/records': {
                    body: [
                        { name: 'local', ipAddress: '192.168.3.10', builtin: true },
                        { name: 'custom', ipAddress: '192.168.3.20', ip6Address: 'fe80::2' }
                    ]
                },
                'PUT /api/adminconsole/dns/config/records': (request) => ({ body: request.body }),
                'GET /api/adminconsole/dns/stats?hours=24': {
                    body: { nameServerStats: [{ nameServer: '192.168.3.1', rating: 'GOOD' }] }
                }
            });
            const i18n = makeI18n();
            const logger = makeLogger();
            const api = makeApi(mock);
            const dns = new DnsService(api, i18n, logger);
            expect(dns.getStatus()).toBeUndefined();
            expect((await dns.loadDnsStatus()).data).toBe(true);
            expect(dns.getStatus()).toBe(true);
            await dns.loadDnsStatus();
            expect(mock.count('GET', '/api/adminconsole/dns/status')).toBe(1);
            dns.setDnsStatusLocally(false);
            expect(dns.getStatus()).toBe(false);
            expect(await dns.saveDnsStatus(true)).toBe(true);
            expect(mock.find('PUT', '/api/adminconsole/dns/status')[0].body).toBe(true);
            await dns.flushDnsCache();
            expect(mock.find('DELETE', '/api/adminconsole/dns/cache')).toHaveLength(1);

            const config = await dns.loadDnsConfiguration();
            expect(config.selectedDnsMode).toBe('dhcp');
            expect(config.dnsModeListStrategy).toBe('given');
            expect(config.nameServers).toEqual(['192.168.3.1']);
            expect(dns.getDnsConfig()).toEqual(config);
            expect(dns.normalizeConfiguration({
                defaultResolver: 'tor'
            })).toMatchObject({ selectedDnsMode: 'tor', nameServers: ['127.0.0.1'], modeDisplay: 'TOR' });
            expect(dns.normalizeConfiguration({
                defaultResolver: 'custom',
                customResolverMode: 'round_robin',
                customNameServers: ['9.9.9.9']
            })).toMatchObject({
                selectedDnsMode: 'custom',
                nameServers: ['9.9.9.9'],
                modeDisplay: 'CUSTOM_ROUND_ROBIN'
            });
            expect(dns.normalizeConfiguration({
                defaultResolver: 'custom',
                customResolverMode: 'random',
                customNameServers: []
            }).modeDisplay).toBe('CUSTOM_RANDOM');
            expect(dns.normalizeConfiguration({ defaultResolver: 'custom', customResolverMode: 'default' }).modeDisplay).toBe('CUSTOM_DEFAULT');
            expect(dns.normalizeConfiguration(undefined)).toEqual({});
            expect(dns.stripDownConfiguration(undefined)).toEqual({});
            const stripped = dns.stripDownConfiguration({
                selectedDnsMode: 'custom',
                dnsModeListStrategy: 'round_robin',
                customNameServers: ['1.1.1.1'],
                localDnsRecords: []
            });
            expect(stripped).toEqual({
                defaultResolver: 'custom',
                customResolverMode: 'round_robin',
                customNameServers: ['1.1.1.1'],
                localDnsRecords: []
            });
            await dns.saveDnsConfiguration(config);
            expect(mock.find('PUT', '/api/adminconsole/dns/config/resolvers')[0].body).toMatchObject({
                defaultResolver: 'dhcp',
                customNameServers: []
            });
            const probe = await dns.testDnsServer('9.9.9.9');
            expect(probe.data).toMatchObject({ reachable: true, responseTimeMs: 3 });
            expect(mock.find('POST', '/api/adminconsole/dns/config/resolvers/test')[0].body).toEqual({
                server: '9.9.9.9'
            });

            const records = await dns.loadDnsRecords();
            expect(records.local).toMatchObject({ name: 'local', builtin: true });
            expect(records.custom.ip6Address).toBe('fe80::2');
            const strippedRecords = dns.stripDownDnsRecords({
                local: { name: 'local', ipAddress: '1.1.1.1', builtin: true },
                custom: { name: 'custom', ipAddress: '', ip6Address: 'fe80::2' },
                empty: { name: '' }
            });
            expect(strippedRecords).toEqual([{ name: 'custom', ipAddress: undefined, ip6Address: 'fe80::2' }]);
            const savedRecords = await dns.saveDnsRecords(records);
            expect(savedRecords.custom).toBeDefined();
            expect(mock.find('PUT', '/api/adminconsole/dns/config/records')[0].body).toEqual([
                { name: 'custom', ipAddress: '192.168.3.20', ip6Address: 'fe80::2' }
            ]);
            expect(await dns.loadDnsStats(24)).toEqual({
                '192.168.3.1': { nameServer: '192.168.3.1', rating: 'GOOD' }
            });
            const baseList = [
                { id: 1, orderNumber: 0, server: '1' },
                { id: 2, orderNumber: 1, server: '2' },
                { id: 3, orderNumber: 2, server: '3' }
            ];
            expect(dns.updateOrderNumbers(
                dns.updateDnsServer(baseList, { id: 1, orderNumber: 2, server: '1' }), 1, 2, 0
            ).map((e) => e.orderNumber)).toEqual([2, 0, 1]);
            expect(dns.updateOrderNumbers(
                dns.updateDnsServer(baseList, { id: 3, orderNumber: 0, server: '3' }), 3, 0, 2
            ).map((e) => e.orderNumber)).toEqual([1, 2, 0]);
            expect(dns.updateDnsServer([{ id: 1, orderNumber: 0, server: '1' }], { id: 1, orderNumber: 3, server: '2' }))
                .toEqual([{ id: 1, orderNumber: 3, server: '2' }]);
            expect(dns.getOrderNumber([{ id: 1, orderNumber: 4 }], 1)).toBe(4);
            expect(dns.getOrderNumber([{ id: 1, orderNumber: 4 }], 2)).toBe(-1);
        });

        it('normalizes secure DNS defaults and migrates legacy configurations', () => {
            const dns = new DnsService(makeApi(createMockFetch({})), makeI18n(), makeLogger());
            const legacy = dns.normalizeConfiguration({
                defaultResolver: 'dhcp',
                customResolverMode: 'round_robin',
                customNameServers: ['192.168.3.1']
            });
            expect(legacy.selectedDnsMode).toBe('dhcp');
            expect(legacy.customNameServers).toEqual(['192.168.3.1']);
            expect(legacy.secureDns?.provider).toBe('quad9');
            expect(legacy.secureDns?.transport).toBe('plain');
            expect(legacy.secureDns?.validateDnssec).toBe(false);
            expect(legacy.secureDns?.plainServers).toEqual(['9.9.9.9', '149.112.112.112', '2620:fe::fe', '2620:fe::9']);
            expect(legacy.secureDns?.dotServers).toEqual([
                '9.9.9.9|dns.quad9.net', '149.112.112.112|dns.quad9.net',
                '2620:fe::fe|dns.quad9.net', '2620:fe::9|dns.quad9.net'
            ]);
            expect(legacy.secureDns?.dohServers).toEqual([
                'https://9.9.9.9/dns-query|dns.quad9.net', 'https://149.112.112.112/dns-query|dns.quad9.net',
                'https://[2620:fe::fe]/dns-query|dns.quad9.net', 'https://[2620:fe::9]/dns-query|dns.quad9.net'
            ]);
            expect(legacy.secureDns?.plainMode).toBe('default');
            expect(legacy.secureDns?.dotMode).toBe('default');
            expect(legacy.secureDns?.dohMode).toBe('default');

            const cloudflare = dns.normalizeConfiguration({
                defaultResolver: 'custom',
                secureDns: {
                    provider: 'cloudflare',
                    dotServers: ['1.1.1.1|cloudflare-dns.com', '1.0.0.1|cloudflare-dns.com'],
                    dohMode: 'random'
                }
            });
            expect(cloudflare.secureDns?.dotServers).toEqual([
                '1.1.1.1|cloudflare-dns.com', '1.0.0.1|cloudflare-dns.com',
                '2606:4700:4700::1111|cloudflare-dns.com', '2606:4700:4700::1001|cloudflare-dns.com'
            ]);
            expect(cloudflare.secureDns?.plainServers).toEqual([
                '1.1.1.1', '1.0.0.1', '2606:4700:4700::1111', '2606:4700:4700::1001'
            ]);
            expect(cloudflare.secureDns?.dohMode).toBe('random');
            expect(cloudflare.secureDns?.plainMode).toBe('default');

            const customLists = dns.normalizeConfiguration({
                defaultResolver: 'custom',
                secureDns: {
                    provider: 'quad9',
                    plainServers: ['9.9.9.9', '8.8.8.8'],
                    dotServers: ['9.9.9.9|custom.example']
                }
            });
            expect(customLists.secureDns?.plainServers).toEqual(['9.9.9.9', '8.8.8.8']);
            expect(customLists.secureDns?.dotServers).toEqual(['9.9.9.9|custom.example']);
            expect(customLists.secureDns?.dohServers).toHaveLength(4);

            const hostnameLists = dns.normalizeConfiguration({
                defaultResolver: 'dot',
                secureDns: {
                    dotServers: ['suinku6xnj.dns.controld.com|dns.controld.com', 'dot.example.test'],
                    dohServers: ['https://dns.quad9.net/dns-query|dns.quad9.net', 'https://doh.example.test/dns-query']
                }
            });
            expect(hostnameLists.secureDns?.dotServers).toEqual([
                'suinku6xnj.dns.controld.com|dns.controld.com', 'dot.example.test'
            ]);
            expect(hostnameLists.secureDns?.dohServers).toEqual([
                'https://dns.quad9.net/dns-query|dns.quad9.net', 'https://doh.example.test/dns-query'
            ]);
            expect(hostnameLists.nameServers).toEqual(hostnameLists.secureDns?.dotServers);

            const legacyDot = dns.normalizeConfiguration({
                defaultResolver: 'secure',
                secureDns: { transport: 'dot', provider: 'quad9', validateDnssec: true }
            });
            expect(legacyDot.selectedDnsMode).toBe('dot');
            expect(legacyDot.modeDisplay).toBe('DOT');
            expect(legacyDot.nameServers).toEqual(legacyDot.secureDns?.dotServers);
            expect(legacyDot.secureDns?.validateDnssec).toBe(true);

            const legacyPlain = dns.normalizeConfiguration({
                defaultResolver: 'secure',
                secureDns: { transport: 'plain', provider: 'quad9', validateDnssec: true }
            });
            expect(legacyPlain.selectedDnsMode).toBe('secure');
            expect(legacyPlain.nameServers).toEqual(legacyPlain.secureDns?.plainServers);

            const normalized = dns.normalizeConfiguration({
                defaultResolver: 'dot',
                secureDns: { dotServers: ['9.9.9.9|dns.quad9.net'] }
            });
            const stripped = dns.stripDownConfiguration(normalized);
            expect(stripped).toMatchObject({ defaultResolver: 'dot', secureDns: normalized.secureDns });
            expect(dns.stripDownConfiguration({ selectedDnsMode: 'custom' })).not.toHaveProperty('secureDns');
        });

        it('propagates DNS status errors and resets cache', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/dns/status': { status: 500, body: 'failed' }
            });
            const dns = new DnsService(makeApi(mock), makeI18n(), makeLogger());
            await expect(dns.loadDnsStatus()).rejects.toBeInstanceOf(ApiError);
            await expect(dns.loadDnsStatus()).rejects.toBeInstanceOf(ApiError);
            expect(mock.count('GET', '/api/adminconsole/dns/status')).toBe(2);
        });
    });

    describe('Anonymization, Tor, VPN, Mobile and Doctor services', () => {
        it('calls Tor API endpoints and handles error logging', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/tor/countries': { body: [{ code: 'de', name: 'Germany' }] },
                'GET /api/adminconsole/tor/countries/selected': { body: ['de'] },
                'PUT /api/adminconsole/tor/countries/selected': (request) => ({ body: request.body }),
                'GET /api/adminconsole/tor/config/1': { body: { sessionUseTor: true } },
                'PUT /api/adminconsole/tor/config/1': (request) => ({ body: request.body }),
                'GET /api/adminconsole/tor/device/showwarnings': { body: true },
                'POST /api/adminconsole/tor/device/showwarnings': (request) => ({ body: request.body }),
                'PUT /api/adminconsole/tor/newidentity': { body: {} }
            });
            const logger = makeLogger();
            const tor = new TorService(makeApi(mock), logger);
            expect((await tor.getAllTorCountries()).data).toEqual([{ code: 'de', name: 'Germany' }]);
            expect((await tor.getSelectedTorExitNodes()).data).toEqual(['de']);
            await tor.updateSelectedTorExitNodes(['de', 'fr']);
            expect(mock.find('PUT', '/api/adminconsole/tor/countries/selected')[0].body).toEqual(['de', 'fr']);
            expect((await tor.getDeviceConfig(1)).data).toEqual({ sessionUseTor: true });
            await tor.setDeviceConfig({ sessionUseTor: false }, 1);
            expect((await tor.getShowWarnings()).data).toBe(true);
            await tor.setShowWarnings(false);
            await tor.getNewTorIdentity();

            const failing = new TorService(makeApi(createMockFetch({}, { status: 500, body: 'failed' })), logger);
            await expect(failing.getShowWarnings()).rejects.toBeInstanceOf(ApiError);
            await expect(failing.setShowWarnings(true)).rejects.toBeInstanceOf(ApiError);
            await expect(failing.getNewTorIdentity()).rejects.toBeInstanceOf(ApiError);
            expect(logger.error).toHaveBeenCalled();
        });

        it('manages VPN profiles, configs, statuses and completion state', async () => {
            const mock = createMockFetch({
                'POST /api/adminconsole/vpn/profile': (request) => ({ body: { id: 1, ...(request.body as object) } }),
                'GET /api/adminconsole/vpn/profile/1': { body: { id: 1, name: 'VPN' } },
                'GET /api/adminconsole/vpn/profiles': { body: [{ id: 1 }] },
                'PUT /api/adminconsole/vpn/profile/1': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/vpn/profile/1': { body: {} },
                'GET /api/adminconsole/vpn/profile/1/config': { body: { option: true } },
                'PUT /api/adminconsole/vpn/profile/1/config': { body: { uploaded: true } },
                'PUT /api/adminconsole/vpn/profile/1/config/cert': { body: { optionUploaded: true } },
                'PUT /api/adminconsole/vpn/profile/1/status': (request) => ({ body: request.body }),
                'GET /api/adminconsole/vpn/profile/1/status': { body: { active: true } },
                'GET /api/adminconsole/vpn/profile/1/status/5': { body: { active: false } },
                'PUT /api/adminconsole/vpn/profile/1/status/5': (request) => ({ body: request.body }),
                'GET /api/adminconsole/vpn/profile/status/5': { body: { up: true } }
            });
            const vpn = new VpnService(makeApi(mock), makeLogger());
            expect((await vpn.createProfile({ name: 'New' })).data.id).toBe(1);
            expect((await vpn.getProfile({ id: 1 })).data.name).toBe('VPN');
            expect((await vpn.getProfiles()).data).toEqual([{ id: 1 }]);
            await vpn.updateProfile({ id: 1, name: 'Edit' });
            await vpn.deleteProfile({ id: 1 });
            expect((await vpn.getProfileConfig({ id: 1 })).data).toEqual({ option: true });
            await vpn.uploadProfileConfig({ id: 1 }, new Blob(['cfg']));
            await vpn.uploadProfileConfigOption({ id: 1 }, 'cert', 'content');
            expect(mock.find('PUT', '/api/adminconsole/vpn/profile/1/config')[0].headers.get('Content-Type'))
                .toBe('application/octet-stream');
            await vpn.setVpnStatus({ id: 1 }, { active: true });
            expect((await vpn.getVpnStatus({ id: 1 })).data).toEqual({ active: true });
            expect((await vpn.getVpnDeviceStatus({ id: 1 }, 5)).data).toEqual({ active: false });
            await vpn.setVpnDeviceStatus({ id: 1 }, 5, true);
            expect((await vpn.getVpnStatusByDeviceId(5)).data).toEqual({ up: true });
            expect(vpn.updateCompletionStatus({ profile: {}, parsedOptions: null }).configurationComplete).toBe(false);
            expect(vpn.updateCompletionStatus({
                profile: {},
                parsedOptions: { requiredFiles: [{ option: 'cert', uploaded: false }] }
            }).configurationComplete).toBe(false);
            expect(vpn.updateCompletionStatus({
                profile: {},
                parsedOptions: { requiredFiles: [{ option: 'cert', uploaded: true }], validationErrors: [] }
            }).configurationComplete).toBe(true);
            expect(vpn.updateCompletionStatus({
                profile: {},
                requiredFileError: { cert: true },
                parsedOptions: { requiredFiles: [{ option: 'cert', uploaded: true }], validationErrors: ['bad'] }
            }).configurationComplete).toBe(false);
        });

        it('manages mobile VPN status, certificates and secure authenticated config downloads', async () => {
            const blob = new Blob(['ovpn-config'], { type: 'application/octet-stream' });
            const mock = createMockFetch({
                'POST /api/adminconsole/openvpn/status': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/openvpn/status': { body: {} },
                'GET /api/adminconsole/openvpn/status': { body: { isRunning: true } },
                'GET /api/adminconsole/openvpn/certificates': { body: ['a'] },
                'POST /api/adminconsole/openvpn/enable/1': { body: {} },
                'POST /api/adminconsole/openvpn/disable/1': { body: {} },
                'PUT /api/adminconsole/openvpn/privateNetworkAccess/1': (request) => ({ body: request.body }),
                'GET /api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=ANDROID': () => makeBlobResponse(blob, {
                    'Content-Type': 'application/octet-stream',
                    'Content-Disposition': 'attachment; filename="mobile.ovpn"'
                })
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = makeApi(mock, 'mobile-jwt');
            const download = new FileDownloadService(api, logger);
            const service = new VpnHomeService(api, notifications, logger, download);
            await service.startStopServer({ isRunning: true });
            expect(mock.find('POST', '/api/adminconsole/openvpn/status')[0].body).toEqual({ isRunning: true });
            await service.setStatus({ isRunning: false });
            await service.resetServer();
            expect((await service.loadStatus()).data).toEqual({ isRunning: true });
            expect((await service.loadCertificates()).data).toEqual(['a']);
            await service.enableDevice(1);
            await service.disableDevice(1);
            await service.setPrivateNetworkAccess(1, true);
            expect(service.getClientConfigDownloadPath(1, 'ANDROID'))
                .toBe('/api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=ANDROID');

            const createObjectURL = vi.fn(() => 'blob:ovpn');
            const revokeObjectURL = vi.fn();
            Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
            Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
            vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
            const filename = await service.downloadClientConfig(1, 'ANDROID');
            expect(filename).toBe('mobile.ovpn');
            const downloadRequest = mock.find('GET', '/api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=ANDROID')[0];
            expect(downloadRequest.headers.get('Authorization')).toBe('Bearer mobile-jwt');
            expect(downloadRequest.url).not.toContain('mobile-jwt');
            expect(mock.count('GET', '/api/adminconsole/openvpn/certificates/generateDownloadUrl/1/ANDROID'))
                .toBe(0);
            expect(notifications.items.length).toBe(0);
        });

        it('notifies about mobile VPN API failures', async () => {
            const mock = createMockFetch({}, { status: 500, body: 'failed' });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const service = new VpnHomeService(makeApi(mock), notifications, logger);
            const calls = [
                () => service.startStopServer({}),
                () => service.setStatus({}),
                () => service.resetServer(),
                () => service.loadStatus(),
                () => service.loadCertificates(),
                () => service.enableDevice(1),
                () => service.disableDevice(1),
                () => service.setPrivateNetworkAccess(1, true)
            ];
            for (const call of calls) {
                await expect(call()).rejects.toBeInstanceOf(ApiError);
            }
            expect(notifications.items.length).toBe(8);
            await expect(service.downloadClientConfig(1, 'LINUX')).rejects.toBe('download-not-supported');
        });

        it('polls connection tests, hostname tests, cancellation and result formatting', async () => {
            vi.useFakeTimers();
            let pollStatus = 'PENDING';
            let hostResult = true;
            const mock = createMockFetch({
                'POST /api/adminconsole/openvpn/test': { body: {} },
                'DELETE /api/adminconsole/openvpn/test': { body: {} },
                'GET /api/adminconsole/openvpn/test': () => ({ body: { state: pollStatus } }),
                'POST /api/adminconsole/openvpn/dns': () => ({ body: hostResult })
            });
            const notifications = new NotificationStore();
            const service = new VpnHomeService(makeApi(mock), notifications, makeLogger());

            const testPromise = service.doConnectionTest();
            await settlePromises();
            pollStatus = 'SUCCESS';
            await vi.advanceTimersByTimeAsync(1000);
            const result = await testPromise;
            expect(result.data.state).toBe('SUCCESS');
            expect(service.getConnectionTestResult({
                data: { state: 'FAILURE', udpMessagesSent: 2, udpMessagesReceived: 1, tcpMessagesSent: 3, tcpMessagesReceived: 0 },
                status: 400,
                msg: 'bad'
            })).toEqual({
                status: 400,
                msg: 'bad',
                data: 'UDP sent: 2, received: 1 / TCP sent: 3, received: 0'
            });
            expect(service.getConnectionTestResult({})).toEqual({ status: '-', msg: '-', data: {} });

            pollStatus = 'ERROR';
            const errorPromise = service.doConnectionTest();
            const errorExpectation = expect(errorPromise).rejects.toMatchObject({ data: { state: 'ERROR' } });
            await settlePromises();
            await vi.advanceTimersByTimeAsync(1000);
            await errorExpectation;

            pollStatus = 'PENDING';
            const cancelPromise = service.doConnectionTest();
            const cancelExpectation = expect(cancelPromise).rejects.toEqual({ customReason: 'CANCELED' });
            await settlePromises();
            service.cancelConnectionTest();
            await cancelExpectation;

            const timeoutPromise = service.doConnectionTest();
            const timeoutExpectation = expect(timeoutPromise).rejects.toBeDefined();
            await settlePromises();
            await vi.advanceTimersByTimeAsync(21000);
            await timeoutExpectation;
            await Promise.resolve();

            await expect(service.doHostnameTest()).resolves.toBeUndefined();
            hostResult = false;
            await expect(service.doHostnameTest()).rejects.toBe(false);
            mock.route('POST', '/api/adminconsole/openvpn/dns', { status: 500, body: 'failed' });
            await expect(service.doHostnameTest()).rejects.toBe(true);
            const hostCancel = service.doHostnameTest();
            const hostCancelExpectation = expect(hostCancel).rejects.toEqual({ customReason: 'CANCELED' });
            service.cancelHostNameTest();
            await hostCancelExpectation;
            service.stopAllTests();
        });

        it('maps Upnp ports and requests doctor diagnosis', async () => {
            const mock = createMockFetch({
                'PUT /api/adminconsole/upnpn/1194': { body: {} },
                'GET /api/adminconsole/doctor/diagnosis': { body: [{ tag: 'TEST', severity: 'FAILED_PROBE' }] }
            });
            const logger = makeLogger();
            const api = makeApi(mock);
            const upnp = new UpnpService(api, logger);
            await upnp.mapVpnPorts(1194);
            const doctor = new DoctorService(api, logger);
            expect((await doctor.runDiagnosis()).data).toEqual([{ tag: 'TEST', severity: 'FAILED_PROBE' }]);
            const failing = new UpnpService(makeApi(createMockFetch({}, { status: 500, body: 'failed' })), logger);
            await expect(failing.mapVpnPorts(1)).rejects.toBeInstanceOf(ApiError);
            const failingDoctor = new DoctorService(makeApi(createMockFetch({}, { status: 500, body: 'failed' })), logger);
            await expect(failingDoctor.runDiagnosis()).rejects.toBeInstanceOf(ApiError);
            expect(logger.error).toHaveBeenCalled();
        });
    });

    describe('Utility functions', () => {
        it('handles array, IP, date, duration, password and display-name helpers', () => {
            const items = [{ id: 2, name: 'b' }, { id: 1, name: 'a' }];
            expect(sortByProperty(items, 'id').map((i) => i.id)).toEqual([1, 2]);
            expect(sortByProperty([{ id: undefined }, { id: 1 }], 'id').map((i) => i.id)).toEqual([1, undefined]);
            expect(getItemBy(items, 'id', 1)).toEqual({ id: 1, name: 'a' });
            expect(getItemBy(undefined, 'id', 1)).toBeUndefined();
            expect(removeByProperty(items, { id: 1 } as any, 'id')).toEqual([{ id: 2, name: 'b' }]);
            expect(contains([1, 2], 2)).toBe(true);
            expect(contains(undefined, 2)).toBe(false);

            expect(ipv4ToNumber('192.168.3.10')).toBe(3232236298);
            expect(isIpv4Address('192.168.3.10')).toBe(true);
            expect(isIpv4Address('999.1.1.1')).toBe(false);
            expect(isIpv4Address('abc')).toBe(false);
            expect(isIpv6Address('fe80::1')).toBe(true);
            expect(isIpv6Address('192.168.3.10')).toBe(false);
            expect(sortIpAddresses(['fe80::1', '10.0.0.2', '192.168.3.2'])).toEqual(['10.0.0.2', '192.168.3.2', 'fe80::1']);
            expect(sortingKeyIpAddress('192.168.3.10')).toBe(ipv4ToNumber('192.168.3.10'));
            expect(sortingKeyIpAddress('fe80::1')).toBe(Number.MAX_SAFE_INTEGER);
            expect(sortingKeyIpAddress('')).toBe(0);

            const i18n = makeI18n();
            expect(formatLocaleDate(undefined, 'YYYY', i18n)).toBe('');
            expect(formatLocaleDate('invalid', 'YYYY', i18n)).toBe('');
            expect(formatLocaleDate('2026-12-18T10:00:00Z', 'YYYY-MM-DD', i18n)).toBe('2026-12-18');
            expect(formatLocaleDate('2026-12-18T10:00:00Z', 'SHARED.DATE.DATE_FORMAT', i18n)).toBe('12/18/2026');
            expect(formatRelativeTimestamp(0, 'en')).toBe('-');
            expect(formatRelativeTimestamp(Math.floor(Date.now() / 1000), 'en')).toBe('a few seconds ago');

            expect(calculateAge(undefined)).toBeUndefined();
            expect(calculateAge(new Date(Date.now() - 20 * 365.25 * 86400000).getTime())).toBeGreaterThanOrEqual(19);
            expect(displayHours(125)).toBe(2);
            expect(displayMinutes(125)).toBe(5);
            expect(formatDuration(0, i18n)).toBe(i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_NO_TIME'));
            expect(formatDuration(60, i18n)).toContain('1');
            expect(formatDuration(65, i18n)).toContain('5');
            expect(getContingentDayTranslationKey(3)).toBe('SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.PARENTAL_CONTROL_DAY_3');
            expect(getContingentDisplayTime(0, 'en')).toBe('0:00 am');
            expect(getContingentDisplayTime(12 * 60, 'en')).toBe('12:00 pm');
            expect(getContingentDisplayTime(13 * 60 + 5, 'en')).toBe('1:05 pm');
            expect(getContingentDisplayTime(23 * 60 + 59, 'en')).toBe('11:59 pm');
            expect(getContingentDisplayTime(23 * 60 + 59, 'de')).toBe('23:59');
            expect(passwordQuality('')).toMatchObject({ score: 0 });
            expect(passwordQuality('abc')).toMatchObject({ score: 1 });
            expect(passwordQuality('abcdefgh')).toMatchObject({ score: 2 });
            expect(passwordQuality('Abcdefgh1')).toMatchObject({ score: 3 });
            expect(passwordQuality('Abcdefgh1234!')).toMatchObject({ score: 5 });
            expect(getDeviceDisplayName({ name: 'Laptop' })).toBe('Laptop');
            expect(getDeviceDisplayName({ ipAddresses: ['10.0.0.2'], vendor: 'Acme' })).toBe('Acme (10.0.0.2)');
            expect(getDeviceDisplayName({ hardwareAddress: 'aa:bb' })).toBe('aa:bb');
            expect(getDeviceDisplayName({})).toBe('');
        });
    });
});

async function settlePromises(): Promise<void> {
    for (let i = 0; i < 10; i++) {
        await Promise.resolve();
    }
}
