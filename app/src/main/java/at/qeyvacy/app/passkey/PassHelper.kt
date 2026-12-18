/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Herkunftsprüfung für Passkeys nach dem Vorbild von KeePassDX (PassHelper / PrivilegedAllowLists).
 * Strenger als dort: Browser, die nicht mit geprüfter Signatur auf der Vertrauensliste stehen,
 * werden abgelehnt, und die Website muss zur Relying Party passen.
 */
package at.qeyvacy.app.passkey

import android.content.Context
import at.qeyvacy.app.core.Log
import androidx.credentials.provider.CallingAppInfo
import at.qeyvacy.app.core.Origins
import com.kunzisoft.encrypt.HashManager
import com.kunzisoft.encrypt.Signature.getApplicationFingerprints
import com.kunzisoft.keepass.model.AndroidOrigin
import com.kunzisoft.keepass.model.AppOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PassHelper {

    private const val TAG = "QeyvacyPasskey"

    /** Zufällige Credential-ID (siehe https://w3c.github.io/webauthn/#credential-id). */
    fun generateCredentialId(): ByteArray = HashManager.generateRandom(16)

    /** Web-Origin aus den Vertrauenslisten (nur für bekannte Browser mit passender Signatur). */
    private fun privilegedOrigin(callingAppInfo: CallingAppInfo, context: Context): String? {
        for (name in Origins.privilegedListNames) {
            val json = Origins.privilegedListJson(context, name) ?: continue
            try {
                val origin = callingAppInfo.getOrigin(json)
                if (!origin.isNullOrBlank()) return origin.removeSuffix("/")
            } catch (e: Exception) {
                Log.w(TAG, "Origin check failed in $name", e)
            }
        }
        return null
    }

    /**
     * Ermittelt die Herkunft einer Passkey-Anfrage.
     * - Bekannter Browser: Web-Origin, vom System bestätigt
     * - App: Android-Origin mit Signatur-Fingerabdruck (wird gegen den Eintrag geprüft)
     */
    suspend fun getOrigin(
        providedClientDataHash: ByteArray?,
        callingAppInfo: CallingAppInfo?,
        context: Context,
        onOriginRetrieved: suspend (appOrigin: AppOrigin, clientDataHash: ByteArray) -> Unit,
        onOriginNotRetrieved: suspend (appOrigin: AppOrigin, androidOriginString: String) -> Unit
    ) {
        if (callingAppInfo == null) {
            throw SecurityException("Anfragende App unbekannt")
        }
        val (callOrigin, isBrowser) = withContext(Dispatchers.IO) {
            privilegedOrigin(callingAppInfo, context) to Origins.isBrowser(context, callingAppInfo.packageName)
        }

        if (isBrowser && callOrigin.isNullOrEmpty()) {
            throw SecurityException("Dieser Browser steht nicht auf der Liste vertrauenswürdiger Browser.")
        }

        val androidOrigin = AndroidOrigin(
            packageName = callingAppInfo.packageName,
            fingerprint = callingAppInfo.signingInfo.getApplicationFingerprints()
        )

        if (!callOrigin.isNullOrEmpty() && providedClientDataHash != null) {
            onOriginRetrieved(
                AppOrigin.fromOrigin(callOrigin, androidOrigin, verified = true),
                providedClientDataHash
            )
        } else {
            if (androidOrigin.fingerprint.isNullOrEmpty()) {
                throw SecurityException("Signatur der App kann nicht geprüft werden.")
            }
            onOriginNotRetrieved(
                AppOrigin(verified = false).apply { addAndroidOrigin(androidOrigin) },
                androidOrigin.toOriginValue()
            )
        }
    }

    /**
     * Prüft nach WebAuthn-Regeln, ob die Relying-Party-ID zur Website passt
     * (gleicher Host oder Unterdomain davon).
     */
    fun checkRelyingParty(appOrigin: AppOrigin, rpId: String) {
        if (!appOrigin.verified) return
        val web = appOrigin.webOrigins.firstOrNull() ?: return
        val host = Origins.hostOf(web.origin) ?: throw SecurityException("Ungültige Website")
        val rp = rpId.lowercase().trimEnd('.')
        if (host != rp && !host.endsWith(".$rp")) {
            throw SecurityException("Die Website $host passt nicht zum Passkey für $rp.")
        }
    }
}
