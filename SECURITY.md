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
