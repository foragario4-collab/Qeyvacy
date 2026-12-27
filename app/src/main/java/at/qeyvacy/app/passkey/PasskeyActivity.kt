/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Passkey anlegen und verwenden – nach dem Vorbild von KeePassDX (PasskeyLauncherViewModel),
 * mit dem Glas-Blatt aus dem Entwurf und Bestätigung per Fingerabdruck.
 */
package at.qeyvacy.app.passkey

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.credentials.GetCredentialResponse
import androidx.credentials.provider.PendingIntentHandler
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import at.qeyvacy.app.QeyvacyApp
import at.qeyvacy.app.core.EntryItem
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.passkey.data.PublicKeyCredentialCreationParameters
import at.qeyvacy.app.passkey.data.PublicKeyCredentialUsageParameters
import at.qeyvacy.app.ui.sheet.CredentialSheet
import at.qeyvacy.app.ui.sheet.SheetHost
import com.kunzisoft.encrypt.Base64Helper
import com.kunzisoft.keepass.model.AndroidOrigin
import com.kunzisoft.keepass.model.AppOrigin
import com.kunzisoft.keepass.model.EntryInfo
import com.kunzisoft.keepass.model.Passkey
import kotlinx.coroutines.launch
import java.util.UUID

class PasskeyActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        // Andere Apps dürfen nichts über dieses Fenster legen (Schutz vor gefälschten Texten)
        window.setHideOverlayWindows(true)
        SheetHost.applyWindowBlur(this)
        QeyvacyApp.checkAutoLock(this)

        when (intent.getStringExtra(EXTRA_MODE)) {
            MODE_GET -> startGet()
            MODE_CREATE -> startCreate()
            else -> cancel(null)
        }
    }

    // ------------------------------------------------------------------
    // Passkey verwenden
    // ------------------------------------------------------------------

    private fun startGet() {
        val preselected = intent.getStringExtra(EXTRA_ENTRY_ID)
        lifecycleScope.launch {
            var usage: PublicKeyCredentialUsageParameters? = null
            try {
                PasskeyHelper.retrievePasskeyUsageRequestParameters(intent, this@PasskeyActivity) { usage = it }
            } catch (e: Exception) {
                cancel(e.message)
                return@launch
            }
            val params = usage ?: run { cancel(null); return@launch }
            val rpId = params.publicKeyCredentialRequestOptions.rpId
            try {
                PassHelper.checkRelyingParty(params.appOrigin, rpId)
            } catch (e: Exception) {
                cancel(e.message)
                return@launch
            }
            val allowed = params.publicKeyCredentialRequestOptions.allowCredentials.map { Base64Helper.b64Encode(it.id) }
            val caller = params.appOrigin.androidOrigins.firstOrNull()
            val callerLabel = caller?.let { PasskeyAppRequest.appLabel(this@PasskeyActivity, it.packageName) }

            fun forRp(): List<EntryItem> = Vault.entries.value.filter { item ->
                item.hasPasskey && item.passkeyRp == rpId &&
                        (allowed.isEmpty() || Vault.entryInfo(item.id)?.passkey?.credentialId in allowed)
            }

            // Nichts Erlaubtes gefunden: ablehnen. Verknüpfen geht nur bewusst im Eintrag, nicht aus der Anfrage heraus.
            fun refuse() {
                val fp = caller?.fingerprint
                if (caller != null && callerLabel != null && !fp.isNullOrBlank() && !params.appOrigin.verified && forRp().isNotEmpty()) {
                    PasskeyAppRequest.remember(PasskeyAppRequest(rpId, caller.packageName, fp, callerLabel))
                    cancel("„$callerLabel“ ist nicht verknüpft. Zum Erlauben den Eintrag in Qeyvacy öffnen.")
                } else cancel("Kein Passkey für $rpId gespeichert.")
            }
            if (Vault.isUnlocked && forRp().none { isLinked(it, params.appOrigin) }) {
                refuse()
                return@launch
            }

            setContent {
                CredentialSheet(
                    activity = this@PasskeyActivity,
                    targetName = rpId,
                    requester = null,
                    title = "Mit Passkey bei $rpId anmelden?",
                    subtitleFor = { "Passkey" },
                    untrustedHint = if (params.appOrigin.verified) null
                        else "Anfrage von der App „$callerLabel“ (${caller?.packageName})",
                    onNone = { refuse() },
                    candidates = {
                        forRp().filter { isLinked(it, params.appOrigin) }
                            .sortedBy { if (it.id.toString() == preselected) 0 else 1 }
                    },
                    allowOtherAccounts = false,
                    onChosen = { item, _ -> finishGet(params, item) },
                    onClose = { cancel(null) }
                )
            }
        }
    }

    /** Vom System bestätigte Website, oder eine App, deren Signatur fest mit dem Eintrag verknüpft ist. */
    private fun isLinked(item: EntryItem, origin: AppOrigin): Boolean {
        if (origin.verified) return true
        val c = origin.androidOrigins.firstOrNull() ?: return false
        return item.appIds.any { (pkg, fp) ->
            pkg == c.packageName && !fp.isNullOrBlank() && AndroidOrigin(pkg, fp).hasMatchingFingerprintWith(c)
        }
    }

    /** Passkey einer Website nur zu Einträgen derselben Website (oder ganz ohne Website) hinzufügen. */
    private fun sameSite(item: EntryItem, rpId: String): Boolean =
        item.webHosts.isEmpty() || item.webHosts.any { h ->
            val host = h.lowercase().removePrefix("www.")
            host == rpId || host.endsWith(".$rpId") || rpId.endsWith(".$host")
        }

    private suspend fun finishGet(params: PublicKeyCredentialUsageParameters, item: EntryItem) {
        try {
            // Direkt vor dem Signieren nochmal prüfen, mit frischem Stand aus dem Tresor
            val current = Vault.entries.value.find { it.id == item.id } ?: throw IllegalStateException("Eintrag nicht gefunden")
            if (!isLinked(current, params.appOrigin)) throw SecurityException("Die App ist nicht mit diesem Passkey verknüpft")
            val info = Vault.entryInfo(item.id) ?: throw IllegalStateException("Eintrag nicht gefunden")
            val passkey = info.passkey ?: throw IllegalStateException("Kein Passkey im Eintrag")
            if (passkey.relyingParty != params.publicKeyCredentialRequestOptions.rpId) {
                throw SecurityException("Passkey gehört zu einer anderen Website")
            }
            val clientData = if (params.appOrigin.verified) {
                params.clientDataResponse
            } else {
                PasskeyHelper.getVerifiedGETClientDataResponse(
                    params, info.appOrigin ?: throw SecurityException("Die App ist nicht mit diesem Passkey verknüpft")
                )
            }
            val credential = PasskeyHelper.buildPasskeyPublicKeyCredential(
                requestOptions = params.publicKeyCredentialRequestOptions,
                clientDataResponse = clientData,
                passkey = passkey,
                userVerified = true,
                defaultBackupEligibility = true,
                defaultBackupState = false
            )
            Prefs.markRecent(this, item.id.toString())
            val result = Intent()
            PendingIntentHandler.setGetCredentialResponse(result, GetCredentialResponse(credential))
            setResult(RESULT_OK, result)
            finish()
        } catch (e: Exception) {
            cancel(e.message)
        }
    }

    // ------------------------------------------------------------------
    // Passkey anlegen
    // ------------------------------------------------------------------

    private fun startCreate() {
        lifecycleScope.launch {
            var created: Triple<Passkey, AppOrigin?, PublicKeyCredentialCreationParameters>? = null
            try {
                PasskeyHelper.retrievePasskeyCreationRequestParameters(
                    intent = intent,
                    context = this@PasskeyActivity,
                    defaultBackupEligibility = true,
                    defaultBackupState = false
                ) { passkey, appOrigin, params -> created = Triple(passkey, appOrigin, params) }
            } catch (e: Exception) {
                cancel(e.message)
                return@launch
            }
            val (passkey, appOrigin, params) = created ?: run { cancel(null); return@launch }
            try {
                appOrigin?.let { PassHelper.checkRelyingParty(it, passkey.relyingParty) }
            } catch (e: Exception) {
                cancel(e.message)
                return@launch
            }
            val rp = passkey.relyingParty
            val newId = UUID(0L, 0L)
            val newItem = EntryItem(
                id = newId,
                title = rp,
                username = passkey.username,
                url = "https://$rp",
                host = rp,
                color = null,
                hasPasskey = true,
                passkeyRp = rp,
                hasOtp = false,
                strengthScore = 4,
                reused = false,
                hasPassword = false,
                webHosts = listOf(rp),
                appIds = emptyList(),
                lastModified = 0L
            )

            setContent {
                CredentialSheet(
                    activity = this@PasskeyActivity,
                    targetName = rp,
                    requester = null,
                    title = "Passkey für $rp speichern?",
                    untrustedHint = appOrigin?.takeIf { !it.verified }?.androidOrigins?.firstOrNull()?.packageName?.let { pkg ->
                        "Anfrage von der App „${PasskeyAppRequest.appLabel(this@PasskeyActivity, pkg)}“ ($pkg), nicht von der Website"
                    },
                    subtitleFor = { if (it.id == newId) "Neuer Eintrag mit Passkey" else "Zu diesem Eintrag hinzufügen" },
                    candidates = { listOf(newItem) },
                    allowOtherAccounts = true,
                    // Fremde App: nur zu Einträgen, die schon mit ihr verknüpft sind – sonst bekäme sie auch deren Passwort
                    otherFilter = { !it.hasPasskey && (appOrigin == null || (if (appOrigin.verified) sameSite(it, rp) else isLinked(it, appOrigin))) },
                    onChosen = { item, _ -> finishCreate(item, newId, passkey, appOrigin, params) },
                    onClose = { cancel(null) }
                )
            }
        }
    }

    private suspend fun finishCreate(
        item: EntryItem,
        newId: UUID,
        passkey: Passkey,
        appOrigin: AppOrigin?,
        params: PublicKeyCredentialCreationParameters
    ) {
        try {
            val isNew = item.id == newId
            val info = if (isNew) {
                EntryInfo().apply {
                    title = passkey.relyingParty
                    username = passkey.username
                    url = "https://${passkey.relyingParty}"
                }
            } else {
                Vault.entryInfo(item.id, raw = true) ?: throw IllegalStateException("Eintrag nicht gefunden")
            }
            info.passkey = passkey
            if (appOrigin != null) info.appOrigin = appOrigin
            val savedId = Vault.saveEntry(info, isNew)
            Prefs.markRecent(this, savedId.toString())

            val response = PasskeyHelper.buildCreatePublicKeyCredentialResponse(
                publicKeyCredentialCreationParameters = params,
                userVerified = true,
                backupEligibility = passkey.backupEligibility ?: true,
                backupState = passkey.backupState ?: false
            )
            val result = Intent()
            PendingIntentHandler.setCreateCredentialResponse(result, response)
            setResult(RESULT_OK, result)
            Toast.makeText(this, "Passkey gespeichert", Toast.LENGTH_SHORT).show()
            finish()
        } catch (e: Exception) {
            cancel(e.message)
        }
    }

    private fun cancel(message: String?) {
        if (!message.isNullOrBlank()) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        setResult(RESULT_CANCELED)
        finish()
    }

    companion object {
        const val EXTRA_MODE = "qeyvacy.passkey.mode"
        const val EXTRA_ENTRY_ID = "qeyvacy.passkey.entry"
        const val MODE_GET = "get"
        const val MODE_CREATE = "create"
    }
}
