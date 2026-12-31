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
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import { EVENTS } from '../../services/EventBus';
import type { CustomDomainFilter } from '../../types';
import DashboardCard from '../DashboardCard.vue';
import DomainBlocklistTable from '../DomainBlocklistTable.vue';

const props = defineProps<{ cardId: string; mode: 'blocklist' | 'passlist' }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const customDomainFilter = ref<CustomDomainFilter>(ctx.customDomainFilter.emptyFilter());
const user = ref<string | undefined>(undefined);
let updating = false;
let unsubSelected: (() => void) | undefined;
let unsubUpdated: (() => void) | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

async function loadCustomDomainFilter(): Promise<void> {
    try {
        const response = await ctx.customDomainFilter.getCustomDomainFilter(true);
        customDomainFilter.value = response.data || ctx.customDomainFilter.emptyFilter();
    } catch (e) {
        // handled by service logging
    }
    user.value = ctx.customDomainFilter.getUserName();
}

function syncCustomDomainFilterFromService(): void {
    customDomainFilter.value = {
        blacklistedDomains: (ctx.customDomainFilter.customDomainFilter.blacklistedDomains || []).slice(),
        whitelistedDomains: (ctx.customDomainFilter.customDomainFilter.whitelistedDomains || []).slice()
    };
}

async function updateBlocklist(domains: string[]): Promise<unknown> {
    updating = true;
    try {
        const response = await ctx.customDomainFilter.updateBlocklist(domains);
        syncCustomDomainFilterFromService();
        ctx.events.emit(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED);
        return response;
    } catch (reason) {
        ctx.logger.error('Failed to update custom domain filter blocklist', reason);
        throw reason;
    } finally {
        updating = false;
    }
}

async function updatePasslist(domains: string[]): Promise<unknown> {
    updating = true;
    try {
        const response = await ctx.customDomainFilter.updatePasslist(domains);
        syncCustomDomainFilterFromService();
        ctx.events.emit(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED);
        return response;
    } catch (reason) {
        ctx.logger.error('Failed to update custom domain filter passlist', reason);
        throw reason;
    } finally {
        updating = false;
    }
}

function reloadOnEvent(): void {
    void loadCustomDomainFilter();
}

onMounted(() => {
    void loadCustomDomainFilter();
    unsubSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, reloadOnEvent);
    unsubUpdated = ctx.events.on(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED, () => {
        if (!updating) {
            void loadCustomDomainFilter();
        }
    });
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard(props.mode === 'blocklist' ? 'DOMAIN_BLOCKLIST' : 'DOMAIN_PASSLIST');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (unsubSelected) {
        unsubSelected();
    }
    if (unsubUpdated) {
        unsubUpdated();
    }
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_list_black.svg"
        :card-title="t(mode === 'blocklist' ? 'DOMAIN_BLOCKLIST.CARD.TITLE' : 'DOMAIN_PASSLIST.CARD.TITLE')"
        :tooltip="mode === 'blocklist' ? 'DOMAIN_BLOCKLIST.CARD.TOOLTIP' : 'DOMAIN_PASSLIST.CARD.TOOLTIP'"
        :card-id="cardId"
    >
        <template #content>
            <div class="whitelist-dns-card">
                <DomainBlocklistTable
                    v-if="mode === 'blocklist'"
                    :domains="customDomainFilter.blacklistedDomains"
                    :user="user"
                    :placeholder="'DOMAIN_BLOCKLIST.CARD.TABLE.EMPTY_LIST'"
                    :on-update="updateBlocklist"
                />
                <DomainBlocklistTable
                    v-else
                    :domains="customDomainFilter.whitelistedDomains"
                    :user="user"
                    :placeholder="'DOMAIN_PASSLIST.CARD.TABLE.EMPTY_LIST'"
                    :on-update="updatePasslist"
                />
            </div>
        </template>
    </DashboardCard>
</template>
