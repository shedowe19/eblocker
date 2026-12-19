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

export const APP_CONTEXT = 'CONTROLBAR';

export const MAX_PIXEL_WHEN_TO_PAGINATE_CONTROLBAR = 130;
export const MAX_PIXEL_WHEN_TO_BREAK_PAGE = 250;
export const DASHBOARD_PAUSE_PATH = '/dashboard/#!/action/pause';

export const DEFAULT_SETTINGS = {
    country: 'DE',
    language: 'de',
    timezone: 'Europe/Berlin',
    clock24: true
} as const;
