/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Merkt sich kurz, auf welcher Seite man gerade ist und was dort schon in die Felder
 * E-Mail bzw. Benutzername getippt wurde – als Vorschlag für „Neues Konto“.
 * Nur im Arbeitsspeicher, höchstens 10 Minuten, nie aus Passwortfeldern.
 */
package at.qeyvacy.app.autofill

import android.app.assist.AssistStructure
import android.os.SystemClock
import android.view.autofill.AutofillId
import at.qeyvacy.app.core.Origins

object PageMemory {

    class Page(
        val packageName: String,
        val domain: String?,
        val scheme: String?,
        /** Die Seite hat ein eigenes Feld für den Benutzernamen (neben der E-Mail) */
        val hasUsernameField: Boolean,
        val time: Long
    )

    /** Vorschlag für ein neues Konto; [email] nur, wenn es zusätzlich einen Benutzernamen gibt. */
    class Suggestion(val username: String, val email: String)

    private class Typed(val field: Int, val value: String, val isEmail: Boolean, val isUsername: Boolean, val time: Long)

    private const val TTL_MS = 10 * 60 * 1000L
    private val EMAIL = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}")
    private val USER_HINT = Regex("user|benutzer|login|nick|account|anmeldename|handle", RegexOption.IGNORE_CASE)
    private val OTHER_HINT = Regex(
        "vorname|nachname|first.?name|last.?name|full.?name|straße|strasse|street|address|adresse|city|stadt|\\bort\\b|zip|plz|postal|code|captcha|firma|company|search|suche",
        RegexOption.IGNORE_CASE
    )

    /** Die Tastatur aktualisiert damit ihren Konto-Knopf, sobald der Browser die Website meldet. */
    @Volatile
    var onChanged: (() -> Unit)? = null

    private var page: Page? = null
    private var typedPackage: String? = null
    private val typed = ArrayList<Typed>()

    /** Vom Autofill-Dienst bei jeder Anfrage: die Website kommt vom Browser selbst. */
    @Synchronized
    fun onPage(packageName: String, structure: AssistStructure) {
        val scan = Scan()
        try {
            for (i in 0 until structure.windowNodeCount) scan.visit(structure.getWindowNodeAt(i).rootViewNode, null, null)
        } catch (_: Exception) {
        }
        val domain = Origins.hostOf(scan.focusedDomain ?: scan.firstDomain)
        val old = page
        // Andere Seite oder App: bisher Getipptes gehört nicht dazu
        if (old != null && (old.packageName != packageName || old.domain != domain)) typed.clear()
        page = Page(packageName, domain, scan.focusedScheme ?: scan.firstScheme, scan.hasUsername, SystemClock.elapsedRealtime())
        onChanged?.invoke()
    }

    @Synchronized
    fun pageFor(packageName: String): Page? =
        page?.takeIf { it.packageName == packageName && fresh(it.time) }

    /** Domain je Eingabefeld (vom nächsten umgebenden Rahmen), dazu die des Felds mit dem Cursor. */
    class FieldDomains(val byId: Map<AutofillId, Pair<String, String?>>, val focused: String?)

    fun fieldDomains(structure: AssistStructure): FieldDomains {
        val map = HashMap<AutofillId, Pair<String, String?>>()
        var focused: String? = null
        fun walk(node: AssistStructure.ViewNode, parent: Pair<String, String?>?) {
            val own = node.webDomain?.takeIf { it.isNotBlank() }?.let { it to node.webScheme }
            val current = own ?: parent
            if (current != null) {
                node.autofillId?.let { map[it] = current }
                if (node.isFocused) focused = current.first
            }
            for (i in 0 until node.childCount) walk(node.getChildAt(i), current)
        }
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode, null)
        return FieldDomains(map, focused)
    }

    /** Hat der Browser die Website in den letzten 30 Sekunden gemeldet? */
    @Synchronized
    fun justReported(packageName: String): Boolean =
        page?.let { it.packageName == packageName && SystemClock.elapsedRealtime() - it.time < 30_000L } == true

    /** Von der Tastatur: aktueller Inhalt eines einzeiligen Feldes (nie Passwortfelder). */
    @Synchronized
    fun onTyped(packageName: String, field: Int, text: String, hint: String) {
        if (typedPackage != packageName) {
            typed.clear()
            typedPackage = packageName
        }
        typed.removeAll { it.field == field || !fresh(it.time) }
        val v = text.trim()
        if (v.length !in 2..100 || v.any { it.isWhitespace() }) return
        val email = EMAIL.matches(v)
        if (!email && OTHER_HINT.containsMatchIn(hint)) return
        // Zwischenstände desselben Feldes („max“ → „max@mail.at“) nicht behalten
        // – außer „max“ ist ein eigener Benutzername neben „max@mail.at“
        typed.removeAll {
            v.startsWith(it.value) &&
                !(email && v.substringBefore('@') == it.value && (it.isUsername || page?.hasUsernameField == true))
        }
        typed.add(Typed(field, v, email, !email && USER_HINT.containsMatchIn(hint), SystemClock.elapsedRealtime()))
        while (typed.size > 8) typed.removeAt(0)
    }

    @Synchronized
    fun suggestion(packageName: String): Suggestion {
        if (typedPackage != packageName) return Suggestion("", "")
        val list = typed.filter { fresh(it.time) }
        val email = list.lastOrNull { it.isEmail }?.value.orEmpty()
        val user = (list.lastOrNull { it.isUsername }
            ?: if (email.isEmpty() || pageFor(packageName)?.hasUsernameField == true) list.lastOrNull { !it.isEmail } else null)
            ?.value.orEmpty()
        return if (user.isEmpty()) Suggestion(email, "") else Suggestion(user, email)
    }

    @Synchronized
    fun clearTyped() {
        typed.clear()
    }

    /** „login.bolt.eu“ → „Bolt“ */
    fun siteTitle(domain: String): String {
        val parts = domain.removePrefix("www.").split('.')
        if (parts.size < 2 || parts.all { p -> p.all { it.isDigit() } }) return domain
        var i = parts.size - 2
        // z. B. amazon.co.uk, orf.or.at
        if (i > 0 && parts[i] in setOf("co", "com", "or", "ac", "gv", "gov", "org", "net", "edu")) i--
        return parts[i].replaceFirstChar { it.uppercase() }
    }

    private fun fresh(time: Long) = SystemClock.elapsedRealtime() - time < TTL_MS

    private class Scan {
        var focusedDomain: String? = null
        var focusedScheme: String? = null
        var firstDomain: String? = null
        var firstScheme: String? = null
        var hasUsername = false

        fun visit(node: AssistStructure.ViewNode, parentDomain: String?, parentScheme: String?) {
            val own = node.webDomain?.takeIf { it.isNotBlank() }
            val domain = own ?: parentDomain
            val scheme = if (own != null) node.webScheme else parentScheme
            if (firstDomain == null && own != null) {
                firstDomain = own
                firstScheme = scheme
            }
            if (node.isFocused && domain != null) {
                focusedDomain = domain
                focusedScheme = scheme
            }
            val html = node.htmlInfo
            if (html?.tag?.equals("input", true) == true) {
                val a = html.attributes.orEmpty().associate { it.first.orEmpty().lowercase() to it.second.orEmpty().lowercase() }
                val type = a["type"].orEmpty()
                val name = listOf(a["name"], a["id"], a["autocomplete"], a["label"]).joinToString(" ") { it.orEmpty() }
                if ((type.isEmpty() || type == "text") && !name.contains("mail") && USER_HINT.containsMatchIn(name)) hasUsername = true
            }
            for (i in 0 until node.childCount) visit(node.getChildAt(i), domain, scheme)
        }
    }
}
