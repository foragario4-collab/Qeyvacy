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

    /** Seite ohne Verschlüsselung: jeder im selben Netz könnte sie gefälscht haben. */
    val insecure: Boolean get() = webScheme.equals("http", ignoreCase = true)

    /** Warnung für die Kontoauswahl, null = alles bestätigt. */
    fun warning(context: Context, linked: Boolean): String? = when {
        isWeb && !trustedBrowser -> "$webDomain wird in „${at.qeyvacy.app.passkey.PasskeyAppRequest.appLabel(context, packageName)}“ ($packageName) angezeigt und ist nicht bestätigt. Nur bewusst wählen."
        isWeb && insecure -> "$webDomain ist nicht verschlüsselt (http). Dein Passwort könnte mitgelesen werden."
        !isWeb && !linked -> "„${at.qeyvacy.app.passkey.PasskeyAppRequest.appLabel(context, packageName)}“ ($packageName) ist noch nicht verknüpft. Wähle nur, wenn das die echte App ist."
        else -> null
    }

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
            // Unverschlüsselte Seite: nur Einträge, die ausdrücklich mit http:// gespeichert sind (z. B. Router)
            return entries.filter { item ->
                item.webHosts.any { Origins.sameHost(it, domain) } &&
                        (!requester.insecure || item.url.startsWith("http://", ignoreCase = true))
            }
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

    /** Angaben für ein neues Konto. [website] null = geprüfte Website des Browsers verwenden. */
    class NewAccount(val title: String, val username: String, val email: String, val password: String, val website: String?)

    /**
     * Legt ein neues Konto für die anfragende App bzw. Website an (wie „Neues Passwort“ am iPhone).
     * Die Website wird nur übernommen, wenn der Browser vertrauenswürdig ist; die App immer mit Signatur.
     */
    suspend fun createFor(requester: Requester, account: NewAccount, linkApp: Boolean = true): EntryItem? {
        val info = com.kunzisoft.keepass.model.EntryInfo()
        info.title = account.title.trim()
        info.username = account.username.trim()
        info.password = account.password.toCharArray()
        val email = account.email.trim()
        if (email.isNotEmpty() && !email.equals(info.username, true)) info.notes = "E-Mail: $email"
        val host = if (account.website != null) websiteHost(account.website) else requester.verifiedDomain
        if (host != null) info.url = "https://$host"
        val id = Vault.saveEntry(info, isNew = true)
        if (linkApp && !requester.isWeb) {
            try {
                link(id, requester)
            } catch (_: Exception) {
            }
        }
        return Vault.entries.value.find { it.id == id }
    }

    /** „Bolt.eu/login“ → „bolt.eu“; null, wenn das keine Adresse ist. */
    fun websiteHost(value: String): String? {
        var v = value.trim().lowercase()
        if (v.isEmpty()) return null
        v = v.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').removePrefix("www.")
        return if (v.contains('.') && !v.contains(' ') && v.length <= 253) v else null
    }

    /** Am häufigsten verwendeter Benutzername im Tresor – Vorschlag für ein neues Konto. */
    fun commonUsername(): String =
        Vault.entries.value.map { it.username.trim() }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""

    /** Verknüpft einen von Hand gewählten Eintrag mit der App (inkl. Signatur) oder Website. */
    suspend fun link(id: UUID, requester: Requester) {
        val info = Vault.entryInfo(id, raw = true) ?: return
        if (requester.isWeb) {
            val domain = requester.verifiedDomain ?: return
            if (info.url.isBlank()) {
                info.url = (if (requester.insecure) "http://" else "https://") + domain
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
