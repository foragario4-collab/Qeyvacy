/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Wörterbuch der Qeyvacy-Tastatur. Wortlisten: AOSP LatinIME (Apache 2.0), über OpenBoard (GPL v3).
 */
package at.qeyvacy.app.ime

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.min

/** Ein Vorschlag mit Punktzahl. [distance] 0 = Wort passt genau bzw. ist eine Vervollständigung. */
data class Candidate(val word: String, val score: Float, val distance: Float, val completion: Boolean = false)

class WordDictionary private constructor(
    val lang: String,
    private val words: Array<String>,
    private val keys: Array<String>,
    private val freqs: IntArray
) {
    private val locale = Locale.forLanguageTag(lang)

    /** Wortindizes je Anfangsbuchstabe, nach Häufigkeit sortiert. */
    private val buckets: Map<Char, IntArray>

    /** Kleingeschriebenes Wort → bester Index. */
    private val lookup = HashMap<String, Int>(words.size * 2)

    init {
        val tmp = HashMap<Char, MutableList<Int>>()
        for (i in words.indices) {
            val k = keys[i]
            if (k.isEmpty()) continue
            tmp.getOrPut(k[0]) { ArrayList() }.add(i)
            if (!lookup.containsKey(k)) lookup[k] = i
        }
        buckets = tmp.mapValues { it.value.toIntArray() }
    }

    val size: Int get() = words.size

    fun lower(s: String): String = s.lowercase(locale)

    /** Ist das Wort bekannt (Groß-/Kleinschreibung egal)? */
    fun contains(word: String): Boolean = lookup.containsKey(lower(word))

    /** Schreibweise aus dem Wörterbuch (z. B. Nomen groß) oder null. */
    fun canonical(word: String): String? = lookup[lower(word)]?.let { words[it] }

    fun frequency(word: String): Int = lookup[lower(word)]?.let { freqs[it] } ?: -1

    /**
     * Häufigkeit des getippten Worts, oder -1 wenn unbekannt. Abkürzungen in Großbuchstaben
     * (z. B. „FAS“) zählen nicht, wenn klein getippt wurde.
     */
    fun knownFrequency(typed: String): Int {
        val i = lookup[lower(typed)] ?: return -1
        val w = words[i]
        val allCaps = w.length > 1 && w.all { !it.isLetter() || it.isUpperCase() }
        val typedCaps = typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }
        if (allCaps && !typedCaps) return -1
        return freqs[i]
    }

    /**
     * Vorschläge für ein angefangenes Wort: Vervollständigungen und Korrekturen von Tippfehlern
     * (Nachbartasten, vertauschte, fehlende oder doppelte Buchstaben).
     */
    fun suggest(typed: String, limit: Int = 6): List<Candidate> {
        val t = lower(typed)
        if (t.isEmpty()) return emptyList()
        val out = HashMap<String, Candidate>()
        val typedCaps = typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }
        fun add(c: Candidate) {
            if (!typedCaps && isAllCaps(c.word)) return
            val prev = out[c.word]
            if (prev == null || prev.score < c.score) out[c.word] = c
        }

        lookup[t]?.let { if (knownFrequency(typed) >= 0) add(Candidate(words[it], freqs[it] + 40f, 0f)) }

        // Vervollständigungen (häufigste zuerst)
        val first = t[0]
        var found = 0
        buckets[first]?.let { idx ->
            for (i in idx) {
                val k = keys[i]
                if (k.length > t.length && k.startsWith(t)) {
                    add(Candidate(words[i], freqs[i] - (k.length - t.length) * 4f, 0f, completion = true))
                    if (++found >= limit) break
                }
            }
        }

        // Korrekturen
        if (t.length >= 2) {
            val maxDist = when {
                t.length == 2 -> 0.6f
                t.length <= 3 -> 1.0f
                t.length <= 6 -> 1.5f
                else -> 2.0f
            }
            val starts = HashSet<Char>()
            starts.add(first)
            Keys.neighbors(lang, first).forEach { starts.add(it) }
            Keys.umlautPartner(first)?.let { starts.add(it) }
            // vertauschte erste Buchstaben („nazeigen“ → „anzeigen“)
            if (t.length >= 3) starts.add(t[1])
            for (s in starts) {
                val idx = buckets[s] ?: continue
                for (i in idx) {
                    val k = keys[i]
                    if (abs(k.length - t.length) > 2) continue
                    val d = distance(t, k, maxDist)
                    if (d <= maxDist && d > 0f) {
                        add(Candidate(words[i], freqs[i] - d * 70f, d))
                    }
                    // Wort ist auch als Vervollständigung eines vertippten Anfangs möglich
                    if (k.length > t.length + 1 && t.length >= 4) {
                        val dp = distance(t, k, 1.0f, t.length)
                        if (dp in 0.01f..1.0f) add(Candidate(words[i], freqs[i] - dp * 80f - 30f, dp, completion = true))
                    }
                }
            }
        }
        return out.values.sortedByDescending { it.score }.take(limit)
    }

    /** Wörter für die Wisch-Erkennung: Anfangsbuchstabe passt, Länge passt grob. */
    fun forEachSwipeCandidate(firstChars: Set<Char>, minLen: Int, maxLen: Int, maxPerBucket: Int, action: (String, String, Int) -> Unit) {
        for (c in firstChars) {
            val idx = buckets[c] ?: continue
            var n = 0
            for (i in idx) {
                val k = keys[i]
                if (k.length !in minLen..maxLen) continue
                if (isAllCaps(words[i])) continue
                action(words[i], k, freqs[i])
                if (++n >= maxPerBucket) break
            }
        }
    }

    private fun isAllCaps(w: String) = w.length > 1 && w.all { !it.isLetter() || it.isUpperCase() }

    /** Gewichtete Damerau-Levenshtein-Distanz (Nachbartasten und Umlaute günstiger). */
    private fun distance(a: String, b: String, cutoff: Float, bLen: Int = b.length): Float {
        val n = a.length
        val m = bLen
        if (n == 0) return m.toFloat()
        if (m == 0) return n.toFloat()
        var prev2 = FloatArray(m + 1)
        var prev = FloatArray(m + 1) { it.toFloat() }
        var cur = FloatArray(m + 1)
        for (i in 1..n) {
            cur[0] = i.toFloat()
            var rowMin = cur[0]
            val ca = a[i - 1]
            for (j in 1..m) {
                val cb = b[j - 1]
                val sub = if (ca == cb) 0f else Keys.substitutionCost(lang, ca, cb)
                var v = min(min(prev[j] + 1f, cur[j - 1] + 1f), prev[j - 1] + sub)
                // doppelt getippter Buchstabe kostet wenig
                if (i > 1 && ca == a[i - 2] && ca != cb) v = min(v, prev[j] + 0.5f)
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) v = min(v, prev2[j - 2] + 0.6f)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > cutoff) return cutoff + 1f
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    companion object {
        private const val MAX_WORDS = 260_000

        fun load(context: Context, lang: String): WordDictionary {
            val w = ArrayList<String>(MAX_WORDS)
            val f = ArrayList<Int>(MAX_WORDS)
            val seen = HashSet<String>()
            fun read(name: String, gz: Boolean, limit: Int) {
                try {
                    val raw = context.assets.open(name)
                    val stream = if (gz) GZIPInputStream(raw, 64 * 1024) else raw
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 64 * 1024).use { r ->
                        var count = 0
                        while (count < limit) {
                            val line = r.readLine() ?: break
                            val tab = line.indexOf('\t')
                            if (tab <= 0) continue
                            val word = line.substring(0, tab)
                            if (!seen.add(word)) continue
                            w.add(word)
                            f.add(line.substring(tab + 1).toIntOrNull() ?: 0)
                            count++
                        }
                    }
                } catch (_: Exception) {
                }
            }
            read("dict/${lang}_extra.txt", false, 5_000)
            // Beim Bauen entpackt Android .gz-Dateien und nennt sie .txt – beides versuchen
            val before = w.size
            read("dict/$lang.txt", false, MAX_WORDS)
            if (w.size == before) read("dict/$lang.txt.gz", true, MAX_WORDS)
            // Häufigste zuerst (Ergänzungen einsortieren)
            val order = w.indices.sortedByDescending { f[it] }
            val words = Array(order.size) { w[order[it]] }
            val freqs = IntArray(order.size) { f[order[it]] }
            val locale = Locale.forLanguageTag(lang)
            val keys = Array(words.size) { i ->
                val lw = words[i].lowercase(locale)
                if (lw == words[i]) words[i] else lw
            }
            return WordDictionary(lang, words, keys, freqs)
        }
    }
}

/** Tastenlage für Tippfehler-Erkennung (ungefähre Spalten der Tasten). */
object Keys {
    private val layouts = mapOf(
        "de" to listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"),
        "en" to listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    )
    private val rowOffset = floatArrayOf(0f, 0.25f, 1.6f)
    private val pos = HashMap<String, Map<Char, Pair<Float, Float>>>()

    fun rows(lang: String): List<String> = layouts[lang] ?: layouts.getValue("de")

    private fun positions(lang: String): Map<Char, Pair<Float, Float>> = pos.getOrPut(lang) {
        val m = HashMap<Char, Pair<Float, Float>>()
        rows(lang).forEachIndexed { r, row -> row.forEachIndexed { i, c -> m[c] = (i + rowOffset[r]) to r.toFloat() } }
        m
    }

    fun neighbors(lang: String, c: Char): List<Char> {
        val p = positions(lang)[c] ?: return emptyList()
        return positions(lang).filter { (k, v) ->
            k != c && abs(v.first - p.first) <= 1.3f && abs(v.second - p.second) <= 1f
        }.keys.toList()
    }

    fun umlautPartner(c: Char): Char? = when (c) {
        'a' -> 'ä'; 'ä' -> 'a'; 'o' -> 'ö'; 'ö' -> 'o'; 'u' -> 'ü'; 'ü' -> 'u'; 's' -> 'ß'; 'ß' -> 's'
        else -> null
    }

    fun substitutionCost(lang: String, a: Char, b: Char): Float {
        if (umlautPartner(a) == b) return 0.3f
        val pa = positions(lang)[a] ?: return 1f
        val pb = positions(lang)[b] ?: return 1f
        val near = abs(pa.first - pb.first) <= 1.3f && abs(pa.second - pb.second) <= 1f
        return if (near) 0.55f else 1f
    }
}
