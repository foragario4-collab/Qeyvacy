/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Kleine Spracherkennung (Telegram TinyASR, Apache 2.0) mit Live-Text. Läuft nur auf dem Handy.
 */
package at.qeyvacy.app.voice

import android.content.Context
import org.json.JSONArray
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Native Funktionen (native/jni/tinyasr_jni.c). Zeiger als Long, 0 = nicht vorhanden. */
internal object TinyAsr {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    external fun load(asr: String, vad: String): Long
    external fun free(models: Long)
    external fun sessionNew(models: Long, lang: String): Long
    external fun sessionPush(session: Long, pcm: FloatArray): ByteArray?
    external fun sessionFinish(session: Long): ByteArray?
    external fun sessionFree(session: Long)
}

/** Sammelt die Ereignisse einer Aufnahme zu Text: fertige Wörter plus noch offene. */
internal class TinyText {
    private var done = ArrayList<String>()
    private var open: List<String> = emptyList()

    fun apply(json: ByteArray?) {
        if (json == null) return
        val events = JSONArray(String(json, Charsets.UTF_8))
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            when (e.optString("type")) {
                "commit" -> done.addAll(words(e.optJSONArray("words")))
                "replace" -> done = ArrayList(words(e.optJSONArray("words")))
                "partial" -> open = words(e.optJSONArray("open")) + words(e.optJSONArray("tail"))
            }
        }
    }

    private fun words(a: JSONArray?): List<String> =
        if (a == null) emptyList()
        else (0 until a.length()).map { a.getJSONObject(it).optString("text").trim() }.filter { it.isNotEmpty() }

    val live: String get() = (done + open).joinToString(" ")

    /** Endgültiger Text. Die Punkte, die das Modell an einen offenen Satz hängt, hat niemand gesprochen. */
    val final: String get() = done.joinToString(" ").trim().removeSuffix("...").removeSuffix("…").trim()
}

object TinyEngine {

    /** Alles Native läuft auf genau diesem Thread, in Reihenfolge – so kann nichts gleichzeitig freigegeben werden. */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "tinyasr").apply { isDaemon = true } }

    // Nur auf dem worker benutzen
    private var models = 0L
    private var active: Live? = null

    private fun ensureLoaded(context: Context): Boolean {
        if (models != 0L) return true
        val spec = VoiceModel.TINY
        if (!spec.isInstalled(context) || !spec.verify(context)) return false
        models = TinyAsr.load(
            spec.file(context, "fr-de.tzf").absolutePath,
            spec.file(context, "silero_vad.onnx").absolutePath
        )
        return models != 0L
    }

    /** Neue Aufnahme. [onText] kommt vom Hintergrund-Thread. Audio darf sofort kommen, es wartet auf das Modell. */
    fun start(context: Context, onText: (String) -> Unit): Live {
        val app = context.applicationContext
        val live = Live(onText)
        worker.execute {
            try {
                active?.close()
                active = null
                if (ensureLoaded(app)) {
                    live.session = TinyAsr.sessionNew(models, "de")
                    if (live.session != 0L) active = live
                }
            } catch (_: Throwable) {
                live.session = 0L
            }
        }
        return live
    }

    /** Gibt den Speicher frei (blockiert nicht). */
    fun release() {
        worker.execute {
            active?.close()
            active = null
            if (models != 0L) TinyAsr.free(models)
            models = 0L
        }
    }

    class Live internal constructor(private val onText: (String) -> Unit) {
        internal var session = 0L
        private val text = TinyText()
        private var shown = ""

        /** 16 kHz Mono, Werte −1…1. Das Feld wird danach geleert. */
        fun feed(pcm: FloatArray) {
            worker.execute {
                try {
                    if (session != 0L) {
                        text.apply(TinyAsr.sessionPush(session, pcm))
                        val t = text.live
                        if (t != shown) {
                            shown = t
                            onText(t)
                        }
                    }
                } catch (_: Throwable) {
                    close()
                } finally {
                    pcm.fill(0f)
                }
            }
        }

        /** Wartet auf den fertigen Text; null, wenn das Modell nicht lief. Nicht im UI-Thread aufrufen. */
        fun finish(): String? = worker.submit(Callable {
            try {
                if (session == 0L) null
                else {
                    text.apply(TinyAsr.sessionFinish(session))
                    text.final
                }
            } catch (_: Throwable) {
                null
            } finally {
                close()
            }
        }).get()

        fun cancel() = worker.execute { close() }

        internal fun close() {
            if (session != 0L) TinyAsr.sessionFree(session)
            session = 0L
            if (active === this) active = null
        }
    }
}
