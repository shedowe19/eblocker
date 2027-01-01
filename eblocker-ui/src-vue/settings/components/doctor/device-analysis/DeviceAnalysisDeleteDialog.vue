<script setup lang="ts">
import { inject, ref } from 'vue';
import { settingsContextKey } from '../../../context';
import { useDoctorDialogFocus } from './useDoctorDialogFocus';

const props = defineProps<{
    open: boolean;
    busy?: boolean;
    errorKey?: string | null;
}>();

const emit = defineEmits<{
    (e: 'confirm'): void;
    (e: 'cancel'): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const dialogRef = ref<HTMLElement | null>(null);
const cancelRef = ref<HTMLButtonElement | null>(null);

const { onKeydown } = useDoctorDialogFocus({
    open: () => props.open,
    dialogRef,
    initialFocusRef: cancelRef,
    onEscape: () => emit('cancel')
});
</script>

<template>
    <div
        v-if="props.open"
        class="doctor-dialog-backdrop"
        @click.self="emit('cancel')"
    >
        <div
            ref="dialogRef"
            class="doctor-dialog device-analysis-delete-dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="device-analysis-delete-title"
            aria-describedby="device-analysis-delete-description"
            tabindex="-1"
            data-analysis-delete-dialog
            @keydown="onKeydown"
        >
            <h4 id="device-analysis-delete-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.DIALOG_TITLE') }}
            </h4>
            <p id="device-analysis-delete-description" data-analysis-delete-text>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.DIALOG_TEXT') }}
            </p>
            <p
                v-if="props.errorKey"
                class="settings-field-error"
                role="alert"
                data-analysis-delete-error
            >
                {{ i18n.t(props.errorKey) }}
            </p>
            <div class="doctor-dialog-actions">
                <button
                    ref="cancelRef"
                    type="button"
                    class="eb-button eb-button-secondary"
                    data-analysis-delete-cancel
                    :disabled="props.busy === true"
                    @click="emit('cancel')"
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.DIALOG_CANCEL') }}
                </button>
                <button
                    type="button"
                    class="eb-button eb-button-danger-outline"
                    data-analysis-delete-confirm
                    :disabled="props.busy === true"
                    @click="emit('confirm')"
                >
                    {{ props.busy === true
                        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.DIALOG_DELETING')
                        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.DIALOG_CONFIRM') }}
                </button>
            </div>
        </div>
    </div>
</template>
