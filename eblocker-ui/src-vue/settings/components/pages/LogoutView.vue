<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;

onMounted(() => {
    ctx.logger.debug('Logout state will delete login data and redirect to AUTH.');
    ctx.security.logout();
    ctx.stopIdle();
    ctx.router.goToState('auth');
});
</script>

<template>
    <div class="settings-status-frame" aria-busy="true">
        <span class="eb-spinner" aria-hidden="true"></span>
    </div>
</template>
