<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import { formatDiagnosticDateTime } from '../../../services/diagnosticTools';
import TorStatusDetails from '../../doctor/TorStatusDetails.vue';
import { useTorStatus } from '../../doctor/useTorStatus';
import { doctorTorHrefForStatistics } from '../../doctor/doctorContext';

const props = defineProps<{
    requestedContext: AnalysisContext;
    deviceFilter?: { supported?: boolean; requested?: string | null; applied?: boolean; partial?: boolean; reason?: string } | null;
    enabled?: boolean;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const filterSupported = computed(() => props.deviceFilter?.supported !== false);
const requestedDeviceId = computed(() => {
    const id = props.requestedContext.deviceId;
    return typeof id === 'string' && id.trim().length > 0 && filterSupported.value ? id.trim() : undefined;
});
const enabled = computed(() => props.enabled !== false);

const { status, loading, errorKey, refresh } = useTorStatus(requestedDeviceId, {
    enabled: () => enabled.value
});

const checkedAtText = computed(() => {
    if (!status.value?.checkedAt) {
        return '';
    }
    return formatDiagnosticDateTime(status.value.checkedAt, locale.value);
});

const torDoctorHref = computed(() => doctorTorHrefForStatistics(props.requestedContext));

function retry(): void {
    void refresh(true);
}
</script>

<template>
    <article class="config-frame settings-statistics-card statistics-tor-status-card" data-tor-status-card>
        <header class="settings-statistics-card-header">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_TITLE') }}</h4>
            <span v-if="checkedAtText" class="settings-info-text" data-tor-status-checked-at>
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_CHECKED_AT', { time: checkedAtText }) }}
            </span>
        </header>
        <p class="settings-info-text" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_SUBTITLE') }}
        </p>

        <div v-if="!enabled" class="settings-warning-banner" role="note" data-tor-status-gated>
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_GATED') }}
        </div>
        <div v-else-if="!filterSupported" class="settings-info-text" role="note" data-tor-status-unsupported>
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_UNSUPPORTED_FILTER') }}
        </div>
        <div v-else-if="!requestedDeviceId" class="settings-info-text" role="note" data-tor-status-select-device>
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_SELECT_DEVICE') }}
        </div>
        <template v-else>
            <div class="settings-inline-actions">
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="loading"
                    data-tor-status-refresh
                    @click="retry"
                >
                    {{ loading
                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_REFRESHING')
                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_REFRESH') }}
                </button>
                <a class="settings-orange-link" :href="torDoctorHref" data-tor-status-open-doctor>
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR_DOCTOR') }}
                </a>
            </div>

            <div v-if="loading && !status" class="settings-info-text" role="status" data-tor-status-loading>
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_LOADING') }}
            </div>
            <div v-else-if="errorKey && !status" class="settings-warning-banner" role="alert" data-tor-status-error>
                <p class="settings-field-error" data-tor-status-error-message>{{ i18n.t(errorKey) }}</p>
                <button type="button" class="eb-button eb-button-secondary" data-tor-status-retry @click="retry">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
                </button>
            </div>
            <template v-else-if="status">
                <div v-if="errorKey" class="settings-warning-banner" role="alert" data-tor-status-refresh-error>
                    <p class="settings-field-error">{{ i18n.t(errorKey) }}</p>
                    <button type="button" class="eb-button eb-button-secondary" data-tor-status-refresh-retry @click="retry">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
                    </button>
                </div>
                <TorStatusDetails :status="status" compact />
                <p v-if="props.deviceFilter?.partial || props.deviceFilter?.applied === false" class="settings-info-text" role="note" data-tor-status-filter-note>
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATUS_FILTER_NOTE') }}
                </p>
            </template>
        </template>
    </article>
</template>
