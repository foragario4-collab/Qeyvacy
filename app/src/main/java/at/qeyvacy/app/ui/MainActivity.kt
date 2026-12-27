/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import at.qeyvacy.app.QeyvacyApp
import at.qeyvacy.app.core.Vault
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Keine Screenshots, keine Vorschau im App-Wechsler
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        // Andere Apps dürfen nichts über dieses Fenster legen (Schutz vor gefälschten Texten)
        window.setHideOverlayWindows(true)
        setRecentsScreenshotEnabled(false)
        setContent {
            QeyvacyRoot(this)
        }
    }

    override fun onResume() {
        super.onResume()
        QeyvacyApp.checkAutoLock(this)
        // Automatisch aktualisieren (höchstens alle 6 Std., abschaltbar in den Einstellungen)
        lifecycleScope.launch {
            at.qeyvacy.app.core.Updater.autoUpdateIfDue(this@MainActivity) { msg ->
                android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (Vault.isUnlocked) Vault.touch()
    }
}
