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
import at.qeyvacy.app.autofill.PageMemory
import at.qeyvacy.app.core.BrowserAutofill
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
        // Im Browser: die Website, die der Browser dem Autofill gerade gemeldet hat
        val page = if (browser) PageMemory.pageFor(pkg) else null
        requester = Requester.build(this, pkg, page?.domain, page?.scheme)
        val site = requester.webDomain
        val label = appLabel(pkg)
        val name = site ?: label
        val autofillOff = browser && site == null && BrowserAutofill.isOn(this, pkg) == false

        setContent {
            CredentialSheet(
                activity = this,
                targetName = name,
                requester = requester,
                subtitleFor = { item -> item.username.ifBlank { "Passwort" } },
                // Im Browser kennt die Tastatur die Website nicht → bewusst selbst wählen
                untrustedHint = when {
                    !browser || site != null -> null
                    autofillOff -> "$label gibt die Website noch nicht an Qeyvacy weiter. Wähle dort „Autofill mit einem anderen Dienst“."
                    else -> "Die Tastatur sieht die Website nicht – bitte das richtige Konto bewusst wählen."
                },
                hintAction = if (autofillOff) "In $label einschalten" else null,
                onHintAction = {
                    BrowserAutofill.openSettings(this, pkg)
                    finish()
                },
                candidates = { if (browser && site == null) emptyList() else Matching.candidates(requester) },
                onChosen = { item, linked -> chosen(item, linked) },
                onClose = { finish() },
                express = true,
                onCreate = { n -> Matching.createFor(requester, n, linkApp = !browser) },
                askWebsite = browser,
                newAccountTitle = if (browser) site?.let { PageMemory.siteTitle(it) }.orEmpty() else null,
                suggestedWebsite = site.orEmpty(),
                suggestion = { PageMemory.suggestion(pkg) },
                site = site,
                // Im Browser direkt ausfüllen nur, wenn die Website für dieses Feld bestätigt ist – sonst antippen lassen
                alwaysPick = browser && !(requester.verifiedDomain != null && intent.getBooleanExtra(EXTRA_CONFIRMED, false)),
                // Unbekannte Website ohne ähnliches Konto → gleich das ausgefüllte Formular
                startWithNew = {
                    site != null && Vault.entries.value.none { it.title.contains(PageMemory.siteTitle(site), ignoreCase = true) }
                }
            )
        }
    }

    private suspend fun chosen(item: EntryItem, manuallyChosen: Boolean) {
        val info = Vault.entryInfo(item.id)
        if (info == null) {
            finish()
            return
        }
        if (manuallyChosen && (!browser || requester.verifiedDomain != null)) {
            try {
                Matching.link(item.id, requester)
            } catch (_: Exception) {
            }
        }
        PageMemory.clearTyped()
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
        const val EXTRA_CONFIRMED = "qeyvacy.kb.confirmed"
    }
}
