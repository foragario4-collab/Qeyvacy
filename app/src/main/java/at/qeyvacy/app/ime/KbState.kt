/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Art des Eingabefelds – bestimmt Tasten, Vorschläge und ob gelernt werden darf. */
enum class FieldKind { TEXT, PASSWORD, EMAIL, URI, NUMBER, PHONE }

/** Ausgewähltes Konto für die Passwort-Leiste (nur im Speicher, verfällt nach kurzer Zeit). */
class PickedCredential(
    val packageName: String,
    /** Website, für die freigegeben wurde – nur dort darf eingesetzt werden; null = unbekannt */
    val domain: String?,
    val title: String,
    val username: String,
    val password: CharArray,
    val entryId: java.util.UUID,
    val hasOtp: Boolean,
    val until: Long
)

/** Ein Vorschlag in der Leiste. [auto] = wird beim Leerzeichen automatisch eingesetzt. */
data class BarWord(val text: String, val auto: Boolean = false, val literal: Boolean = false)

/** Alles, was die Oberfläche der Tastatur anzeigt. */
class KbState {
    /** 0 Buchstaben, 1 Ziffern, 2 Zeichen, 3 Emoji, 4 Zwischenablage */
    var mode by mutableIntStateOf(0)
    /** 0 aus, 1 einmal, 2 Feststelltaste */
    var shift by mutableIntStateOf(0)
    var lang by mutableStateOf("de")
    var kind by mutableStateOf(FieldKind.TEXT)
    var actionLabel by mutableStateOf("Eingabe")
    var actionBlue by mutableStateOf(false)
    var words by mutableStateOf<List<BarWord>>(emptyList())
    var inline by mutableStateOf<List<View>>(emptyList())
    var credential by mutableStateOf<PickedCredential?>(null)
    var showCredential by mutableStateOf(false)
    /** Beschriftung des Konto-Knopfs in Anmeldefeldern, z. B. „N26 – Passwort“ */
    var accountLabel by mutableStateOf("Konto wählen")
    /** Qeyvacys eigenes Autofill hat dieses Feld als Anmeldefeld erkannt → Konto-Knopf zeigen */
    var loginField by mutableStateOf(false)
    var swipeEnabled by mutableStateOf(true)
    var numberRow by mutableStateOf(false)
    /** Emoji: sichtbare Kategorie (0 = zuletzt benutzt, 1…8) und Sprungziel nach Antippen (-1 = keins) */
    var emojiCat by mutableIntStateOf(1)
    var emojiJump by mutableIntStateOf(-1)
    var clipsRecent by mutableStateOf<List<Clip>>(emptyList())
    var clipsPinned by mutableStateOf<List<Clip>>(emptyList())
    /** Gerade kopiert: steht kurz in der Mitte der Leiste zum direkten Einfügen */
    var freshClip by mutableStateOf<Clip?>(null)
    /** Spracheingabe: 0 aus, 1 Modell lädt, 2 hört zu, 3 erkennt */
    var voice by mutableIntStateOf(0)
    var voiceLevel by mutableFloatStateOf(0f)
    /** Live-Text während des Sprechens (nur TinyASR) */
    var voiceLive by mutableStateOf("")
    var voiceMsg by mutableStateOf<String?>(null)
    var micKey by mutableStateOf(true)
    /** Feste Sprache der Spracheingabe zur Anzeige, leer = automatisch */
    var voiceLangName by mutableStateOf("")
    /** 0 = Zuletzt kopiert, 1 = Angeheftet */
    var clipTab by mutableIntStateOf(0)
    /** Lang gedrückter Eintrag (zeigt Aktionen) */
    var clipSelected by mutableStateOf<Long?>(null)
    /** Leertaste gehalten: Tastatur ist ein Trackpad für den Cursor. */
    var trackpad by mutableStateOf(false)
    var languages by mutableStateOf(listOf("de", "en"))
    /** Tastenhöhe in dp (aus Bildschirmgröße und eingestellter Stufe). */
    var keyH by mutableFloatStateOf(45f)
    var fontScale by mutableFloatStateOf(1f)
    /** Faktor für die Abstände zwischen den Tasten */
    var gap by mutableFloatStateOf(1f)
    /** Platz unten für die System-Leiste (Pfeil nach unten, Weltkugel) in dp. */
    var navBottom by mutableFloatStateOf(0f)
    /** Wird bei jedem neuen Eingabefeld hochgezählt (setzt die Tasten zurück). */
    var session by mutableIntStateOf(0)

    /** Lang gedrückte Taste mit Sonderzeichen offen – dann kein Wischen. */
    @Volatile
    var altOpen = false
}
