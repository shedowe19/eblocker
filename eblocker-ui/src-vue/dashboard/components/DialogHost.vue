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
import { dashboardContextKey } from '../context';
import AdminLoginDialog from './dialogs/AdminLoginDialog.vue';
import ChangePinDialog from './dialogs/ChangePinDialog.vue';
import ConfirmationDialog from './dialogs/ConfirmationDialog.vue';
import InformationDialog from './dialogs/InformationDialog.vue';
import ProvidePinDialog from './dialogs/ProvidePinDialog.vue';
import TorActivationDialog from './dialogs/TorActivationDialog.vue';
import WelcomeDialog from './dialogs/WelcomeDialog.vue';

const ctx = inject(dashboardContextKey)!;
const request = computed(() => ctx.dialogController.pending.value ? ctx.dialogController.pending.value.request : undefined);
</script>

<template>
    <template v-if="request">
        <ConfirmationDialog v-if="request.kind === 'confirmation'" :request="request" />
        <InformationDialog v-else-if="request.kind === 'information'" :request="request" />
        <ProvidePinDialog v-else-if="request.kind === 'pin-provide'" :request="request" />
        <ChangePinDialog v-else-if="request.kind === 'change-pin'" :request="request" />
        <AdminLoginDialog v-else-if="request.kind === 'admin-login'" :request="request" />
        <TorActivationDialog v-else-if="request.kind === 'tor-activation'" :request="request" />
        <WelcomeDialog v-else-if="request.kind === 'welcome'" :request="request" />
    </template>
</template>
