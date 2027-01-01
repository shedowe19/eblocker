/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { reactive, ref, type Ref } from 'vue';
import {
    STATES,
    getFullUrlPattern,
    getNearestUrlState,
    getParentChain,
    getStateByName,
    getSubStates,
    states,
    type LicenseKey,
    type StateDef
} from './states';
import type { RouteLocation, RouteParams } from './types';

export interface RouteMatch {
    name: string;
    params: RouteParams;
    query: Record<string, string>;
}

export interface NavigationSecurity {
    isAuthenticated(): boolean;
}

export interface NavigationRegistration {
    getProductInfo(): unknown;
    getRegistrationInfo(): { licenseType?: string; licenseAboutToExpire?: boolean; [key: string]: unknown } | undefined;
    hasProductKey(key: string): boolean;
}

export interface NavigationConsole {
    isPageSpinner(value?: boolean): boolean;
    isGlobalSpinner(value?: boolean): boolean;
    initiallyShowNavBar(value?: boolean): boolean;
}

export interface NavigationDeps {
    security: NavigationSecurity;
    registration: NavigationRegistration;
    console: NavigationConsole;
    replaceHash?: (hash: string, replace?: boolean) => void;
}

function safeDecode(value: string): string {
    try {
        return decodeURIComponent(value);
    } catch (e) {
        return value;
    }
}

function parseQuery(query: string): Record<string, string> {
    const result: Record<string, string> = {};
    if (!query) {
        return result;
    }
    query.split('&').forEach((pair) => {
        if (pair.length === 0) {
            return;
        }
        const index = pair.indexOf('=');
        const rawKey = index === -1 ? pair : pair.slice(0, index);
        const rawValue = index === -1 ? '' : pair.slice(index + 1);
        try {
            result[decodeURIComponent(rawKey.replace(/\+/g, ' '))] =
                decodeURIComponent(rawValue.replace(/\+/g, ' '));
        } catch (e) {
            result[rawKey] = rawValue;
        }
    });
    return result;
}

interface CompiledPattern {
    state: StateDef;
    regex: RegExp;
    paramNames: string[];
    staticCount: number;
    hasQuery: boolean;
}

function compilePatterns(): CompiledPattern[] {
    const compiled: CompiledPattern[] = [];
    states.forEach((state) => {
        if (!state.url) {
            return;
        }
        const pattern = getFullUrlPattern(state);
        const queryIndex = pattern.indexOf('?');
        const pathPattern = queryIndex === -1 ? pattern : pattern.slice(0, queryIndex);
        const hasQuery = queryIndex !== -1;
        const segments = pathPattern.split('/').filter((segment) => segment.length > 0);
        const paramNames: string[] = [];
        let staticCount = 0;
        let regexString = '^';
        if (segments.length === 0) {
            regexString = '^/$';
        } else {
            segments.forEach((segment) => {
                if (segment.startsWith(':')) {
                    const name = segment.slice(1);
                    const cleanName = name.endsWith('?') ? name.slice(0, -1) : name;
                    paramNames.push(cleanName);
                    // UI-Router omits params whose value is undefined. Treat every
                    // path param as optional so generated hashes like
                    // '#!/parentalcontrol/users' can be resolved again.
                    regexString += '(?:/([^/]+))?';
                } else {
                    staticCount++;
                    regexString += '/' + segment.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
                }
            });
            regexString += '/?$';
        }
        compiled.push({
            state,
            regex: new RegExp(regexString),
            paramNames,
            staticCount,
            hasQuery
        });
    });
    compiled.sort((a, b) => b.staticCount - a.staticCount || getFullUrlPattern(b.state).length - getFullUrlPattern(a.state).length);
    return compiled;
}

const patterns = compilePatterns();

function normalizePath(hash: string): { path: string; query: Record<string, string>; hashbang: boolean } {
    let value = hash || '';
    if (value.startsWith('#')) {
        value = value.slice(1);
    }
    if (value.startsWith('!')) {
        value = value.slice(1);
    }
    let queryString = '';
    const queryIndex = value.indexOf('?');
    if (queryIndex !== -1) {
        queryString = value.slice(queryIndex + 1);
        value = value.slice(0, queryIndex);
    }
    if (!value.startsWith('/')) {
        value = '/' + value;
    }
    value = value.replace(/\/{2,}/g, '/');
    if (value.length > 1 && value.endsWith('/')) {
        value = value.replace(/\/+$/, '');
        if (value.length === 0) {
            value = '/';
        }
    }
    return { path: value, query: parseQuery(queryString), hashbang: true };
}

/*
 * Resolve a location hash (with or without '#!/') to a state and its params.
 * Unknown or empty hashes fall back to the authentication state, matching the
 * legacy $urlRouterProvider.otherwise('/auth').
 */
export function resolveHash(hash: string): RouteMatch & { unknown?: boolean; empty?: boolean } {
    const normalized = normalizePath(hash);
    if (!hash || hash === '#' || hash === '#!/' || hash === '#!') {
        if (hash === '#!/' || hash === '#!') {
            const app = getStateByName(STATES.PARENT);
            if (app) {
                return { name: STATES.PARENT, params: {}, query: normalized.query };
            }
        }
        if (!hash || hash === '#' || hash === '#!/' || hash === '#!') {
            return { name: STATES.AUTH, params: {}, query: normalized.query, empty: true };
        }
    }
    for (const candidate of patterns) {
        const path = normalized.path;
        const match = candidate.regex.exec(path);
        if (match) {
            const params: RouteParams = {};
            candidate.paramNames.forEach((name, index) => {
                const value = match[index + 1];
                if (value !== undefined && value !== '') {
                    params[name] = safeDecode(value);
                }
            });
            if (typeof normalized.query.origin === 'string') {
                params.origin = normalized.query.origin;
            }
            if (Object.keys(normalized.query).length > 0) {
                params.query = { ...normalized.query };
            }
            return { name: candidate.state.name, params, query: normalized.query };
        }
    }
    const fallback = getStateByName(STATES.AUTH) ? STATES.AUTH : STATES.DEFAULT;
    return { name: fallback, params: {}, query: normalized.query, unknown: true };
}

function encodeSegment(value: unknown): string {
    return encodeURIComponent(String(value));
}

/*
 * Build the canonical hash URL (with leading '#!/') for a state.
 */
export function buildHashForState(name: string, params: RouteParams = {}): string {
    const state = getStateByName(name);
    if (!state) {
        return '#!/auth';
    }
    const urlState = getNearestUrlState(state);
    if (!urlState) {
        return '#!/';
    }
    const pattern = getFullUrlPattern(urlState);
    const queryIndex = pattern.indexOf('?');
    let pathPattern = queryIndex === -1 ? pattern : pattern.slice(0, queryIndex);
    const queryKeys = queryIndex === -1 ? [] : pattern.slice(queryIndex + 1).split('&').map((part) => part.split('=')[0]);
    const paramSource: Record<string, unknown> = { ...params };
    if (params.param && typeof params.param === 'object') {
        Object.keys(params.param).forEach((key) => {
            if (paramSource[key] === undefined) {
                paramSource[key] = (params.param as Record<string, unknown>)[key];
            }
        });
    }
    const segments = pathPattern.split('/');
    const builtSegments: string[] = [];
    segments.forEach((segment) => {
        if (segment.length === 0) {
            return;
        }
        if (segment.startsWith(':')) {
            const paramName = segment.slice(1).replace(/\?$/, '');
            const value = paramSource[paramName];
            if (value !== undefined && value !== null && String(value).length > 0) {
                builtSegments.push(encodeSegment(value));
            }
        } else {
            builtSegments.push(segment);
        }
    });
    let result = '#!/' + builtSegments.join('/');
    const queryParts: string[] = [];
    const querySource = (params as Record<string, unknown>).query as Record<string, unknown> | undefined;
    queryKeys.forEach((key) => {
        const value = paramSource[key] !== undefined ? paramSource[key] : (querySource ? querySource[key] : undefined);
        if (value !== undefined && value !== null && String(value).length > 0) {
            queryParts.push(encodeURIComponent(key) + '=' + encodeSegment(value));
        }
    });
    const extraQuery = (params as Record<string, unknown>).query as Record<string, unknown> | undefined;
    if (extraQuery && typeof extraQuery === 'object') {
        Object.keys(extraQuery).forEach((key) => {
            if (queryKeys.indexOf(key) !== -1) {
                return;
            }
            const value = extraQuery[key];
            if (value !== undefined && value !== null && String(value).length > 0) {
                queryParts.push(encodeURIComponent(key) + '=' + encodeSegment(value));
            }
        });
    }
    if (queryParts.length > 0) {
        result += '?' + queryParts.join('&');
    }
    return result;
}

export function getIdFromParam(params: RouteParams | undefined | null): string | number | undefined {
    if (!params) {
        return undefined;
    }
    let idValue: string | number | undefined;
    if (typeof params.id === 'string' || typeof params.id === 'number') {
        idValue = params.id;
    } else if (params.param && typeof params.param === 'object') {
        const paramId = params.param.id;
        if (typeof paramId === 'string' || typeof paramId === 'number') {
            idValue = paramId;
        }
    }
    if (idValue === undefined || idValue === null) {
        return undefined;
    }
    if (typeof idValue === 'number') {
        return idValue;
    }
    return /^-?\d+$/.test(idValue) ? parseInt(idValue, 10) : idValue;
}

export interface DynamicStateFlags {
    sslEnabled?: boolean;
    dnsEnabled?: boolean;
    dnsCustom?: boolean;
    tasksEnabled?: boolean;
    sslSuggestions?: boolean;
    developerModeActive?: boolean;
}

export interface TransitionResult {
    entered: boolean;
    cancelled: boolean;
    state?: StateDef;
}

export class NavigationController {
    readonly current: Ref<RouteLocation> = ref<RouteLocation>({
        name: '',
        params: {},
        query: {},
        path: ''
    });
    readonly activeStateName: Ref<string | undefined> = ref<string | undefined>(undefined);
    readonly disabledStates = reactive<Record<string, boolean>>({});
    readonly dynamic: DynamicStateFlags = reactive<DynamicStateFlags>({
        sslEnabled: true,
        dnsEnabled: false,
        dnsCustom: false,
        tasksEnabled: false,
        sslSuggestions: false,
        developerModeActive: false
    });
    readonly translationOverrides = reactive<Record<string, string>>({});
    readonly transitionCount = ref(0);

    private workflowState: string | undefined;
    private workflowParam: Record<string, unknown> | undefined;
    private workflowPersistent = false;
    private hasUnsavedChanges = false;
    private applyingHash = false;

    constructor(private readonly deps: NavigationDeps) {}

    getStates(): StateDef[] {
        return states;
    }

    getStateByName(name: string | undefined | null): StateDef | undefined {
        return getStateByName(name);
    }

    getSubStates(stateName: string, license?: LicenseKey): StateDef[] {
        return getSubStates(stateName, license);
    }

    isStateValid(name: string | undefined | null): boolean {
        return getStateByName(name) !== undefined;
    }

    setWorkflowState(name: string, param?: Record<string, unknown> | unknown): void {
        if (name !== STATES.LOGOUT && name !== STATES.AUTH && name !== STATES.LOGIN) {
            this.workflowState = name;
            this.workflowParam = (param && typeof param === 'object') ? { ...(param as Record<string, unknown>) } : undefined;
        }
    }

    getWorkflowState(): string | undefined {
        return this.workflowState;
    }

    getWorkflowParam(): Record<string, unknown> | undefined {
        return this.workflowParam;
    }

    isWorkflowStatePersistent(value?: boolean): boolean {
        if (value !== undefined) {
            this.workflowPersistent = value;
        }
        return this.workflowPersistent;
    }

    clearWorkflow(): void {
        this.workflowState = undefined;
        this.workflowParam = undefined;
    }

    getActiveState(): StateDef | undefined {
        return getStateByName(this.activeStateName.value);
    }

    resetActiveStates(): void {
        this.activeStateName.value = undefined;
    }

    setHighlightedNavbarItem(name: string, value: boolean = true): void {
        let currentName: string | undefined = name;
        let counter = 0;
        while (currentName && currentName !== STATES.PARENT && currentName !== STATES.MAIN && counter < 4) {
            const state = getStateByName(currentName);
            if (!state) {
                return;
            }
            if (state.showInNavbar || state.allowActive) {
                if (value) {
                    this.activeStateName.value = state.name;
                } else if (this.activeStateName.value === state.name) {
                    this.activeStateName.value = undefined;
                }
                return;
            }
            currentName = state.parent;
            counter++;
        }
    }

    disableState(name: string, disabled: boolean): void {
        this.disabledStates[name] = disabled;
    }

    isStateDisabled(stateOrName: StateDef | string | undefined): boolean {
        const state = typeof stateOrName === 'string' ? getStateByName(stateOrName) : stateOrName;
        if (!state) {
            return false;
        }
        if (this.disabledStates[state.name] === true) {
            return true;
        }
        if (state.disableWhenNoSsl && !this.dynamic.sslEnabled) {
            return true;
        }
        if (state.disabledWhenNoDns && !this.dynamic.dnsEnabled) {
            return true;
        }
        if (state.disabledWhenNotCustom && !this.dynamic.dnsCustom) {
            return true;
        }
        return false;
    }

    isStateHidden(stateOrName: StateDef | string | undefined): boolean {
        const state = typeof stateOrName === 'string' ? getStateByName(stateOrName) : stateOrName;
        if (!state) {
            return false;
        }
        if (state.name === 'tasks') {
            return this.dynamic.tasksEnabled !== true;
        }
        if (state.name === STATES.DEVELOPER || state.name === STATES.DEVELOPER_CONSOLE) {
            return this.dynamic.developerModeActive !== true;
        }
        return state.hide === true;
    }

    setDynamicFlags(flags: DynamicStateFlags): void {
        Object.assign(this.dynamic, flags);
        // Keep the tab label of the DNS server tab in sync (legacy dns.component).
        if (flags.dnsCustom !== undefined) {
            this.translationOverrides.dnsserver = flags.dnsCustom
                ? 'ADMINCONSOLE.DNS_SERVER.LABEL'
                : 'ADMINCONSOLE.DNS_SERVER.LABEL_NO_EDIT';
        }
        // Mirror legacy flags into disabledStates for components that inspect it.
        states.forEach((state) => {
            if (state.disableWhenNoSsl) {
                this.disabledStates[state.name] = !this.dynamic.sslEnabled;
            }
            if (state.disabledWhenNoDns) {
                this.disabledStates[state.name] = !this.dynamic.dnsEnabled;
            }
        });
    }

    getStateTranslationKey(state: StateDef | undefined): string | undefined {
        if (!state) {
            return undefined;
        }
        if (this.translationOverrides[state.name]) {
            return this.translationOverrides[state.name];
        }
        if (state.name === 'dnsserver') {
            return this.dynamic.dnsCustom
                ? 'ADMINCONSOLE.DNS_SERVER.LABEL'
                : 'ADMINCONSOLE.DNS_SERVER.LABEL_NO_EDIT';
        }
        return state.translationKey;
    }

    isFormDirty(value?: boolean): boolean {
        if (value !== undefined) {
            this.hasUnsavedChanges = value;
        }
        return this.hasUnsavedChanges;
    }

    reloadBrowserWindow(): void {
        if (typeof window !== 'undefined') {
            window.location.reload();
        }
    }

    private writeHash(hash: string, replace: boolean = false): void {
        this.applyingHash = true;
        try {
            if (this.deps.replaceHash) {
                this.deps.replaceHash(hash, replace);
            } else if (typeof window !== 'undefined') {
                if (replace) {
                    const url = window.location.pathname + window.location.search + hash;
                    window.history.replaceState(null, '', url);
                } else if (window.location.hash !== hash) {
                    window.location.hash = hash;
                }
            }
        } finally {
            // Let the browser hashchange event fire asynchronously before re-enabling.
            setTimeout(() => {
                this.applyingHash = false;
            }, 0);
        }
    }

    isApplyingHash(): boolean {
        return this.applyingHash;
    }

    /*
     * Pure-ish guard implementation of stateTransitionHooks.js.
     * Returns either a redirect target (string) or null when the transition may proceed.
     * A special return value { cancel: true } cancels the transition.
     */
    evaluateGuards(fromName: string, to: StateDef, params: RouteParams): { redirect?: string; cancel?: boolean; allow?: boolean } {
        // onBefore: coming from undefined state: remember workflow and boot the app shell first.
        if (fromName === '' && to.name !== STATES.PARENT && to.name !== STATES.AUTH && to.name !== STATES.LOGOUT) {
            this.setWorkflowState(to.name, params);
            return { redirect: STATES.PARENT };
        }
        // hidden states must not be entered (not even via URL)
        if (this.isStateHidden(to)) {
            return { cancel: true };
        }
        // onStart: default state redirect
        if (to.name === STATES.DEFAULT) {
            const registrationInfo = this.deps.registration.getRegistrationInfo();
            if (registrationInfo && (registrationInfo.licenseType === 'NONE' || registrationInfo.licenseAboutToExpire)) {
                return { redirect: STATES.HOME };
            }
            const paramObj = params.param;
            if (paramObj && typeof paramObj === 'object' && (paramObj as Record<string, unknown>).openNavbar) {
                this.deps.console.initiallyShowNavBar(true);
            }
            return { redirect: STATES.DEVICES };
        }
        // onStart: login hook
        if (to.name === STATES.LOGIN) {
            if (this.deps.security.isAuthenticated()) {
                return { redirect: STATES.AUTH };
            }
            return { allow: true };
        }
        // onStart: all other cases
        if (to.ignoreHook) {
            this.resetActiveStates();
            if (to.name === STATES.PRINT) {
                // print has no showInNavbar/allowActive flag in the legacy config
                this.activeStateName.value = STATES.PRINT;
            } else {
                this.setHighlightedNavbarItem(to.name, true);
            }
            if (to.name === STATES.ACTIVATION_FINISH) {
                this.translationOverrides[STATES.ACTIVATION_FINISH] = fromName === STATES.ACTIVATION
                    ? 'ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE'
                    : 'ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE_REMIND';
            }
            return { allow: true };
        }
        if (!this.deps.security.isAuthenticated() && to.name !== STATES.LOGIN) {
            return { redirect: STATES.AUTH };
        }
        if (!this.deps.registration.getProductInfo()) {
            return { redirect: STATES.DEFAULT };
        }
        if (to.name === STATES.NOT_LICENSED) {
            return { allow: true };
        }
        if (this.isStateDisabled(to)) {
            return { redirect: STATES.DEFAULT };
        }
        this.resetActiveStates();
        this.setHighlightedNavbarItem(to.name, true);
        let hasAccess = false;
        if (to.requiredLicense) {
            hasAccess = this.deps.registration.hasProductKey(to.requiredLicense);
        }
        if (!hasAccess) {
            return { redirect: STATES.NOT_LICENSED };
        }
        return { allow: true };
    }

    /*
     * Transition to a state, applying guards, redirects and URL updates.
     * params are wrapped into params.param like StateService.goToState did.
     */
    goToState(name: string, params?: Record<string, unknown> | unknown, options: { updateHash?: boolean; replace?: boolean } = {}): TransitionResult {
        const wrappedParams: RouteParams = {};
        if (params && typeof params === 'object') {
            wrappedParams.param = params as Record<string, unknown>;
            const raw = params as Record<string, unknown>;
            if (typeof raw.id === 'string' || typeof raw.id === 'number') {
                wrappedParams.id = raw.id;
            }
            if (typeof raw.origin === 'string') {
                wrappedParams.origin = raw.origin;
            }
            if (raw.query && typeof raw.query === 'object' && !Array.isArray(raw.query)) {
                const query: Record<string, string> = {};
                Object.keys(raw.query as Record<string, unknown>).forEach((key) => {
                    const value = (raw.query as Record<string, unknown>)[key];
                    if (value !== undefined && value !== null) {
                        query[key] = String(value);
                    }
                });
                if (Object.keys(query).length > 0) {
                    wrappedParams.query = query;
                }
            }
        }
        return this.transition(name, wrappedParams, options);
    }

    transition(targetName: string, params: RouteParams, options: { updateHash?: boolean; replace?: boolean } = {}): TransitionResult {
        let fromName = this.current.value.name || '';
        if (fromName === STATES.PARENT && targetName === STATES.AUTH) {
            // The shell state does not count as a regular origin after boot.
            fromName = STATES.PARENT;
        }
        const visited = new Set<string>();
        let currentName = targetName;
        let currentParams: RouteParams = { ...params };
        let redirects = 0;

        while (redirects++ < 25) {
            const to = getStateByName(currentName);
            if (!to) {
                currentName = STATES.DEFAULT;
                continue;
            }
            if (visited.has(to.name)) {
                break;
            }
            visited.add(to.name);
            const result = this.evaluateGuards(fromName, to, currentParams);
            if (result.cancel) {
                return { entered: false, cancelled: true };
            }
            if (result.redirect) {
                currentName = result.redirect;
                continue;
            }
            // State-level redirectTo (e.g. home -> license, devices -> devicesstate -> deviceslist)
            if (to.redirectTo) {
                currentName = to.redirectTo;
                continue;
            }
            return this.completeTransition(fromName, to, currentParams, options);
        }
        return { entered: false, cancelled: true };
    }

    private completeTransition(
        fromName: string,
        to: StateDef,
        params: RouteParams,
        options: { updateHash?: boolean; replace?: boolean }
    ): TransitionResult {
        const query: Record<string, string> = {};
        if (params.query && typeof params.query === 'object' && !Array.isArray(params.query)) {
            Object.keys(params.query as Record<string, unknown>).forEach((key) => {
                const value = (params.query as Record<string, unknown>)[key];
                if (value !== undefined && value !== null) {
                    query[key] = String(value);
                }
            });
        }
        if (typeof params.origin === 'string') {
            query.origin = params.origin;
        }
        const hash = buildHashForState(to.name, params);
        const location: RouteLocation = {
            name: to.name,
            params,
            query,
            path: hash
        };
        this.deps.console.isPageSpinner(to.name !== fromName && to.name !== STATES.AUTH && to.name !== STATES.PARENT);
        if ((to.name !== fromName && (fromName === '' || fromName === STATES.LOGIN)) && !to.ignoreHook) {
            this.deps.console.isGlobalSpinner(true);
        } else if (to.name !== STATES.AUTH && to.name !== STATES.PARENT) {
            this.deps.console.isGlobalSpinner(false);
        }
        this.current.value = location;
        this.transitionCount.value++;
        if (to.name !== STATES.AUTH && to.name !== STATES.PARENT) {
            this.deps.console.isPageSpinner(false);
            this.deps.console.isGlobalSpinner(false);
        }
        if (options.updateHash !== false) {
            this.writeHash(hash, options.replace === true);
        }
        return { entered: true, cancelled: false, state: to };
    }

    handleHashChange(hash: string): TransitionResult {
        if (this.applyingHash) {
            return { entered: false, cancelled: false };
        }
        const match = resolveHash(hash);
        let targetName = match.name;
        if (match.unknown || match.empty) {
            targetName = STATES.AUTH;
        }
        const fromName = this.current.value.name;
        if (fromName === targetName && !match.unknown && !match.empty) {
            return { entered: false, cancelled: false };
        }
        if (fromName === '' && targetName !== STATES.LOGOUT) {
            const state = getStateByName(targetName);
            if (state && targetName !== STATES.AUTH && targetName !== STATES.LOGIN && targetName !== STATES.PARENT) {
                this.setWorkflowState(targetName, match.params);
            }
            if (targetName !== STATES.AUTH && targetName !== STATES.PARENT && targetName !== STATES.LOGOUT) {
                // Boot through the shell like the legacy transition hook.
                return this.bootFromHash(match);
            }
        }
        const result = this.transition(targetName, match.params, { updateHash: false });
        if (match.empty || match.unknown) {
            this.writeHash(buildHashForState(this.current.value.name || STATES.AUTH, this.current.value.params), true);
        }
        return result;
    }

    bootFromHash(match: RouteMatch): TransitionResult {
        const state = getStateByName(match.name);
        if (state && match.name !== STATES.AUTH && match.name !== STATES.LOGIN && match.name !== STATES.PARENT && match.name !== STATES.LOGOUT) {
            this.setWorkflowState(match.name, match.params);
        }
        return this.transition(STATES.PARENT, {}, { updateHash: true, replace: true });
    }

    applyExternalHash(hash: string): TransitionResult {
        return this.handleHashChange(hash);
    }

    bootToShell(): TransitionResult {
        return this.transition(STATES.PARENT, {}, { updateHash: false });
    }

    /*
     * Replace the current route state without guard side effects (used when
     * the authentication component redirects to auth after login).
     */
    getParentChain(stateOrName: StateDef | string): StateDef[] {
        return getParentChain(stateOrName);
    }
}
