/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Lokale Spracherkennung mit sherpa-onnx. Kein Netzwerk: Audio und Text bleiben im Speicher.
 */
package at.qeyvacy.app.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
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

    /** Lädt das Modell (dauert ein paar Sekunden, ca. 700 MB Arbeitsspeicher). Nicht im UI-Thread aufrufen. */
    fun load(context: Context): Boolean = synchronized(lock) {
        if (recognizer != null) return true
        if (!VoiceModel.isInstalled(context)) return false
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = VoiceModel.file(context, "encoder.int8.onnx").absolutePath,
                    decoder = VoiceModel.file(context, "decoder.int8.onnx").absolutePath,
                    joiner = VoiceModel.file(context, "joiner.int8.onnx").absolutePath,
                ),
                tokens = VoiceModel.file(context, "tokens.txt").absolutePath,
                modelType = "nemo_transducer",
                numThreads = threads,
                debug = false,
                provider = "cpu",
            ),
            decodingMethod = "greedy_search",
        )
        return try {
            recognizer = OfflineRecognizer(null, config)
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
    fun release() = synchronized(lock) {
        recognizer?.release()
        recognizer = null
    }
}
