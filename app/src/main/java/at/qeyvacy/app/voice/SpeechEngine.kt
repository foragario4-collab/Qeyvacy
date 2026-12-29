/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Lokale Spracherkennung mit sherpa-onnx. Kein Netzwerk: Audio und Text bleiben im Speicher.
 */
package at.qeyvacy.app.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig

object SpeechEngine {

    const val SAMPLE_RATE = 16_000

    @Volatile
    private var recognizer: OfflineRecognizer? = null
    private val lock = Any()

    val isLoaded: Boolean get() = recognizer != null

    private var loadedKey: String? = null

    /**
     * Lädt das Modell für die eingestellte Sprache (dauert ein paar Sekunden). Nicht im UI-Thread aufrufen.
     * Wurde die Sprache geändert, wird das passende Modell neu geladen.
     */
    fun load(context: Context): Boolean = synchronized(lock) {
        val lang = VoiceModel.language(context)
        val spec = VoiceModel.specFor(lang)
        if (lang == VoiceModel.TINY_DE) return false // läuft über TinyEngine
        TinyEngine.release()
        if (recognizer != null && loadedKey == lang) return true
        recognizer?.release()
        recognizer = null
        loadedKey = null
        if (!spec.isInstalled(context) || !spec.verify(context)) return false
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        fun f(name: String) = spec.file(context, name).absolutePath
        val model = if (spec === VoiceModel.PARAKEET || spec === VoiceModel.PRIMELINE) {
            OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = f("encoder.int8.onnx"),
                    decoder = f("decoder.int8.onnx"),
                    joiner = f("joiner.int8.onnx"),
                ),
                tokens = f("tokens.txt"),
                modelType = "nemo_transducer",
                numThreads = threads,
                debug = false,
                provider = "cpu",
            )
        } else {
            // Canary schreibt immer in der gewählten Sprache (Quelle = Ziel)
            OfflineModelConfig(
                canary = OfflineCanaryModelConfig(
                    encoder = f("encoder.int8.onnx"),
                    decoder = f("decoder.int8.onnx"),
                    srcLang = lang,
                    tgtLang = lang,
                    usePnc = true,
                ),
                tokens = f("tokens.txt"),
                numThreads = threads,
                debug = false,
                provider = "cpu",
            )
        }
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = model,
            decodingMethod = "greedy_search",
        )
        return try {
            recognizer = OfflineRecognizer(null, config)
            loadedKey = lang
            true
        } catch (_: Throwable) {
            recognizer = null
            false
        }
    }

    /** Erkennt Text aus 16-kHz-Mono-Audio (Werte −1…1). */
    fun transcribe(samples: FloatArray): String = synchronized(lock) {
        val r = recognizer ?: return ""
        val stream = r.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            r.decode(stream)
            r.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    /** Gibt den Speicher wieder frei. */
    fun release() {
        TinyEngine.release()
        releaseLarge()
    }

    /** Nur die großen Modelle freigeben. */
    fun releaseLarge() = synchronized(lock) {
        recognizer?.release()
        recognizer = null
        loadedKey = null
    }
}
