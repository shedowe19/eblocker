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
import { toRef } from 'vue';
import type { ControlbarEntryDescriptor, ControlbarEntryId } from '../types';
import { useControlbarPagination } from '../composables/useControlbarPagination';
import AnonMenu from './AnonMenu.vue';
import CloakingMenu from './CloakingMenu.vue';
import FiltersMenu from './FiltersMenu.vue';
import MessagesEntry from './MessagesEntry.vue';
import OnlineTimeMenu from './OnlineTimeMenu.vue';
import PauseEntry from './PauseEntry.vue';
import PickerEntry from './PickerEntry.vue';
import SimpleEntry from './SimpleEntry.vue';
import UserMenu from './UserMenu.vue';

const props = defineProps<{ entries: ControlbarEntryDescriptor[] }>();

const {
    getCurrentPage,
    showPaginatorLeft,
    showPaginatorRight,
    nextPage,
    previousPage
} = useControlbarPagination(toRef(props, 'entries'));

function isSimpleEntry(id: ControlbarEntryId): id is 'dashboard' | 'settings' | 'help' | 'activation' | 'renew' {
    return id === 'dashboard' || id === 'settings' || id === 'help' ||
        id === 'activation' || id === 'renew';
}
</script>

<template>
    <div class="controlbar-frame">
        <div class="controlbar" role="toolbar" aria-label="eBlocker">
            <div class="controlbar-container">
                <button
                    type="button"
                    class="controlbar-navigation controlbar-navigation-left unselectable"
                    aria-label="Previous"
                    @click="previousPage"
                >
                    <img
                        v-if="showPaginatorLeft()"
                        src="/img/icons/ic_navigate_before.svg"
                        alt=""
                        aria-hidden="true"
                    >
                    <span v-else class="controlbar-navigation-placeholder"></span>
                </button>

                <div
                    v-for="entry in getCurrentPage()"
                    :key="entry.id"
                    class="controlbar-entry"
                    :class="{ 'restrict-width': !entry.noTruncation }"
                >
                    <SimpleEntry v-if="isSimpleEntry(entry.id)" :id="entry.id" />
                    <UserMenu v-else-if="entry.id === 'user'" />
                    <FiltersMenu v-else-if="entry.id === 'trackers'" kind="trackers" />
                    <FiltersMenu v-else-if="entry.id === 'ads'" kind="ads" />
                    <PickerEntry v-else-if="entry.id === 'picker'" />
                    <AnonMenu v-else-if="entry.id === 'ipAnon'" />
                    <CloakingMenu v-else-if="entry.id === 'cloaking'" />
                    <OnlineTimeMenu v-else-if="entry.id === 'onlineTime'" />
                    <PauseEntry v-else-if="entry.id === 'pause'" />
                    <MessagesEntry v-else-if="entry.id === 'messages'" />
                </div>

                <button
                    v-if="showPaginatorRight()"
                    type="button"
                    class="controlbar-navigation controlbar-navigation-right unselectable"
                    aria-label="Next"
                    @click="nextPage"
                >
                    <img src="/img/icons/ic_navigate_next.svg" alt="" aria-hidden="true">
                </button>
            </div>
        </div>
    </div>
</template>
