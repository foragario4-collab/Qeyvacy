/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Eine App, die nicht mit dem Passkey verknüpft ist, bekommt nie eine Anmeldung (Audit 27.12.2026, vuln-0001).
 * Die abgelehnte Anfrage wird kurz gemerkt: Nur wer den Eintrag in Qeyvacy selbst öffnet und die App
 * dort bewusst erlaubt, verknüpft sie. Nur im Arbeitsspeicher, höchstens 10 Minuten.
 */
package at.qeyvacy.app.passkey

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class PasskeyAppRequest(val rpId: String, val packageName: String, val fingerprint: String, val label: String) {

    private val time = SystemClock.elapsedRealtime()

    companion object {
        private var last by mutableStateOf<PasskeyAppRequest?>(null)

        fun remember(request: PasskeyAppRequest) {
            last = request
        }

        fun forRp(rpId: String?): PasskeyAppRequest? =
            last?.takeIf { rpId != null && it.rpId == rpId && SystemClock.elapsedRealtime() - it.time < 10 * 60 * 1000L }

        fun clear() {
            last = null
        }

        /** Name der App; ohne Zeilenumbrüche und gekürzt, da ihn die App selbst bestimmt. */
        fun appLabel(context: Context, packageName: String): String = try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
                // Unsichtbare und die Schreibrichtung ändernde Zeichen, Klammern und Anführungszeichen entfernen
                .replace(Regex("[\\p{C}\\p{Z}\\s]+"), " ").replace(Regex("[()„“”\"«»\\[\\]]"), "").trim().take(30).ifEmpty { packageName }
        } catch (_: Exception) {
            packageName
        }
    }
}
