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
import { computed, inject } from 'vue';
import { controlbarContextKey } from '../../context';
import CustomUserAgentDialog from './CustomUserAgentDialog.vue';
import MessageDialog from './MessageDialog.vue';
import PauseConfirmationDialog from './PauseConfirmationDialog.vue';
import PinChangeDialog from './PinChangeDialog.vue';
import PinProvideDialog from './PinProvideDialog.vue';
import TorActivationDialog from './TorActivationDialog.vue';
import VpnActivationDialog from './VpnActivationDialog.vue';

const ctx = inject(controlbarContextKey)!;
const request = computed(() => ctx.dialog.pending.value ? ctx.dialog.pending.value.request : undefined);
</script>

<template>
    <template v-if="request">
        <PinProvideDialog
            v-if="request.kind === 'pin-provide'"
            :user="request.user"
            :mode="request.mode"
            :lock-enabled="request.lockEnabled"
            :users="request.users"
            :on-ok="request.onOk"
            :on-lock="request.onLock"
            :on-cancel="request.onCancel"
        />
        <PinChangeDialog
            v-else-if="request.kind === 'pin-change'"
            :module="request.module"
        />
        <TorActivationDialog
            v-else-if="request.kind === 'tor-activation'"
            :show-warnings="request.showWarnings"
        />
        <VpnActivationDialog
            v-else-if="request.kind === 'vpn-activation'"
            :profile="request.profile"
        />
        <CustomUserAgentDialog
            v-else-if="request.kind === 'custom-user-agent'"
            :custom-user-agent-spec="request.customUserAgentSpec"
        />
        <PauseConfirmationDialog
            v-else-if="request.kind === 'pause-confirmation'"
            :do-not-show-again="request.doNotShowAgain"
            :dashboard-pause-url="request.dashboardPauseUrl"
            :prepare-pause-navigation="request.preparePauseNavigation"
        />
        <MessageDialog
            v-else-if="request.kind === 'messages'"
        />
    </template>
</template>
