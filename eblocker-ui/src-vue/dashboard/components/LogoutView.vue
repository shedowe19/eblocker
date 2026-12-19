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
import { inject, onBeforeUnmount, onMounted } from 'vue';
import { dashboardContextKey } from '../context';

const ctx = inject(dashboardContextKey)!;
let retryTimer: ReturnType<typeof setTimeout> | undefined;
let unmounted = false;

function logoutAdmin(): void {
    ctx.security.logoutAdmin().then(() => {
        if (unmounted) {
            return;
        }
        ctx.logger.warn('Admin was logged out. Returning to main state...');
        ctx.navigate('main');
    }, (reason) => {
        if (unmounted) {
            return;
        }
        ctx.logger.warn('Could not log out admin', reason);
        retryTimer = setTimeout(() => {
            retryTimer = undefined;
            logoutAdmin();
        }, 3000);
    });
}

onMounted(() => {
    ctx.logger.warn('Logout state initialized.');
    logoutAdmin();
});

onBeforeUnmount(() => {
    unmounted = true;
    if (retryTimer !== undefined) {
        clearTimeout(retryTimer);
        retryTimer = undefined;
    }
});
</script>

<template>
    <div class="logout-view">Logging out admin...</div>
</template>
