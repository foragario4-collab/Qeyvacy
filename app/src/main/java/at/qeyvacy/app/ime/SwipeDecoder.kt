/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Wisch-Tippen: vergleicht die Spur des Fingers mit der idealen Linie durch die Tasten jedes
 * passenden Worts (Form und Lage) und gewichtet mit der Häufigkeit.
 */
object SwipeDecoder {
    private const val N = 48

    class P(val x: Float, val y: Float)

    fun decode(
        trace: List<P>,
        centers: Map<Char, P>,
        keyWidth: Float,
        dict: WordDictionary?,
        userWords: List<String>,
        limit: Int = 5
    ): List<String> {
        if (trace.size < 4 || centers.isEmpty() || keyWidth <= 0f) return emptyList()
        // Zittern (z. B. beim Verweilen auf Doppelbuchstaben) herausfiltern
        val clean = ArrayList<P>(trace.size)
        clean.add(trace.first())
        for (p in trace) {
            val q = clean.last()
            if (hypot(p.x - q.x, p.y - q.y) >= keyWidth * 0.25f) clean.add(p)
        }
        if (clean.last() !== trace.last()) clean.add(trace.last())
        if (clean.size < 2) return emptyList()
        // leicht glätten (Anfang und Ende bleiben)
        if (clean.size > 4) {
            val sm = ArrayList<P>(clean.size)
            sm.add(clean.first())
            for (i in 1 until clean.size - 1) {
                val a = clean[i - 1]; val m = clean[i]; val c = clean[i + 1]
                sm.add(P((a.x + 2 * m.x + c.x) / 4f, (a.y + 2 * m.y + c.y) / 4f))
            }
            sm.add(clean.last())
            clean.clear()
            clean.addAll(sm)
        }
        val input = resample(clean, N)
        val inputLen = length(clean)
        val start = nearest(centers, trace.first(), 3, keyWidth * 1.3f)
        val end = nearest(centers, trace.last(), 4, keyWidth * 1.6f)
        if (start.isEmpty() || end.isEmpty()) return emptyList()

        val scored = HashMap<String, Float>()
        fun consider(word: String, key: String, freq: Int) {
            if (key.length < 2) return
            if (key.last() !in end) return
            val pts = ArrayList<P>(key.length)
            var lastC = ' '
            for (c in key) {
                if (c == lastC) continue
                val p = centers[c] ?: return
                pts.add(p)
                lastC = c
            }
            if (pts.size < 2) return
            val idealLen = length(pts)
            if (idealLen <= 0f) return
            val ratio = inputLen / idealLen
            if (ratio < 0.45f || ratio > 2.6f) return
            val ideal = resample(pts, N)
            var loc = 0f
            for (i in 0 until N) loc += hypot(ideal[i].x - input[i].x, ideal[i].y - input[i].y)
            loc /= N * keyWidth
            if (loc > 1.6f) return
            // Jede Taste des Worts muss von der Spur ungefähr berührt werden
            var miss = 0f
            for (p in pts) {
                var best = Float.MAX_VALUE
                for (q in input) best = min(best, hypot(p.x - q.x, p.y - q.y))
                val d = best / keyWidth
                if (d > 0.75f) miss += d - 0.75f
            }
            // Anfang und Ende der Spur sollen auf der ersten bzw. letzten Taste liegen
            val startD = hypot(pts.first().x - clean.first().x, pts.first().y - clean.first().y) / keyWidth
            val endD = hypot(pts.last().x - clean.last().x, pts.last().y - clean.last().y) / keyWidth
            val cost = loc + miss * 1.2f + (startD + endD) * 0.45f - (freq / 255f) * 0.55f + abs(1f - ratio) * 0.35f
            val prev = scored[word]
            if (prev == null || cost < prev) scored[word] = cost
        }

        dict?.forEachSwipeCandidate(start.toSet(), 2, 22, Int.MAX_VALUE) { word, key, freq -> consider(word, key, freq) }
        for (w in userWords) {
            val k = w.lowercase()
            if (k.isNotEmpty() && k[0] in start) consider(w, k, 200)
        }
        return scored.entries.sortedBy { it.value }.take(limit).map { it.key }
    }

    private fun nearest(centers: Map<Char, P>, p: P, n: Int, maxDist: Float): List<Char> =
        centers.entries.map { it.key to hypot(it.value.x - p.x, it.value.y - p.y) }
            .filter { it.second <= maxDist }
            .sortedBy { it.second }
            .take(n)
            .map { it.first }

    private fun length(pts: List<P>): Float {
        var l = 0f
        for (i in 1 until pts.size) l += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        return l
    }

    private fun resample(pts: List<P>, n: Int): List<P> {
        val total = length(pts)
        if (total <= 0f) return List(n) { pts.first() }
        val step = total / (n - 1)
        val out = ArrayList<P>(n)
        out.add(pts.first())
        var acc = 0f
        var prev = pts.first()
        var i = 1
        while (i < pts.size && out.size < n) {
            val cur = pts[i]
            val d = hypot(cur.x - prev.x, cur.y - prev.y)
            if (d > 0f && acc + d >= step) {
                val t = (step - acc) / d
                val np = P(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                out.add(np)
                prev = np
                acc = 0f
            } else {
                acc += d
                prev = cur
                i++
            }
        }
        while (out.size < n) out.add(pts.last())
        return out
    }

}
