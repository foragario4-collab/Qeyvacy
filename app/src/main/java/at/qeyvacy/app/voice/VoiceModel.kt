/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Sprachmodell für die lokale Spracheingabe: NVIDIA Parakeet TDT 0.6B v3 (CC BY 4.0),
 * ONNX-int8 von sherpa-onnx (Apache 2.0). Wird einmal von GitHub geladen, mit fest
 * eingebauten SHA-256-Prüfsummen geprüft und danach nur noch lokal benutzt.
 */
package at.qeyvacy.app.voice

import android.content.Context
import at.qeyvacy.app.core.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

object VoiceModel {

    private const val BASE =
        "https://github.com/foragario4-collab/Qeyvacy/releases/download/voice-parakeet-v3/"

    class Part(val name: String, val size: Long, val sha256: String)

    val PARTS = listOf(
        Part("encoder.int8.onnx", 653_312_901L, "269c3819b33395c9a85b68afa6378d76cb52ccb2f38cb9e657285c23e0a1ebe8"),
        Part("decoder.int8.onnx", 11_845_274L, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
        Part("joiner.int8.onnx", 6_355_277L, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
        Part("tokens.txt", 93_939L, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
    )

    val totalBytes: Long get() = PARTS.sumOf { it.size }

    fun dir(context: Context): File = File(context.noBackupFilesDir, "voice/parakeet-v3")

    fun file(context: Context, name: String) = File(dir(context), name)

    /** Fertig geladen und geprüft? */
    fun isInstalled(context: Context): Boolean =
        File(dir(context), ".ok").exists() && PARTS.all { file(context, it.name).length() == it.size }

    fun delete(context: Context) {
        SpeechEngine.release()
        dir(context).deleteRecursively()
    }

    /**
     * Lädt alle Teile. [progress] bekommt geladene und gesamte Bytes.
     * Bereits vollständige und geprüfte Teile werden übersprungen.
     */
    suspend fun download(context: Context, progress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val d = dir(context)
        d.mkdirs()
        File(d, ".ok").delete()
        val free = d.usableSpace
        val missing = PARTS.filter { file(context, it.name).length() != it.size }.sumOf { it.size }
        if (free < missing + 200L * 1024 * 1024) {
            throw Updater.UpdateException("Zu wenig Speicher frei (gebraucht: ${missing / (1024 * 1024)} MB).")
        }
        var done = PARTS.filter { file(context, it.name).length() == it.size }.sumOf { it.size }
        progress(done, totalBytes)
        for (p in PARTS) {
            val target = file(context, p.name)
            if (target.length() == p.size) continue
            val tmp = File(d, p.name + ".part")
            tmp.delete()
            val md = MessageDigest.getInstance("SHA-256")
            var got = 0L
            Updater.open(BASE + p.name, "application/octet-stream").use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        got += n
                        if (got > p.size) throw Updater.UpdateException("Datei ist größer als erwartet.")
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                        progress(done + got, totalBytes)
                    }
                }
            }
            val hash = md.digest().joinToString("") { "%02x".format(it) }
            if (got != p.size || hash != p.sha256) {
                tmp.delete()
                throw Updater.UpdateException("Prüfsumme stimmt nicht – Download verworfen.")
            }
            if (!tmp.renameTo(target)) throw Updater.UpdateException("Speichern fehlgeschlagen.")
            done += p.size
        }
        File(d, ".ok").writeText("ok")
        progress(totalBytes, totalBytes)
    }
}
