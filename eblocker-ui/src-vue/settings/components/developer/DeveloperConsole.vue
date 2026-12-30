<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { Terminal } from '@xterm/xterm';
import { FitAddon } from '@xterm/addon-fit';
import '@xterm/xterm/css/xterm.css';
import { settingsContextKey } from '../../context';
import {
    buildDeveloperConsoleWebSocketUrl,
    developerErrorKey,
    type DeveloperConsoleTicket
} from '../../services/developer';

type ConsoleStatus = 'connecting' | 'connected' | 'closed' | 'error';

const STATUS_KEYS: Record<ConsoleStatus, string> = {
    connecting: 'ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CONNECTING',
    connected: 'ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CONNECTED',
    closed: 'ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CLOSED',
    error: 'ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_ERROR'
};

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const emit = defineEmits<{ (e: 'close'): void }>();

const status = ref<ConsoleStatus>('connecting');
const errorKey = ref('');
const terminalHost = ref<HTMLDivElement | null>(null);
const statusLabel = computed(() => i18n.t(STATUS_KEYS[status.value]));

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

let terminal: Terminal | undefined;
let fitAddon: FitAddon | undefined;
let socket: WebSocket | undefined;
let dataSubscription: { dispose(): void } | undefined;
let sessionToken = 0;
let unmounted = false;

function safeFit(): void {
    if (!fitAddon) {
        return;
    }
    try {
        fitAddon.fit();
    } catch (error) {
        // Fitting can fail while the terminal container is hidden or has no size.
    }
}

function isSocketOpen(candidate: WebSocket): boolean {
    return candidate.readyState === undefined || candidate.readyState === 1;
}

function teardownConnection(): void {
    if (dataSubscription) {
        try {
            dataSubscription.dispose();
        } catch (error) {
            // ignore
        }
        dataSubscription = undefined;
    }
    const currentSocket = socket;
    socket = undefined;
    if (currentSocket) {
        currentSocket.onopen = null;
        currentSocket.onmessage = null;
        currentSocket.onerror = null;
        currentSocket.onclose = null;
        try {
            if (currentSocket.readyState !== 3) {
                currentSocket.close();
            }
        } catch (error) {
            // ignore
        }
    }
    if (terminal) {
        try {
            terminal.dispose();
        } catch (error) {
            // ignore
        }
        terminal = undefined;
    }
    fitAddon = undefined;
}

function createTerminal(): void {
    const host = terminalHost.value;
    if (!host) {
        return;
    }
    const term = new Terminal({
        cursorBlink: true,
        fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace',
        fontSize: 14,
        scrollback: 1000
    });
    const fit = new FitAddon();
    term.loadAddon(fit);
    term.open(host);
    terminal = term;
    fitAddon = fit;
    dataSubscription = term.onData((data: string) => {
        sendTerminalInput(data);
    });
    safeFit();
}

function sendTerminalInput(data: string): void {
    if (unmounted || !socket || data.length === 0) {
        return;
    }
    if (!isSocketOpen(socket)) {
        return;
    }
    try {
        socket.send(new Uint8Array(textEncoder.encode(data)));
    } catch (error) {
        // Ignore send failures on a closing socket; the close handler updates the state.
    }
}

function isArrayBufferValue(value: unknown): value is ArrayBuffer {
    return value !== null && typeof value === 'object'
        && Object.prototype.toString.call(value) === '[object ArrayBuffer]';
}

function isBlobValue(value: unknown): value is Blob {
    return value !== null && typeof value === 'object'
        && (Object.prototype.toString.call(value) === '[object Blob]'
            || Object.prototype.toString.call(value) === '[object File]');
}

async function handleSocketMessage(data: unknown): Promise<void> {
    if (unmounted) {
        return;
    }
    let text: string | undefined;
    if (typeof data === 'string') {
        text = data;
    } else if (isArrayBufferValue(data)) {
        text = textDecoder.decode(new Uint8Array(data), { stream: true });
    } else if (ArrayBuffer.isView(data)) {
        text = textDecoder.decode(
            new Uint8Array(data.buffer, data.byteOffset, data.byteLength),
            { stream: true }
        );
    } else if (isBlobValue(data)) {
        try {
            const buffer = await data.arrayBuffer();
            if (unmounted) {
                return;
            }
            text = textDecoder.decode(new Uint8Array(buffer), { stream: true });
        } catch (error) {
            return;
        }
    }
    if (text !== undefined && text.length > 0 && !unmounted && terminal) {
        terminal.write(text);
    }
}

function openSocket(ticket: string, attempt: number): void {
    let ws: WebSocket;
    try {
        ws = new WebSocket(buildDeveloperConsoleWebSocketUrl(ticket));
    } catch (error) {
        status.value = 'error';
        errorKey.value = 'ADMINCONSOLE.DEVELOPER.CONSOLE.CONNECTION_ERROR';
        return;
    }
    socket = ws;
    ws.binaryType = 'arraybuffer';
    ws.onopen = () => {
        if (unmounted || attempt !== sessionToken || socket !== ws) {
            return;
        }
        status.value = 'connected';
        safeFit();
        try {
            terminal?.focus();
        } catch (error) {
            // ignore focus errors
        }
    };
    ws.onmessage = (event: MessageEvent) => {
        if (unmounted || attempt !== sessionToken || socket !== ws) {
            return;
        }
        void handleSocketMessage(event.data);
    };
    ws.onerror = () => {
        if (unmounted || attempt !== sessionToken || socket !== ws) {
            return;
        }
        status.value = 'error';
        errorKey.value = 'ADMINCONSOLE.DEVELOPER.CONSOLE.CONNECTION_ERROR';
    };
    ws.onclose = () => {
        if (unmounted || attempt !== sessionToken || socket !== ws) {
            return;
        }
        socket = undefined;
        status.value = 'closed';
    };
}

function extractTicket(response: unknown): string {
    const responseRecord = response && typeof response === 'object' ? response as Record<string, unknown> : {};
    const payload = responseRecord.data !== undefined ? responseRecord.data : responseRecord;
    const record = payload && typeof payload === 'object' ? payload as Partial<DeveloperConsoleTicket> : {};
    return typeof record.ticket === 'string' ? record.ticket : '';
}

async function connect(): Promise<void> {
    if (unmounted) {
        return;
    }
    const attempt = ++sessionToken;
    teardownConnection();
    status.value = 'connecting';
    errorKey.value = '';
    try {
        const response = await ctx.developer.getConsoleTicket();
        if (unmounted || attempt !== sessionToken) {
            return;
        }
        const ticket = extractTicket(response);
        if (ticket.length === 0) {
            throw 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_RESPONSE';
        }
        createTerminal();
        openSocket(ticket, attempt);
    } catch (error) {
        if (unmounted || attempt !== sessionToken) {
            return;
        }
        status.value = 'error';
        errorKey.value = developerErrorKey(error);
    }
}

function reconnect(): void {
    void connect();
}

function closeConsole(): void {
    sessionToken++;
    teardownConnection();
    status.value = 'closed';
    errorKey.value = '';
    emit('close');
}

function onBeforeUnload(event: BeforeUnloadEvent): void {
    event.preventDefault();
    event.returnValue = '';
}

function onWindowResize(): void {
    if (terminal) {
        safeFit();
    }
}

onMounted(() => {
    window.addEventListener('beforeunload', onBeforeUnload);
    window.addEventListener('resize', onWindowResize);
    void connect();
});

onBeforeUnmount(() => {
    unmounted = true;
    sessionToken++;
    teardownConnection();
    window.removeEventListener('beforeunload', onBeforeUnload);
    window.removeEventListener('resize', onWindowResize);
});
</script>

<template>
    <div class="settings-developer-console" :data-status="status">
        <div class="settings-developer-console-header">
            <div class="settings-developer-console-heading">
                <h3>{{ i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.TITLE') }}</h3>
            </div>
            <div class="settings-inline-actions settings-developer-console-actions">
                <button
                    type="button"
                    class="eb-button"
                    :disabled="status === 'connecting'"
                    @click="reconnect"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.RECONNECT') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" @click="closeConsole">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.CLOSE') }}
                </button>
            </div>
        </div>

        <div class="settings-warning-banner settings-developer-console-warning" role="note">
            <div>
                <p class="settings-developer-console-banner-line">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.LOGIN_HINT') }}
                </p>
                <p class="settings-developer-console-banner-line">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.LEAVE_WARNING') }}
                </p>
            </div>
        </div>

        <p
            class="settings-developer-console-status"
            :class="'is-' + status"
            role="status"
            aria-live="polite"
        >
            {{ statusLabel }}
        </p>
        <p
            v-if="errorKey"
            class="settings-field-error settings-developer-console-error"
            role="alert"
        >
            {{ i18n.t(errorKey) }}
        </p>

        <div
            ref="terminalHost"
            class="settings-developer-console-terminal"
            role="application"
            :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.TERMINAL_LABEL')"
        ></div>
    </div>
</template>

<style scoped>
.settings-developer-console {
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-height: calc(100vh - var(--settings-toolbar-height, 64px) - 40px);
}

.settings-developer-console-header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 12px;
}

.settings-developer-console-heading h3 {
    margin: 0;
}

.settings-developer-console-banner-line {
    margin: 0;
}

.settings-developer-console-banner-line + .settings-developer-console-banner-line {
    margin-top: 4px;
}

.settings-developer-console-actions {
    margin-bottom: 0;
    flex-wrap: nowrap;
}

.settings-developer-console-warning {
    flex: 0 0 auto;
}

.settings-developer-console-status {
    margin: 0;
    font-weight: 600;
    color: var(--eb-text-secondary, #57606a);
}

.settings-developer-console-status.is-connected {
    color: var(--eb-success-text, #1a7f37);
}

.settings-developer-console-status.is-error {
    color: var(--eb-error-text, #b3261e);
}

.settings-developer-console-error {
    margin: 0;
}

.settings-developer-console-terminal {
    flex: 1 1 auto;
    min-height: 420px;
    padding: 8px;
    overflow: hidden;
    border: 1px solid var(--settings-border);
    border-radius: 4px;
    background-color: #0b0f14;
}

.settings-developer-console-terminal :deep(.xterm) {
    height: 100%;
}

.settings-developer-console-terminal :deep(.xterm-viewport) {
    background-color: transparent !important;
}

@media (max-width: 599px) {
    .settings-developer-console-actions {
        flex-wrap: wrap;
    }

    .settings-developer-console-terminal {
        min-height: 320px;
        padding: 4px;
    }
}
</style>
