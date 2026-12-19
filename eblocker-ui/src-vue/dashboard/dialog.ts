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
import type { DashboardUser } from './types';

export interface ConfirmationMessageKeys {
    title: string;
    text: string;
    okButton: string;
    cancelButton: string;
    undeletable?: string;
    undeletableNum?: number;
}

export interface ConfirmationDialogRequest {
    kind: 'confirmation';
    msgKeys: ConfirmationMessageKeys;
    subject?: unknown;
    okAction: (subject?: unknown) => Promise<unknown> | unknown;
    cancelAction: (subject?: unknown) => void;
}

export interface InformationMessageKeys {
    title?: string;
    text?: string;
    additionalText?: string;
    moreAdditionalText?: string;
    checkbox?: string;
    okButton: string;
}

export interface InformationDialogRequest {
    kind: 'information';
    msgKeys: InformationMessageKeys;
    subject?: unknown;
    checkbox?: boolean;
    okAction?: (subject: unknown, checkboxValue: boolean) => Promise<unknown> | unknown;
}

export interface PinModule extends DashboardUser {
    oldPin?: string;
    newPin?: string;
    newPinAgain?: string;
}

export interface ChangePinDialogRequest {
    kind: 'change-pin';
    module: PinModule;
}

export interface ProvidePinDialogRequest {
    kind: 'pin-provide';
    user: DashboardUser;
    users: DashboardUser[];
    mode: 'selectUser' | 'askForPin' | 'confirmLock';
    lockEnabled: boolean;
    onOk: (user: DashboardUser, pin?: string) => Promise<unknown> | unknown;
    onLock: () => Promise<unknown> | unknown;
    onCancel: () => void;
}

export interface AdminLoginDialogRequest {
    kind: 'admin-login';
    onOk: (deviceId: number) => void;
    onCancel: (isLoggedIn: boolean) => void;
}

export interface TorActivationDialogRequest {
    kind: 'tor-activation';
    showWarnings: boolean;
}

export interface WelcomeDialogRequest {
    kind: 'welcome';
    os: string;
    browser: string;
}

export type DashboardDialogRequest =
    | ConfirmationDialogRequest
    | InformationDialogRequest
    | ChangePinDialogRequest
    | ProvidePinDialogRequest
    | AdminLoginDialogRequest
    | TorActivationDialogRequest
    | WelcomeDialogRequest;

export interface PendingDialog {
    request: DashboardDialogRequest;
    resolve: (value: unknown) => void;
    reject: (reason?: unknown) => void;
}

export class DashboardDialogController {
    readonly pending: ShallowRef<PendingDialog | undefined> = shallowRef(undefined);

    open<T>(request: DashboardDialogRequest): Promise<T> {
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
