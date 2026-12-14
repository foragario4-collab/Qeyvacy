/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast

/** Zwischenablage, die sich nach 30 Sekunden selbst leert. */
object SecureClipboard {

    private const val LABEL = "Qeyvacy"
    private const val CLEAR_AFTER_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private var clearRunnable: Runnable? = null

    fun copy(context: Context, text: String, what: String, sensitive: Boolean = true) {
        val app = context.applicationContext
        val cm = app.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(LABEL, text)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        clearRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { clearNow(app) }
        clearRunnable = r
        handler.postDelayed(r, CLEAR_AFTER_MS)
        Toast.makeText(app, "$what kopiert – wird in 30 Sek. gelöscht", Toast.LENGTH_SHORT).show()
        Vault.touch()
    }

    /** Leert die Zwischenablage, wenn dort noch etwas von Qeyvacy liegt. */
    fun clearNow(context: Context) {
        val pending = clearRunnable ?: return
        handler.removeCallbacks(pending)
        clearRunnable = null
        val cm = context.applicationContext.getSystemService(ClipboardManager::class.java) ?: return
        try {
            val label = cm.primaryClipDescription?.label?.toString()
            if (label == null || label == LABEL) {
                cm.clearPrimaryClip()
            }
        } catch (_: Exception) {
            try {
                cm.clearPrimaryClip()
            } catch (_: Exception) {
            }
        }
    }
}
