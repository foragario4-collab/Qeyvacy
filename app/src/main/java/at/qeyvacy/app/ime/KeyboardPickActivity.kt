/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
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
        // Andere Apps dürfen nichts über dieses Fenster legen (Schutz vor gefälschten Texten)
        window.setHideOverlayWindows(true)
        QeyvacyApp.checkAutoLock(this)

        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        if (pkg.isNullOrBlank() || pkg == packageName) {
            finish()
            return
        }
        browser = Origins.isBrowser(this, pkg)
        // Im Browser: die Website, die der Browser dem Autofill gerade gemeldet hat
        // (oder die Webseite, die eine App in sich anzeigt – die ist dann nie bestätigt)
        val page = PageMemory.pageFor(pkg)
        requester = Requester.build(this, pkg, page?.domain, page?.scheme)
        val site = requester.webDomain
        val label = appLabel(pkg)
        val name = site ?: label
        val autofillOff = browser && site == null && BrowserAutofill.isOn(this, pkg) == false

        setContent {
            // Nach dem Entsperren neu bewerten, ob die App schon verknüpft ist
            val vaultState by Vault.state.collectAsStateWithLifecycle()
            val unlocked = vaultState == at.qeyvacy.app.core.VaultState.Unlocked
            CredentialSheet(
                activity = this,
                targetName = name,
                requester = requester,
                subtitleFor = { item -> item.username.ifBlank { "Passwort" } },
                // Im Browser kennt die Tastatur die Website nicht → bewusst selbst wählen
                untrustedHint = when {
                    site != null -> requester.warning(this, true)
                    !browser -> if (unlocked) requester.warning(this, Matching.candidates(requester).isNotEmpty()) else null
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
                onCreate = { n -> Matching.createFor(requester, n, linkApp = !browser && site == null) },
                askWebsite = browser || site != null,
                newAccountTitle = if (browser || site != null) site?.let { PageMemory.siteTitle(it) }.orEmpty() else null,
                suggestedWebsite = site.orEmpty(),
                suggestion = { PageMemory.suggestion(pkg) },
                site = site,
                // Im Browser direkt ausfüllen nur, wenn die Website für dieses Feld bestätigt ist – sonst antippen lassen
                alwaysPick = (browser || site != null) && !(requester.verifiedDomain != null && intent.getBooleanExtra(EXTRA_CONFIRMED, false)),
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
        if (manuallyChosen && ((!browser && !requester.isWeb) || requester.verifiedDomain != null)) {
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
                domain = requester.webDomain,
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
