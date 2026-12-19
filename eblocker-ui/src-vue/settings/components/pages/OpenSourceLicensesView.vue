<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

function goBack(): void {
    ctx.router.goToState('legal');
}

function goLibs(suffix: string): void {
    ctx.router.goToState('openSourceLicenses' + suffix);
}

const systemComponents = [
    { name: 'Armbian', href: 'http://www.armbian.com', fn: 'Debian for ARM boards', licensor: 'armbian.com and others', license: 'GPL v2 and others', licenseHref: 'http://www.gnu.org/licenses/gpl-2.0.html' },
    { name: 'Raspbian', href: 'http://www.raspbian.org', fn: 'Debian for Raspberry PI boards', licensor: 'raspbian.org and others', license: 'GPL v2 and others', licenseHref: 'http://www.gnu.org/licenses/gpl-2.0.html' },
    { name: 'Debian', href: 'http://www.debian.org', fn: 'Debian OS', licensor: 'debian.org and others', licenseKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.SYSTEM_COMPONENTS.LIST_DEBIAN', libs: 'Debian' },
    { name: 'OpenJDK', href: 'https://openjdk.java.net', fn: 'JDK', licensor: 'Oracle', license: 'GPL v2 with the Classpath Exception', licenseHref: 'https://openjdk.java.net/legal/gplv2+ce.html' },
    { name: 'Ruby', href: 'https://www.ruby-lang.org/en/', fn: 'Ruby Runtime', licensor: 'Yukihiro Matsumoto', license: 'Ruby License or 2-clause BSDL', licenseHref: 'https://www.ruby-lang.org/en/about/license.txt' },
    { name: 'Squid', href: 'http://squid-cache.org', fn: 'Caching proxy', licensor: 'squid-cache.org', license: 'GPL v2', licenseHref: 'http://www.gnu.org/licenses/gpl-2.0.html' },
    { name: 'Redis', href: 'http://redis.io', fn: 'Key-Value Database', licensor: 'Salvatore Sanfilippo and others', license: 'BSD-3', licenseHref: 'https://redis.io/topics/license' }
];

const additionalResources = [
    { name: 'Material Design Icons', href: 'https://github.com/google/material-design-icons', fn: 'Icons', licensor: 'Google', license: 'Creative Commons Attribution License', licenseHref: 'https://creativecommons.org/licenses/by/4.0/' },
    { name: 'Flag Icons', href: 'https://github.com/lipis/flag-icon-css', fn: 'Icons', licensor: 'Panayiotis Lipiridis', license: 'MIT License', licenseHref: 'https://github.com/lipis/flag-icon-css/blob/master/LICENSE' },
    { name: 'EasyList', href: 'https://easylist.adblockplus.org/', fn: 'Filter lists', licensor: 'The EasyList authors', license: 'GPL v3', licenseHref: 'http://www.gnu.org/licenses/gpl-3.0.html' },
    { name: 'Blacklists UT1', href: 'https://dsi.ut-capitole.fr/blacklists/index_en.php', fn: 'Filter lists', licensor: 'Université Toulouse 1 Capitole', license: 'Creative Commons Attribution-ShareAlike License', licenseHref: 'https://creativecommons.org/licenses/by-sa/4.0/' },
    { name: 'DuckDuckGo Tracker Radar', href: 'https://github.com/duckduckgo/tracker-radar/', fn: 'Surrogate URLs', licensor: 'Duck Duck Go, Inc', license: 'Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International License', licenseHref: 'https://creativecommons.org/licenses/by-nc-sa/4.0/' },
    { name: 'uBlock Origin', href: 'https://github.com/gorhill/uBlock/', fn: 'Surrogate scripts', licensor: 'The uBlock Origin authors', license: 'GPL v3', licenseHref: 'http://www.gnu.org/licenses/gpl-3.0.html' },
    { name: 'PhishTank', href: 'https://phishtank.com/', fn: 'Filter lists', licensor: 'OpenDNS', license: 'PhishTank Terms of Use', licenseHref: 'https://phishtank.com/terms.php' },
    { name: 'URLhaus', href: 'https://urlhaus.abuse.ch/', fn: 'Filter lists', licensor: 'abuse.ch', license: 'Creative Commons No Rights Reserved', licenseHref: 'https://creativecommons.org/share-your-work/public-domain/cc0' }
];
</script>

<template>
    <div class="settings-child-view settings-oss-view">
        <button v-if="ctx.security.isAuthenticated()" type="button" class="eb-button eb-button-secondary" @click="goBack">
            {{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.LABEL_BACK') }}
        </button>
        <h3>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.SYSTEM_COMPONENTS.TITLE') }}</h3>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.SYSTEM_COMPONENTS.COLUMN.MODULE') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.SYSTEM_COMPONENTS.COLUMN.FUNCTION') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.SYSTEM_COMPONENTS.COLUMN.LICENSOR') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.SYSTEM_COMPONENTS.COLUMN.LICENSE') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="item in systemComponents" :key="item.name">
                        <td><a :href="item.href" target="_blank" rel="noopener noreferrer">{{ item.name }}</a></td>
                        <td>{{ item.fn }}</td>
                        <td>{{ item.licensor }}</td>
                        <td>
                            <button v-if="item.libs" type="button" class="settings-link-button" @click="goLibs(item.libs)">
                                {{ i18n.t(item.licenseKey || '') }}
                            </button>
                            <a v-else :href="item.licenseHref" target="_blank" rel="noopener noreferrer">{{ item.license }}</a>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>

        <h3>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.THIRD_PARTY.TITLE') }}</h3>
        <ul class="settings-oss-links">
            <li><button type="button" class="settings-link-button" @click="goLibs('Java')">{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.JAVA.TITLE') }}</button></li>
            <li><button type="button" class="settings-link-button" @click="goLibs('CCPP')">{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.CCPP.TITLE') }}</button></li>
            <li><button type="button" class="settings-link-button" @click="goLibs('Javascript')">{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.JAVASCRIPT.TITLE') }}</button></li>
            <li><button type="button" class="settings-link-button" @click="goLibs('Ruby')">{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.RUBY.TITLE') }}</button></li>
        </ul>

        <h3>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.ADDITIONAL_RESOURCES.TITLE') }}</h3>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.ADDITIONAL_RESOURCES.COLUMN.MODULE') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.ADDITIONAL_RESOURCES.COLUMN.FUNCTION') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.ADDITIONAL_RESOURCES.COLUMN.LICENSOR') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.ADDITIONAL_RESOURCES.COLUMN.LICENSE') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="item in additionalResources" :key="item.name">
                        <td><a :href="item.href" target="_blank" rel="noopener noreferrer">{{ item.name }}</a></td>
                        <td>{{ item.fn }}</td>
                        <td>{{ item.licensor }}</td>
                        <td><a :href="item.licenseHref" target="_blank" rel="noopener noreferrer">{{ item.license }}</a></td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
