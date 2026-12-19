<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const licenses = ref<Array<Record<string, any>>>([]);
const loading = ref(false);
let lastFeature: string | undefined;

function isValidLink(link: unknown): link is string {
    return typeof link === 'string' && /^https?:\/\//i.test(link);
}

function loadLicenses(): void {
    const active = ctx.router.getActiveState();
    if (!active || !active.requiredLicense) {
        return;
    }
    if (active.requiredLicense === lastFeature) {
        return;
    }
    lastFeature = active.requiredLicense;
    if (ctx.registration.isLocalMode()) {
        licenses.value = [];
        loading.value = false;
        return;
    }
    loading.value = true;
    ctx.upsell.getUpsellInfo(active.requiredLicense).then((response) => {
        const list = response.data && Array.isArray(response.data.upsellInfoList) ? response.data.upsellInfoList : [];
        licenses.value = list;
    }).catch((error) => {
        ctx.logger.error('Failed: Server responded with ', error);
    }).finally(() => {
        loading.value = false;
    });
}

onMounted(loadLicenses);
</script>

<template>
    <div class="settings-child-view">
        <div class="settings-license-upsell">
            <h2>{{ i18n.t('ADMINCONSOLE.NOT_LICENSED.TITLE') }}</h2>
            <p>{{ i18n.t('ADMINCONSOLE.NOT_LICENSED.UPGRADE_INTRO') }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.NOT_LICENSED.UPGRADE_TEXT') }}</p>
            <div v-if="loading" class="settings-spinner-box" role="status">
                <span class="eb-spinner" aria-hidden="true"></span>
            </div>
            <template v-else-if="licenses.length > 0">
                <div v-for="(license, index) in licenses" :key="index" class="config-frame settings-license-card">
                    <h3>{{ license.productName }}</h3>
                    <div class="settings-card-actions">
                        <a v-if="isValidLink(license.moreInfoLink)" class="eb-button eb-button-secondary"
                           :href="license.moreInfoLink" target="_blank" rel="noopener noreferrer">
                            {{ i18n.t('ADMINCONSOLE.NOT_LICENSED.ACTION.MORE_INFO') }}
                        </a>
                        <a v-if="isValidLink(license.buyNowLink)" class="eb-button eb-button-primary"
                           :href="license.buyNowLink" target="_blank" rel="noopener noreferrer">
                            {{ i18n.t('ADMINCONSOLE.NOT_LICENSED.ACTION.UPGRADE_NOW') }}
                        </a>
                    </div>
                </div>
            </template>
            <div v-else-if="!loading" class="config-frame settings-license-card">
                <h3>{{ i18n.t('ADMINCONSOLE.NOT_LICENSED.DEFAULT_PRODUCTNAME') }}</h3>
                <div class="settings-card-actions">
                    <a class="eb-button eb-button-secondary"
                       :href="i18n.t('ADMINCONSOLE.NOT_LICENSED.DEFAULT_MOREINFOLINK')"
                       target="_blank" rel="noopener noreferrer">
                        {{ i18n.t('ADMINCONSOLE.NOT_LICENSED.ACTION.MORE_INFO') }}
                    </a>
                </div>
            </div>
        </div>
    </div>
</template>
