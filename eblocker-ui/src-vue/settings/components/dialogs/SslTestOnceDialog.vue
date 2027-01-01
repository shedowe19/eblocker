<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import type { DialogEntry } from '../../dialog';
import {
    previewHasDeviceNoIp,
    previewWarningText,
    sslExceptionErrorText,
    type SslExceptionPreview,
    type SslPreviewRequest,
    type SslSuggestionDevice
} from '../../services/sslExceptions';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const host = computed(() => String(props.entry.props.host || ''));
const deviceNamesFromProps = computed<Record<string, string>>(() => {
    const result: Record<string, string> = {};
    const provided = props.entry.props.deviceNames;
    if (provided && typeof provided === 'object') {
        Object.keys(provided).forEach((key) => {
            result[key] = String((provided as Record<string, unknown>)[key]);
        });
    }
    return result;
});
const devices = computed<SslSuggestionDevice[]>(() => {
    const raw = props.entry.props.devices;
    if (!Array.isArray(raw)) {
        return [];
    }
    return raw.map((device: Record<string, unknown>) => ({
        id: String(device.id),
        name: String(device.name || device.displayName || device.id),
        sslEnabled: device.sslEnabled === true,
        sslRecordErrorsEnabled: device.sslRecordErrorsEnabled === true
    }));
});
const deviceNames = computed<Record<string, string>>(() => {
    const result: Record<string, string> = { ...deviceNamesFromProps.value };
    devices.value.forEach((device) => {
        result[device.id] = device.name || device.id;
    });
    return result;
});
const initialDuration = computed(() => {
    const requested = Number(props.entry.props.initialDuration);
    return requested === 5 || requested === 10 || requested === 15 ? requested : 10;
});
const durationOptions = [5, 10, 15];
const duration = ref<number>(initialDuration.value);
const scope = ref<'devices' | 'all'>(devices.value.length > 0 ? 'devices' : 'all');
const selectedIds = ref<string[]>(devices.value.map((device) => device.id));
const preview = ref<SslExceptionPreview | null>(null);
const previewLoading = ref(false);
const previewError = ref('');
const submitting = ref(false);
const submitError = ref('');
let previewSeq = 0;

const selectedNames = computed(() => {
    const names = selectedIds.value.map((id) => deviceNames.value[id] || id);
    return names.length > 0 ? names.join(', ') : i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.NO_DEVICE_SELECTED');
});
const deviceNoIpIds = computed(() => {
    if (scope.value !== 'devices' || !preview.value) {
        return [];
    }
    return previewHasDeviceNoIp(preview.value.warnings, selectedIds.value);
});
const perDeviceBlocked = computed(() => scope.value === 'devices' && deviceNoIpIds.value.length > 0);
const hasExistingTempConflict = computed(() => {
    if (!preview.value) {
        return false;
    }
    return preview.value.conflicts.some((conflict) => conflict && conflict.type === 'EXISTING_TEMP');
});
const warningTexts = computed(() => {
    if (!preview.value) {
        return [];
    }
    return preview.value.warnings.map((warning) => previewWarningText(i18n, warning, deviceNames.value));
});
const effectScopeText = computed(() => {
    if (scope.value === 'devices') {
        return selectedNames.value;
    }
    const affected = preview.value ? preview.value.affectedDevices : [];
    if (affected.length > 0) {
        return affected.map((device) => device.name || device.id).join(', ');
    }
    return i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_ALL_DEVICES');
});
const validationError = computed(() => {
    if (scope.value === 'devices' && selectedIds.value.length === 0) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.ERROR.DEVICE_REQUIRED');
    }
    return '';
});
const canSubmit = computed(() => !previewLoading.value && !submitting.value && !!preview.value
    && !previewError.value && !preview.value.blocked && !perDeviceBlocked.value
    && !hasExistingTempConflict.value && validationError.value === '');

function buildRequest(): SslPreviewRequest | null {
    if (scope.value === 'devices' && selectedIds.value.length === 0) {
        return null;
    }
    const request: SslPreviewRequest = {
        action: 'TEMP',
        host: host.value,
        durationMinutes: duration.value
    };
    if (scope.value === 'devices') {
        request.deviceIds = selectedIds.value.slice();
    }
    return request;
}

async function runPreview(): Promise<void> {
    const request = buildRequest();
    const seq = ++previewSeq;
    submitError.value = '';
    if (!request) {
        preview.value = null;
        previewError.value = '';
        previewLoading.value = false;
        return;
    }
    previewLoading.value = true;
    previewError.value = '';
    try {
        const result = await ctx.sslExceptions.preview(request);
        if (seq !== previewSeq) {
            return;
        }
        preview.value = result;
    } catch (error) {
        if (seq !== previewSeq) {
            return;
        }
        preview.value = null;
        previewError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.PREVIEW');
    } finally {
        if (seq === previewSeq) {
            previewLoading.value = false;
        }
    }
}

watch([scope, duration, () => selectedIds.value.slice().sort().join('|')], () => {
    if (!submitting.value) {
        void runPreview();
    }
}, { immediate: true });

function toggleDevice(id: string): void {
    if (submitting.value) {
        return;
    }
    if (selectedIds.value.indexOf(id) > -1) {
        selectedIds.value = selectedIds.value.filter((entry) => entry !== id);
    } else {
        selectedIds.value = [...selectedIds.value, id];
    }
}

async function submit(): Promise<void> {
    if (!canSubmit.value || submitting.value) {
        return;
    }
    submitting.value = true;
    submitError.value = '';
    const request: Record<string, unknown> = {
        host: host.value,
        durationMinutes: duration.value,
        source: 'ADMINCONSOLE'
    };
    if (scope.value === 'devices') {
        request.deviceIds = selectedIds.value.slice();
    }
    try {
        const result = await ctx.sslExceptions.createTemporary(request as {
            host: string;
            deviceIds?: string[] | null;
            durationMinutes?: number;
            source?: string;
        });
        resolve(props.entry, result);
    } catch (error) {
        submitError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.TEST_FAILED');
    } finally {
        submitting.value = false;
    }
}
</script>

<template>
    <DialogFrame
        :dialog-label="i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.DIALOG_ARIA')"
        dialog-class="settings-ssl-test-dialog"
        :dismissible="!submitting"
        @dismiss="cancel(entry)"
    >
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.TITLE', { host }) }}</h2>
            <div class="settings-dialog-content">
                <p class="ssl-test-copy">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.COPY_RETRY') }}</p>

                <fieldset class="ssl-test-fieldset" :disabled="submitting">
                    <legend>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.DURATION_LEGEND') }}</legend>
                    <div class="ssl-test-duration-options">
                        <label v-for="option in durationOptions" :key="option" class="settings-radio">
                            <input v-model.number="duration" type="radio" name="ssl-test-duration" :value="option" :disabled="submitting">
                            <span>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.DURATION_MINUTES', { minutes: option }) }}</span>
                        </label>
                    </div>
                </fieldset>

                <fieldset class="ssl-test-fieldset" :disabled="submitting">
                    <legend>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_LEGEND') }}</legend>
                    <label v-if="devices.length > 0" class="settings-radio">
                        <input v-model="scope" type="radio" name="ssl-test-scope" value="devices" :disabled="submitting">
                        <span>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_AFFECTED_DEVICES', { devices: selectedNames }) }}</span>
                    </label>
                    <div v-if="devices.length > 0 && scope === 'devices'" class="ssl-test-device-list">
                        <label v-for="device in devices" :key="device.id" class="settings-checkbox">
                            <input
                                type="checkbox"
                                :checked="selectedIds.indexOf(device.id) > -1"
                                :disabled="submitting"
                                :aria-label="device.name"
                                @change="toggleDevice(device.id)"
                            >
                            <span>{{ device.name }}</span>
                        </label>
                    </div>
                    <label class="settings-radio">
                        <input v-model="scope" type="radio" name="ssl-test-scope" value="all" :disabled="submitting">
                        <span>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_ALL_DEVICES') }}</span>
                    </label>
                    <p class="settings-info-text ssl-test-scope-hint">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_ALL_HINT') }}</p>
                </fieldset>

                <div v-if="previewLoading" class="ssl-test-preview-state" role="status">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.PREVIEW_LOADING') }}
                </div>
                <div v-else-if="previewError" class="ssl-test-preview-state ssl-test-preview-error" role="alert">
                    <p class="settings-field-error">{{ previewError }}</p>
                    <button type="button" class="eb-button eb-button-flat ssl-test-preview-retry" :disabled="previewLoading" @click="runPreview">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                    </button>
                </div>
                <div v-else-if="preview" class="ssl-test-preview-panel" data-ssl-test-preview>
                    <h3 class="ssl-test-subheading">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.EFFECT_HEADING') }}</h3>
                    <p class="ssl-test-effect">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.EFFECT_SUMMARY', {
                        host,
                        scope: effectScopeText,
                        minutes: duration
                    }) }}</p>
                    <p class="settings-muted ssl-test-effect-extra">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.EFFECT_STAYS') }}</p>
                    <details v-if="preview.effect" class="ssl-test-server-details">
                        <summary>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SERVER_DETAILS') }}</summary>
                        <p class="settings-muted ssl-test-server-effect">{{ preview.effect }}</p>
                    </details>
                    <p v-if="preview.blocked" class="settings-field-error ssl-test-blocked" role="alert">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.BLOCKED') }}
                    </p>
                    <div v-if="warningTexts.length > 0" class="settings-warning-banner ssl-test-warnings" role="status">
                        <div>
                            <strong>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.WARNINGS_HEADING') }}</strong>
                            <ul class="ssl-test-warning-list">
                                <li v-for="(warning, index) in warningTexts" :key="index">{{ warning }}</li>
                            </ul>
                        </div>
                    </div>
                    <p v-if="hasExistingTempConflict" class="settings-warning-text ssl-test-conflict" role="alert">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.EXISTING_TEMP_CONFLICT') }}
                    </p>
                    <p v-if="perDeviceBlocked" class="settings-field-error ssl-test-no-ip" role="alert">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.PER_DEVICE_NO_IP_BLOCKED') }}
                    </p>
                    <p v-if="validationError" class="settings-field-error ssl-test-validation" role="alert">{{ validationError }}</p>
                </div>
                <p v-if="submitError" class="settings-field-error ssl-test-submit-error" role="alert">{{ submitError }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="submitting" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary ssl-test-confirm" :disabled="!canSubmit">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.ACTION.START', { minutes: duration }) }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
