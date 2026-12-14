# Qeyvacy

Offline-Passwort-Manager für Android (GrapheneOS) im Liquid-Glass-Look.
Liest und schreibt normale KeePass-Dateien (`.kdbx`), füllt Logins per Fingerabdruck aus,
erzeugt 2FA-Codes und speichert Passkeys.

App-ID: `at.qeyvacy.app` · Mindestens Android 14 · Lizenz: GPL v3

## Funktionen

- Tresor im privaten Speicher der App (kann nicht versehentlich verschoben oder gelöscht werden), vorhandene `.kdbx` übernehmen, Sicherung als `.kdbx` exportieren
- Vorlagen-Gruppe aus KeePassDX (E-Mail, Bank …) wird ausgeblendet
- Qeyvacy-Tastatur im Glas-Look: Wortvorschläge, Autokorrektur (Löschen macht sie rückgängig), Wisch-Tippen, gelernte Wörter (verschlüsselt, nie aus Passwortfeldern), Deutsch/Englisch; Konto-Leiste zum Ausfüllen ohne Zwischenablage
- Liste, Suche, Filter (Alle, Passkeys, Codes, Sicherheit)
- Eintrag ansehen, bearbeiten, löschen (Papierkorb), Gruppen
- Passwort-Generator (SecureRandom)
- Entsperren mit Fingerabdruck – Schlüssel im StrongBox-Chip
- Autofill in Apps und Browsern, immer erst nach Fingerabdruck
- 2FA-Codes (TOTP) per QR-Code (ZXing, ohne Google) oder Schlüssel
- Passkeys anlegen und verwenden (Credential Manager)

## Sicherheit

- Internet nur für das In-App-Update (nur auf Knopfdruck, nur HTTPS zu GitHub, Signaturprüfung vor der Installation); unter GrapheneOS lässt sich „Netzwerk“ für Qeyvacy abschalten
- Neuer Tresor: Argon2id mit 256 MiB Speicher, allen Kernen, Durchläufe für ca. 1,5 s; ChaCha20
- Ausfüllen nur bei exakt passender Domain (Browser muss mit geprüfter Signatur auf der
  Vertrauensliste stehen) bzw. exakt passender App-Signatur (SHA-256)
- Zwischenablage wird nach 30 Sekunden geleert und als „sensibel“ markiert
- Sperre bei Display aus und nach 5 Minuten ohne Benutzung (einstellbar)
- Kein Android-Backup, Screenshots gesperrt (FLAG_SECURE)

## Herunterladen und Updates

Die fertige App liegt unter **Releases**: [neueste Version](https://github.com/foragario4-collab/Qeyvacy/releases/latest).
`Qeyvacy.apk` antippen und installieren. Updates genauso – die Daten bleiben erhalten.

In der App: **Einstellungen → Nach Update suchen** lädt die neueste Version direkt von GitHub, prüft die Signatur und startet die Installation.
Internet wird nur dabei benutzt, nie im Hintergrund. Alternativ kann man das Repository in [Obtainium](https://github.com/ImranR98/Obtainium) eintragen.

## Tastatur einschalten

Einstellungen → Tastatur → „Qeyvacy-Tastatur einschalten“, dort Qeyvacy-Tastatur aktivieren und dann als Tastatur wählen
(Globus-Taste lange drücken wechselt zwischen Tastaturen). Wörterbücher: AOSP LatinIME (Apache 2.0), übernommen aus OpenBoard; Worthäufigkeiten aus FrequencyWords von Hermit Dave (CC BY-SA 4.0, OpenSubtitles 2018).

## APK bauen (GitHub)

Jeder Push auf `main` baut die App. Damit eine installierbare, signierte APK und ein
Release entstehen, braucht das Repository unter
**Settings → Secrets and variables → Actions** vier Secrets
(die Werte stehen in `ANLEITUNG.txt` im Ordner mit dem Signatur-Schlüssel):

- `QEYVACY_KEYSTORE_BASE64`
- `QEYVACY_KEYSTORE_PASSWORD`
- `QEYVACY_KEY_ALIAS`
- `QEYVACY_KEY_PASSWORD`

Ohne Secrets wird nur eine unsignierte Test-APK gebaut (nicht installierbar, kein Release).
**Den Signatur-Schlüssel nie ins Repository hochladen.**

## Einrichten am Handy

1. APK installieren und öffnen, Tresor anlegen oder vorhandene `.kdbx` übernehmen. Ab und zu unter Einstellungen → „Sicherung exportieren“ eine Kopie sichern – beim Deinstallieren wird der Tresor gelöscht.
2. Fingerabdruck aktivieren (wird nach dem ersten Entsperren angeboten).
3. Einstellungen → Autofill-Dienst → Qeyvacy wählen.
4. Einstellungen → Passkeys → in den System-Einstellungen Qeyvacy als Anbieter aktivieren.
5. Vanadium: in den Browser-Einstellungen bei den Autofill-Diensten das Ausfüllen über einen anderen Dienst (Qeyvacy) erlauben.

## Herkunft und Lizenz

Qeyvacy ist freie Software unter der GNU General Public License v3 (siehe `LICENSE`).

Die Module `database` und `crypto` stammen unverändert aus
[KeePassDX](https://github.com/Kunzisoft/KeePassDX) von Jeremy Jamet / Kunzisoft (GPL v3).
Die Formularerkennung für Autofill (`StructureParser`), die Passkey-Datenklassen und große
Teile von `PasskeyHelper` sind aus KeePassDX übernommen; Autofill und Passkeys sind nach dem
Vorbild von KeePassDX umgesetzt. Die Vertrauenslisten für Browser stammen ebenfalls aus KeePassDX.

Weitere Lizenzen: Bouncy Castle (MIT), Joda-Time / Commons IO / AndroidX / ZXing (Apache 2.0),
Schrift Inter (SIL OFL 1.1) – siehe Ordner `LICENSES`.
