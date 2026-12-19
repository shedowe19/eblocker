<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { formatLocaleDate } from '../../services/utils';
import { openPrintWindow } from '../../utils/print';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const step = ref(0);
const licenseKey = ref('FAMLFT-OPENSOURCE');
const emailAddress = ref('');
const isTosConfirmed = ref(false);
const tosLoading = ref(true);
const tosText = ref('');
const tosVersion = ref('');
const tosDate = ref<number | undefined>(undefined);
const backendErrorKey = ref('');
const processing = ref(false);
const confirmed = ref(false);
const confirmationMsgKeys = ref<Record<string, any> | undefined>(undefined);

const tosDateDisplay = computed(() => tosDate.value !== undefined
    ? formatLocaleDate(tosDate.value, 'ADMINCONSOLE.ACTIVATION.TAB.TOS.DATE_FORMAT', i18n)
    : '');
const isTosValid = computed(() => tosText.value.length > 0 && tosVersion.value.length > 0 && tosDate.value !== undefined);
const canContinueFromTos = computed(() => isTosConfirmed.value && isTosValid.value && !confirmed.value);

onMounted(async () => {
    tosLoading.value = true;
    try {
        const lang = i18n.locale.value;
        const tos = await ctx.tos.getTos(lang);
        tosText.value = tos.licenseText || '';
        tosVersion.value = tos.licenseVersion || '';
        tosDate.value = tos.licenseDate;
    } catch (e) {
        tosText.value = '';
    } finally {
        tosLoading.value = false;
    }
});

function errorDisplayKey(): string {
    if (!backendErrorKey.value) {
        return '';
    }
    const candidates = [
        'ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ERROR.ERROR_REGISTER_' + backendErrorKey.value,
        'ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ERROR.' + backendErrorKey.value
    ];
    for (const candidate of candidates) {
        if (i18n.has(candidate)) {
            return candidate;
        }
    }
    return 'ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ERROR.ERROR_REGISTER_DEFAULT';
}

function openPrintView(): void {
    openPrintWindow(i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.HEADING'), [{
        paragraphs: [tosText.value, i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.VERSION_TAG') + ' ' + tosVersion.value + ' - ' + tosDateDisplay.value]
    }]);
}

async function submit(): Promise<void> {
    if (!confirmed.value && (licenseKey.value.trim() === '')) {
        backendErrorKey.value = 'FILL_IN_ALL_FIELDS';
        return;
    }
    if (processing.value) {
        return;
    }
    processing.value = true;
    backendErrorKey.value = '';
    try {
        const result = await ctx.registration.register({
            emailAddress: emailAddress.value,
            licenseKey: licenseKey.value,
            confirmed: confirmed.value,
            tosVersion: tosVersion.value
        });
        const maybeResponse = result as { data?: Record<string, any> };
        if (maybeResponse && maybeResponse.data && maybeResponse.data.needsConfirmation) {
            confirmationMsgKeys.value = maybeResponse.data.confirmationMsgKeys;
            confirmed.value = true;
            step.value = 2;
        } else {
            resolve(props.entry, result);
        }
    } catch (errorKey) {
        backendErrorKey.value = typeof errorKey === 'string' ? errorKey : 'REGISTRATION_NOT_POSSIBLE';
        confirmed.value = false;
        step.value = 1;
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TITLE')" dialog-class="settings-license-dialog" @dismiss="cancel(entry)">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TITLE') }}</h2>
            <div class="settings-dialog-tabs" role="tablist">
                <span class="settings-dialog-tab" :class="{ active: step === 0 }">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.TOS.LABEL') }}</span>
                <span class="settings-dialog-tab" :class="{ active: step === 1 }">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.ACTIVATE.LABEL') }}</span>
                <span v-if="confirmed" class="settings-dialog-tab" :class="{ active: step === 2 }">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.CONFIRM.LABEL') }}</span>
            </div>
            <div class="settings-dialog-content">
                <template v-if="step === 0">
                    <div class="settings-dialog-inline-actions">
                        <button type="button" class="eb-button eb-button-secondary" :disabled="tosLoading || !isTosValid" @click="openPrintView">
                            {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.OPEN_IN_NEW_WINDOW') }}
                        </button>
                    </div>
                    <div v-if="tosLoading" class="settings-spinner-box"><span class="eb-spinner" aria-hidden="true"></span></div>
                    <template v-else>
                        <pre class="settings-eula-text">{{ tosText }}</pre>
                        <p>
                            {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.TOS.VERSION_TAG') }} {{ tosVersion }}
                            {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.TOS.SEPARATOR') }} {{ tosDateDisplay }}
                        </p>
                    </template>
                    <label class="settings-checkbox">
                        <input v-model="isTosConfirmed" type="checkbox" :disabled="!isTosValid">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.TOS.AGREE_TEXT') }}</span>
                    </label>
                </template>
                <template v-else-if="step === 1">
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.ACTIVATE.TEXT1') }}</p>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.ACTIVATE.LICENSE_KEY_LABEL') }}</span>
                        <input v-model="licenseKey" class="settings-input" type="text" maxlength="50" required>
                    </label>
                    <p v-if="backendErrorKey" class="settings-field-error" role="alert">{{ i18n.t(errorDisplayKey()) }}</p>
                </template>
                <template v-else>
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.CONFIRM.CONFIRM') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.TAB.CONFIRM.TEXT2') }}</p>
                    <ul v-if="confirmationMsgKeys">
                        <li v-for="(value, key) in confirmationMsgKeys" :key="key">{{ i18n.t(String(value)) }}</li>
                    </ul>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <template v-if="step === 0">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="!canContinueFromTos" @click="step = 1">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.CONTINUE') }}
                    </button>
                </template>
                <template v-else-if="step === 1">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="step = 0">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.BACK') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="processing" @click="submit">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.OK') }}
                    </button>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="step = 1">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.BACK') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="processing" @click="submit">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.CONFIRM') }}
                    </button>
                </template>
            </div>
        </div>
    </DialogFrame>
</template>
