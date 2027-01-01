<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, type Component } from 'vue';
import { settingsContextKey } from '../context';
import AccessContingentDialog from './dialogs/AccessContingentDialog.vue';
import AccessRestrictionsDialog from './dialogs/AccessRestrictionsDialog.vue';
import AccessUsageDialog from './dialogs/AccessUsageDialog.vue';
import AddDomainToAppDialog from './dialogs/AddDomainToAppDialog.vue';
import AnalysisDetailsDialog from './dialogs/AnalysisDetailsDialog.vue';
import BlockerListDialog from './dialogs/BlockerListDialog.vue';
import ConfigBackupExportDialog from './dialogs/ConfigBackupExportDialog.vue';
import ConfigBackupExportToDriveDialog from './dialogs/ConfigBackupExportToDriveDialog.vue';
import ConfigBackupImportDialog from './dialogs/ConfigBackupImportDialog.vue';
import ConfirmDialog from './dialogs/ConfirmDialog.vue';
import DnsRecordDialog from './dialogs/DnsRecordDialog.vue';
import DnsServerDialog from './dialogs/DnsServerDialog.vue';
import DomainIpRangeDialog from './dialogs/DomainIpRangeDialog.vue';
import ElementHidingRulesDialog from './dialogs/ElementHidingRulesDialog.vue';
import ExpertConfirmDialog from './dialogs/ExpertConfirmDialog.vue';
import FilterAddDialog from './dialogs/FilterAddDialog.vue';
import InformationDialog from './dialogs/InformationDialog.vue';
import MobileSaveConfirmDialog from './dialogs/MobileSaveConfirmDialog.vue';
import NetworkContentDialog from './dialogs/NetworkContentDialog.vue';
import NetworkModeDialog from './dialogs/NetworkModeDialog.vue';
import PasswordDialog from './dialogs/PasswordDialog.vue';
import PinResetConfirmDialog from './dialogs/PinResetConfirmDialog.vue';
import PromptDialog from './dialogs/PromptDialog.vue';
import RebootNowDialog from './dialogs/RebootNowDialog.vue';
import RegistrationResetDialog from './dialogs/RegistrationResetDialog.vue';
import SetPinDialog from './dialogs/SetPinDialog.vue';
import SetUpdateTimeDialog from './dialogs/SetUpdateTimeDialog.vue';
import SslExactDialog from './dialogs/SslExactDialog.vue';
import SslTestOnceDialog from './dialogs/SslTestOnceDialog.vue';
import SslWizardDialog from './dialogs/SslWizardDialog.vue';
import TasksConfigDialog from './dialogs/TasksConfigDialog.vue';
import TorActivationDialog from './dialogs/TorActivationDialog.vue';
import TorCountriesDialog from './dialogs/TorCountriesDialog.vue';
import TrustedAppAddDialog from './dialogs/TrustedAppAddDialog.vue';
import TrustedDomainDialog from './dialogs/TrustedDomainDialog.vue';
import UpdateLicenseDialog from './dialogs/UpdateLicenseDialog.vue';
import UpdateStartDialog from './dialogs/UpdateStartDialog.vue';
import UserAddDeviceDialog from './dialogs/UserAddDeviceDialog.vue';
import UserAddDialog from './dialogs/UserAddDialog.vue';
import UserRoleDialog from './dialogs/UserRoleDialog.vue';
import VpnEditDialog from './dialogs/VpnEditDialog.vue';
import VpnTestDialog from './dialogs/VpnTestDialog.vue';

const ctx = inject(settingsContextKey)!;

const dialogComponents: Record<string, Component> = {
    confirm: ConfirmDialog,
    information: InformationDialog,
    prompt: PromptDialog,
    password: PasswordDialog,
    updateLicense: UpdateLicenseDialog,
    updateStartConfirm: UpdateStartDialog,
    rebootNowConfirm: RebootNowDialog,
    setUpdateTime: SetUpdateTimeDialog,
    configBackupExport: ConfigBackupExportDialog,
    configBackupImport: ConfigBackupImportDialog,
    configBackupExportToDrive: ConfigBackupExportToDriveDialog,
    registrationReset: RegistrationResetDialog,
    userAdd: UserAddDialog,
    userRoleEdit: UserRoleDialog,
    userAddDevice: UserAddDeviceDialog,
    accessRestrictions: AccessRestrictionsDialog,
    accessContingent: AccessContingentDialog,
    accessUsage: AccessUsageDialog,
    filterAdd: FilterAddDialog,
    setPin: SetPinDialog,
    pinResetConfirm: PinResetConfirmDialog,
    blockerList: BlockerListDialog,
    elementHidingRules: ElementHidingRulesDialog,
    trustedAppAdd: TrustedAppAddDialog,
    addDomainToApp: AddDomainToAppDialog,
    trustedDomainAddEdit: TrustedDomainDialog,
    dnsServer: DnsServerDialog,
    dnsRecord: DnsRecordDialog,
    torCountries: TorCountriesDialog,
    sslWizard: SslWizardDialog,
    sslTestOnce: SslTestOnceDialog,
    sslExact: SslExactDialog,
    domainIpRange: DomainIpRangeDialog,
    analysisDetails: AnalysisDetailsDialog,
    networkMode: NetworkModeDialog,
    networkContent: NetworkContentDialog,
    expertConfirm: ExpertConfirmDialog,
    vpnEdit: VpnEditDialog,
    vpnTest: VpnTestDialog,
    mobileSaveConfirm: MobileSaveConfirmDialog,
    tasksConfig: TasksConfigDialog,
    torActivation: TorActivationDialog
};

function componentFor(kind: string): Component {
    return dialogComponents[kind] || InformationDialog;
}
</script>

<template>
    <template v-for="entry in ctx.dialog.entries" :key="entry.id">
        <component :is="componentFor(entry.kind)" :entry="entry" />
    </template>
</template>
