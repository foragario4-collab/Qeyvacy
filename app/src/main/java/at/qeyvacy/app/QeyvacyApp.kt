/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault

class QeyvacyApp : Application() {

    private val handler = Handler(Looper.getMainLooper())

    /** Prüft regelmäßig, ob die Zeit für die automatische Sperre abgelaufen ist. */
    private val autoLockCheck = object : Runnable {
        override fun run() {
            checkAutoLock(this@QeyvacyApp)
            handler.postDelayed(this, 10_000L)
        }
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF && Prefs.lockOnScreenOff(context)) {
                Vault.lock()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Vault.init(this)
        Vault.onLock = { at.qeyvacy.app.ui.screens.PendingBio.clear() }
        ContextCompat.registerReceiver(
            this,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        handler.post(autoLockCheck)
    }

    companion object {
        fun checkAutoLock(context: Context) {
            if (!Vault.isUnlocked) return
            val limit = Prefs.autoLockMinutes(context) * 60_000L
            if (android.os.SystemClock.elapsedRealtime() - Vault.lastActivity >= limit) {
                Vault.lock()
            }
        }
    }
}
