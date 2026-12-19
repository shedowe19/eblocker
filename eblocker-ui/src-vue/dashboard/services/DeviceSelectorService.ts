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
import { shallowRef, type ShallowRef } from 'vue';
import type { Logger } from '../logger';
import type { DashboardDevice, DashboardRoute } from '../types';
import { getItemBy, sortByProperty } from '../utils/arrayUtils';
import type { DeviceService } from './DeviceService';
import { EVENTS, type EventBus } from './EventBus';
import type { DashboardSecurityService } from './SecurityService';

export class DeviceSelectorService {
    private localDevice: DashboardDevice | undefined;
    readonly selectedDevice: ShallowRef<DashboardDevice | undefined> = shallowRef(undefined);

    constructor(
        private readonly logger: Logger,
        private readonly deviceService: DeviceService,
        private readonly security: DashboardSecurityService,
        private readonly events: EventBus,
        private readonly getRoute: () => DashboardRoute,
        private readonly navigate: (path: string) => void
    ) {}

    isRemoteDevice(): boolean {
        const route = this.getRoute();
        return route.name === 'main' && route.deviceId !== undefined && route.deviceId !== '';
    }

    isLocalDevice(): boolean {
        return !this.isRemoteDevice();
    }

    getSelectedDevice(): DashboardDevice | undefined {
        return this.selectedDevice.value;
    }

    initSelectedDevice(device: DashboardDevice | undefined): void {
        this.localDevice = device;
        this.selectedDevice.value = device;
    }

    getLocalDevice(): DashboardDevice | undefined {
        return this.localDevice;
    }

    async getDevicesByName(): Promise<DashboardDevice[]> {
        const load = this.security.isLoggedInAsAdmin()
            ? () => this.deviceService.getAllDevices()
            : () => this.deviceService.getOperatingUserDevices();
        try {
            const response = await load();
            const devices = (response || []).filter((device) => !device.isEblocker);
            return sortByProperty(devices as unknown as Array<Record<string, unknown>>, 'name') as unknown as DashboardDevice[];
        } catch (reason) {
            this.logger.error('Failed: ' + JSON.stringify(reason));
            return [];
        }
    }

    goToLocalDevice(): void {
        this.selectedDevice.value = this.localDevice;
        const route = this.getRoute();
        if (!(route.name === 'main' && route.deviceId === undefined)) {
            this.navigate('main');
        }
        this.events.emit(EVENTS.DEVICE_SELECTED);
    }

    async goToDevice(deviceId: unknown): Promise<void> {
        if (this.localDevice !== undefined && String(this.localDevice.id) === String(deviceId)) {
            this.goToLocalDevice();
            return;
        }
        const devices = await this.getDevicesByName();
        const device = getItemBy(devices as unknown as Array<Record<string, unknown>>, 'id', deviceId) ||
            devices.find((candidate) => String(candidate.id) === String(deviceId));
        if (device) {
            this.selectedDevice.value = device as DashboardDevice;
            this.navigate('main/' + encodeURIComponent(String(device.id)));
            this.events.emit(EVENTS.DEVICE_SELECTED);
        } else {
            this.logger.error('No access to device ' + String(deviceId));
        }
    }

    async onDeviceUpdate(): Promise<void> {
        const selected = this.getSelectedDevice();
        if (!selected) {
            return;
        }
        this.logger.info('Device was updated. Reloading selected device...');
        const deviceId = selected.id;
        const devices = await this.getDevicesByName();
        const device = getItemBy(devices as unknown as Array<Record<string, unknown>>, 'id', deviceId) ||
            devices.find((candidate) => String(candidate.id) === String(deviceId));
        if (device) {
            this.selectedDevice.value = device as DashboardDevice;
            this.events.emit(EVENTS.DEVICE_UPDATED);
        } else {
            this.logger.error('No access to device ' + String(deviceId));
        }
    }
}
