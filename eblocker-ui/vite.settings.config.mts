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
import { rmSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import vue from '@vitejs/plugin-vue';
import { defineConfig, type Plugin } from 'vite';
import { copySharedImages } from './vite.static-assets.mts';

const projectRoot = fileURLToPath(new URL('.', import.meta.url));
const appRoot = resolve(projectRoot, 'src-vue/settings');
const outDir = resolve(projectRoot, 'build/settings');

/*
 * Clean only the SPA's own output directory. Static assets shared by all
 * frontends (img/) and the other SPAs live next to it in build/ and must not
 * be removed by Vite (emptyOutDir is disabled below).
 */
function cleanOwnOutDir(directory: string): Plugin {
    return {
        name: 'eblocker-clean-own-outdir',
        apply: 'build',
        buildStart() {
            rmSync(directory, { recursive: true, force: true });
        }
    };
}

export default defineConfig({
    root: appRoot,
    base: './',
    publicDir: false,
    plugins: [
        vue({
            template: {
                // Images are served from the document root (/img/...) by the backend.
                transformAssetUrls: { includeAbsolute: false }
            }
        }),
        cleanOwnOutDir(outDir),
        copySharedImages(projectRoot)
    ],
    build: {
        outDir,
        emptyOutDir: false,
        assetsDir: 'assets',
        rolldownOptions: {
            input: resolve(appRoot, 'index.html')
        }
    }
});
