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
import type { Component } from 'vue';
import type { DashboardCardModel } from '../types';
import CardAnon from './cards/CardAnon.vue';
import CardConnectionTest from './cards/CardConnectionTest.vue';
import CardConsole from './cards/CardConsole.vue';
import CardDeviceFirewall from './cards/CardDeviceFirewall.vue';
import CardDeviceStatus from './cards/CardDeviceStatus.vue';
import CardDomainBlocklist from './cards/CardDomainBlocklist.vue';
import CardFilter from './cards/CardFilter.vue';
import CardFilterStatistics from './cards/CardFilterStatistics.vue';
import CardFilterStatisticsTotal from './cards/CardFilterStatisticsTotal.vue';
import CardFragFinn from './cards/CardFragFinn.vue';
import CardIcon from './cards/CardIcon.vue';
import CardMessage from './cards/CardMessage.vue';
import CardMobile from './cards/CardMobile.vue';
import CardOnlineTime from './cards/CardOnlineTime.vue';
import CardPause from './cards/CardPause.vue';
import CardParentalControl from './cards/CardParentalControl.vue';
import CardSsl from './cards/CardSsl.vue';
import CardUnknown from './cards/CardUnknown.vue';
import CardUser from './cards/CardUser.vue';
import CardWhitelist from './cards/CardWhitelist.vue';

const props = defineProps<{ card: DashboardCardModel }>();

function componentFor(card: DashboardCardModel): Component {
    switch (card.name) {
        case 'ANONYMIZATION': return CardAnon;
        case 'BLOCKER_STATISTICS_TOTAL': return CardFilterStatisticsTotal;
        case 'CONNECTION_TEST': return CardConnectionTest;
        case 'CONSOLE': return CardConsole;
        case 'DEVICE_FIREWALL': return CardDeviceFirewall;
        case 'DEVICE_STATUS': return CardDeviceStatus;
        case 'DNS_STATISTICS': return CardFilterStatistics;
        case 'DOMAIN_BLOCKLIST':
        case 'DOMAIN_PASSLIST': return CardDomainBlocklist;
        case 'FILTER': return CardFilter;
        case 'FRAG_FINN': return CardFragFinn;
        case 'ICON': return CardIcon;
        case 'MESSAGE': return CardMessage;
        case 'MOBILE': return CardMobile;
        case 'ONLINE_TIME': return CardOnlineTime;
        case 'PAUSE': return CardPause;
        case 'PARENTAL_CONTROL': return CardParentalControl;
        case 'SSL': return CardSsl;
        case 'USER': return CardUser;
        case 'WHITELIST': return CardWhitelist;
        default: return CardUnknown;
    }
}

function propsFor(card: DashboardCardModel): Record<string, unknown> {
    if (card.name === 'PARENTAL_CONTROL') {
        return { userId: card.referencingUserId };
    }
    if (card.name === 'DOMAIN_BLOCKLIST') {
        return { mode: 'blocklist' };
    }
    if (card.name === 'DOMAIN_PASSLIST') {
        return { mode: 'passlist' };
    }
    if (componentFor(card) === CardUnknown) {
        return { card };
    }
    return {};
}
</script>

<template>
    <component
        :is="componentFor(card)"
        :card-id="String(card.id)"
        v-bind="propsFor(card)"
    />
</template>
