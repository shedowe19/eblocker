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
import { reactive } from 'vue';
import { postOverlayClose, type ParentWindowLike, type WindowLike } from '../../shared/utils/post-message';

export class ControlbarService {
    private readonly openDropdowns = reactive<Record<string, boolean>>({});
    private alertMessagesNotification = true;

    isDropdownOpen(): boolean;
    isDropdownOpen(bool: boolean, label: string): void;
    isDropdownOpen(bool: boolean): void;
    isDropdownOpen(bool?: boolean, label?: string): boolean | void {
        if (bool === undefined && label === undefined) {
            return this.anyOpen();
        }
        if (bool !== undefined && label !== undefined) {
            if (bool) {
                this.openDropdowns[label] = true;
            } else {
                delete this.openDropdowns[label];
            }
            return;
        }
        // Called with only bool=false: close all open dropdowns.
        Object.keys(this.openDropdowns).forEach((key) => {
            delete this.openDropdowns[key];
        });
    }

    isDropdownLabelOpen(label: string): boolean {
        return Boolean(this.openDropdowns[label]);
    }

    private anyOpen(): boolean {
        return Object.keys(this.openDropdowns).some((key) => this.openDropdowns[key]);
    }

    closeControlbar(icon?: 'left' | 'right'): void {
        if (typeof window === 'undefined') {
            return;
        }
        const win = window as unknown as WindowLike & {
            parent: { postMessage(message: unknown, targetOrigin: string): void };
        };
        postOverlayClose(win as ParentWindowLike, icon);
    }

    showAlertMessagesNotification(): boolean;
    showAlertMessagesNotification(bool: boolean): void;
    showAlertMessagesNotification(bool?: boolean): boolean | void {
        if (bool === undefined) {
            return this.alertMessagesNotification;
        }
        this.alertMessagesNotification = bool;
    }
}
