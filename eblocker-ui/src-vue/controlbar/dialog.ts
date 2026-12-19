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
import type { ControlbarUser, VpnProfile } from './types';

export interface PinProvideDialogRequest {
    kind: 'pin-provide';
    user: ControlbarUser;
    mode: 'selectUser' | 'askForPin' | 'confirmLock';
    lockEnabled: boolean;
    users: ControlbarUser[];
    onOk: (user: ControlbarUser, pin?: string) => Promise<unknown> | unknown;
    onLock: () => Promise<unknown> | unknown;
    onCancel: () => void;
}

export interface PinChangeDialogRequest {
    kind: 'pin-change';
    module: ControlbarUser;
}

export interface TorActivationDialogRequest {
    kind: 'tor-activation';
    showWarnings: boolean;
}

export interface VpnActivationDialogRequest {
    kind: 'vpn-activation';
    profile: VpnProfile;
}

export interface CustomUserAgentDialogRequest {
    kind: 'custom-user-agent';
    customUserAgentSpec: string | undefined;
}

export interface PauseConfirmationDialogRequest {
    kind: 'pause-confirmation';
    doNotShowAgain: boolean;
    dashboardPauseUrl: string;
    preparePauseNavigation: () => string;
}

export interface MessageDialogRequest {
    kind: 'messages';
}

export type ControlbarDialogRequest =
    | PinProvideDialogRequest
    | PinChangeDialogRequest
    | TorActivationDialogRequest
    | VpnActivationDialogRequest
    | CustomUserAgentDialogRequest
    | PauseConfirmationDialogRequest
    | MessageDialogRequest;

export interface PendingDialog {
    request: ControlbarDialogRequest;
    resolve: (value: unknown) => void;
    reject: (reason?: unknown) => void;
}

export class ControlbarDialogController {
    readonly pending: ShallowRef<PendingDialog | undefined> = shallowRef<PendingDialog | undefined>(undefined);

    open<T>(request: ControlbarDialogRequest): Promise<T> {
        if (this.pending.value) {
            const previous = this.pending.value;
            this.pending.value = undefined;
            previous.reject(new Error('Dialog replaced'));
        }
        return new Promise<T>((resolve, reject) => {
            this.pending.value = {
                request,
                resolve: resolve as (value: unknown) => void,
                reject
            };
        });
    }

    resolve(value?: unknown): void {
        const pending = this.pending.value;
        if (!pending) {
            return;
        }
        this.pending.value = undefined;
        pending.resolve(value);
    }

    reject(reason?: unknown): void {
        const pending = this.pending.value;
        if (!pending) {
            return;
        }
        this.pending.value = undefined;
        pending.reject(reason);
    }

    cancelAll(reason?: unknown): void {
        this.reject(reason);
    }
}
