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
import { copyFileSync, cpSync, mkdirSync, rmSync } from 'node:fs';
import { resolve } from 'node:path';
import type { Plugin } from 'vite';

/*
 * Copy the shared static images to build/img and the early theme bootstrap
 * script to build/theme-init.js after every Vite build. Both are referenced
 * with root-relative URLs (/img/..., /theme-init.js) by all SPAs and are not
 * processed by Vite itself. theme-init.js must stay a classic same-origin
 * script because the CSP only allows script-src 'self' (no inline scripts).
 */
export function copySharedImages(projectRoot: string): Plugin {
    return {
        name: 'eblocker-copy-shared-images',
        apply: 'build',
        closeBundle() {
            const source = resolve(projectRoot, 'src/img');
            const buildRoot = resolve(projectRoot, 'build');
            const target = resolve(buildRoot, 'img');
            mkdirSync(buildRoot, { recursive: true });
            rmSync(target, { recursive: true, force: true });
            cpSync(source, target, { recursive: true });
            copyFileSync(
                resolve(projectRoot, 'src-vue/shared/theme-init.js'),
                resolve(buildRoot, 'theme-init.js')
            );
        }
    };
}
