<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

function resume(): void {
    ctx.router.goToState('auth');
}
</script>

<template>
    <div class="settings-status-frame">
        <div class="settings-status-view">
            <div class="settings-status-card">
                <header class="settings-card-header">
                    <h2>{{ i18n.t('ADMINCONSOLE.EXPIRED.CARD.TITLE') }}</h2>
                </header>
                <div class="settings-card-content">
                    <p>{{ i18n.t('ADMINCONSOLE.EXPIRED.CARD.TEXT') }}</p>
                </div>
                <footer class="settings-card-actions">
                    <button type="button" class="eb-button eb-button-primary" @click="resume">
                        {{ i18n.t('ADMINCONSOLE.EXPIRED.CARD.ACTION.RESUME') }}
                    </button>
                </footer>
            </div>
        </div>
    </div>
</template>
