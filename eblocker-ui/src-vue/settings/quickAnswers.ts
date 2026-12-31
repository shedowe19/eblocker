export const quickAnswers = [
    {
        id: 'dnsFirewall', topicId: 'dns',
        de: {
            title: "Was sieht die DNS-Firewall?",
            tooltip: "Sie prüft Domainnamen.",
            body: "Ein einzelner Unterpfad einer Website lässt sich anhand einer DNS-Anfrage allein nicht unterscheiden."
        },
        en: {
            title: "What can the DNS firewall see?",
            tooltip: "It examines domain names.",
            body: "A DNS lookup alone cannot distinguish individual paths on a website."
        }
    },
    {
        id: 'dnsServers', topicId: 'dns',
        de: {
            title: "Warum fehlt eine Anfrage?",
            tooltip: "Prüfe zuerst den DNS-Server des Geräts.",
            body: "Eine bereits zwischengespeicherte Adresse kann ohne erneute DNS-Anfrage genutzt werden. Auch ein eigener DNS-Dienst im Browser kann die Anzeige erklären."
        },
        en: {
            title: "Why is a lookup missing?",
            tooltip: "Check the device’s DNS server first.",
            body: "A cached address may be used without another lookup. A separate DNS service in the browser can also explain missing entries."
        }
    },
    {
        id: 'blocker', topicId: 'blocker',
        de: {
            title: "Warum bleibt Werbung sichtbar?",
            tooltip: "Werbung und Inhalt können dieselbe Domain nutzen.",
            body: "Wenn beide vom selben Host kommen, würde eine DNS-Sperre auch den gewünschten Inhalt treffen."
        },
        en: {
            title: "Why do I still see ads?",
            tooltip: "Ads and content can share a domain.",
            body: "When they come from the same host, a DNS block would affect the content too."
        }
    },
    {
        id: 'blocklists', topicId: 'blocker',
        de: {
            title: "Welche Blockliste ist sinnvoll?",
            tooltip: "Beginne mit wenigen passenden Listen.",
            body: "Ändere jeweils nur eine Liste. Prüfe danach, ob Anmeldung, Medien und wichtige Apps weiter funktionieren."
        },
        en: {
            title: "Which blocklist should I choose?",
            tooltip: "Start with a few relevant lists.",
            body: "Change one list at a time. Then check sign-in, media playback and important apps."
        }
    },
    {
        id: 'allowlists', topicId: 'blocker',
        de: {
            title: "Wie grenze ich eine Ausnahme ein?",
            tooltip: "Ermittle die tatsächlich benötigte Domain.",
            body: "Prüfe vor dem Erlauben, welche Geräte betroffen wären. Teste danach die zuvor gestörte Funktion erneut."
        },
        en: {
            title: "How do I limit an exception?",
            tooltip: "Identify the domain actually needed.",
            body: "Check which devices would be affected before allowing it. Then retry the affected function."
        }
    },
    {
        id: 'advancedFilter', topicId: 'blocker',
        de: {
            title: "Warum genügt der Domainname manchmal nicht?",
            tooltip: "Inhaltsfilter können einzelne Anfragen unterscheiden.",
            body: "Für eine Prüfung von Pfaden in verschlüsselten Verbindungen muss der Filter den Inhalt lesen können."
        },
        en: {
            title: "When is a domain name insufficient?",
            tooltip: "Content filters can distinguish individual requests.",
            body: "Filtering paths in encrypted connections requires access to the contents."
        }
    },
    {
        id: 'https', topicId: 'https',
        de: {
            title: "Was ändert die HTTPS-Prüfung?",
            tooltip: "Der eBlocker prüft verschlüsselten Verkehr auf dem Übertragungsweg.",
            body: "Besprich die Prüfung mit den Nutzern des Geräts. Beachte, welche Anwendungen sensible Daten übertragen."
        },
        en: {
            title: "What changes with HTTPS inspection?",
            tooltip: "eBlocker inspects encrypted traffic in transit.",
            body: "Discuss inspection with device users and consider which apps handle sensitive information."
        }
    },
    {
        id: 'httpsCertificate', topicId: 'https',
        de: {
            title: "Wozu dient das Zertifikat?",
            tooltip: "Es macht die lokale Prüfung für unterstützte Browser möglich.",
            body: "Prüfe, ob das Zertifikat von deinem eigenen eBlocker stammt. Manche Browser haben einen eigenen Zertifikatsspeicher."
        },
        en: {
            title: "What is the certificate for?",
            tooltip: "It enables local inspection in supported browsers.",
            body: "Verify that the certificate comes from your own eBlocker. Some browsers use a separate certificate store."
        }
    },
    {
        id: 'httpsFails', topicId: 'https',
        de: {
            title: "Warum scheitert eine App trotz Zertifikat?",
            tooltip: "Manche Apps akzeptieren nur bestimmte Zertifikate.",
            body: "Vergleiche App und Browser auf demselben Gerät. Ignoriere Zertifikatswarnungen nicht."
        },
        en: {
            title: "Why does an app fail despite the certificate?",
            tooltip: "Some apps only accept specific certificates.",
            body: "Compare the app and browser on the same device. Do not ignore certificate warnings."
        }
    },
    {
        id: 'parentalControl', topicId: 'parental',
        de: {
            title: "Warum gilt eine Zeitregel unerwartet?",
            tooltip: "Prüfe Profil und Uhrzeit.",
            body: "Vergleiche Wochentag, Zeitfenster und Zeitzone mit der aktuellen Nutzung des Geräts."
        },
        en: {
            title: "Why did a time rule apply unexpectedly?",
            tooltip: "Check the profile and clock.",
            body: "Compare the day, time window and time zone with the actual time of use."
        }
    },
    {
        id: 'userProfiles', topicId: 'parental',
        de: {
            title: "Wer nutzt ein gemeinsam genutztes Gerät?",
            tooltip: "Gerätename und Person sind unterschiedliche Angaben.",
            body: "Kontrolliere die Zuordnung zum Anwender und das zugehörige Profil vor Änderungen an Regeln."
        },
        en: {
            title: "Who uses a shared device?",
            tooltip: "A device name does not identify a person.",
            body: "Check the assigned user and profile before changing rules."
        }
    },
    {
        id: 'ipAnon', topicId: 'tor',
        de: {
            title: "Was verbirgt eine andere IP-Adresse?",
            tooltip: "Die Gegenstelle sieht die Adresse des Ausgangs.",
            body: "Cookies und angemeldete Konten können dich weiterhin erkennbar machen."
        },
        en: {
            title: "What does a different IP address hide?",
            tooltip: "The destination sees the exit address.",
            body: "Cookies and signed-in accounts can still identify you."
        }
    },
    {
        id: 'tor', topicId: 'tor',
        de: {
            title: "Warum laden Seiten über Tor langsamer?",
            tooltip: "Der Verkehr passiert mehrere Stationen.",
            body: "Auch die Auslastung dieser Stationen beeinflusst die Ladezeit. Manche Dienste schränken Tor-Zugriffe ein."
        },
        en: {
            title: "Why are pages slower over Tor?",
            tooltip: "Traffic passes through several relays.",
            body: "Relay load also affects response times. Some services restrict Tor access."
        }
    },
    {
        id: 'vpnHome', topicId: 'mobile',
        de: {
            title: "Wie prüfe ich den mobilen Zugang?",
            tooltip: "Teste die Verbindung außerhalb des Heim-WLANs.",
            body: "Kontrolliere im Mobilfunknetz den VPN-Status und ob der erwartete Schutz aktiv ist."
        },
        en: {
            title: "How do I check remote access?",
            tooltip: "Test outside your home Wi-Fi.",
            body: "On a mobile connection, check VPN status and confirm that the expected protection is active."
        }
    },
    {
        id: 'trustedApps', topicId: 'trusted',
        de: {
            title: "Wann ist eine App-Ausnahme sinnvoll?",
            tooltip: "Grenze die Störung zuerst ein.",
            body: "Prüfe, ob nur diese App betroffen ist und welche Ziele die Ausnahme umfasst. Entferne unnötige Ausnahmen."
        },
        en: {
            title: "When is an app exception useful?",
            tooltip: "Narrow down the problem first.",
            body: "Check whether only this app is affected and which destinations the exception covers. Remove unnecessary exceptions."
        }
    },
    {
        id: 'trustedDomains', topicId: 'trusted',
        de: {
            title: "Was bedeutet eine vertrauenswürdige Domain?",
            tooltip: "Die Ausnahme betrifft die jeweilige Prüfung.",
            body: "Vertrauen für die HTTPS-Prüfung und das Erlauben einer Domain im DNS-Filter sind getrennte Entscheidungen."
        },
        en: {
            title: "What does a trusted domain mean?",
            tooltip: "An exception applies to a particular check.",
            body: "Trusting a domain for HTTPS inspection and allowing it in a DNS filter are separate decisions."
        }
    },
    {
        id: 'recording', topicId: 'dashboard',
        de: {
            title: "Was bedeutet „teilweise blockiert“?",
            tooltip: "Die Geräte-Firewall zeigt gemischte Filterergebnisse.",
            body: "Die Domain ist nicht als ganzes Ziel gesperrt. In der Aufzeichnung gibt es sowohl durch Muster blockierte als auch durchgelassene Anfragen. Das ist keine Prozentangabe."
        },
        en: {
            title: "What does “partially blocked” mean?",
            tooltip: "The device firewall shows mixed filter results.",
            body: "The domain is not blocked as a whole. The recording contains both blocked and passed requests in the pattern counts. This is not a percentage."
        }
    },
    {
        id: 'devices', topicId: 'devices',
        de: {
            title: "Ist ein aktives Gerät online?",
            tooltip: "Schutzstatus und Erreichbarkeit sind getrennt zu prüfen.",
            body: "Vergleiche den eingestellten Schutz mit der letzten Aktivität. Ein schlafendes Gerät kann weiterhin konfiguriert sein."
        },
        en: {
            title: "Is an active device online?",
            tooltip: "Check protection and reachability separately.",
            body: "Compare protection settings with recent activity. A sleeping device can still be configured."
        }
    },
    {
        id: 'events', topicId: 'troubleshooting',
        de: {
            title: "Welche Ereignisse helfen bei der Fehlersuche?",
            tooltip: "Notiere den Zeitpunkt der Störung.",
            body: "Vergleiche Meldungen kurz davor und danach. Halte auch fest, ob mehrere Geräte gleichzeitig betroffen waren."
        },
        en: {
            title: "Which events help with troubleshooting?",
            tooltip: "Note when the problem occurred.",
            body: "Compare messages immediately before and after the problem. Record whether multiple devices were affected."
        }
    },
    {
        id: 'backup', topicId: 'backup',
        de: {
            title: "Wann sollte ich sichern?",
            tooltip: "Sichere vor größeren Änderungen.",
            body: "Notiere Datum und Softwarestand. Bewahre die Sicherung getrennt vom eBlocker auf."
        },
        en: {
            title: "When should I back up?",
            tooltip: "Back up before major changes.",
            body: "Record the date and software version. Keep the backup separate from eBlocker."
        }
    },
    {
        id: 'factoryReset', topicId: 'backup',
        de: {
            title: "Was ist vor einem Werksreset wichtig?",
            tooltip: "Lokale Einstellungen können verloren gehen.",
            body: "Prüfe die Sicherung und den geplanten Weg zur erneuten Einrichtung, bevor du das Zurücksetzen bestätigst."
        },
        en: {
            title: "What matters before a factory reset?",
            tooltip: "Local settings may be lost.",
            body: "Check your backup and setup plan before confirming a reset."
        }
    },
    {
        id: 'resetPassword', topicId: 'troubleshooting',
        de: {
            title: "Was tun bei vergessenem Passwort?",
            tooltip: "Prüfe, welcher Zugang betroffen ist.",
            body: "Unterscheide den Zugang zur Administration von einem Anwenderprofil. Prüfe die für deine Version vorgesehene Rücksetzung vor einem Werksreset."
        },
        en: {
            title: "What if I forgot my password?",
            tooltip: "Identify the affected login.",
            body: "Distinguish administrator access from a user profile. Check the reset procedure for your version before a factory reset."
        }
    },
    {
        id: 'configBackup', topicId: 'backup',
        de: {
            title: "Was umfasst eine Konfigurationssicherung?",
            tooltip: "Prüfe den angegebenen Sicherungsumfang.",
            body: "Gehe bei einer Konfigurationsdatei nicht davon aus, dass auch Aufzeichnungen und Statistiken enthalten sind."
        },
        en: {
            title: "What does a configuration backup include?",
            tooltip: "Check the stated scope.",
            body: "Do not assume that a settings file also contains recordings and statistics."
        }
    },
    {
        id: 'network', topicId: 'troubleshooting',
        de: {
            title: "Wie grenze ich ein Netzwerkproblem ein?",
            tooltip: "Vergleiche zwei Geräte im gleichen Netz.",
            body: "Prüfe jeweils IP-Adresse, Gateway und DNS-Server. Notiere Abweichungen vor einer Änderung."
        },
        en: {
            title: "How do I narrow down a network problem?",
            tooltip: "Compare two devices on the same network.",
            body: "Check each IP address, gateway and DNS server. Note differences before making changes."
        }
    },
    {
        id: 'doctor', topicId: 'troubleshooting',
        de: {
            title: "Was gehört in eine Diagnosebeschreibung?",
            tooltip: "Beschreibe einen wiederholbaren Ablauf.",
            body: "Nenne Softwarestand, betroffene Funktion, erwartetes und beobachtetes Verhalten. Entferne private Angaben aus Screenshots."
        },
        en: {
            title: "What should a diagnostic note include?",
            tooltip: "Describe repeatable steps.",
            body: "Include software version, affected feature, expected and actual behavior. Remove private details from screenshots."
        }
    },
];

export function quickAnswersFor(topicId: string) {
    return quickAnswers.filter((entry) => entry.topicId === topicId);
}
