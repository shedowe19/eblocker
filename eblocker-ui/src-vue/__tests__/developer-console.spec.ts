import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { reactive, ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    DEVELOPER_CONSOLE_HEIGHT,
    DEVELOPER_CONSOLE_TICKET_PATH,
    DEVELOPER_CONSOLE_WIDTH,
    DeveloperService,
    buildDeveloperConsoleWebSocketUrl
} from '../settings/services/developer';
import DeveloperConsole from '../settings/components/developer/DeveloperConsole.vue';
import DeveloperPage from '../settings/components/pages/DeveloperPage.vue';
import { STATES, getStateByName } from '../settings/states';
import { createMockFetch, settle } from './helpers';

const xtermMock = vi.hoisted(() => {
    const state = {
        terminals: [] as FakeTerminal[],
        fitAddons: [] as FakeFitAddon[],
        onDataCallbacks: [] as Array<(data: string) => void>
    };
    class FakeTerminal {
        options: Record<string, unknown> | undefined;
        cols: number | undefined;
        rows: number | undefined;
        written: string[] = [];
        disposed = false;
        focused = false;
        loadAddon = vi.fn();
        open = vi.fn();
        resize = vi.fn((cols: number, rows: number) => {
            this.cols = cols;
            this.rows = rows;
            this.options = { ...(this.options || {}), cols, rows };
        });
        write = vi.fn((data: string) => {
            this.written.push(data);
        });
        dispose = vi.fn(() => {
            this.disposed = true;
        });
        focus = vi.fn(() => {
            this.focused = true;
        });
        onData = vi.fn((callback: (data: string) => void) => {
            state.onDataCallbacks.push(callback);
            return { dispose: vi.fn() };
        });
        constructor(options?: Record<string, unknown>) {
            this.options = options;
            this.cols = typeof options?.cols === 'number' ? options.cols : undefined;
            this.rows = typeof options?.rows === 'number' ? options.rows : undefined;
            state.terminals.push(this);
        }
    }
    class FakeFitAddon {
        fit = vi.fn();
        activate = vi.fn();
        dispose = vi.fn();
        constructor() {
            state.fitAddons.push(this);
        }
    }
    return { state, FakeTerminal, FakeFitAddon };
});

vi.mock('@xterm/xterm', () => ({ Terminal: xtermMock.FakeTerminal }));
vi.mock('@xterm/addon-fit', () => ({ FitAddon: xtermMock.FakeFitAddon }));

class FakeWebSocket {
    static instances: FakeWebSocket[] = [];
    static CONNECTING = 0;
    static OPEN = 1;
    static CLOSING = 2;
    static CLOSED = 3;

    url: string;
    binaryType = 'blob';
    readyState = 0;
    send = vi.fn();
    close = vi.fn(() => {
        this.readyState = FakeWebSocket.CLOSED;
    });
    onopen: ((event: Event) => void) | null = null;
    onmessage: ((event: MessageEvent) => void) | null = null;
    onerror: ((event: Event) => void) | null = null;
    onclose: ((event: CloseEvent) => void) | null = null;

    constructor(url: string) {
        this.url = url;
        FakeWebSocket.instances.push(this);
    }

    open(): void {
        this.readyState = FakeWebSocket.OPEN;
        if (this.onopen) {
            this.onopen(new Event('open'));
        }
    }

    receive(data: unknown): void {
        if (this.onmessage) {
            this.onmessage({ data } as MessageEvent);
        }
    }

    serverClose(): void {
        this.readyState = FakeWebSocket.CLOSED;
        if (this.onclose) {
            this.onclose({ type: 'close' } as CloseEvent);
        }
    }
}

const TICKET = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef';
const TERMINAL_INPUT = 'ls -la\r';
const TERMINAL_OUTPUT = 'root@eblocker:~# ';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

function makeDeveloperStub(overrides: Record<string, any> = {}) {
    const state = reactive({
        active: true,
        activatedAt: Date.UTC(2026, 11, 30, 12, 0, 0) as number | null,
        statusLoaded: true,
        error: undefined as string | undefined,
        deviceId: 'eb-1',
        serverUrl: 'https://license.example',
        sshEnabled: false,
        sshRunning: false,
        rootPasswordSet: true,
        sshKeyCount: 0
    });
    return {
        state,
        getStatus: vi.fn(async () => ({
            data: {
                active: true,
                activatedAt: state.activatedAt,
                sshEnabled: state.sshEnabled,
                sshRunning: state.sshRunning,
                rootPasswordSet: state.rootPasswordSet,
                sshKeyCount: state.sshKeyCount
            }
        })),
        getSshState: vi.fn(async () => ({ data: { enabled: state.sshEnabled } })),
        getSshKeys: vi.fn(async () => ({ data: [] })),
        getConsoleTicket: vi.fn(async () => ({
            data: { ticket: TICKET, expiresInSeconds: 30 }
        })),
        clearError: vi.fn(),
        isActive: () => state.active === true,
        ...overrides
    };
}

function makeContext(developer: Record<string, any> = makeDeveloperStub()) {
    const i18n = createI18n(settingsMessages, 'en');
    const logger = makeLogger();
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const router = {
        current: ref({ name: 'developerconsole', params: {}, query: {}, path: '#!/developer/console' }),
        goToState: vi.fn(),
        setWorkflowState: vi.fn(),
        clearWorkflow: vi.fn(),
        setDynamicFlags: vi.fn()
    };
    const ctx = {
        i18n,
        logger,
        notifications,
        developer,
        router,
        dialogService: { confirm: vi.fn(async () => true) }
    } as unknown as SettingsContext & Record<string, any>;
    return { ctx, i18n, logger, notifications, router };
}

function mountConsole(ctx: SettingsContext): VueWrapper {
    return mount(DeveloperConsole, {
        global: { provide: { [settingsContextKey]: ctx } },
        attachTo: document.body
    });
}

let wrapper: VueWrapper | undefined;

beforeEach(() => {
    FakeWebSocket.instances = [];
    xtermMock.state.terminals = [];
    xtermMock.state.fitAddons = [];
    xtermMock.state.onDataCallbacks = [];
    vi.stubGlobal('WebSocket', FakeWebSocket);
});

afterEach(() => {
    if (wrapper) {
        wrapper.unmount();
        wrapper = undefined;
    }
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
});

describe('Developer console service and URL helpers', () => {
    it('requests a console ticket with admin auth and never logs the ticket', async () => {
        const mock = createMockFetch({
            ['POST ' + DEVELOPER_CONSOLE_TICKET_PATH]: {
                body: { ticket: TICKET, expiresInSeconds: 30 }
            }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = makeLogger();
        const service = new DeveloperService(api, logger);

        const response = await service.getConsoleTicket();
        expect(response.data).toEqual({ ticket: TICKET, expiresInSeconds: 30 });
        const request = mock.find('POST', DEVELOPER_CONSOLE_TICKET_PATH)[0];
        expect(request.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(JSON.stringify(service.state)).not.toContain(TICKET);
        Object.values(logger).forEach((logFn) => {
            expect(JSON.stringify(logFn.mock.calls)).not.toContain(TICKET);
        });
    });

    it('maps console ticket errors and malformed responses to i18n keys', async () => {
        const mock = createMockFetch({
            ['POST ' + DEVELOPER_CONSOLE_TICKET_PATH]: {
                status: 403,
                body: 'adminconsole.developer.error.inactive'
            }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = makeLogger();
        const service = new DeveloperService(api, logger);

        await expect(service.getConsoleTicket()).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');

        mock.route('POST', DEVELOPER_CONSOLE_TICKET_PATH, { body: { ticket: '', expiresInSeconds: 30 } });
        await expect(service.getConsoleTicket()).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_RESPONSE');
        Object.values(logger).forEach((logFn) => {
            expect(JSON.stringify(logFn.mock.calls)).not.toContain(TICKET);
        });
    });

    it('builds ws(s) URLs from the location protocol and host and encodes the ticket', () => {
        expect(buildDeveloperConsoleWebSocketUrl('abc', { protocol: 'http:', host: 'eblocker.local' }))
            .toBe('ws://eblocker.local/api/adminconsole/developer/console?ticket=abc');
        expect(buildDeveloperConsoleWebSocketUrl('abc', { protocol: 'https:', host: 'eblocker.local:8443' }))
            .toBe('wss://eblocker.local:8443/api/adminconsole/developer/console?ticket=abc');
        expect(buildDeveloperConsoleWebSocketUrl('a+b/c=', { protocol: 'https:', host: 'eblocker.local' }))
            .toBe('wss://eblocker.local/api/adminconsole/developer/console?ticket=a%2Bb%2Fc%3D');
    });
});

describe('DeveloperConsole component', () => {
    it('requests a ticket, connects to the WebSocket and renders an xterm terminal', async () => {
        const developer = makeDeveloperStub();
        const { ctx, i18n } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();

        expect(developer.getConsoleTicket).toHaveBeenCalledTimes(1);
        expect(FakeWebSocket.instances).toHaveLength(1);
        const socket = FakeWebSocket.instances[0];
        expect(socket.url).toBe(
            'ws://localhost:3000/api/adminconsole/developer/console?ticket=' + TICKET);
        expect(socket.binaryType).toBe('arraybuffer');

        expect(xtermMock.state.terminals).toHaveLength(1);
        const terminal = xtermMock.state.terminals[0];
        expect(terminal.open).toHaveBeenCalledWith(wrapper.get('.settings-developer-console-terminal').element);
        expect(terminal.options?.cols).toBe(100);
        expect(terminal.options?.rows).toBe(30);
        expect(terminal.loadAddon).not.toHaveBeenCalled();
        expect(wrapper.get('.settings-developer-console-status').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CONNECTING'));

        socket.open();
        await settle();
        expect(wrapper.get('.settings-developer-console-status').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CONNECTED'));
        expect(terminal.focus).toHaveBeenCalled();
    });

    it('keeps terminal geometry fixed at 100x30 and never fit-resizes on container changes or unmount', async () => {
        const developer = makeDeveloperStub();
        const { ctx } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();

        expect(DEVELOPER_CONSOLE_WIDTH).toBe(100);
        expect(DEVELOPER_CONSOLE_HEIGHT).toBe(30);
        const terminal = xtermMock.state.terminals[0];
        expect(terminal.options).toEqual(expect.objectContaining({ cols: 100, rows: 30 }));
        expect(terminal.cols).toBe(100);
        expect(terminal.rows).toBe(30);
        expect(terminal.loadAddon).not.toHaveBeenCalled();
        expect(xtermMock.state.fitAddons).toHaveLength(0);

        const host = wrapper.get('.settings-developer-console-terminal').element as HTMLElement;
        Object.defineProperty(host, 'clientWidth', { configurable: true, value: 200 });
        Object.defineProperty(host, 'clientHeight', { configurable: true, value: 120 });
        window.dispatchEvent(new Event('resize'));
        await settle();

        expect(xtermMock.state.fitAddons).toHaveLength(0);
        expect(terminal.resize).not.toHaveBeenCalled();
        expect(terminal.options?.cols).toBe(100);
        expect(terminal.options?.rows).toBe(30);

        FakeWebSocket.instances[0].open();
        await settle();
        wrapper.unmount();
        wrapper = undefined;

        expect(xtermMock.state.fitAddons).toHaveLength(0);
        expect(terminal.resize).not.toHaveBeenCalled();
        expect(terminal.options?.cols).toBe(100);
        expect(terminal.options?.rows).toBe(30);
        expect(terminal.cols).toBe(100);
        expect(terminal.rows).toBe(30);
    });

    it('forwards terminal input as binary and writes incoming binary frames', async () => {
        const developer = makeDeveloperStub();
        const { ctx } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();
        const socket = FakeWebSocket.instances[0];
        socket.open();
        await settle();

        const onData = xtermMock.state.onDataCallbacks[xtermMock.state.onDataCallbacks.length - 1];
        onData(TERMINAL_INPUT);
        expect(socket.send).toHaveBeenCalledTimes(1);
        const payload = socket.send.mock.calls[0][0];
        expect(payload).toBeInstanceOf(Uint8Array);
        expect(new TextDecoder().decode(payload)).toBe(TERMINAL_INPUT);

        const bytes = new TextEncoder().encode(TERMINAL_OUTPUT);
        socket.receive(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
        await settle();
        const terminal = xtermMock.state.terminals[0];
        expect(terminal.write).toHaveBeenCalledWith(TERMINAL_OUTPUT);
    });

    it('shows the closed state, reconnects with a fresh ticket and closes on unmount', async () => {
        const developer = makeDeveloperStub();
        const { ctx, i18n } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();
        const firstSocket = FakeWebSocket.instances[0];
        const firstTerminal = xtermMock.state.terminals[0];
        firstSocket.open();
        await settle();

        firstSocket.serverClose();
        await settle();
        expect(wrapper.get('.settings-developer-console-status').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CLOSED'));

        const reconnect = wrapper.findAll('button').find((button) =>
            button.text().trim() === i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.RECONNECT'));
        expect(reconnect).toBeDefined();
        await reconnect!.trigger('click');
        await settle();

        expect(developer.getConsoleTicket).toHaveBeenCalledTimes(2);
        expect(FakeWebSocket.instances).toHaveLength(2);
        expect(firstTerminal.disposed).toBe(true);
        const secondSocket = FakeWebSocket.instances[1];
        expect(secondSocket.url).toContain('ticket=' + TICKET);
        expect(wrapper.get('.settings-developer-console-status').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_CONNECTING'));

        secondSocket.open();
        await settle();
        wrapper.unmount();
        wrapper = undefined;

        expect(secondSocket.close).toHaveBeenCalled();
        expect(xtermMock.state.terminals[1].disposed).toBe(true);
    });

    it('closes the socket, disposes the terminal and emits close when the close button is clicked', async () => {
        const developer = makeDeveloperStub();
        const { ctx, i18n } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();
        const socket = FakeWebSocket.instances[0];
        const terminal = xtermMock.state.terminals[0];
        socket.open();
        await settle();

        const closeButton = wrapper.findAll('button').find((button) =>
            button.text().trim() === i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.CLOSE'));
        expect(closeButton).toBeDefined();
        await closeButton!.trigger('click');
        await settle();

        expect(socket.close).toHaveBeenCalled();
        expect(terminal.disposed).toBe(true);
        expect(wrapper.emitted('close')).toHaveLength(1);
    });

    it('shows a translated error and opens no WebSocket when the ticket request fails', async () => {
        const developer = makeDeveloperStub({
            getConsoleTicket: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE';
            })
        });
        const { ctx, i18n } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();

        expect(FakeWebSocket.instances).toHaveLength(0);
        expect(wrapper.get('.settings-developer-console-error').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE'));
        expect(wrapper.get('.settings-developer-console-status').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.STATUS_ERROR'));
    });

    it('warns that the session ends on leaving and blocks unload while mounted', async () => {
        const developer = makeDeveloperStub();
        const { ctx, i18n } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();
        FakeWebSocket.instances[0].open();
        await settle();

        const text = wrapper.text();
        expect(text).toContain(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.LEAVE_WARNING'));
        expect(text).toContain(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.LOGIN_HINT'));
        expect(text).toContain(i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.TITLE'));

        const beforeUnload = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(beforeUnload);
        expect(beforeUnload.defaultPrevented).toBe(true);

        wrapper.unmount();
        wrapper = undefined;
        const afterUnmount = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(afterUnmount);
        expect(afterUnmount.defaultPrevented).toBe(false);
    });

    it('never logs the ticket or terminal data to console or the app logger', async () => {
        const consoleSpies = ['log', 'info', 'warn', 'error', 'debug'].map((method) =>
            vi.spyOn(console, method as 'log').mockImplementation(() => undefined));
        const developer = makeDeveloperStub();
        const { ctx, logger } = makeContext(developer);
        wrapper = mountConsole(ctx);
        await settle();
        const socket = FakeWebSocket.instances[0];
        socket.open();
        await settle();

        const onData = xtermMock.state.onDataCallbacks[xtermMock.state.onDataCallbacks.length - 1];
        onData(TERMINAL_INPUT);
        const bytes = new TextEncoder().encode(TERMINAL_OUTPUT);
        socket.receive(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
        await settle();
        socket.serverClose();
        await settle();

        const allCalls = JSON.stringify([
            ...consoleSpies.flatMap((spy) => spy.mock.calls),
            ...Object.values(logger).flatMap((logFn) => logFn.mock.calls)
        ]);
        expect(allCalls).not.toContain(TICKET);
        expect(allCalls).not.toContain(TERMINAL_INPUT);
        expect(allCalls).not.toContain(TERMINAL_OUTPUT);
    });
});

describe('Developer console route and page wiring', () => {
    it('registers a developer console state and navigates from the Developer page', async () => {
        const state = getStateByName(STATES.DEVELOPER_CONSOLE);
        expect(state).toBeDefined();
        expect(state!.component).toBe('developerConsole');
        expect(state!.parent).toBe(STATES.MAIN);
        expect(state!.requiredLicense).toBe('WOL');
        expect(state!.showInNavbar).toBeFalsy();

        const developer = makeDeveloperStub();
        const { ctx, router } = makeContext(developer);
        wrapper = mount(DeveloperPage, {
            global: { provide: { [settingsContextKey]: ctx } },
            attachTo: document.body
        });
        await settle();

        const button = wrapper.findAll('button').find((candidate) =>
            candidate.text().trim() === 'Open web console');
        expect(button).toBeDefined();
        await button!.trigger('click');

        expect(wrapper.emitted('openDeveloperConsole')).toHaveLength(1);
        expect(router.goToState).toHaveBeenCalledWith(STATES.DEVELOPER_CONSOLE);
    });

    it('provides console translations in English and German', () => {
        for (const language of ['en', 'de'] as const) {
            const i18n = createI18n(settingsMessages, language);
            const keys = [
                'TITLE',
                'LOGIN_HINT',
                'LEAVE_WARNING',
                'TERMINAL_LABEL',
                'STATUS_CONNECTING',
                'STATUS_CONNECTED',
                'STATUS_CLOSED',
                'STATUS_ERROR',
                'RECONNECT',
                'CLOSE'
            ];
            keys.forEach((key) => {
                const value = i18n.t('ADMINCONSOLE.DEVELOPER.CONSOLE.' + key);
                expect(value, language + ' ' + key).not.toBe('ADMINCONSOLE.DEVELOPER.CONSOLE.' + key);
                expect(value.trim()).not.toBe('');
            });
        }
    });
});
