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
