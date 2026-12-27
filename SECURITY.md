# Sicherheit – Qeyvacy

## Lücke melden

Bitte Sicherheitslücken **nicht** als öffentliches Issue melden.
Stattdessen über GitHub: **Security → Report a vulnerability** (privater Bericht)
im Repository `foragario4-collab/Qeyvacy`.

Bitte angeben: betroffene Version (Einstellungen → Info), Schritte zum Nachstellen,
erwartete und tatsächliche Wirkung.

## Zusage

- Eingangsbestätigung innerhalb von 7 Tagen.
- Einschätzung und Plan innerhalb von 30 Tagen.
- Behebung so schnell wie möglich; Veröffentlichung der Details erst nach dem Update.
- Wer verantwortungsvoll meldet, wird auf Wunsch in den Release-Notizen genannt.

## Geltungsbereich

Im Bereich: die Qeyvacy-App (Tresor, Entsperren, Autofill, Passkeys, Tastatur,
Zwischenablage, Updater) und der Build-Workflow in diesem Repository.

Nicht im Bereich: die übernommenen KeePassDX-Module `database` und `crypto`
(bitte an KeePassDX melden), Android/GrapheneOS selbst, Angriffe mit Root-Rechten
oder entsperrtem Bootloader, Social Engineering.

## Bekannte Grenzen

- Die Tastatur sieht im Browser die Website nicht; dort wird das Konto bewusst von Hand gewählt.
- Die Liste der zuletzt benutzten Einträge (nur zufällige IDs) liegt verschlüsselt mit einem
  Schlüssel aus dem Android-Keystore.

## Audit Runde 2 (18.12.2026) – Fuzzing der KeePassDX-Parser

Byte-Fuzzing (über 50 000 veränderte .kdbx-Dateien, KDBX 3.1 und 4) und XML-Fuzzing
(über 1 900 gültig verschlüsselte Dateien mit kaputtem oder bösartigem Inhalt). Behoben:

- Abgeschnittene Datei → Endlosschleife beim Entsperren (Dateiende wurde als 0xFF gelesen).
- Feldlängen im Kopf, im inneren Kopf und im KDF-Wörterbuch begrenzt, negative Längen abgewiesen.
- Datenblöcke max. 256 MiB, Blöcke werden in einem Stück statt Byte für Byte gelesen (schneller).
- Manipulierte KDF-Werte: Argon2 max. 10 000 Durchläufe und 256 GiB×Durchläufe,
  AES-KDF max. 1 Mrd. Runden – verhindert, dass eine Datei das Entsperren stundenlang blockiert.
- XML: DOCTYPE/ENTITY werden abgelehnt (Billion Laughs, externe Entitäten),
  Verschachtelung max. 1 024 Ebenen (sonst quadratische Laufzeit im Parser).

Ergebnis danach: keine Abstürze, keine Hänger außer legitim hohen KDF-Werten unter der Obergrenze.
Passkey-Eingaben (JSON) werden in try/catch verarbeitet; der CBOR-Decoder wird nie mit fremden Daten aufgerufen.

## Audit Runde 3 (27.12.2026) – externer Bericht

- **Passkey an fremde App (Medium) – behoben.** Eine App ohne bestätigte Website bekommt nur dann eine Anmeldung,
  wenn ihre Signatur schon mit dem Eintrag verknüpft ist (geprüft beim Anbieten und direkt vor dem Signieren).
  Verknüpfen geht nicht mehr aus der Anfrage heraus, sondern nur bewusst im Eintrag in Qeyvacy.
  Das Fenster nennt die anfragende App samt Paketname. Beim Anlegen kann eine App einen Passkey nur zu
  Einträgen hinzufügen, die schon mit ihr verknüpft sind.
- GitHub-Actions sind per Commit-SHA festgelegt.
- Abhängigkeiten werden bei Änderungen und wöchentlich gegen OSV geprüft (`abhaengigkeiten.yml`).
- Sprachmodelle: Inhalt wird vor dem ersten Laden je App-Start per SHA-256 geprüft.
- Debug-Ausgabe im CBOR-Decoder entfernt.

Bewusst nicht geändert:

- **signCount bleibt 0.** Der Tresor wird als Datei mitgeführt, zusammengeführt und gesichert. Ein Zähler könnte dabei
  zurückspringen und Websites würden den Passkey als geklont sperren. WebAuthn sieht 0 für solche Passkeys vor.
- **crossOrigin:** Bei Browsern stammt clientData vom Browser (Qeyvacy bekommt nur den Hash); `false` steht nur
  bei Anfragen von Apps, wo es zutrifft.

## Audit Runde 4 (27.12.2026) – drei getrennte Prüfungen, auch `database` und `crypto`

Vergleich mit KeePassDX 4.6.2; Krypto- und nativer Code sind unverändert. Behoben:

- **Kritisch:** Sperren während Speichern oder Zusammenführen konnte den Tresor zerstören. Der Speicher wird jetzt erst
  nach dem laufenden Schreibvorgang geleert, neue Stände werden vor dem Austausch geprüft und auf den Speicher
  geschrieben (fsync), und eine beschädigte Datei wird aus der letzten Sicherheitskopie wiederhergestellt.
- Sperren während des Entsperrens gilt jetzt sicher.
- **Ausfüllen über die Tastatur** ist an die freigegebene Website gebunden; bei Seiten-, Feld-, App-Wechsel oder
  Sperren wird das Konto verworfen. Eingebettete Webseiten in Apps und unverschlüsselte Seiten (http) gelten als
  unbestätigt. Name, Passwort und Cursor müssen zur selben Website gehören (fremde Rahmen).
- Warnung mit Paketname bei noch nicht verknüpften Apps; Overlays über Bestätigungsfenstern sind gesperrt.
- Mitgeführte Datei: Änderungen von außen werden auch nach einem Schreibfehler nicht überschrieben.
- Zusammenführen: Anhänge im Verlauf, zwei Papierkörbe und Löschvermerke werden richtig übernommen.
- Diktat wird bei App-Wechsel oder ausgeblendeter Tastatur verworfen; am Sperrbildschirm keine Zwischenablage,
  gelernten Wörter oder Kontonamen.
- Grenzen: höchstens 10 000 Anhänge und 512 MB entpackt.
- Der Signaturschlüssel ist nur noch in einem eigenen Job ohne Gradle verfügbar, das Zertifikat wird geprüft.

Bekannte Restpunkte:

- Wählt man für eine App von Hand ein Konto (mit Warnung), wird sie mit dem Eintrag verknüpft und darf danach nach
  Fingerabdruck auch dessen Passkey anfragen.
- Meldet der Browser eine neue Seite nicht binnen etwa einer halben Sekunde, erkennt die Tastatur den Wechsel nicht.
- Schwache KDF-Werte einer importierten Datei bleiben erhalten.
- Wird die App vom System beendet, entfällt das Löschen der Zwischenablage nach 30 Sekunden.
