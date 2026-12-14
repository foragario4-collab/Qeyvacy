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
import at.qeyvacy.app.passkey.data.ClientDataBuildResponse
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

            fun forRp(): List<EntryItem> = Vault.entries.value.filter { item ->
                item.hasPasskey && item.passkeyRp == rpId &&
                        (allowed.isEmpty() || Vault.entryInfo(item.id)?.passkey?.credentialId in allowed)
            }

            fun linked(item: EntryItem): Boolean {
                if (params.appOrigin.verified) return true
                val c = caller ?: return false
                return item.appIds.any { (pkg, fp) ->
                    pkg == c.packageName && !fp.isNullOrBlank() && AndroidOrigin(pkg, fp).hasMatchingFingerprintWith(c)
                }
            }

            setContent {
                CredentialSheet(
                    activity = this@PasskeyActivity,
                    targetName = rpId,
                    requester = null,
                    title = "Mit Passkey bei $rpId anmelden?",
                    subtitleFor = { "Passkey" },
                    untrustedHint = null,
                    candidates = {
                        forRp().filter { linked(it) }
                            .sortedBy { if (it.id.toString() == preselected) 0 else 1 }
                    },
                    allowOtherAccounts = !params.appOrigin.verified,
                    otherFilter = { item -> item.hasPasskey && item.passkeyRp == rpId },
                    onChosen = { item, manual -> finishGet(params, item, manual) },
                    onClose = { cancel(null) }
                )
            }
        }
    }

    private suspend fun finishGet(params: PublicKeyCredentialUsageParameters, item: EntryItem, manual: Boolean) {
        try {
            val info = Vault.entryInfo(item.id) ?: throw IllegalStateException("Eintrag nicht gefunden")
            val passkey = info.passkey ?: throw IllegalStateException("Kein Passkey im Eintrag")
            if (passkey.relyingParty != params.publicKeyCredentialRequestOptions.rpId) {
                throw SecurityException("Passkey gehört zu einer anderen Website")
            }
            val clientData = if (params.appOrigin.verified) {
                params.clientDataResponse
            } else if (manual) {
                // Von Hand bestätigt: App-Signatur fest mit dem Eintrag verknüpfen
                Vault.entryInfo(item.id, raw = true)?.let { raw ->
                    raw.appOrigin = params.appOrigin
                    Vault.saveEntry(raw, isNew = false)
                }
                val origin = params.appOrigin.androidOrigins.first().toOriginValue()
                ClientDataBuildResponse(
                    type = ClientDataBuildResponse.Type.GET,
                    challenge = params.publicKeyCredentialRequestOptions.challenge,
                    origin = origin
                )
            } else {
                PasskeyHelper.getVerifiedGETClientDataResponse(params, info.appOrigin ?: AppOrigin(verified = true))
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
                    subtitleFor = { if (it.id == newId) "Neuer Eintrag mit Passkey" else "Zu diesem Eintrag hinzufügen" },
                    candidates = { listOf(newItem) },
                    allowOtherAccounts = true,
                    otherFilter = { !it.hasPasskey },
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
