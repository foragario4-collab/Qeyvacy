/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Passkey-Anbieter nach dem Vorbild von KeePassDX (PasskeyProviderService).
 */
package at.qeyvacy.app.passkey

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import at.qeyvacy.app.R
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.passkey.data.PublicKeyCredentialRequestOptions
import com.kunzisoft.encrypt.Base64Helper
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

class QeyvacyCredentialService : CredentialProviderService() {

    private val icon: Icon by lazy { Icon.createWithResource(this, R.mipmap.ic_launcher) }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>
    ) {
        try {
            if (!Prefs.passkeysEnabled(this)) {
                callback.onResult(BeginGetCredentialResponse(emptyList()))
                return
            }
            val entries = mutableListOf<CredentialEntry>()
            for (option in request.beginGetCredentialOptions) {
                if (option !is BeginGetPublicKeyCredentialOption) continue
                val options = PublicKeyCredentialRequestOptions(option.requestJson)
                val rpId = options.rpId
                val allowed = options.allowCredentials.map { Base64Helper.b64Encode(it.id) }

                if (Vault.isUnlocked) {
                    Vault.entries.value
                        .filter { it.hasPasskey && it.passkeyRp == rpId }
                        .filter { item ->
                            allowed.isEmpty() || Vault.entryInfo(item.id)?.passkey?.credentialId in allowed
                        }
                        .forEach { item ->
                            entries.add(
                                PublicKeyCredentialEntry(
                                    context = this,
                                    username = item.username.ifBlank { item.title },
                                    pendingIntent = pendingIntent(PasskeyActivity.MODE_GET, item.id.toString()),
                                    beginGetPublicKeyCredentialOption = option,
                                    displayName = item.title,
                                    icon = icon,
                                    isAutoSelectAllowed = false
                                )
                            )
                        }
                } else {
                    // Gesperrt: ein Eintrag, der erst per Fingerabdruck entsperrt
                    entries.add(
                        PublicKeyCredentialEntry(
                            context = this,
                            username = "Qeyvacy",
                            pendingIntent = pendingIntent(PasskeyActivity.MODE_GET, null),
                            beginGetPublicKeyCredentialOption = option,
                            displayName = "Tresor gesperrt – mit Fingerabdruck öffnen",
                            lastUsedTime = Instant.now(),
                            icon = icon,
                            isAutoSelectAllowed = false
                        )
                    )
                }
            }
            callback.onResult(BeginGetCredentialResponse(entries))
        } catch (e: Exception) {
            callback.onError(GetCredentialUnknownException(e.message))
        }
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>
    ) {
        try {
            if (!Prefs.passkeysEnabled(this) || request !is BeginCreatePublicKeyCredentialRequest) {
                callback.onResult(BeginCreateCredentialResponse(emptyList()))
                return
            }
            val entry = CreateEntry(
                accountName = Vault.fileName().removeSuffix(".kdbx"),
                pendingIntent = pendingIntent(PasskeyActivity.MODE_CREATE, null),
                description = "Passkey in Qeyvacy speichern",
                icon = icon
            )
            callback.onResult(BeginCreateCredentialResponse(listOf(entry)))
        } catch (e: Exception) {
            callback.onError(CreateCredentialUnknownException(e.message))
        }
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>
    ) {
        callback.onResult(null)
    }

    private fun pendingIntent(mode: String, entryId: String?): PendingIntent {
        val intent = Intent(this, PasskeyActivity::class.java).apply {
            putExtra(PasskeyActivity.EXTRA_MODE, mode)
            entryId?.let { putExtra(PasskeyActivity.EXTRA_ENTRY_ID, it) }
        }
        return PendingIntent.getActivity(
            this,
            requestCodes.incrementAndGet(),
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    companion object {
        private val requestCodes = AtomicInteger((System.currentTimeMillis() % 100000).toInt())
    }
}
