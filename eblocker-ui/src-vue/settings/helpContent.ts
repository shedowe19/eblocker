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

/*
 * Translation keys of the legacy help templates. The help dialogs enable the
 * opt-in richText mode, which renders whitelisted formatting tags through
 * SafeRichText (Vue VNodes, never v-html) while discarding unsafe markup.
 */
export interface HelpContent { titleKey?: string; keys: string[]; }

export const helpContent: Record<string, HelpContent> = {
  "devices/discovery/help-device-search.template.html": {
    "titleKey": "HELP_ICON.DEVICE.DISCOVER.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.DEVICE.DISCOVER.OVERVIEW.P1"
    ]
  },
  "devices/list/help-devices-list.template.html": {
    "titleKey": "HELP_ICON.DEVICE.LIST.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.DEVICE.LIST.OVERVIEW.P1",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.DEVICE.LIST.DETAILS.P1",
      "HELP_ICON.DEVICE.LIST.DETAILS.P2",
      "HELP_ICON.DEVICE.LIST.ADDITIONAL.P1"
    ]
  },
  "dns/local/help-dns-local.template.html": {
    "titleKey": "HELP_ICON.DNS.LOCAL.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.DNS.LOCAL.OVERVIEW.P1",
      "HELP_ICON.DNS.LOCAL.OVERVIEW.P2"
    ]
  },
  "dns/server/help-dns-server.template.html": {
    "titleKey": "HELP_ICON.DNS.SERVER.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.DNS.SERVER.OVERVIEW.P1",
      "HELP_ICON.DNS.SERVER.OVERVIEW.P2_URL",
      "HELP_ICON.DNS.SERVER.OVERVIEW.P2_TEXT"
    ]
  },
  "dns/status/help-dns-status.template.html": {
    "titleKey": "HELP_ICON.DNS.STATUS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.DNS.STATUS.OVERVIEW.P1",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P2",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P3_LABEL",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P3_TEXT",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P4_LABEL",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P4_TEXT",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P5_LABEL",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P5_TEXT",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P6",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P_SECURE_TEXT",
      "HELP_ICON.DNS.STATUS.OVERVIEW.P_ENCRYPTED"
    ]
  },
  "filters/advanced/help-filters-advanced.template.html": {
    "titleKey": "HELP_ICON.FILTER.ADVANCED.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.ADVANCED.OVERVIEW.P1",
      "HELP_ICON.FILTER.ADVANCED.OVERVIEW.P2"
    ]
  },
  "filters/advanced/help-filters-captive-portal.template.html": {
    "titleKey": "HELP_ICON.FILTER.CAPTIVE_PORTAL.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.CAPTIVE_PORTAL.OVERVIEW.P1",
      "HELP_ICON.FILTER.CAPTIVE_PORTAL.OVERVIEW.P2",
      "HELP_ICON.FILTER.CAPTIVE_PORTAL.OVERVIEW.P3",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "filters/advanced/help-filters-do-not-track.html": {
    "titleKey": "HELP_ICON.FILTER.DO_NOT_TRACK.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.DO_NOT_TRACK.OVERVIEW.P1",
      "HELP_ICON.FILTER.DO_NOT_TRACK.OVERVIEW.P2",
      "HELP_ICON.FILTER.DO_NOT_TRACK.OVERVIEW.P3",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "filters/advanced/help-filters-referrer.html": {
    "titleKey": "HELP_ICON.FILTER.REFERRER.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.REFERRER.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.FILTER.REFERRER.OVERVIEW.P2"
    ]
  },
  "filters/advanced/help-filters-web-compression.template.html": {
    "titleKey": "HELP_ICON.FILTER.COMPRESSION.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.COMPRESSION.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "filters/advanced/help-filters-web-rtc.template.html": {
    "titleKey": "HELP_ICON.FILTER.WEB_RTC.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.WEB_RTC.OVERVIEW.P1",
      "HELP_ICON.FILTER.WEB_RTC.OVERVIEW.P2",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "filters/overview/help-filters-content.template.html": {
    "titleKey": "HELP_ICON.FILTER.CONTENT.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.CONTENT.OVERVIEW.P1",
      "HELP_ICON.FILTER.CONTENT.OVERVIEW.P2"
    ]
  },
  "filters/overview/help-filters-malware.template.html": {
    "titleKey": "HELP_ICON.FILTER.MALWARE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.MALWARE.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.FILTER.MALWARE.DETAILS.P1",
      "HELP_ICON.FILTER.MALWARE.DETAILS.P2"
    ]
  },
  "filters/overview/help-filters-pattern.template.html": {
    "titleKey": "HELP_ICON.FILTER.PATTERN.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.PATTERN.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.FILTER.PATTERN.DETAILS.P1",
      "HELP_ICON.FILTER.PATTERN.DETAILS.P2"
    ]
  },
  "filters/overview/help-filters-plug-and-play.template.html": {
    "titleKey": "HELP_ICON.FILTER.PLUG_AND_PLAY_FILTER.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.PLUG_AND_PLAY_FILTER.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.FILTER.PLUG_AND_PLAY_FILTER.DETAILS.P1",
      "HELP_ICON.FILTER.PLUG_AND_PLAY_FILTER.DETAILS.P2"
    ]
  },
  "filters/overview/help-filters-status.template.html": {
    "titleKey": "HELP_ICON.FILTER.STATUS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.FILTER.STATUS.OVERVIEW.P1",
      "HELP_ICON.FILTER.STATUS.OVERVIEW.P2",
      "HELP_ICON.FILTER.STATUS.OVERVIEW.P3",
      "HELP_ICON.FILTER.STATUS.OVERVIEW.P4"
    ]
  },
  "help/help-icon.component.html": {
    "keys": [
      "HELP_ICON.ICON",
      "HELP_ICON.BUTTON.CLOSE"
    ]
  },
  "help/help-inline.component.html": {
    "keys": [
      "HELP_ICON.BUTTON.CLOSE"
    ]
  },
  "home/license/help-license-local.template.html": {
    "titleKey": "HELP_ICON.HOME.LICENSE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.HOME.LICENSE.OVERVIEW.LOCAL",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.HOME.LICENSE.DETAILS.LOCAL"
    ]
  },
  "home/license/help-license.template.html": {
    "titleKey": "HELP_ICON.HOME.LICENSE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.HOME.LICENSE.OVERVIEW.P1",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.HOME.LICENSE.DETAILS.P1",
      "HELP_ICON.HOME.LICENSE.DETAILS.P2",
      "HELP_ICON.HOME.LICENSE.DETAILS.P3_PRE",
      "HELP_ICON.HOME.LICENSE.DETAILS.P3_MAIL",
      "HELP_ICON.HOME.LICENSE.DETAILS.P3_POST"
    ]
  },
  "home/update/help-update.template.html": {
    "titleKey": "HELP_ICON.HOME.UPDATE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HOME.UPDATE.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "ipAnon/tor/help-tor.template.html": {
    "titleKey": "HELP_ICON.ANON.TOR.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.ANON.TOR.OVERVIEW.P1",
      "HELP_ICON.ANON.TOR.OVERVIEW.P2",
      "HELP_ICON.ANON.TOR.OVERVIEW.P3",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.ANON.TOR.DETAILS.P1",
      "HELP_ICON.TAB.ADDITIONAL",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P1",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P2",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P3_PRE",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P3_TOR_LINK_URL",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P3_TOR_LINK_TEXT",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P3_MIDDLE",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P3_TOR_FAQ_URL",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P3_TOR_FAQ_TEXT",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P4_PRE",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P4_DONATE_URL",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P4_DONATE_TEXT",
      "HELP_ICON.ANON.TOR.ADDITIONAL.P4_POST"
    ]
  },
  "ipAnon/vpn/help-keep-alive.template.html": {
    "titleKey": "HELP_ICON.ANON.VPN_KEEP_ALIVE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.ANON.VPN_KEEP_ALIVE.OVERVIEW.P1",
      "HELP_ICON.ANON.VPN_KEEP_ALIVE.OVERVIEW.P2",
      "HELP_ICON.ANON.VPN_KEEP_ALIVE.OVERVIEW.LINK_URL",
      "HELP_ICON.ANON.VPN_KEEP_ALIVE.OVERVIEW.LINK_TEXT"
    ]
  },
  "ipAnon/vpn/help-vpn.template.html": {
    "titleKey": "HELP_ICON.ANON.VPN.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.ANON.VPN.OVERVIEW.P1",
      "HELP_ICON.ANON.VPN.OVERVIEW.P2_PRE",
      "HELP_ICON.ANON.VPN.OVERVIEW.P2_LIST_URL",
      "HELP_ICON.ANON.VPN.OVERVIEW.P2_LIST_TEXT",
      "HELP_ICON.ANON.VPN.OVERVIEW.P3_PRE",
      "HELP_ICON.ANON.VPN.OVERVIEW.P3_SUPPORT",
      "HELP_ICON.ANON.VPN.OVERVIEW.P3_POST",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.ANON.VPN.DETAILS.P1",
      "HELP_ICON.TAB.ADDITIONAL"
    ]
  },
  "network/settings/help-network.template.html": {
    "titleKey": "HELP_ICON.NETWORK.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.NETWORK.OVERVIEW.P1",
      "HELP_ICON.NETWORK.OVERVIEW.P2_PRE",
      "HELP_ICON.NETWORK.OVERVIEW.P2_LINK_URL",
      "HELP_ICON.NETWORK.OVERVIEW.P2_LINK_TEXT",
      "HELP_ICON.NETWORK.OVERVIEW.P2_POST",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.NETWORK.DETAILS.P1",
      "HELP_ICON.NETWORK.DETAILS.P2",
      "HELP_ICON.NETWORK.DETAILS.P3",
      "HELP_ICON.NETWORK.DETAILS.P4",
      "HELP_ICON.NETWORK.DETAILS.P5",
      "HELP_ICON.NETWORK.DETAILS.P6",
      "HELP_ICON.TAB.ADDITIONAL"
    ]
  },
  "network/settingsIp6/help-network-ipv6.template.html": {
    "titleKey": "HELP_ICON.NETWORK_IPV6.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.NETWORK_IPV6.OVERVIEW.P1",
      "HELP_ICON.NETWORK_IPV6.OVERVIEW.P2",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.NETWORK_IPV6.DETAILS.P1",
      "HELP_ICON.NETWORK_IPV6.DETAILS.P2",
      "HELP_ICON.NETWORK_IPV6.DETAILS.P3",
      "HELP_ICON.NETWORK_IPV6.DETAILS.P4",
      "HELP_ICON.NETWORK_IPV6.DETAILS.P5",
      "HELP_ICON.NETWORK_IPV6.DETAILS.P6",
      "HELP_ICON.TAB.ADDITIONAL"
    ]
  },
  "parentalControl/blacklists/help-blacklist.template.html": {
    "titleKey": "HELP_ICON.PARENTAL_CONTROL.BLACKLIST.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.PARENTAL_CONTROL.BLACKLIST.OVERVIEW.P1",
      "HELP_ICON.PARENTAL_CONTROL.BLACKLIST.OVERVIEW.P2",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.PARENTAL_CONTROL.BLACKLIST.DETAILS.P1",
      "HELP_ICON.TAB.ADDITIONAL"
    ]
  },
  "parentalControl/users/help-user.template.html": {
    "titleKey": "HELP_ICON.PARENTAL_CONTROL.USER.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.PARENTAL_CONTROL.USER.OVERVIEW.P1",
      "HELP_ICON.PARENTAL_CONTROL.USER.OVERVIEW.P2",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.PARENTAL_CONTROL.USER.DETAILS.P1",
      "HELP_ICON.TAB.ADDITIONAL"
    ]
  },
  "parentalControl/whitelists/help-whitelist.template.html": {
    "titleKey": "HELP_ICON.PARENTAL_CONTROL.WHITELIST.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.PARENTAL_CONTROL.WHITELIST.OVERVIEW.P1",
      "HELP_ICON.PARENTAL_CONTROL.WHITELIST.OVERVIEW.P2",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.PARENTAL_CONTROL.WHITELIST.DETAILS.P1",
      "HELP_ICON.TAB.ADDITIONAL"
    ]
  },
  "ssl/certificate/help-ssl-cert.template.html": {
    "titleKey": "HELP_ICON.HTTPS.CERTIFICATE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HTTPS.CERTIFICATE.OVERVIEW.P1",
      "HELP_ICON.HTTPS.CERTIFICATE.OVERVIEW.P2"
    ]
  },
  "ssl/fails/help-ssl-fails.template.html": {
    "titleKey": "HELP_ICON.HTTPS.FAILS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HTTPS.FAILS.OVERVIEW.P1"
    ]
  },
  "ssl/manualRecording/help-ssl-record.template.html": {
    "titleKey": "HELP_ICON.HTTPS.RECORD.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HTTPS.RECORD.OVERVIEW.P1",
      "HELP_ICON.HTTPS.RECORD.OVERVIEW.P2",
      "HELP_ICON.HTTPS.RECORD.OVERVIEW.P3",
      "HELP_ICON.HTTPS.RECORD.OVERVIEW.P4",
      "HELP_ICON.HTTPS.RECORD.OVERVIEW.P5"
    ]
  },
  "ssl/status/help-ssl-status.template.html": {
    "titleKey": "HELP_ICON.HTTPS.STATUS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HTTPS.STATUS.OVERVIEW.P1",
      "HELP_ICON.HTTPS.STATUS.OVERVIEW.P2",
      "HELP_ICON.HTTPS.STATUS.OVERVIEW.P3",
      "HELP_ICON.HTTPS.STATUS.OVERVIEW.P4",
      "HELP_ICON.HTTPS.STATUS.OVERVIEW.P5"
    ]
  },
  "ssl/trustedApps/help-ssl-apps.template.html": {
    "titleKey": "HELP_ICON.HTTPS.TRUSTED_APPS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HTTPS.TRUSTED_APPS.OVERVIEW.P1",
      "HELP_ICON.HTTPS.TRUSTED_APPS.OVERVIEW.P2",
      "HELP_ICON.HTTPS.TRUSTED_APPS.OVERVIEW.P3"
    ]
  },
  "ssl/trustedDomains/help-ssl-domains.template.html": {
    "titleKey": "HELP_ICON.HTTPS.TRUSTED_DOMAINS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.HTTPS.TRUSTED_DOMAINS.OVERVIEW.P1",
      "HELP_ICON.HTTPS.TRUSTED_DOMAINS.OVERVIEW.P2",
      "HELP_ICON.HTTPS.TRUSTED_DOMAINS.OVERVIEW.P3"
    ]
  },
  "system/adminPassword/help-admin-password.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.ADMIN_PW.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.ADMIN_PW.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "system/configBackup/help-backup.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.BACKUP.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.BACKUP.OVERVIEW.P1",
      "HELP_ICON.SYSTEM.BACKUP.OVERVIEW.P2",
      "HELP_ICON.SYSTEM.BACKUP.OVERVIEW.P3"
    ]
  },
  "system/diagnostics/help-diagnostics.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.DIAGNOSTICS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.DIAGNOSTICS.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.SYSTEM.DIAGNOSTICS.OVERVIEW.P2"
    ]
  },
  "system/events/help-events.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.EVENTS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.EVENTS.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "system/reset/help-reset.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.RESET.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.RESET.OVERVIEW.P1"
    ]
  },
  "system/status/help-status.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.STATUS.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.STATUS.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "system/timeLang/help-time-language.template.html": {
    "titleKey": "HELP_ICON.SYSTEM.TIME_LANG.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.SYSTEM.TIME_LANG.OVERVIEW.P1",
      "HELP_ICON.TAB.OVERVIEW"
    ]
  },
  "vpnHome/status/help-vpn-home.template.html": {
    "titleKey": "HELP_ICON.MOBILE.OVERVIEW.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.MOBILE.OVERVIEW.P1",
      "HELP_ICON.MOBILE.OVERVIEW.P2",
      "HELP_ICON.MOBILE.OVERVIEW.P3",
      "HELP_ICON.MOBILE.OVERVIEW.P4",
      "HELP_ICON.MOBILE.OVERVIEW.P5",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.MOBILE.DETAILS.P1",
      "HELP_ICON.MOBILE.DETAILS.P2",
      "HELP_ICON.MOBILE.DETAILS.P3",
      "HELP_ICON.MOBILE.DETAILS.P4",
      "HELP_ICON.MOBILE.DETAILS.P5_PRE",
      "HELP_ICON.MOBILE.DETAILS.P5_LINK_URL",
      "HELP_ICON.MOBILE.DETAILS.P5_LINK_TEXT",
      "HELP_ICON.MOBILE.DETAILS.P5_POST",
      "HELP_ICON.TAB.ADDITIONAL",
      "HELP_ICON.MOBILE.TITLE"
    ]
  },
  "vpnHome/wizard/help-port-forwarding-auto.template.html": {
    "titleKey": "HELP_ICON.PORT_FORWARDING.OVERVIEW.AUTO.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.AUTO.P1",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.AUTO.P2",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.AUTO.LINK_URL",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.LINK_TEXT",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.PORT_FORWARDING.DETAILS.P1"
    ]
  },
  "vpnHome/wizard/help-port-forwarding-manual.template.html": {
    "titleKey": "HELP_ICON.PORT_FORWARDING.OVERVIEW.MANUAL.TITLE",
    "keys": [
      "HELP_ICON.TAB.OVERVIEW",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.MANUAL.P1",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.MANUAL.P2",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.MANUAL.LINK_URL",
      "HELP_ICON.PORT_FORWARDING.OVERVIEW.LINK_TEXT",
      "HELP_ICON.TAB.DETAILS",
      "HELP_ICON.PORT_FORWARDING.DETAILS.P1"
    ]
  }
};
