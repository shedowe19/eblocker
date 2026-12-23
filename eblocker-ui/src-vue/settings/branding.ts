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

/*
 * Single source for the fork's edition name and the modification date shown
 * in the EUPL 1.2 notice. Change the edition here to rename the fork in the
 * toolbar, About page, Legal page and inline help.
 */
export const BRANDING = {
    edition: 'Shedowe Edition',
    upstreamProduct: 'eBlockerOS',
    upstreamCompany: 'eBlocker Open Source GmbH',
    modifiedOn: {
        en: '23 December 2026',
        de: '23. Dezember 2026'
    }
} as const;

export type BrandingLanguage = keyof typeof BRANDING.modifiedOn;
