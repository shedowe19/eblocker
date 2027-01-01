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
import { quickAnswersFor } from './quickAnswers';
import { BRANDING, type BrandingLanguage } from './branding';

/*
 * Bundled inline help for the settings SPA. The articles are intentionally
 * stored as plain structured data so that they render offline, are fully
 * searchable in both UI languages and do not depend on external sites,
 * iframes or images.
 */
export type HelpLanguage = BrandingLanguage;

export interface HelpSection {
    heading: string;
    paragraphs?: string[];
    bullets?: string[];
}

export interface HelpTopic {
    id: string;
    categoryId: string;
    related?: string[];
    keywords?: string[];
    title: Record<HelpLanguage, string>;
    summary: Record<HelpLanguage, string>;
    sections: Record<HelpLanguage, HelpSection[]>;
}

export interface HelpCategory {
    id: string;
    title: Record<HelpLanguage, string>;
}

export const helpCategories: HelpCategory[] = [
    {
        id: 'basics',
        title: { en: 'Getting started', de: 'Erste Schritte' }
    },
    {
        id: 'protection',
        title: { en: 'Blocking & filtering', de: 'Blockieren & Filtern' }
    },
    {
        id: 'privacy',
        title: { en: 'Privacy & anonymization', de: 'Privatsphäre & Anonymisierung' }
    },
    {
        id: 'system',
        title: { en: 'System & help', de: 'System & Hilfe' }
    }
];

export const helpTopics: HelpTopic[] = [
    {
        id: 'overview',
        categoryId: 'basics',
        related: ['dashboard', 'edition', 'troubleshooting'],
        keywords: ['eBlockerOS', 'home network', 'Heimnetz', 'Raspberry Pi', 'VM', 'appliance', 'overview'],
        title: {
            en: 'What is eBlockerOS?',
            de: 'Was ist eBlockerOS?'
        },
        summary: {
            en: 'Central privacy and network protection for your whole home network – running on a Raspberry Pi, in a VM or on an appliance.',
            de: 'Zentraler Privatsphäre- und Netzwerkschutz für dein gesamtes Heimnetz – auf einem Raspberry Pi, in einer VM oder auf einer Appliance.'
        },
        sections: {
            en: [
                {
                    heading: 'One protection for all devices',
                    paragraphs: [
                        'eBlockerOS sits centrally in your home network and protects the devices that route their network traffic through it – for example a computer, smartphone, tablet or smart TV. No separate protection app is needed on every device. Which modules are available depends on the licensed features and on the protection settings you activate.'
                    ]
                },
                {
                    heading: 'Core features',
                    bullets: [
                        'Ad, tracker, malware and phishing filters block unwanted or dangerous destinations.',
                        'The DNS firewall resolves domain queries centrally and supports custom, encrypted DNS servers as well as local records.',
                        'Parental controls combine user profiles, blacklists and whitelists with access contingents for online time.',
                        'HTTPS support enables URL-precise filtering and the HTTPS Shield when the eBlocker root certificate is trusted on the devices.',
                        'Tor or a VPN connection can hide your public IP address; eBlocker Mobile provides secure access to your home network while you are on the move.',
                        'Password-protected backups, updates, diagnostics, events and the Doctor help you operate eBlockerOS reliably.'
                    ]
                },
                {
                    heading: 'Edition and project',
                    paragraphs: [
                        `${BRANDING.edition} is an independent fork of eBlockerOS and is not affiliated with, operated by, or endorsed by ${BRANDING.upstreamCompany}. Details about the licence, copyright and trademarks are on the Legal information page.`
                    ]
                }
            ],
            de: [
                {
                    heading: 'Ein Schutz für alle Geräte',
                    paragraphs: [
                        'eBlockerOS sitzt zentral in deinem Heimnetz und schützt die Geräte, deren Netzwerkverkehr darüber läuft – zum Beispiel Computer, Smartphone, Tablet oder Smart-TV. Auf jedem Gerät ist dafür keine eigene Schutz-App nötig. Welche Module verfügbar sind, hängt von den lizenzierten Funktionen und den von dir aktivierten Schutzfunktionen ab.'
                    ]
                },
                {
                    heading: 'Kernfunktionen',
                    bullets: [
                        'Werbe-, Tracker-, Malware- und Phishing-Filter blockieren unerwünschte oder gefährliche Ziele.',
                        'Die DNS-Firewall löst Domain-Abfragen zentral auf und unterstützt eigene, verschlüsselte DNS-Server sowie lokale Einträge.',
                        'Der Jugendschutz verbindet Nutzerprofile, Blacklists und Whitelists mit Zugangskontingenten für die Online-Zeit.',
                        'Die HTTPS-Unterstützung ermöglicht URL-genaue Filter und den HTTPS-Shield, wenn das eBlocker-Stammzertifikat auf den Geräten vertrauenswürdig ist.',
                        'Tor oder ein VPN können deine öffentliche IP-Adresse verbergen; eBlocker Mobile ermöglicht unterwegs einen sicheren Zugriff auf dein Heimnetz.',
                        'Passwortgeschützte Backups, Updates, Diagnose, Ereignisse und der Doctor helfen dir beim zuverlässigen Betrieb von eBlockerOS.'
                    ]
                },
                {
                    heading: 'Edition und Projekt',
                    paragraphs: [
                        `${BRANDING.edition} ist ein unabhängiger Fork von eBlockerOS und steht in keiner Verbindung zur ${BRANDING.upstreamCompany}; das Projekt wird von dieser weder betrieben noch unterstützt oder genehmigt. Details zu Lizenz, Copyright und Marken findest du unter „Rechtliche Hinweise“.`
                    ]
                }
            ]
        }
    },
    {
        id: 'dashboard',
        categoryId: 'basics',
        related: ['devices', 'blocker', 'troubleshooting'],
        keywords: ['dashboard', 'controlbar', 'pause', 'status', 'Anonymisierung', 'blocked'],
        title: {
            en: 'Dashboard and control bar',
            de: 'Dashboard und Controlbar'
        },
        summary: {
            en: 'The dashboard shows what eBlockerOS is currently doing and gives you quick control over protection, anonymization and paused devices.',
            de: 'Das Dashboard zeigt, was eBlockerOS gerade tut, und bietet schnelle Steuerung für Schutz, Anonymisierung und pausierte Geräte.'
        },
        sections: {
            en: [
                {
                    heading: 'Dashboard',
                    paragraphs: [
                        'Open the dashboard from the toolbar. It summarises the current protection status, blocking activity and anonymization state. Cards and controls can be opened directly to switch protection on or off or to reach the related settings page.'
                    ]
                },
                {
                    heading: 'Control bar and pause',
                    paragraphs: [
                        'The control bar appears on web pages and lets you pause protection temporarily, for example when a site does not work as expected. A pause is time-limited; you can also pause individual devices in Settings under Devices. Check afterwards whether the page loads because of the pause or because of another network issue.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Dashboard',
                    paragraphs: [
                        'Öffne das Dashboard über die Symbolleiste. Es fasst den aktuellen Schutzstatus, die Blockieraktivität und den Stand der Anonymisierung zusammen. Karten und Schaltflächen führen direkt zu den zugehörigen Einstellungen oder schalten Schutzfunktionen um.'
                    ]
                },
                {
                    heading: 'Controlbar und Pause',
                    paragraphs: [
                        'Die Controlbar erscheint auf Webseiten und lässt dich den Schutz vorübergehend pausieren, etwa wenn eine Seite nicht wie erwartet funktioniert. Die Pause ist zeitlich begrenzt; einzelne Geräte kannst du außerdem unter „Geräte“ pausieren. Prüfe danach, ob die Seite wegen der Pause oder wegen eines anderen Netzwerkproblems lädt.'
                    ]
                }
            ]
        }
    },
    {
        id: 'devices',
        categoryId: 'basics',
        related: ['dashboard', 'dns', 'troubleshooting'],
        keywords: ['devices', 'Geräte', 'network', 'Netzwerk', 'DHCP', 'IP', 'discovery', 'Netzwerkmodus'],
        title: {
            en: 'Devices and network',
            de: 'Geräte und Netzwerk'
        },
        summary: {
            en: 'How devices are found, enabled for protection and how the network mode affects their path through eBlockerOS.',
            de: 'Wie Geräte gefunden, für den Schutz aktiviert werden und wie der Netzwerkmodus ihren Weg durch eBlockerOS bestimmt.'
        },
        sections: {
            en: [
                {
                    heading: 'Enable devices',
                    paragraphs: [
                        'Under Settings > Devices you can see the devices in your network, whether protection is active for them and their current connection status. Enable eBlocker protection for the devices you want to protect. New devices can usually be enabled automatically or manually; for a household it is often clearer to enable devices deliberately.'
                    ]
                },
                {
                    heading: 'Network mode and IP address',
                    paragraphs: [
                        'eBlockerOS can integrate into the network in different modes, for example via DHCP or as a gateway. The available options and their effect on the path of network traffic depend on your network and are explained on the Network settings page. After changing network settings, save the configuration and check whether a reboot is required.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Geräte aktivieren',
                    paragraphs: [
                        'Unter „Geräte“ siehst du die Geräte in deinem Netz, ob der Schutz für sie aktiv ist und wie ihr Verbindungsstatus ist. Aktiviere eBlocker für die Geräte, die du schützen möchtest. Neue Geräte können in der Regel automatisch oder manuell aktiviert werden; für einen Haushalt ist es oft übersichtlicher, Geräte bewusst freizugeben.'
                    ]
                },
                {
                    heading: 'Netzwerkmodus und IP-Adresse',
                    paragraphs: [
                        'eBlockerOS kann sich auf unterschiedliche Weise in das Netz integrieren, zum Beispiel per DHCP oder als Gateway. Welche Optionen verfügbar sind und wie sie den Weg des Netzwerkverkehrs beeinflussen, hängt von deinem Netzwerk ab und wird auf der Seite „Netzwerk“ erklärt. Speichere Änderungen an den Netzwerkeinstellungen und prüfe, ob ein Neustart erforderlich ist.'
                    ]
                }
            ]
        }
    },
    {
        id: 'license',
        categoryId: 'basics',
        related: ['updates', 'edition'],
        keywords: ['license', 'Lizenz', 'Aktivierung', 'activation', 'FAMLFT', 'local', 'Schlüssel'],
        title: {
            en: 'Licence and activation',
            de: 'Lizenz und Aktivierung'
        },
        summary: {
            en: 'Which modules are available depends on the activated licence. Local installations may already use a local Family Lifetime licence.',
            de: 'Welche Module verfügbar sind, hängt von der aktivierten Lizenz ab. Lokale Installationen können bereits eine lokale Family-Lifetime-Lizenz verwenden.'
        },
        sections: {
            en: [
                {
                    heading: 'Licence status',
                    paragraphs: [
                        'The Licence page in Settings shows the licence type, registration state, device name and, if applicable, how long the licence is valid. Depending on the installation, eBlockerOS may run with a local licence without cloud activation, or a licence key may need to be activated.'
                    ]
                },
                {
                    heading: 'Activation and expiry',
                    paragraphs: [
                        'If you have a licence key, you can enter it on the Licence page. If a licence expires or is not valid, some modules may no longer be available and the settings may show an activation or licence notice. The available update options also depend on the licence; details are shown on the Licence and Update pages.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Lizenzstatus',
                    paragraphs: [
                        'Die Seite „Lizenz“ in den Einstellungen zeigt Lizenztyp, Registrierungsstatus, Gerätename und gegebenenfalls die Gültigkeitsdauer. Je nach Installation läuft eBlockerOS mit einer lokalen Lizenz ohne Cloud-Aktivierung, oder ein Lizenzschlüssel muss aktiviert werden.'
                    ]
                },
                {
                    heading: 'Aktivierung und Ablauf',
                    paragraphs: [
                        'Wenn du einen Lizenzschlüssel hast, kannst du ihn auf der Seite „Lizenz“ eingeben. Läuft eine Lizenz ab oder ist sie ungültig, stehen einige Module möglicherweise nicht mehr zur Verfügung und die Einstellungen zeigen einen Aktivierungs- oder Lizenzhinweis. Auch die verfügbaren Update-Optionen hängen von der Lizenz ab; Details stehen auf den Seiten „Lizenz“ und „Update“.'
                    ]
                }
            ]
        }
    },
    {
        id: 'blocker',
        categoryId: 'protection',
        related: ['dns', 'https', 'troubleshooting'],
        keywords: ['blocker', 'Werbung', 'tracker', 'malware', 'phishing', 'filter', 'easylist', 'pattern', 'domain'],
        title: {
            en: 'Ad, tracker and malware blockers',
            de: 'Werbe-, Tracker- und Malware-Blocker'
        },
        summary: {
            en: 'Filter lists and custom rules block advertising, tracking, malware and phishing destinations for the devices you protect.',
            de: 'Filterlisten und eigene Regeln blockieren Werbung, Tracking, Malware- und Phishing-Ziele für die Geräte, die du schützt.'
        },
        sections: {
            en: [
                {
                    heading: 'How blocking works',
                    paragraphs: [
                        'The blocker checks requests against filter lists and rules. Domain blockers match host names, while pattern blockers evaluate URLs and therefore usually require HTTPS support to see the full request. Malware and phishing lists add protection against known dangerous destinations. Blocking is not a complete guarantee: new or disguised threats may not be listed yet.'
                    ]
                },
                {
                    heading: 'Filter lists and custom rules',
                    paragraphs: [
                        'Under Blockers you can enable or disable filter lists, combine different lists and add your own domain or pattern rules in EasyList-style format. Changes take effect for protected devices and can be limited or extended through device and user settings.'
                    ]
                },
                {
                    heading: 'Analysis and blocked pages',
                    paragraphs: [
                        'The Blocker analysis shows which filters are active and why requests were blocked or allowed. If a website breaks, check whether a filter list or custom rule is responsible before disabling protection completely. The Controlbar pause is useful for a quick test.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'So funktioniert das Blockieren',
                    paragraphs: [
                        'Der Blocker prüft Anfragen anhand von Filterlisten und Regeln. Domain-Blocker vergleichen Hostnamen, Pattern-Blocker werten URLs aus und benötigen dafür in der Regel die HTTPS-Unterstützung, um die vollständige Anfrage zu sehen. Malware- und Phishing-Listen ergänzen den Schutz vor bekannten gefährlichen Zielen. Blockieren ist keine vollständige Garantie: neue oder getarnte Gefahren können noch nicht gelistet sein.'
                    ]
                },
                {
                    heading: 'Filterlisten und eigene Regeln',
                    paragraphs: [
                        'Unter „Blocker“ aktivierst oder deaktivierst du Filterlisten, kombinierst verschiedene Listen und fügst eigene Domain- oder Pattern-Regeln im EasyList-Format hinzu. Änderungen wirken für geschützte Geräte und lassen sich über Geräte- und Nutzereinstellungen eingrenzen oder erweitern.'
                    ]
                },
                {
                    heading: 'Analyse und blockierte Seiten',
                    paragraphs: [
                        'Die Blocker-Analyse zeigt, welche Filter aktiv sind und warum Anfragen blockiert oder zugelassen wurden. Wenn eine Website nicht mehr funktioniert, prüfe zuerst, ob eine Filterliste oder eine eigene Regel dafür verantwortlich ist, bevor du den Schutz komplett deaktivierst. Die Pause in der Controlbar eignet sich für einen schnellen Test.'
                    ]
                }
            ]
        }
    },
    {
        id: 'dns',
        categoryId: 'protection',
        related: ['blocker', 'devices', 'troubleshooting'],
        keywords: ['DNS', 'DNS-Firewall', 'DoH', 'DoT', 'DNS-over-HTTPS', 'DNS-over-TLS', 'Resolver', 'local records'],
        title: {
            en: 'DNS firewall',
            de: 'DNS-Firewall'
        },
        summary: {
            en: 'The DNS firewall resolves domain names for your network and can use custom or encrypted DNS servers.',
            de: 'Die DNS-Firewall löst Domainnamen für dein Netz auf und kann eigene oder verschlüsselte DNS-Server verwenden.'
        },
        sections: {
            en: [
                {
                    heading: 'Central name resolution',
                    paragraphs: [
                        'When a device asks for a domain name, eBlockerOS can answer the query itself. The DNS status page shows whether the DNS firewall is active and which resolver is currently used. Local DNS records let you assign fixed names to addresses in your network.'
                    ]
                },
                {
                    heading: 'Custom and encrypted DNS servers',
                    paragraphs: [
                        'Instead of the DNS server provided by your router, you can configure your own resolvers. Besides classic DNS, eBlockerOS supports DNS-over-TLS (DoT) and DNS-over-HTTPS (DoH). This protects DNS queries on the path to the resolver and can prevent your provider from seeing them in plain text. Test the configuration before saving it.'
                    ]
                },
                {
                    heading: 'If names cannot be resolved',
                    paragraphs: [
                        'If websites or apps cannot be reached, check the DNS status, the configured resolvers and whether the device uses eBlocker as its DNS server. After changing network or DNS settings, a restart of the affected device may be needed so that it requests a new configuration.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Zentrale Namensauflösung',
                    paragraphs: [
                        'Wenn ein Gerät nach einem Domainnamen fragt, kann eBlockerOS die Abfrage selbst beantworten. Die DNS-Statusseite zeigt, ob die DNS-Firewall aktiv ist und welcher Resolver gerade verwendet wird. Mit lokalen DNS-Einträgen kannst du Adressen in deinem Netz feste Namen zuordnen.'
                    ]
                },
                {
                    heading: 'Eigene und verschlüsselte DNS-Server',
                    paragraphs: [
                        'Statt des DNS-Servers deines Routers kannst du eigene Resolver einrichten. Neben klassischem DNS unterstützt eBlockerOS DNS-over-TLS (DoT) und DNS-over-HTTPS (DoH). Das schützt DNS-Abfragen auf dem Weg zum Resolver und kann verhindern, dass dein Anbieter sie im Klartext sieht. Teste die Konfiguration, bevor du sie speicherst.'
                    ]
                },
                {
                    heading: 'Wenn Namen nicht aufgelöst werden',
                    paragraphs: [
                        'Wenn Websites oder Apps nicht erreichbar sind, prüfe den DNS-Status, die eingetragenen Resolver und ob das Gerät eBlocker als DNS-Server verwendet. Nach Änderungen an Netzwerk- oder DNS-Einstellungen kann ein Neustart des betroffenen Geräts nötig sein, damit es die neue Konfiguration anfordert.'
                    ]
                }
            ]
        }
    },
    {
        id: 'parental',
        categoryId: 'protection',
        related: ['blocker', 'dashboard', 'troubleshooting'],
        keywords: ['parental', 'Jugendschutz', 'Kinder', 'Kinderzeit', 'blacklist', 'whitelist', 'user', 'Benutzer', 'profile', 'Online-Zeit', 'fragFINN', 'Suchhilfen', 'search helpers', 'Positivliste'],
        title: {
            en: 'Parental controls',
            de: 'Jugendschutz'
        },
        summary: {
            en: 'User profiles, blacklists, whitelists and access contingents help you set age-appropriate rules for family members.',
            de: 'Nutzerprofile, Blacklists, Whitelists und Zugangskontingente helfen dir, altersgerechte Regeln für Familienmitglieder einzurichten.'
        },
        sections: {
            en: [
                {
                    heading: 'Users and profiles',
                    paragraphs: [
                        'In Parental Controls you create users and assign the devices they use. A user profile bundles the filter settings that apply to that person. If several people share a device, you can switch the active user from the Controlbar where available.'
                    ]
                },
                {
                    heading: 'Blacklists and whitelists',
                    paragraphs: [
                        'Blacklists block categories or specific websites for a user. Whitelists explicitly allow destinations that would otherwise be blocked, for example a school or learning platform. Use both deliberately: a growing whitelist can weaken the intended protection.'
                    ]
                },
                {
                    heading: 'fragFINN profile and search helpers',
                    paragraphs: [
                        'The built-in fragFINN profile is a whitelist profile for younger children with a daily usage limit of two hours. It only allows the technical helper domains needed by the fragFINN search (cse.google.com, googleapis.com, www.googleapis.com, www.google.com and duckduckgo.com). It does not contain a curated positive list of child-friendly websites: all other websites, including pages linked from search results, remain blocked unless you add further whitelists or exceptions. The fragFINN search box on the dashboard and blocked page is provided separately.'
                    ]
                },
                {
                    heading: 'Online time',
                    paragraphs: [
                        'Access contingents limit how long a user may be online within a chosen period. When the contingent is used up, access is blocked until the next period begins or you extend it. You can review usage in the user settings and adjust the rules there.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Benutzer und Profile',
                    paragraphs: [
                        'Unter „Jugendschutz“ legst du Benutzer an und ordnest ihnen die verwendeten Geräte zu. Ein Nutzerprofil bündelt die Filtereinstellungen, die für diese Person gelten. Wenn sich mehrere Personen ein Gerät teilen, kannst du den aktiven Benutzer – sofern verfügbar – über die Controlbar wechseln.'
                    ]
                },
                {
                    heading: 'Blacklists und Whitelists',
                    paragraphs: [
                        'Blacklists sperren Kategorien oder einzelne Websites für einen Benutzer. Whitelists erlauben ausdrücklich Ziele, die sonst blockiert würden, zum Beispiel eine Schule oder Lernplattform. Setze beide bewusst ein: Eine immer größere Whitelist kann den gewünschten Schutz abschwächen.'
                    ]
                },
                {
                    heading: 'fragFINN-Profil und Suchhilfen',
                    paragraphs: [
                        'Das integrierte fragFINN-Profil ist ein Whitelist-Profil für jüngere Kinder mit einer täglichen Nutzungsdauer von zwei Stunden. Es erlaubt nur die technischen Suchhilfen, die die fragFINN-Suche benötigt (cse.google.com, googleapis.com, www.googleapis.com, www.google.com und duckduckgo.com). Eine redaktionell gepflegte Positivliste kindgerechter Webseiten enthält es nicht: Alle anderen Webseiten – auch Seiten, die die Suche als Treffer verlinkt – bleiben gesperrt, solange du keine weiteren Whitelists oder Ausnahmen hinzufügst. Das fragFINN-Suchfeld im Dashboard und auf der Sperrseite wird separat bereitgestellt.'
                    ]
                },
                {
                    heading: 'Online-Zeit',
                    paragraphs: [
                        'Zugangskontingente begrenzen, wie lange ein Benutzer innerhalb eines gewählten Zeitraums online sein darf. Ist das Kontingent aufgebraucht, bleibt der Zugang bis zum nächsten Zeitraum oder einer Verlängerung gesperrt. Die Nutzung kannst du in den Benutzereinstellungen prüfen und die Regeln dort anpassen.'
                    ]
                }
            ]
        }
    },
    {
        id: 'https',
        categoryId: 'protection',
        related: ['blocker', 'trusted', 'troubleshooting'],
        keywords: ['HTTPS', 'SSL', 'Zertifikat', 'certificate', 'root CA', 'Stammzertifikat', 'HTTPS-Shield', 'trusted apps', 'trusted domains'],
        title: {
            en: 'HTTPS protection and certificates',
            de: 'HTTPS-Schutz und Zertifikate'
        },
        summary: {
            en: 'HTTPS support allows eBlockerOS to inspect encrypted connections – provided devices trust the eBlocker root certificate.',
            de: 'Die HTTPS-Unterstützung erlaubt eBlockerOS, verschlüsselte Verbindungen zu prüfen – vorausgesetzt, die Geräte vertrauen dem eBlocker-Stammzertifikat.'
        },
        sections: {
            en: [
                {
                    heading: 'Why HTTPS support?',
                    paragraphs: [
                        'Without HTTPS support eBlockerOS only sees the destination host name of an encrypted connection. To filter individual URLs, inspect headers or use the HTTPS Shield, eBlockerOS needs to act as a trusted intermediary. For that, the eBlocker root certificate must be installed and trusted on the devices that use HTTPS protection.'
                    ]
                },
                {
                    heading: 'Installing the root certificate',
                    paragraphs: [
                        'The HTTPS certificate page shows the eBlocker root certificate and its status. Install it on your devices using the offered download or instructions for the device. Never install a certificate you cannot verify: check the fingerprint shown in the eBlocker settings before trusting it.'
                    ]
                },
                {
                    heading: 'Trusted apps and domains',
                    paragraphs: [
                        'Some apps reject intercepted connections even with a trusted certificate, for example banking apps or certificate-pinned services. Trusted apps and trusted domains exclude such destinations from HTTPS inspection and still cover subdomains. On the Communication Failures page, prefer an exact HTTPS exception for one host: you can test it temporarily per device or allow it permanently for the exact host only. Hide suggestions you do not need instead of changing filters. A DNS allow rule is separate: it lifts DNS or filter blocks for a domain but does not fix certificate warnings, and TLS inspection stays active. The HTTPS exceptions tab lists active temporary and permanent exact exceptions with their audit log and undo.'
                    ]
                },
                {
                    heading: 'HTTPS Shield and recording',
                    paragraphs: [
                        'The HTTPS Shield is an additional protection module for HTTPS connections. Manual recording helps you capture the connections of an app when you want to create a trusted app entry. Check the status page for errors or suggestions if a site or app fails.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Warum HTTPS-Unterstützung?',
                    paragraphs: [
                        'Ohne HTTPS-Unterstützung sieht eBlockerOS bei verschlüsselten Verbindungen nur den Ziel-Hostnamen. Um einzelne URLs zu filtern, Header zu prüfen oder den HTTPS-Shield zu nutzen, muss eBlockerOS als vertrauenswürdige Zwischenstelle arbeiten. Dafür muss das eBlocker-Stammzertifikat auf den Geräten installiert und als vertrauenswürdig eingestuft sein.'
                    ]
                },
                {
                    heading: 'Stammzertifikat installieren',
                    paragraphs: [
                        'Die Seite „HTTPS-Zertifikat“ zeigt das eBlocker-Stammzertifikat und seinen Status. Installiere es über den angebotenen Download oder die Anleitung auf deinen Geräten. Installiere niemals ein Zertifikat, das du nicht überprüfen kannst: Vergleiche vor dem Vertrauen den in den eBlocker-Einstellungen angezeigten Fingerabdruck.'
                    ]
                },
                {
                    heading: 'Vertrauenswürdige Apps und Domains',
                    paragraphs: [
                        'Manche Apps lehnen abgefangene Verbindungen auch mit vertrauenswürdigem Zertifikat ab, zum Beispiel Banking-Apps oder Dienste mit Zertifikats-Pinning. Vertrauenswürdige Apps und vertrauenswürdige Domains nehmen solche Ziele von der HTTPS-Prüfung aus und gelten weiterhin für Subdomains. Bevorzuge auf der Seite „HTTPS-Verbindungsfehler“ eine genaue HTTPS-Ausnahme für einen Host: Du kannst sie temporär pro Gerät testen oder dauerhaft nur für exakt diesen Host erlauben. Blende nicht benötigte Vorschläge aus, statt Filter zu ändern. Eine DNS-Freigabe ist etwas anderes: Sie hebt DNS- oder Filter-Sperren für eine Domain auf, behebt aber keine Zertifikatswarnungen, und die TLS-Prüfung bleibt aktiv. Der Tab „HTTPS-Ausnahmen“ listet aktive temporäre und dauerhafte genaue Ausnahmen mit Protokoll und Rückgängig-Funktion.'
                    ]
                },
                {
                    heading: 'HTTPS-Shield und Aufzeichnung',
                    paragraphs: [
                        'Der HTTPS-Shield ist ein zusätzliches Schutzmodul für HTTPS-Verbindungen. Die manuelle Aufzeichnung hilft dir, die Verbindungen einer App zu erfassen, wenn du einen Eintrag für eine vertrauenswürdige App erstellen möchtest. Prüfe die Statusseite auf Fehler oder Vorschläge, wenn eine Website oder App nicht funktioniert.'
                    ]
                }
            ]
        }
    },
    {
        id: 'trusted',
        categoryId: 'protection',
        related: ['https', 'troubleshooting'],
        keywords: ['trusted', 'vertrauenswürdig', 'apps', 'domains', 'Ausnahme', 'certificate pinning'],
        title: {
            en: 'Troubleshooting with exceptions',
            de: 'Problemlösung mit Ausnahmen'
        },
        summary: {
            en: 'Trusted apps and trusted domains help when HTTPS inspection breaks an application or website – use them as narrowly as possible.',
            de: 'Vertrauenswürdige Apps und Domains helfen, wenn die HTTPS-Prüfung eine Anwendung oder Website stört – nutze sie so gezielt wie möglich.'
        },
        sections: {
            en: [
                {
                    heading: 'When an exception is needed',
                    paragraphs: [
                        'If an app or website reports a certificate error, refuses to connect or behaves unexpectedly while HTTPS support is enabled, the service may use certificate pinning or reject the eBlocker certificate. First check whether the root certificate is correctly installed and trusted. If the problem remains, an exception can help.'
                    ]
                },
                {
                    heading: 'Choose the smallest exception',
                    paragraphs: [
                        'A trusted domain excludes only that domain from HTTPS inspection. A trusted app excludes the domains used by a specific application. Prefer a trusted domain for a single website and a trusted app only when the app needs several domains. Review your exceptions regularly and remove entries that are no longer needed.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Wann eine Ausnahme nötig ist',
                    paragraphs: [
                        'Wenn eine App oder Website bei aktivierter HTTPS-Unterstützung einen Zertifikatfehler meldet, die Verbindung verweigert oder unerwartet reagiert, nutzt der Dienst möglicherweise Zertifikats-Pinning oder akzeptiert das eBlocker-Zertifikat nicht. Prüfe zuerst, ob das Stammzertifikat korrekt installiert und vertrauenswürdig ist. Bleibt das Problem bestehen, kann eine Ausnahme helfen.'
                    ]
                },
                {
                    heading: 'Die kleinste passende Ausnahme wählen',
                    paragraphs: [
                        'Eine vertrauenswürdige Domain nimmt nur diese Domain von der HTTPS-Prüfung aus. Eine vertrauenswürdige App nimmt die von einer Anwendung genutzten Domains aus. Bevorzuge eine vertrauenswürdige Domain für eine einzelne Website und eine vertrauenswürdige App nur dann, wenn die App mehrere Domains benötigt. Prüfe deine Ausnahmen regelmäßig und entferne nicht mehr benötigte Einträge.'
                    ]
                }
            ]
        }
    },
    {
        id: 'tor',
        categoryId: 'privacy',
        related: ['mobile', 'troubleshooting'],
        keywords: ['Tor', 'VPN', 'Anonymisierung', 'anonymization', 'IP', 'Exit', 'exit node', 'DNS', 'Standort'],
        title: {
            en: 'Tor and VPN anonymization',
            de: 'Anonymisierung mit Tor und VPN'
        },
        summary: {
            en: 'Tor or a VPN connection can route your connections through another network and hide your public IP address.',
            de: 'Tor oder eine VPN-Verbindung können deine Verbindungen über ein anderes Netz leiten und deine öffentliche IP-Adresse verbergen.'
        },
        sections: {
            en: [
                {
                    heading: 'Tor network',
                    paragraphs: [
                        'When Tor is active, supported connections are routed through the Tor network. You can choose which countries may be used as exit nodes, though the actual route is selected by Tor. Tor can be slower than a direct connection and some services block Tor exits.'
                    ]
                },
                {
                    heading: 'VPN connection',
                    paragraphs: [
                        'With a VPN connection, eBlockerOS routes traffic through a VPN server you configure. This hides your public IP address from the destination and can be faster than Tor. Use a VPN provider you trust: the provider can see the traffic leaving its server.'
                    ]
                },
                {
                    heading: 'What anonymization cannot do',
                    paragraphs: [
                        'A different IP address does not make you anonymous by itself. Logins, cookies, browser fingerprints and information you enter can still identify you. Anonymization does not replace HTTPS protection, updates or cautious behaviour, and it is not a guarantee of anonymity.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Tor-Netzwerk',
                    paragraphs: [
                        'Wenn Tor aktiv ist, werden unterstützte Verbindungen über das Tor-Netzwerk geleitet. Du kannst auswählen, welche Länder als Exit-Knoten erlaubt sind; die konkrete Route wählt Tor. Tor kann langsamer als eine direkte Verbindung sein, und manche Dienste blockieren Tor-Ausgänge.'
                    ]
                },
                {
                    heading: 'VPN-Verbindung',
                    paragraphs: [
                        'Mit einer VPN-Verbindung leitet eBlockerOS den Verkehr über einen von dir eingerichteten VPN-Server. Das verbirgt deine öffentliche IP-Adresse vor dem Ziel und kann schneller als Tor sein. Nutze einen VPN-Anbieter, dem du vertraust: Der Anbieter kann den Verkehr sehen, der seinen Server verlässt.'
                    ]
                },
                {
                    heading: 'Was Anonymisierung nicht leistet',
                    paragraphs: [
                        'Eine andere IP-Adresse macht dich nicht automatisch anonym. Anmeldungen, Cookies, Browser-Fingerprints und Angaben, die du selbst machst, können dich weiterhin identifizieren. Anonymisierung ersetzt weder HTTPS-Schutz noch Updates oder vorsichtiges Verhalten und ist keine Garantie für Anonymität.'
                    ]
                }
            ]
        }
    },
    {
        id: 'mobile',
        categoryId: 'privacy',
        related: ['tor', 'devices', 'troubleshooting'],
        keywords: ['Mobile', 'OpenVPN', 'unterwegs', 'remote', 'Fernzugriff', 'Portfreigabe', 'port forwarding', 'QR'],
        title: {
            en: 'eBlocker Mobile',
            de: 'eBlocker Mobile'
        },
        summary: {
            en: 'Use eBlocker Mobile to connect to your home network securely while you are away and keep using its protection.',
            de: 'Mit eBlocker Mobile verbindest du dich unterwegs sicher mit deinem Heimnetz und nutzt dessen Schutz weiter.'
        },
        sections: {
            en: [
                {
                    heading: 'Remote access to the home network',
                    paragraphs: [
                        'eBlocker Mobile sets up an OpenVPN connection to your eBlocker. A compatible OpenVPN app on your mobile device connects to the profile generated by eBlocker. While connected, traffic can use the protection and name resolution of your home network, and you can reach local devices if configured.'
                    ]
                },
                {
                    heading: 'Port forwarding and setup',
                    paragraphs: [
                        'For a connection from the internet, the VPN port must be reachable from outside. eBlocker can help configure port forwarding on compatible routers or show you the required settings for manual configuration. If the connection fails, check the port forwarding, the generated profile and whether the eBlocker is reachable from the internet.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Fernzugriff auf das Heimnetz',
                    paragraphs: [
                        'eBlocker Mobile richtet eine OpenVPN-Verbindung zu deinem eBlocker ein. Eine kompatible OpenVPN-App auf dem mobilen Gerät verbindet sich mit dem von eBlocker erzeugten Profil. Während der Verbindung kann der Verkehr den Schutz und die Namensauflösung deines Heimnetzes nutzen; lokale Geräte sind erreichbar, sofern dies konfiguriert ist.'
                    ]
                },
                {
                    heading: 'Portfreigabe und Einrichtung',
                    paragraphs: [
                        'Für eine Verbindung aus dem Internet muss der VPN-Port von außen erreichbar sein. eBlocker kann beim Einrichten der Portfreigabe auf kompatiblen Routern helfen oder dir die nötigen Einstellungen für die manuelle Konfiguration anzeigen. Schlägt die Verbindung fehl, prüfe die Portfreigabe, das erzeugte Profil und ob der eBlocker aus dem Internet erreichbar ist.'
                    ]
                }
            ]
        }
    },
    {
        id: 'backup',
        categoryId: 'system',
        related: ['updates', 'license', 'troubleshooting'],
        keywords: ['backup', 'Backup', 'restore', 'Wiederherstellung', 'Sicherung', 'USB', '.eblcfg', 'Passwort', 'Zertifikatspasswort', 'certificate password', 'Schlüssel', 'keys', 'v6', 'v7', 'legacy', 'FAT32', 'Netzwerk'],
        title: {
            en: 'Backup and restore',
            de: 'Backup und Wiederherstellung'
        },
        summary: {
            en: 'Create a complete backup of your configuration and restore it via file or USB – including what is covered, which password is needed and how versions differ.',
            de: 'Erstelle ein vollständiges Backup deiner Konfiguration und stelle es per Datei oder USB wieder her – mit Umfang, Passwort und Versionsunterschieden.'
        },
        sections: {
            en: [
                {
                    heading: 'Creating a backup',
                    paragraphs: [
                        'Under System > Backup you can save your configuration as a backup file (extension .eblcfg) in two ways: download it to your computer or write it directly to a USB flash drive. Every backup created today uses format v7 and always contains the complete configuration – there is no selection of individual areas.',
                        'Exporting needs a new backup password (up to 50 characters, entered twice). Keep it safe: it cannot be recovered and the backup cannot be restored without it.',
                        'If the export shows warnings, individual data was not saved (for example a local-only licence, missing cloud registration or a VPN profile that could not be exported).'
                    ]
                },
                {
                    heading: 'What is included',
                    paragraphs: [
                        'A current full backup (v7) contains these areas:'
                    ],
                    bullets: [
                        'HTTPS: eBlocker root certificate and renewal CA, HTTPS on/off state and trusted apps and websites (modified app modules with their enabled states).',
                        'Users and devices: users and profiles including PINs, device list and device settings (including saved IP addresses, online status and last-seen timestamps), dashboard layout, custom domain filters and custom parental-control lists.',
                        'Blockers: blocker settings, user-defined blockers, custom element-hiding rules, HTTPS Shield settings and the encrypted VirusTotal API key.',
                        'DNS and network: DNS firewall status, DNS resolvers, local DNS records and local DNS zones; network configuration including IPv6 router advertisements and IPv6 privacy extensions.',
                        'Anonymization and remote access: Tor exit countries, eBlocker Mobile (OpenVPN server including keys and state) and VPN client profiles including files and assigned devices.',
                        'System and licence: language, time zone and regional settings, device scan interval, automatic enabling of new devices, Squid warning setting, product information, encrypted admin password hash and registration/licence data if a cloud registration exists.'
                    ]
                },
                {
                    heading: 'What is not included',
                    paragraphs: [
                        'The following data is not part of a configuration backup:'
                    ],
                    bullets: [
                        'Central domain rules (under Devices) are not yet included in backups.',
                        'A local licence entitlement is provided by the device itself and is not transferred by a backup.',
                        'Runtime data such as events, logs, diagnostic reports, statistics, recordings, DNS cache contents and downloaded filter-list caches.',
                        'If you skip key and secret restoration during import, HTTPS, OpenVPN and licence keys, the VirusTotal API key and the admin password from the backup are not applied.'
                    ]
                },
                {
                    heading: 'Backup password, certificates and keys',
                    paragraphs: [
                        'For format v7 the backup password authenticates the whole archive with HMAC-SHA256, and selected secret values are encrypted with AES-256-GCM. The file itself is not fully encrypted: users, devices, DNS, network and most other configuration data are readable as plaintext JSON inside the .eblcfg archive. Encrypted values include the HTTPS CA and renewal CA, eBlocker Mobile OpenVPN keys and shared secret, VPN client configuration (source configuration, parsed options and inline profile contents), VPN client login passwords and external VPN profile files, the registration keystore password, the admin password hash and the VirusTotal API key. Older archives that still store the VPN client configuration in plaintext remain readable. There is no separate certificate password in the current format, and the backup password is not the administrator password.',
                        'For formats v6 and v7 the password is mandatory for every restore – even if you uncheck "Restore keys and secrets" and leave keys untouched. Older backups only need a password if their key material is to be restored.'
                    ]
                },
                {
                    heading: 'File and USB backup paths',
                    bullets: [
                        'File download: System > Backup > "Save Settings...". Enter a new backup password and download the .eblcfg file. Store file and password separately from the eBlocker.',
                        'USB stick: System > Backup > "Save settings to USB flash drive...". Plug in a USB stick formatted with FAT32 (vfat) or exFAT, wait until it is detected, enter the new backup password and start. The backup is written as eblocker-config.eblcfg to the root of the stick (an existing file of that name is overwritten) and the stick is unmounted. Remove it only after the prompt.',
                        'To migrate to a fresh installation: write a new eBlockerOS SD card (for example with Raspberry Pi Imager), power off the old eBlocker, insert the new card and the USB stick, connect network and power, and open the settings on eblocker.box. The backup must contain a readable network configuration; otherwise it is ignored at boot.'
                    ]
                },
                {
                    heading: 'Restoring settings',
                    paragraphs: [
                        'From file: System > Backup > "Restore Settings...". Select the .eblcfg file, leave "Restore keys and secrets" checked (default) or uncheck it to leave keys and secrets untouched, enter the backup password and click "Verify". Review the warnings, then click "Import". A reboot is required to apply the restored settings.',
                        'From USB stick at boot: On a fresh installation with eblocker-config.eblcfg on the stick, the restore assistant opens after boot. Choose whether keys and secrets should be restored, enter the backup password and click "Verify". After verification, click "Import", then remove the USB stick when prompted. The reboot button becomes available once the stick has been removed (the boot restore does not unmount it automatically).',
                        'When keys and secrets are restored, the restored admin password takes effect immediately: if the backup contains an admin password hash, it is restored; if the backup was created without an admin password, the current admin password is removed. In both cases you are logged out and must log in again. Network changes can disconnect the current session. Device records including their saved IP addresses are part of the backup, but saved IP addresses are not applied on restore: devices are discovered again and receive their addresses from the network.',
                        'Warnings after verifying or importing list data that was not restored. If keys were skipped, those parts remain unchanged on the device.'
                    ]
                },
                {
                    heading: 'Supported backup versions',
                    bullets: [
                        'v7 (current): created by this version; encrypted values with AES-256-GCM, whole archive authenticated with HMAC-SHA256; password always required.',
                        'v6: can still be verified and restored; password always required; encrypted values use the older encryption method.',
                        'v1–v5 (legacy): old unauthenticated format. The UI shows a warning and only continues after you explicitly confirm that you trust the file. Scope depends on the version: v1 apps only, v2 plus devices, v3 plus Tor, v4 plus HTTPS keys, v5 full scope. Restoring keys from v4/v5 requires the correct backup password.',
                        'Other or unknown versions, corrupted files and files with failed integrity check are rejected before any settings are changed.'
                    ]
                },
                {
                    heading: 'Factory reset',
                    paragraphs: [
                        'A factory reset under System > Reset (page heading "Factory Reset") requires a current, complete v7 export. Create a backup first, select that exact file on the reset page and enter its backup password. The configuration must not change after the export and the verification is only valid for a short time; cancelling or changing the file invalidates it. Export warnings other than the local-licence-only notice block the reset.',
                        'The reset deletes all settings, keys, registration and licence activation (a local licence is provisioned again by the device). Keep the backup file and password to restore your configuration afterwards via file or USB at boot.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Backup erstellen',
                    paragraphs: [
                        'Unter „System“ > „Backup“ kannst du deine Konfiguration als Sicherungsdatei (Endung .eblcfg) auf zwei Wegen speichern: als Datei auf deinen Computer herunterladen oder direkt auf einen USB-Stick schreiben. Jede heute erstellte Sicherung hat das Format v7 und enthält immer die vollständige Konfiguration – eine Auswahl einzelner Bereiche gibt es nicht.',
                        'Für den Export brauchst du ein neues Passwort der Sicherungsdatei (bis zu 50 Zeichen, zweimal eingeben). Bewahre es sicher auf: Es kann nicht zurückgesetzt werden, und ohne es lässt sich die Sicherung nicht wiederherstellen.',
                        'Zeigt der Export Warnungen an, wurden einzelne Daten nicht gespeichert (zum Beispiel eine reine Lokallizenz, eine fehlende Cloud-Registrierung oder ein VPN-Profil, das nicht exportiert werden konnte).'
                    ]
                },
                {
                    heading: 'Was enthalten ist',
                    paragraphs: [
                        'Eine aktuelle vollständige Sicherung (v7) enthält diese Bereiche:'
                    ],
                    bullets: [
                        'HTTPS: eBlocker-Stammzertifikat und Erneuerungs-CA, HTTPS-Status sowie vertrauenswürdige Apps und Websites (geänderte App-Module mit ihren Aktivierungszuständen).',
                        'Benutzer und Geräte: Benutzer und Profile inklusive PINs, Geräteliste und Geräteeinstellungen (inklusive gespeicherter IP-Adressen, Online-Status und Last-Seen-Zeitstempeln), Dashboard-Aufteilung, eigene Domain-Filter und eigene Jugendschutz-Listen.',
                        'Blocker: Blocker-Einstellungen, selbst angelegte Blocker, eigene Element-Ausblendregeln, HTTPS-Shield-Einstellungen und der verschlüsselte VirusTotal-API-Key.',
                        'DNS und Netzwerk: DNS-Firewall-Status, DNS-Resolver, lokale DNS-Einträge und lokale DNS-Zonen; Netzwerkkonfiguration inklusive IPv6-Router-Ankündigungen und IPv6-Privatsphäre-Erweiterungen.',
                        'Anonymisierung und Fernzugriff: Tor-Ausgangsländer, eBlocker Mobile (OpenVPN-Server inklusive Schlüssel und Status) sowie VPN-Client-Profile inklusive Dateien und zugeordneter Geräte.',
                        'System und Lizenz: Sprache, Zeitzone und Regionseinstellungen, Geräte-Scan-Intervall, automatisches Aktivieren neuer Geräte, Squid-Warnung, Produktinformationen, verschlüsselter Admin-Passwort-Hash und Registrierungs- bzw. Lizenzdaten, sofern eine Cloud-Registrierung besteht.'
                    ]
                },
                {
                    heading: 'Was nicht enthalten ist',
                    paragraphs: [
                        'Diese Daten sind nicht Teil einer Konfigurationssicherung:'
                    ],
                    bullets: [
                        'Zentrale Domain-Regeln (unter „Geräte“) sind noch nicht in Sicherungen enthalten.',
                        'Eine lokale Lizenzberechtigung wird vom Gerät selbst bereitgestellt und nicht durch eine Sicherung übertragen.',
                        'Laufzeitdaten wie Ereignisse, Protokolle, Diagnoseberichte, Statistiken, Aufzeichnungen, DNS-Cache-Inhalte und heruntergeladene Filterlisten-Caches.',
                        'Wenn du bei der Wiederherstellung Schlüssel und Geheimnisse überspringst, werden HTTPS-, OpenVPN- und Lizenzschlüssel, der VirusTotal-API-Key und das Admin-Passwort aus der Sicherung nicht übernommen.'
                    ]
                },
                {
                    heading: 'Passwort der Sicherungsdatei, Zertifikate und Schlüssel',
                    paragraphs: [
                        'Für das Format v7 authentifiziert das Passwort der Sicherungsdatei das gesamte Archiv mit HMAC-SHA256; ausgewählte Geheimnisse werden mit AES-256-GCM verschlüsselt. Die Datei selbst ist nicht vollständig verschlüsselt: Benutzer, Geräte, DNS, Netzwerk und die meisten anderen Einstellungen liegen als Klartext-JSON im .eblcfg-Archiv. Verschlüsselt sind die HTTPS-CA und Erneuerungs-CA, die OpenVPN-Schlüssel und das Shared Secret von eBlocker Mobile, die VPN-Client-Konfiguration (Quellkonfiguration, geparste Optionen und Inline-Profildateien), die Anmelde-Passwörter und externen Profildateien der VPN-Clients, das Keystore-Passwort der Registrierung, der Admin-Passwort-Hash und der VirusTotal-API-Key. Ältere Sicherungen, die die VPN-Client-Konfiguration noch im Klartext enthalten, bleiben lesbar. Ein separates Zertifikatspasswort gibt es im aktuellen Format nicht; das Passwort der Sicherungsdatei ist auch nicht das Administratorpasswort.',
                        'In den Formaten v6 und v7 ist das Passwort bei jeder Wiederherstellung Pflicht – auch wenn du „Schlüssel und Geheimnisse wiederherstellen“ abwählst und die Schlüssel unangetastet bleiben. Ältere Sicherungen benötigen nur dann ein Passwort, wenn ihre Schlüssel wiederhergestellt werden sollen.'
                    ]
                },
                {
                    heading: 'Sicherungswege: Datei und USB-Stick',
                    bullets: [
                        'Datei herunterladen: „System“ > „Backup“ > „Einstellungen sichern...“. Gib ein neues Passwort für die Sicherungsdatei ein und lade die .eblcfg-Datei herunter. Bewahre Datei und Passwort getrennt vom eBlocker auf.',
                        'USB-Stick: „System“ > „Backup“ > „Einstellungen auf USB-Stick sichern...“. Stecke einen mit FAT32 (vfat) oder exFAT formatierten USB-Stick an, warte bis er erkannt wird, gib das neue Passwort für die Sicherungsdatei ein und starte den Vorgang. Die Sicherung wird als eblocker-config.eblcfg im Wurzelverzeichnis des Sticks gespeichert (eine gleichnamige Datei wird überschrieben) und der Stick wird ausgehängt. Entferne ihn erst nach der Aufforderung.',
                        'Für den Umzug auf eine neue Installation: Schreibe eine neue eBlockerOS-SD-Karte (z. B. mit dem Raspberry Pi Imager), schalte den alten eBlocker aus, stecke die neue Karte und den USB-Stick ein, verbinde Netzwerk und Strom und öffne die Einstellungen auf eblocker.box. Die Sicherung muss eine lesbare Netzwerkkonfiguration enthalten; sonst wird sie beim Start ignoriert.'
                    ]
                },
                {
                    heading: 'Einstellungen wiederherstellen',
                    paragraphs: [
                        'Aus Datei: „System“ > „Backup“ > „Einstellungen wiederherstellen...“. Wähle die .eblcfg-Datei, lasse „Schlüssel und Geheimnisse wiederherstellen“ angehakt (Standard) oder wähle es ab, um Schlüssel und Geheimnisse unangetastet zu lassen, gib das Passwort der Sicherungsdatei ein und klicke auf „Prüfen“. Prüfe die Warnungen und klicke dann auf „Importieren“. Damit die Einstellungen wirksam werden, ist ein Neustart erforderlich.',
                        'Vom USB-Stick beim Start: Auf einer frischen Installation mit eblocker-config.eblcfg auf dem Stick öffnet sich nach dem Start der Wiederherstellungsassistent. Lege fest, ob Schlüssel und Geheimnisse wiederhergestellt werden sollen, gib das Passwort der Sicherungsdatei ein und klicke auf „Prüfen“. Nach der Prüfung klicke auf „Importieren“ und entferne den USB-Stick, sobald du dazu aufgefordert wirst. Die Schaltfläche für den Neustart wird verfügbar, sobald der Stick entfernt wurde (die Wiederherstellung beim Start hängt den Stick nicht automatisch aus).',
                        'Wenn Schlüssel und Geheimnisse wiederhergestellt werden, gilt das wiederhergestellte Admin-Passwort sofort: Enthält die Sicherung einen Admin-Passwort-Hash, wird dieser wiederhergestellt; wurde die Sicherung ohne Admin-Passwort erstellt, wird das aktuelle Admin-Passwort entfernt. In beiden Fällen wirst du abgemeldet und musst dich neu anmelden. Netzwerkänderungen können die aktuelle Sitzung trennen. Gerätedatensätze inklusive gespeicherter IP-Adressen sind Teil der Sicherung; die gespeicherten IP-Adressen werden bei der Wiederherstellung aber nicht übernommen: Geräte werden neu im Netzwerk erkannt und erhalten ihre Adressen vom Netzwerk.',
                        'Warnungen nach dem Prüfen oder Importieren listen Daten auf, die nicht wiederhergestellt wurden. Wurden Schlüssel übersprungen, bleiben diese Teile auf dem Gerät unverändert.'
                    ]
                },
                {
                    heading: 'Unterstützte Sicherungsversionen',
                    bullets: [
                        'v7 (aktuell): wird von dieser Version erstellt; verschlüsselte Werte mit AES-256-GCM, gesamtes Archiv mit HMAC-SHA256 authentifiziert; Passwort immer erforderlich.',
                        'v6: kann weiterhin geprüft und wiederhergestellt werden; Passwort immer erforderlich; verschlüsselte Werte nutzen das ältere Verschlüsselungsverfahren.',
                        'v1–v5 (Altformat): altes, nicht authentifiziertes Format. Die Oberfläche zeigt eine Warnung und fährt erst fort, nachdem du ausdrücklich bestätigt hast, dass du der Datei vertraust. Der Umfang hängt von der Version ab: v1 nur Apps, v2 zusätzlich Geräte, v3 zusätzlich Tor, v4 zusätzlich HTTPS-Schlüssel, v5 vollständiger Umfang. Für Schlüssel aus v4/v5 wird das richtige Passwort der Sicherungsdatei benötigt.',
                        'Andere oder unbekannte Versionen, beschädigte Dateien und Dateien mit fehlgeschlagener Integritätsprüfung werden abgelehnt, bevor Einstellungen geändert werden.'
                    ]
                },
                {
                    heading: 'Werkseinstellungen',
                    paragraphs: [
                        'Für das Zurücksetzen auf Werkseinstellungen unter „System“ > „Zurücksetzen“ (Seitenüberschrift „Werkseinstellungen“) ist ein aktueller, vollständiger Export im Format v7 erforderlich. Erstelle zuerst eine Sicherung, wähle genau diese Datei auf der Seite zum Zurücksetzen aus und gib ihr Passwort ein. Die Konfiguration darf sich nach dem Export nicht ändern, und die Prüfung ist nur kurzzeitig gültig; Abbrechen oder ein Dateiwechsel macht sie ungültig. Export-Warnungen außer dem Hinweis auf eine reine Lokallizenz verhindern das Zurücksetzen.',
                        'Das Zurücksetzen löscht alle Einstellungen, Schlüssel, Registrierung und Lizenzaktivierung (eine lokale Lizenz wird vom Gerät neu bereitgestellt). Bewahre Sicherungsdatei und Passwort auf, um deine Konfiguration danach per Datei oder USB-Stick beim Start wiederherzustellen.'
                    ]
                }
            ]
        }
    },
    {
        id: 'updates',
        categoryId: 'system',
        related: ['backup', 'license', 'troubleshooting'],
        keywords: ['Update', 'Updates', 'Diagnose', 'diagnostics', 'Doctor', 'events', 'Ereignisse', 'Log', 'Filterlisten'],
        title: {
            en: 'Updates, diagnostics and Doctor',
            de: 'Updates, Diagnose und Doctor'
        },
        summary: {
            en: 'Keep eBlockerOS and filter lists current and use diagnostics, events, status and the Doctor to find the cause of problems.',
            de: 'Halte eBlockerOS und Filterlisten aktuell und nutze Diagnose, Ereignisse, Status und Doctor, um Problemen auf den Grund zu gehen.'
        },
        sections: {
            en: [
                {
                    heading: 'Updates',
                    paragraphs: [
                        'The Update page shows the installed eBlocker version, filter list version and available updates. Depending on the licence, automatic updates can be enabled and scheduled, or updates can be started manually. Do not interrupt an update that is running and wait for the system to finish.'
                    ]
                },
                {
                    heading: 'Diagnostics and events',
                    paragraphs: [
                        'Diagnostics can create a report with system information that helps when investigating a problem. Events show recent system activity, and the Status page lists the state of internal services. These views are usually the fastest way to see whether a problem is limited to one module.'
                    ]
                },
                {
                    heading: 'Doctor',
                    paragraphs: [
                        'The Doctor checks your network and configuration for common problems and shows recommendations. Run it after changing network settings, if devices are not protected or if the internet connection is unreliable. Follow the suggestions one at a time and test again afterwards.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Updates',
                    paragraphs: [
                        'Die Seite „Update“ zeigt die installierte eBlocker-Version, die Version der Filterlisten und verfügbare Aktualisierungen. Je nach Lizenz können automatische Updates aktiviert und zeitlich geplant oder manuell gestartet werden. Unterbrich ein laufendes Update nicht und warte, bis das System fertig ist.'
                    ]
                },
                {
                    heading: 'Diagnose und Ereignisse',
                    paragraphs: [
                        'Die Diagnose kann einen Bericht mit Systeminformationen erstellen, der bei der Untersuchung eines Problems hilft. Ereignisse zeigen die jüngsten Systemaktivitäten, und die Statusseite listet den Zustand der internen Dienste auf. Diese Ansichten zeigen meist am schnellsten, ob ein Problem auf ein Modul begrenzt ist.'
                    ]
                },
                {
                    heading: 'Doctor',
                    paragraphs: [
                        'Der Doctor prüft dein Netzwerk und deine Konfiguration auf typische Probleme und zeigt Empfehlungen. Starte ihn nach Änderungen an den Netzwerkeinstellungen, wenn Geräte nicht geschützt sind oder die Internetverbindung unzuverlässig ist. Folge den Hinweisen einzeln und teste danach erneut.'
                    ]
                }
            ]
        }
    },
    {
        id: 'edition',
        categoryId: 'system',
        related: ['overview', 'license'],
        keywords: [BRANDING.edition, 'Community Edition', 'Edition', 'Fork', 'Marke', 'trademark', 'EUPL', 'Open Source', 'Copyright', 'Lizenz'],
        title: {
            en: 'Edition, open source and trademarks',
            de: 'Edition, Open Source und Marken'
        },
        summary: {
            en: 'This edition is an independent fork of eBlockerOS. The EUPL 1.2 covers the source code, but not the eBlocker trademarks.',
            de: 'Diese Edition ist ein unabhängiger Fork von eBlockerOS. Die EUPL 1.2 gilt für den Quellcode, nicht für die eBlocker-Marken.'
        },
        sections: {
            en: [
                {
                    heading: 'Independent project',
                    paragraphs: [
                        `${BRANDING.edition} is an independent fork of eBlockerOS. It is not affiliated with, operated by, or endorsed by ${BRANDING.upstreamCompany}. The fork is distributed under its own edition name to distinguish it from the upstream project.`
                    ]
                },
                {
                    heading: 'EUPL 1.2 and modification notice',
                    paragraphs: [
                        'eBlockerOS is licensed under the European Union Public Licence (EUPL) 1.2. The original copyright and licence notices remain unchanged. Under Article 5 of the EUPL, modified versions must carry a prominent notice that the work has been modified and the date of modification. This fork was modified on ' + BRANDING.modifiedOn.en + '.'
                    ]
                },
                {
                    heading: 'Trademarks',
                    paragraphs: [
                        `The EUPL 1.2 does not grant permission to use trade names, trademarks or logos. The names eBlocker, eBlockerOS and the eBlocker logo are claimed as trademarks by ${BRANDING.upstreamCompany} and are used only to describe the origin of this fork and to reproduce the trademark notices. ${BRANDING.edition} is not an official product of ${BRANDING.upstreamCompany}.`
                    ]
                }
            ],
            de: [
                {
                    heading: 'Unabhängiges Projekt',
                    paragraphs: [
                        `${BRANDING.edition} ist ein unabhängiger Fork von eBlockerOS und steht in keiner Verbindung zur ${BRANDING.upstreamCompany}; das Projekt wird von dieser weder betrieben noch unterstützt oder genehmigt. Der Fork wird unter einem eigenen Editionsnamen verbreitet, um ihn vom Upstream-Projekt zu unterscheiden.`
                    ]
                },
                {
                    heading: 'EUPL 1.2 und Änderungshinweis',
                    paragraphs: [
                        'eBlockerOS steht unter der European Union Public Licence (EUPL) 1.2. Die ursprünglichen Copyright- und Lizenzhinweise bleiben unverändert. Nach Artikel 5 der EUPL müssen veränderte Versionen einen deutlichen Hinweis darauf tragen, dass das Werk verändert wurde, sowie das Datum der Änderung nennen. Dieser Fork wurde am ' + BRANDING.modifiedOn.de + ' verändert.'
                    ]
                },
                {
                    heading: 'Marken',
                    paragraphs: [
                        `Die EUPL 1.2 gewährt keine Erlaubnis zur Nutzung von Handelsnamen, Marken oder Logos. Die Namen eBlocker, eBlockerOS und das eBlocker-Logo werden von der ${BRANDING.upstreamCompany} als Marken beansprucht und nur zur Beschreibung der Herkunft dieses Forks und zur Wiedergabe der Markenhinweise verwendet. ${BRANDING.edition} ist kein offizielles Produkt der ${BRANDING.upstreamCompany}.`
                    ]
                }
            ]
        }
    },
    {
        id: 'troubleshooting',
        categoryId: 'system',
        related: ['dashboard', 'dns', 'https', 'backup'],
        keywords: ['problem', 'Hilfe', 'Fehler', 'troubleshooting', 'Seite lädt nicht', 'kein Internet', 'langsam', 'Diagnose'],
        title: {
            en: 'Help with problems',
            de: 'Hilfe bei Problemen'
        },
        summary: {
            en: 'First steps when a website does not load, a device has no internet access or eBlockerOS behaves unexpectedly.',
            de: 'Erste Schritte, wenn eine Website nicht lädt, ein Gerät kein Internet hat oder sich eBlockerOS unerwartet verhält.'
        },
        sections: {
            en: [
                {
                    heading: 'A website does not load',
                    paragraphs: [
                        'Pause protection briefly from the Controlbar for that device and reload the page. If it works afterwards, a filter list or custom rule may be blocking a required resource. Check the Blocker analysis and add only the specific domain to the whitelist if it is safe. For HTTPS errors, check whether the root certificate is trusted and whether a trusted domain or app is needed.'
                    ]
                },
                {
                    heading: 'No internet or connection problems',
                    paragraphs: [
                        'Check whether the device is enabled in Settings under Devices and whether its DNS queries reach eBlocker. Look at the Status and DNS status pages, run the Doctor and review recent Events. After changing network settings, restart the affected device so it picks up the new gateway or DNS configuration.'
                    ]
                },
                {
                    heading: 'Getting more help',
                    paragraphs: [
                        'Use the help buttons on each settings page for explanations of the options shown there. For deeper troubleshooting, create a diagnostics report and note what changed before the problem appeared. This built-in help works offline; no external website is required.'
                    ]
                }
            ],
            de: [
                {
                    heading: 'Eine Website lädt nicht',
                    paragraphs: [
                        'Pausiere den Schutz für das Gerät kurz über die Controlbar und lade die Seite neu. Funktioniert sie danach, blockiert möglicherweise eine Filterliste oder eine eigene Regel eine benötigte Ressource. Prüfe die Blocker-Analyse und setze nur die konkrete Domain auf die Whitelist, wenn sie unbedenklich ist. Bei HTTPS-Fehlern prüfe, ob das Stammzertifikat vertrauenswürdig ist und ob eine vertrauenswürdige Domain oder App nötig ist.'
                    ]
                },
                {
                    heading: 'Kein Internet oder Verbindungsprobleme',
                    paragraphs: [
                        'Prüfe unter „Geräte“, ob das Gerät aktiviert ist und ob seine DNS-Abfragen eBlocker erreichen. Sieh dir die Status- und DNS-Statusseite an, starte den Doctor und prüfe die letzten Ereignisse. Nach Änderungen an den Netzwerkeinstellungen solltest du das betroffene Gerät neu starten, damit es die neue Gateway- oder DNS-Konfiguration übernimmt.'
                    ]
                },
                {
                    heading: 'Weitere Hilfe',
                    paragraphs: [
                        'Nutze die Hilfe-Buttons auf den Einstellungsseiten, um die dort angezeigten Optionen erklärt zu bekommen. Für die tiefere Fehlersuche kannst du einen Diagnosebericht erstellen und notieren, was sich vor dem Auftreten des Problems geändert hat. Diese integrierte Hilfe funktioniert offline; eine externe Website ist nicht erforderlich.'
                    ]
                }
            ]
        }
    }
];

export function getHelpLanguage(locale: string): HelpLanguage {
    return locale === 'de' ? 'de' : 'en';
}

export function getHelpTopic(topicId: string): HelpTopic | undefined {
    return helpTopics.find((topic) => topic.id === topicId);
}

export function getHelpCategory(categoryId: string): HelpCategory | undefined {
    return helpCategories.find((category) => category.id === categoryId);
}

export function getTopicsForCategory(categoryId: string): HelpTopic[] {
    return helpTopics.filter((topic) => topic.categoryId === categoryId);
}

export function helpTopicSearchText(topic: HelpTopic, language: HelpLanguage): string {
    const category = getHelpCategory(topic.categoryId);
    const sections = topic.sections[language] || [];
    const parts: string[] = [
        topic.title[language],
        topic.summary[language],
        category ? category.title[language] : '',
        ...(topic.keywords || [])
    ];
    sections.forEach((section) => {
        parts.push(section.heading);
        if (section.paragraphs) {
            parts.push(...section.paragraphs);
        }
        if (section.bullets) {
            parts.push(...section.bullets);
        }
    });
    for (const entry of quickAnswersFor(topic.id)) {
        const answer = entry[language];
        parts.push(answer.title, answer.tooltip, answer.body);
    }
    return parts.join(' ').toLocaleLowerCase(language);
}
