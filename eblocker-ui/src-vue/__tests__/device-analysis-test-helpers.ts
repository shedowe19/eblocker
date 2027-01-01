import { reactive, ref } from 'vue';
import { vi } from 'vitest';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { AdminApiClient } from '../settings/services/AdminApi';
import { DiagnosticToolsService, DIAGNOSTIC_TOOLS_BASE_PATH, DIAGNOSTIC_RUNS_PATH } from '../settings/services/diagnosticTools';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { createMockFetch, type MockFetch } from './helpers';

export const ANALYSIS_RUN_ID = 'run-da-1';
export const ANALYSIS_PATH = DIAGNOSTIC_RUNS_PATH + '/' + ANALYSIS_RUN_ID;

export const ANALYSIS_DEVICES = [
    { id: 'device:1', name: 'Living Room', ips: ['192.168.1.10'] },
    { id: 'device:2', name: 'Office', ips: ['192.168.1.11'] }
];

export function markerFixture(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        id: 'mk-1',
        at: '2027-01-01T09:56:00Z',
        label: 'Wiedergabestart',
        createdAt: '2027-01-01T09:56:00.100Z',
        reference: true,
        ...overrides
    };
}

export function eventsFixture(): Record<string, any>[] {
    return [
        {
            seq: 1, ts: '2027-01-01T09:55:50Z', deviceId: 'device:1', stage: 'DNS_QUERY',
            domain: 'music.amazon.de', qtype: 'A', resolver: { id: 'unbound', proto: 'udp' }, source: 'request-handler', availability: 'measured'
        },
        {
            seq: 2, ts: '2027-01-01T09:55:51Z', deviceId: 'device:1', stage: 'DNS_CNAME',
            domain: 'music.amazon.de', cname: 'audio.amazon.com', source: 'request-handler'
        },
        {
            seq: 3, ts: '2027-01-01T09:55:52Z', deviceId: 'device:1', stage: 'DNS_ANSWER',
            domain: 'music.amazon.de', ipVersion: 4, answers: ['203.0.113.10'],
            resolver: { id: 'unbound', proto: 'udp' }, source: 'request-handler'
        },
        {
            seq: 4, ts: '2027-01-01T09:55:53Z', deviceId: 'device:1', stage: 'FILTER_DECISION',
            domain: 'music.amazon.de', decision: 'allowed', source: 'pattern',
            rule: { type: 'pattern', ruleId: 'rule-1', listId: 7, listName: null, profileId: 3 },
            ruleResolution: {
                type: 'pattern', ruleId: 'rule-1', listId: 7, profileId: 3,
                listName: 'Ads', listNameSource: 'filterManager',
                listExists: true, listEnabled: true, listLoaded: true,
                ruleExists: null, ruleVerification: 'not_verifiable_indexed', removed: false
            }
        },
        {
            seq: 5, ts: '2027-01-01T09:56:03Z', deviceId: 'device:1', stage: 'FILTER_DECISION',
            domain: 'music.amazon.de', decision: 'blocked', source: 'pattern',
            rule: { type: 'pattern', ruleId: 'rule-2', listId: 9, listName: null, profileId: 3 },
            ruleResolution: {
                type: 'pattern', ruleId: 'rule-2', listId: 9, profileId: 3,
                listName: 'Custom block', listNameSource: 'filterManager',
                listExists: true, listEnabled: false, listLoaded: false,
                ruleExists: null, ruleVerification: 'list_disabled', removed: false
            }
        },
        {
            seq: 6, ts: '2027-01-01T09:56:04Z', deviceId: 'device:1', stage: 'CONNECT_TCP',
            domain: 'music.amazon.de', port: 443, transport: 'tcp', latencyMs: 42, source: 'icap', availability: 'measured'
        },
        {
            seq: 7, ts: '2027-01-01T09:56:05Z', deviceId: 'device:1', stage: 'ABORT',
            domain: 'music.amazon.de', decision: 'timeout', latencyMs: 1200, source: 'icap', availability: 'measured'
        },
        {
            seq: 11, ts: '2027-01-01T09:56:20Z', deviceId: 'device:1', stage: 'FILTER_DECISION',
            domain: 'removed-list.example', decision: 'blocked', source: 'pattern',
            rule: { type: 'pattern', ruleId: null, listId: 99, listName: null, profileId: 2 },
            ruleResolution: {
                type: 'pattern', ruleId: null, listId: 99, profileId: 2, listName: null,
                listExists: false, listEnabled: false, listLoaded: false,
                ruleExists: null, ruleVerification: 'not_available', removed: true,
                removedKind: 'list', removedLabelKey: 'adminconsole.diagnostics.deviceAnalysis.listRemoved'
            }
        },
        {
            seq: 12, ts: '2027-01-01T09:56:21Z', deviceId: 'device:1', stage: 'FILTER_DECISION',
            domain: 'removed-rule.example', decision: 'blocked', source: 'pattern',
            rule: { type: 'pattern', ruleId: 'rule-3', listId: 10, listName: null, profileId: 2 },
            ruleResolution: {
                type: 'pattern', ruleId: 'rule-3', listId: 10, profileId: 2,
                listName: 'Non-indexed block', listExists: true, listEnabled: true, listLoaded: true,
                ruleExists: false, ruleVerification: 'verified_absent', removed: true,
                removedKind: 'rule', removedLabelKey: 'adminconsole.diagnostics.deviceAnalysis.ruleRemoved'
            }
        },
        {
            seq: 13, ts: '2027-01-01T09:56:22Z', deviceId: 'device:1', stage: 'FILTER_DECISION',
            domain: 'domain-list.example', decision: 'blocked', source: 'request-handler',
            rule: { type: 'list', ruleId: null, listId: 4, listName: null, profileId: null },
            ruleResolution: {
                type: 'list', ruleId: null, listId: 4, profileId: null,
                listName: 'Domain blocklist', listExists: true, listEnabled: true, listLoaded: true,
                ruleExists: null, ruleVerification: 'not_verifiable', removed: false
            }
        },
        {
            seq: 20, ts: '2027-01-01T10:01:00Z', deviceId: 'device:1', stage: 'FILTER_DECISION',
            domain: 'late.example', decision: 'blocked', source: 'pattern',
            ruleResolution: {
                type: 'pattern', ruleId: 'rule-4', listId: 7, profileId: 3,
                listName: 'Ads', listExists: true, listEnabled: true, listLoaded: true,
                ruleExists: true, ruleVerification: 'verified_present', removed: false
            }
        }
    ];
}

export function eventsToTimeline(events: Record<string, any>[]): Record<string, any>[] {
    const byDomain: Record<string, Record<string, any>[]> = {};
    events.forEach((event) => {
        byDomain[event.domain] = byDomain[event.domain] || [];
        byDomain[event.domain].push(event);
    });
    const entries: Record<string, any>[] = [];
    let op = 0;
    Object.keys(byDomain).forEach((domain) => {
        const list = byDomain[domain].slice().sort((a, b) => a.seq - b.seq);
        op += 1;
        const stageCounts: Record<string, number> = {};
        list.forEach((event) => {
            stageCounts[event.stage] = (stageCounts[event.stage] || 0) + 1;
        });
        const first = list[0];
        const last = list[list.length - 1];
        entries.push({
            kind: 'operation',
            id: 'op-' + String(op).padStart(4, '0'),
            deviceId: 'device:1',
            domain,
            startedAt: first.ts,
            endedAt: last.ts,
            startSeq: first.seq,
            endSeq: last.seq,
            eventCount: list.length,
            stageCounts,
            cnameChain: list.filter((event) => event.cname).map((event) => ({
                eventSeq: event.seq, ts: event.ts, from: event.domain, to: event.cname
            })),
            answers: list.filter((event) => Array.isArray(event.answers)).map((event) => ({
                eventSeq: event.seq, ts: event.ts, ipVersion: event.ipVersion, answers: event.answers, resolver: event.resolver
            })),
            connections: list.filter((event) => event.stage === 'CONNECT_TCP').map((event) => ({
                eventSeq: event.seq, ts: event.ts, port: event.port, transport: event.transport
            })),
            events: list
        });
    });
    return entries;
}

export function summaryFixture(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        runId: ANALYSIS_RUN_ID,
        state: 'RUNNING',
        deviceId: 'device:1',
        eventCount: 12,
        dropped: 2,
        countsByStage: {
            DNS_QUERY: 1, DNS_CNAME: 1, DNS_ANSWER: 1, FILTER_DECISION: 6, CONNECT_TCP: 1,
            TLS_HANDSHAKE: 0, QUIC: 0, ABORT: 1, TOR: 0, PLAYBACK_MARKER: 1, EXCEPTION: 0, SYSTEM: 0
        },
        sources: [
            { stage: 'DNS_QUERY', status: 'measured', count: 1 },
            { stage: 'DNS_CNAME', status: 'missing', reason: 'not_instrumented' },
            { stage: 'DNS_ANSWER', status: 'measured', count: 1 },
            { stage: 'FILTER_DECISION', status: 'measured', count: 6 },
            { stage: 'CONNECT_TCP', status: 'measured', count: 1 },
            { stage: 'TLS_HANDSHAKE', status: 'missing', reason: 'not_instrumented' },
            { stage: 'QUIC', status: 'missing', reason: 'not_instrumented' },
            { stage: 'ABORT', status: 'measured', count: 1 },
            { stage: 'TOR', status: 'missing', reason: 'device_not_routed' },
            { stage: 'PLAYBACK_MARKER', status: 'measured', count: 1 },
            { stage: 'SYSTEM', status: 'missing', reason: 'no_data' }
        ],
        markers: [markerFixture()],
        referenceMarkerId: 'mk-1',
        referenceMarker: markerFixture(),
        exception: null,
        firstErrorAfterMarker: {
            seq: 7, ts: '2027-01-01T09:56:05Z', stage: 'ABORT', domain: 'music.amazon.de', decision: 'timeout', source: 'icap'
        },
        firstBlockAfterMarker: {
            seq: 5, ts: '2027-01-01T09:56:03Z', stage: 'FILTER_DECISION', domain: 'music.amazon.de', decision: 'blocked', source: 'pattern'
        },
        firstIssueAfterMarker: {
            seq: 5, ts: '2027-01-01T09:56:03Z', stage: 'FILTER_DECISION', domain: 'music.amazon.de', decision: 'blocked', source: 'pattern'
        },
        noMeasurement: false,
        noMeasurementKey: null,
        preRollSupported: true,
        preRollReason: null,
        preRollSeconds: 120,
        preRollMaxEvents: 500,
        preRollEventCount: 3,
        preRollDropped: 1,
        generatedAt: '2027-01-01T09:56:30Z',
        expiresAt: '2027-01-01T11:05:00Z',
        ...overrides
    };
}

export function timelineFixture(overrides: Record<string, any> = {}): Record<string, any> {
    const events = eventsFixture();
    const timelineEntries = eventsToTimeline(events);
    timelineEntries.push({
        kind: 'event',
        seq: 10,
        event: { seq: 10, ts: '2027-01-01T09:56:00Z', deviceId: 'device:1', stage: 'PLAYBACK_MARKER', domain: null, source: 'run-api' }
    });
    const summary = summaryFixture(overrides.summary || {});
    return {
        runId: ANALYSIS_RUN_ID,
        tool: 'DEVICE_ANALYSIS',
        state: 'RUNNING',
        deviceId: 'device:1',
        startedAt: '2027-01-01T09:55:00Z',
        endsAt: '2027-01-01T10:05:00Z',
        finishedAt: null,
        progress: { events: 12, dropped: 2 },
        exception: null,
        markers: [markerFixture()],
        referenceMarkerId: 'mk-1',
        summary,
        availability: [],
        dropped: 2,
        proximityMs: 2000,
        timeline: timelineEntries,
        groups: timelineEntries.filter((entry) => entry.kind === 'operation'),
        generatedAt: '2027-01-01T09:56:30Z',
        ...overrides
    };
}

export function comparisonFixture(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        runId: ANALYSIS_RUN_ID,
        available: true,
        split: { source: 'marker', at: '2027-01-01T09:56:00Z', exceptionId: null, markerId: 'mk-1' },
        before: { from: '2027-01-01T09:55:00Z', to: '2027-01-01T09:56:00Z' },
        during: { from: '2027-01-01T09:56:00Z', to: '2027-01-01T09:57:00Z' },
        metrics: {
            decisions: {
                before: { total: 2, blocked: 1, allowed: 1 },
                during: { total: 4, blocked: 3, allowed: 1 },
                delta: { total: 2, blocked: 2, allowed: 0 },
                insufficientData: false,
                status: 'measured'
            },
            dnsAnswers: {
                before: { samples: 4, events: 4, answers: 6, ipv4: 5, ipv6: 1 },
                during: { samples: 5, events: 5, answers: 8, ipv4: 6, ipv6: 2 },
                delta: { samples: 1, events: 1, answers: 2, ipv4: 1, ipv6: 1 },
                insufficientData: false,
                status: 'measured'
            },
            ipv4: {
                before: { answers: 5 }, during: { answers: 6 }, delta: { answers: 1 },
                insufficientData: false, status: 'measured'
            },
            ipv6: {
                before: { answers: 1 }, during: { answers: 2 }, delta: { answers: 1 },
                insufficientData: false, status: 'measured'
            },
            tcp: {
                before: { connections: 3 }, during: { connections: 5 }, delta: { connections: 2 },
                insufficientData: false, status: 'measured'
            },
            tls: { status: 'missing', reason: 'not_instrumented', textKey: 'adminconsole.diagnostics.deviceAnalysis.noMeasurement' },
            quic: { status: 'missing', reason: 'not_instrumented', textKey: 'adminconsole.diagnostics.deviceAnalysis.noMeasurement' },
            aborts: {
                before: { total: 1, byReason: { timeout: 1 } },
                during: { total: 3, byReason: { timeout: 2, reset: 1 } },
                delta: { total: 2 },
                insufficientData: false,
                status: 'measured'
            },
            latency: {
                before: { samples: 4, minMs: 10, maxMs: 50, avgMs: 30 },
                during: { samples: 4, minMs: 20, maxMs: 70, avgMs: 45 },
                delta: { avgMs: 15, samples: 0 },
                insufficientData: false,
                status: 'measured'
            }
        },
        insufficientData: false,
        insufficientDataKey: 'adminconsole.diagnostics.deviceAnalysis.comparison.insufficientData',
        missing: [
            { stage: 'TLS_HANDSHAKE', status: 'missing', reason: 'not_instrumented', textKey: 'adminconsole.diagnostics.deviceAnalysis.noMeasurement' },
            { stage: 'QUIC', status: 'missing', reason: 'not_instrumented', textKey: 'adminconsole.diagnostics.deviceAnalysis.noMeasurement' }
        ],
        dropped: 2,
        sources: summaryFixture().sources,
        descriptiveOnly: true,
        caveatKey: 'adminconsole.diagnostics.deviceAnalysis.comparison.descriptiveOnly',
        referenceMarker: markerFixture(),
        exception: null,
        generatedAt: '2027-01-01T09:56:30Z',
        ...overrides
    };
}

export function exceptionFixture(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        id: 'exc-0123456789abcdef',
        runId: ANALYSIS_RUN_ID,
        deviceId: 'device:1',
        target: 'music.amazon.de',
        eventSeq: 5,
        createdAt: '2027-01-01T09:57:00Z',
        requestedDurationSeconds: 300,
        durationSeconds: 180,
        endsAt: '2027-01-01T10:00:00Z',
        status: 'ACTIVE',
        ...overrides
    };
}

export interface AnalysisHarnessOptions {
    language?: 'en' | 'de';
    timeline?: Record<string, any> | (() => Record<string, any>);
    comparison?: Record<string, any> | (() => Record<string, any>);
    markers?: () => Record<string, any>[];
    exception?: { current: Record<string, any> | null };
    deleteError?: { status: number; body: unknown } | null;
}

export function createAnalysisHarness(options: AnalysisHarnessOptions = {}) {
    const state = {
        language: options.language || 'en',
        timeline: options.timeline ?? timelineFixture(),
        comparison: options.comparison ?? comparisonFixture(),
        markers: options.markers ? options.markers() : [markerFixture()],
        exception: options.exception ? options.exception : { current: null as Record<string, any> | null },
        requests: [] as Array<{ method: string; path: string; search: string; body: any }>,
        routerGoToState: vi.fn(),
        triggerDownload: vi.fn((_blob: Blob, _contentType: string, _filename: string) => true),
        downloads: [] as Array<{ blob: Blob; filename: string; truncated: boolean }>,
        exceptionsState: null as any,
        activeRuns: [] as Record<string, any>[],
        recentRuns: [] as Record<string, any>[],
        startBodies: [] as Record<string, any>[],
        startError: null as { status: number; body: unknown } | null,
        startPending: false,
        tools: [deviceAnalysisDescriptor()] as Record<string, any>[]
    };

    const handler = async (request: { url: string; method: string; body: any }) => {
        const url = new URL(request.url, 'http://localhost');
        const path = url.pathname;
        const method = request.method;
        state.requests.push({ method, path, search: url.search, body: request.body });
        const base = DIAGNOSTIC_RUNS_PATH + '/' + ANALYSIS_RUN_ID;

        if (method === 'GET' && path === base + '/timeline') {
            const raw = typeof state.timeline === 'function' ? state.timeline() : state.timeline;
            const data = JSON.parse(JSON.stringify(raw));
            if (Array.isArray(state.markers)) {
                data.markers = JSON.parse(JSON.stringify(state.markers));
                const ref = state.markers.find((marker) => marker.reference === true) || state.markers[0] || null;
                data.referenceMarkerId = ref ? ref.id : null;
                if (data.summary) {
                    data.summary.markers = JSON.parse(JSON.stringify(state.markers));
                    data.summary.referenceMarkerId = ref ? ref.id : null;
                    data.summary.referenceMarker = ref ? JSON.parse(JSON.stringify(ref)) : null;
                }
            }
            if (state.exception.current) {
                data.exception = JSON.parse(JSON.stringify(state.exception.current));
                if (data.summary) {
                    data.summary.exception = JSON.parse(JSON.stringify(state.exception.current));
                }
            }
            return { body: data };
        }
        if (method === 'GET' && path === base + '/comparison') {
            const data = typeof state.comparison === 'function' ? state.comparison() : state.comparison;
            return { body: JSON.parse(JSON.stringify(data)) };
        }
        if (method === 'GET' && path === base + '/summary') {
            const timeline = typeof state.timeline === 'function' ? state.timeline() : state.timeline;
            return { body: JSON.parse(JSON.stringify(timeline.summary)) };
        }
        if (method === 'GET' && path === base + '/markers') {
            return { body: { run: null, markers: state.markers } };
        }
        if (method === 'POST' && path === base + '/markers') {
            const body = (request.body || {}) as Record<string, any>;
            const newMarker = markerFixture({
                id: 'mk-' + (state.markers.length + 1),
                at: body.at || '2027-01-01T09:58:00Z',
                label: body.label || null,
                reference: false
            });
            if (state.markers.length === 0) {
                newMarker.reference = true;
            }
            state.markers = state.markers.map((marker) => ({ ...marker, reference: state.markers.length === 0 }));
            state.markers.push(newMarker);
            return {
                body: {
                    run: { id: ANALYSIS_RUN_ID, referenceMarkerId: (state.markers.find((marker) => marker.reference) || state.markers[0]).id },
                    markers: state.markers
                }
            };
        }
        const markerAction = new RegExp('^' + base.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '/markers/([^/]+)/(rename|reference)$').exec(path);
        if (markerAction && method === 'POST') {
            const markerId = decodeURIComponent(markerAction[1]);
            const action = markerAction[2];
            if (action === 'rename') {
                const body = (request.body || {}) as Record<string, any>;
                state.markers = state.markers.map((marker) => (marker.id === markerId ? { ...marker, label: body.label } : marker));
            } else {
                state.markers = state.markers.map((marker) => ({ ...marker, reference: marker.id === markerId }));
            }
            return {
                body: {
                    run: { id: ANALYSIS_RUN_ID, referenceMarkerId: (state.markers.find((marker) => marker.reference) || state.markers[0]).id },
                    markers: state.markers
                }
            };
        }
        const markerRemove = new RegExp('^' + base.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '/markers/([^/]+)$').exec(path);
        if (markerRemove && method === 'DELETE') {
            const markerId = decodeURIComponent(markerRemove[1]);
            state.markers = state.markers.filter((marker) => marker.id !== markerId);
            if (state.markers.length > 0 && !state.markers.some((marker) => marker.reference)) {
                state.markers[0] = { ...state.markers[0], reference: true };
            }
            return {
                body: {
                    run: { id: ANALYSIS_RUN_ID, referenceMarkerId: state.markers[0]?.id || null },
                    markers: state.markers
                }
            };
        }
        if (method === 'POST' && path === base + '/exceptions') {
            const body = (request.body || {}) as Record<string, any>;
            if (state.exception.current && state.exception.current.status === 'ACTIVE') {
                return { status: 409, body: { error: 'adminconsole.diagnostics.error.conflictActiveException' } };
            }
            if (state.exception.current) {
                return { status: 409, body: { error: 'adminconsole.diagnostics.error.exceptionLimit' } };
            }
            const duration = body.durationSeconds || 300;
            const created = exceptionFixture({
                target: body.target,
                eventSeq: body.eventSeq,
                requestedDurationSeconds: duration,
                durationSeconds: Math.min(duration, 180),
                endsAt: '2027-01-01T10:00:00Z',
                status: 'ACTIVE'
            });
            state.exception.current = created;
            return {
                body: {
                    run: { id: ANALYSIS_RUN_ID, exception: created },
                    exception: created,
                    deviceName: 'Living Room'
                }
            };
        }
        const endEx = new RegExp('^' + base.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '/exceptions/([^/]+)$').exec(path);
        if (endEx && method === 'DELETE') {
            if (!state.exception.current || state.exception.current.id !== decodeURIComponent(endEx[1])) {
                return { status: 404, body: { error: 'adminconsole.diagnostics.error.notFound' } };
            }
            state.exception.current = {
                ...state.exception.current,
                status: 'ENDED',
                endReason: 'manual',
                endedAt: '2027-01-01T09:58:30Z'
            };
            return {
                body: {
                    run: { id: ANALYSIS_RUN_ID, exception: state.exception.current },
                    exception: state.exception.current,
                    deviceName: 'Living Room'
                }
            };
        }
        if (method === 'GET' && path === base + '/exceptions') {
            return { body: { run: null, exception: state.exception.current, deviceName: 'Living Room' } };
        }
        if (method === 'DELETE' && path === base) {
            if (options.deleteError) {
                return { status: options.deleteError.status, body: options.deleteError.body };
            }
            return { status: 204, body: '' };
        }
        if (method === 'GET' && path === base + '/download') {
            const blob = new Blob([JSON.stringify({ format: 'eblocker-device-analysis', version: 1, events: [] })], { type: 'application/json' });
            state.downloads.push({ blob, filename: 'device-analysis-' + ANALYSIS_RUN_ID + '.json', truncated: false });
            return {
                status: 200,
                body: JSON.stringify({ format: 'eblocker-device-analysis', version: 1, events: [] }),
                headers: {
                    'Content-Type': 'application/json; charset=utf-8',
                    'Content-Disposition': 'attachment; filename="device-analysis-' + ANALYSIS_RUN_ID + '.json"',
                    'X-Export-Truncated': 'false'
                }
            };
        }
        if (method === 'POST' && (path === base + '/end' || path === base + '/cancel')) {
            const nextState = path.endsWith('/end') ? 'COMPLETED' : 'CANCELLED';
            if (state.timeline && typeof state.timeline === 'object') {
                state.timeline.state = nextState;
                state.timeline.finishedAt = '2027-01-01T09:58:30Z';
                if (state.timeline.summary && typeof state.timeline.summary === 'object') {
                    state.timeline.summary.state = nextState;
                }
            }
            return { body: { id: ANALYSIS_RUN_ID, tool: 'DEVICE_ANALYSIS', state: nextState } };
        }
        if (method === 'GET' && path === DIAGNOSTIC_TOOLS_BASE_PATH + '/tools') {
            return { body: JSON.parse(JSON.stringify(state.tools)) };
        }
        if (method === 'GET' && path === DIAGNOSTIC_RUNS_PATH) {
            if (url.searchParams.get('active') === 'true') {
                return { body: { active: JSON.parse(JSON.stringify(state.activeRuns)), recent: [] } };
            }
            return {
                body: {
                    active: JSON.parse(JSON.stringify(state.activeRuns)),
                    recent: JSON.parse(JSON.stringify(state.recentRuns))
                }
            };
        }
        if (method === 'POST' && path === DIAGNOSTIC_RUNS_PATH) {
            const body = (request.body || {}) as Record<string, any>;
            state.startBodies.push(body);
            if (state.startError) {
                return { status: state.startError.status, body: state.startError.body };
            }
            const descriptor = state.tools.find((entry) => entry.id === body.tool) || deviceAnalysisDescriptor();
            const durationSeconds = Number(body.params?.durationSeconds || 600);
            const now = Date.now();
            const pending = state.startPending === true && body.tool === 'DEVICE_ANALYSIS';
            const run = {
                id: ANALYSIS_RUN_ID,
                tool: body.tool || 'DEVICE_ANALYSIS',
                state: pending ? 'PENDING' : 'RUNNING',
                deviceId: body.deviceId || null,
                createdAt: new Date(now).toISOString(),
                startedAt: pending ? null : new Date(now).toISOString(),
                endsAt: new Date(now + durationSeconds * 1000).toISOString(),
                finishedAt: null,
                maxDuration: descriptor.maxDurationSeconds,
                progress: { events: 0, dropped: 0 },
                context: null,
                origin: body.origin || null,
                expiresAt: null,
                error: null,
                result: null,
                toolNameKey: descriptor.nameKey,
                toolDescriptionKey: descriptor.descriptionKey,
                resultType: descriptor.resultType,
                availability: descriptor.availability,
                availabilityReason: descriptor.availabilityReason,
                endSupported: descriptor.endSupported,
                cancelSupported: descriptor.cancelSupported,
                abortSupported: descriptor.abortSupported,
                runsUntilDisabled: descriptor.runsUntilDisabled,
                resultAvailable: false,
                resultLinks: null
            };
            state.activeRuns.push(run);
            return { body: JSON.parse(JSON.stringify(run)) };
        }
        return { status: 404, body: { error: 'adminconsole.diagnostics.error.notFound' } };
    };

    const mock: MockFetch = createMockFetch({}, handler as any);
    const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const i18n = createI18n(settingsMessages, state.language);
    const router = {
        current: ref({ name: 'doctor', params: {}, query: {} }),
        goToState: state.routerGoToState
    };
    const developer = {
        state: reactive({ active: true }),
        isActive() {
            return developer.state.active === true;
        }
    };
    const diagnosticTools = new DiagnosticToolsService(api, logger as any);
    const ctx = {
        api,
        i18n,
        logger,
        router,
        developer,
        diagnosticTools,
        notifications: { info: vi.fn(), warning: vi.fn(), error: vi.fn() },
        device: { getAll: vi.fn(async () => ({ data: ANALYSIS_DEVICES })) },
        doctor: { runDiagnosis: vi.fn(async () => ({ data: [] })) },
        fileDownload: { triggerDownload: state.triggerDownload },
        console: { getDashboardUrl: () => '/dashboard/' },
        dialogService: {}
    } as unknown as SettingsContext;
    return { state, mock, api, ctx, i18n, logger, router, developer, diagnosticTools };
}

export function deviceAnalysisDescriptor(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        id: 'DEVICE_ANALYSIS',
        nameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name',
        descriptionKey: 'adminconsole.diagnostics.tools.deviceAnalysis.description',
        deviceRequired: true,
        contextFields: ['range', 'compare', 'unit', 'deviceId'],
        gating: 'DEVELOPER_MODE',
        maxDurationSeconds: 1800,
        defaultDurationSeconds: 600,
        resultType: 'EVENT_TIMELINE',
        cancelSupported: true,
        endSupported: true,
        abortSupported: false,
        availability: 'available',
        availabilityReason: null,
        runsUntilDisabled: false,
        paramFields: ['durationSeconds'],
        allowedDurationsSeconds: [300, 600, 900, 1800],
        preRollSeconds: 120,
        preRollMaxEvents: 500,
        preRollSupported: true,
        preRollReason: null,
        privacyNoteKey: 'adminconsole.diagnostics.tools.deviceAnalysis.privacyNote',
        notRecordedNoteKey: 'adminconsole.diagnostics.tools.deviceAnalysis.notRecordedNote',
        visibilityNoteKey: 'adminconsole.diagnostics.tools.deviceAnalysis.visibilityNote',
        retentionNoteKey: 'adminconsole.diagnostics.tools.deviceAnalysis.retentionNote',
        exceptionSupported: true,
        exceptionDefaultDurationSeconds: 300,
        exceptionMaxDurationSeconds: 1800,
        exceptionDurationsSeconds: [60, 300, 600, 900, 1800],
        exceptionLayers: ['dns', 'pattern', 'https', 'pf'],
        exceptionDeferredLayers: [],
        ...overrides
    };
}

export { settingsContextKey };
