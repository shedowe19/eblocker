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
import type { InjectionKey } from 'vue';
import type { ApiClient } from '../shared/api/http';
import type { SecurityService } from '../shared/api/session';
import type { I18n } from '../shared/i18n';
import type { SystemService } from '../shared/services/system';
import type { SetupServices } from './services/setupServices';

export interface SetupContext {
    api: ApiClient;
    session: SecurityService;
    i18n: I18n;
    system: SystemService;
    services: SetupServices;
}

export const setupContextKey: InjectionKey<SetupContext> = Symbol('setupContext');
