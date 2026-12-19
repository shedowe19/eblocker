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
import type { Logger } from '../logger';

export interface ManagedService {
    start(interval?: number): void;
    stop(): void;
}

export interface DataServiceEntry {
    service: ManagedService;
    alwaysRunning?: boolean;
    interval: number;
    registeredComponents?: string[];
    running?: boolean;
}

const DATA_HANDLER_INTERVAL = 3000;

export class DataService {
    private readonly runningRef: Ref<boolean> = ref(false);
    private checkRegisteredComponentsInterval: ReturnType<typeof setInterval> | undefined;
    private readonly services: Record<string, DataServiceEntry>;

    constructor(
        private readonly logger: Logger,
        services: Record<string, DataServiceEntry>
    ) {
        this.services = services;
    }

    on(): void {
        this.logger.debug('Starting all services...');
        this.runningRef.value = true;
        if (this.checkRegisteredComponentsInterval === undefined) {
            this.maintainDataHandler();
            this.checkRegisteredComponentsInterval = setInterval(() => this.maintainDataHandler(), DATA_HANDLER_INTERVAL);
        }
    }

    off(): void {
        this.logger.debug('Stopping all services...');
        this.runningRef.value = false;
        if (this.checkRegisteredComponentsInterval !== undefined) {
            clearInterval(this.checkRegisteredComponentsInterval);
            this.checkRegisteredComponentsInterval = undefined;
        }
        Object.keys(this.services).forEach((name) => {
            const entry = this.services[name];
            if (entry.running) {
                this.logger.debug('Stopping service \'' + name + '\'...');
                entry.service.stop();
                entry.running = false;
            }
        });
    }

    isRunning(): boolean {
        return this.runningRef.value;
    }

    registerComponentAsServiceListener(component: string, serviceName: string): void {
        const entry = this.services[serviceName];
        if (!entry) {
            this.logger.warn('Unknown service for data listener \'' + serviceName + '\' in component ' + component);
            return;
        }
        if (!entry.registeredComponents) {
            entry.registeredComponents = [component];
        } else if (!entry.registeredComponents.includes(component)) {
            entry.registeredComponents.push(component);
        }
        if (this.runningRef.value) {
            this.maintainDataHandler();
        }
    }

    unregisterComponentAsServiceListener(component: string, serviceName: string): void {
        const entry = this.services[serviceName];
        if (!entry || !entry.registeredComponents) {
            return;
        }
        const index = entry.registeredComponents.indexOf(component);
        if (index > -1) {
            entry.registeredComponents.splice(index, 1);
            if (entry.registeredComponents.length === 0) {
                delete entry.registeredComponents;
            }
        }
        if (this.runningRef.value) {
            this.maintainDataHandler();
        }
    }

    private maintainDataHandler(): void {
        Object.keys(this.services).forEach((name) => {
            const entry = this.services[name];
            const hasComponents = Array.isArray(entry.registeredComponents) && entry.registeredComponents.length > 0;
            const shouldRun = this.runningRef.value && (hasComponents || entry.alwaysRunning === true);
            if (shouldRun) {
                if (!entry.running) {
                    this.logger.debug('Starting service \'' + name + '\'...');
                    entry.service.start(entry.interval);
                    entry.running = true;
                }
            } else if (entry.running) {
                this.logger.debug('Stopping service \'' + name + '\'...');
                entry.service.stop();
                entry.running = false;
            }
        });
    }
}
