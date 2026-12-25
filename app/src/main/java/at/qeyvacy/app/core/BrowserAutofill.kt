/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Chromium-Browser (Vanadium, Chrome, Brave …) melden die Website nur dann an Qeyvacy, wenn im
 * Browser „Autofill mit einem anderen Dienst“ gewählt ist. Das lässt sich hier abfragen und öffnen.
 */
package at.qeyvacy.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri

object BrowserAutofill {

    const val VANADIUM = "app.vanadium.browser"

    /** true = eingeschaltet, false = aus, null = Browser gibt keine Auskunft (oder nicht installiert). */
    fun isOn(context: Context, browserPackage: String): Boolean? = try {
        val column = "autofill_third_party_state"
        val uri = Uri.parse("content://$browserPackage.AutofillThirdPartyModeContentProvider/autofill_third_party_mode")
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
            val i = c.getColumnIndex(column)
            if (i >= 0 && c.moveToFirst()) c.getInt(i) != 0 else null
        }
    } catch (_: Exception) {
        null
    }

    fun isInstalled(context: Context, browserPackage: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(browserPackage) != null

    /** Öffnet die Autofill-Einstellung des Browsers, sonst den Browser selbst. */
    fun openSettings(context: Context, browserPackage: String): Boolean {
        val direct = Intent(Intent.ACTION_APPLICATION_PREFERENCES)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .addCategory(Intent.CATEGORY_APP_BROWSER)
            .addCategory(Intent.CATEGORY_PREFERENCE)
            .setPackage(browserPackage)
        for (intent in listOfNotNull(direct, context.packageManager.getLaunchIntentForPackage(browserPackage))) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }
}
