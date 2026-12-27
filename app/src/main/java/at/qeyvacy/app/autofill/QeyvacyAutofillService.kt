/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Autofill nach dem Vorbild von KeePassDX (Formularerkennung: StructureParser aus KeePassDX).
 * Es wird nie etwas ohne Fingerabdruck ausgefüllt: das System bekommt nur einen
 * gesperrten Vorschlag, die Daten liefert erst AutofillActivity nach der Bestätigung.
 */
package at.qeyvacy.app.autofill

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.Presentations
import android.graphics.drawable.Icon
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import at.qeyvacy.app.core.Matching
import at.qeyvacy.app.core.Origins
import at.qeyvacy.app.core.Requester
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.widget.RemoteViews
import at.qeyvacy.app.R
import at.qeyvacy.app.core.Vault
import java.util.concurrent.atomic.AtomicInteger

class QeyvacyAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        try {
            val context = request.fillContexts.lastOrNull()
            if (context == null) {
                callback.onSuccess(null)
                return
            }
            val structure = context.structure
            val callerPackage = structure.activityComponent?.packageName
            if (callerPackage == null || callerPackage == packageName) {
                callback.onSuccess(null)
                return
            }
            // Website für „Neues Konto“ in der Tastatur merken (auch wenn kein Anmeldefeld erkannt wird)
            PageMemory.onPage(callerPackage, structure)
            val parsed = StructureParser(structure).parseOrNull()
            val usernameId = parsed?.usernameId
            val passwordId = parsed?.passwordId
            if (parsed == null || (usernameId == null && passwordId == null)) {
                callback.onSuccess(null)
                return
            }

            // Rahmen fremder Websites: Name, Passwort und Cursor müssen zur selben Website gehören
            val fields = PageMemory.fieldDomains(structure)
            val passwordSite = passwordId?.let { fields.byId[it] }
            val usernameSite = usernameId?.let { fields.byId[it] }
            val hosts = listOfNotNull(passwordSite?.first, usernameSite?.first, fields.focused).map { Origins.hostOf(it) }.distinct()
            if (hosts.size > 1) {
                callback.onSuccess(null)
                return
            }
            val site = passwordSite ?: usernameSite
            val webDomain = site?.first ?: parsed.webDomain
            val webScheme = if (site != null) site.second else parsed.webScheme

            val intent = Intent(this, AutofillActivity::class.java).apply {
                putExtra(AutofillActivity.EXTRA_PACKAGE, callerPackage)
                putExtra(AutofillActivity.EXTRA_WEB_DOMAIN, webDomain)
                putExtra(AutofillActivity.EXTRA_WEB_SCHEME, webScheme)
                usernameId?.let { putExtra(AutofillActivity.EXTRA_USERNAME_ID, it) }
                passwordId?.let { putExtra(AutofillActivity.EXTRA_PASSWORD_ID, it) }
            }
            val pendingIntent = PendingIntent.getActivity(
                this,
                requestCodes.incrementAndGet(),
                intent,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE
            )

            // Offen und genau ein passendes Konto: gleich mit Namen anzeigen (wie am iPhone)
            val single = if (Vault.isUnlocked) try {
                Matching.candidates(Requester.build(this, callerPackage, webDomain, webScheme)).singleOrNull()
            } catch (_: Exception) {
                null
            } else null
            // Gesperrt: Name der App bzw. Website zeigen (kommt von der App, nicht aus dem Tresor)
            val target = webDomain ?: appName(callerPackage)
            val label = when {
                single != null -> listOf(single.title, single.username).filter { it.isNotBlank() }.joinToString(" – ")
                else -> "$target – Passwort"
            }
            val views = RemoteViews(packageName, R.layout.autofill_item).apply {
                setTextViewText(R.id.autofill_text, label)
            }
            val presentationsBuilder = Presentations.Builder()
                .setMenuPresentation(views)
                .setDialogPresentation(views)
            // Qeyvacy-Tastatur (oder andere Tastatur mit Leiste): Vorschlag direkt in der Tastatur
            inlinePresentation(request, callerPackage, webDomain, webScheme)?.let {
                presentationsBuilder.setInlinePresentation(it)
            }
            val presentations = presentationsBuilder.build()

            val dataset = Dataset.Builder(presentations).apply {
                usernameId?.let { setField(it, null) }
                passwordId?.let { setField(it, null) }
                setAuthentication(pendingIntent.intentSender)
            }.build()

            callback.onSuccess(FillResponse.Builder().addDataset(dataset).build())
        } catch (e: Exception) {
            callback.onSuccess(null)
        }
    }

    private fun appName(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, android.content.pm.PackageManager.ApplicationInfoFlags.of(0))
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Exception) {
        "Qeyvacy"
    }

    private fun inlinePresentation(request: FillRequest, pkg: String, webDomain: String?, webScheme: String?): InlinePresentation? {
        val inlineRequest = request.inlineSuggestionsRequest ?: return null
        val spec = inlineRequest.inlinePresentationSpecs.firstOrNull() ?: return null
        if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null
        return try {
            var title = webDomain ?: appName(pkg)
            var subtitle = "Passwort"
            if (Vault.isUnlocked) {
                val requester = Requester.build(this, pkg, webDomain, webScheme)
                val found = Matching.candidates(requester)
                if (found.size == 1) {
                    title = found[0].title
                    subtitle = found[0].username
                } else if (found.size > 1) {
                    subtitle = "${found.size} Konten"
                }
                // Ein Konto ohne Benutzername: „N26 · Passwort“
                if (subtitle.isBlank()) subtitle = "Passwort"
            }
            val attribution = PendingIntent.getActivity(
                this, 0,
                Intent(this, at.qeyvacy.app.ui.MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
            val content = InlineSuggestionUi.newContentBuilder(attribution)
                .setTitle(title)
                .setContentDescription("$title $subtitle")
                .setStartIcon(Icon.createWithResource(this, R.drawable.ic_kb_key))
            if (subtitle.isNotBlank()) content.setSubtitle(subtitle)
            InlinePresentation(content.build().slice, spec, false)
        } catch (_: Exception) {
            null
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // Speichern neuer Zugangsdaten erfolgt in der App selbst
        callback.onSuccess()
    }

    companion object {
        private val requestCodes = AtomicInteger((System.currentTimeMillis() % 100000).toInt())
    }
}
