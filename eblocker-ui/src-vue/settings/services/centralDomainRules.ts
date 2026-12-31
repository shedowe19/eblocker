import type { ApiResponse } from '../../shared/api/http';
import type { I18n } from '../../shared/i18n';
import { errorStatus, type AdminApiClient } from './AdminApi';

export const CENTRAL_DOMAIN_RULES_PATH = '/api/adminconsole/centraldomainrules';
export const CENTRAL_DOMAIN_RULES_PREVIEW_PATH = CENTRAL_DOMAIN_RULES_PATH + '/preview';

export type CentralDomainRuleAction = 'ALLOW' | 'BLOCK';
export type CentralDomainRuleScope = 'DEVICE' | 'USER';

export interface CentralDomainRuleRequest {
    domain: string;
    action: CentralDomainRuleAction;
    includeSubdomains: boolean;
    scope: CentralDomainRuleScope;
    deviceId?: string;
    userId?: number;
    confirmConflict?: boolean;
}

export interface CentralAffectedDevice {
    id?: string;
    name?: string;
    assignedUser?: number;
    operatingUser?: number;
    enabled?: boolean;
    paused?: boolean;
    filterMode?: string;
    filterAdsEnabled?: boolean;
    filterTrackersEnabled?: boolean;
    malwareFilterEnabled?: boolean;
    sslEnabled?: boolean;
    matchedBy?: string[];
}

export type CentralConflictType =
    'DUPLICATE'
    | 'OPPOSITE_CENTRAL'
    | 'SAME_ACTION_OVERLAP'
    | 'LOCAL_ALLOW'
    | 'LOCAL_BLOCK';

export interface CentralConflict {
    type: CentralConflictType;
    domain?: string;
    action?: CentralDomainRuleAction;
    ruleId?: number;
    scope?: CentralDomainRuleScope;
    deviceId?: string;
    userId?: number;
    localUserId?: number;
    localUserName?: string;
    requiresConfirmation?: boolean;
    blocking?: boolean;
    deviceIds?: string[];
}

export interface CentralProtectionRequirement {
    code: string;
    deviceId?: string;
    deviceName?: string;
}

export interface CentralDomainRulePreview {
    domain: string;
    action: CentralDomainRuleAction;
    includeSubdomains: boolean;
    scope: CentralDomainRuleScope;
    deviceId?: string;
    userId?: number;
    affectedDevices: CentralAffectedDevice[];
    conflicts: CentralConflict[];
    protectionRequirements: CentralProtectionRequirement[];
    requiresConfirmation: boolean;
    blocked: boolean;
}

export interface CentralDomainRule {
    id?: number;
    domain: string;
    action: CentralDomainRuleAction;
    includeSubdomains: boolean;
    scope: CentralDomainRuleScope;
    deviceId?: string;
    userId?: number;
    createdAt?: string;
    replacedRules?: CentralDomainRule[];
}

export interface CentralDomainRuleView {
    rule: CentralDomainRule;
    affectedDevices: CentralAffectedDevice[];
    conflicts: CentralConflict[];
    canUndo: boolean;
}

export interface CentralDomainRuleUndoResponse {
    removedRuleId?: number;
    restoredRules: CentralDomainRuleView[];
}

export class CentralDomainRulesService {
    constructor(private readonly api: AdminApiClient) {}

    async listRules(): Promise<CentralDomainRuleView[]> {
        const response = await this.api.get<CentralDomainRuleView[]>(CENTRAL_DOMAIN_RULES_PATH);
        return Array.isArray(response.data) ? response.data : [];
    }

    async preview(request: CentralDomainRuleRequest): Promise<CentralDomainRulePreview> {
        const response = await this.api.post<CentralDomainRulePreview>(CENTRAL_DOMAIN_RULES_PREVIEW_PATH, request);
        return response.data;
    }

    async apply(request: CentralDomainRuleRequest): Promise<ApiResponse<CentralDomainRuleView>> {
        return this.api.post<CentralDomainRuleView>(CENTRAL_DOMAIN_RULES_PATH, request);
    }

    async deleteRule(ruleId: number): Promise<ApiResponse<CentralDomainRuleView>> {
        return this.api.delete<CentralDomainRuleView>(CENTRAL_DOMAIN_RULES_PATH + '/' + ruleId);
    }

    async undoRule(ruleId: number): Promise<ApiResponse<CentralDomainRuleUndoResponse>> {
        return this.api.post<CentralDomainRuleUndoResponse>(CENTRAL_DOMAIN_RULES_PATH + '/' + ruleId + '/undo', {});
    }
}

export function centralRuleErrorKey(error: unknown, fallbackKey: string): string {
    const status = errorStatus(error);
    if (status === 400) {
        return 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.INVALID';
    }
    if (status === 404) {
        return 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.NOT_FOUND';
    }
    if (status === 409) {
        return 'ADMINCONSOLE.DEVICES_LIST.DETAILS.RULES.ERROR.CONFLICT';
    }
    return fallbackKey;
}

export function centralRuleErrorText(i18n: I18n, error: unknown, fallbackKey: string): string {
    return i18n.t(centralRuleErrorKey(error, fallbackKey));
}

