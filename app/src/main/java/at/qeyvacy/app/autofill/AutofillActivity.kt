/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Ausfüllen mit Fingerabdruck" aus dem Entwurf: ein Glas-Blatt über der App.
 */
package at.qeyvacy.app.autofill

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.Presentations
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import at.qeyvacy.app.QeyvacyApp
import at.qeyvacy.app.R
import at.qeyvacy.app.core.EntryItem
import at.qeyvacy.app.core.Matching
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Requester
import at.qeyvacy.app.core.SecureClipboard
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.sheet.CredentialSheet

class AutofillActivity : FragmentActivity() {

    private var usernameId: AutofillId? = null
    private var passwordId: AutofillId? = null
    private lateinit var requester: Requester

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
        usernameId = intent.getParcelableExtra(EXTRA_USERNAME_ID, AutofillId::class.java)
        passwordId = intent.getParcelableExtra(EXTRA_PASSWORD_ID, AutofillId::class.java)
        if (pkg == null || (usernameId == null && passwordId == null)) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        requester = Requester.build(
            this,
            pkg,
            intent.getStringExtra(EXTRA_WEB_DOMAIN),
            intent.getStringExtra(EXTRA_WEB_SCHEME)
        )
        val targetName = requester.webDomain ?: appLabel(pkg)

        setContent {
            // Nach dem Entsperren neu bewerten, ob die App schon verknüpft ist
            val vaultState by Vault.state.collectAsStateWithLifecycle()
            val unlocked = vaultState == at.qeyvacy.app.core.VaultState.Unlocked
            CredentialSheet(
                activity = this,
                targetName = targetName,
                requester = requester,
                subtitleFor = { item -> if (item.hasPasskey) "Passwort · Passkey" else "Passwort" },
                untrustedHint = if (requester.isWeb || unlocked) requester.warning(this, Matching.candidates(requester).isNotEmpty()) else null,
                candidates = { Matching.candidates(requester) },
                onChosen = { item, linked -> fill(item, linked) },
                onCreate = { n -> Matching.createFor(requester, n) },
                askWebsite = requester.verifiedDomain == null && requester.isWeb,
                newAccountTitle = requester.webDomain?.let { PageMemory.siteTitle(it) },
                suggestedWebsite = requester.webDomain.orEmpty(),
                suggestion = { PageMemory.suggestion(requester.packageName) },
                onClose = {
                    setResult(RESULT_CANCELED)
                    finish()
                },
                express = true
            )
        }
    }

    private suspend fun fill(item: EntryItem, manuallyChosen: Boolean) {
        val info = Vault.entryInfo(item.id)
        if (info == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        if (manuallyChosen) {
            try {
                Matching.link(item.id, requester)
            } catch (_: Exception) {
            }
        }
        Prefs.markRecent(this, item.id.toString())

        val views = RemoteViews(packageName, R.layout.autofill_item).apply {
            setTextViewText(R.id.autofill_text, item.title)
        }
        val builder = Dataset.Builder(
            Presentations.Builder().setMenuPresentation(views).setDialogPresentation(views).build()
        )
        usernameId?.let { builder.setField(it, Field.Builder().setValue(AutofillValue.forText(info.username)).build()) }
        passwordId?.let { builder.setField(it, Field.Builder().setValue(AutofillValue.forText(String(info.password))).build()) }

        // 2FA-Code direkt in die Zwischenablage (löscht sich nach 30 Sek.)
        if (Prefs.copyOtpAfterFill(this)) {
            Vault.otpElement(item.id)?.let { otp ->
                SecureClipboard.copy(this, String(otp.token), "2FA-Code")
            }
        }

        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, builder.build()))
        finish()
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Exception) {
        pkg
    }

    companion object {
        const val EXTRA_PACKAGE = "qeyvacy.package"
        const val EXTRA_WEB_DOMAIN = "qeyvacy.web_domain"
        const val EXTRA_WEB_SCHEME = "qeyvacy.web_scheme"
        const val EXTRA_USERNAME_ID = "qeyvacy.username_id"
        const val EXTRA_PASSWORD_ID = "qeyvacy.password_id"
    }
}
