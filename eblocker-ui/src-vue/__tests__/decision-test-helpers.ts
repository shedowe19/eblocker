import type {
    DecisionCoverageDto,
    DecisionItemDto,
    DecisionResponseDto,
    DecisionSummaryDto
} from '../settings/services/firewallDecisions';

export const DECISION_FROM = '2030-01-01T09:00:00Z';
export const DECISION_TO = '2030-01-01T10:00:00Z';
export const DECISION_START = '2030-01-01T08:00:00Z';
export const DECISION_RETENTION_START = '2029-12-31T10:00:00Z';

export function decisionLayers(): DecisionCoverageDto['layers'] {
    return [
        { layer: 'DNS', status: 'measured', reason: null, events: 2 },
        { layer: 'ACL', status: 'measured', reason: null, events: 1 },
        { layer: 'PATTERN', status: 'measured', reason: null, events: 1 },
        { layer: 'TLS', status: 'missing', reason: 'not_instrumented', events: 0 },
        { layer: 'QUIC', status: 'missing', reason: 'not_instrumented', events: 0 }
    ];
}

export function decisionItem(overrides: Record<string, unknown> = {}): Record<string, unknown> {
    return {
        id: 'device:bc24116fd8d3:1042',
        ts: '2030-01-01T09:42:10.412Z',
        device: { id: 'device:bc24116fd8d3', name: 'Living Room' },
        target: 'music.amazon.de',
        layer: 'PATTERN',
        source: 'pattern',
        decision: 'blocked',
        rule: {
            type: 'pattern',
            ruleId: '||ads.example^',
            listId: 7,
            listName: 'Test pattern list',
            ruleDefinition: '||ads.example^',
            profileId: 3,
            scope: null
        },
        ruleState: 'not_verifiable_indexed',
        targetClass: 'blocked',
        partialReasons: [],
        stageMix: false,
        jump: { kind: 'filterList', listId: 7, ruleId: '||ads.example^', highlight: '||ads.example^' },
        ...overrides
    };
}

export function connectionDecisionItem(overrides: Record<string, unknown> = {}): Record<string, unknown> {
    const item = decisionItem({
        id: 'device:1:2001',
        ts: '2030-01-01T09:44:00.000Z',
        target: 'music.amazon.de',
        layer: 'TLS',
        source: 'sink-tls',
        decision: 'allowed',
        kind: 'connection',
        rule: {
            type: 'none', ruleId: null, listId: null, listName: null,
            ruleDefinition: null, profileId: null, scope: null
        },
        ruleState: 'no_rule',
        partialReasons: [],
        stageMix: false,
        jump: { kind: 'none' },
        ...overrides
    });
    if (!Object.prototype.hasOwnProperty.call(overrides, 'targetClass')) {
        delete item.targetClass;
    }
    return item;
}

export function defaultDecisionItems(): Record<string, unknown>[] {
    return [
        decisionItem({
            id: 'device:1:1044',
            ts: '2030-01-01T09:43:10.412Z',
            device: { id: 'device:1', name: 'Living Room' },
            target: 'mix.example',
            layer: 'DNS',
            source: 'request-handler',
            decision: 'blocked',
            rule: {
                type: 'list', ruleId: null, listId: 7, listName: 'Test domain list',
                ruleDefinition: null, profileId: 3, scope: null
            },
            ruleState: 'active',
            targetClass: 'partiallyBlocked',
            partialReasons: ['mixedTime'],
            stageMix: false,
            jump: { kind: 'filterList', listId: 7, highlight: 'mix.example' }
        }),
        decisionItem({
            id: 'device:2:1043',
            ts: '2030-01-01T09:42:50.000Z',
            device: { id: 'device:2', name: 'Office' },
            target: 'mix.example',
            layer: 'DNS',
            source: 'request-handler',
            decision: 'allowed',
            rule: {
                type: 'none', ruleId: null, listId: null, listName: null,
                ruleDefinition: null, profileId: null, scope: null
            },
            ruleState: 'no_rule',
            targetClass: 'partiallyBlocked',
            partialReasons: ['mixedDevices'],
            stageMix: false,
            jump: { kind: 'none' }
        }),
        decisionItem({
            id: 'device:1:1042',
            ts: '2030-01-01T09:42:10.412Z',
            device: { id: 'device:1', name: 'Living Room' },
            target: 'stage.example',
            layer: 'PATTERN',
            source: 'pattern',
            decision: 'blocked',
            rule: {
                type: 'pattern', ruleId: '||stage.example^', listId: 9, listName: 'Patterns',
                ruleDefinition: '||stage.example^', profileId: 3, scope: null
            },
            ruleState: 'not_verifiable_indexed',
            targetClass: 'blocked',
            partialReasons: [],
            stageMix: true,
            jump: { kind: 'filterList', listId: 9, ruleId: '||stage.example^', highlight: '||stage.example^' }
        })
    ];
}

export function decisionResponse(overrides: Record<string, unknown> = {}): Record<string, unknown> {
    const items = overrides.items !== undefined ? overrides.items : defaultDecisionItems();
    const summary: Record<string, unknown> = {
        attempts: 4,
        allowed: 1,
        blocked: 3,
        targets: 2,
        partialTargets: 1,
        stageMixTargets: 1,
        scanTruncated: false,
        ...(overrides.summary as Record<string, unknown> | undefined || {})
    };
    const coverage: Record<string, unknown> = {
        decisionStart: DECISION_START,
        recordingEnabled: true,
        truncated: false,
        dropped: 0,
        sources: [
            { id: 'pf.decisions', status: 'measured', reason: null, captureStart: DECISION_START }
        ],
        layers: decisionLayers(),
        ...(overrides.coverage as Record<string, unknown> | undefined || {})
    };
    const context: Record<string, unknown> = {
        from: DECISION_FROM,
        to: DECISION_TO,
        timezone: 'Europe/Berlin',
        deviceId: null,
        retentionStart: DECISION_RETENTION_START,
        ...(overrides.context as Record<string, unknown> | undefined || {})
    };
    const page: Record<string, unknown> = {
        limit: 50,
        hasMore: false,
        nextCursor: null,
        scanned: 4,
        ...(overrides.page as Record<string, unknown> | undefined || {})
    };
    return {
        context,
        coverage,
        summary,
        items,
        page
    };
}

export function typedDecisionResponse(overrides: Record<string, unknown> = {}): DecisionResponseDto {
    const raw = decisionResponse(overrides);
    return raw as unknown as DecisionResponseDto;
}

export function typedDecisionItem(overrides: Record<string, unknown> = {}): DecisionItemDto {
    return decisionItem(overrides) as unknown as DecisionItemDto;
}

export function typedDecisionSummary(overrides: Record<string, unknown> = {}): DecisionSummaryDto {
    return {
        attempts: 4,
        allowed: 1,
        blocked: 3,
        targets: 2,
        partialTargets: 1,
        stageMixTargets: 1,
        scanTruncated: false,
        ...overrides
    } as DecisionSummaryDto;
}
