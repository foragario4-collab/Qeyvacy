/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Alle Emojis nach Kategorien (Liste aus emojibase-data, MIT), dazu zuletzt benutzte und gemerkte Hauttöne.
 */
package at.qeyvacy.app.ime

import android.content.Context
import android.graphics.Paint
import at.qeyvacy.app.core.Prefs

/** Ein Emoji; [tones] sind die fünf Hauttöne oder leer. */
class Emoji(val base: String, val tones: List<String>)

object EmojiData {

    val TITLES = listOf(
        "Smileys & Personen", "Tiere & Natur", "Essen & Trinken", "Reisen & Orte",
        "Aktivitäten", "Objekte", "Symbole", "Flaggen"
    )
    private const val MAX_RECENT = 32

    @Volatile
    private var cache: List<List<Emoji>>? = null

    val loaded: List<List<Emoji>>? get() = cache

    /** Lädt die Liste (im Hintergrund aufrufen). Was die Schrift des Handys nicht kennt, wird weggelassen. */
    fun load(context: Context): List<List<Emoji>> {
        cache?.let { return it }
        val paint = Paint()
        val out = List(TITLES.size) { ArrayList<Emoji>() }
        var current = 0
        context.assets.open("emoji.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.length == 2 && line[0] == '#' && line[1].isDigit()) {
                    current = line[1] - '0'
                    continue
                }
                val parts = line.split('\t')
                if (parts[0].isNotEmpty() && paint.hasGlyph(parts[0])) out[current].add(Emoji(parts[0], parts.drop(1)))
            }
        }
        cache = out
        return out
    }

    fun recent(context: Context): List<String> =
        Prefs.emojiRecent(context).split('\n').filter { it.isNotEmpty() }

    fun addRecent(context: Context, emoji: String) {
        val list = (listOf(emoji) + recent(context).filter { it != emoji }).take(MAX_RECENT)
        Prefs.setEmojiRecent(context, list.joinToString("\n"))
    }

    /** Gemerkte Hauttöne: Emoji → 1…5 */
    fun tones(context: Context): Map<String, Int> =
        Prefs.emojiTones(context).split('\n').mapNotNull { line ->
            val p = line.split('\t')
            if (p.size == 2) p[1].toIntOrNull()?.let { p[0] to it } else null
        }.toMap()

    fun setTone(context: Context, base: String, tone: Int) {
        val map = tones(context).toMutableMap()
        if (tone == 0) map.remove(base) else map[base] = tone
        Prefs.setEmojiTones(context, map.entries.joinToString("\n") { it.key + "\t" + it.value })
    }
}
