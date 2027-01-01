<script setup lang="ts">
import { inject, nextTick, onBeforeUnmount, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';

const props = defineProps<{
    open: boolean;
    toolName: string;
    deviceName: string;
    rangeText: string;
    paramsSummary?: string;
    privacyNote?: string;
    retentionNote?: string;
    starting?: boolean;
}>();

const emit = defineEmits<{
    (e: 'confirm'): void;
    (e: 'cancel'): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const dialogRef = ref<HTMLElement | null>(null);
const confirmRef = ref<HTMLButtonElement | null>(null);
let previousFocus: HTMLElement | null = null;

function focusable(): HTMLElement[] {
    const root = dialogRef.value;
    if (!root) {
        return [];
    }
    return Array.from(root.querySelectorAll<HTMLElement>(
        'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
    ));
}

function onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
        event.preventDefault();
        emit('cancel');
        return;
    }
    if (event.key !== 'Tab') {
        return;
    }
    const items = focusable();
    if (items.length === 0) {
        event.preventDefault();
        return;
    }
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement as HTMLElement | null;
    if (event.shiftKey) {
        if (active === first || !dialogRef.value?.contains(active)) {
            event.preventDefault();
            last.focus();
        }
    } else if (active === last) {
        event.preventDefault();
        first.focus();
    }
}

watch(() => props.open, (open) => {
    if (typeof document === 'undefined') {
        return;
    }
    if (open) {
        previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
        void nextTick(() => {
            confirmRef.value?.focus();
        });
    } else if (previousFocus) {
        const target = previousFocus;
        previousFocus = null;
        void nextTick(() => {
            if (target.isConnected) {
                target.focus();
            }
        });
    }
});

onBeforeUnmount(() => {
    if (previousFocus && previousFocus.isConnected) {
        previousFocus.focus();
    }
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
            class="doctor-dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="doctor-start-dialog-title"
            aria-describedby="doctor-start-dialog-description"
            data-doctor-start-dialog
            tabindex="-1"
            @keydown="onKeydown"
        >
            <h4 id="doctor-start-dialog-title">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_TITLE') }}</h4>
            <p id="doctor-start-dialog-description">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_TEXT') }}</p>
            <dl class="doctor-dialog-details">
                <div class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_TOOL') }}</dt>
                    <dd data-doctor-confirm-tool>{{ props.toolName }}</dd>
                </div>
                <div class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_DEVICE') }}</dt>
                    <dd data-doctor-confirm-device>{{ props.deviceName }}</dd>
                </div>
                <div class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_RANGE') }}</dt>
                    <dd data-doctor-confirm-range>{{ props.rangeText }}</dd>
                </div>
                <div v-if="props.paramsSummary" class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_PARAMS') }}</dt>
                    <dd data-doctor-confirm-params>{{ props.paramsSummary }}</dd>
                </div>
            </dl>
            <div class="doctor-dialog-privacy" role="note">
                <strong>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_PRIVACY_TITLE') }}</strong>
                <p data-doctor-confirm-privacy>{{ props.privacyNote || i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_PRIVACY_NOTE') }}</p>
                <p data-doctor-confirm-retention>{{ props.retentionNote || i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_RETENTION_NOTE') }}</p>
            </div>
            <p class="settings-info-text doctor-dialog-hint">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_CONFIRM_HINT') }}</p>
            <div class="doctor-dialog-actions">
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    data-doctor-confirm-cancel
                    @click="emit('cancel')"
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_CANCEL') }}
                </button>
                <button
                    ref="confirmRef"
                    type="button"
                    class="eb-button eb-button-primary"
                    data-doctor-confirm-start
                    :disabled="props.starting === true"
                    @click="emit('confirm')"
                >
                    {{ props.starting === true
                        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_STARTING')
                        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_CONFIRM') }}
                </button>
            </div>
        </div>
    </div>
</template>
