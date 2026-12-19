<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" basis,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { inject } from 'vue';
import { setupContextKey } from '../context';

const ctx = inject(setupContextKey)!;
const t = ctx.i18n.t;

const emit = defineEmits<{ (e: 'resume'): void }>();
</script>

<template>
    <div class="setup-expired">
        <div class="setup-expired-card">
            <h2>{{ t('EXPIRED.CARD.TITLE') }}</h2>
            <div class="setup-expired-actions">
                <button type="button" class="eb-button eb-button-flat" @click="emit('resume')">
                    {{ t('EXPIRED.CARD.BUTTON.RESUME') }}
                </button>
            </div>
        </div>
    </div>
</template>
