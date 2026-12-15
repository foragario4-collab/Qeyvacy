/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import android.content.Context
import at.qeyvacy.app.core.Prefs

/** Größe und Abstände der Tastatur – gleich für die echte Tastatur und die Vorschau in den Einstellungen. */
object KbSizing {
    val SIZE_STEPS = floatArrayOf(0.84f, 0.92f, 1.0f, 1.08f, 1.16f)
    val SIZE_NAMES = listOf("Sehr klein", "Klein", "Normal", "Groß", "Sehr groß")
    val GAP_STEPS = floatArrayOf(0.5f, 0.75f, 1.0f, 1.3f, 1.6f)
    val GAP_NAMES = listOf("Sehr eng", "Eng", "Normal", "Weit", "Sehr weit")

    /** Tastenhöhe in dp: passend zur Bildschirmhöhe, mal der eingestellten Stufe. */
    fun keyHeight(context: Context, step: Int = Prefs.kbSize(context)): Float {
        val dm = context.resources.displayMetrics
        val hDp = dm.heightPixels / dm.density
        val wDp = dm.widthPixels / dm.density
        val base = if (wDp > hDp) (hDp * 0.085f).coerceIn(32f, 42f) else (hDp * 0.057f).coerceIn(38f, 52f)
        return base * SIZE_STEPS[step.coerceIn(0, SIZE_STEPS.lastIndex)]
    }

    fun gap(context: Context, step: Int = Prefs.kbGap(context)): Float = GAP_STEPS[step.coerceIn(0, GAP_STEPS.lastIndex)]
}
