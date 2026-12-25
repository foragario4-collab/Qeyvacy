/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import at.qeyvacy.app.QeyvacyApp
import at.qeyvacy.app.core.EntryItem
import at.qeyvacy.app.core.Matching
import at.qeyvacy.app.core.Origins
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Requester
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.sheet.CredentialSheet

/**
 * Kontoauswahl aus der Tastatur: gleiches Glas-Fenster wie beim Ausfüllen, mit Fingerabdruck.
 * Danach zeigt die Tastatur „Name“ und „Passwort“ zum Einfügen – ohne Zwischenablage.
 */
class KeyboardPickActivity : FragmentActivity() {

    private lateinit var requester: Requester
    private var browser = false

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        QeyvacyApp.checkAutoLock(this)

        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        if (pkg.isNullOrBlank() || pkg == packageName) {
            finish()
            return
        }
        browser = Origins.isBrowser(this, pkg)
        requester = Requester.build(this, pkg, null, null)
        val name = appLabel(pkg)

        setContent {
            CredentialSheet(
                activity = this,
                targetName = name,
                requester = requester,
                subtitleFor = { item -> item.username.ifBlank { "Passwort" } },
                // Im Browser kennt die Tastatur die Website nicht → bewusst selbst wählen
                untrustedHint = if (browser) "Die Tastatur sieht die Website nicht – bitte das richtige Konto bewusst wählen." else null,
                candidates = { if (browser) emptyList() else Matching.candidates(requester) },
                onChosen = { item, linked -> chosen(item, linked) },
                onClose = { finish() },
                express = true,
                onCreate = { title, user, pw, site -> Matching.createFor(requester, title, user, pw, site) },
                askWebsite = browser,
                suggestedUsername = intent.getStringExtra(EXTRA_TYPED).orEmpty()
            )
        }
    }

    private suspend fun chosen(item: EntryItem, manuallyChosen: Boolean) {
        val info = Vault.entryInfo(item.id)
        if (info == null) {
            finish()
            return
        }
        if (manuallyChosen && !browser) {
            try {
                Matching.link(item.id, requester)
            } catch (_: Exception) {
            }
        }
        Prefs.markRecent(this, item.id.toString())
        KeyboardBridge.service?.setCredential(
            PickedCredential(
                packageName = requester.packageName,
                title = item.title,
                username = info.username,
                password = info.password.copyOf(),
                entryId = item.id,
                hasOtp = Vault.otpElement(item.id) != null,
                until = System.currentTimeMillis() + 120_000L
            )
        )
        finish()
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Exception) {
        pkg
    }

    companion object {
        const val EXTRA_PACKAGE = "qeyvacy.kb.package"
        const val EXTRA_TYPED = "qeyvacy.kb.typed"
    }
}
