/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Mikrofon-Aufnahme für die Spracheingabe. Nur im Arbeitsspeicher, nichts wird gespeichert.
 * Stoppt von selbst nach einer Sprechpause, ohne Sprache nach ein paar Sekunden oder nach 60 Sek.
 */
package at.qeyvacy.app.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.sqrt

class VoiceRecorder(
    /** Bekommt jedes aufgenommene Stück sofort (für Live-Text) */
    private val onSamples: ((FloatArray) -> Unit)? = null,
    private val onLevel: (Float) -> Unit
) {
    @Volatile
    private var stopRequested = false

    @Volatile
    private var heard = false

    /** Die Erkennung hat gerade etwas verstanden, auch wenn es sehr leise war. */
    fun heard() {
        heard = true
    }

    fun stop() {
        stopRequested = true
    }

    /**
     * Nimmt auf, bis [stop] gerufen wird oder eine Pause erkannt ist. Blockiert – im Hintergrund aufrufen.
     * Liefert die Samples, oder null wenn nichts gesprochen wurde.
     */
    @SuppressLint("MissingPermission")
    fun record(): FloatArray? {
        val rate = SpeechEngine.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, rate / 5 * 2)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return null
        }
        val chunk = ShortArray(rate / 20) // 50 ms
        val out = FloatArray(rate * MAX_SECONDS)
        var len = 0
        var noise = 0.004f
        var spoke = false
        var silentMs = 0
        var totalMs = 0
        try {
            rec.startRecording()
            while (!stopRequested && len < out.size) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) break
                var sum = 0.0
                for (i in 0 until n) {
                    val f = chunk[i] / 32768f
                    if (len < out.size) out[len++] = f
                    sum += (f * f).toDouble()
                }
                onSamples?.invoke(FloatArray(n) { chunk[it] / 32768f })
                val rms = sqrt(sum / n).toFloat()
                val ms = n * 1000 / rate
                totalMs += ms
                // Grundrauschen langsam mitlernen, solange nicht gesprochen wird
                if (rms < noise * 2.5f) noise = noise * 0.95f + rms * 0.05f
                val speaking = heard || rms > maxOf(0.012f, noise * 3f)
                onLevel(((rms - noise) / 0.08f).coerceIn(0f, 1f))
                heard = false
                if (speaking) {
                    spoke = true
                    silentMs = 0
                } else {
                    silentMs += ms
                }
                if (spoke && silentMs >= END_SILENCE_MS) break
                if (!spoke && totalMs >= NO_SPEECH_MS) break
            }
        } catch (_: Exception) {
        } finally {
            try {
                rec.stop()
            } catch (_: Exception) {
            }
            rec.release()
            onLevel(0f)
        }
        if (!spoke || len < rate / 4) return null
        return out.copyOf(len)
    }

    companion object {
        const val MAX_SECONDS = 60
        private const val END_SILENCE_MS = 2500
        private const val NO_SPEECH_MS = 6000
    }
}
