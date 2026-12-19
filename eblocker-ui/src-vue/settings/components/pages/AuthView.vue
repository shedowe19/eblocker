<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
</script>

<template>
    <div class="settings-status-frame" aria-busy="true">
        <span v-if="!ctx.console.globalSpinner.value" class="eb-spinner" aria-hidden="true"></span>
    </div>
</template>
