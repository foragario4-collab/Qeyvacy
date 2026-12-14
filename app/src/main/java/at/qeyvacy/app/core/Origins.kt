/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import at.qeyvacy.app.passkey.data.AndroidPrivilegedApp
import com.kunzisoft.encrypt.Signature.getAllFingerprints
import com.kunzisoft.encrypt.Signature.getApplicationFingerprints
import org.json.JSONObject
import java.util.Locale

/**
 * Strenge Zuordnung von Websites und Apps.
 *
 * - Website: nur wenn der Host exakt passt (www. wird gleich behandelt) UND
 *   der Browser mit geprüfter Signatur auf der Liste vertrauenswürdiger Browser steht.
 * - App: nur wenn Paketname UND Signatur-Fingerabdruck exakt zum gespeicherten Eintrag passen.
 */
object Origins {

    private const val LIST_COMMUNITY = "passkeys_privileged_apps_community.json"
    private const val LIST_GOOGLE = "passkeys_privileged_apps_google.json"

    @Volatile
    private var privilegedCache: List<AndroidPrivilegedApp>? = null

    /** Host aus einer URL oder Domain, klein geschrieben. */
    fun hostOf(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val trimmed = value.trim()
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val host = try {
            Uri.parse(withScheme).host
        } catch (_: Exception) {
            null
        } ?: return null
        return host.lowercase(Locale.ROOT).trimEnd('.').ifEmpty { null }
    }

    private fun stripWww(host: String) = host.removePrefix("www.")

    /** Exakter Vergleich zweier Hosts (www. zählt als gleich). */
    fun sameHost(a: String?, b: String?): Boolean {
        val ha = hostOf(a) ?: return false
        val hb = hostOf(b) ?: return false
        return stripWww(ha) == stripWww(hb)
    }

    /** SHA-256-Signatur-Fingerabdruck(e) einer installierten App, oder null. */
    fun appFingerprint(context: Context, packageName: String): String? {
        return try {
            val info = context.packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            info.signingInfo?.getApplicationFingerprints()
        } catch (_: Exception) {
            null
        }
    }

    private fun appAllFingerprints(context: Context, packageName: String): Set<String>? {
        return try {
            val info = context.packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            info.signingInfo?.getAllFingerprints()
        } catch (_: Exception) {
            null
        }
    }

    fun privilegedApps(context: Context): List<AndroidPrivilegedApp> {
        privilegedCache?.let { return it }
        val list = mutableListOf<AndroidPrivilegedApp>()
        for (name in listOf(LIST_GOOGLE, LIST_COMMUNITY)) {
            try {
                val text = context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
                list.addAll(AndroidPrivilegedApp.extractPrivilegedApps(JSONObject(text)))
            } catch (_: Exception) {
            }
        }
        privilegedCache = list
        return list
    }

    /** Die Liste vertrauenswürdiger Browser als JSON (für CallingAppInfo.getOrigin). */
    fun privilegedListJson(context: Context, name: String): String? = try {
        context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        null
    }

    val privilegedListNames = listOf(LIST_GOOGLE, LIST_COMMUNITY)

    /** Ist die App ein installierter Browser (kann https-Links öffnen)? */
    fun isBrowser(context: Context, packageName: String): Boolean {
        return try {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://example.org"))
                .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
            context.packageManager
                .queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
                .any { it.activityInfo?.packageName == packageName }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Ist [packageName] ein bekannter Browser, dessen installierte Signatur exakt
     * zu einer Signatur in der Liste passt?
     */
    fun isTrustedBrowser(context: Context, packageName: String): Boolean {
        val installed = appAllFingerprints(context, packageName) ?: return false
        if (installed.isEmpty()) return false
        return privilegedApps(context).any { app ->
            app.packageName == packageName && app.fingerprints.any { installed.contains(it) }
        }
    }
}
