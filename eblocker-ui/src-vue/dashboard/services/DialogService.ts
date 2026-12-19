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
import type { DashboardDialogController, InformationMessageKeys, PinModule } from '../dialog';
import type { DashboardUser } from '../types';

export type DialogAction<T = unknown> = (subject?: T) => Promise<unknown> | unknown;

export class DialogService {
    constructor(private readonly dialog: DashboardDialogController) {}

    confirmationDialog(
        _event: unknown,
        msgKeyTitle: string,
        msgKeyText: string,
        msgKeyOkButton: string,
        msgKeyCancelButton: string,
        subject: unknown,
        okCallback: DialogAction,
        cancelCallback?: DialogAction
    ): Promise<unknown> {
        return this.dialog.open({
            kind: 'confirmation',
            msgKeys: {
                title: msgKeyTitle,
                text: msgKeyText,
                okButton: msgKeyOkButton,
                cancelButton: msgKeyCancelButton
            },
            subject,
            okAction: okCallback,
            cancelAction: (reason?: unknown) => {
                if (cancelCallback) {
                    cancelCallback(reason);
                }
            }
        }).then((response) => response, (reason) => reason);
    }

    mobileRevokeCertificate(
        event: unknown,
        subject: unknown,
        okCallback: DialogAction,
        cancelCallback?: DialogAction
    ): Promise<unknown> {
        return this.confirmationDialog(
            event,
            'MOBILE.CARD.REVOKE_CONFIRM_DIALOG.TITLE',
            'MOBILE.CARD.REVOKE_CONFIRM_DIALOG.TEXT',
            'MOBILE.CARD.ACTION.CONFIRM_REVOKE',
            'MOBILE.CARD.ACTION.CANCEL_REVOKE',
            subject,
            okCallback,
            cancelCallback
        );
    }

    userChangePin(operatingUser: DashboardUser): Promise<unknown> {
        return this.dialog.open({
            kind: 'change-pin',
            module: operatingUser as PinModule
        }).then((response) => response, (reason) => reason);
    }

    userProvidePin(
        user: DashboardUser,
        lockEnabled: boolean,
        mode: 'askForPin' | 'selectUser' | 'confirmLock',
        onOk: (user: DashboardUser, pin?: string) => Promise<unknown> | unknown,
        onLock: () => Promise<unknown> | unknown,
        users?: DashboardUser[]
    ): Promise<unknown> {
        return this.dialog.open({
            kind: 'pin-provide',
            user,
            mode,
            lockEnabled,
            users: users || [],
            onOk,
            onLock,
            onCancel: () => undefined
        }).then((response) => response, (reason) => reason);
    }

    adminLogin(onOk: (deviceId: number) => void, onCancel: (isLoggedIn: boolean) => void): Promise<unknown> {
        return this.dialog.open({
            kind: 'admin-login',
            onOk,
            onCancel
        }).then((response) => response, (reason) => reason);
    }

    dnsFilterChangeInfo(
        _event: unknown,
        okAction: (device: unknown, checkboxValue: boolean) => Promise<unknown> | unknown,
        device: unknown
    ): Promise<unknown> {
        const msgKeys: InformationMessageKeys = {
            title: 'SHARED.DIALOG.DNS_FILTER_CHANGE.TITLE',
            text: 'SHARED.DIALOG.DNS_FILTER_CHANGE.TEXT',
            checkbox: 'SHARED.DIALOG.DNS_FILTER_CHANGE.ACTION.DO_NOT_SHOW_AGAIN',
            okButton: 'SHARED.DIALOG.DNS_FILTER_CHANGE.ACTION.OK'
        };
        return this.dialog.open({
            kind: 'information',
            msgKeys,
            subject: device,
            checkbox: true,
            okAction: (subject, checkboxValue) => okAction(subject, checkboxValue)
        });
    }

    showTorActivationDialog(showWarnings: boolean, _event?: unknown): Promise<boolean> {
        return this.dialog.open<boolean>({
            kind: 'tor-activation',
            showWarnings
        });
    }

    welcome(os: string, browser: string): Promise<boolean> {
        return this.dialog.open<boolean>({
            kind: 'welcome',
            os,
            browser
        });
    }

    closeMobileWizard(event: unknown, ok: DialogAction): Promise<unknown> {
        return this.confirmationDialog(
            event,
            'WIZARD.MOBILE.DIALOG.TITLE',
            'WIZARD.MOBILE.DIALOG.TEXT',
            'WIZARD.MOBILE.DIALOG.CONFIRM',
            'WIZARD.MOBILE.DIALOG.CANCEL',
            undefined,
            ok,
            () => undefined
        );
    }

    confirmPauseAndContinue(event: unknown, okCallback: DialogAction): Promise<unknown> {
        return this.confirmationDialog(
            event,
            'SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.PAUSE_AND_CONTINUE.TITLE',
            'SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.PAUSE_AND_CONTINUE.TEXT',
            'SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.PAUSE_AND_CONTINUE.BUTTON_OK',
            'SQUID_BLOCKER.BLOCKED_ADS_TRACKERS.PAUSE_AND_CONTINUE.BUTTON_CANCEL',
            {},
            okCallback,
            () => undefined
        );
    }
}
