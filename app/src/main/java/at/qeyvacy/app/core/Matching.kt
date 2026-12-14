/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import android.content.Context
import com.kunzisoft.keepass.model.AndroidOrigin
import com.kunzisoft.keepass.model.AppOriginEntryField.setApplicationId
import com.kunzisoft.keepass.model.AppOriginEntryField.setWebDomain
import java.util.UUID

/** Wer fragt nach Zugangsdaten? */
data class Requester(
    val packageName: String,
    val webDomain: String?,
    val webScheme: String?,
    /** Browser mit geprüfter Signatur auf der Vertrauensliste. */
    val trustedBrowser: Boolean,
    /** SHA-256-Signatur der anfragenden App. */
    val fingerprint: String?
) {
    /** Website nur verwenden, wenn der Browser vertrauenswürdig ist. */
    val verifiedDomain: String? get() = if (trustedBrowser) webDomain else null

    val isWeb: Boolean get() = !webDomain.isNullOrBlank()

    companion object {
        fun build(context: Context, packageName: String, webDomain: String?, webScheme: String?): Requester {
            val domain = Origins.hostOf(webDomain)
            return Requester(
                packageName = packageName,
                webDomain = domain,
                webScheme = webScheme,
                trustedBrowser = domain != null && Origins.isTrustedBrowser(context, packageName),
                fingerprint = Origins.appFingerprint(context, packageName)
            )
        }
    }
}

object Matching {

    /** Einträge, die exakt zur anfragenden Website bzw. App passen. */
    fun candidates(requester: Requester): List<EntryItem> {
        val entries = Vault.entries.value
        if (requester.isWeb) {
            val domain = requester.verifiedDomain ?: return emptyList()
            return entries.filter { item -> item.webHosts.any { Origins.sameHost(it, domain) } }
        }
        val callerFp = requester.fingerprint ?: return emptyList()
        val caller = AndroidOrigin(requester.packageName, callerFp)
        return entries.filter { item ->
            item.appIds.any { (pkg, fp) ->
                pkg == requester.packageName && !fp.isNullOrBlank() &&
                        AndroidOrigin(pkg, fp).hasMatchingFingerprintWith(caller)
            }
        }
    }

    /** Verknüpft einen von Hand gewählten Eintrag mit der App (inkl. Signatur) oder Website. */
    suspend fun link(id: UUID, requester: Requester) {
        val info = Vault.entryInfo(id, raw = true) ?: return
        if (requester.isWeb) {
            val domain = requester.verifiedDomain ?: return
            if (info.url.isBlank()) {
                info.url = "https://$domain"
            } else {
                info.setWebDomain(domain, requester.webScheme ?: "https", true)
            }
        } else {
            val fp = requester.fingerprint ?: return
            info.setApplicationId(requester.packageName, fp)
        }
        Vault.saveEntry(info, isNew = false)
    }
}
