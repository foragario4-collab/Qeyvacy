/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit

/**
 * Versuchsbremse für das Master-Passwort (Audit M2): ab 5 Fehlversuchen steigende Wartezeit
 * (5 s, 15 s, 60 s, danach 300 s). Gemessen mit der Laufzeituhr seit dem Start – Zurückstellen der
 * Uhrzeit hilft nicht. Nach einem Neustart zählt die Wartezeit ab dem Neustart neu.
 */
object UnlockGuard {
    private const val PREFS = "qeyvacy_guard"
    private const val KEY_FAILS = "fails"
    private const val KEY_LAST = "last_elapsed"
    private const val KEY_BOOT = "boot"

    private fun sp(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun bootCount(c: Context): Int = try {
        Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1)
    } catch (_: Exception) {
        -1
    }

    private fun waitFor(fails: Int): Long = when {
        fails < 5 -> 0L
        fails == 5 -> 5_000L
        fails == 6 -> 15_000L
        fails == 7 -> 60_000L
        else -> 300_000L
    }

    /** Noch zu wartende Millisekunden (0 = jetzt erlaubt). */
    fun remainingMs(c: Context): Long {
        val p = sp(c)
        val fails = p.getInt(KEY_FAILS, 0)
        val wait = waitFor(fails)
        if (wait == 0L) return 0L
        val now = SystemClock.elapsedRealtime()
        // Nach einem Neustart ist die alte Laufzeit ungültig → ab Neustart warten
        val last = if (p.getInt(KEY_BOOT, -2) == bootCount(c)) p.getLong(KEY_LAST, 0L) else 0L
        val since = if (now >= last) now - last else 0L
        return (wait - since).coerceAtLeast(0L)
    }

    fun recordFailure(c: Context) {
        val p = sp(c)
        p.edit {
            putInt(KEY_FAILS, p.getInt(KEY_FAILS, 0) + 1)
            putLong(KEY_LAST, SystemClock.elapsedRealtime())
            putInt(KEY_BOOT, bootCount(c))
        }
    }

    fun reset(c: Context) = sp(c).edit { clear() }

    /** Fehlermeldung, falls gerade gewartet werden muss, sonst null. */
    fun blockedMessage(c: Context): String? {
        val ms = remainingMs(c)
        if (ms <= 0L) return null
        val s = (ms + 999) / 1000
        return if (s >= 60) "Zu viele Fehlversuche. Bitte noch ${(s + 59) / 60} Min. warten."
        else "Zu viele Fehlversuche. Bitte noch $s Sek. warten."
    }
}
