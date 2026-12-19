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
import { inject } from 'vue';
import { dashboardContextKey } from '../../context';
import type { DashboardCardModel } from '../../types';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string; card?: DashboardCardModel }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_widgets_black.svg"
        :card-title="card && card.sortingString ? t(card.sortingString, card.titleParam !== undefined ? { param: card.titleParam } : undefined) : cardId"
        :card-id="cardId"
    >
        <template #content>
            <div class="unknown-card">{{ card ? card.name : cardId }}</div>
        </template>
    </DashboardCard>
</template>
