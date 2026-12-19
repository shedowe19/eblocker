<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { inject, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { WelcomeDialogRequest } from '../../dialog';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: WelcomeDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const neverAgain = ref(false);

const os = props.request.os;
const browser = props.request.browser;
const isMac = os === 'mac';
const isWin = os === 'windows';
const isIos = os === 'ios' && (browser === 'safari' || browser === 'firefox');
const isSafari = isIos && browser === 'safari';
const isFirefox = browser === 'firefox';
const isAndroid = os === 'android' && browser === 'firefox';
const isChrome = browser === 'chrome';
const matched = isMac || isWin || isIos || isAndroid || os === 'windows-phone';
const other = !matched;

function ok(): void {
    ctx.dialogController.resolve(neverAgain.value);
}
</script>

<template>
    <DialogFrame :dialog-label="t('DIALOGS.WELCOME.TITLE')" dialog-class="welcome-dialog" @dismiss="ok">
        <div class="dashboard-dialog-content welcome-content">
            <div class="welcome-header">
                <h2 class="hide-xs">{{ t('DIALOGS.WELCOME.TITLE') }}</h2>
                <h2 class="hide-gt-xs">{{ t('DIALOGS.WELCOME.TITLE_XS') }}</h2>
            </div>
            <div class="hide-xs welcome-paragraphs">
                <p>{{ t('DIALOGS.WELCOME.PAR_1') }}</p>
                <p>{{ t('DIALOGS.WELCOME.PAR_2') }}</p>
            </div>
            <hr>
            <div class="welcome-bookmark">
                <div v-if="!other">
                    <span class="hide-xs welcome-bookmark-title">{{ t('DIALOGS.WELCOME.BOOKMARK') }}</span>
                </div>
                <div v-if="isMac" class="welcome-instruction">
                    <span>{{ t('DIALOGS.WELCOME.PRESS') }}</span>
                    <img src="/img/AppleCmdSymbol200px.png" alt="Command key">
                    <span class="welcome-bold">{{ t('DIALOGS.WELCOME.MAC_OS') }}</span>
                </div>
                <div v-if="isIos" class="welcome-instruction-column">
                    <div class="welcome-instruction">
                        <span v-if="isSafari">{{ t('DIALOGS.WELCOME.IOS_SAFARI_PRE') }}</span>
                        <span v-if="isFirefox">{{ t('DIALOGS.WELCOME.IOS_FF_PRE') }}</span>
                        <img v-if="isSafari" src="/img/icons/icons8-upload.svg" alt="">
                        <img v-if="isFirefox" src="/img/icons/baseline-more_horiz.svg" alt="">
                        <span v-if="isSafari">{{ t('DIALOGS.WELCOME.IOS_SAFARI_POST') }}</span>
                        <span v-if="isFirefox">{{ t('DIALOGS.WELCOME.IOS_FF_POST') }}</span>
                    </div>
                    <div class="welcome-bold">
                        <span v-if="isSafari">{{ t('DIALOGS.WELCOME.IOS_SAFARI_ACTION') }}</span>
                        <span v-if="isFirefox">{{ t('DIALOGS.WELCOME.IOS_FF_ACTION') }}</span>
                    </div>
                </div>
                <div v-if="isWin" class="welcome-instruction">
                    <span>{{ t('DIALOGS.WELCOME.PRESS') }}</span>
                    <span class="welcome-bold">{{ t('DIALOGS.WELCOME.WIN') }}</span>
                </div>
                <div v-if="isAndroid" class="welcome-instruction-column">
                    <div class="welcome-instruction">
                        <span v-if="isChrome">{{ t('DIALOGS.WELCOME.ANDROID_CR_PRE') }}</span>
                        <span v-if="isFirefox">{{ t('DIALOGS.WELCOME.ANDROID_FF_PRE') }}</span>
                        <img src="/img/icons/baseline-more_vert.svg" alt="">
                        <span v-if="isChrome">{{ t('DIALOGS.WELCOME.ANDROID_CR_POST') }}</span>
                        <span v-if="isFirefox">{{ t('DIALOGS.WELCOME.ANDROID_FF_POST') }}</span>
                    </div>
                    <div class="welcome-bold">
                        <span v-if="isChrome">{{ t('DIALOGS.WELCOME.ANDROID_CR_ACTION') }}</span>
                        <img v-if="isFirefox" src="/img/icons/baseline-star_border.svg" alt="">
                    </div>
                </div>
                <div v-if="other" class="welcome-instruction welcome-bold">
                    <span>{{ t('DIALOGS.WELCOME.OTHER') }}</span>
                </div>
            </div>
            <hr>
            <label class="dashboard-checkbox-label">
                <input v-model="neverAgain" type="checkbox">
                <span>{{ t('DIALOGS.WELCOME.NEVER_AGAIN') }}</span>
            </label>
        </div>
        <div class="dashboard-dialog-actions welcome-actions">
            <button type="button" class="eb-button eb-button-primary" @click="ok">
                {{ t('DIALOGS.WELCOME.ACTION.OK') }}
            </button>
        </div>
    </DialogFrame>
</template>
