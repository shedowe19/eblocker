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
import type { RegistrationInfo } from '../../shared/types';
import type {
    ControlbarDevice,
    ControlbarEntryDescriptor,
    ControlbarEntryId,
    ControlbarUser,
    EffectiveUserProfile
} from '../types';

export interface MainEntryModel {
    userProfile: EffectiveUserProfile | undefined;
    operatingUser: ControlbarUser | undefined;
    assignedUser: ControlbarUser | undefined;
    registrationInfo: RegistrationInfo | undefined;
    hasProductKey(key: string): boolean;
    messagesCount: number;
}

export function buildEntries(model: MainEntryModel): ControlbarEntryDescriptor[] {
    // The controlbar is restricted if the user is a child:
    const restrictUser = Boolean(model.userProfile && model.userProfile.hidden) ||
        (model.operatingUser !== undefined && model.operatingUser.userRole === 'CHILD');

    const showOnlineTime = Boolean(model.userProfile &&
        (model.userProfile.controlmodeTime || model.userProfile.controlmodeMaxUsage));

    const registrationInfo = model.registrationInfo;

    const isRegistered = registrationInfo === undefined ||
        registrationInfo.isRegistered === undefined ||
        Boolean(registrationInfo.isRegistered);

    const isLicenseAboutToExpire = registrationInfo === undefined ||
        registrationInfo.licenseAboutToExpire === undefined ||
        Boolean(registrationInfo.licenseAboutToExpire);

    const noMessages = model.messagesCount <= 0;

    const allEntries: Array<ControlbarEntryDescriptor & { hide?: boolean; licensed: boolean }> = [
        { id: 'dashboard', name: 'Dashboard', licensed: true, maxWidth: 88 },
        {
            id: 'user',
            name: 'User',
            hide: Boolean(model.assignedUser && model.assignedUser.system),
            licensed: model.hasProductKey('FAM'),
            maxWidth: 88
        },
        {
            id: 'trackers',
            name: 'Trackers',
            hide: restrictUser,
            licensed: model.hasProductKey('PRO'),
            maxWidth: 88
        },
        {
            id: 'ads',
            name: 'Ads',
            hide: restrictUser,
            licensed: model.hasProductKey('PRO'),
            maxWidth: 88
        },
        {
            id: 'picker',
            name: 'Element Picker',
            hide: restrictUser,
            licensed: model.hasProductKey('PRO'),
            maxWidth: 100
        },
        {
            id: 'ipAnon',
            name: 'IP-Anon',
            hide: restrictUser,
            licensed: model.hasProductKey('BAS'),
            maxWidth: 143
        },
        {
            id: 'cloaking',
            name: 'Cloaking',
            hide: restrictUser,
            licensed: model.hasProductKey('PRO'),
            maxWidth: 105
        },
        {
            id: 'onlineTime',
            name: 'OnlineTime',
            hide: !showOnlineTime,
            licensed: model.hasProductKey('FAM'),
            maxWidth: 101
        },
        {
            id: 'pause',
            name: 'Pause',
            hide: restrictUser,
            licensed: model.hasProductKey('BAS'),
            maxWidth: 88
        },
        {
            id: 'messages',
            name: 'Messages',
            hide: restrictUser || noMessages,
            licensed: true,
            maxWidth: 92
        },
        {
            id: 'settings',
            name: 'Settings',
            hide: restrictUser,
            licensed: true,
            maxWidth: 101
        },
        {
            id: 'help',
            name: 'Help',
            licensed: true,
            maxWidth: 88
        },
        {
            id: 'activation',
            name: 'Activation',
            hide: restrictUser || isRegistered,
            licensed: true,
            maxWidth: 89
        },
        {
            id: 'renew',
            name: 'Renew',
            hide: restrictUser || !isLicenseAboutToExpire,
            licensed: true,
            noTruncation: true,
            maxWidth: 117
        }
    ];

    return allEntries
        .filter((entry) => !entry.hide && entry.licensed)
        .map((entry) => {
            const descriptor: ControlbarEntryDescriptor = {
                id: entry.id as ControlbarEntryId,
                name: entry.name,
                maxWidth: entry.maxWidth
            };
            if (entry.noTruncation) {
                descriptor.noTruncation = true;
            }
            return descriptor;
        });
}

export function isRestrictedUser(
    userProfile: EffectiveUserProfile | undefined,
    operatingUser: ControlbarUser | undefined
): boolean {
    return Boolean(userProfile && userProfile.hidden) ||
        (operatingUser !== undefined && operatingUser.userRole === 'CHILD');
}

export function isDeviceLocked(operatingUser: ControlbarUser | undefined): boolean {
    return operatingUser !== undefined && operatingUser.id === 2;
}

export function isUserEntryHidden(assignedUser: ControlbarUser | undefined): boolean {
    return Boolean(assignedUser && assignedUser.system);
}

export function deviceFromResponse(device: ControlbarDevice | undefined): ControlbarDevice {
    return device || {};
}
