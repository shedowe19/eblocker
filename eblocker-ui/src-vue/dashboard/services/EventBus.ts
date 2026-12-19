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
export const EVENTS = {
    CUSTOM_DOMAIN_FILTER_UPDATED: 'CUSTOM_DOMAIN_FILTER_UPDATED',
    DEVICE_SELECTED: 'DEVICE_SELECTED',
    DEVICE_UPDATED: 'DEVICE_UPDATED'
} as const;

type Listener = () => void;

export class EventBus {
    private readonly listeners = new Map<string, Set<Listener>>();

    on(event: string, listener: Listener): () => void {
        let set = this.listeners.get(event);
        if (!set) {
            set = new Set();
            this.listeners.set(event, set);
        }
        set.add(listener);
        return () => {
            const current = this.listeners.get(event);
            if (current) {
                current.delete(listener);
                if (current.size === 0) {
                    this.listeners.delete(event);
                }
            }
        };
    }

    emit(event: string): void {
        const set = this.listeners.get(event);
        if (!set) {
            return;
        }
        set.forEach((listener) => listener());
    }
}
