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
import { inject } from 'vue';
import { settingsContextKey } from '../../context';
import type { DialogEntry } from '../../dialog';

export function useDialog() {
    const ctx = inject(settingsContextKey)!;
    return {
        ctx,
        i18n: ctx.i18n,
        resolve(entry: DialogEntry, value?: unknown): void {
            ctx.dialog.resolve(entry.id, value);
        },
        cancel(entry: DialogEntry, reason: unknown = 'cancel'): void {
            ctx.dialog.cancel(entry.id, reason);
        }
    };
}
